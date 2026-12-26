package app.mirrordeck

import kotlin.math.min

/** Where a phone-screen picture sits inside the car surface: scaled to fit, centred, with black bars. */
data class MirrorGeometry(val phoneW: Int, val phoneH: Int, val carW: Int, val carH: Int) {
    val scale: Float = min(carW / phoneW.toFloat(), carH / phoneH.toFloat())
    private val left = (carW - phoneW * scale) / 2f
    private val top = (carH - phoneH * scale) / 2f

    /** Car-surface point to phone pixel, or null when it falls on a black bar. */
    fun toPhone(x: Float, y: Float): Pair<Float, Float>? {
        val px = (x - left) / scale
        val py = (y - top) / scale
        return if (px >= 0 && py >= 0 && px < phoneW && py < phoneH) px to py else null
    }

    /** Car-surface distance to phone pixels. */
    fun lengthToPhone(d: Float): Float = d / scale

    /** Keeps a gesture point on the phone screen and off the edges that trigger system gestures. */
    fun clamp(x: Float, y: Float): Pair<Float, Float> {
        val mx = phoneW * EDGE
        val my = phoneH * EDGE
        return x.coerceIn(mx, phoneW - mx) to y.coerceIn(my, phoneH - my)
    }

    private companion object { const val EDGE = 0.08f }
}
