package app.mirrordeck

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import kotlin.concurrent.thread
import kotlin.reflect.KMutableProperty0

class MainActivity : AppCompatActivity() {
    private lateinit var prefs: Prefs
    private lateinit var list: LinearLayout
    /** Re-reads everything on screen that can change behind the page's back. */
    private val updates = mutableListOf<() -> Unit>()
    private val refresh: () -> Unit = { updates.forEach { it() } }
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) openNotificationSettings()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        Mirror.init(this)
        Privileged.init(this)
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        list = findViewById(R.id.list)
        header()
        permissions()
        options()
        picture()
        shortcuts()
        privileged()
        note(R.string.overlay_needed)
        note(R.string.safety)
    }

    override fun onStart() {
        super.onStart()
        Mirror.listeners.add(refresh)
        Privileged.listeners.add(refresh)
    }

    override fun onResume() {
        super.onResume()
        MediaControl.init(this)
        refresh()
    }

    override fun onStop() {
        Mirror.listeners.remove(refresh)
        Privileged.listeners.remove(refresh)
        super.onStop()
    }

    // ---- the page ----

    private fun header() {
        val status = findViewById<TextView>(R.id.status)
        val toggle = findViewById<TextView>(R.id.toggle)
        toggle.setOnClickListener {
            if (Mirror.capturing) MirrorService.stop(this)
            else startActivity(Intent(this, ConsentActivity::class.java))
        }
        updates += {
            status.setText(when {
                Mirror.live -> R.string.status_live
                Mirror.capturing -> R.string.status_waiting
                else -> R.string.status_idle
            })
            toggle.setText(if (Mirror.capturing) R.string.action_stop else R.string.action_start)
        }
    }

    private fun permissions() {
        section(R.string.section_permissions)
        fun permission(title: Int, why: Int, on: () -> Boolean, open: () -> Unit) =
            row(title, why, { getString(if (on()) R.string.perm_on else R.string.perm_off) }, open)
        permission(R.string.perm_overlay, R.string.perm_overlay_why, { Settings.canDrawOverlays(this) }) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:$packageName".toUri()))
        }
        permission(R.string.perm_touch, R.string.perm_touch_why, ::touchOn) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        permission(R.string.perm_media, R.string.perm_media_why, { MediaControl.allowed(this) }) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        permission(R.string.perm_notifications, R.string.perm_notifications_why, ::notificationsOn) {
            if (Build.VERSION.SDK_INT >= 33 && !notificationsOn()) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            else openNotificationSettings()
        }
    }

    private fun options() {
        section(R.string.section_options)
        switch(R.string.opt_auto_start, prefs::autoStart)
        switch(R.string.opt_stop_disconnect, prefs::stopOnDisconnect)
        switch(R.string.opt_keep_awake, prefs::keepAwake)
        switch(R.string.opt_landscape, prefs::landscape)
        switch(R.string.opt_auto_dim, prefs::autoDim)
        appRow(getString(R.string.opt_launch_app), { prefs.launchPackage }) { prefs.launchPackage = it }
    }

    private fun picture() {
        section(R.string.section_picture)
        val modes = resources.getStringArray(R.array.night_dim_modes)
        choice(R.string.night_dim, modes, { prefs.nightDim }) { prefs.nightDim = it; Mirror.relayout() }
        slider(R.string.night_strength, 10, 90, prefs::nightStrength)
        switch(R.string.stretch, prefs::stretch) { Mirror.relayout() }
        slider(R.string.crop_left, 0, 40, prefs::cropLeft)
        slider(R.string.crop_top, 0, 40, prefs::cropTop)
        slider(R.string.crop_right, 0, 40, prefs::cropRight)
        slider(R.string.crop_bottom, 0, 40, prefs::cropBottom)
    }

    private fun shortcuts() {
        section(R.string.section_shortcuts)
        for (slot in 0 until Prefs.SHORTCUTS)
            appRow(getString(R.string.shortcut, slot + 1), { prefs.shortcut(slot) }) { prefs.setShortcut(slot, it) }
    }

    private fun privileged() {
        section(R.string.section_privileged)
        val undo = note(R.string.priv_undo)
        undo.setOnClickListener { PhoneTweaks.restore(this) ; undo.postDelayed(refresh, 1500) }
        updates += { undo.isVisible = !Mirror.capturing && prefs.undo.isNotEmpty() }

        val names = arrayOf(getString(R.string.priv_off), getString(R.string.priv_shizuku), getString(R.string.priv_root))
        row(R.string.priv_status, null, {
            if (prefs.backend == Prefs.BACKEND_OFF) names[0]
            else names[prefs.backend] + " – " + getString(if (Privileged.ready) R.string.priv_on else R.string.priv_waiting)
        }) {
            pick(R.string.priv_status, names) { i ->
                if (i == Prefs.BACKEND_OFF) Privileged.disconnect()
                else if (!Privileged.connect(i))
                    MaterialAlertDialogBuilder(this).setMessage(R.string.priv_no_shizuku)
                        .setPositiveButton(android.R.string.ok, null).show()
            }
        }
        switch(R.string.skip_consent, prefs::skipConsent) { PhoneTweaks.setSkipConsent(this, it) }
        switch(R.string.screen_off, prefs::screenOff)
        switch(R.string.direct_touch, prefs::directTouch)
        note(R.string.priv_note)
        switch(R.string.match_car, prefs::matchCar)
        switch(R.string.follow_night, prefs::followNight)
        val sizes = intArrayOf(0, 85, 100, 115, 130, 150)
        val sizeNames = sizes.map { if (it == 0) getString(R.string.unchanged) else "$it%" }.toTypedArray()
        choice(R.string.font_size, sizeNames, { sizes.indexOf(prefs.fontPercent).coerceAtLeast(0) }) { prefs.fontPercent = sizes[it] }
        val nav = arrayOf(getString(R.string.unchanged)) + resources.getStringArray(R.array.nav_modes)
        choice(R.string.nav_mode, nav, { prefs.navMode + 1 }) { prefs.navMode = it - 1 }
        row(R.string.home_app, null, {
            prefs.homeApp?.let { label(it.substringBefore('/')) } ?: getString(R.string.unchanged)
        }) {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            pickApp(R.string.home_app, home, R.string.unchanged) { prefs.homeApp = it?.flattenToString() }
        }
    }

    // ---- building blocks ----

    private fun <V : View> add(layout: Int): V {
        @Suppress("UNCHECKED_CAST")
        val v = layoutInflater.inflate(layout, list, false) as V
        list.addView(v)
        return v
    }

    private fun section(title: Int) = add<TextView>(R.layout.row_section).setText(title)

    private fun note(text: Int): TextView = add<TextView>(R.layout.row_note).apply { setText(text) }

    private fun switch(title: Int, pref: KMutableProperty0<Boolean>, changed: (Boolean) -> Unit = {}) {
        val v = add<MaterialSwitch>(R.layout.row_switch)
        v.tag = pref.name
        v.setText(title)
        v.isChecked = pref.get()
        v.setOnCheckedChangeListener { _, on -> pref.set(on); changed(on) }
    }

    private fun slider(title: Int, from: Int, to: Int, pref: KMutableProperty0<Int>) {
        val v = add<View>(R.layout.row_slider)
        val text = v.findViewById<TextView>(R.id.title)
        val s = v.findViewById<Slider>(R.id.slider)
        fun show() { text.text = getString(R.string.percent, getString(title), pref.get()) }
        s.valueFrom = from.toFloat()
        s.valueTo = to.toFloat()
        s.stepSize = 1f
        s.value = pref.get().coerceIn(from, to).toFloat()
        s.contentDescription = getString(title)
        s.addOnChangeListener { _, value, _ -> pref.set(value.toInt()); show(); Mirror.relayout() }
        show()
    }

    private fun row(title: Int, note: Int?, value: () -> String, click: () -> Unit) =
        row(getString(title), note, value, click)

    private fun row(title: String, note: Int?, value: () -> String, click: () -> Unit) {
        val v = add<View>(R.layout.row)
        v.findViewById<TextView>(R.id.title).text = title
        v.findViewById<TextView>(R.id.note).apply { if (note != null) setText(note) else isVisible = false }
        val shown = v.findViewById<TextView>(R.id.value)
        updates += { shown.text = value() }
        v.setOnClickListener { click() }
    }

    private fun choice(title: Int, names: Array<String>, get: () -> Int, set: (Int) -> Unit) =
        row(title, null, { names[get()] }) { pick(title, names, set) }

    private fun pick(title: Int, names: Array<String>, chosen: (Int) -> Unit) {
        MaterialAlertDialogBuilder(this).setTitle(title).setItems(names) { _, i -> chosen(i); refresh() }.show()
    }

    private fun appRow(title: String, get: () -> String?, set: (String?) -> Unit) =
        row(title, null, { get()?.let(::label) ?: getString(R.string.launch_none) }) {
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pickApp(R.string.opt_pick_app, launcher, R.string.launch_none) { set(it?.packageName) }
        }

    private fun pickApp(title: Int, intent: Intent, none: Int, set: (ComponentName?) -> Unit) {
        thread {
            val apps = packageManager.queryIntentActivities(intent, 0)
                .map { it.activityInfo }
                .filter { it.packageName != packageName }
                .map { it.applicationInfo.loadLabel(packageManager).toString() to ComponentName(it.packageName, it.name) }
                .distinctBy { it.second.packageName }
                .sortedBy { it.first.lowercase() }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                pick(title, (listOf(getString(none)) + apps.map { it.first }).toTypedArray()) { i ->
                    set(apps.getOrNull(i - 1)?.second)
                }
            }
        }
    }

    private fun label(pkg: String): String? = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun notificationsOn() = NotificationManagerCompat.from(this).areNotificationsEnabled()

    private fun touchOn(): Boolean {
        val me = ComponentName(this, TouchService::class.java)
        return Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty().split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    private fun openNotificationSettings() = startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
}
