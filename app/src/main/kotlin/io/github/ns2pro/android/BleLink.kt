@file:Suppress("DEPRECATION")
@file:android.annotation.SuppressLint("MissingPermission")

package io.github.ns2pro.android

import android.bluetooth.*
import android.content.Context
import android.os.Build
import android.os.Handler
import io.github.ns2pro.protocol.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.io.IOException

private val SERVICE = UUID.fromString("ab7de9be-89fe-49ad-828f-118f09df7fd0")
private val Side.inputId get() = when (this) {
    Side.PRO -> UUID.fromString("7492866c-ec3e-4619-8258-32755ffcc0f8")
    Side.LEFT -> UUID.fromString("cc1bbbb5-7354-4d32-a716-a81cb241a32a")
    Side.RIGHT -> UUID.fromString("d5a9e01e-2ffc-4cca-b20c-8b67142bf442")
}
private val FD2 = UUID.fromString("ab7de9be-89fe-49ad-828f-118f09df7fd2")
private val CMD = UUID.fromString("649d4ac9-8eb7-4e6c-af44-1ea54fe5f005")
private val ACK = UUID.fromString("c765a961-d9d8-4d36-a20a-5315b111836a")
private val Side.rumbleId get() = when (this) {
    Side.PRO -> UUID.fromString("cc483f51-9258-427d-a939-630c31f72b05")
    Side.LEFT -> UUID.fromString("289326cb-a471-485d-a8f4-240c14f18241")
    Side.RIGHT -> UUID.fromString("fa19b0fb-cd1f-46a7-84a1-bbb09e00c149")
}
private val CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

class RadioUnavailable(message: String) : IOException(message)
private class Refused(message: String) : IOException(message)

// The dispatcher owns every mutable field. The binder callback only timestamps,
// copies bytes and posts them. A timed-out Android operation poisons this GATT.
class BleLink(private val app: Context, private val worker: Handler, private val device: BluetoothDevice,
              val side: Side, private val session: Session, private val report: (String) -> Unit) : BluetoothGattCallback() {
    private val nativeId = side.inputId
    private val vibe = side.rumbleId
    private val restore = if (side == Side.PRO) Control.PRO else Control.RIGHT
    private fun log(message: String) = report(if (session.paired) "${side.label} · $message" else message)
    private var gatt: BluetoothGatt? = null
    private var disposed = false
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

    @Synchronized private fun dispatch(g: BluetoothGatt, action: () -> Unit) {
        if (disposed) return
        worker.post { if (g === gatt && !lost.isCompleted) action() }
    }

    private fun fail(message: String) {
        unsafe = true
        active = false
        session.close()
        lost.complete("${side.label} · $message")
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
                nativeId, FD2 -> {
                    if (id == FD2 && !commonOn) return@dispatch
                    session.mapping = Panel.options.value.mapping
                    session.accept(if (id == nativeId) side.channel else Source.FD2,data,at,now())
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
        operation("写入$id",if (id == vibe) 1000 else 3000) { g ->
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
        gatt = device.connectGatt(app,false,this,BluetoothDevice.TRANSPORT_LE)
            ?: throw IOException("无法建立蓝牙连接")
        withTimeoutOrNull(15000) { connected.await() } ?: throw IOException("连接超时，请再次按住 SYNC")
        log("蓝牙已连接，正在协商 MTU")
        try { operation("MTU") { it.requestMtu(247) } }
        catch (_: Refused) { log("未扩大 MTU，尝试基础输入") }
        operation("服务",10000) { it.discoverServices() }
        service = gatt!!.getService(SERVICE) ?: throw IOException("没有找到${side.label}的蓝牙服务")
        canRumble = mtu >= (if (side == Side.PRO) 36 else 20) && service.getCharacteristic(vibe)?.let {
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
            // Each Joy-Con has a single stick, stored in the first slot on both halves.
            val first = read(CalSlot.USER_L,CalSlot.FACTORY_L)
            if (side == Side.RIGHT) session.right = first else session.left = first
            if (side == Side.PRO) session.right = read(CalSlot.USER_R,CalSlot.FACTORY_R)
        } catch (e: Refused) { log("读取摇杆校准受限，${e.message}") }
        sticks = if (session.paired) {
            if (calibrated == 1) "已校准" else "默认值"
        } else if (calibrated == 2) "手柄校准值" else "已读取 $calibrated / 2，缺失侧使用默认值"
    }

    suspend fun input(on: Boolean) {
        subscribe(if (switched) FD2 else nativeId,on)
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
                subscribe(nativeId,false)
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
            log(if (switched) "FD2 同步接收按键和六轴" else "按键与 FD2 体感并行接收")
        } catch (e: Refused) {
            motionInfo = "六轴不可用，${e.message}"
            log(motionInfo)
            commonOn = false
            session.clearMotion()
            if (hadMotion) try { command(Control.STOP_IMU) } catch (_: Refused) {}
            if (switched) {
                try { command(restore) } catch (_: Refused) {}
                session.select(session.primary,now())
                subscribe(nativeId)
                switched = false
            }
            if (!waitFor(2000) { session.frame != null }) throw IOException("未恢复原按键通道")
            log("已保留基础输入")
        }
    }

    suspend fun vibrate(effect: Effect, gain: Int, force: Boolean = false) {
        if (!canRumble) return
        val moving = effect != Effect() && gain > 0
        if (!force && !lastActive && !moving) return
        try {
            write(vibe,effect.encode(seq++,gain / 100.0,side))
            lastActive = moving
            rumbleInfo = if (moving) "正在发送震动" else "可测试"
        } catch (e: Refused) {
            if (lastActive) try { write(vibe,Effect().encode(seq++,0.0,side)) } catch (_: Refused) {}
            canRumble = false
            rumbleInfo = "震动通道拒绝写入，按键可继续使用"
        }
    }

    suspend fun close() {
        try {
            if (isConnected && !unsafe) withTimeoutOrNull(750) {
                if (canRumble) vibrate(Effect(),0,true)
                if (hadMotion) write(CMD,Control.STOP_IMU.bytes())
                if (switched) write(CMD,restore.bytes())
            }
        } catch (_: Exception) {
            log("清理写入未完成，关闭蓝牙连接")
        } finally {
            synchronized(this) { disposed = true }
            val old = gatt
            gatt = null
            active = false
            runCatching { old?.disconnect() }
            runCatching { old?.close() }
        }
    }
}
