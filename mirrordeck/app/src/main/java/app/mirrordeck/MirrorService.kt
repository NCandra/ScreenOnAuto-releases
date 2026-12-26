package app.mirrordeck

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import androidx.car.app.connection.CarConnection
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer

/** Holds the screen capture for as long as mirroring is on. */
class MirrorService : Service() {
    private var projection: MediaProjection? = null
    private var overlay: PhoneOverlay? = null
    private var connection: LiveData<Int>? = null
    private var wasConnected = false

    private val tweaks: () -> Unit = { PhoneTweaks.update(this) }

    private val onConnection = Observer<Int> { type ->
        Diary.note("car connection type $type")
        if (type == CarConnection.CONNECTION_TYPE_PROJECTION) wasConnected = true
        else if (wasConnected && Prefs(this).stopOnDisconnect) stopSelf()
    }
    private val onProjection = object : MediaProjection.Callback() {
        override fun onStop() {  // stopped from the system's own screen-share chip
            if (Mirror.capturing) Diary.note("Android ended the capture")
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val data = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_DATA, Intent::class.java) }
        try {
            // Must come before getMediaProjection() on Android 14+.
            ServiceCompat.startForeground(this, NOTIFICATION_LIVE, liveNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            if (projection != null) return START_NOT_STICKY
            val p = data?.let {
                getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, it)
            }
            if (p == null) {
                stopSelf()
                return START_NOT_STICKY
            }
            projection = p
            Mirror.init(this)
            p.registerCallback(onProjection, Handler(Looper.getMainLooper()))
            Mirror.startCapture(p)
        } catch (e: RuntimeException) {  // consent expired or refused by the system
            Diary.note("could not start mirroring", e)
            stopSelf()
            return START_NOT_STICKY
        }
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_START)
        PhoneTweaks.update(this)
        Mirror.listeners.add(tweaks)  // applies phone settings once the car shows the mirror
        overlay = PhoneOverlay(this).also { it.show() }
        if (TestPreview.wanted) TestPreview.show(this)
        connection = CarConnection(this).type.also { it.observeForever(onConnection) }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        connection?.removeObserver(onConnection)
        overlay?.hide()
        TestPreview.hide(this)
        Mirror.listeners.remove(tweaks)
        Mirror.stopCapture()
        PhoneTweaks.update(this)
        projection?.apply {
            unregisterCallback(onProjection)
            stop()
        }
        projection = null
        super.onDestroy()
    }

    private fun liveNotification(): Notification {
        channel(this, CHANNEL_LIVE, R.string.notification_channel, NotificationManager.IMPORTANCE_LOW)
        val stop = PendingIntent.getService(this, 0, stopIntent(this), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_LIVE)
            .setSmallIcon(R.drawable.ic_mirror)
            .setContentTitle(getString(R.string.notification_live))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(0, getString(R.string.stop), stop)
            .build()
    }

    companion object {
        private const val ACTION_STOP = "app.mirrordeck.STOP"
        private const val EXTRA_DATA = "data"
        private const val CHANNEL_LIVE = "live"
        private const val CHANNEL_START = "start"
        private const val NOTIFICATION_LIVE = 1
        private const val NOTIFICATION_START = 2

        fun start(context: Context, consent: Intent) = ContextCompat.startForegroundService(
            context, Intent(context, MirrorService::class.java).putExtra(EXTRA_DATA, consent))

        fun stop(context: Context) {
            context.stopService(Intent(context, MirrorService::class.java))
        }

        private fun stopIntent(context: Context) =
            Intent(context, MirrorService::class.java).setAction(ACTION_STOP)

        /**
         * Asks for consent on the phone from the car. Android only lets a background app open a
         * screen when it may draw over other apps; otherwise a notification asks for the tap.
         */
        fun requestFromCar(context: Context) {
            val ask = Intent(context, ConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Settings.canDrawOverlays(context)) {
                context.startActivity(ask)
                return
            }
            channel(context, CHANNEL_START, R.string.notification_start_channel, NotificationManager.IMPORTANCE_HIGH)
            val tap = PendingIntent.getActivity(context, 1, ask, PendingIntent.FLAG_IMMUTABLE)
            context.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_START,
                NotificationCompat.Builder(context, CHANNEL_START)
                    .setSmallIcon(R.drawable.ic_mirror)
                    .setContentTitle(context.getString(R.string.notification_tap_start))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setContentIntent(tap)
                    .setAutoCancel(true)
                    .build())
        }

        private fun channel(context: Context, id: String, name: Int, importance: Int) =
            context.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(id, context.getString(name), importance))
    }
}
