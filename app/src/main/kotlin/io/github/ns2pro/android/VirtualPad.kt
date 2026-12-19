package io.github.ns2pro.android

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.hardware.input.InputManager
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import io.github.ns2pro.protocol.Effect
import io.github.ns2pro.protocol.Pad
import io.github.ns2pro.protocol.OutputGate
import java.util.concurrent.atomic.AtomicBoolean
import rikka.shizuku.Shizuku
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

class VirtualPad(private val context: Context, private val worker: Handler,
                 private val feedback: (Effect) -> Unit) : AutoCloseable {
    private val manager = context.getSystemService(InputManager::class.java)
    private var active: Bridge? = null
    private var latest: Pad? = null
    var status = "未开启"
        private set
    var ready = false
        private set
    val enabled get() = active != null

    private fun device() = manager.inputDeviceIds.asSequence().mapNotNull { manager.getInputDevice(it) }
        .firstOrNull { it.name == "NS2ProCon Virtual Pad" && it.vendorId == 0x1209 && it.productId == 0x4e32 }

    private fun checkDevice(d: InputDevice): Boolean {
        if (!d.supportsSource(InputDevice.SOURCE_GAMEPAD) || !d.supportsSource(InputDevice.SOURCE_JOYSTICK)) return false
        val buttons = intArrayOf(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1,
            KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2, KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR)
        return d.hasKeys(*buttons).all { it } &&
            listOf(MotionEvent.AXIS_X,MotionEvent.AXIS_Y,MotionEvent.AXIS_Z,MotionEvent.AXIS_RZ,
                MotionEvent.AXIS_HAT_X,MotionEvent.AXIS_HAT_Y).all { d.getMotionRange(it) != null }
    }

    fun enable() {
        if (enabled) return
        try {
            if (!Shizuku.pingBinder()) return disable("Shizuku 未运行，基础输入仍可用")
            if (Shizuku.checkSelfPermission() != 0) return disable("未获 Shizuku 授权")
            if (device() != null) return disable("已存在同名虚拟手柄，等待移除后重试")
            status = "正在检查 uinput 权限和内核支持"
            val bridge = Bridge()
            active = bridge
            bridge.start()
        } catch (_: Exception) { disable("无法启动 Shizuku 服务") }
    }

    fun disable(message: String = "未开启") {
        val old = active
        active = null
        ready = false
        SystemProbe.select()
        status = message
        feedback(Effect())
        old?.finish()
    }
    override fun close() = disable()
    fun resetEffects() { active?.clearFeedback?.set(true) }
    fun offer(value: Pad?) {
        latest = value
        if (ready) active?.offer(value)
    }

    private data class Event(val pad: Pad?, val at: Long = now())

    // Binder I/O is isolated from both BLE and Compose. The remote watchdog and
    // death recipient release /dev/uinput if either process stops responding.
    private inner class Bridge : ServiceConnection {
        private val args = Shizuku.UserServiceArgs(ComponentName(context,PadService::class.java))
            .tag("ns2pro.pad").processNameSuffix("uinput").version(1).daemon(false)
        private val token = Binder()
        private val queue = ArrayBlockingQueue<Event>(256)
        @Volatile private var done = false
        @Volatile private var remote: IPad? = null
        val clearFeedback = AtomicBoolean(true)
        private val gate = OutputGate()
        private var previousId = -1
        private var opened = 0L
        private var rumble = false
        private val death = Shizuku.OnBinderDeadListener { error("Shizuku 已停止") }

        fun start() {
            Shizuku.addBinderDeadListener(death)
            Shizuku.bindUserService(args,this)
            worker.postDelayed({ if (!done && remote == null) error("Shizuku 响应超时，请先打开 Shizuku 再回来重试") },8000)
        }
        // UserService death can be delivered after unbind and HandlerThread shutdown.
        // Serialize enqueue with revocation, then recheck ownership on the worker.
        @Synchronized private fun postIfActive(action: () -> Unit) {
            if (done) return
            worker.post { if (!done && active === this) action() }
        }
        private fun error(reason: String) {
            postIfActive { disable("$reason，基础输入仍可用") }
        }
        override fun onServiceDisconnected(name: ComponentName?) = error("授权服务已断开")
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (done || remote != null) return
            val api = IPad.Stub.asInterface(binder) ?: return error("服务接口不可用")
            remote = api
            Thread({ runOutput(api) },"NS2-output").start()
        }
        fun offer(pad: Pad?) {
            val event = Event(pad)
            if (!gate.update(pad,event.at)) return
            if (pad == null) { queue.clear(); clearFeedback.set(true) }
            if (!queue.offer(event)) error("输出积压，已释放按键")
        }
        private fun verify() {
            if (done || active !== this) return
            try {
                val d = device()
                if (d == null || !checkDevice(d)) {
                    if (ready) return error("系统手柄已移除或按键轴发生变化")
                    if (now() - opened > 4000) return error("Android 未识别完整手柄按键和轴")
                } else if (!ready) {
                    ready = true
                    previousId = d.id
                    SystemProbe.select(d.id)
                    status = "InputDevice #${d.id} · " + if (rumble) "已声明 FF_RUMBLE" else "无震动反馈"
                    offer(latest)
                } else if (previousId != d.id) return error("系统手柄已更换，请重新启用")
                worker.postDelayed(::verify,500)
            } catch (_: Exception) { error("无法核对系统输入设备") }
        }

        private fun runOutput(api: IPad) {
            var owns = false
            try {
                if (done) return
                val result = api.openPad(token)
                if (result < 0) return error(when (result) {
                    -1,-13 -> "系统拒绝访问 /dev/uinput"
                    -2,-19 -> "找不到 uinput 设备"
                    -16 -> "虚拟手柄正在使用中"
                    -95 -> "内核不支持所需 uinput 接口"
                    -1000 -> "授权服务无法载入原生库"
                    else -> "创建失败（$result）"
                })
                owns = true
                rumble = result == 1
                opened = now()
                postIfActive(::verify)
                var frame = Pad()
                var lastCheck = 0L
                var lastPost = 0L
                var previous = 0L
                while (!done) {
                    val event = queue.poll(10, TimeUnit.MILLISECONDS)
                    if (done) break
                    if (event != null) {
                        if (event.pad != null && now() - event.at > 120) return error("系统输入延迟过高")
                        frame = event.pad ?: Pad()
                    }
                    if (now() - lastCheck > 1000) {
                        lastCheck = now()
                        if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != 0) return error("授权已失效")
                    }
                    val at = now()
                    val clear = clearFeedback.getAndSet(false) || !gate.available(at)
                    val levels = api.submit(gate.outgoing(frame,at).axes(),clear)
                    if (levels < 0) return error("系统手柄写入失败")
                    if (previous != levels || (levels != 0L && now() - lastPost > 50)) {
                        if (previous == 0L && levels != 0L) postIfActive { SystemProbe.feedback(previousId) }
                        previous = levels
                        lastPost = now()
                        val effect = Effect.feedback((levels ushr 16).toInt(),levels.toInt() and 65535)
                        postIfActive { if (!clearFeedback.get() && gate.available(now())) feedback(effect) }
                    }
                }
            } catch (_: Exception) { error("系统手柄服务通信中断") }
            finally { if (owns) runCatching { api.closePad() } }
        }

        fun finish() {
            synchronized(this) { done = true }
            gate.revoke()
            runCatching { Shizuku.removeBinderDeadListener(death) }
            runCatching { Shizuku.unbindUserService(args,this,true) }
        }
    }
}
