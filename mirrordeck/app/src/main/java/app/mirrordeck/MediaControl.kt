package app.mirrordeck

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.view.KeyEvent
import androidx.core.app.NotificationManagerCompat
import java.util.concurrent.CopyOnWriteArraySet

/** Android only lets a notification listener see media sessions. This one ignores the notifications. */
class MediaAccess : NotificationListenerService()

/** Follows whichever app is playing on the phone. Main thread only. */
object MediaControl {
    private var controller: MediaController? = null
    private var started = false
    private val handler = Handler(Looper.getMainLooper())
    val listeners = CopyOnWriteArraySet<() -> Unit>()

    val metadata: MediaMetadata? get() = controller?.metadata
    val state: PlaybackState? get() = controller?.playbackState
    val transport: MediaController.TransportControls? get() = controller?.transportControls

    fun allowed(c: Context) = c.packageName in NotificationManagerCompat.getEnabledListenerPackages(c)

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = changed()
        override fun onMetadataChanged(metadata: MediaMetadata?) = changed()
        override fun onSessionDestroyed() { follow(null); changed() }
    }

    fun init(context: Context) {
        if (started || !allowed(context)) return
        val app = context.applicationContext
        val access = ComponentName(app, MediaAccess::class.java)
        val manager = app.getSystemService(MediaSessionManager::class.java)
        try {
            manager.addOnActiveSessionsChangedListener({ pick(app, it.orEmpty()) }, access, handler)
            started = true
            pick(app, manager.getActiveSessions(access))
        } catch (_: SecurityException) {  // access was withdrawn just now
        }
    }

    private fun pick(app: Context, all: List<MediaController>) {
        val others = all.filter { it.packageName != app.packageName }
        follow(others.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: others.firstOrNull())
        changed()
    }

    private fun follow(next: MediaController?) {
        if (next?.sessionToken == controller?.sessionToken && next != null) return
        controller?.unregisterCallback(callback)
        controller = next
        next?.registerCallback(callback, handler)
    }

    private fun changed() = listeners.forEach { it() }

    /** With no session to talk to, a media key still reaches the app that played last. */
    fun playPause(c: Context) {
        val t = transport ?: return key(c, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        if (state?.state == PlaybackState.STATE_PLAYING) t.pause() else t.play()
    }
    fun next(c: Context) = transport?.skipToNext() ?: key(c, KeyEvent.KEYCODE_MEDIA_NEXT)
    fun previous(c: Context) = transport?.skipToPrevious() ?: key(c, KeyEvent.KEYCODE_MEDIA_PREVIOUS)

    private fun key(c: Context, code: Int) {
        val audio = c.getSystemService(AudioManager::class.java)
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }
}
