package app.mirrordeck

import org.junit.Assert.*
import org.junit.Test

class MirrorGeometryTest {
    private fun area(w: Int, h: Int) = Area(0f, 0f, w.toFloat(), h.toFloat())
    private val portrait = MirrorGeometry(1080, 2400, area(1920, 720))   // 324 px wide picture, bars of 798
    private val landscape = MirrorGeometry(2400, 1080, area(1280, 720))  // 576 px high picture, bars of 72

    @Test fun centreMapsToCentre() {
        assertPoint(540f, 1200f, portrait.toPhone(960f, 360f))
        assertPoint(1200f, 540f, landscape.toPhone(640f, 360f))
    }

    @Test fun pictureCornersMapToPhoneCorners() {
        assertPoint(0f, 0f, portrait.toPhone(798.01f, 0f))
        assertPoint(0f, 0f, landscape.toPhone(0f, 72.01f))
    }

    @Test fun blackBarsAreIgnored() {
        assertNull(portrait.toPhone(100f, 360f))
        assertNull(portrait.toPhone(1800f, 360f))
        assertNull(landscape.toPhone(640f, 20f))
    }

    @Test fun splitAreaMovesThePicture() {
        val g = MirrorGeometry(1080, 2400, Area(600f, 0f, 1320f, 720f))
        assertNull(g.toPhone(300f, 360f))
        assertPoint(540f, 1200f, g.toPhone(1260f, 360f))
    }

    @Test fun cropEnlargesAndStillMapsRight() {
        val g = MirrorGeometry(2400, 1080, area(1280, 720), Crop(left = 0.25f, right = 0.25f))
        assertEquals(720f, g.dest.height, 0.5f)          // 1200x1080 left: now limited by height
        assertPoint(1200f, 540f, g.toPhone(640f, 360f))
        assertPoint(600f, 0f, g.toPhone(g.dest.left + 0.01f, 0f))
    }

    @Test fun stretchFillsTheArea() {
        val g = MirrorGeometry(1080, 2400, area(1920, 720), stretch = true)
        assertEquals(area(1920, 720), g.dest)
        assertPoint(270f, 1200f, g.toPhone(480f, 360f))
    }

    @Test fun distancesScaleUp() = assertEquals(100f, portrait.dxToPhone(30f), 0.01f)

    @Test fun clampKeepsOffTheEdges() {
        val (x, y) = portrait.clamp(-500f, 9000f)
        assertTrue(x > 0f && y < 2400f)
    }

    @Test fun captureIsNeverHuge() {
        assertEquals(1440 * 1920 / 3200 to 1920, MirrorGeometry.captureSize(1440, 3200))
        assertEquals(720 to 1280, MirrorGeometry.captureSize(720, 1280))
    }

    @Test fun phoneTakesTheCarsShape() {
        assertEquals(Triple(900, 2400, 350), PhoneTweaks.matchShape(1080, 2400, 420, 1920f, 720f))
        val (w, h) = PhoneTweaks.matchShape(1080, 2400, 420, 1280f, 720f)
        assertEquals(1280f / 720f, h / w.toFloat(), 0.01f)
    }

    private fun assertPoint(x: Float, y: Float, p: Pair<Float, Float>?) {
        assertEquals(x, p!!.first, 0.5f)
        assertEquals(y, p.second, 0.5f)
    }
}
