package app.mirrordeck

import android.app.Activity
import android.app.UiAutomation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.media.ImageReader
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Runs a whole mirror on a real Android system, with an ImageReader standing in for the car's screen. */
@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app = ins.targetContext
    private val auto = ins.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
    private val car = ImageReader.newInstance(W, H, PixelFormat.RGBX_8888, 3)
    private val prefs = Prefs(app)
    private var last: Bitmap? = null

    private fun sh(c: String) = ParcelFileDescriptor.AutoCloseInputStream(auto.executeShellCommand(c))
        .bufferedReader().readText()

    private fun until(what: String, seconds: Int = 40, ok: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + seconds * 1000
        while (!ok()) {
            assertTrue("timed out: $what", SystemClock.uptimeMillis() < end)
            SystemClock.sleep(200)
        }
    }

    private fun <T> main(block: () -> T): T {
        var r: Result<T>? = null
        ins.runOnMainSync { r = runCatching(block) }
        return r!!.getOrThrow()
    }

    private fun resumed(): Activity? = main {
        ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull()
    }

    /** Newest picture on the "car", or the previous one when nothing was redrawn. */
    private fun frame(): Bitmap? {
        car.acquireLatestImage()?.use { i ->
            val p = i.planes[0]
            last = Bitmap.createBitmap(p.rowStride / p.pixelStride, H, Bitmap.Config.ARGB_8888)
                .apply { copyPixelsFromBuffer(p.buffer) }
        }
        return last
    }

    private fun light(x: Int, y: Int) = frame()?.getPixel(x, y)?.let { Color.red(it) + Color.green(it) + Color.blue(it) } ?: -1

    @Before fun start() {
        sh("appops set ${app.packageName} PROJECT_MEDIA allow")
        sh("appops set ${app.packageName} SYSTEM_ALERT_WINDOW allow")
        app.getSharedPreferences("settings", 0).edit().clear().commit()
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        until("main screen") { resumed() is MainActivity }
        main { MirrorService.requestFromCar(app) }
        until("capture") { main { Mirror.capturing } }
        main { Mirror.attachCar(this, car.surface, W, H) }
        until("main screen again") { resumed() is MainActivity }
    }

    @After fun stop() {
        main { MirrorService.stop(app) }
        until("stop") { !main { Mirror.capturing } }
        main { Mirror.detachCar(this) }
    }

    @Test fun pictureCropDimAndStop() {
        until("picture") { light(W / 2, H / 2) > 60 }
        SystemClock.sleep(5000)  // let the page finish drawing before measuring it
        assertEquals("left bar is black", 0, light(20, H / 2))
        val before = light(W / 2, H / 2)
        save("fit")

        main { prefs.nightDim = Prefs.DIM_ALWAYS; prefs.nightStrength = 50; Mirror.relayout() }
        until("dimmed to about half") { light(W / 2, H / 2) in before * 4 / 10..before * 6 / 10 }

        main { prefs.nightDim = Prefs.DIM_OFF; prefs.stretch = true; Mirror.relayout() }
        until("stretched to the edge") { light(20, H / 2) > 60 }

        main { prefs.stretch = false; prefs.cropTop = 40; prefs.cropBottom = 40; Mirror.relayout() }
        until("cropped part is enlarged") { light(W / 2 - 300, H / 2) > 60 }
        save("crop")

        main { prefs.cropTop = 0; prefs.cropBottom = 0; Mirror.setCarArea(this, Area(W / 2f, 0f, W / 2f, H.toFloat())) }
        until("split: picture moved to the right half") { light(W / 2, H / 2) == 0 && light(W * 3 / 4, H / 2) > 60 }
        save("split")

        main { MirrorService.stop(app) }
        until("car screen goes black") { light(W * 3 / 4, H / 2) == 0 }
    }

    @Test fun tapAndScrollReachThePhone() {
        turnTouchOn()
        val a = resumed()!!
        SystemClock.sleep(1500)

        val scroll = a.findViewById<View>(R.id.root)
        main { CarTouch.scroll(app, 0f, 90f) }
        until("page scrolled") { main { scroll.scrollY } > 0 }
        main { CarTouch.scroll(app, 0f, -400f) }
        until("page back at the top") { main { scroll.scrollY } == 0 }
        SystemClock.sleep(1500)

        // Tap "Start mirroring" (now "Stop") through the car's coordinates.
        val at = IntArray(2)
        val b = a.findViewById<View>(R.id.toggle)
        main { b.getLocationOnScreen(at) }
        val g = main { Mirror.geometry()!! }
        val x = g.dest.left + (at[0] + b.width / 2f) / g.phoneW * g.dest.width
        val y = g.dest.top + (at[1] + b.height / 2f) / g.phoneH * g.dest.height
        main { CarTouch.tap(app, x, y) }
        until("the Stop button was pressed") { !main { Mirror.capturing } }
    }

    @Test fun testModeShowsThePhoneAndTakesTaps() {
        turnTouchOn()
        main { TestPreview.show(app) }
        until("preview is the car") { main { Mirror.carOwner === TestPreview } }
        SystemClock.sleep(6000)
        val b = main { TestPreview.texture!!.bitmap!! }
        java.io.File(app.getExternalFilesDir(null), "preview.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
        val g = main { Mirror.geometry()!! }
        fun brightAt(px: Int, py: Int): Int {
            val c = b.getPixel((g.dest.left + px * g.dest.width / g.phoneW).toInt(), (g.dest.top + py * g.dest.height / g.phoneH).toInt())
            return Color.red(c) + Color.green(c) + Color.blue(c)
        }
        assertTrue("the page is visible", brightAt(g.phoneW / 2, g.phoneH / 8) > 60)
        assertEquals("the preview itself is hidden from the mirror", 0, brightAt(g.phoneW / 2, g.phoneH / 2 + g.phoneH / 8))

        fun top() = IntArray(2).also { main { TestPreview.texture!!.getLocationOnScreen(it) } }
        val before = top()[1]
        sh("input swipe 150 ${before - 40} 150 ${before - 140} 800")
        SystemClock.sleep(2000)
        val up = top()[1]
        sh("input swipe 150 ${up - 40} 150 ${up + 60} 800")
        SystemClock.sleep(2000)
        val down = top()[1]
        assertTrue("the bar drags the preview: $before, $up, $down", up < before - 50 && down > up + 50)

        // A finger on the preview, over the picture of the Stop button. On a small screen the button
        // starts out under the preview, where taps are ignored on purpose, so scroll it up first.
        val at = IntArray(2)
        val page = resumed()!!
        val button = page.findViewById<View>(R.id.toggle)
        main { button.getLocationOnScreen(at); page.findViewById<View>(R.id.root).scrollBy(0, at[1] - g.phoneH / 5) }
        SystemClock.sleep(3000)
        main { button.getLocationOnScreen(at) }
        assertTrue("button is above the preview", at[1] + button.height < top()[1] - 150)
        val x = g.dest.left + (at[0] + button.width / 2f) / g.phoneW * g.dest.width
        val y = g.dest.top + (at[1] + button.height / 2f) / g.phoneH * g.dest.height
        val t = IntArray(2)
        main { TestPreview.texture!!.getLocationOnScreen(t) }
        sh("input tap ${(t[0] + x).toInt()} ${(t[1] + y).toInt()}")
        until("the Stop button was pressed through the preview") { !main { Mirror.capturing } }
        assertFalse(main { TestPreview.shown })
    }

    /** Shizuku runs our code as the shell user; so does this, through the same process the root mode starts. */
    @Test fun privilegedFeaturesApplyAndAreUndone() {
        val fontBefore = sh("settings get system font_scale").trim()
        val nightBefore = sh("cmd uimode night").trim()
        main {
            prefs.matchCar = true
            prefs.fontPercent = 130
            prefs.followNight = true
            prefs.directTouch = true
            Mirror.carDark = nightBefore != "Night mode: yes"
        }
        val pipes = auto.executeShellCommandRw("sh")
        Privileged.talk(ParcelFileDescriptor.AutoCloseInputStream(pipes[0]), ParcelFileDescriptor.AutoCloseOutputStream(pipes[1]))

        until("screen has the car's shape") { "Override size: 658x1170" in sh("wm size") }
        until("font size") { sh("settings get system font_scale").trim() == "1.3" }
        until("night mode") { sh("cmd uimode night").trim() != nightBefore }
        until("mirror follows the new shape") { main { Mirror.geometry()!!.phoneW } == 658 }
        assertTrue(prefs.undo.contains("wm size reset"))
        until("main screen") { resumed() is MainActivity }
        SystemClock.sleep(3000)

        main { CarTouch.scroll(app, 0f, 90f) }
        until("direct touch scrolled the page") {
            val a = resumed()
            a != null && main { a.findViewById<View>(R.id.root)?.scrollY ?: 0 } > 0
        }
        for (c in listOf("power off", "power on", "power off", "power on")) assertEquals(c, "", Privileged.callNow(c))

        main { MirrorService.stop(app) }
        until("undone") { prefs.undo.isEmpty() }
        assertFalse("Override" in sh("wm size"))
        assertFalse("Override" in sh("wm density"))
        assertEquals(fontBefore.toFloatOrNull() ?: 1f, sh("settings get system font_scale").trim().toFloat(), 0.001f)
        assertEquals(nightBefore, sh("cmd uimode night").trim())
        main { CarTouch.key(app, android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME) }
        until("Home key left the app") { resumed() == null }
        assertEquals("", Privileged.callNow("pinch 300 500 60 120 80"))  // off our page, where it could press a button
        main { Privileged.disconnect() }
    }

    private fun turnTouchOn() {
        sh("settings delete secure enabled_accessibility_services")  // a repeated value would not rebind it
        until("touch service off") { main { TouchService.instance == null } }
        sh("settings put secure enabled_accessibility_services ${app.packageName}/app.mirrordeck.TouchService")
        sh("settings put secure accessibility_enabled 1")
        until("touch service") { main { TouchService.instance != null } }
    }

    private fun save(name: String) = java.io.File(app.getExternalFilesDir(null), "$name.png").outputStream()
        .use { frame()!!.compress(Bitmap.CompressFormat.PNG, 90, it) }

    private companion object { const val W = 1280; const val H = 720 }
}
