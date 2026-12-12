package io.github.ns2pro.protocol

import kotlin.math.pow
import kotlin.math.round

enum class Pattern(val label: String, val ms: Long = 750) {
    LEFT("左侧"), RIGHT("右侧"), LOW("低频"), HIGH("高频"), CLICK("轻触", 120), PULSES("三连", 1000)
}

data class Motor(val low: Double = 0.0, val high: Double = 0.0)
data class Effect(val left: Motor = Motor(), val right: Motor = left) {
    companion object {
        fun test(p: Pattern, elapsed: Long): Effect {
            if (elapsed !in 0 until p.ms) return Effect()
            val mixed = Motor(.35, .35)
            return when (p) {
                Pattern.CLICK -> if (elapsed < 60) Effect(mixed) else Effect()
                Pattern.PULSES -> if (elapsed < 670 && elapsed % 300 < 70) Effect(mixed) else Effect()
                else -> when {
                    elapsed >= 650 -> Effect()
                    p == Pattern.LEFT -> Effect(mixed, Motor())
                    p == Pattern.RIGHT -> Effect(Motor(), mixed)
                    p == Pattern.LOW -> Effect(Motor(.55))
                    else -> Effect(Motor(0.0, .55))
                }
            }
        }
        fun feedback(low: Int, high: Int) = Effect(Motor((low.coerceIn(0,65535)/65535.0).pow(.9),
            (high.coerceIn(0,65535)/65535.0).pow(.9)))
    }
    fun encode(seq: Int, strength: Double): ByteArray {
        val packet = ByteArray(33)
        fun unit(v: Double) = if (v.isFinite()) v.coerceIn(0.0, 1.0) else 0.0
        fun amp(v: Double) = round(unit(v) * unit(strength) * 500).toLong()
        fun write(offset: Int, motor: Motor) {
            packet[offset] = (0x50 or (seq and 15)).toByte()
            val word = 0x112L or (amp(motor.low) shl 10) or (0x187L shl 20) or (amp(motor.high) shl 30)
            for (i in 0..4) packet[offset + 1 + i] = (word ushr (8*i)).toByte()
        }
        write(1, left)
        write(17, right)
        return packet
    }
}
