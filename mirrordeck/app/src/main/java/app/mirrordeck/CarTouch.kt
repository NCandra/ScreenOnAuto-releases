package app.mirrordeck

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent

/**
 * Sends car-screen gestures to the phone, through Shizuku / root when that is switched on and
 * connected, otherwise through the accessibility service.
 */
object CarTouch {
    private const val FLING_MS = 100
    private const val LIFT_AFTER_MS = 120L
    private val handler = Handler(Looper.getMainLooper())
    private var down = false
    private var x = 0f
    private var y = 0f

    /** When the car last touched the phone, so that this does not count as someone using the phone. */
    var lastAt = 0L
        private set

    private fun direct(c: Context) = Prefs(c).directTouch && Privileged.ready

    fun available(c: Context) = direct(c) || TouchService.instance != null

    private fun mark(): Boolean {
        lastAt = SystemClock.uptimeMillis()
        return Mirror.live
    }

    fun tap(c: Context, carX: Float, carY: Float) {
        if (!mark()) return
        if (!direct(c)) { TouchService.instance?.tap(carX, carY); return }
        val (px, py) = Mirror.geometry()?.toPhone(carX, carY) ?: return
        lift()
        Privileged.call("tap $px $py")
    }

    /** [dx] / [dy] as Android Auto reports them: previous minus current finger position. */
    fun scroll(c: Context, dx: Float, dy: Float) {
        if (!mark()) return
        if (!direct(c)) { TouchService.instance?.scroll(dx, dy); return }
        val g = Mirror.geometry() ?: return
        if (!down) {
            down = true
            x = g.phoneW / 2f
            y = g.phoneH / 2f
            Privileged.call("down $x $y")
        }
        val (nx, ny) = g.clamp(x - g.dxToPhone(dx), y - g.dyToPhone(dy))
        if (nx == x && ny == y) return lift()  // at the edge: the next scroll starts from the middle again
        x = nx
        y = ny
        Privileged.call("move $x $y")
        handler.removeCallbacks(lifter)
        handler.postDelayed(lifter, LIFT_AFTER_MS)
    }

    fun fling(c: Context, vx: Float, vy: Float) {
        if (!mark()) return
        if (!direct(c)) { TouchService.instance?.fling(vx, vy); return }
        val g = Mirror.geometry() ?: return
        lift()
        val sx = g.phoneW / 2f
        val sy = g.phoneH / 2f
        val (ex, ey) = g.clamp(sx + g.dxToPhone(vx) * FLING_MS / 1000, sy + g.dyToPhone(vy) * FLING_MS / 1000)
        Privileged.call("swipe $sx $sy $ex $ey $FLING_MS")
    }

    fun scale(c: Context, focusX: Float, focusY: Float, factor: Float) {
        if (!mark() || factor <= 0f) return
        if (!direct(c)) { TouchService.instance?.scale(focusX, focusY, factor); return }
        val g = Mirror.geometry() ?: return
        lift()
        val (cx, cy) = g.toPhone(focusX, focusY) ?: (g.phoneW / 2f to g.phoneH / 2f)
        val from = g.phoneW * 0.15f
        val room = minOf(cx, g.phoneW - cx) - 1
        Privileged.call("pinch $cx $cy ${minOf(from, room)} ${minOf(from * factor.coerceIn(0.4f, 2.5f), room)} 80")
    }

    /** Back, Home or Recent apps. False when nothing is set up to do it. */
    fun key(c: Context, globalAction: Int): Boolean {
        mark()
        val code = when (globalAction) {
            AccessibilityService.GLOBAL_ACTION_BACK -> KeyEvent.KEYCODE_BACK
            AccessibilityService.GLOBAL_ACTION_HOME -> KeyEvent.KEYCODE_HOME
            else -> KeyEvent.KEYCODE_APP_SWITCH
        }
        if (Privileged.ready) Privileged.call("key $code")
        else return TouchService.instance?.performGlobalAction(globalAction) ?: false
        return true
    }

    private val lifter = Runnable { lift() }

    private fun lift() {
        handler.removeCallbacks(lifter)
        if (down) Privileged.call("up $x $y")
        down = false
    }
}
