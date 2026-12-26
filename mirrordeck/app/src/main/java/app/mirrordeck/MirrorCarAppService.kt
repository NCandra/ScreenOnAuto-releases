package app.mirrordeck

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.pm.ApplicationInfo
import androidx.car.app.AppManager
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.validation.HostValidator
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

class MirrorCarAppService : CarAppService() {
    /** Only the real Android Auto hosts may connect; debug builds accept any, for testing. */
    override fun createHostValidator(): HostValidator =
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        else HostValidator.Builder(applicationContext)
            .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
            .build()

    override fun onCreateSession(): Session = object : Session() {
        override fun onCreateScreen(intent: Intent): Screen {
            if (Prefs(carContext).autoStart && !Mirror.capturing) MirrorService.requestFromCar(carContext)
            return MirrorScreen(carContext)
        }
    }
}

class MirrorScreen(carContext: CarContext) : Screen(carContext) {
    private val refresh: () -> Unit = { invalidate() }

    private val surface = object : SurfaceCallback {
        override fun onSurfaceAvailable(container: SurfaceContainer) {
            val s = container.surface ?: return
            Mirror.attachCar(s, container.width, container.height, container.dpi)
        }

        override fun onSurfaceDestroyed(container: SurfaceContainer) = Mirror.detachCar()
        override fun onClick(x: Float, y: Float) = touch { tap(x, y) }
        override fun onScroll(distanceX: Float, distanceY: Float) = touch { scroll(distanceX, distanceY) }
        override fun onFling(velocityX: Float, velocityY: Float) = touch { fling(velocityX, velocityY) }
        override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) =
            touch { scale(focusX, focusY, scaleFactor) }
    }

    init {
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(surface)
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) { Mirror.listeners.add(refresh) }
            override fun onDestroy(owner: LifecycleOwner) {
                Mirror.listeners.remove(refresh)
                Mirror.detachCar()
            }
        })
    }

    override fun onGetTemplate(): Template = template(Mirror.capturing)

    internal fun template(on: Boolean): NavigationTemplate {
        val toggle = Action.Builder()
            .setTitle(carContext.getString(if (on) R.string.stop else R.string.start))
            .setOnClickListener {
                if (Mirror.capturing) MirrorService.stop(carContext)
                else {
                    toast(R.string.car_check_phone)
                    MirrorService.requestFromCar(carContext)
                }
            }
            .build()
        val template = NavigationTemplate.Builder()
            .setActionStrip(ActionStrip.Builder().addAction(toggle).build())
        if (on) template.setMapActionStrip(
            ActionStrip.Builder()
                .addAction(Action.PAN)
                .addAction(key(R.drawable.ic_back, AccessibilityService.GLOBAL_ACTION_BACK))
                .addAction(key(R.drawable.ic_home, AccessibilityService.GLOBAL_ACTION_HOME))
                .addAction(key(R.drawable.ic_recents, AccessibilityService.GLOBAL_ACTION_RECENTS))
                .build())
        else template.setNavigationInfo(
            MessageInfo.Builder(carContext.getString(R.string.car_idle_title))
                .setText(carContext.getString(R.string.car_idle_text))
                .build())
        return template.build()
    }

    private fun key(icon: Int, action: Int) = Action.Builder()
        .setIcon(CarIcon.Builder(IconCompat.createWithResource(carContext, icon)).build())
        .setOnClickListener {
            TouchService.instance?.performGlobalAction(action) ?: toast(R.string.car_touch_off)
        }
        .build()

    private fun touch(gesture: TouchService.() -> Unit) {
        if (!Mirror.live) return
        TouchService.instance?.gesture()
    }

    private fun toast(text: Int) = CarToast.makeText(carContext, text, CarToast.LENGTH_LONG).show()
}
