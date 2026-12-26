package app.mirrordeck

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.provider.Settings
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
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MapController
import androidx.car.app.navigation.model.MapWithContentTemplate
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.validation.HostValidator
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/** Full-screen mirror. */
open class MirrorCarAppService : CarAppService() {
    /** Only the real Android Auto hosts may connect; debug builds accept any, for testing. */
    override fun createHostValidator(): HostValidator =
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        else HostValidator.Builder(applicationContext)
            .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
            .build()

    protected open fun screen(context: CarContext): Screen = MirrorScreen(context)

    override fun onCreateSession(): Session = object : Session() {
        override fun onCreateScreen(intent: Intent): Screen {
            Diary.note("opened in the car: ${this@MirrorCarAppService.javaClass.simpleName}, car API ${carContext.carAppApiLevel}, host ${carContext.hostInfo?.packageName}")
            Mirror.init(carContext)
            Privileged.init(carContext)
            MediaControl.init(carContext)
            Mirror.carDark = carContext.isDarkMode
            if (Prefs(carContext).autoStart && !Mirror.capturing) MirrorService.requestFromCar(carContext)
            return screen(carContext)
        }

        override fun onCarConfigurationChanged(newConfiguration: Configuration) {
            Mirror.carDark = carContext.isDarkMode
            PhoneTweaks.onCarNight(carContext, carContext.isDarkMode)
        }
    }
}

/** Mirror beside a panel of buttons. Not a navigation app, so a running map app is not replaced. */
class SplitCarAppService : MirrorCarAppService() {
    override fun screen(context: CarContext): Screen =
        if (context.carAppApiLevel >= 7) SplitScreen(context) else TooOldScreen(context)
}

/** What both mirror screens share: the car surface, touch, and following the mirror's state. */
abstract class SurfaceScreen(carContext: CarContext) : Screen(carContext) {
    private val refresh: () -> Unit = {
        if (Mirror.capturing != shown) invalidate()
    }
    private var shown = false

    private val surface = object : SurfaceCallback {
        override fun onSurfaceAvailable(container: SurfaceContainer) {
            val s = container.surface ?: return
            Mirror.attachCar(this@SurfaceScreen, s, container.width, container.height)
        }

        override fun onSurfaceDestroyed(container: SurfaceContainer) = Mirror.detachCar(this@SurfaceScreen)
        override fun onVisibleAreaChanged(visibleArea: Rect) = visible(visibleArea)
        override fun onClick(x: Float, y: Float) = CarTouch.tap(carContext, x, y)
        override fun onScroll(distanceX: Float, distanceY: Float) = CarTouch.scroll(carContext, distanceX, distanceY)
        override fun onFling(velocityX: Float, velocityY: Float) = CarTouch.fling(carContext, velocityX, velocityY)
        override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) =
            CarTouch.scale(carContext, focusX, focusY, scaleFactor)
    }

    init {
        Mirror.init(carContext)
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(surface)
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) { Mirror.listeners.add(refresh) }
            override fun onDestroy(owner: LifecycleOwner) {
                Mirror.listeners.remove(refresh)
                Mirror.detachCar(this@SurfaceScreen)
            }
        })
    }

    protected open fun visible(area: Rect) = Unit
    internal abstract fun template(on: Boolean): Template

    override fun onGetTemplate(): Template {
        shown = Mirror.capturing
        return template(shown)
    }

    protected fun toggle() {
        if (Mirror.capturing) MirrorService.stop(carContext)
        else {
            toast(R.string.car_check_phone)
            MirrorService.requestFromCar(carContext)
        }
    }

    /** Pan mode (which is what makes the car send scrolls) and the phone's own keys. */
    protected fun phoneKeys() = ActionStrip.Builder()
        .addAction(Action.PAN)
        .addAction(key(R.drawable.ic_back, AccessibilityService.GLOBAL_ACTION_BACK))
        .addAction(key(R.drawable.ic_home, AccessibilityService.GLOBAL_ACTION_HOME))
        .addAction(key(R.drawable.ic_recents, AccessibilityService.GLOBAL_ACTION_RECENTS))
        .build()

    private fun key(icon: Int, action: Int) = iconAction(icon) {
        if (!CarTouch.key(carContext, action)) toast(R.string.car_touch_off)
    }

    protected fun iconAction(icon: Int, click: () -> Unit): Action =
        Action.Builder().setIcon(carContext.icon(icon)).setOnClickListener(click).build()

    private fun toast(text: Int) = CarToast.makeText(carContext, text, CarToast.LENGTH_LONG).show()
}

class MirrorScreen(carContext: CarContext) : SurfaceScreen(carContext) {
    override fun template(on: Boolean): NavigationTemplate {
        val strip = ActionStrip.Builder()
            .addAction(Action.Builder()
                .setTitle(carContext.getString(if (on) R.string.stop else R.string.start))
                .setOnClickListener { toggle() }
                .build())
            .addAction(iconAction(R.drawable.ic_apps) { screenManager.push(PanelScreen(carContext)) })
            .addAction(iconAction(R.drawable.ic_play_pause) { MediaControl.playPause(carContext) })
            .addAction(iconAction(R.drawable.ic_next) { MediaControl.next(carContext) })
            .build()
        val template = NavigationTemplate.Builder().setActionStrip(strip)
        if (on) template.setMapActionStrip(phoneKeys())
        else template.setNavigationInfo(
            MessageInfo.Builder(carContext.getString(R.string.car_idle_title))
                .setText(carContext.getString(R.string.car_idle_text))
                .build())
        return template.build()
    }
}

class SplitScreen(carContext: CarContext) : SurfaceScreen(carContext) {
    override fun visible(area: Rect) = Mirror.setCarArea(this,
        Area(area.left.toFloat(), area.top.toFloat(), area.width().toFloat(), area.height().toFloat()))

    override fun template(on: Boolean): Template = MapWithContentTemplate.Builder()
        .setContentTemplate(GridTemplate.Builder()
            .setHeader(Header.Builder().setTitle(carContext.getString(R.string.app_name))
                .setStartHeaderAction(Action.APP_ICON).build())
            .setSingleList(panel(carContext) { toggle() })
            .build())
        .setMapController(MapController.Builder().setMapActionStrip(phoneKeys()).build())
        .build()
}

/** The same buttons on a page of their own, opened from the full-screen mirror. */
class PanelScreen(carContext: CarContext) : Screen(carContext) {
    override fun onGetTemplate(): Template = GridTemplate.Builder()
        .setHeader(Header.Builder().setTitle(carContext.getString(R.string.car_panel_title))
            .setStartHeaderAction(Action.BACK).build())
        .setSingleList(panel(carContext, null))
        .build()
}

class TooOldScreen(carContext: CarContext) : Screen(carContext) {
    override fun onGetTemplate(): Template =
        MessageTemplate.Builder(carContext.getString(R.string.car_split_too_old))
            .setHeader(Header.Builder().setTitle(carContext.getString(R.string.split_name))
                .setStartHeaderAction(Action.APP_ICON).build())
            .build()
}

/**
 * Shortcuts first: hosts show at least six grid items, and may show no more. Titles never change
 * with the state, because Android Auto limits how often a template's content may differ.
 */
private fun panel(c: CarContext, toggle: (() -> Unit)?): ItemList {
    val list = ItemList.Builder()
    fun item(title: String, icon: CarIcon, click: () -> Unit) = list.addItem(
        GridItem.Builder().setTitle(title).setImage(icon).setOnClickListener(click).build())
    val media = { item(c.getString(R.string.car_play_pause), c.icon(R.drawable.ic_play_pause)) { MediaControl.playPause(c) } }
    val apps = Prefs(c).shortcuts.mapNotNull { pkg ->
        runCatching { c.packageManager.getApplicationInfo(pkg, 0) }.getOrNull()
    }
    toggle?.let { item(c.getString(R.string.car_toggle), c.icon(R.drawable.ic_mirror), it) }
    media()
    var room = GRID - (if (toggle != null) 2 else 1)
    for (a in apps) {
        val icon = CarIcon.Builder(IconCompat.createWithBitmap(a.loadIcon(c.packageManager).toBitmap(96, 96))).build()
        item(a.loadLabel(c.packageManager).toString(), icon) { launch(c, a.packageName) }
        room--
    }
    if (room > 0) { item(c.getString(R.string.car_next), c.icon(R.drawable.ic_next)) { MediaControl.next(c) }; room-- }
    if (room > 0) item(c.getString(R.string.car_previous), c.icon(R.drawable.ic_previous)) { MediaControl.previous(c) }
    return list.build()
}

private const val GRID = 6

private fun launch(c: CarContext, pkg: String) {
    val intent = c.packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (intent == null || !Settings.canDrawOverlays(c)) {  // Android blocks background launches without it
        CarToast.makeText(c, R.string.car_overlay_off, CarToast.LENGTH_LONG).show()
        return
    }
    c.applicationContext.startActivity(intent)
}

private fun Context.icon(res: Int) = CarIcon.Builder(IconCompat.createWithResource(this, res)).build()
