package app.mirrordeck

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import kotlin.concurrent.thread
import kotlin.reflect.KMutableProperty0

/** Building blocks for the app's pages: rows of switches, choices and sliders under headings. */
abstract class SettingsPage : AppCompatActivity() {
    protected val prefs by lazy { Prefs(this) }
    private lateinit var list: ViewGroup
    /** Re-reads everything on screen that can change behind the page's back. */
    protected val updates = mutableListOf<() -> Unit>()
    protected val refresh: () -> Unit = { updates.forEach { it() } }

    protected fun open(layout: Int) {
        Mirror.init(this)
        Privileged.init(this)
        setContentView(layout)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.frame)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        list = findViewById(R.id.list)
    }

    override fun onStart() {
        super.onStart()
        Mirror.listeners.add(refresh)
        Privileged.listeners.add(refresh)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onStop() {
        Mirror.listeners.remove(refresh)
        Privileged.listeners.remove(refresh)
        super.onStop()
    }

    private fun <V : View> add(layout: Int): V {
        @Suppress("UNCHECKED_CAST")
        val v = layoutInflater.inflate(layout, list, false) as V
        list.addView(v)
        return v
    }

    protected fun section(title: Int): View = add<TextView>(R.layout.row_section).apply { setText(title) }

    protected fun note(text: Int): TextView = add<TextView>(R.layout.row_note).apply { setText(text) }

    protected fun switch(title: Int, pref: KMutableProperty0<Boolean>, changed: (Boolean) -> Unit = {}) {
        val v = add<MaterialSwitch>(R.layout.row_switch)
        v.tag = pref.name
        v.setText(title)
        v.isChecked = pref.get()
        v.setOnCheckedChangeListener { _, on -> pref.set(on); changed(on) }
    }

    protected fun slider(title: Int, from: Int, to: Int, pref: KMutableProperty0<Int>) {
        val v = add<View>(R.layout.row_slider)
        val text = v.findViewById<TextView>(R.id.title)
        val s = v.findViewById<Slider>(R.id.slider)
        fun show() { text.text = getString(R.string.percent, getString(title), pref.get()) }
        s.valueFrom = from.toFloat()
        s.valueTo = to.toFloat()
        s.stepSize = 1f
        s.isTickVisible = false
        s.value = pref.get().coerceIn(from, to).toFloat()
        s.contentDescription = getString(title)
        s.addOnChangeListener { _, value, _ -> pref.set(value.toInt()); show(); Mirror.relayout() }
        show()
    }

    protected fun row(title: Int, note: Int?, value: () -> String, click: () -> Unit): View =
        row(getString(title), note, value, click)

    protected fun row(title: String, note: Int?, value: () -> String, click: () -> Unit): View {
        val v = add<View>(R.layout.row)
        v.findViewById<TextView>(R.id.title).text = title
        v.findViewById<TextView>(R.id.note).apply { if (note != null) setText(note) else isVisible = false }
        val shown = v.findViewById<TextView>(R.id.value)
        updates += { shown.text = value() }
        v.setOnClickListener { click() }
        return v
    }

    protected fun choice(title: Int, names: Array<String>, get: () -> Int, set: (Int) -> Unit) =
        row(title, null, { names[get()] }) { pick(title, names, set) }

    protected fun pick(title: Int, names: Array<String>, chosen: (Int) -> Unit) {
        MaterialAlertDialogBuilder(this).setTitle(title).setItems(names) { _, i -> chosen(i); refresh() }.show()
    }

    protected fun appRow(title: String, get: () -> String?, set: (String?) -> Unit) =
        row(title, null, { get()?.let(::label) ?: getString(R.string.launch_none) }) {
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pickApp(R.string.opt_pick_app, launcher, R.string.launch_none) { set(it?.packageName) }
        }

    protected fun pickApp(title: Int, intent: Intent, none: Int, set: (ComponentName?) -> Unit) {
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

    protected fun label(pkg: String): String? = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}
