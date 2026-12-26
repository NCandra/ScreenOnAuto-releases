package app.mirrordeck

import kotlin.math.min
import kotlin.math.roundToInt

/** Fractions (0..1) cut off each edge of the phone picture. */
data class Crop(val left: Float = 0f, val top: Float = 0f, val right: Float = 0f, val bottom: Float = 0f)

/** Part of the car surface, in pixels, origin top-left. */
data class Area(val left: Float, val top: Float, val width: Float, val height: Float)

/**
 * Where the (cropped) phone picture sits inside [area] of the car surface: scaled to fit and
 * centred with black bars, or stretched over all of it. Used both to draw and to map touches back.
 */
data class MirrorGeometry(
    val phoneW: Int, val phoneH: Int, val area: Area,
    val crop: Crop = Crop(), val stretch: Boolean = false,
) {
    private val cutW = phoneW * (1 - crop.left - crop.right)
    private val cutH = phoneH * (1 - crop.top - crop.bottom)
    private val fit = min(area.width / cutW, area.height / cutH)
    private val scaleX = if (stretch) area.width / cutW else fit
    private val scaleY = if (stretch) area.height / cutH else fit

    /** The picture's place on the car surface. */
    val dest = Area(
        area.left + (area.width - cutW * scaleX) / 2f, area.top + (area.height - cutH * scaleY) / 2f,
        cutW * scaleX, cutH * scaleY,
    )

    /** Car-surface point to phone pixel, or null when it falls outside the picture. */
    fun toPhone(x: Float, y: Float): Pair<Float, Float>? {
        val dx = x - dest.left
        val dy = y - dest.top
        if (dx < 0 || dy < 0 || dx >= dest.width || dy >= dest.height) return null
        return (phoneW * crop.left + dx / scaleX) to (phoneH * crop.top + dy / scaleY)
    }

    fun dxToPhone(d: Float): Float = d / scaleX
    fun dyToPhone(d: Float): Float = d / scaleY

    /** Keeps a gesture point on the phone screen and off the edges that trigger system gestures. */
    fun clamp(x: Float, y: Float): Pair<Float, Float> {
        val mx = phoneW * EDGE
        val my = phoneH * EDGE
        return x.coerceIn(mx, phoneW - mx) to y.coerceIn(my, phoneH - my)
    }

    companion object {
        private const val EDGE = 0.08f

        /** Capture size: the phone's shape, with the long side at most [max] pixels. */
        fun captureSize(w: Int, h: Int, max: Int = 1920): Pair<Int, Int> {
            val s = min(1f, max / maxOf(w, h).toFloat())
            return (w * s).roundToInt().coerceAtLeast(1) to (h * s).roundToInt().coerceAtLeast(1)
        }
    }
}
