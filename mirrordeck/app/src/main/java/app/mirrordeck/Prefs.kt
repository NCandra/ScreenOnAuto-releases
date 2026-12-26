package app.mirrordeck

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

class Prefs(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var autoStart by flag("auto_start", false)
    var stopOnDisconnect by flag("stop_on_disconnect", true)
    var keepAwake by flag("keep_awake", true)
    var landscape by flag("landscape", false)
    var autoDim by flag("auto_dim", false)
    var launchPackage: String?
        get() = sp.getString("launch_package", null)
        set(v) = sp.edit { putString("launch_package", v) }

    private fun flag(key: String, default: Boolean) =
        object : kotlin.properties.ReadWriteProperty<Prefs, Boolean> {
            override fun getValue(thisRef: Prefs, property: kotlin.reflect.KProperty<*>) = sp.getBoolean(key, default)
            override fun setValue(thisRef: Prefs, property: kotlin.reflect.KProperty<*>, value: Boolean) =
                sp.edit { putBoolean(key, value) }
        }
}
