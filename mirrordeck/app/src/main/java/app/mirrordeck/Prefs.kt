package app.mirrordeck

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

class Prefs(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var autoStart by flag("auto_start", false)
    var stopOnDisconnect by flag("stop_on_disconnect", true)
    var keepAwake by flag("keep_awake", true)
    var landscape by flag("landscape", false)
    var autoDim by flag("auto_dim", false)
    var launchPackage by text("launch_package")

    // Car picture
    var nightDim by number("night_dim", DIM_OFF)
    var nightStrength by number("night_strength", 50)
    var stretch by flag("stretch", false)
    var cropLeft by number("crop_left", 0)
    var cropTop by number("crop_top", 0)
    var cropRight by number("crop_right", 0)
    var cropBottom by number("crop_bottom", 0)
    val crop get() = Crop(cropLeft / 100f, cropTop / 100f, cropRight / 100f, cropBottom / 100f)

    fun shortcut(slot: Int): String? = sp.getString("shortcut_$slot", null)
    fun setShortcut(slot: Int, pkg: String?) = sp.edit { putString("shortcut_$slot", pkg) }
    val shortcuts get() = (0 until SHORTCUTS).mapNotNull(::shortcut).distinct()

    // Shizuku / root
    var backend by number("backend", BACKEND_OFF)
    var skipConsent by flag("skip_consent", false)
    var screenOff by flag("screen_off", false)
    var directTouch by flag("direct_touch", false)
    var matchCar by flag("match_car", false)
    var followNight by flag("follow_night", false)
    var fontPercent by number("font_percent", 0)      // 0 = leave alone
    var navMode by number("nav_mode", -1)             // -1 = leave alone
    var homeApp by text("home_app")                   // component, null = leave alone

    /** Shell command that puts the phone back as it was; written before anything is changed. */
    var undo: String
        get() = sp.getString("undo", "").orEmpty()
        set(v) = sp.edit(commit = true) { putString("undo", v) }

    private fun flag(key: String, default: Boolean) = pref({ getBoolean(key, default) }, { putBoolean(key, it) })
    private fun number(key: String, default: Int) = pref({ getInt(key, default) }, { putInt(key, it) })
    private fun text(key: String) = pref<String?>({ getString(key, null) }, { putString(key, it) })

    private fun <T> pref(read: SharedPreferences.() -> T, write: SharedPreferences.Editor.(T) -> Unit) =
        object : ReadWriteProperty<Prefs, T> {
            override fun getValue(thisRef: Prefs, property: KProperty<*>) = sp.read()
            override fun setValue(thisRef: Prefs, property: KProperty<*>, value: T) = sp.edit { write(value) }
        }

    companion object {
        const val SHORTCUTS = 4
        const val DIM_OFF = 0
        const val DIM_WITH_CAR = 1
        const val DIM_ALWAYS = 2
        const val BACKEND_OFF = 0
        const val BACKEND_SHIZUKU = 1
        const val BACKEND_ROOT = 2
    }
}
