package io.github.ns2pro.android

import android.os.Binder
import android.os.IBinder
import android.os.SystemClock
import kotlin.system.exitProcess

// Instantiated only as a Shizuku UserService. It never runs in the UI process.
class PadService : IPad.Stub() {
    private external fun create(): Int
    private external fun update(state: IntArray, clear: Boolean): Long
    private external fun release()
    private var owner: IBinder? = null
    private var uid = -1
    private var last = 0L
    private val death = IBinder.DeathRecipient { destroy() }

    @Synchronized override fun openPad(token: IBinder): Int {
        if (owner != null) return -16
        try { System.loadLibrary("ns2pad") } catch (_: LinkageError) { return -1000 }
        val result = create()
        if (result < 0) return result
        uid = Binder.getCallingUid()
        owner = token
        last = SystemClock.elapsedRealtime()
        try { token.linkToDeath(death,0) } catch (_: Exception) { closePad(); return -32 }
        Thread({
            while (true) {
                Thread.sleep(300)
                synchronized(this) {
                    if (owner !== token) return@Thread
                    if (SystemClock.elapsedRealtime() - last > 1500) destroy()
                }
            }
        },"pad-watch").start()
        return result
    }

    @Synchronized override fun submit(state: IntArray, clearEffects: Boolean): Long {
        if (owner == null || Binder.getCallingUid() != uid || state.size != 5) return -1
        last = SystemClock.elapsedRealtime()
        return update(state,clearEffects)
    }

    @Synchronized override fun closePad() {
        if (owner == null) return
        runCatching { owner?.unlinkToDeath(death,0) }
        owner = null
        release()
    }
    override fun destroy() {
        closePad()
        exitProcess(0)
    }
}
