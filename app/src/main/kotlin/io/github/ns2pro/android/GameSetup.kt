package io.github.ns2pro.android

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import io.github.ns2pro.protocol.Access
import io.github.ns2pro.protocol.GameStep
import kotlinx.coroutines.*
import rikka.shizuku.Shizuku

fun Context.openManager() {
    val launch = packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
    if (launch != null) startActivity(launch) else openGuideLink(DOWNLOAD)
}

class GameSetup(private val owner: ComponentActivity, private val refresh: () -> Unit,
                private val hint: (String) -> Unit) {
    private var installing = false
    private var pendingGrant: Any? = null
    private val allowInstaller = owner.registerForActivityResult(StartActivityForResult()) {
        refresh()
        if (owner.packageManager.canRequestPackageInstalls()) install()
        else hint("未允许安装。点「安装 Shizuku」可重新打开系统确认。")
    }
    private val notification = owner.registerForActivityResult(RequestPermission()) { allowed ->
        if (allowed && ShizukuInstaller.trusted(owner)) LocalShizuku.start(owner,true)
        else if (!allowed) hint("配对需要在通知中输入配对码。可在系统设置里允许通知，或用电脑助手。")
    }

    private fun install() {
        if (installing || gameAccess(owner) != Access.MISSING) return
        if (!owner.packageManager.canRequestPackageInstalls()) {
            allowInstaller.launch(ShizukuInstaller.permission(owner))
            return
        }
        installing = true
        owner.lifecycleScope.launch {
            try {
                val apk = withContext(Dispatchers.IO) { ShizukuInstaller.packageFile(owner) }
                if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                    gameAccess(owner) == Access.MISSING) {
                    owner.startActivity(ShizukuInstaller.install(owner,apk))
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { hint("无法打开系统安装器，请检查安装权限或使用电脑助手。") }
            finally { installing = false }
        }
    }

    fun onGrant(result: Int) {
        refresh()
        val token = pendingGrant
        pendingGrant = null
        if (result != PackageManager.PERMISSION_GRANTED) {
            hint("尚未授权。可以重新授权，或选择本机测试和模拟器 DSU。")
            return
        }
        hint("")
        val live = Panel.live.value
        if (token != null && live.connection === token &&
            live.outputState(gameAccess(owner),Panel.options.value).game == GameStep.ENABLE)
            Panel.service?.toggleVirtual(true,token)
    }

    fun pairNow() {
        hint("")
        try {
            if (Build.VERSION.SDK_INT >= 33 &&
                owner.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notification.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else if (!owner.getSystemService(NotificationManager::class.java).areNotificationsEnabled()) {
                owner.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE,owner.packageName))
            } else LocalShizuku.start(owner,true)
        } catch (_: Exception) {
            hint("无法发送配对通知，请检查连接器的通知权限。")
        }
    }

    fun perform(step: GameStep) {
        hint("")
        val live = Panel.live.value
        refresh()
        if (live.outputState(gameAccess(owner),Panel.options.value).game != step) return
        try {
            when (step) {
                GameStep.INSTALL -> install()
                GameStep.START -> {
                    if (LocalShizuku.paired(owner)) LocalShizuku.start(owner,false) else pairNow()
                }
                GameStep.AUTHORIZE -> {
                    pendingGrant = live.connection
                    Shizuku.requestPermission(12)
                }
                GameStep.MANAGE -> owner.openManager()
                GameStep.ENABLE, GameStep.CHECK, GameStep.READY -> live.connection?.let {
                    Panel.service?.toggleVirtual(step == GameStep.ENABLE,it)
                }
                else -> Unit
            }
        } catch (_: Exception) {
            pendingGrant = null
            refresh()
            hint("系统未能完成这一步。请检查权限，或在下方查看其他方式。")
        }
    }
}
