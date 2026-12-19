package io.github.ns2pro.protocol

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN

fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
fun pro(raw: Int = 0) = hex("031700000000088000088030").apply {
    this[2] = raw.toByte()
    this[3] = (raw shr 8).toByte()
    this[4] = (raw shr 16).toByte()
}
fun fd(seq: Int, mask: Int = 0): ByteArray = ByteBuffer.allocate(63).order(LITTLE_ENDIAN)
    .putInt(seq).putInt(mask).position(10).put(hex("000880000880"))
    .putShort(52,4096).putShort(54,20).putShort(56,-10).putShort(58,5).array()

fun decode(source: Source, packet: ByteArray, mapping: Mapping, left: Calibration, right: Calibration,
           lastPower: Power? = null) = Core(false,null).use { core ->
    core.configure(left,right,mapping)
    if (core.ingest(source,packet,1,1,true) != 1) null
    else core.frame(if (source == Source.PRO) Power(core.values[10].toInt()) else lastPower)
}

fun Mapping.apply(raw: Int) = decode(Source.PRO,pro(raw),this,Calibration(),Calibration())!!.output.keys
fun motion(bytes: ByteArray,at: Long) = Core(false,null).use { c ->
    if (c.ingest(Source.FD2,bytes,at,at,false) == 2) ZeroPoint().sample(c.values,at) else null
}

class ProtocolTest {
    private val cal = Calibration()
    private fun read(data: ByteArray, src: Source = Source.PRO, map: Mapping = Mapping()) =
        decode(src, data, map, cal, cal, Power(23))

    @Test fun discoveryOnly() {
        val d = hex("0100037E0569200001000000000000000F00000000000000")
        for (i in 0..16) assertNull(Side.discover(d.copyOf(i)))
        assertEquals(Side.PRO, Side.discover(d))
        d[10] = 1
        assertNull(Side.discover(d))
        d[9] = 0x81.toByte()
        assertNull(Side.discover(d))
        d[5] = 0x66
        assertNull(Side.discover(d))
        d[9] = 0
        d[10] = 0
        assertEquals(Side.RIGHT,Side.discover(d))
    }

    @Test fun recordedWindowsFrame() {
        val d = hex("0310000000D27788BA888230")
        val f = decode(Source.PRO,d,Mapping(),Calibration(Stick(2002.0,2183.0)),Calibration(Stick(2234.0,2088.0)))!!
        assertEquals(Stick(),f.left)
        assertEquals(Stick(),f.right)
        assertEquals(Pad(),f.output)
        assertEquals(40,f.power!!.percent)
        for (i in 0..3) {
            d[1] = (0xd0 + i).toByte()
            val p = read(d)!!.power!!
            assertEquals(40,p.percent)
            assertEquals(i and 1 != 0,p.plugged)
            assertEquals(i and 2 != 0,p.charging)
        }
        assertEquals(100, Power(255).percent)
    }

    @Test fun incomplete() {
        for (i in 0..10) assertNull(read(ByteArray(i)))
        for (i in 0..15) assertNull(read(ByteArray(i), Source.FD2))
        for (i in 0..59) assertNull(motion(ByteArray(i), 1))
        assertNull(motion(ByteArray(63), 1))
    }

    @Test fun calibrationValidation() {
        val slot = CalSlot.USER_L
        assertArrayEquals(hex("02910104000800000B7E000042C01F00"), slot.read())
        val d = slot.read().copyOf(27).apply { this[1] = 1 }
        assertNull(slot.parse(d))
        hex("000880000880000880").copyInto(d, 16)
        assertEquals(Stick(2048.0,2048.0),slot.parse(d)!!.center)
        assertNull(CalSlot.USER_R.parse(d))
        assertNull(slot.parse(d.copyOf(26)))
        d.fill(-1,16)
        assertNull(slot.parse(d))
    }

    @Test fun radial() {
        fun withOffset(x: Int,y: Int,zone: Int) = decode(Source.PRO,pro(),Mapping(deadzone=zone),
            Calibration(Stick(2048.0-x,2048.0-y)),cal)!!
        assertEquals(Stick(),withOffset(90,0,6).output.left)
        assertEquals(Stick(.2,0.0),withOffset(300,0,-1).output.left)
        assertEquals(Stick(),withOffset(435,0,50).output.left)
        assertEquals(1.0,withOffset(1500,-1500,6).output.left.length,1e-8)
        assertEquals(Stick(-1.0,0.0),withOffset(-1900,0,0).left)
        assertEquals(Stick(0.0,1.0),withOffset(0,1900,0).left)
        val diagonal = withOffset(-1900,1900,0).left
        assertEquals(-Math.sqrt(.5),diagonal.x,1e-8)
        assertEquals(Math.sqrt(.5),diagonal.y,1e-8)
    }

    @Test fun controlsAndPaddlesBothReports() {
        val bits = listOf(3,2,1,0,22,6,23,7,9,8,11,10,17,16,19,18)
        val codes = listOf(4096,8192,16384,32768,256,512,1024,2048,16,32,64,128,1,2,4,8)
        for (layout in Layout.entries) for ((i, bit) in bits.withIndex()) {
            val target = Target.stored(i+1)
            val map = Mapping(layout,6,target,target)
            val expected = codes[if (layout == Layout.POSITIONS && i < 4) i xor 1 else i]
            for ((raw, index) in listOf(target.raw to bit,0x80000 to 25,0x40000 to 24)) {
                val frame = read(pro(raw),map=map)!!
                assertEquals(raw,frame.raw)
                assertEquals(expected,frame.output.keys)
                assertEquals(frame, read(fd(1,1 shl index), Source.FD2, map))
            }
        }
        assertEquals(0, read(pro(0x1f0000))!!.output.keys)
        assertEquals(Target.NONE, Target.stored(99))
    }

    @Test fun independentReleaseAndChord() {
        val shared = Mapping(gl=Target.A, gr=Target.A)
        for (raw in listOf(0xc0002,0xc0000,0x40000,2)) assertEquals(4096,shared.apply(raw))
        assertEquals(0, shared.apply(0))
        val dpad = Mapping(gl=Target.UP,gr=Target.LEFT)
        assertEquals(5,dpad.apply(0xc0000))
        assertEquals(4,dpad.apply(0xc0100))
        assertEquals(1,dpad.apply(0xc0200))
        assertEquals(0,dpad.apply(0xc0300))
        assertEquals(10,dpad.apply(0x300))
        assertEquals(0x610,Mapping(gl=Target.ZL,gr=Target.PLUS).apply(0xc2010))
    }

    @Test fun reportHandover() {
        val s = Session(1) { _,_ -> }
        assertTrue(s.accept(Source.PRO,pro(),1,1))
        s.pause()
        assertFalse(s.accept(Source.PRO,pro(1),2,2))
        s.select(Source.FD2,3)
        assertFalse(s.accept(Source.PRO,pro(1),4,4))
        assertFalse(s.accept(Source.FD2,fd(9),2,4))
        assertTrue(s.accept(Source.FD2,fd(-1),4,4))
        assertTrue(s.accept(Source.FD2,fd(0,8),5,5))
        assertEquals(4096,s.frame!!.output.keys)
        assertEquals(50,s.frame!!.power!!.percent)
        assertFalse(s.accept(Source.FD2,fd(-1),6,6))
        for (i in 1..30) assertFalse(s.accept(Source.FD2,fd(0),6+i*10L,6+i*10L))
        assertTrue(s.accept(Source.FD2,fd(0).copyOf(16),450,450))
        assertNull(s.motion)
        assertNull(decode(Source.FD2,fd(1),Mapping(),cal,cal)!!.power)
    }

    @Test fun deadlinesAndOldEpoch() {
        val log = mutableListOf<Int>()
        val s = Session(10) { f,_ -> log += f?.output?.keys ?: 0 }
        assertEquals(Health.STOP,s.tick(10010))
        assertFalse(s.accept(Source.PRO,pro(),10015,10200))
        assertTrue(s.accept(Source.PRO,pro(2),10200,10201))
        assertEquals(Health.LIVE,s.tick(11200))
        assertEquals(Health.WAIT,s.tick(11201))
        assertEquals(listOf(4096,0),log)
        assertNull(s.recent)
        assertEquals(Health.RECOVER,s.tick(13200))
        s.select(Source.PRO,13300,true)
        assertFalse(s.accept(Source.PRO,pro(),13299,13300))
        assertEquals(Health.STOP,s.tick(16300))
        s.close()
        assertFalse(s.accept(Source.PRO,pro(),16301,16301))
        assertEquals(Health.CLOSED,s.tick(16302))
    }

    @Test fun oneMillisecondTapBetweenUiFrames() {
        val log = mutableListOf<Int>()
        val s = Session(1) { f,_ -> log += f?.output?.keys ?: 0 }
        repeat(100000) { i ->
            val t = i + 1L
            s.accept(Source.PRO,pro(if (i == 99998) 34 else 32),t,t)
        }
        assertEquals(100000,log.size)
        assertEquals(listOf(2048,6144,2048),log.takeLast(3))
        assertEquals(34,s.recent!!.raw)
        s.close()
        assertEquals(0,log.last())
    }

    @Test fun motionAndZero() {
        val s = Session(1) { _,_ -> }
        s.select(Source.FD2,1)
        s.accept(Source.FD2,fd(1),1,1)
        val m = s.motion!!
        assertEquals(1.4,m.gyro.x,1e-8)
        assertEquals(.35,m.gyro.y,1e-8)
        assertEquals(.7,m.gyro.z,1e-8)
        assertEquals(0.0,(Vec(0.0,1.0,0.0)-m.accel).length,1e-8)
        s.zero.start(1)
        for (i in 2..205) s.accept(Source.FD2,fd(i),10L*i,10L*i)
        assertFalse(s.zero.active)
        assertEquals(0.0,s.motion!!.gyro.length,1e-8)
        s.tick(2171)
        assertNull(s.motion)
        assertNotNull(s.frame)
    }

    @Test fun commandsAndRumble() {
        assertArrayEquals(hex("0c9101020004000027000000"),Control.MASK.bytes())
        assertArrayEquals(hex("0391010a0004000005000000"),Control.FD2.bytes())
        assertFalse(Control.ENABLE.confirmed(Control.ENABLE.bytes()))
        val p = Effect(Motor(1.0,.5),Motor()).encode(47,1.0)
        assertEquals(33,p.size)
        assertEquals(95,p.u(1))
        assertEquals(95,p.u(17))
        assertEquals(500,p.int(2) shr 10 and 1023)
        assertEquals(250,p.le(5) shr 6)
        assertArrayEquals(Effect().encode(1,0.0),Effect(Motor(Double.NaN,Double.POSITIVE_INFINITY)).encode(1,1.0))
        for (i in 0L..1000) assertEquals(i in 0..69 || i in 300..369 || i in 600..669,
            Effect.test(Pattern.PULSES,i) != Effect())
    }
}
