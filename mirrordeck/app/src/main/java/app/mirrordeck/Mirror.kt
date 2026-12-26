package app.mirrordeck

import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.view.Display
import android.view.Surface
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Joins the two halves of a mirror: the screen capture (owned by [MirrorService]) and the
 * surface Android Auto lends us (owned by the car screen). Either can come and go first.
 * Main thread only.
 */
object Mirror {
    private class Car(val surface: Surface, val width: Int, val height: Int, val dpi: Int)

    private var car: Car? = null
    private var display: VirtualDisplay? = null
    val listeners = CopyOnWriteArraySet<() -> Unit>()

    val capturing get() = display != null
    val live get() = display != null && car != null

    /** Android 14+ allows one virtual display per consent, so it is kept and re-pointed, never recreated. */
    fun startCapture(projection: MediaProjection) {
        val c = car
        display = projection.createVirtualDisplay(
            "MirrorDeck", c?.width ?: 1280, c?.height ?: 720, c?.dpi ?: 160,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, c?.surface, null, null,
        )
        changed()
    }

    fun stopCapture() {
        val d = display ?: return
        display = null
        d.surface = null
        d.release()
        car?.let { SurfaceBlanker.blank(it.surface) }  // don't leave the last frame on the car screen
        changed()
    }

    fun attachCar(surface: Surface, width: Int, height: Int, dpi: Int) {
        if (width <= 0 || height <= 0) return
        car = Car(surface, width, height, dpi.coerceAtLeast(1))
        display?.apply {
            resize(width, height, dpi.coerceAtLeast(1))
            this.surface = surface
        }
        changed()
    }

    fun detachCar() {
        car = null
        display?.surface = null
        changed()
    }

    fun geometry(context: Context): MirrorGeometry? {
        val c = car ?: return null
        val size = Point()
        @Suppress("DEPRECATION")
        context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(size)
        return if (size.x > 0 && size.y > 0) MirrorGeometry(size.x, size.y, c.width, c.height) else null
    }

    private fun changed() = listeners.forEach { it() }
}
