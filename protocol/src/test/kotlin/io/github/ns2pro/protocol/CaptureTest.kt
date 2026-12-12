package io.github.ns2pro.protocol

import org.junit.Assert.*
import org.junit.Test

class CaptureTest {
    @Test fun ignoresHeldButtonsChordsAndSpecialKeys() {
        val saved = mutableListOf<Target>()
        val capture = ButtonCapture("GL",100) { saved += it }
        for (raw in listOf(2,0,3,1,0,0x80000,2,0,0x10000,0,2)) assertFalse(capture.observe(raw,101))
        assertTrue(capture.observe(0,102))
        assertEquals(listOf(Target.A),saved)
    }
    @Test fun doesNotLeakPressOrStaleRelease() {
        val outputs = mutableListOf<Int>()
        val s = Session(1) { f,_ -> outputs += f?.output?.keys ?: 0 }
        fun send(raw: Int,t: Long) { assertTrue(s.accept(Source.PRO,pro(raw),t,t)) }
        send(1,1)
        s.beginCapture("GR",2) { fail() }
        send(0,2)
        send(8,3)
        s.cancelCapture(5)
        send(0,4)
        send(8,6)
        assertEquals("GR",s.capturing)
        assertEquals(listOf(8192,0),outputs)
        send(0,7)
        assertNull(s.capturing)
        send(2,8)
        assertEquals(4096,outputs.last())
        s.beginCapture("GR",9) { fail() }
        s.close()
        assertNull(s.capturing)
    }
}
