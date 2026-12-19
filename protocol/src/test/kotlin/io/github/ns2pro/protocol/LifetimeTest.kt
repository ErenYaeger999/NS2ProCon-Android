package io.github.ns2pro.protocol

import org.junit.Test
import org.junit.Assert.*

class LifetimeTest {
    @Test fun revokedBridgeNeverResumesWithCachedState() {
        val bridge = OutputGate()
        val held = Pad(0x8001,Stick(-.5,1.0))
        assertEquals(Pad(),bridge.outgoing(held,1))
        assertTrue(bridge.update(held,10))
        assertFalse(bridge.update(held,30))
        assertFalse(bridge.update(null,25))
        assertEquals(held,bridge.outgoing(held,1030))
        assertEquals(Pad(),bridge.outgoing(held,1031))
        assertTrue(bridge.update(null,1100))
        assertEquals(Pad(),bridge.outgoing(held,1101))
        bridge.revoke()
        assertFalse(bridge.update(held,1200))
        assertEquals(Pad(),bridge.outgoing(held,1200))
        assertFalse(bridge.available(9000))
    }
    @Test fun queuedTapAndAndroidAxes() {
        val bridge = OutputGate()
        val held = Pad(4096,Stick(-1.0,1.0),Stick(1.0,-1.0))
        assertTrue(bridge.update(held,1))
        assertTrue(bridge.update(Pad(),2))
        assertArrayEquals(intArrayOf(4096,-32767,-32767,32767,32767),bridge.outgoing(held,5).axes())
        assertEquals(Pad(),bridge.outgoing(Pad(),5))
    }
    @Test fun unrelatedLateCallbacksAndRecoveryBudget() {
        val log = mutableListOf<Int>()
        val s = Session(1) { f,_ -> log += f?.output?.keys ?: 0 }
        assertTrue(s.accept(Source.PRO,pro(1),1,1))
        assertEquals(Health.RECOVER,s.tick(3001))
        s.pause()
        s.select(Source.PRO,3050,true)
        assertFalse(s.accept(Source.PRO,pro(2),3049,3051))
        assertTrue(s.accept(Source.PRO,pro(2),3052,3053))
        assertEquals(Health.LIVE,s.tick(3054))
        assertEquals(Health.WAIT,s.tick(6052))
        assertEquals(0,log.last())
        assertEquals(Health.STOP,s.tick(9052))
        s.close()
        val next = Session(9060) { f,_ -> log += f?.output?.keys ?: 0 }
        assertTrue(next.accept(Source.PRO,pro(1),9062,9062))
        assertFalse(s.accept(Source.PRO,pro(),9062,9062))
        assertEquals(8192,log.last())
    }
    @Test fun commonImuDoesNotReplaceParallelButtons() {
        val s = Session(1) { _,_ -> }
        assertFalse(s.accept(Source.FD2,fd(1,8),1,1))
        assertTrue(s.accept(Source.PRO,pro(1),2,2))
        assertTrue(s.accept(Source.FD2,fd(2,8),3,3))
        assertEquals(8192,s.frame!!.output.keys)
        assertEquals(1,s.count)
        s.clearMotion()
        assertNull(s.motion)
        assertEquals(8192,s.frame!!.output.keys)
        s.select(Source.FD2,10)
        assertTrue(s.accept(Source.FD2,fd(3,8).apply { fill(0,42) },11,11))
        assertNull(s.motion)
        assertEquals(4096,s.frame!!.output.keys)
        assertFalse(s.accept(Source.FD2,fd(4,8),13,12))
        assertFalse(s.accept(Source.FD2,fd(4,8),12,133))
        assertTrue(s.accept(Source.FD2,fd(4,8),13,133))
    }
    @Test fun interruptedCalibrationKeepsOldBias() {
        val saved = Vec(1.0,2.0,3.0)
        val zero = ZeroPoint(saved) { fail("moving data must not be saved") }
        Session(1,zero) { _,_ -> }.use { session ->
            session.select(Source.FD2,1)
            session.accept(Source.FD2,fd(0),1,1)
            zero.start(1)
            assertTrue(zero.active)
            for (i in 1..122) session.accept(Source.FD2,fd(i).apply { this[55] = 1 },i*100L,i*100L)
            assertFalse(zero.active)
        }
        assertEquals(saved,zero.bias)
        assertFalse(zero.active)
        assertNull(ZeroPoint(Vec(Double.NaN)).bias)
        assertNull(ZeroPoint(Vec(20.1)).bias)
    }
    @Test fun acknowledgementsAreSpecific() {
        val ack = hex("0c0100040004000000000000")
        assertTrue(Control.ENABLE.confirmed(ack))
        assertFalse(Control.MASK.confirmed(ack))
        assertFalse(Control.ENABLE.confirmed(ack.copyOf(11)))
        ack[10] = 1
        assertFalse(Control.ENABLE.confirmed(ack))
        assertEquals(setOf(2,4,5),Control.entries.filter { it.cmd == 12 }.map { it.sub }.toSet())
        assertEquals(setOf(10,13),Control.entries.filter { it.cmd == 3 }.map { it.sub }.toSet())
    }
}
