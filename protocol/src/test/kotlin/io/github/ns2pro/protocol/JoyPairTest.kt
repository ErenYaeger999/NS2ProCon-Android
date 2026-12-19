package io.github.ns2pro.protocol

import org.junit.Assert.*
import org.junit.Test

class JoyPairTest {
    // Recorded wire layout shared with NS2ProCore/tests/joy.rs
    private val l = hex("0110480107000c80")
    private val r = hex("02204211070008c0")

    @Test fun onlyFreshSyncOfBothRoles() {
        val ad = hex("0100037E0567200001000000000000000F")
        assertEquals(Side.LEFT, Side.discover(ad))
        ad[10] = 12
        assertNull(Side.discover(ad))
        val scan = Discovery(Grip.PAIR)
        assertNull(scan.offer(Side.PRO,"p",1))
        assertNull(scan.offer(Side.RIGHT,"r",2))
        assertEquals(Side.LEFT,scan.waiting())
        assertNull(scan.offer(Side.LEFT,"r",3))
        assertNull(scan.offer(Side.LEFT,"l",8003))
        assertEquals(Side.RIGHT,scan.waiting())
        val saved = Addresses("r","l")
        assertEquals(saved,scan.offer(Side.RIGHT,"r",8004))
        val retry = Discovery(Grip.PAIR,saved)
        assertNull(retry.offer(Side.LEFT,"l",10))
        assertNull(retry.offer(Side.RIGHT,"x",11))
        assertEquals(saved,retry.offer(Side.RIGHT,"r",12))
        assertNull(Discovery(Grip.PRO).offer(Side.RIGHT,"r",1))
    }

    @Test fun oneOutputWhicheverHalfArrivesFirst() {
        for (leftFirst in listOf(false,true)) {
            val log = mutableListOf<Pad?>()
            Session(1,grip=Grip.PAIR) { f,_ -> log += f?.output }.use { s ->
                s.left = Calibration(max=Stick(1024.0,1024.0))
                s.right = s.left
                val first = if (leftFirst) Source.LEFT else Source.RIGHT
                assertFalse(s.accept(Source.PRO,pro(),1,1))
                assertFalse(s.accept(first,if (leftFirst) l else r,2,2))
                assertTrue(log.isEmpty())
                assertTrue(s.accept(if (leftFirst) Source.RIGHT else Source.LEFT,if (leftFirst) r else l,3,3))
                assertEquals(1,log.size)
                assertEquals(0x134842,s.frame!!.raw)
                assertEquals(40,s.leftPower!!.percent)
                assertEquals(80,s.rightPower!!.percent)
                assertEquals(40,s.power!!.percent)
                assertArrayEquals(intArrayOf(0x1031,32767,0,0,-32767),log.single()!!.axes())
                val wire = Dsu.data(1,1,s.frame,null)
                assertEquals(255,wire.u(40))
                assertEquals(255,wire.u(43))
                assertEquals(Health.LIVE,s.tick(252))
                assertEquals(Health.WAIT,s.tick(253))
                assertNull(log.last())
                assertNull(s.frame)
                assertNull(s.recent)
                assertFalse(s.accept(first,if (leftFirst) l else r,254,254))
                assertEquals(2,log.size)
                assertEquals(Health.RECOVER,s.tick(3004))
            }
        }
    }

    @Test fun silentHalfStopsEvenWhenOtherKeepsSending() {
        val log = mutableListOf<Int>()
        Session(1,grip=Grip.PAIR) { f,_ -> log += f?.output?.keys ?: 0 }.use { s ->
            assertFalse(s.accept(Source.LEFT,l,1,1))
            assertTrue(s.accept(Source.RIGHT,r,2,2))
            for (t in 3L..350L) s.accept(Source.RIGHT,r,t,t)
            assertNull(s.frame)
            assertEquals(0,log.last())
            assertEquals(1,log.count { it == 0 })
            assertTrue(s.accept(Source.LEFT,l,351,351))
            s.pause()
            assertFalse(s.accept(Source.RIGHT,r,352,352))
            s.select(Source.RIGHT,400,true)
            assertFalse(s.accept(Source.LEFT,l,399,400))
            assertFalse(s.accept(Source.RIGHT,r,401,401))
            assertNull(s.frame)
            assertTrue(s.accept(Source.LEFT,l,402,402))
        }
        assertEquals(0,log.last())
    }

    @Test fun closingOneSessionIsIdempotentAndCannotAffectNextPair() {
        val stale = Session(1,grip=Grip.PAIR) { _,_ -> }
        stale.accept(Source.LEFT,l,1,1)
        stale.accept(Source.RIGHT,r,2,2)
        Session(3,grip=Grip.PAIR) { _,_ -> }.use { next ->
            assertFalse(next.accept(Source.RIGHT,r,3,3))
            stale.close()
            stale.close()
            assertFalse(stale.accept(Source.LEFT,l,4,4))
            assertNull(next.frame)
            assertTrue(next.accept(Source.LEFT,l,5,5))
            assertEquals(0x134842,next.frame!!.raw)
            assertEquals(Health.CLOSED,stale.tick(6))
        }
    }

    @Test fun railsAndNoProPaddles() {
        Session(1,grip=Grip.PAIR) { _,_ -> }.use { s ->
            s.mapping = Mapping(gl=Target.A,gr=Target.X)
            s.accept(Source.LEFT,l.clone().apply { this[2]=32; this[3]=-128 },1,1)
            s.accept(Source.RIGHT,r.clone().apply { this[2]=32; this[3]=64 },2,2)
            assertEquals(0xf00,s.frame!!.output.keys)
            s.beginCapture("GL",3) { fail() }
            assertNull(s.capturing)
            assertEquals(0xf00,s.frame!!.output.keys)
        }
    }

    @Test fun rightMotionAndReportSwitchPreserveLeftAuthority() {
        Session(1,grip=Grip.PAIR) { _,_ -> }.use { s ->
            s.accept(Source.RIGHT,r,1,1)
            s.accept(Source.LEFT,l,2,2)
            val prior = s.frame!!
            val common = fd(1, (1 shl 3) or (1 shl 9) or (1 shl 12) or (1 shl 14) or (1 shl 16))
            r.copyInto(common,13,5,8)
            common[54] = 0
            common[55] = 64
            assertTrue(s.accept(Source.FD2,common,3,3))
            assertEquals(1000.0,s.motion!!.gyro.x,1e-7)
            assertEquals(prior,s.frame)
            s.select(Source.FD2,4)
            assertFalse(s.accept(Source.RIGHT,r,5,5))
            assertFalse(s.accept(Source.LEFT,l,6,6))
            assertTrue(s.accept(Source.FD2,common,7,7))
            assertEquals(prior,s.frame)
            assertEquals(80,s.rightPower!!.percent)
            assertFalse(s.accept(Source.FD2,common,8,8))
            s.select(Source.RIGHT,10)
            assertNull(s.motion)
            assertFalse(s.accept(Source.RIGHT,r,11,11))
            assertTrue(s.accept(Source.LEFT,l,12,12))
            assertEquals(prior,s.frame)
        }
        assertEquals(8,Control.RIGHT.bytes().u(8))
    }

    @Test fun eachMotorReceivesItsOwnBlock() {
        val effect = Effect(Motor(1.0,0.0),Motor(0.0,.9))
        val packet = effect.encode(17,1.0)
        assertArrayEquals(packet.copyOfRange(1,17),effect.encode(17,1.0,Side.LEFT).drop(1).toByteArray())
        assertArrayEquals(packet.copyOfRange(17,33),effect.encode(17,1.0,Side.RIGHT).drop(1).toByteArray())
    }
}
