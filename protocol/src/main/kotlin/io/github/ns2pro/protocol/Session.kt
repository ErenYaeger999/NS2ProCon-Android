package io.github.ns2pro.protocol

import kotlin.math.sqrt

enum class Control(val cmd: Int, val sub: Int, val arg: Int) {
    MASK(12, 2, 39), ENABLE(12, 4, 39), STOP_IMU(12, 5, 4),
    FD2(3, 10, 5), PRO(3, 10, 9), START(3, 13, 1);
    fun bytes() = if (this == START) byteArrayOf(3,-111,1,13,0,8,0,0,1,0,-1,-1,-1,-1,-1,-1)
        else byteArrayOf(cmd.toByte(), -111, 1, sub.toByte(), 0, 4, 0, 0, arg.toByte(), 0, 0, 0)
    fun confirmed(data: ByteArray) = data.size >= 8 && data.u(0) == cmd && data.u(1) == 1 &&
        data.u(3) == sub && (cmd != 12 || (data.size >= 12 && data.int(8) == 0))
}

data class Vec(val x: Double = 0.0, val y: Double = 0.0, val z: Double = 0.0) {
    operator fun minus(v: Vec) = Vec(x - v.x, y - v.y, z - v.z)
    operator fun plus(v: Vec) = Vec(x + v.x, y + v.y, z + v.z)
    operator fun div(n: Int) = Vec(x / n, y / n, z / n)
    val square get() = x*x + y*y + z*z
    val length get() = sqrt(square)
}

data class Motion(val gyro: Vec, val accel: Vec, val at: Long) {
    companion object {
        fun parse(bytes: ByteArray, at: Long): Motion? {
            if (bytes.size < 60) return null
            fun short(i: Int) = bytes.le(i).toShort().toInt()
            fun axes(i: Int, gain: Double) = Vec(short(i)*gain, short(i+4)*gain, -short(i+2)*gain)
            val accel = axes(48, 1.0 / 4096)
            if (accel.length < .05) return null
            return Motion(axes(54, .07), accel, at)
        }
    }
}

class ZeroPoint(saved: Vec? = null, private val persist: (Vec) -> Unit = {}) {
    var bias = saved?.takeIf { it.length <= 20 }
        private set
    private var begin = 0L
    private var stable = 0L
    private var count = 0
    private var sum = Vec()
    private var gravity = Vec()
    private var squares = 0.0
    private var previous: Motion? = null
    var status = if (bias == null) "可静置校准" else "已载入本机零点"
        private set
    val active get() = begin > 0
    fun start(now: Long) {
        begin = now
        reset()
        status = "请静置手柄约 2 秒"
    }
    private fun reset() {
        stable = 0
        count = 0
        sum = Vec()
        gravity = Vec()
        squares = 0.0
        previous = null
    }
    fun cancel() {
        if (active) status = "校准已取消，保留原零点"
        begin = 0
        reset()
    }
    fun submit(value: Motion): Motion {
        val g = value.gyro
        val a = value.accel
        val old = previous
        if (active && value.at - begin > 12000) cancel()
        if (active) {
            if (g.length >= 15 || a.length <= .8 || a.length >= 1.2 ||
                (old != null && (value.at - old.at > 120 || (g - old.gyro).length >= 1.5 ||
                    (a - old.accel).length >= .04))) {
                reset()
                status = "检测到移动，请放稳"
            } else {
                if (stable == 0L) stable = value.at
                count++
                sum += g
                gravity += a
                squares += g.square
                val duration = value.at - stable
                status = "静置校准 ${(duration / 20).coerceAtMost(100)}%"
                if (duration >= 2000 && count >= 20) {
                    val mean = sum / count
                    if (squares / count - mean.square <= .12 && (gravity / count).length >= .8 && mean.length <= 20) {
                        bias = mean
                        begin = 0
                        status = "本次零点已应用"
                        persist(mean)
                    } else reset()
                }
            }
            previous = value
        }
        return value.copy(gyro = if (active) Vec() else g - (bias ?: Vec()))
    }
}

enum class Health { WAIT, LIVE, RECOVER, STOP, CLOSED }

// Single owner on the BLE worker. All times are elapsedRealtime milliseconds.
// A new instance belongs to each physical GATT connection.
class Session(start: Long, val zero: ZeroPoint = ZeroPoint(), private val output: (Frame?, Motion?) -> Unit) {
    var source = Source.PRO
        private set
    var left = Calibration()
    var right = Calibration()
    var mapping = Mapping()
    var frame: Frame? = null
        private set
    var motion: Motion? = null
        private set
    var power: Power? = null
        private set
    var recent: Frame? = null
        private set
    var pressedAt = 0L
        private set
    var count = 0L
        private set
    var dropped = 0L
        private set
    var lastAt = 0L
        private set
    var maxGap = 0L
        private set
    private var capture: ButtonCapture? = null
    val capturing get() = capture?.slot

    fun beginCapture(slot: String, at: Long, save: (Target) -> Unit) {
        if (frame == null || capture != null || closed || paused) return
        capture = ButtonCapture(slot,at,save)
        recent = null
        frame = frame?.copy(output=Pad())
        output(null,null)
    }
    fun cancelCapture(at: Long) { capture?.cancel(at) }

    private var since = start
    private var observed = 0L
    private var seq = 0
    private var closed = false
    private var paused = false
    private var recovering = false

    fun pause() {
        paused = true
        clear()
    }

    fun select(next: Source, now: Long, recovery: Boolean = false) {
        if (closed) return
        clear()
        source = next
        since = now
        lastAt = 0
        observed = 0
        paused = false
        recovering = recovering || recovery
    }

    fun close() {
        if (closed) return
        closed = true
        clear()
    }

    fun clearMotion() {
        motion = null
        zero.cancel()
        if (frame != null) output(frame, null)
    }

    private fun clear() {
        capture = null
        motion = null
        recent = null
        frame = null
        zero.cancel()
        output(null, null)
    }

    private fun reject(): Boolean { dropped++; return false }

    fun accept(channel: Source, bytes: ByteArray, at: Long, now: Long): Boolean {
        if (closed || paused || at <= 0 || at < since || at < lastAt || now - at !in 0..120) return reject()
        val fd = channel == Source.FD2
        if (fd) {
            if (bytes.size < 16 || at < observed) return reject()
            val next = bytes.int(0)
            val continuous = observed > 0 && at - observed <= 120
            observed = at
            // Signed subtraction intentionally wraps at the unsigned 32-bit boundary.
            if (continuous && next - seq <= 0) return reject()
            seq = next
        }
        if (frame != null && now - lastAt > 1000) clear()
        if (channel != source && (!fd || frame == null)) return reject()
        if (motion?.let { now - it.at > 120 } == true) {
            motion = null
            zero.cancel()
        }
        val imu = if (fd) Motion.parse(bytes, at) else null
        if (imu != null) motion = zero.submit(imu)
        if (channel != source) {
            if (imu != null && capture == null) output(frame, motion)
            return imu != null
        }
        val decoded = decode(source, bytes, mapping, left, right, power) ?: return reject()
        power = decoded.power
        if (lastAt != 0L) maxGap = maxOf(maxGap, at - lastAt)
        lastAt = at
        count++
        val captureEvent = capture
        if (captureEvent != null) {
            frame = decoded.copy(output=Pad())
            if (captureEvent.observe(decoded.raw,at)) capture = null
            return true
        }
        if ((decoded.raw and (frame?.raw ?: 0).inv()) != 0) {
            recent = decoded
            pressedAt = at
        }
        frame = decoded
        output(decoded, motion)
        return true
    }

    fun tick(now: Long): Health {
        if (closed) return Health.CLOSED
        if (paused) return Health.WAIT
        val age = now - (if (lastAt == 0L) since else lastAt)
        if (frame != null && age > 1000) clear()
        if (now - pressedAt > 1000) recent = null
        if (motion?.let { now - it.at > 120 } == true) {
            motion = null
            zero.cancel()
            if (capture == null) output(frame, null)
        }
        return when {
            frame != null -> Health.LIVE
            lastAt == 0L -> if (age >= (if (recovering) 3000 else 10000)) Health.STOP else Health.WAIT
            age >= 6000 && recovering -> Health.STOP
            age >= 3000 && !recovering -> Health.RECOVER
            else -> Health.WAIT
        }
    }
}
