package app.mirrordeck

import android.app.NotificationManager
import android.content.Intent
import androidx.car.app.model.GridTemplate
import androidx.car.app.navigation.model.MapWithContentTemplate
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.testing.TestCarContext
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 34])
class AppTest {
    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Before fun setUp() = Mirror.init(app)

    @Test fun phoneScreenOpensAndSavesOptions() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.onActivity { a ->
                assertEquals("Not mirroring", a.findViewById<android.widget.TextView>(R.id.status).text)
                a.findViewById<android.view.View>(R.id.list).findViewWithTag<android.view.View>("autoDim").performClick()
            }
        }
        assertTrue(Prefs(app).autoDim)
    }

    @Test fun startButtonAsksForConsent() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.onActivity { it.findViewById<android.view.View>(R.id.toggle).performClick() }
        }
        assertEquals(ConsentActivity::class.java.name, shadowOf(app).nextStartedActivity.component!!.className)
    }

    @Test fun everyPageOpens() {
        for (page in listOf(PictureActivity::class.java, ShortcutsActivity::class.java, AdvancedActivity::class.java))
            ActivityScenario.launch(page).use { s -> s.onActivity { assertFalse(it.isFinishing) } }
    }

    @Test fun testModeStartsMirroringAndAsksForAPreview() {
        ShadowSettings.setCanDrawOverlays(true)
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.onActivity { it.findViewById<android.view.View>(R.id.list).findViewWithTag<android.view.View>("test").performClick() }
        }
        assertTrue(TestPreview.wanted)
        assertEquals(ConsentActivity::class.java.name, shadowOf(app).nextStartedActivity.component!!.className)
        TestPreview.wanted = false
    }

    @Test fun reportHasErrorsButNoAppNames() {
        Prefs(app).launchPackage = "com.secret.app"
        Prefs(app).setShortcut(0, "com.secret.app")
        Diary.note("something broke", IllegalStateException("boom"))
        val r = Diary.report(app)
        assertTrue(r, "MirrorDeck 0." in r && "something broke" in r && "boom" in r)
        assertFalse("secret" in r)
    }

    @Test fun carScreenOffersStartWhenIdle() {
        val t = MirrorScreen(TestCarContext.createCarContext(app)).onGetTemplate() as NavigationTemplate
        assertEquals("Start", t.actionStrip!!.actions[0].title.toString())
        assertNotNull(t.navigationInfo)
        assertNull(t.mapActionStrip)
    }

    @Test fun carScreenOffersStopAndPhoneKeysWhileMirroring() {
        val t = MirrorScreen(TestCarContext.createCarContext(app)).template(on = true)
        assertEquals("Stop", t.actionStrip!!.actions[0].title.toString())
        assertEquals(4, t.mapActionStrip!!.actions.size)
        assertNull(t.navigationInfo)
    }

    @Test fun carRequestFallsBackToNotification() {
        ShadowSettings.setCanDrawOverlays(false)
        MirrorService.requestFromCar(app)
        assertNull(shadowOf(app).nextStartedActivity)
        assertEquals(1, shadowOf(app.getSystemService(NotificationManager::class.java)).size())
    }

    @Test fun carRequestOpensConsentWithOverlayPermission() {
        ShadowSettings.setCanDrawOverlays(true)
        MirrorService.requestFromCar(app)
        assertEquals(ConsentActivity::class.java.name, shadowOf(app).nextStartedActivity.component!!.className)
    }

    @Test fun serviceWithoutConsentStopsItself() {
        val c = Robolectric.buildService(MirrorService::class.java, Intent()).create().startCommand(0, 1)
        assertTrue(shadowOf(c.get()).isStoppedBySelf)
        c.destroy()
        assertFalse(Mirror.capturing)
    }

    @Test fun splitScreenBuildsWithFourShortcuts() {
        val prefs = Prefs(app)
        repeat(4) { i ->
            val pkg = "test.app$i"
            shadowOf(app.packageManager).installPackage(android.content.pm.PackageInfo().apply {
                packageName = pkg
                applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = pkg; name = pkg }
            })
            prefs.setShortcut(i, pkg)
        }
        val t = SplitScreen(TestCarContext.createCarContext(app)).template(on = true) as MapWithContentTemplate
        assertEquals(6, (t.contentTemplate as GridTemplate).singleList!!.items.size)
        assertEquals(4, t.mapController!!.mapActionStrip!!.actions.size)
        PanelScreen(TestCarContext.createCarContext(app)).onGetTemplate()
        TooOldScreen(TestCarContext.createCarContext(app)).onGetTemplate()
    }

    @Test fun nightDimFollowsItsMode() {
        val p = Prefs(app).apply { nightStrength = 40 }
        assertEquals(1f, Mirror.brightness(p, dark = true), 0f)
        p.nightDim = Prefs.DIM_WITH_CAR
        assertEquals(1f, Mirror.brightness(p, dark = false), 0f)
        assertEquals(0.6f, Mirror.brightness(p, dark = true), 0.001f)
        p.nightDim = Prefs.DIM_ALWAYS
        assertEquals(0.6f, Mirror.brightness(p, dark = false), 0.001f)
    }

    @Test fun mediaServiceTurnsStrangersAway() {
        val s = Robolectric.buildService(MediaProxyService::class.java).create().get()
        assertNull(s.onGetRoot("com.example.spy", 1, null))
        assertNotNull(s.onGetRoot("com.google.android.projection.gearhead", 1, null))
    }
}
