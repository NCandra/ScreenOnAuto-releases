package app.mirrordeck

import android.content.Intent
import android.os.Bundle
import androidx.core.view.isVisible
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder

abstract class SubPage(private val title: Int) : SettingsPage() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        open(R.layout.activity_page)
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            setTitle(this@SubPage.title)
            setNavigationOnClickListener { finish() }
        }
        build()
    }

    protected abstract fun build()
}

class PictureActivity : SubPage(R.string.section_picture) {
    override fun build() {
        note(R.string.picture_note)
        val modes = resources.getStringArray(R.array.night_dim_modes)
        choice(R.string.night_dim, modes, { prefs.nightDim }) { prefs.nightDim = it; Mirror.relayout() }
        slider(R.string.night_strength, 10, 90, prefs::nightStrength)
        switch(R.string.stretch, prefs::stretch) { Mirror.relayout() }
        section(R.string.section_crop)
        slider(R.string.crop_left, 0, 40, prefs::cropLeft)
        slider(R.string.crop_top, 0, 40, prefs::cropTop)
        slider(R.string.crop_right, 0, 40, prefs::cropRight)
        slider(R.string.crop_bottom, 0, 40, prefs::cropBottom)
    }
}

class ShortcutsActivity : SubPage(R.string.page_shortcuts) {
    override fun build() {
        section(R.string.section_shortcuts)
        for (slot in 0 until Prefs.SHORTCUTS)
            appRow(getString(R.string.shortcut, slot + 1), { prefs.shortcut(slot) }) { prefs.setShortcut(slot, it) }
        note(R.string.shortcuts_note)
        section(R.string.section_start)
        appRow(getString(R.string.opt_launch_app), { prefs.launchPackage }) { prefs.launchPackage = it }
    }
}

class AdvancedActivity : SubPage(R.string.page_advanced) {
    override fun build() {
        switch(R.string.opt_stop_disconnect, prefs::stopOnDisconnect)
        switch(R.string.opt_landscape, prefs::landscape)
        note(R.string.overlay_needed)

        section(R.string.section_privileged)
        val undo = note(R.string.priv_undo)
        undo.setOnClickListener { PhoneTweaks.restore(this); undo.postDelayed(refresh, 1500) }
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

        section(R.string.section_tweaks)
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
}
