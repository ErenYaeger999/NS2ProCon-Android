package io.github.ns2pro.protocol

// The JNI library is loaded only in the app process. The Shizuku service still
// owns just the small ns2pad uinput helper and receives the same five integers.
internal object Native {
    init { System.loadLibrary("ns2protocol") }
    external fun identify(data: ByteArray): Int
    external fun command(kind: Int, argument: Int): ByteArray
    external fun calibration(slot: Int, data: ByteArray, result: DoubleArray): Boolean
    external fun create(pair: Boolean, x: Double, y: Double, z: Double): Long
    external fun destroy(id: Long)
    external fun configure(id: Long, axes: DoubleArray, zone: Int, layout: Int, gl: Int, gr: Int)
    external fun reset(id: Long)
    external fun ready(id: Long, now: Long): Boolean
    external fun zero(id: Long, at: Long): Boolean
    external fun ingest(id: Long, report: Int, data: ByteArray, at: Long, now: Long,
                        buttons: Boolean, result: DoubleArray): Int
    external fun rumble(report: Int, seq: Int, gain: Double, ll: Double, lh: Double, rl: Double, rh: Double): ByteArray
}

enum class Grip { PRO, PAIR }
enum class Side(val pid: Int, val channel: Source) {
    PRO(0x2069,Source.PRO), LEFT(0x2067,Source.LEFT), RIGHT(0x2066,Source.RIGHT);
    companion object {
        fun discover(bytes: ByteArray?): Side? {
            val model = bytes?.let { Native.identify(it) } ?: return null
            return entries.firstOrNull { it.pid == model }
        }
    }
}

data class Addresses(val primary: String, val left: String? = null)

// A SYNC advertisement is eligible only for its own role. Discard a stale
// first sighting and pin both addresses after the first complete session.
class Discovery(private val grip: Grip, private val remembered: Addresses? = null) {
    private val seen = mutableMapOf<Side,Pair<String,Long>>()
    fun waiting(): Side? = when {
        grip != Grip.PAIR -> null
        seen.containsKey(Side.RIGHT) && !seen.containsKey(Side.LEFT) -> Side.LEFT
        seen.containsKey(Side.LEFT) && !seen.containsKey(Side.RIGHT) -> Side.RIGHT
        else -> null
    }
    fun offer(side: Side, address: String, at: Long): Addresses? {
        if ((grip == Grip.PRO) != (side == Side.PRO)) return null
        if (remembered != null && address != (if (side == Side.LEFT) remembered.left else remembered.primary)) return null
        if (side == Side.PRO) return Addresses(address)
        seen.entries.removeAll { at - it.value.second !in 0..8000 }
        val existing = seen[side]
        if (existing != null && existing.first != address) return null
        if (seen.any { it.key != side && it.value.first == address }) return null
        seen[side] = address to at
        return Addresses(seen[Side.RIGHT]?.first ?: return null,seen[Side.LEFT]?.first ?: return null)
    }
}

internal class Core(private val pair: Boolean, bias: Vec?) : AutoCloseable {
    private val id = Native.create(pair,bias?.x ?: 0.0,bias?.y ?: 0.0,bias?.z ?: 0.0).also { check(it != 0L) }
    // Reused across reports. See bridge/src/lib.rs. Slots 0..9 are the raw and
    // mapped controls, 10..12 power, 13..18 IMU, 19..23 calibration.
    val values = DoubleArray(24)
    private var lastMap: Mapping? = null
    private var lastLeft: Calibration? = null
    private var lastRight: Calibration? = null

    fun configure(left: Calibration,right: Calibration,mapping: Mapping) {
        if (lastMap == mapping && lastLeft == left && lastRight == right) return
        val axes = doubleArrayOf(left.center.x,left.center.y,left.max.x,left.max.y,left.min.x,left.min.y,
            right.center.x,right.center.y,right.max.x,right.max.y,right.min.x,right.min.y)
        Native.configure(id,axes,mapping.deadzone,mapping.layout.ordinal,mapping.gl.ordinal,mapping.gr.ordinal)
        lastLeft = left
        lastRight = right
        lastMap = mapping
    }
    fun reset() = Native.reset(id)
    fun zero(at: Long) = Native.zero(id,at)
    fun ready(now: Long) = !pair || Native.ready(id,now)
    fun ingest(channel: Source, bytes: ByteArray, at: Long, now: Long, buttons: Boolean) =
        Native.ingest(id,channel.report,bytes,at,now,buttons,values)
    fun frame(power: Power?): Frame {
        fun stick(i: Int) = Stick(values[i],values[i+1])
        return Frame(values[0].toInt(),stick(2),stick(4),Pad(values[1].toInt(),stick(6),stick(8)),power)
    }
    override fun close() = Native.destroy(id)
}
