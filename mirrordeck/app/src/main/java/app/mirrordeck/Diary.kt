package app.mirrordeck

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A short diary of what the app did, kept on the phone so that the user can send it when something
 * goes wrong. It never leaves the phone by itself, and never records what is on the screen.
 */
object Diary {
    private const val TAG = "MirrorDeck"
    private const val MAX = 48_000L
    private var file: File? = null
    private val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    fun init(context: Context) {
        if (file != null) return
        file = File(context.filesDir, "diary.txt")
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            note("CRASH on ${thread.name}", e)
            before?.uncaughtException(thread, e)
        }
    }

    @Synchronized
    fun note(text: String, e: Throwable? = null) {
        if (e == null) Log.i(TAG, text) else Log.w(TAG, text, e)
        val f = file ?: return
        runCatching {
            if (f.length() > MAX) f.writeText(f.readText().takeLast((MAX / 2).toInt()).substringAfter('\n') )
            f.appendText(time.format(Date()) + " " + text + "\n" +
                e?.stackTraceToString()?.lines()?.take(20)?.joinToString("\n", postfix = "\n").orEmpty())
        }
    }

    @Synchronized
    private fun read() = runCatching { file?.readText() }.getOrNull().orEmpty().ifEmpty { "(empty)" }

    fun report(c: Context): String {
        val p = Prefs(c)
        fun version(pkg: String) =
            runCatching { c.packageManager.getPackageInfo(pkg, 0).versionName }.getOrNull() ?: "not found"
        return """
            |MirrorDeck ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})
            |Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})
            |Android Auto: ${version("com.google.android.projection.gearhead")}
            |Now: capturing=${Mirror.capturing} shown=${Mirror.live} area=${Mirror.carArea}
            |Allowed: overlay=${Settings.canDrawOverlays(c)} touch=${TouchService.instance != null} media=${MediaControl.allowed(c)}
            |Options: autoStart=${p.autoStart} stopOnDisconnect=${p.stopOnDisconnect} keepAwake=${p.keepAwake} landscape=${p.landscape} autoDim=${p.autoDim}
            |Picture: night=${p.nightDim}/${p.nightStrength} stretch=${p.stretch} crop=${p.cropLeft},${p.cropTop},${p.cropRight},${p.cropBottom}
            |Advanced: backend=${p.backend} connected=${Privileged.ready} skipConsent=${p.skipConsent} screenOff=${p.screenOff} directTouch=${p.directTouch} matchCar=${p.matchCar} followNight=${p.followNight} font=${p.fontPercent} nav=${p.navMode} toRestore=${p.undo.isNotEmpty()}
            |
            |--- diary ---
            |""".trimMargin() + read()
    }
}
