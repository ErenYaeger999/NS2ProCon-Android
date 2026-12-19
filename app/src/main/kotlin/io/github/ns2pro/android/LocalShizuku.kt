package io.github.ns2pro.android

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.content.edit
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.android.AdbMdns
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import rikka.shizuku.Shizuku
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.util.concurrent.TimeUnit
import javax.security.auth.x500.X500Principal

// A single Android Keystore identity for this installation. No ADB private key or
// user-supplied command can be imported, exported or passed through an Intent.
internal class LocalClient : AbsAdbConnectionManager() {
    private val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val alias = "ns2pro-wireless-tls-v2"
    init {
        if (!store.containsAlias(alias)) {
            val spec = KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_SIGN)
                .setKeySize(2048)
                .setCertificateSubject(X500Principal("CN=NS2ProCon"))
                .setDigests(KeyProperties.DIGEST_NONE,KeyProperties.DIGEST_SHA256,
                    KeyProperties.DIGEST_SHA384,KeyProperties.DIGEST_SHA512)
                // Conscrypt applies TLS 1.3 RSA-PSS encoding before calling AndroidKeyStore.
                // The key is signing-only. The app never encrypts with this key.
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PSS,
                    KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                .build()
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA,"AndroidKeyStore").apply {
                initialize(spec)
                generateKeyPair()
            }
        }
        setApi(Build.VERSION.SDK_INT)
        setThrowOnUnauthorised(true)
        setTimeout(6,TimeUnit.SECONDS)
    }
    override fun getPrivateKey() = store.getKey(alias,null) as PrivateKey
    override fun getCertificate() = checkNotNull(store.getCertificate(alias))
    override fun getDeviceName() = "NS2ProCon"
}

class PairCodeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context,intent: Intent) {
        val reply = RemoteInput.getResultsFromIntent(intent)?.getCharSequence("code") ?: return
        LocalShizuku.reply(intent.getLongExtra("attempt",-1),reply.toString().trim())
    }
}

data class LaunchState(val message: String = "", val busy: Boolean = false,
                       val waiting: Boolean = false, val needsSettings: Boolean = false)

// Only starts on request from the game guide or settings. The notification
// is scoped to that attempt, and the service cancels it on disconnect.
object LocalShizuku {
    private const val CHANNEL = "wireless-pairing"
    private const val NOTICE = 43
    private const val REPLY_TIMEOUT = 300_000L
    private const val LOCAL = "127.0.0.1"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val state = MutableStateFlow(LaunchState())
    private var attempt = 0L
    private var ticket = android.os.SystemClock.elapsedRealtimeNanos()
    private var notifications: NotificationManager? = null
    private var current: Job? = null
    private var reply: CompletableDeferred<String>? = null
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("wireless",Context.MODE_PRIVATE)
    fun paired(ctx: Context) = prefs(ctx).getBoolean("paired",false)

    fun resetPairing(ctx: Context) {
        cancel()
        prefs(ctx).edit { putBoolean("paired",false) }
        state.value = LaunchState("请重发通知，用新的配对码确认。")
    }

    fun cancel() {
        ++attempt
        notifications?.cancel(NOTICE)
        notifications = null
        current?.cancel()
        current = null
        reply?.cancel()
        reply = null
        state.value = LaunchState()
    }

    fun reply(id: Long,code: String) {
        if (ticket == id && current?.isActive == true) reply?.complete(code)
    }

    private fun notifyForCode(ctx: Context, retry: String = "") {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL,"无线调试配对",NotificationManager.IMPORTANCE_HIGH))
        check(nm.areNotificationsEnabled() && nm.getNotificationChannel(CHANNEL).importance != NotificationManager.IMPORTANCE_NONE)
        val answer = Intent(ctx,PairCodeReceiver::class.java).putExtra("attempt",++ticket)
        val flags = PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_CANCEL_CURRENT or
            (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        val action = Notification.Action.Builder(null,"输入配对码",
            PendingIntent.getBroadcast(ctx,NOTICE,answer,flags))
            .addRemoteInput(RemoteInput.Builder("code").setLabel("6 位配对码").build()).build()
        val message = retry.ifEmpty { "在无线调试中点「使用配对码配对设备」，保持弹窗打开，在下方输入 6 位数字。通知将在 5 分钟后过期。" }
        val n = Notification.Builder(ctx,CHANNEL)
            .setSmallIcon(R.drawable.pad).setContentTitle(if (retry.isEmpty()) "为本机配对 Shizuku" else "请重新输入配对码").setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message))
            .setVisibility(Notification.VISIBILITY_PRIVATE).setTimeoutAfter(REPLY_TIMEOUT)
            .setOngoing(true).addAction(action).build()
        nm.notify(NOTICE,n)
        notifications = nm
    }

    // The user is still in system settings when pairing finishes.
    private fun showPairResult(ctx: Context, nm: NotificationManager) {
        val result = state.value
        val ok = result.message.isEmpty() && paired(ctx)
        val title = if (ok) "无线配对成功，Shizuku 已就绪"
            else if (paired(ctx)) "请检查 Shizuku 启动状态" else "无线配对未完成"
        val message = if (ok) "可以关闭无线调试了。点此返回 NS2ProCon，继续启用游戏手柄。"
            else result.message + " 点此返回连接器。"
        val open = Intent(ctx,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val action = PendingIntent.getActivity(ctx,NOTICE,open,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(NOTICE,Notification.Builder(ctx,CHANNEL).setSmallIcon(R.drawable.pad)
            .setContentTitle(title).setContentText(message).setContentIntent(action)
            .setStyle(Notification.BigTextStyle().bigText(message))
            .setAutoCancel(true).setTimeoutAfter(90_000).build())
    }

    // The library filters advertisements to local interfaces. Never dial an
    // advertised host. Only use the TLS service port over this device's loopback.
    private suspend fun port(ctx: Context,type: String,wait: Long): Int? {
        val found = CompletableDeferred<Int>()
        val discovery = AdbMdns(ctx,type) { host, port ->
            if (host != null && port in 1024..65535) found.complete(port)
        }
        return try {
            discovery.start()
            withTimeoutOrNull(wait) { found.await() }
        } finally { runCatching { discovery.stop() } }
    }

    // Each submission consumes its own PendingIntent. A retry always requires
    // fresh user input, and never reuses the code from a failed attempt.
    private suspend fun requestPair(ctx: Context, initial: CompletableDeferred<String>): Boolean {
        var input = initial
        var prompt = "保持配对码窗口打开，下拉通知栏，在 NS2ProCon 通知中输入 6 位配对码。"
        repeat(3) { index ->
            if (index > 0) {
                input = CompletableDeferred()
                reply = input
                notifyForCode(ctx,prompt)
            }
            state.value = LaunchState(prompt,true,true)
            val code = withTimeoutOrNull(REPLY_TIMEOUT) { input.await() }
            notifications?.cancel(NOTICE)
            reply = null
            if (code == null) {
                state.value = LaunchState("配对通知已过期。请重新发送通知，再获取新的配对码。")
                return false
            }
            if (!code.matches(Regex("[0-9]{6}"))) {
                prompt = "请输入 6 位数字，保持系统的配对码窗口打开。"
                return@repeat
            }
            state.value = LaunchState("正在与本机配对…",true)
            val port = port(ctx,AdbMdns.SERVICE_TYPE_TLS_PAIRING,8_000)
            if (port == null) {
                prompt = "未找到配对窗口。请点「使用配对码配对设备」，保持弹窗打开，再在通知中输入。"
                return@repeat
            }
            val accepted = try {
                withTimeoutOrNull(14_000) {
                    runInterruptible(Dispatchers.IO) { LocalClient().pair(LOCAL,port,code) }
                } == true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                android.util.Log.w("LocalShizuku","Pairing stopped at " + e.javaClass.simpleName)
                false
            }
            if (accepted) {
                prefs(ctx).edit { putBoolean("paired",true) }
                return true
            }
            prompt = "这次未配对成功。请重新打开「使用配对码配对设备」，在这里输入新码。"
        }
        state.value = LaunchState("配对未完成。请重发通知，或用电脑助手启动。")
        return false
    }

    @JvmOverloads fun start(activity: Activity, pair: Boolean, openSettings: Boolean = true) {
        if (current?.isActive == true) return
        val ctx = activity.applicationContext
        if (runCatching { ShizukuInstaller.starter(ctx) }.isFailure) {
            state.value = LaunchState("无法核实安装来源或启动路径。请从 Shizuku 官方应用启动。")
            return
        }
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val id = ++attempt
        val input = if (pair) CompletableDeferred<String>() else null
        reply = input
        if (pair) {
            try {
                notifyForCode(ctx)
                if (openSettings) activity.openWirelessSettings()
            } catch (_: Exception) {
                nm.cancel(NOTICE)
                notifications = null
                reply = null
                state.value = LaunchState("请先允许连接器发送配对通知，再重试。")
                return
            }
        }
        current = scope.launch {
            var reason = "配对失败，请重新获取本机的 6 位配对码。"
            try {
                if (input != null && !requestPair(ctx,input)) return@launch
                state.value = LaunchState("正在连接本机的无线调试…",true)
                reason = "本机调试连接失败，请检查无线调试开关。若已忘记此设备，请重新配对。"
                val port = port(ctx,AdbMdns.SERVICE_TYPE_TLS_CONNECT,6_000)
                if (port == null) {
                    state.value = LaunchState("请连接 Wi-Fi 并开启「无线调试」，回到这里再启动。",needsSettings=true)
                    return@launch
                }
                ensureActive()
                if (input != null || !Shizuku.pingBinder()) {
                    state.value = LaunchState("正在确认本机连接并启动 Shizuku…",true)
                    withTimeout(12_000) {
                        runInterruptible(Dispatchers.IO) {
                            val client = LocalClient()
                            try {
                                check(client.connect(LOCAL,port))
                                if (Thread.currentThread().isInterrupted || Shizuku.pingBinder()) return@runInterruptible
                                val starter = ShizukuInstaller.starter(ctx)
                                client.openStream("shell:$starter").use { stream ->
                                    val start = now()
                                    while (!stream.isClosed && now() - start < 5000 && !Shizuku.pingBinder()) {
                                        if (stream.available() > 0) stream.read(ByteArray(1024),0,1024)
                                        else Thread.sleep(70)
                                    }
                                }
                            } finally { runCatching { client.disconnect() } }
                        }
                    }
                }
                withTimeoutOrNull(4500) { while (!Shizuku.pingBinder()) delay(150) }
                state.value = if (Shizuku.pingBinder()) LaunchState()
                    else LaunchState("尚未收到服务响应。打开一次 Shizuku，再返回这里检查。")
            } catch (_: TimeoutCancellationException) {
                ensureActive()
                state.value = LaunchState(reason)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                android.util.Log.w("LocalShizuku","Setup stopped at " + e.javaClass.simpleName)
                state.value = LaunchState(reason)
            } catch (_: LinkageError) {
                ensureActive()
                state.value = LaunchState("此设备不支持应用内配对，可使用电脑助手。")
            } finally {
                if (id == attempt) {
                    nm.cancel(NOTICE)
                    notifications = null
                    reply = null
                    if (pair && isActive && !state.value.busy) runCatching { showPairResult(ctx,nm) }
                }
            }
        }
    }
}

fun Context.openWirelessSettings() {
    val dev = Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
    val wireless = Intent("android.settings.WIRELESS_DEBUGGING_SETTINGS")
    if (runCatching { startActivity(wireless) }.isFailure &&
        runCatching { startActivity(dev) }.isFailure) {
        startActivity(Intent(android.provider.Settings.ACTION_DEVICE_INFO_SETTINGS))
    }
}
