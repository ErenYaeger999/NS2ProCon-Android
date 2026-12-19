package io.github.ns2pro.android

import android.app.*
import androidx.core.content.edit
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.*
import io.github.ns2pro.protocol.*
import kotlinx.coroutines.*
import kotlinx.coroutines.android.asCoroutineDispatcher
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class ControllerService : Service() {
    private val thread = HandlerThread("NS2-BLE")
    private lateinit var worker: Handler
    private lateinit var scope: CoroutineScope
    @Volatile private var job: Job? = null
    private var sequence = 0
    private var note = ""
    private var logs = emptyList<String>()
    private var current: Session? = null
    private var connection: Any? = null
    private var link: BleSet? = null
    private var server: DsuServer? = null
    private var virtual: VirtualPad? = null
    private var pattern: Pattern? = null
    private var started = 0L
    private var feedback = Effect()
    private var feedbackAt = 0L
    private var lastUi = 0L
    private var lastCount = 0L
    private var hz = 0
    private var rateAt = 0L
    private val trail = ArrayDeque<Pair<Stick,Stick>>()
    private val prefs by lazy { Panel.preferences(this) }
    private val options get() = Panel.options.value

    override fun onBind(intent: Intent?) = null
    override fun onCreate() {
        super.onCreate()
        Panel.load(this)
        thread.start()
        worker = Handler(thread.looper)
        scope = CoroutineScope(SupervisorJob() + worker.asCoroutineDispatcher())
        Panel.service = this
    }

    private fun foreground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("session","手柄连接",NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this,1,Intent(this,ControllerService::class.java).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this,"session").setSmallIcon(R.drawable.pad)
            .setContentTitle("NS2ProCon · 蓝牙服务运行中").setContentText("点按查看手柄连接与输入")
            .setOngoing(true).setContentIntent(open)
            .addAction(Notification.Action.Builder(null,"断开",stop).build()).build()
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        if (Build.VERSION.SDK_INT == 30) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        startForeground(42,n,type)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        sequence = startId
        if (intent?.action == "STOP") {
            disconnect()
            if (job == null) stopSelf()
            return START_NOT_STICKY
        }
        if (job != null) return START_NOT_STICKY
        try {
            if (!hasRadioAccess()) throw SecurityException()
            foreground()
        } catch (_: RuntimeException) {
            Panel.live.value = Live(info="无法启动前台服务，请检查蓝牙权限并在应用内重试")
            stopSelf()
            return START_NOT_STICKY
        }
        val grip = options.grip
        Panel.live.value = Live(running=true,info="正在准备搜索${grip.title}")
        job = scope.launch { runService(grip) }
        return START_NOT_STICKY
    }

    fun capture(slot: String?) = worker.post {
        if (slot == null) current?.cancelCapture(now())
        else current?.beginCapture(slot,now()) { key ->
            val opt = options
            val mapped = if (slot == "GL") opt.mapping.copy(gl=key) else opt.mapping.copy(gr=key)
            Panel.change(this,opt.copy(mapping=mapped))
        }
    }
    fun clearTrail() { worker.post { trail.clear() } }
    fun disconnect() { worker.post { job?.cancel() } }
    fun test(p: Pattern?) = worker.post {
        if (p == null || (current?.frame != null && link?.canRumble == true && current?.zero?.active == false)) {
            if (p == null) silence()
            pattern = p
            started = now()
            feedback = Effect()
        }
    }
    fun calibrate() = worker.post {
        current?.let { if (it.motion != null && now() - it.motion!!.at <= 120) {
            it.zero.start(now())
            silence()
        } }
    }
    fun toggleVirtual(enable: Boolean, expected: Any) = worker.post {
        if (connection !== expected) return@post
        virtual?.let {
            if (!enable) it.disable()
            else if (current?.frame != null && current?.capturing == null) it.enable()
            silence()
        }
    }
    private fun silence() {
        pattern = null
        feedback = Effect()
        virtual?.resetEffects()
    }

    private fun report(message: String) {
        note = message
        val stamp = SimpleDateFormat("HH:mm:ss",Locale.ROOT).format(Date())
        logs = (listOf("$stamp  $message") + logs).take(15)
        publish()
    }

    private fun publish() {
        val s = current
        val ble = link
        val f = s?.frame
        val v = virtual
        val time = now()
        if (time - rateAt >= 1000 && s != null) {
            hz = ((s.count - lastCount)*1000.0/(time - rateAt)).roundToInt()
            lastCount = s.count
            rateAt = time
        }
        if (f == null) trail.clear()
        else if (time - lastUi >= 25) {
            val point = f.left to f.right
            if (trail.lastOrNull() != point) trail.addLast(point)
            if (trail.size > 300) trail.removeFirst()
        }
        lastUi = time
        if (Panel.service !== this) return
        Panel.live.value = Live(connection=connection,running=true,connected=ble?.isConnected == true,info=note,
            mtu=ble?.mtu,source=s?.source,frame=f,recent=s?.recent,capture=s?.capturing,power=s?.power,
            leftPower=s?.leftPower,rightPower=s?.rightPower,
            motion=s?.motion,motionStatus=if (s?.motion != null) s.zero.status else ble?.motionInfo ?: "等待连接",
            haptic=ble?.rumbleInfo ?: "等待连接", canRumble=ble?.canRumble == true && f != null && !s.zero.active,
            sticks=ble?.sticks ?: "等待读取", count=s?.count ?: 0,dropped=s?.dropped ?: 0,
            gap=s?.maxGap ?: 0,hz=if (f == null) 0 else hz,trail=trail.toList(),
            clients=server?.clients ?: 0,dsu=server?.status ?: if (options.dsu) "等待连接" else "未开启",
            virtual=v?.status ?: "未开启",ready=v?.ready == true,virtualEnabled=v?.enabled == true,logs=logs)
    }

    private suspend fun runService(grip: Grip) {
        var end = "已断开连接，所有输出已释放"
        var address: Addresses? = null
        var retries = 0
        try {
            while (currentCoroutineContext().isActive) {
                try {
                    report(when {
                        address != null -> "正在重连原手柄，请${if (grip == Grip.PAIR) "分别" else ""}长按 SYNC（$retries / 3）"
                        grip == Grip.PAIR -> "正在搜索，请分别长按左右手柄内侧的 SYNC 键"
                        else -> "正在搜索，请长按手柄顶部的 SYNC 键"
                    })
                    val devices = findPads(this,worker,grip,address,::report)
                    val key = "zero." + devices.addresses.primary
                    val saved = prefs.getString(key,null)?.split(",")?.mapNotNull { it.toDoubleOrNull() }
                        ?.takeIf { it.size == 3 }?.let { Vec(it[0],it[1],it[2]) }
                    val zero = ZeroPoint(saved) { b ->
                        prefs.edit { putString(key,"${b.x},${b.y},${b.z}") }
                    }
                    val s = Session(now(),zero,grip) { frame,imu ->
                        if (frame == null) silence()
                        virtual?.offer(frame?.output)
                        server?.offer(frame,imu)
                    }
                    current = s
                    connection = Any()
                    val ble = BleSet(this,worker,devices,s,::report)
                    link = ble
                    virtual = VirtualPad(this,worker) { effect ->
                        if (s === current && s.frame != null && !zero.active) {
                            feedback = effect
                            feedbackAt = now()
                        }
                    }
                    report("已发现${grip.title}，正在连接")
                    rateAt = now()
                    lastCount = 0
                    hz = 0
                    try {
                        runConnection(ble,s) {
                            address = devices.addresses
                            retries = 0
                        }
                    } finally {
                        withContext(NonCancellable) {
                            connection = null
                            s.close()
                            withContext(Dispatchers.Main) { LocalShizuku.cancel() }
                            virtual?.close()
                            virtual = null
                            server?.close()
                            server = null
                            ble.close()
                            link = null
                            current = null
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val reason = if (e is SecurityException) "蓝牙权限已撤销，请重新授权"
                        else e.message ?: "连接失败，请检查系统蓝牙"
                    if (address == null || !options.retry || retries >= 3 || e is RadioUnavailable || !hasRadioAccess()) {
                        end = reason
                        break
                    }
                    report("$reason，稍后重新搜索")
                    retries++
                    delay(3500)
                }
            }
        } finally {
            withContext(NonCancellable + Dispatchers.Main) {
                if (Panel.service === this@ControllerService) {
                    Panel.live.value = Live(info=end,logs=(listOf(end) + logs).take(15))
                    job = null
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(sequence)
                }
            }
        }
    }

    private suspend fun runConnection(ble: BleSet, s: Session, first: () -> Unit): Unit = coroutineScope {
        val update = launch {
            while (isActive) {
                if (!hasRadioAccess()) throw SecurityException()
                if (options.dsu && server == null) server = DsuServer(clock=::now)
                if (!options.dsu && server != null) { server?.close(); server = null }
                publish()
                delay(33)
            }
        }
        val guard = launch {
            while (isActive) {
                s.tick(now())
                ble.checkLinks()
                delay(40)
            }
        }
        try {
            ble.open()
            var initialized = false
            var live = false
            var lastEffect = 0L
            while (isActive) {
                val t = now()
                val health = s.tick(t)
                if (live && health != Health.LIVE) {
                    live = false
                    report("输入中断，按键与摇杆已归零")
                }
                if (health == Health.LIVE && !live) {
                    live = true
                    report(if (s.paired) "左右手柄已合并，正在接收输入" else "按键与摇杆正在接收数据")
                    if (!initialized) {
                        initialized = true
                        first()
                        if (options.motion) ble.motion()
                    }
                }
                if (health == Health.RECOVER) ble.recover()
                if (health == Health.STOP) throw IOException("未收到有效输入，请重新长按 SYNC")
                if (health == Health.CLOSED) throw IOException("蓝牙连接已结束")
                if (now() - lastEffect >= 15) {
                    val elapsed = now() - started
                    val p = pattern
                    if (p != null && elapsed >= p.ms) pattern = null
                    val effect = when {
                        s.frame == null || s.zero.active || s.capturing != null -> Effect()
                        p != null -> Effect.test(p,elapsed)
                        now() - feedbackAt <= 150 -> feedback
                        else -> Effect()
                    }
                    ble.vibrate(effect,options.strength)
                    lastEffect = now()
                }
                delay(8)
            }
        } finally {
            update.cancel()
            guard.cancel()
        }
    }

    override fun onDestroy() {
        if (Panel.service === this) {
            LocalShizuku.cancel()
            Panel.service = null
            if (Panel.live.value.running) Panel.live.value = Live(info="服务已停止，请重新连接")
        }
        scope.cancel()
        val running = job
        if (running == null) thread.quitSafely() else running.invokeOnCompletion { thread.quitSafely() }
        super.onDestroy()
    }
}
