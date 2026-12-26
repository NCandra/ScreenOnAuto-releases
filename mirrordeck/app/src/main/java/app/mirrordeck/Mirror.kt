package app.mirrordeck

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Surface
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Joins the two halves of a mirror: the screen capture (owned by [MirrorService]) and the
 * surface Android Auto lends us (owned by a car screen). Either can come and go first.
 * Main thread only.
 */
@SuppressLint("StaticFieldLeak")  // application context only
object Mirror {
    private class Car(val owner: Any, val width: Int, val height: Int, var area: Area)

    private lateinit var app: Context
    private val renderer by lazy { Renderer() }
    private var car: Car? = null
    private var display: VirtualDisplay? = null
    private var phone = Point()
    val listeners = CopyOnWriteArraySet<() -> Unit>()

    val capturing get() = display != null
    val live get() = display != null && car != null
    /** Size of the part of the car screen the mirror may use. */
    val carArea get() = car?.area
    val carOwner get() = car?.owner

    /** Whether the car is in night mode. */
    var carDark = false
        set(v) { field = v; relayout() }

    fun init(context: Context) { app = context.applicationContext }

    private val displays by lazy { app.getSystemService(DisplayManager::class.java) }
    private val onDisplay = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) = Unit
        override fun onDisplayRemoved(id: Int) = Unit
        override fun onDisplayChanged(id: Int) {
            if (id == Display.DEFAULT_DISPLAY && phoneSize() != phone) followPhone()
        }
    }

    /** Android 14+ allows one virtual display per consent, so it is resized, never recreated. */
    fun startCapture(projection: MediaProjection) {
        phone = phoneSize()
        val (w, h) = MirrorGeometry.captureSize(phone.x, phone.y)
        Diary.note("capture starts, phone ${phone.x}x${phone.y}, picture ${w}x$h")
        val input = renderer.openInput(w, h)
        display = projection.createVirtualDisplay("MirrorDeck", w, h, DPI,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, input, null, null)
        displays.registerDisplayListener(onDisplay, Handler(Looper.getMainLooper()))
        relayout()
        changed()
    }

    fun stopCapture() {
        val d = display ?: return
        display = null
        Diary.note("capture stops")
        displays.unregisterDisplayListener(onDisplay)
        d.release()
        renderer.closeInput()  // also blanks the car, so the last frame does not stay there
        changed()
    }

    /** The newest car screen wins; an older one's [detachCar] is then ignored. */
    fun attachCar(owner: Any, surface: Surface, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        try {
            renderer.setOutput(surface, height)
        } catch (e: Exception) {
            Diary.note("cannot draw on the car surface ${width}x$height", e)
            return
        }
        Diary.note("car surface ${width}x$height from ${owner.javaClass.simpleName}")
        car = Car(owner, width, height, Area(0f, 0f, width.toFloat(), height.toFloat()))
        relayout()
        changed()
        if (owner !== TestPreview) TestPreview.hide(app)  // a real car takes over from the test
    }

    fun setCarArea(owner: Any, area: Area) {
        val c = car ?: return
        if (c.owner !== owner || area.width < 1 || area.height < 1 || c.area == area) return
        c.area = area
        relayout()
        changed()
    }

    fun detachCar(owner: Any) {
        if (car?.owner !== owner) return
        car = null
        Diary.note("car surface gone")
        renderer.clearOutput()
        changed()
    }

    fun geometry(): MirrorGeometry? {
        val c = car ?: return null
        val size = phoneSize()
        val prefs = Prefs(app)
        return if (size.x > 0 && size.y > 0) MirrorGeometry(size.x, size.y, c.area, prefs.crop, prefs.stretch) else null
    }

    /** Call after a picture setting changed. */
    fun relayout() {
        val g = geometry() ?: return
        renderer.setLayout(Renderer.Layout(g.dest, g.crop, brightness(Prefs(app), carDark)))
    }

    internal fun brightness(prefs: Prefs, dark: Boolean): Float = when (prefs.nightDim) {
        Prefs.DIM_ALWAYS -> 1 - prefs.nightStrength / 100f
        Prefs.DIM_WITH_CAR -> if (dark) 1 - prefs.nightStrength / 100f else 1f
        else -> 1f
    }

    private fun followPhone() {
        phone = phoneSize()
        val (w, h) = MirrorGeometry.captureSize(phone.x, phone.y)
        renderer.resizeInput(w, h)
        display?.resize(w, h, DPI)
        relayout()
    }

    private fun phoneSize() = Point().also {
        @Suppress("DEPRECATION")
        displays.getDisplay(Display.DEFAULT_DISPLAY).getRealSize(it)
    }

    private fun changed() = listeners.forEach { it() }

    private const val DPI = 160
}
