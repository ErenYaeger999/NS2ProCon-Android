package io.github.ns2pro.android

import android.Manifest.permission.*
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.edit
import android.content.SharedPreferences
import android.os.Build
import android.os.SystemClock
import io.github.ns2pro.protocol.*
import io.github.ns2pro.protocol.Target
import kotlinx.coroutines.flow.MutableStateFlow

fun requiredPermissions() = if (Build.VERSION.SDK_INT >= 31) arrayOf(BLUETOOTH_SCAN, BLUETOOTH_CONNECT)
    else arrayOf(ACCESS_FINE_LOCATION)
fun Context.hasRadioAccess() = requiredPermissions().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
fun now() = SystemClock.elapsedRealtime()

val Grip.title get() = if (this == Grip.PRO) "Switch 2 Pro" else "Joy-Con 2 左右组合"
val Grip.sync get() = if (this == Grip.PRO) "长按手柄顶部的 SYNC 键，指示灯滚动后开始搜索。"
    else "分别长按左右手柄内侧的 SYNC 键，两边指示灯都滚动后开始搜索。"
val Side.label get() = when (this) {
    Side.PRO -> "Pro 手柄"
    Side.LEFT -> "左手柄"
    Side.RIGHT -> "右手柄"
}

data class Options(
    val mapping: Mapping = Mapping(),
    val motion: Boolean = false,
    val strength: Int = 65,
    val dsu: Boolean = false,
    val retry: Boolean = true,
    val grip: Grip = Grip.PRO
) {
    fun save(p: SharedPreferences) {
        p.edit {
            putInt("gl", mapping.gl.ordinal)
            putInt("gr", mapping.gr.ordinal)
            putInt("zone", mapping.deadzone)
            putBoolean("positions", mapping.layout == Layout.POSITIONS)
            putInt("gain",strength)
            putBoolean("motion",motion)
            putBoolean("dsu",dsu)
            putBoolean("retry",retry)
            putBoolean("joyPair",grip == Grip.PAIR)
        }
    }
    companion object {
        fun read(p: SharedPreferences) = Options(Mapping(
            if (p.getBoolean("positions",false)) Layout.POSITIONS else Layout.LABELS,
            p.getInt("zone",6).coerceIn(0,30), Target.stored(p.getInt("gl",0)), Target.stored(p.getInt("gr",0))),
            p.getBoolean("motion",false), p.getInt("gain",65).coerceIn(0,100),
            p.getBoolean("dsu",false), p.getBoolean("retry",true),
            if (p.getBoolean("joyPair",false)) Grip.PAIR else Grip.PRO)
    }
}

fun Live.channels(grip: Grip) = when {
    source == null -> "—"
    grip == Grip.PAIR && source == Source.FD2 -> "左 0x07 · 右 FD2"
    grip == Grip.PAIR -> "左 0x07 · 右 0x08"
    source == Source.FD2 -> "0x05 / FD2"
    else -> "0x09"
}

data class Live(
    val connection: Any? = null,
    val running: Boolean = false,
    val connected: Boolean = false,
    val info: String = "",
    val mtu: Int? = null,
    val source: Source? = null,
    val frame: Frame? = null,
    val recent: Frame? = null,
    val capture: String? = null,
    val motion: Motion? = null,
    val power: Power? = null,
    val leftPower: Power? = null,
    val rightPower: Power? = null,
    val motionStatus: String = "未开启",
    val haptic: String = "等待连接",
    val canRumble: Boolean = false,
    val sticks: String = "等待读取",
    val count: Long = 0,
    val dropped: Long = 0,
    val gap: Long = 0,
    val hz: Int = 0,
    val trail: List<Pair<Stick,Stick>> = emptyList(),
    val dsu: String = "未开启",
    val clients: Int = 0,
    val virtual: String = "未开启",
    val ready: Boolean = false,
    val virtualEnabled: Boolean = false,
    val logs: List<String> = emptyList()
)

object Panel {
    val live = MutableStateFlow(Live())
    val options = MutableStateFlow(Options())
    @Volatile var service: ControllerService? = null
    fun preferences(context: Context) = context.getSharedPreferences("controller",Context.MODE_PRIVATE)
    fun load(context: Context) { options.value = Options.read(preferences(context)) }
    fun change(context: Context, next: Options) {
        if (options.value.grip != next.grip) {
            if (live.value.running) return
            live.value = Live()
        }
        next.save(preferences(context))
        options.value = next
    }
}
