package app.mirrordeck

import androidx.annotation.Keep
import kotlin.system.exitProcess

/** Created by Shizuku inside its own process; only this app gets its binder. */
@Keep
class PrivilegedService : IPrivileged.Stub() {
    private val ops = PrivilegedOps()
    override fun call(command: String): String = ops.call(command)
    override fun destroy() = exitProcess(0)
}
