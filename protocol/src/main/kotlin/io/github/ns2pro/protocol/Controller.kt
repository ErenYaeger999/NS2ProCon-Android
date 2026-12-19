package io.github.ns2pro.protocol

import kotlin.math.*

const val MANUFACTURER = 0x0553
const val VID = 0x057e
internal fun ByteArray.u(i: Int) = this[i].toInt() and 255
internal fun ByteArray.le(i: Int) = u(i) or (u(i + 1) shl 8)
internal fun ByteArray.int(i: Int) = le(i) or (le(i + 2) shl 16)

enum class Source(val report: Int) { PRO(9), FD2(5), LEFT(7), RIGHT(8) }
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
)

data class Stick(val x: Double = 0.0, val y: Double = 0.0) {
    val length get() = hypot(x,y)
}

data class Calibration(
    val center: Stick = Stick(2048.0, 2048.0),
    val max: Stick = Stick(1500.0, 1500.0),
    val min: Stick = max
)

enum class CalSlot {
    USER_L, FACTORY_L, USER_R, FACTORY_R;
    fun read() = Native.command(0,ordinal)
    fun parse(data: ByteArray): Calibration? {
        val d = DoubleArray(6)
        if (!Native.calibration(ordinal,data,d)) return null
        return Calibration(Stick(d[0],d[1]),Stick(d[2],d[3]),Stick(d[4],d[5]))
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
