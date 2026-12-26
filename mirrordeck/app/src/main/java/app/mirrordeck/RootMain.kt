package app.mirrordeck

import android.util.Base64
import androidx.annotation.Keep

/** Entry point of the root process: one command per input line, one Base64 answer per output line. */
@Keep
object RootMain {
    const val READY = "mirrordeck-ready"

    @JvmStatic
    fun main(args: Array<String>) {
        val ops = PrivilegedOps()
        println(READY)
        while (true) {
            val line = readlnOrNull() ?: return  // the app went away
            println(Base64.encodeToString(ops.call(line).toByteArray(), Base64.NO_WRAP))
        }
    }
}
