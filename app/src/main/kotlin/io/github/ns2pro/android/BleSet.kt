@file:android.annotation.SuppressLint("MissingPermission")

package io.github.ns2pro.android

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.*
import android.content.Context
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import io.github.ns2pro.protocol.*
import kotlinx.coroutines.*
import java.io.IOException

data class Devices(val primary: BluetoothDevice, val left: BluetoothDevice?, val addresses: Addresses)

suspend fun findPads(context: Context, worker: Handler, grip: Grip, remembered: Addresses?,
                     log: (String) -> Unit): Devices {
    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        ?: throw RadioUnavailable("这台设备没有蓝牙适配器")
    if (!adapter.isEnabled) throw RadioUnavailable("蓝牙未开启，请打开系统蓝牙后重试")
    if (Build.VERSION.SDK_INT == 30 && !context.getSystemService(LocationManager::class.java).isLocationEnabled)
        throw RadioUnavailable("Android 11 扫描需要打开系统定位开关")
    val scanner = adapter.bluetoothLeScanner ?: throw RadioUnavailable("无法启动低功耗蓝牙扫描")
    val result = CompletableDeferred<Devices>()
    val discovery = Discovery(grip,remembered)
    val seen = mutableMapOf<String,BluetoothDevice>()
    val callback = object : ScanCallback() {
        override fun onScanResult(type: Int, item: ScanResult) {
            if (!result.isActive || !item.isConnectable) return
            val data = item.scanRecord?.getManufacturerSpecificData(MANUFACTURER) ?: return
            val at = item.timestampNanos / 1_000_000
            worker.post {
                if (!result.isActive || now() - at !in 0..2000) return@post
                val side = Side.discover(data) ?: return@post
                try {
                    val address = item.device.address
                    seen[address] = item.device
                    val before = discovery.waiting()
                    val found = discovery.offer(side,address,at)
                    if (found != null) {
                        result.complete(Devices(seen.getValue(found.primary),found.left?.let(seen::getValue),found))
                    } else discovery.waiting()?.takeIf { it != before }?.let {
                        log("已找到${side.label}，请长按${it.label}的 SYNC 键")
                    }
                } catch (e: SecurityException) {
                    result.completeExceptionally(e)
                }
            }
        }
        override fun onScanFailed(code: Int) {
            result.completeExceptionally(RadioUnavailable("蓝牙扫描失败（$code），请稍等 30 秒重试"))
        }
    }
    val roles = if (grip == Grip.PRO) listOf(Side.PRO) else listOf(Side.LEFT,Side.RIGHT)
    val filters = roles.map {
        ScanFilter.Builder().setManufacturerData(MANUFACTURER, byteArrayOf(1,0,3,126,5,it.pid.toByte(),32)).build()
    }
    val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
    try {
        scanner.startScan(filters,settings,callback)
        return withTimeoutOrNull(18000) { result.await() } ?: throw IOException(
            discovery.waiting()?.let { "没有找到${it.label}，请让左右两边同时滚灯后重试" }
                ?: "没有发现${grip.title}。请确认手柄没有连接其他设备，再长按 SYNC 重试。")
    } finally {
        result.cancel()
        runCatching { scanner.stopScan(callback) }
    }
}

// Every GATT serializes its own writes. All callbacks share the BLE dispatcher.
// Only the set can start a session epoch, so the second link cannot erase the first.
class BleSet(app: Context, worker: Handler, devices: Devices, private val session: Session,
             private val log: (String) -> Unit) {
    private val primary = BleLink(app,worker,devices.primary,
        if (session.paired) Side.RIGHT else Side.PRO,session,log)
    private val left = devices.left?.let { BleLink(app,worker,it,Side.LEFT,session,log) }
    private val links = listOfNotNull(left,primary)
    val isConnected get() = links.all { it.isConnected }
    val mtu get() = links.minOf { it.mtu }
    val sticks get() = if (left == null) primary.sticks else "左 ${left.sticks} · 右 ${primary.sticks}"
    val motionInfo get() = primary.motionInfo
    val rumbleInfo get() = if (left == null || left.rumbleInfo == primary.rumbleInfo) primary.rumbleInfo
        else "左 ${left.rumbleInfo} · 右 ${primary.rumbleInfo}"
    val canRumble get() = links.any { it.canRumble }

    suspend fun checkLinks() {
        for (link in links) if (link.lost.isCompleted) throw IOException(link.lost.await())
    }

    private suspend fun both(action: suspend (BleLink) -> Unit) = coroutineScope {
        links.map { async { action(it) } }.awaitAll()
    }

    suspend fun open() {
        session.pause()
        both { it.open() }
        checkLinks()
        session.select(session.primary,now())
        both { it.input(true) }
        both { it.vibrate(Effect(),0,true) }
        log(if (session.paired) "已订阅两只手柄，等待左右输入" else "已订阅，等待首份有效输入")
    }

    suspend fun recover() {
        session.pause()
        log("输入超时，正在重新订阅")
        both { it.input(false) }
        session.select(session.source,now(),true)
        both { it.input(true) }
    }

    suspend fun motion() = primary.motion()
    suspend fun vibrate(effect: Effect, gain: Int) {
        for (link in links) link.vibrate(effect,gain)
    }
    suspend fun close() { both { it.close() } }
}
