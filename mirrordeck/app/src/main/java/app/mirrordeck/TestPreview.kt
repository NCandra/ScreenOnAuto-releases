package app.mirrordeck

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.TextView
import kotlin.math.abs

/**
 * Test mode: a small floating window that plays the part of the car's screen, so that mirroring and
 * touch can be tried without a car. It is a secure window, so the mirror shows it as a black box
 * instead of a picture within a picture without end. Main thread only.
 */
@SuppressLint("StaticFieldLeak")  // cleared in hide(), and uses the application context
object TestPreview {
    /** Show the preview as soon as mirroring starts. */
    var wanted = false
    private var root: View? = null
    internal var texture: TextureView? = null
        private set
    val shown get() = root != null

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    fun show(context: Context) {
        wanted = false
        val app = context.applicationContext
        if (shown || !Settings.canDrawOverlays(app)) return
        val wm = app.getSystemService(WindowManager::class.java)
        val screen = app.resources.displayMetrics
        val width = minOf(screen.widthPixels, screen.heightPixels) * 9 / 10
        val view = LayoutInflater.from(app).inflate(R.layout.test_preview, null)
        val params = LayoutParams(
            width, LayoutParams.WRAP_CONTENT, LayoutParams.TYPE_APPLICATION_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_SECURE or LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = screen.heightPixels / 2
        }

        var grabY = 0f
        view.findViewById<TextView>(R.id.bar).setOnTouchListener { _, e ->  // drag up and down
            if (e.actionMasked == MotionEvent.ACTION_DOWN) grabY = e.rawY - params.y
            if (e.actionMasked == MotionEvent.ACTION_MOVE) {
                params.y = (e.rawY - grabY).toInt().coerceAtLeast(0)
                wm.updateViewLayout(view, params)
            }
            true
        }
        view.findViewById<View>(R.id.close).setOnClickListener { MirrorService.stop(app) }

        val t = view.findViewById<TextureView>(R.id.car)
        t.layoutParams.height = width * 9 / 16
        t.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) =
                Mirror.attachCar(TestPreview, Surface(st), w, h)
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) =
                Mirror.attachCar(TestPreview, Surface(st), w, h)
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                Mirror.detachCar(TestPreview)
                return true
            }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
        }
        var downX = 0f
        var downY = 0f
        t.setOnTouchListener { v, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN) { downX = e.x; downY = e.y }
            val slop = 12 * screen.density
            if (e.actionMasked == MotionEvent.ACTION_UP && abs(e.x - downX) < slop && abs(e.y - downY) < slop) {
                val x = e.x
                val y = e.y
                // After the real finger has left: Android drops injected touches that overlap it.
                v.postDelayed({ tap(app, view, x, y) }, 150)
            }
            true
        }
        wm.addView(view, params)
        root = view
        texture = t
        Diary.note("test preview shown")
    }

    fun hide(context: Context) {
        wanted = false
        val view = root ?: return
        root = null
        texture = null
        context.applicationContext.getSystemService(WindowManager::class.java).removeViewImmediate(view)
        Mirror.detachCar(this)
    }

    private fun tap(app: Context, window: View, x: Float, y: Float) {
        if (Mirror.carOwner !== this) return
        val (px, py) = Mirror.geometry()?.toPhone(x, y) ?: return
        val at = IntArray(2)
        window.getLocationOnScreen(at)
        // A tap on the black box would come straight back here, again and again.
        if (Rect(at[0], at[1], at[0] + window.width, at[1] + window.height).contains(px.toInt(), py.toInt())) return
        if (!CarTouch.available(app)) window.findViewById<TextView>(R.id.bar).apply {
            setText(R.string.test_touch_off)
            setTextColor(Color.YELLOW)
        }
        CarTouch.tap(app, x, y)
    }
}
