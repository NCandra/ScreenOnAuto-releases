package app.mirrordeck

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams

/**
 * An invisible 1×1 window that keeps the phone awake, locks rotation and lowers the
 * backlight. The backlight is not part of the captured picture, so the mirror stays bright.
 */
class PhoneOverlay(private val context: Context) {
    private val prefs = Prefs(context)
    private val wm = context.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val dim = Runnable { brightness(DIMMED) }
    private var view: View? = null
    private val params = LayoutParams(
        1, 1, LayoutParams.TYPE_APPLICATION_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL or LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.START }

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (view != null || !Settings.canDrawOverlays(context)) return
        if (!prefs.keepAwake && !prefs.landscape && !prefs.autoDim) return
        if (prefs.keepAwake) params.flags = params.flags or LayoutParams.FLAG_KEEP_SCREEN_ON
        if (prefs.landscape) params.screenOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val v = View(context)
        v.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_OUTSIDE || e.actionMasked == MotionEvent.ACTION_DOWN) restartDimTimer()
            false
        }
        wm.addView(v, params)
        view = v
        restartDimTimer()
    }

    fun hide() {
        handler.removeCallbacks(dim)
        view?.let(wm::removeView)
        view = null
    }

    private fun restartDimTimer() {
        handler.removeCallbacks(dim)
        if (!prefs.autoDim) return
        brightness(LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
        handler.postDelayed(dim, DIM_AFTER_MS)
    }

    private fun brightness(value: Float) {
        val v = view ?: return
        if (params.screenBrightness == value) return
        params.screenBrightness = value
        wm.updateViewLayout(v, params)
    }

    private companion object {
        const val DIMMED = 0.01f
        const val DIM_AFTER_MS = 30_000L
    }
}
