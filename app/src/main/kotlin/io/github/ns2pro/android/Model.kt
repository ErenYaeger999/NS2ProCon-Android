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

data class Options(
    val mapping: Mapping = Mapping(),
    val motion: Boolean = false,
    val strength: Int = 65,
    val dsu: Boolean = false,
    val retry: Boolean = true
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
        }
    }
    companion object {
        fun read(p: SharedPreferences) = Options(Mapping(
            if (p.getBoolean("positions",false)) Layout.POSITIONS else Layout.LABELS,
            p.getInt("zone",6).coerceIn(0,30), Target.stored(p.getInt("gl",0)), Target.stored(p.getInt("gr",0))),
            p.getBoolean("motion",false), p.getInt("gain",65).coerceIn(0,100),
            p.getBoolean("dsu",false), p.getBoolean("retry",true))
    }
}

data class Live(
    val running: Boolean = false,
    val connected: Boolean = false,
    val info: String = "长按手柄顶部的 SYNC 键，指示灯滚动后开始搜索。",
    val mtu: Int? = null,
    val source: Source? = null,
    val frame: Frame? = null,
    val recent: Frame? = null,
    val capture: String? = null,
    val motion: Motion? = null,
    val power: Power? = null,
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
        next.save(preferences(context))
        options.value = next
    }
}
