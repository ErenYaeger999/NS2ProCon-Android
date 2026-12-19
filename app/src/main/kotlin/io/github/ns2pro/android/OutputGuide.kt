package io.github.ns2pro.android

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.ns2pro.protocol.Access
import io.github.ns2pro.protocol.GameStep
import io.github.ns2pro.protocol.OutputState
import rikka.shizuku.Shizuku

const val GAME = 5
const val DSU = 6
const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
const val DOWNLOAD = "https://shizuku.rikka.app/zh-hans/download/"
const val MANUAL = "https://shizuku.rikka.app/zh-hans/guide/setup/"
internal val Success = Color(0xffe4f4ed)
internal val Pending = Color(0xff905305)
private val Warm = Color(0xfffff3dc)

fun gameAccess(ctx: Context): Access = runCatching {
    when {
        Shizuku.pingBinder() -> when {
            Shizuku.checkSelfPermission() == 0 -> Access.GRANTED
            Shizuku.shouldShowRequestPermissionRationale() -> Access.MANAGE
            else -> Access.REQUEST
        }
        ctx.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE) != null -> Access.STOPPED
        else -> Access.MISSING
    }
}.getOrDefault(Access.STOPPED)

fun Live.outputState(access: Access, options: Options) =
    OutputState(access,running,frame != null,capture != null,virtualEnabled,ready,options.dsu,clients)

fun gameLabel(live: Live,state: OutputState) = when (state.game) {
    GameStep.CONNECT -> "连接手柄"
    GameStep.WAIT_INPUT -> if (live.connected) "正在等待手柄输入" else "正在搜索手柄"
    GameStep.RESUME -> "请先结束背键录入"
    GameStep.INSTALL -> "安装 Shizuku"
    GameStep.START -> "启动 Shizuku"
    GameStep.AUTHORIZE -> "授权并启用游戏手柄"
    GameStep.MANAGE -> "允许 NS2ProCon 使用 Shizuku"
    GameStep.ENABLE -> if (live.virtual == "未开启") "启用游戏手柄" else "游戏手柄未就绪"
    GameStep.CHECK -> "正在检查系统手柄"
    GameStep.READY -> "游戏手柄已就绪"
}

@Composable fun OutputBadge(live: Live,state: OutputState,select: (Int)->Unit) {
    val active = state.game == GameStep.READY || state.sendingDsu
    val (title,color,bg) = when {
        state.capturing -> Triple("录入中 · 输出暂停",Pending,Warm)
        state.game == GameStep.READY -> Triple("游戏手柄就绪",Green,Success)
        state.sendingDsu -> Triple("DSU 传输中",Green,Success)
        state.game == GameStep.CHECK -> Triple("系统检测中",Pending,Warm)
        state.input -> Triple(if (state.dsu) "等待模拟器" else "蓝牙已连接",Pending,Warm)
        live.connected -> Triple("等待输入",Pending,Warm)
        else -> Triple(if (live.running) "连接中" else "未连接",Muted,Color(0xffeceef0))
    }
    Row(Modifier.clip(CircleShape).background(bg)
        .clickable(enabled=state.input,role=Role.Button) {
            select(if (state.capturing) 2 else if (state.dsu && !live.ready) DSU else GAME)
        }.padding(horizontal=12.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically) {
        Txt(if (active) "✓" else "•",13,color,bold=true)
        Spacer(Modifier.width(7.dp))
        Txt(title + if (state.input) "  ›" else "",13,color,bold=true)
    }
}

@Composable fun Destinations(state: OutputState,select: (Int)->Unit) {
    val wide = LocalWide.current
    @Composable fun choice(id: Int, label: String, note: String, complete: Boolean, m: Modifier) {
        Row(m.clip(Round).background(Color.White).border(1.dp,Line,Round)
            .clickable(role=Role.Button) { select(id) }.padding(horizontal=14.dp,vertical=if (wide) 15.dp else 10.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            val color = if (complete) Green else Ink
            Box(Modifier.size(36.dp).background(if (complete) Success else Mist,CircleShape),
                contentAlignment=Alignment.Center) { Icon(if (id==DSU) 4 else 1,color) }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Txt(label,15,Ink,bold=true)
                Txt(note,12,if (complete) Green else Muted)
            }
            Txt("›",20,color)
        }
    }
    @Composable fun choices(m: Modifier) {
        choice(1,"本机测试",if (state.input) "查看按键、震动和六轴" else "只测按键和摇杆，无需 Shizuku",state.input,m)
        choice(DSU,"模拟器 DSU",when {
            state.sendingDsu -> "已连接 ${state.clients} 个客户端"
            !state.dsu -> "按键和体感直连，无需 Shizuku"
            !state.input -> "等待手柄输入"
            else -> "查看地址与订阅状态"
        },state.sendingDsu,m)
    }
    if (wide) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        choices(Modifier.weight(1f).fillMaxHeight())
    } else Column(verticalArrangement=Arrangement.spacedBy(8.dp)) { choices(Modifier.fillMaxWidth()) }
}

@Composable fun SystemEcho(live: Live) {
    val echo by SystemProbe.events.collectAsState()
    val options by Panel.options.collectAsState()
    Txt("Android 收到的输入",16,Ink,bold=true)
    Txt("按一下 A，再拨动摇杆。这里显示系统回送的事件。",13,Muted)
    PairRow("最近按键",echo.key)
    PairRow("摇杆与方向（%）",echo.axes)
    PairRow("震动反馈次数",echo.feedbackCount.toString())
    Action("测试系统震动回传",Modifier.fillMaxWidth(),enabled=live.canRumble && options.strength > 0) {
        SystemProbe.testFeedback()
    }
    if (echo.note.isNotEmpty()) Txt(echo.note,13,Muted)
}

const val SHIZUKU_DESCRIPTION = "连接手柄后按首页提示操作。连接器已内置 Shizuku 安装包，授权后可以让支持外接手柄的安卓游戏收到输入。"
const val DSU_DESCRIPTION = "DSU 是模拟器接收手柄数据的协议。它能把按键、摇杆和六轴体感直接传给同一台设备上的兼容模拟器，无需 Shizuku。"

private fun Context.copyGuideText(text: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("NS2ProCon",text))
    if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(this,"已复制 $text",Toast.LENGTH_SHORT).show()
}

fun Context.openGuideLink(url: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW,url.toUri())) }
        .onFailure { Toast.makeText(this,"未找到浏览器，请访问 $url",Toast.LENGTH_LONG).show() }
}

@Composable fun EmulatorPage(live: Live,o: Options,state: OutputState,connect: ()->Unit,select: (Int)->Unit) {
    val ctx = LocalContext.current
    PanelBox(pad=18,gap=12) {
        Txt(when {
            !o.dsu -> "把手柄输入传给模拟器"
            state.capturing -> "录入背键时暂停输出"
            !state.input -> "等待手柄输入"
            state.sendingDsu -> "已连接 ${live.clients} 个客户端"
            else -> "等待模拟器订阅"
        },18,if (state.sendingDsu) Green else Ink,bold=true)
        Txt(DSU_DESCRIPTION,14,Ink)
        Txt("先在模拟器里找「DSU」或「Cemuhook」。如果只支持系统手柄，请按「连接总览」上的步骤启用。",14,Muted)
        Txt("开启后，本机其他应用也可以接收输入。DSU 不会创建安卓系统手柄。",13,Muted)
        if (o.dsu && live.running) Txt(live.dsu,13,Muted)
        Action(if (o.dsu) "关闭 DSU" else "开启 DSU",primary=!o.dsu) { Panel.change(ctx,o.copy(dsu=!o.dsu)) }
        if (o.dsu && !live.running) Action("连接手柄",primary=true,click=connect)
        if (o.dsu && !state.input) Txt(if (live.running) live.info else o.grip.sync,13,Muted)
    }
    PanelBox {
        Txt("连接手柄后，在模拟器中添加 DSU 服务器",16,Ink,bold=true)
        PairRow("服务器地址","127.0.0.1")
        PairRow("UDP 端口","26760")
        PairRow("手柄槽位","0（第一只）")
        Link("复制服务器地址") { ctx.copyGuideText("127.0.0.1") }
        Txt("保存后回到这里，看到客户端数量大于 0，说明有应用已订阅手柄输入。",13,Muted)
        Rule()
        Txt(if (o.motion) "六轴已开启。模拟器里选择 DSU 作为体感来源。" else "需要体感时，请先断开手柄，在设置中开启六轴后重新连接。",14,Muted)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Link("体感设置  ›") { select(3) }
            Link("改用安卓游戏  ›") { select(GAME) }
        }
        if (live.virtualEnabled) Txt("若出现重复输入，请在模拟器中选择单一按键来源。",13,Pending)
    }
}
