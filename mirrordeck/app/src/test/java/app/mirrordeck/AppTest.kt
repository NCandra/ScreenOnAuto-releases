package app.mirrordeck

import android.app.NotificationManager
import android.content.Intent
import android.view.Surface
import android.graphics.SurfaceTexture
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.testing.TestCarContext
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.junit.After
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

    @After fun tearDown() = Mirror.detachCar()

    @Test fun phoneScreenOpensAndSavesOptions() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.onActivity { a ->
                assertEquals("Not mirroring", a.findViewById<android.widget.TextView>(R.id.status).text)
                a.findViewById<android.view.View>(R.id.opt_auto_dim).performClick()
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

    @Test fun badCarSurfaceIsIgnored() {
        Mirror.attachCar(Surface(SurfaceTexture(0)), 0, 0, 0)
        assertNull(Mirror.geometry(app))
        Mirror.attachCar(Surface(SurfaceTexture(0)), 1280, 720, 160)
        assertNotNull(Mirror.geometry(app))
    }
}
