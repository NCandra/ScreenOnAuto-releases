package app.mirrordeck

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import app.mirrordeck.databinding.ActivityMainBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import kotlin.concurrent.thread
import kotlin.reflect.KMutableProperty0

class MainActivity : AppCompatActivity() {
    private lateinit var ui: ActivityMainBinding
    private lateinit var prefs: Prefs
    private val refresh: () -> Unit = { render() }
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) openNotificationSettings()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        ui = ActivityMainBinding.inflate(layoutInflater)
        setContentView(ui.root)
        ViewCompat.setOnApplyWindowInsetsListener(ui.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        ui.toggle.setOnClickListener {
            if (Mirror.capturing) MirrorService.stop(this)
            else startActivity(Intent(this, ConsentActivity::class.java))
        }
        ui.permOverlay.setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:$packageName".toUri()))
        }
        ui.permTouch.setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        ui.permNotifications.setOnClickListener {
            if (Build.VERSION.SDK_INT >= 33 && !notificationsOn()) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            else openNotificationSettings()
        }

        bind(ui.optAutoStart, prefs::autoStart)
        bind(ui.optStopDisconnect, prefs::stopOnDisconnect)
        bind(ui.optKeepAwake, prefs::keepAwake)
        bind(ui.optLandscape, prefs::landscape)
        bind(ui.optAutoDim, prefs::autoDim)
        ui.launchApp.setOnClickListener { pickApp() }
    }

    override fun onStart() {
        super.onStart()
        Mirror.listeners.add(refresh)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onStop() {
        Mirror.listeners.remove(refresh)
        super.onStop()
    }

    private fun bind(view: MaterialSwitch, pref: KMutableProperty0<Boolean>) {
        view.isSaveEnabled = false
        view.isChecked = pref.get()
        view.setOnCheckedChangeListener { _, on -> pref.set(on) }
    }

    private fun render() {
        ui.status.setText(when {
            Mirror.live -> R.string.status_live
            Mirror.capturing -> R.string.status_waiting
            else -> R.string.status_idle
        })
        ui.toggle.setText(if (Mirror.capturing) R.string.action_stop else R.string.action_start)
        state(ui.permOverlayState, Settings.canDrawOverlays(this))
        state(ui.permTouchState, touchOn())
        state(ui.permNotificationsState, notificationsOn())
        val label = prefs.launchPackage?.let {
            try {
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(it, 0))
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        }
        ui.launchAppValue.text = label ?: getString(R.string.launch_none)
    }

    private fun state(view: TextView, on: Boolean) = view.setText(if (on) R.string.perm_on else R.string.perm_off)

    private fun notificationsOn() = NotificationManagerCompat.from(this).areNotificationsEnabled()

    private fun touchOn(): Boolean {
        val me = ComponentName(this, TouchService::class.java)
        return Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty().split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    private fun openNotificationSettings() = startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))

    private fun pickApp() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        thread {
            val apps = packageManager.queryIntentActivities(launcher, 0)
                .filter { it.activityInfo.packageName != packageName }
                .map { it.loadLabel(packageManager).toString() to it.activityInfo.packageName }
                .distinctBy { it.second }
                .sortedBy { it.first.lowercase() }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.opt_launch_app)
                    .setItems((listOf(getString(R.string.launch_none)) + apps.map { it.first }).toTypedArray()) { _, i ->
                        prefs.launchPackage = apps.getOrNull(i - 1)?.second
                        render()
                    }
                    .show()
            }
        }
    }
}
