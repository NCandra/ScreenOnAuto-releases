package app.mirrordeck

import android.content.Context
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Phone settings changed only while mirroring (needs Shizuku or root): screen shape, font size,
 * navigation mode, home app, dark theme. The way back is saved before each change, so the phone
 * is put right even if the app or Shizuku dies in between.
 */
object PhoneTweaks {
    private var applied = false

    /** Something changed: apply when a mirror is live, undo when mirroring is over. */
    fun update(context: Context) {
        Privileged.init(context)
        if (!Privileged.ready) return
        val app = context.applicationContext
        if (!Mirror.capturing) {
            if (applied || Prefs(app).undo.isNotEmpty()) restore(app)
        } else if (Mirror.live && !applied && Mirror.carOwner !== TestPreview) {  // a test must not reshape the phone
            applied = true
            val area = Mirror.carArea ?: return
            val dark = Mirror.carDark
            Privileged.run { restoreNow(Prefs(app)); apply(Prefs(app), area, dark) }
        }
    }

    fun onPrivilegedReady(context: Context) {
        applied = false
        if (Prefs(context).skipConsent) setSkipConsent(context, true)
        update(context)
    }

    fun onCarNight(context: Context, dark: Boolean) {
        if (applied && Prefs(context).followNight) Privileged.sh("cmd uimode night ${if (dark) "yes" else "no"}")
    }

    fun restore(context: Context) {
        applied = false
        val prefs = Prefs(context)
        Privileged.run { restoreNow(prefs) }
    }

    fun setSkipConsent(context: Context, on: Boolean) =
        Privileged.sh("appops set ${context.packageName} PROJECT_MEDIA ${if (on) "allow" else "default"}")

    private fun restoreNow(prefs: Prefs) {
        val undo = prefs.undo
        if (undo.isNotEmpty() && Privileged.callNow("sh $undo") != null) prefs.undo = ""
    }

    private fun apply(prefs: Prefs, car: Area, dark: Boolean) {
        fun sh(c: String) = Privileged.callNow("sh $c").orEmpty()
        fun change(command: String, undo: String) {
            prefs.undo = (undo + "; " + prefs.undo).removeSuffix("; ")
            sh(command)
        }
        if (prefs.matchCar) {
            val size = Regex("(Physical|Override) size: (\\d+)x(\\d+)").findAll(sh("wm size")).toList()
            val density = Regex("(Physical|Override) density: (\\d+)").findAll(sh("wm density")).toList()
            if (size.isNotEmpty() && density.isNotEmpty()) {
                val (w, h) = size.last().groupValues.drop(2).map(String::toInt)
                val d = density.last().groupValues[2].toInt()
                val (nw, nh, nd) = matchShape(w, h, d, car.width, car.height)
                change("wm size ${nw}x$nh; wm density $nd",
                    (if (size.last().groupValues[1] == "Override") "wm size ${w}x$h" else "wm size reset") + "; " +
                        if (density.last().groupValues[1] == "Override") "wm density $d" else "wm density reset")
            }
        }
        if (prefs.fontPercent > 0) {
            val old = sh("settings get system font_scale").takeIf { it.toFloatOrNull() != null } ?: "1.0"
            change("settings put system font_scale ${prefs.fontPercent / 100f}", "settings put system font_scale $old")
        }
        if (prefs.followNight) {
            val old = Regex("Night mode: ([a-z_]+)").find(sh("cmd uimode night"))?.groupValues?.get(1)
            if (old != null) change("cmd uimode night ${if (dark) "yes" else "no"}", "cmd uimode night $old")
        }
        if (prefs.navMode in NAV.indices) {
            val old = sh("settings get secure navigation_mode").toIntOrNull()
            if (old != null && old in NAV.indices && old != prefs.navMode) change(nav(prefs.navMode), nav(old))
        }
        prefs.homeApp?.takeIf(COMPONENT::matches)?.let { home ->
            val old = sh("cmd package resolve-activity --brief -c android.intent.category.HOME -a android.intent.action.MAIN")
                .lines().last().trim()
            if (COMPONENT.matches(old) && old != home)
                change("cmd package set-home-activity '$home'", "cmd package set-home-activity '$old'")
        }
    }

    private fun nav(mode: Int) =
        "cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.${NAV[mode]}"

    /**
     * The phone's size in the car's proportions: the long side stays, the short side changes and the
     * density follows it so that text keeps its size relative to the screen. Width, height, density.
     */
    internal fun matchShape(w: Int, h: Int, density: Int, carW: Float, carH: Float): Triple<Int, Int, Int> {
        val long = max(w, h)
        val ratio = max(carW, carH) / minOf(carW, carH)
        val short = ((long / ratio) / 2).roundToInt() * 2
        val d = (density * short / minOf(w, h).toFloat()).roundToInt().coerceIn(120, 640)
        return if (w <= h) Triple(short, long, d) else Triple(long, short, d)
    }

    private val NAV = arrayOf("threebutton", "twobutton", "gestural")
    private val COMPONENT = Regex("[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+")
}
