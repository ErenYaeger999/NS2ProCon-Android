@file:Suppress("DEPRECATION")
@file:android.annotation.SuppressLint("MissingPermission")

package io.github.ns2pro.android

import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import io.github.ns2pro.protocol.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.io.IOException

private val SERVICE = UUID.fromString("ab7de9be-89fe-49ad-828f-118f09df7fd0")
private val PRO = UUID.fromString("7492866c-ec3e-4619-8258-32755ffcc0f8")
private val FD2 = UUID.fromString("ab7de9be-89fe-49ad-828f-118f09df7fd2")
private val CMD = UUID.fromString("649d4ac9-8eb7-4e6c-af44-1ea54fe5f005")
private val ACK = UUID.fromString("c765a961-d9d8-4d36-a20a-5315b111836a")
private val VIBE = UUID.fromString("cc483f51-9258-427d-a939-630c31f72b05")
private val CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

class RadioUnavailable(message: String) : IOException(message)
private class Refused(message: String) : IOException(message)

suspend fun findPad(context: Context, address: String?): BluetoothDevice {
    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        ?: throw RadioUnavailable("这台设备没有蓝牙适配器")
    if (!adapter.isEnabled) throw RadioUnavailable("蓝牙未开启，请打开系统蓝牙后重试")
    if (Build.VERSION.SDK_INT == 30 && !context.getSystemService(LocationManager::class.java).isLocationEnabled)
        throw RadioUnavailable("Android 11 扫描需要打开系统定位开关")
    val scanner = adapter.bluetoothLeScanner ?: throw RadioUnavailable("无法启动低功耗蓝牙扫描")
    val result = CompletableDeferred<BluetoothDevice>()
    val callback = object : ScanCallback() {
        override fun onScanResult(type: Int, item: ScanResult) {
            if (item.isConnectable && advertisement(item.scanRecord?.getManufacturerSpecificData(MANUFACTURER)) == Advert.SYNC &&
                (address == null || item.device.address == address)) result.complete(item.device)
        }
        override fun onScanFailed(code: Int) {
            result.completeExceptionally(RadioUnavailable("蓝牙扫描失败（$code），请稍等 30 秒重试"))
        }
    }
    val filter = ScanFilter.Builder().setManufacturerData(MANUFACTURER, byteArrayOf(1,0,3,126,5,105,32)).build()
    val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
    try {
        scanner.startScan(listOf(filter),settings,callback)
        return withTimeoutOrNull(18000) { result.await() }
            ?: throw IOException("没有发现匹配的手柄，请靠近手机并长按 SYNC 至灯光滚动")
    } finally {
        result.cancel()
        runCatching { scanner.stopScan(callback) }
    }
}

// The dispatcher owns every mutable field. The binder callback only timestamps,
// copies bytes and posts them. A timed-out Android operation poisons this GATT.
class BleLink(private val app: Context, private val worker: Handler, private val device: BluetoothDevice,
              private val session: Session, private val log: (String) -> Unit) : BluetoothGattCallback() {
    private var gatt: BluetoothGatt? = null
    private lateinit var service: BluetoothGattService
    private val connected = CompletableDeferred<Unit>()
    val lost = CompletableDeferred<String>()
    private val lock = Mutex()
    private var pending: Pair<String,CompletableDeferred<Int>>? = null
    private var response: Pair<ByteArray,CompletableDeferred<ByteArray>>? = null
    private var unsafe = false
    private var active = false
    private var commonOn = false
    private var hadMotion = false
    private var switched = false
    private var seq = 0
    private var lastActive = false
    var mtu = 23
        private set
    var sticks = "等待读取"
        private set
    var motionInfo = "未开启"
        private set
    var rumbleInfo = "等待连接"
        private set
    var canRumble = false
        private set
    val isConnected get() = active && !lost.isCompleted

    private fun dispatch(g: BluetoothGatt, action: () -> Unit) {
        worker.post { if (g === gatt && !lost.isCompleted) action() }
    }

    private fun fail(message: String) {
        unsafe = true
        active = false
        session.close()
        lost.complete(message)
        connected.completeExceptionally(IOException(message))
        pending?.second?.completeExceptionally(IOException(message))
        response?.second?.completeExceptionally(IOException(message))
    }

    override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) = dispatch(g) {
        if (status == 0 && newState == BluetoothProfile.STATE_CONNECTED) {
            active = true
            connected.complete(Unit)
        } else if (status != 0 || newState == BluetoothProfile.STATE_DISCONNECTED)
            fail("手柄已断开（GATT $status），请检查距离和电量")
    }
    private fun complete(key: String, status: Int) {
        pending?.takeIf { it.first == key }?.second?.complete(status)
    }
    override fun onMtuChanged(g: BluetoothGatt, size: Int, status: Int) = dispatch(g) {
        if (status == 0) mtu = size
        complete("MTU",status)
    }
    override fun onServicesDiscovered(g: BluetoothGatt, status: Int) = dispatch(g) { complete("服务",status) }
    override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) = dispatch(g) {
        if (d.uuid == CCCD) complete("订阅" + d.characteristic.uuid,status)
    }
    override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) =
        dispatch(g) { complete("写入" + c.uuid,status) }

    @Deprecated("Android 11–12")
    override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
        receive(g,c.uuid,c.value ?: return)
    }
    override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, data: ByteArray) =
        receive(g,c.uuid,data)

    private fun receive(g: BluetoothGatt, id: UUID, bytes: ByteArray) {
        val at = now()
        val data = bytes.copyOf()
        dispatch(g) {
            when (id) {
                ACK -> response?.let { (req, wait) ->
                    if (data.size >= 8 && data[1].toInt() == 1 && data[0] == req[0] && data[3] == req[3] &&
                        (req[0].toInt() != 2 || (data.size >= 27 && (12..15).all { data[it] == req[it] })))
                        wait.complete(data)
                }
                PRO, FD2 -> {
                    if (id == FD2 && !commonOn) return@dispatch
                    session.mapping = Panel.options.value.mapping
                    session.accept(if (id == PRO) Source.PRO else Source.FD2,data,at,now())
                }
            }
        }
    }

    private suspend fun operation(key: String, timeout: Long = 4000, start: (BluetoothGatt) -> Boolean) =
        lock.withLock {
            val g = gatt ?: throw IOException("蓝牙已关闭")
            if (unsafe || !isConnected) throw IOException("蓝牙连接已失效")
            val wait = CompletableDeferred<Int>()
            pending = key to wait
            var issued = false
            try {
                issued = start(g)
                if (!issued) throw Refused("系统拒绝了 $key")
                val result = withTimeoutOrNull(timeout) { wait.await() }
                    ?: throw IOException("$key 超时，需重新连接")
                if (result != 0) throw Refused("$key 返回 $result")
            } finally {
                if (issued && !wait.isCompleted) unsafe = true
                pending = null
            }
        }

    private fun characteristic(id: UUID) = service.getCharacteristic(id)
        ?: throw Refused("手柄缺少通道 $id")

    private suspend fun subscribe(id: UUID, on: Boolean = true) {
        val c = characteristic(id)
        val d = c.getDescriptor(CCCD) ?: throw Refused("通道缺少通知配置")
        val value = if (on) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            else BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
        operation("订阅$id") { g ->
            if (!g.setCharacteristicNotification(c,on)) false
            else if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(d,value) == BluetoothStatusCodes.SUCCESS
            else { d.value = value; g.writeDescriptor(d) }
        }
    }

    private suspend fun write(id: UUID, bytes: ByteArray) {
        val c = characteristic(id)
        val type = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        operation("写入$id",if (id == VIBE) 1000 else 3000) { g ->
            if (Build.VERSION.SDK_INT >= 33) g.writeCharacteristic(c,bytes,type) == BluetoothStatusCodes.SUCCESS
            else { c.writeType = type; c.value = bytes; g.writeCharacteristic(c) }
        }
    }

    private suspend fun request(bytes: ByteArray): ByteArray {
        val wait = CompletableDeferred<ByteArray>()
        response = bytes to wait
        try {
            write(CMD,bytes)
            return withTimeoutOrNull(1200) { wait.await() } ?: throw Refused("未收到手柄指令响应")
        } finally { response = null }
    }

    private suspend fun command(which: Control) {
        if (!which.confirmed(request(which.bytes()))) throw Refused("手柄未确认 $which")
    }

    suspend fun open() {
        session.pause()
        gatt = device.connectGatt(app,false,this,BluetoothDevice.TRANSPORT_LE)
            ?: throw IOException("无法建立蓝牙连接")
        withTimeoutOrNull(15000) { connected.await() } ?: throw IOException("连接超时，请再次按住 SYNC")
        log("蓝牙已连接，正在协商 MTU")
        try { operation("MTU") { it.requestMtu(247) } }
        catch (_: Refused) { log("未扩大 MTU，尝试基础输入") }
        operation("服务",10000) { it.discoverServices() }
        service = gatt!!.getService(SERVICE) ?: throw IOException("没有找到 Pro 手柄服务")
        canRumble = mtu >= 36 && service.getCharacteristic(VIBE)?.let {
            it.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
        } == true
        rumbleInfo = if (canRumble) "可测试" else "MTU 不足或缺少震动通道"
        var calibrated = 0
        if (mtu >= 30) try {
            subscribe(ACK)
            suspend fun read(user: CalSlot, factory: CalSlot): Calibration {
                val value = user.parse(request(user.read())) ?: factory.parse(request(factory.read()))
                if (value != null) calibrated++
                return value ?: Calibration()
            }
            session.left = read(CalSlot.USER_L,CalSlot.FACTORY_L)
            session.right = read(CalSlot.USER_R,CalSlot.FACTORY_R)
        } catch (e: Refused) { log("读取摇杆校准受限，${e.message}") }
        sticks = if (calibrated == 2) "手柄校准值" else "已读取 $calibrated / 2，缺失侧使用默认值"
        log("正在订阅 0x09 按键通知")
        session.select(Source.PRO,now())
        subscribe(PRO)
        if (canRumble) vibrate(Effect(),0,true)
        log("已订阅，等待首份有效输入")
    }

    private suspend fun waitFor(ms: Long, test: () -> Boolean) =
        withTimeoutOrNull(ms) { while (!test()) delay(20); true } == true

    suspend fun motion() {
        if (mtu < 63 || service.getCharacteristic(FD2) == null) {
            motionInfo = "六轴需要更大 MTU 和 FD2 通道"
            return
        }
        motionInfo = "正在启用六轴"
        try {
            command(Control.MASK)
            hadMotion = true
            command(Control.ENABLE)
            commonOn = true
            subscribe(FD2)
            if (!waitFor(800) { session.motion != null && session.frame != null }) {
                log("正在切换到 FD2 公共报告")
                session.pause()
                switched = true
                subscribe(PRO,false)
                session.select(Source.FD2,now())
                command(Control.FD2)
                subscribe(FD2)
                if (!waitFor(900) { session.motion != null && session.frame != null }) {
                    command(Control.START)
                    command(Control.MASK)
                    command(Control.ENABLE)
                    command(Control.FD2)
                    subscribe(FD2)
                    if (!waitFor(1800) { session.motion != null && session.frame != null })
                        throw Refused("没有有效六轴首帧")
                }
            }
            motionInfo = "六轴数据中断，保留按键通道"
            log(if (switched) "FD2 同步接收按键和六轴" else "0x09 与 FD2 并行接收")
        } catch (e: Refused) {
            motionInfo = "六轴不可用，${e.message}"
            log(motionInfo)
            commonOn = false
            session.clearMotion()
            if (hadMotion) try { command(Control.STOP_IMU) } catch (_: Refused) {}
            if (switched) {
                try { command(Control.PRO) } catch (_: Refused) {}
                session.select(Source.PRO,now())
                subscribe(PRO)
                switched = false
            }
            if (!waitFor(2000) { session.frame != null }) throw IOException("未恢复原按键通道")
            log("已保留基础输入")
        }
    }

    suspend fun recover() {
        val id = if (session.source == Source.PRO) PRO else FD2
        session.pause()
        log("输入超时，正在重新订阅")
        subscribe(id,false)
        session.select(session.source,now(),true)
        subscribe(id)
    }

    suspend fun vibrate(effect: Effect, gain: Int, force: Boolean = false) {
        if (!canRumble) return
        val moving = effect != Effect() && gain > 0
        if (!force && !lastActive && !moving) return
        try {
            write(VIBE,effect.encode(seq++,gain / 100.0))
            lastActive = moving
            rumbleInfo = if (moving) "正在发送震动" else "可测试"
        } catch (e: Refused) {
            if (lastActive) try { write(VIBE,Effect().encode(seq++,0.0)) } catch (_: Refused) {}
            canRumble = false
            rumbleInfo = "震动通道拒绝写入，按键可继续使用"
        }
    }

    suspend fun close() {
        session.close()
        try {
            if (isConnected && !unsafe) withTimeoutOrNull(750) {
                if (canRumble) vibrate(Effect(),0,true)
                if (hadMotion) write(CMD,Control.STOP_IMU.bytes())
                if (switched) write(CMD,Control.PRO.bytes())
            }
        } catch (_: Exception) {
            log("清理写入未完成，关闭蓝牙连接")
        } finally {
            val old = gatt
            gatt = null
            active = false
            runCatching { old?.disconnect() }
            runCatching { old?.close() }
        }
    }
}
