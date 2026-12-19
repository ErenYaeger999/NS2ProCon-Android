package io.github.ns2pro.android

import android.app.NotificationManager
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.hardware.input.InputManager
import android.os.Handler
import android.os.HandlerThread
import io.github.ns2pro.protocol.*
import kotlinx.coroutines.*
import kotlinx.coroutines.android.asCoroutineDispatcher
import java.net.*
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.util.zip.CRC32

// These fixtures never ship in the controller app. Only a neutral pad is sent
// through uinput. Button and motion samples stay inside the loopback socket.
object CoreCheck {
    @Suppress("DEPRECATION")
    @JvmStatic fun installer(ctx: Context) {
        val apk = ShizukuInstaller.packageFile(ctx)
        val info = ctx.packageManager.getPackageArchiveInfo(apk.path,android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES)
        check(info?.packageName == SHIZUKU_PACKAGE && info.versionName?.startsWith(ShizukuInstaller.BUILD) == true)
        val cert = info!!.signingInfo!!.apkContentsSigners.single().toByteArray()
        val fingerprint = java.security.MessageDigest.getInstance("SHA-256").digest(cert)
        check(fingerprint.joinToString("") { "%02x".format(it) } == "268b5590e868fb08bae7e0ac413564cd1ff88f5ccff74af9dbd0dc918e30db30")
        check(ShizukuInstaller.install(ctx,apk).data?.authority == ctx.packageName+".installer")
        check(!ShizukuInstaller.validStarter("/data/app/other/lib/arm64/libshizuku.so"))
        if (ShizukuInstaller.trusted(ctx)) check(ShizukuInstaller.starter(ctx).endsWith("/libshizuku.so"))
    }

    // Submit non-numeric text through the notification's actual PendingIntent.
    // No system pairing or network activity is needed for this validation.
    @JvmStatic fun checkRetry(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        fun awaitAction(retry: Boolean): android.app.Notification.Action {
            val deadline = now() + 4000
            while (now() < deadline) {
                val n = nm.activeNotifications.firstOrNull { it.id == 43 }?.notification
                val title = n?.extras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()
                if (n != null && title != null && title.contains("重新") == retry) return n.actions.single()
                Thread.sleep(50)
            }
            error("No notification action for retry=$retry")
        }
        val before = LocalShizuku.paired(ctx)
        val first = awaitAction(false)
        val data = Intent()
        RemoteInput.addResultsToIntent(first.remoteInputs,data,Bundle().apply { putCharSequence("code","invalid") })
        first.actionIntent.send(ctx,0,data)
        val second = awaitAction(true)
        check(second.actionIntent != first.actionIntent && LocalShizuku.state.value.waiting)
        check(before == LocalShizuku.paired(ctx))
    }

    @JvmStatic fun checkCancelled(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val deadline = now() + 3000
        while (nm.activeNotifications.any { it.id == 43 } && now() < deadline) Thread.sleep(50)
        check(!LocalShizuku.state.value.busy && nm.activeNotifications.none { it.id == 43 })
    }

    @JvmStatic fun waitForPair(ctx: Context) {
        val deadline = now() + 1_015_000
        while (LocalShizuku.state.value.busy && now() < deadline) Thread.sleep(100)
        val state = LocalShizuku.state.value
        check(!state.busy && state.message.isEmpty() && LocalShizuku.paired(ctx)) { state.message }
    }

    @JvmStatic fun loopback() {
        check(Side.discover(byteArrayOf(1,0,3,126,5,103,32,0,1,0,0,0,0,0,0,0,15)) == Side.LEFT)
        val l = byteArrayOf(1,16,32,0,7,0,8,-128)
        val r = byteArrayOf(2,32,2,0,7,0,8,-128)
        Session(1) { _,_ -> }.use { pro ->
            check(pro.accept(Source.PRO,byteArrayOf(1,16,2,0,0,0,8,-128,0,8,-128),1,1))
            check(pro.frame!!.output.keys == 4096)
        }
        DsuServer(0,::now).use { server ->
            val start = now()
            while (server.boundPort == 0 && now() - start < 2000) Thread.sleep(5)
            check(server.boundPort > 0) { server.status }
            DatagramSocket().use { client ->
                client.soTimeout = 2000
                val packet = ByteBuffer.allocate(28).order(LITTLE_ENDIAN)
                packet.put("DSUC".toByteArray()).putShort(1001).putShort(12).putInt(0).putInt(42).putInt(Dsu.DATA)
                packet.putInt(8,CRC32().apply { update(packet.array()) }.value.toInt())
                client.send(DatagramPacket(packet.array(),28,InetAddress.getByName("127.0.0.1"),server.boundPort))
                fun read(): ByteBuffer {
                    val p = DatagramPacket(ByteArray(128),128)
                    client.receive(p)
                    check(p.length == 100 && String(p.data,0,4) == "DSUS" && p.data[20].toInt() == 0)
                    return ByteBuffer.wrap(p.data).order(LITTLE_ENDIAN)
                }
                read()
                Session(1,grip=Grip.PAIR,output=server::offer).use { pair ->
                    check(!pair.accept(Source.RIGHT,r,1,1))
                    check(pair.accept(Source.LEFT,l,2,2))
                    check(pair.frame!!.output.keys == 0x1400)
                    val keys = read()
                    check(keys[37].toInt() == 33 && keys[50].toInt() == -1)
                    val imu = ByteBuffer.allocate(63).order(LITTLE_ENDIAN).putInt(1)
                        .putShort(52,4096).putShort(54,16384).array()
                    check(pair.accept(Source.FD2,imu,3,3))
                    val sample = read()
                    check(sample.getFloat(88) == 1000f && sample.getLong(68) == 3000L)
                    pair.tick(260)
                    val released = read()
                    check(released[31].toInt() == 0 && released.getInt(36) == 0)
                }
            }
        }
    }

    @JvmStatic fun neutralPad(ctx: Context) = runBlocking {
        val manager = ctx.getSystemService(InputManager::class.java)
        fun devices() = manager.inputDeviceIds.count {
            manager.getInputDevice(it)?.name == "NS2ProCon Virtual Pad"
        }
        check(devices() == 0 && !Panel.live.value.running)
        withTimeout(5000) { while (gameAccess(ctx) != Access.GRANTED) delay(100) }
        val thread = HandlerThread("pad-test").apply { start() }
        val handler = Handler(thread.looper)
        try {
            withContext(handler.asCoroutineDispatcher()) {
                VirtualPad(ctx,handler) {}.use { pad ->
                    pad.enable()
                    withTimeout(12000) {
                        while (!pad.ready) {
                            check(pad.enabled) { pad.status }
                            delay(50)
                        }
                    }
                    Session(1,grip=Grip.PAIR) { f,_ -> pad.offer(f?.output) }.use { s ->
                        val neutral = byteArrayOf(1,16,0,0,7,0,8,-128)
                        s.accept(Source.LEFT,neutral,1,1)
                        s.accept(Source.RIGHT,neutral,2,2)
                        check(s.frame!!.output == Pad())
                        delay(300)
                        check(devices() == 1 && pad.ready)
                        s.tick(260)
                        check(s.frame == null)
                    }
                }
            }
        } finally { thread.quitSafely() }
        // A late Shizuku death callback must not post back to the stopped BLE worker.
        withTimeout(5000) { while (devices() != 0 || thread.isAlive) delay(50) }
        delay(350)
        check(devices() == 0)
    }
}
