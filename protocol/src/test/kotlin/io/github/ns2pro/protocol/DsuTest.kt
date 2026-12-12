package io.github.ns2pro.protocol

import org.junit.Test
import org.junit.Assert.*
import java.net.*
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.util.zip.CRC32

class DsuTest {
    private fun query(type: Int, body: ByteArray = ByteArray(0)): ByteArray {
        val b = ByteBuffer.allocate(20+body.size).order(LITTLE_ENDIAN)
        b.put("DSUC".toByteArray()).putShort(1001).putShort((4+body.size).toShort())
            .putInt(0).putInt(83).putInt(type).put(body)
        b.putInt(8,CRC32().apply { update(b.array()) }.value.toInt())
        return b.array()
    }
    private fun checkResponse(b: ByteArray, type: Int, size: Int) {
        assertEquals(size,b.size)
        assertEquals("DSUS",String(b,0,4))
        assertEquals(size-16,b.le(6))
        assertEquals(type,b.int(16))
        val copy = b.copyOf()
        copy.fill(0,8,12)
        assertEquals(b.int(8),CRC32().apply { update(copy) }.value.toInt())
    }
    @Test fun packets() {
        val req = query(Dsu.PORTS,byteArrayOf(2,0,0,0,0,1))
        val info = Dsu.info(20,req,null,null)
        assertEquals(2,info.size)
        checkResponse(info[1],Dsu.PORTS,32)
        assertEquals(1,info[1].u(20))
        req[22] = 3
        assertFalse(Dsu.valid(req))
        assertTrue(Dsu.info(20,query(Dsu.PORTS,byteArrayOf(5,0,0,0,0)),null,null).isEmpty())
        for (i in 0..19) assertFalse(Dsu.valid(ByteArray(i)))
        assertFalse(Dsu.subscription(query(Dsu.DATA,byteArrayOf(1,3,0,0,0,0,0,0))))
        val f = decode(Source.PRO,pro(0x2022),Mapping(),Calibration(),Calibration())
        val b = Dsu.data(57,7,f,Motion.parse(fd(0),35))
        checkResponse(b,Dsu.DATA,100)
        assertEquals(35,b.u(37))
        assertEquals(255,b.u(50))
        assertEquals(128,b.u(41))
        val wire = ByteBuffer.wrap(b).order(LITTLE_ENDIAN)
        assertEquals(35000,wire.getLong(68))
        assertEquals(1f,wire.getFloat(80),1e-6f)
        assertEquals(1.4f,wire.getFloat(88),1e-6f)
    }
    @Test fun realLoopbackSocket() {
        DsuServer(0).use { server ->
            val deadline = System.nanoTime() + 2000000000L
            while (server.boundPort == 0 && System.nanoTime() < deadline) Thread.sleep(5)
            assertTrue(server.status,server.boundPort > 0)
            DatagramSocket().use { client ->
                client.soTimeout = 1500
                fun send(b: ByteArray) = client.send(DatagramPacket(b,b.size,InetAddress.getByName("127.0.0.1"),server.boundPort))
                fun receive(): ByteArray {
                    val input = DatagramPacket(ByteArray(200),200)
                    client.receive(input)
                    return input.data.copyOf(input.length)
                }
                send(query(Dsu.VERSION))
                checkResponse(receive(),Dsu.VERSION,22)
                send(query(Dsu.DATA,ByteArray(8)))
                checkResponse(receive(),Dsu.DATA,100)
                for (k in listOf(2,0)) server.offer(decode(Source.PRO,pro(k),Mapping(),Calibration(),Calibration()),null)
                assertEquals(32,receive().u(37))
                assertEquals(0,receive().u(37))
                server.offer(null,null)
                val end = receive()
                assertEquals(0,end.u(31))
                assertEquals(0,end.int(36))
            }
        }
    }
}
