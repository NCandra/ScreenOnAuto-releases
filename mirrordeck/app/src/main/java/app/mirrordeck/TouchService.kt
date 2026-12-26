package app.mirrordeck

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import kotlin.math.max

/**
 * Replays car-screen gestures on the phone. Android Auto reports scrolls as a stream of
 * distances, so they are played as one long finger stroke that is extended as they arrive.
 */
class TouchService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var stroke: StrokeDescription? = null
    private var x = 0f
    private var y = 0f
    private var pendingX = 0f
    private var pendingY = 0f
    private var pendingScale = 1f
    private var busy = false
    private var newest = 0
    private val lift = Runnable { liftFinger() }

    override fun onServiceConnected() {
        instance = this
        Diary.note("touch service on")
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
    override fun onDestroy() {
        if (instance === this) instance = null
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    fun tap(carX: Float, carY: Float) {
        val (px, py) = Mirror.geometry()?.toPhone(carX, carY) ?: return
        reset()
        play(StrokeDescription(path(px, py), 0, TAP_MS))
    }

    /** [dx] / [dy] as Android Auto reports them: previous minus current finger position. */
    fun scroll(dx: Float, dy: Float) {
        val g = Mirror.geometry() ?: return
        pendingX -= g.dxToPhone(dx)
        pendingY -= g.dyToPhone(dy)
        if (!busy) pump()
    }

    fun fling(vx: Float, vy: Float) {
        val g = Mirror.geometry() ?: return
        reset()
        val (sx, sy) = g.phoneW / 2f to g.phoneH / 2f
        val (ex, ey) = g.clamp(sx + g.dxToPhone(vx) * FLING_MS / 1000f, sy + g.dyToPhone(vy) * FLING_MS / 1000f)
        play(StrokeDescription(path(sx, sy, ex, ey), 0, FLING_MS))
    }

    fun scale(focusX: Float, focusY: Float, factor: Float) {
        val g = Mirror.geometry() ?: return
        if (factor <= 0f) return
        if (stroke != null) reset()
        pendingScale *= factor
        if (busy) return
        val (cx, cy) = g.toPhone(focusX, focusY) ?: (g.phoneW / 2f to g.phoneH / 2f)
        val from = max(1f, g.phoneW * 0.15f)
        val to = from * pendingScale.coerceIn(0.4f, 2.5f)
        pendingScale = 1f
        fun finger(side: Int): StrokeDescription {
            val (ax, ay) = g.clamp(cx + side * from, cy)
            val (bx, by) = g.clamp(cx + side * to, cy)
            return StrokeDescription(path(ax, ay, bx, by), 0, PINCH_MS)
        }
        play(finger(-1), finger(1))
    }

    private fun pump() {
        handler.removeCallbacks(lift)
        val g = Mirror.geometry() ?: return reset()
        val last = stroke
        if (last == null) {
            x = g.phoneW / 2f
            y = g.phoneH / 2f
        }
        val (nx, ny) = g.clamp(x + pendingX, y + pendingY)
        if (last != null && nx == x && ny == y) {  // finger is at the edge: lift, then start again from the middle
            liftFinger()
            return
        }
        pendingX -= nx - x
        pendingY -= ny - y
        val p = path(x, y, nx, ny)
        x = nx
        y = ny
        val next = last?.continueStroke(p, 0, STEP_MS, true) ?: StrokeDescription(p, 0, STEP_MS, true)
        stroke = next
        play(next)
    }

    private fun liftFinger() {
        val last = stroke ?: return
        stroke = null
        play(last.continueStroke(path(x, y), 0, 1, false))
    }

    private fun play(vararg strokes: StrokeDescription) {
        val gesture = GestureDescription.Builder().apply { strokes.forEach(::addStroke) }.build()
        val id = ++newest
        busy = dispatchGesture(gesture, object : GestureResultCallback() {
            // A gesture that replaces another cancels it; that late callback must not touch the new one.
            override fun onCompleted(g: GestureDescription?) {
                if (id != newest) return
                busy = false
                if (pendingX != 0f || pendingY != 0f) pump()
                else if (stroke != null) handler.postDelayed(lift, LIFT_AFTER_MS)
            }

            override fun onCancelled(g: GestureDescription?) {
                if (id != newest) return
                busy = false
                reset()
            }
        }, handler)
        if (!busy) reset()
    }

    private fun reset() {
        handler.removeCallbacks(lift)
        stroke = null
        pendingX = 0f
        pendingY = 0f
        pendingScale = 1f
    }

    private fun path(x: Float, y: Float, toX: Float = x, toY: Float = y) = Path().apply {
        moveTo(x, y)
        if (toX != x || toY != y) lineTo(toX, toY)
    }

    companion object {
        private const val TAP_MS = 50L
        private const val STEP_MS = 40L
        private const val FLING_MS = 100L
        private const val PINCH_MS = 80L
        private const val LIFT_AFTER_MS = 120L

        /** Set while the user has the service switched on. */
        var instance: TouchService? = null
            private set
    }
}
