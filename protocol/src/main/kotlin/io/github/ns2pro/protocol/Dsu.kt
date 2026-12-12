package io.github.ns2pro.protocol

import java.net.*
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.util.concurrent.ArrayBlockingQueue
import java.util.zip.CRC32
import kotlin.math.roundToInt
import kotlin.random.Random

// Protocol v1001. One logical pad, no physical address in outgoing datagrams.
object Dsu {
    const val VERSION = 0x100000
    const val PORTS = 0x100001
    const val DATA = 0x100002
    private val mac = byteArrayOf(2,78,83,50,80,1)
    private val digital = intArrayOf(4,2,8,1,16,128,64,32,32768,8192,4096,16384,512,256,2048,1024)

    fun valid(bytes: ByteArray): Boolean {
        if (bytes.size < 20 || bytes.int(0) != 0x43555344 || bytes.le(4) != 1001 ||
            bytes.le(6) != bytes.size - 16) return false
        val crc = CRC32()
        crc.update(bytes,0,8)
        repeat(4) { crc.update(0) }
        crc.update(bytes,12,bytes.size-12)
        return crc.value.toInt() == bytes.int(8)
    }
    fun subscription(b: ByteArray): Boolean {
        if (b.size != 28 || b.u(20) > 3) return false
        return b.u(20) == 0 || (b.u(20) and 1 != 0 && b.u(21) == 0) ||
            (b.u(20) and 2 != 0 && mac.indices.all { b[22+it] == mac[it] })
    }
    private fun header(id: Int,type: Int,size: Int) = ByteBuffer.allocate(size).order(LITTLE_ENDIAN)
        .putInt(0x53555344).putShort(1001).putShort((size - 16).toShort()).putInt(0).putInt(id).putInt(type)

    private fun ByteBuffer.finish(): ByteArray {
        putInt(8,CRC32().apply { update(array()) }.value.toInt())
        return array()
    }
    private fun ByteBuffer.device(slot: Int, f: Frame?, imu: Motion?) {
        put(20,slot.toByte())
        if (slot != 0 || f == null) return
        put(21,2)
        put(22,if (imu == null) 1 else 2)
        put(23,2)
        position(24)
        put(mac)
        val p = f.power
        val battery = when {
            p == null -> 0
            p.charging -> 0xee
            p.plugged && p.percent == 100 -> 0xef
            else -> ((p.percent+19)/20).coerceIn(1,5)
        }
        put(30,battery.toByte())
    }
    fun info(id: Int, b: ByteArray, f: Frame?, m: Motion?): List<ByteArray> {
        if (!valid(b)) return emptyList()
        return when (b.int(16)) {
            VERSION -> listOf(header(id,VERSION,22).putShort(1001).finish())
            PORTS -> {
                if (b.size < 25 || b.int(20) !in 1..4 || b.size != 24 + b.int(20)) return emptyList()
                (24 until b.size).map { b.u(it) }.filter { it < 4 }.map { slot ->
                    header(id,PORTS,32).apply { device(slot,f,m) }.finish()
                }
            }
            else -> emptyList()
        }
    }
    fun data(id: Int, n: Int, f: Frame?, imu: Motion?): ByteArray {
        val b = header(id, DATA, 100)
        b.device(0,f,imu)
        b.put(31,if (f != null) 1 else 0)
        b.putInt(32,n)
        val pad = f?.output ?: Pad()
        for (i in digital.indices) if (pad.keys and digital[i] != 0) {
            val j = 36 + i / 8
            b.put(j,(b[j].toInt() or (128 ushr (i % 8))).toByte())
            if (i < 4 || i >= 8) b.put(if (i < 4) 44+i else 40+i,(-1).toByte())
        }
        fun axis(x: Double) = ((x+1)*127.5).roundToInt().coerceIn(0,255).toByte()
        b.position(40)
        b.put(axis(pad.left.x)).put(axis(pad.left.y)).put(axis(pad.right.x)).put(axis(pad.right.y))
        if (f != null && imu != null) {
            b.position(68)
            b.putLong(imu.at * 1000)
            for (v in listOf(imu.accel,imu.gyro)) b.putFloat(v.x.toFloat()).putFloat(v.y.toFloat()).putFloat(v.z.toFloat())
        }
        return b.finish()
    }
}

class DsuServer(private val port: Int = 26760, private val clock: () -> Long = { System.nanoTime()/1000000 }) : AutoCloseable {
    private data class Event(val frame: Frame?, val motion: Motion?, val at: Long)
    private val queue = ArrayBlockingQueue<Event>(256)
    @Volatile private var closing = false
    @Volatile var status = "正在启动"
        private set
    @Volatile var clients = 0
        private set
    @Volatile var boundPort = 0
        private set
    private val thread = Thread(::serve,"DSU-loopback").apply { isDaemon = true; start() }

    fun offer(frame: Frame?, motion: Motion?) {
        val event = Event(frame,motion,clock())
        if (frame == null || !queue.offer(event)) {
            queue.clear()
            queue.offer(Event(null,null,event.at))
            if (frame != null) queue.offer(event)
        }
    }
    private fun serve() {
        val id = Random.nextInt()
        var counter = 0
        val peers = mutableMapOf<SocketAddress,Long>()
        var latest = Event(null,null,0)
        try {
            DatagramSocket(port,InetAddress.getByName("127.0.0.1")).use { socket ->
                socket.soTimeout = 5
                boundPort = socket.localPort
                val buffer = ByteArray(512)
                val input = DatagramPacket(buffer,buffer.size)
                fun reply(to: SocketAddress, b: ByteArray) = socket.send(DatagramPacket(b,b.size,to))
                fun send(event: Event) {
                    latest = event
                    if (peers.isEmpty()) return
                    val bytes = Dsu.data(id,counter++,event.frame,event.motion)
                    peers.keys.forEach { reply(it,bytes) }
                }
                while (!closing) {
                    val now = clock()
                    peers.entries.removeAll { it.value < now }
                    clients = peers.size
                    status = "127.0.0.1:$boundPort · ${peers.size} 个客户端"
                    if (latest.frame != null && now - latest.at > 1000) send(Event(null,null,now))
                    for (i in 0..63) {
                        val e = queue.poll() ?: break
                        if (e.frame == null || now - e.at <= 120) send(e)
                    }
                    try {
                        input.length = buffer.size
                        socket.receive(input)
                    } catch (_: SocketTimeoutException) { continue }
                    val req = buffer.copyOf(input.length)
                    if (!Dsu.valid(req)) continue
                    val peer = input.socketAddress
                    if (req.int(16) == Dsu.DATA && Dsu.subscription(req)) {
                        if (peers.size < 8 || peer in peers) {
                            peers[peer] = clock() + 5000
                            reply(peer,Dsu.data(id,counter++,latest.frame,latest.motion))
                        }
                    } else Dsu.info(id,req,latest.frame,latest.motion).forEach { reply(peer,it) }
                }
                send(Event(null,null,clock()))
            }
        } catch (e: Exception) {
            status = "无法启动或发送，检查端口是否被占用（${e.javaClass.simpleName}）"
        } finally { clients = 0; boundPort = 0 }
    }
    override fun close() { closing = true; thread.join(150) }
}
