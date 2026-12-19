package io.github.ns2pro.protocol

import kotlin.math.sqrt

enum class Control(val cmd: Int, val sub: Int, val arg: Int) {
    MASK(12, 2, 39), ENABLE(12, 4, 39), STOP_IMU(12, 5, 4),
    FD2(3, 10, 5), PRO(3, 10, 9), RIGHT(3, 10, 8), START(3, 13, 1);
    fun bytes() = when {
        this == START -> Native.command(3,0)
        this == RIGHT -> Native.command(4,8)
        cmd == 12 -> Native.command(1,sub)
        else -> Native.command(2,arg)
    }
    fun confirmed(data: ByteArray) = data.size >= 8 && data.u(0) == cmd && data.u(1) == 1 &&
        data.u(3) == sub && (cmd != 12 || (data.size >= 12 && data.int(8) == 0))
}

data class Vec(val x: Double = 0.0, val y: Double = 0.0, val z: Double = 0.0) {
    operator fun minus(v: Vec) = Vec(x - v.x, y - v.y, z - v.z)
    val square get() = x*x + y*y + z*z
    val length get() = sqrt(square)
}

data class Motion(val gyro: Vec, val accel: Vec, val at: Long)

class ZeroPoint(saved: Vec? = null, private val persist: (Vec) -> Unit = {}) {
    internal var core: Core? = null
    var bias = saved?.takeIf { it.length <= 20 }
        private set
    var status = if (bias == null) "可静置校准" else "已载入本机零点"
        private set
    var active = false
        private set
    fun start(now: Long) {
        active = core?.zero(now) == true
        status = if (active) "请静置手柄约 2 秒" else "请等待六轴数据"
    }
    fun cancel() {
        if (active) status = "校准已取消，保留原零点"
        active = false
        core?.zero(0)
    }
    internal fun sample(data: DoubleArray,at: Long): Motion? {
        fun vec(i: Int) = Vec(data[i],data[i+1],data[i+2])
        when (data[19].toInt()) {
            0 -> return null
            2 -> status = "检测到移动，请放稳"
            3 -> status = "静置校准 ${(data[20]*100).toInt()}%"
            4 -> status = "请保持静止"
            5 -> {
                active = false
                status = "本次零点已应用"
                val next = vec(21)
                bias = next
                persist(next)
            }
            6 -> cancel()
        }
        return Motion(vec(13),vec(16),at)
    }
}

enum class Health { WAIT, LIVE, RECOVER, STOP, CLOSED }

// Single owner on the BLE worker. All times are elapsedRealtime milliseconds.
// One logical controller owns either one Pro or two independent GATT links.
class Session(start: Long, val zero: ZeroPoint = ZeroPoint(), val grip: Grip = Grip.PRO,
              private val output: (Frame?, Motion?) -> Unit) : AutoCloseable {
    val paired = grip == Grip.PAIR
    val primary = if (paired) Source.RIGHT else Source.PRO
    private val core = Core(paired,zero.bias).also { zero.core = it }
    var leftPower: Power? = null
        private set
    var rightPower: Power? = null
        private set
    var source = primary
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
        if (paired || frame == null || capture != null || closed || paused) return
        capture = ButtonCapture(slot,at,save)
        recent = null
        frame = frame?.copy(output=Pad())
        output(null,null)
    }
    fun cancelCapture(at: Long) { capture?.cancel(at) }

    private var since = start
    private var closed = false
    private var paused = false
    private var recovering = false

    fun pause() {
        if (closed) return
        paused = true
        clear()
        core.reset()
    }

    fun select(next: Source, now: Long, recovery: Boolean = false) {
        if (closed) return
        require(next == primary || next == Source.FD2)
        clear()
        core.reset()
        source = next
        since = now
        lastAt = 0
        paused = false
        recovering = recovering || recovery
    }

    override fun close() {
        if (closed) return
        closed = true
        try { clear() } finally { zero.core = null; core.close() }
    }

    fun clearMotion() {
        motion = null
        zero.cancel()
        if (!closed && frame != null && capture == null) output(frame, null)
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
        if (frame != null && (now - lastAt > 1000 || !core.ready(now))) clear()
        val controls = channel == source || (paired && channel == Source.LEFT)
        if (!controls && (channel != Source.FD2 || frame == null)) return reject()
        if (motion?.let { now - it.at > 120 } == true) {
            motion = null
            zero.cancel()
        }
        core.configure(left,right,mapping)
        val result = core.ingest(channel,bytes,at,now,controls)
        if (result < 0) return reject()
        val values = core.values
        if (paired) {
            if (values[11] >= 0) leftPower = Power(values[11].toInt())
            if (values[12] >= 0) rightPower = Power(values[12].toInt())
            val l = leftPower
            val r = rightPower
            power = if (l == null || (r != null && r.percent <= l.percent)) r else l
        } else if (values[10] >= 0) power = Power(values[10].toInt())
        if (result == 0) return false // valid half, waiting for the other side
        if (channel == Source.FD2) zero.sample(values,at)?.let { motion = it }
        if (!controls) {
            if (capture == null) output(frame,motion)
            return true
        }
        val decoded = core.frame(power)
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
        if (frame != null && (age > 1000 || !core.ready(now))) clear()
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
