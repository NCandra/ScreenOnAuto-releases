package app.mirrordeck

import android.annotation.SuppressLint
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import java.util.concurrent.TimeUnit

/**
 * The work that needs shell or root rights. Runs in a separate process started by Shizuku
 * ([PrivilegedService]) or by su ([RootMain]), never in the app itself, and takes one text command.
 */
@SuppressLint("PrivateApi", "BlockedPrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi")
class PrivilegedOps {
    private var downTime = 0L
    private var atX = 0f
    private var atY = 0f

    fun call(command: String): String = try {
        val a = command.split(' ')
        fun f(i: Int) = a[i].toFloat()
        when (a[0]) {
            "sh" -> shell(command.substring(3))
            "power" -> { displayPower(a[1] == "on"); "" }
            "key" -> { key(a[1].toInt()); "" }
            "tap" -> { touch(DOWN, f(1), f(2)); SystemClock.sleep(40); touch(UP, f(1), f(2)); "" }
            "down" -> { atX = f(1); atY = f(2); touch(DOWN, atX, atY); "" }
            "move" -> { move(f(1), f(2)); "" }
            "up" -> { touch(UP, f(1), f(2)); "" }
            "swipe" -> { swipe(f(1), f(2), f(3), f(4), a[5].toLong()); "" }
            "pinch" -> { pinch(f(1), f(2), f(3), f(4), a[5].toLong()); "" }
            else -> "error: unknown command"
        }
    } catch (e: Throwable) {
        "error: ${e.cause ?: e}"
    }

    private fun shell(cmd: String): String {
        val p = ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start()
        p.outputStream.close()
        val out = p.inputStream.bufferedReader().readText().trim()
        p.waitFor(5, TimeUnit.SECONDS)
        return out
    }

    // ---- input ----

    private val inputManager by lazy { service("input", "android.hardware.input.IInputManager") }
    private val injectMethod by lazy {
        inputManager.javaClass.getMethod("injectInputEvent", InputEvent::class.java, Int::class.java)
    }

    private fun inject(e: InputEvent) {
        if (injectMethod.invoke(inputManager, e, 0) != true) error("input was refused")
    }

    private fun key(code: Int) {
        val t = SystemClock.uptimeMillis()
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP))
            inject(KeyEvent(t, t, action, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD))
    }

    private fun touch(action: Int, vararg xy: Float) {
        val now = SystemClock.uptimeMillis()
        if (action == DOWN) downTime = now
        val n = xy.size / 2
        val ids = Array(n) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val at = Array(n) { i ->
            MotionEvent.PointerCoords().apply { x = xy[2 * i]; y = xy[2 * i + 1]; pressure = 1f; size = 1f }
        }
        val e = MotionEvent.obtain(downTime, now, action, n, ids, at, 0, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_TOUCHSCREEN, 0)
        try { inject(e) } finally { e.recycle() }
    }

    /** In small steps like a real finger: a scrolling view spends the first move on noticing the drag. */
    private fun move(x: Float, y: Float) {
        val fromX = atX
        val fromY = atY
        steps(15) { t -> touch(MotionEvent.ACTION_MOVE, fromX + (x - fromX) * t, fromY + (y - fromY) * t) }
        atX = x
        atY = y
    }

    private fun swipe(x: Float, y: Float, x2: Float, y2: Float, ms: Long) {
        touch(DOWN, x, y)
        steps(ms) { t -> touch(MotionEvent.ACTION_MOVE, x + (x2 - x) * t, y + (y2 - y) * t) }
        touch(UP, x2, y2)
    }

    /** Two fingers side by side around (cx, cy), moving from [from] to [to] pixels off the centre. */
    private fun pinch(cx: Float, cy: Float, from: Float, to: Float, ms: Long) {
        val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        touch(DOWN, cx - from, cy)
        touch(MotionEvent.ACTION_POINTER_DOWN or second, cx - from, cy, cx + from, cy)
        steps(ms) { t -> val d = from + (to - from) * t; touch(MotionEvent.ACTION_MOVE, cx - d, cy, cx + d, cy) }
        touch(MotionEvent.ACTION_POINTER_UP or second, cx - to, cy, cx + to, cy)
        touch(UP, cx - to, cy)
    }

    private fun steps(ms: Long, block: (Float) -> Unit) {
        val n = (ms / 10).toInt().coerceAtLeast(3)
        for (i in 1..n) { SystemClock.sleep(ms / n); block(i / n.toFloat()) }
    }

    // ---- display power: hidden APIs that moved between Android versions ----

    private fun displayPower(on: Boolean) {
        if (Build.VERSION.SDK_INT >= 35 && requestDisplayPower(on)) return
        val control = Class.forName("android.view.SurfaceControl")
        val token = displayToken(control) ?: error("no display token")
        control.getMethod("setDisplayPowerMode", IBinder::class.java, Int::class.java).invoke(null, token, if (on) 2 else 0)
    }

    private fun requestDisplayPower(on: Boolean): Boolean {
        val dm = service("display", "android.hardware.display.IDisplayManager")
        val m = dm.javaClass.methods.firstOrNull { it.name == "requestDisplayPower" } ?: return false
        // Android 15 takes a boolean, later builds a Display.STATE_* value.
        val state: Any = if (m.parameterTypes[1] == Boolean::class.java) on else if (on) 2 else 1
        return m.invoke(dm, 0, state) as? Boolean ?: true
    }

    private fun displayToken(control: Class<*>): IBinder? {
        if (Build.VERSION.SDK_INT < 29)
            return control.getMethod("getBuiltInDisplay", Int::class.java).invoke(null, 0) as IBinder?
        val holder = if (Build.VERSION.SDK_INT >= 34) serverDisplayControl else control
        val ids = holder.getMethod("getPhysicalDisplayIds").invoke(null) as LongArray
        return holder.getMethod("getPhysicalDisplayToken", Long::class.java).invoke(null, ids[0]) as IBinder?
    }

    /** Android 14 moved the display tokens into the system server's own classes. Its library loads only once. */
    private val serverDisplayControl: Class<*> by lazy {
        val factory = Class.forName("com.android.internal.os.ClassLoaderFactory")
        val loader = factory.getDeclaredMethod("createClassLoader", String::class.java, String::class.java,
            String::class.java, ClassLoader::class.java, Int::class.java, Boolean::class.java, String::class.java)
            .invoke(null, "/system/framework/services.jar", null, null,
                ClassLoader.getSystemClassLoader(), 0, true, null) as ClassLoader
        val c = loader.loadClass("com.android.server.display.DisplayControl")
        Runtime::class.java.getDeclaredMethod("loadLibrary0", Class::class.java, String::class.java)
            .apply { isAccessible = true }.invoke(Runtime.getRuntime(), c, "android_servers")
        c
    }

    private fun service(name: String, type: String): Any {
        val binder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java).invoke(null, name) as IBinder
        return Class.forName("$type\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!
    }

    private companion object {
        const val DOWN = MotionEvent.ACTION_DOWN
        const val UP = MotionEvent.ACTION_UP
    }
}
