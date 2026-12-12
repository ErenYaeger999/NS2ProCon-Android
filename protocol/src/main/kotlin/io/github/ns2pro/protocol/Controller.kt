package io.github.ns2pro.protocol

import kotlin.math.*

const val MANUFACTURER = 0x0553
const val VID = 0x057e
const val PID = 0x2069
internal fun ByteArray.u(i: Int) = this[i].toInt() and 255
internal fun ByteArray.le(i: Int) = u(i) or (u(i + 1) shl 8)
internal fun ByteArray.int(i: Int) = le(i) or (le(i + 2) shl 16)

enum class Advert { SYNC, OTHER_HOST, WAKE, UNKNOWN }

fun advertisement(data: ByteArray?): Advert? {
    if (data == null || data.size < 17 || data.le(0) != 1 || data.u(2) != 3 ||
        data.le(3) != VID || data.le(5) != PID) return null
    return when (data.u(9)) {
        0x81 -> Advert.WAKE
        0 -> if ((10..15).all { data.u(it) == 0 }) Advert.SYNC else Advert.OTHER_HOST
        else -> Advert.UNKNOWN
    }
}

enum class Source { PRO, FD2 }
enum class Layout { LABELS, POSITIONS }

// Ordinals match the Windows stored target IDs. Bits 10 and 11 are free in the
// internal button word and carry digital triggers to both Android and DSU.
enum class Target(val label: String, val raw: Int, val out: Int) {
    NONE("无", 0, 0),
    A("A", 2, 4096), B("B", 1, 8192), X("X", 8, 16384), Y("Y", 4, 32768),
    L("L", 4096, 256), R("R", 16, 512), ZL("ZL", 8192, 1024), ZR("ZR", 32, 2048),
    PLUS("+", 64, 16), MINUS("−", 16384, 32), LS("LS", 32768, 64), RS("RS", 128, 128),
    UP("↑", 2048, 1), DOWN("↓", 256, 2), LEFT("←", 1024, 4), RIGHT("→", 512, 8);

    fun logical(layout: Layout) = if (layout == Layout.LABELS) this else when (this) {
        A -> B
        B -> A
        X -> Y
        Y -> X
        else -> this
    }
    companion object {
        fun stored(id: Int) = entries.getOrNull(id) ?: NONE
    }
}

val specials = mapOf("HOME" to 65536, "截图" to 131072, "GR" to 262144, "GL" to 524288, "C" to 1048576)

data class Mapping(
    val layout: Layout = Layout.LABELS,
    val deadzone: Int = 6,
    val gl: Target = Target.NONE,
    val gr: Target = Target.NONE
) {
    fun apply(raw: Int): Int {
        val added = (if (raw and 0x80000 != 0) gl.raw else 0) or
            (if (raw and 0x40000 != 0) gr.raw else 0)
        // Rebuild the union every frame, so every source has to release.
        var down = raw or added
        if (added and 0x900 != 0 && down and 0x900 == 0x900) down = down and 0x900.inv()
        if (added and 0x600 != 0 && down and 0x600 == 0x600) down = down and 0x600.inv()
        var keys = 0
        for (t in Target.entries) if (down and t.raw != 0) keys = keys or t.logical(layout).out
        return keys
    }
}

data class Stick(val x: Double = 0.0, val y: Double = 0.0) {
    val length get() = hypot(x, y)
    fun zone(percent: Int): Stick {
        val d = percent.coerceIn(0, 30) / 100.0
        val r = length
        if (r <= d) return Stick()
        val scale = min(1.0, (r - d) / (1 - d)) / r
        return Stick(x * scale, y * scale)
    }
}

fun unpack(data: ByteArray, i: Int) = Stick((data.le(i) and 4095).toDouble(), (data.le(i + 1) ushr 4).toDouble())

data class Calibration(
    val center: Stick = Stick(2048.0, 2048.0),
    val max: Stick = Stick(1500.0, 1500.0),
    val min: Stick = max
) {
    fun scale(raw: Stick): Stick {
        val x = raw.x - center.x
        val y = raw.y - center.y
        return Stick((x / (if (x >= 0) max.x else min.x)).coerceIn(-1.0, 1.0),
            (y / (if (y >= 0) max.y else min.y)).coerceIn(-1.0, 1.0))
    }
}

enum class CalSlot(val address: Int) {
    USER_L(0x1fc042), FACTORY_L(0x130a8), USER_R(0x1fc062), FACTORY_R(0x130e8);

    fun read() = byteArrayOf(2, -111, 1, 4, 0, 8, 0, 0, 11, 126, 0, 0,
        address.toByte(), (address ushr 8).toByte(), (address ushr 16).toByte(), 0)

    fun parse(data: ByteArray): Calibration? {
        if (data.size < 27 || data.le(0) != 0x102 || data.u(3) != 4 ||
            data.u(8) != 11 || data.int(12) != address) return null
        val c = unpack(data, 16)
        val high = unpack(data, 19)
        val low = unpack(data, 22)
        if (c.x !in 256.0..3840.0 || c.y !in 256.0..3840.0 ||
            minOf(high.x, high.y, low.x, low.y) < 128) return null
        return Calibration(c, high, low)
    }
}

data class Power(val bits: Int) {
    val percent get() = ((bits shr 2 and 15) * 10).coerceAtMost(100)
    val charging get() = bits and 2 != 0
    val plugged get() = bits and 1 != 0
}

data class Pad(val keys: Int = 0, val left: Stick = Stick(), val right: Stick = Stick()) {
    fun axes() = intArrayOf(keys, (left.x * 32767).roundToInt(), (-left.y * 32767).roundToInt(),
        (right.x * 32767).roundToInt(), (-right.y * 32767).roundToInt())
}

data class Frame(val raw: Int, val left: Stick, val right: Stick, val output: Pad, val power: Power?)

private val fdBits = intArrayOf(2,3,0,1,6,7,9,10,16,18,19,17,22,23,8,11,12,13,24,25,14)

fun decode(source: Source, packet: ByteArray, mapping: Mapping, left: Calibration, right: Calibration,
           lastPower: Power? = null): Frame? {
    // Report ID is the characteristic, not the first byte of the notification.
    val pro = source == Source.PRO
    val start = if (pro) 5 else 10
    if (packet.size < start + 6) return null
    val raw = if (pro) packet.le(2) or ((packet.u(4) and 31) shl 16) else {
        val fd = packet.int(4)
        var keys = 0
        for (i in fdBits.indices) if (fd and (1 shl fdBits[i]) != 0) keys = keys or (1 shl i)
        keys
    }
    val l = left.scale(unpack(packet, start))
    val r = right.scale(unpack(packet, start + 3))
    return Frame(raw, l.zone(0), r.zone(0), Pad(mapping.apply(raw), l.zone(mapping.deadzone),
        r.zone(mapping.deadzone)), if (pro) Power(packet.u(1)) else lastPower)
}
