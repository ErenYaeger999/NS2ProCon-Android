package io.github.ns2pro.android

import android.os.Build
import android.os.VibrationEffect
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.roundToInt

data class Echo(val id: Int = -1, val key: String = "—", val axes: String = "—",
                val feedbackCount: Int = 0, val note: String = "")

// Only events from our verified virtual InputDevice, delivered to this foreground
// Activity. Never use BLE samples as evidence of Android dispatch or force feedback.
object SystemProbe {
    val events = MutableStateFlow(Echo())
    private var axesAt = 0L
    @Synchronized fun select(id: Int = -1) {
        events.value = Echo(id)
        axesAt = 0L
    }
    private fun matches(id: Int) = id >= 0 && events.value.id == id
    @Synchronized fun key(event: KeyEvent): Boolean {
        if (!matches(event.deviceId) || !event.isFromSource(InputDevice.SOURCE_GAMEPAD) &&
            !event.isFromSource(InputDevice.SOURCE_DPAD)) return false
        val name = KeyEvent.keyCodeToString(event.keyCode).removePrefix("KEYCODE_").removePrefix("BUTTON_")
        events.value = events.value.copy(key=name + if (event.action == KeyEvent.ACTION_UP) " 松开" else " 按下")
        return true
    }

    @Synchronized fun motion(event: MotionEvent): Boolean {
        if (!matches(event.deviceId) || !event.isFromSource(InputDevice.SOURCE_JOYSTICK)) return false
        fun axis(id: Int) = (event.getAxisValue(id)*100).roundToInt()
        val x = axis(MotionEvent.AXIS_X)
        val y = axis(MotionEvent.AXIS_Y)
        val z = axis(MotionEvent.AXIS_Z)
        val rz = axis(MotionEvent.AXIS_RZ)
        val hx = axis(MotionEvent.AXIS_HAT_X)
        val hy = axis(MotionEvent.AXIS_HAT_Y)
        if (event.eventTime - axesAt >= 33 || (x or y or z or rz or hx or hy) == 0) {
            axesAt = event.eventTime
            events.value = events.value.copy(axes="左 $x/$y  右 $z/$rz  方向 $hx/$hy")
        }
        return true
    }
    @Synchronized fun feedback(id: Int) {
        val e = events.value
        if (matches(id)) events.value = e.copy(feedbackCount=e.feedbackCount+1,note="收到非零 FF_RUMBLE")
    }

    @Suppress("DEPRECATION")
    fun testFeedback() {
        val id = events.value.id
        if (id < 0) return
        val message = runCatching {
            val device = InputDevice.getDevice(id) ?: return@runCatching "系统手柄已移除"
            if (device.name != "NS2ProCon Virtual Pad" || device.vendorId != 0x1209 || device.productId != 0x4e32)
                return@runCatching "设备已更换"
            val motor = if (Build.VERSION.SDK_INT >= 31) device.vibratorManager.defaultVibrator else device.vibrator
            if (!motor.hasVibrator()) "系统未向应用开放该手柄的震动"
            else {
                motor.vibrate(VibrationEffect.createOneShot(180,VibrationEffect.DEFAULT_AMPLITUDE))
                "已向系统请求 180 ms 震动，请核对反馈计数"
            }
        }.getOrElse { "系统拒绝手柄震动请求" }
        synchronized(this) { if (matches(id)) events.value = events.value.copy(note=message) }
    }
}
