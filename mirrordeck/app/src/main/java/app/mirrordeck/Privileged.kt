package app.mirrordeck

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Base64
import androidx.annotation.VisibleForTesting
import rikka.shizuku.Shizuku
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/** The app's side of the Shizuku / root connection. Commands run in order on one thread. */
@SuppressLint("StaticFieldLeak")  // application context only
object Privileged {
    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    val listeners = CopyOnWriteArraySet<() -> Unit>()

    @Volatile private var link: ((String) -> String)? = null
    private var root: Process? = null
    private var started = false
    private var binding = false

    val ready get() = link != null

    private val shizukuArgs by lazy {
        Shizuku.UserServiceArgs(ComponentName(app, PrivilegedService::class.java))
            .daemon(false).processNameSuffix("privileged").version(BuildConfig.VERSION_CODE)
    }
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            binding = false
            if (binder == null || !binder.pingBinder()) return
            val service = IPrivileged.Stub.asInterface(binder)
            connected { service.call(it) }
        }
        override fun onServiceDisconnected(name: ComponentName?) { binding = false; lost() }
    }

    fun init(context: Context) {
        if (started) return
        started = true
        app = context.applicationContext
        Shizuku.addBinderReceivedListenerSticky { if (Prefs(app).backend == Prefs.BACKEND_SHIZUKU) bindShizuku(ask = false) }
        Shizuku.addBinderDeadListener { binding = false; if (Prefs(app).backend == Prefs.BACKEND_SHIZUKU) lost() }
        Shizuku.addRequestPermissionResultListener { _, result ->
            if (result == PackageManager.PERMISSION_GRANTED) bindShizuku(ask = false)
        }
        if (Prefs(app).backend == Prefs.BACKEND_ROOT) startRoot()
    }

    /** Returns false when the chosen backend is not there at all. */
    fun connect(backend: Int): Boolean {
        disconnect()
        Prefs(app).backend = backend
        if (backend == Prefs.BACKEND_ROOT) startRoot()
        else if (Shizuku.pingBinder()) bindShizuku(ask = true)
        else return false
        return true
    }

    fun disconnect() {
        if (Prefs(app).backend == Prefs.BACKEND_SHIZUKU && Shizuku.pingBinder() && link != null)
            runCatching { Shizuku.unbindUserService(shizukuArgs, connection, true) }
        root?.destroy()
        root = null
        Prefs(app).backend = Prefs.BACKEND_OFF
        lost()
    }

    /** Runs [command]; [done] gets its output on the main thread. Does nothing while not connected. */
    fun call(command: String, done: (String) -> Unit = {}) {
        if (!ready) return
        worker.execute {
            val out = callNow(command) ?: return@execute
            main.post { done(out) }
        }
    }

    fun sh(command: String, done: (String) -> Unit = {}) = call("sh $command", done)

    /** Runs [block] on the command thread, where [callNow] may be used. */
    fun run(block: () -> Unit) = worker.execute { runCatching(block).onFailure { Diary.note("privileged", it) } }

    fun callNow(command: String): String? {
        val l = link ?: return null
        return try {
            synchronized(l) { l(command) }.also { if (it.startsWith("error:")) Diary.note("${command.split(' ').take(2).joinToString(" ")} failed: ${it.substringBefore('\n').take(120)}") }
        } catch (e: Exception) {
            Diary.note("Privileged connection lost", e)
            lost()
            null
        }
    }

    private fun bindShizuku(ask: Boolean) {
        if (binding || ready || Shizuku.isPreV11()) return
        try {
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                if (ask) Shizuku.requestPermission(1)
                return
            }
            binding = true
            Shizuku.bindUserService(shizukuArgs, connection)
        } catch (e: RuntimeException) {
            binding = false
            Diary.note("Shizuku", e)
        }
    }

    private fun startRoot() = worker.execute {
        try {
            val p = ProcessBuilder("su").redirectErrorStream(true).start()
            talk(p.inputStream, p.outputStream)
            root = p
        } catch (e: Exception) {
            Diary.note("No root", e)
            lost()
        }
    }

    /** Turns a privileged shell into a [RootMain] process and connects to it. */
    @VisibleForTesting
    internal fun talk(from: InputStream, to: OutputStream) {
        val input = to.writer()
        val output = from.bufferedReader()
        input.write("CLASSPATH='${app.applicationInfo.sourceDir}' exec app_process /system/bin ${RootMain::class.java.name}\n")
        input.flush()
        while (true) if ((output.readLine() ?: error("root was refused")) == RootMain.READY) break
        connected { command ->
            input.write(command.replace('\n', ' ') + "\n")
            input.flush()
            String(Base64.decode(output.readLine() ?: error("root process ended"), Base64.NO_WRAP))
        }
    }

    private fun connected(l: (String) -> String) {
        link = l
        main.post { PhoneTweaks.onPrivilegedReady(app); listeners.forEach { it() } }
    }

    private fun lost() {
        link = null
        main.post { listeners.forEach { it() } }
    }
}
