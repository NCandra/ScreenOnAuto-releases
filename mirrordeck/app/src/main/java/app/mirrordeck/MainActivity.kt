package app.mirrordeck

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class MainActivity : SettingsPage() {
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) openNotificationSettings()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        open(R.layout.activity_main)
        header()
        permissions()
        section(R.string.section_options)
        switch(R.string.opt_auto_start, prefs::autoStart)
        switch(R.string.opt_keep_awake, prefs::keepAwake)
        switch(R.string.opt_auto_dim, prefs::autoDim)
        section(R.string.section_more)
        page(R.string.section_picture, R.string.picture_why, PictureActivity::class.java)
        page(R.string.page_shortcuts, R.string.shortcuts_why, ShortcutsActivity::class.java)
        page(R.string.page_advanced, R.string.advanced_why, AdvancedActivity::class.java)
        section(R.string.section_help)
        row(R.string.test_title, R.string.test_why, { "" }, ::test).tag = "test"
        row(R.string.report_title, R.string.report_why, { "" }, ::report).tag = "report"
        note(R.string.overlay_needed)
        note(R.string.safety)
    }

    override fun onResume() {
        super.onResume()
        MediaControl.init(this)
    }

    private fun header() {
        val status = findViewById<TextView>(R.id.status)
        val toggle = findViewById<TextView>(R.id.toggle)
        toggle.setOnClickListener {
            if (Mirror.capturing) MirrorService.stop(this)
            else startActivity(Intent(this, ConsentActivity::class.java))
        }
        updates += {
            status.setText(when {
                TestPreview.shown -> R.string.status_test
                Mirror.live -> R.string.status_live
                Mirror.capturing -> R.string.status_waiting
                else -> R.string.status_idle
            })
            toggle.setText(if (Mirror.capturing) R.string.action_stop else R.string.action_start)
        }
    }

    /** Only what is still missing; the whole section goes away once everything is set up. */
    private fun permissions() {
        val title = section(R.string.section_permissions)
        val missing = mutableListOf<() -> Boolean>()
        fun permission(name: Int, why: Int, on: () -> Boolean, open: () -> Unit) {
            val v = row(name, why, { getString(R.string.perm_off) }, open)
            missing += { !on() }
            updates += { v.isVisible = !on() }
        }
        permission(R.string.perm_overlay, R.string.perm_overlay_why, { Settings.canDrawOverlays(this) }, ::openOverlaySettings)
        permission(R.string.perm_touch, R.string.perm_touch_why, ::touchOn) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        permission(R.string.perm_media, R.string.perm_media_why, { MediaControl.allowed(this) }) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        permission(R.string.perm_notifications, R.string.perm_notifications_why, ::notificationsOn) {
            if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            else openNotificationSettings()
        }
        val hint = note(R.string.perm_hint)
        hint.setOnClickListener { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())) }
        updates += {
            val any = missing.any { it() }
            title.isVisible = any
            hint.isVisible = any && Build.VERSION.SDK_INT >= 33
        }
    }

    private fun page(title: Int, why: Int, to: Class<*>): View =
        row(title, why, { "›" }) { startActivity(Intent(this, to)) }

    private fun test() {
        when {
            !Settings.canDrawOverlays(this) -> MaterialAlertDialogBuilder(this)
                .setTitle(R.string.test_title)
                .setMessage(R.string.test_needs_overlay)
                .setPositiveButton(R.string.perm_off) { _, _ -> openOverlaySettings() }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            Mirror.live && !TestPreview.shown -> MaterialAlertDialogBuilder(this)
                .setMessage(R.string.test_car_connected)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            Mirror.capturing -> { TestPreview.show(this); refresh() }
            else -> {
                TestPreview.wanted = true
                startActivity(Intent(this, ConsentActivity::class.java))
            }
        }
    }

    /** Shows the whole report first: nothing is sent that the user has not been able to read. */
    private fun report() {
        val text = Diary.report(this)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.report_title)
            .setMessage(text)
            .setPositiveButton(R.string.report_share) { _, _ ->
                startActivity(Intent.createChooser(
                    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun openOverlaySettings() =
        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:$packageName".toUri()))

    private fun notificationsOn() = NotificationManagerCompat.from(this).areNotificationsEnabled()

    private fun touchOn(): Boolean {
        val me = ComponentName(this, TouchService::class.java)
        return Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty().split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    private fun openNotificationSettings() = startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
}
