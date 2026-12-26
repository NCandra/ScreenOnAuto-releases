package app.mirrordeck

import org.junit.Assert.*
import org.junit.Test

class MirrorGeometryTest {
    private val portrait = MirrorGeometry(1080, 2400, 1920, 720)   // 324 px wide picture, bars of 798
    private val landscape = MirrorGeometry(2400, 1080, 1280, 720)  // 576 px high picture, bars of 72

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

    @Test fun distancesScaleUp() = assertEquals(100f, portrait.lengthToPhone(30f), 0.01f)

    @Test fun clampKeepsOffTheEdges() {
        val (x, y) = portrait.clamp(-500f, 9000f)
        assertTrue(x > 0f && y < 2400f)
    }

    private fun assertPoint(x: Float, y: Float, p: Pair<Float, Float>?) {
        assertEquals(x, p!!.first, 0.5f)
        assertEquals(y, p.second, 0.5f)
    }
}
