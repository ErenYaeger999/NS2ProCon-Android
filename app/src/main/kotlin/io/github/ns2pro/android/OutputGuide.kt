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
private const val MANUAL = "https://shizuku.rikka.app/zh-hans/guide/setup/"
private val Success = Color(0xffe4f4ed)
private val Pending = Color(0xff905305)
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

private val Access.label get() = when (this) {
    Access.MISSING -> "点此安装 Shizuku"
    Access.STOPPED -> "请启动 Shizuku"
    Access.REQUEST, Access.MANAGE -> "Shizuku 待授权"
    Access.GRANTED -> "Shizuku 已授权"
}

fun gameLabel(live: Live,state: OutputState) = when (state.game) {
    GameStep.PREPARE -> state.access.label
    GameStep.CONNECT -> "已授权，等待连接手柄"
    GameStep.WAIT_INPUT -> if (live.connected) "正在等待有效输入" else "正在连接手柄"
    GameStep.RESUME -> "录入背键时暂停输出"
    GameStep.ENABLE -> if (live.virtual == "未开启") "可以启用游戏手柄" else "游戏手柄未就绪"
    GameStep.CHECK -> "正在检查系统手柄"
    GameStep.READY -> "游戏手柄已就绪"
}

fun outputSummary(state: OutputState) = when {
    state.capturing -> "正在录入背键，已暂停对外输出。"
    state.game == GameStep.READY -> "系统手柄已就绪，可切换到支持手柄的游戏。"
    state.game == GameStep.CHECK -> "正在检查系统手柄，完成后再切换到游戏。"
    state.sendingDsu -> "已连接 DSU 客户端，普通游戏输出未开启。"
    state.dsu -> "仅收到本机输入，等待模拟器连接 DSU。"
    else -> "仅限本机测试，其他游戏还收不到输入。"
}

@Composable fun OutputBadge(live: Live,state: OutputState,select: (Int)->Unit) {
    val active = state.game == GameStep.READY || state.sendingDsu
    val (title,color,bg) = when {
        state.capturing -> Triple("录入中 · 输出暂停",Pending,Warm)
        state.game == GameStep.READY -> Triple("游戏手柄就绪",Green,Success)
        state.sendingDsu -> Triple("DSU 传输中",Green,Success)
        state.game == GameStep.CHECK -> Triple("系统检测中",Pending,Warm)
        state.input -> Triple(if (state.dsu) "等待模拟器" else "仅本机测试",Pending,Warm)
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

@Composable fun Destinations(live: Live,state: OutputState,select: (Int)->Unit) {
    val wide = LocalWide.current
    @Composable fun choice(id: Int, label: String, note: String, complete: Boolean, m: Modifier) {
        val game = id == GAME
        Row(m.clip(Round).background(Color.White).border(1.dp,if (game && !complete) Color(0xffffb4ba) else Line,Round)
            .clickable(role=Role.Button) { select(id) }.padding(horizontal=14.dp,vertical=if (wide) 15.dp else 10.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            val color = if (complete) Green else if (game) Red else Ink
            Box(Modifier.size(36.dp).background(if (complete) Success else if (game) Pale else Mist,CircleShape),
                contentAlignment=Alignment.Center) { Icon(if (game) 0 else if (id==DSU) 4 else 2,color) }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Txt(label,15,Ink,bold=true)
                Txt(note,12,if (complete) Green else if (game) AccentText else Muted)
            }
            Txt("›",20,color)
        }
    }
    @Composable fun choices(m: Modifier) {
        choice(1,"本机测试",if (state.input) "查看按键、震动和六轴" else "蓝牙直连，无需额外授权",state.input,m)
        choice(GAME,"安卓游戏",gameLabel(live,state),state.game == GameStep.READY,m)
        choice(DSU,"模拟器 DSU",when {
            state.sendingDsu -> "已连接 ${state.clients} 个客户端"
            !state.dsu -> "按键和体感直连模拟器"
            !state.input -> "等待手柄输入"
            else -> "查看地址与订阅状态"
        },state.sendingDsu,m)
    }
    if (wide) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        choices(Modifier.weight(1f).fillMaxHeight())
    } else Column(verticalArrangement=Arrangement.spacedBy(8.dp)) { choices(Modifier.fillMaxWidth()) }
}

@Composable private fun Step(index: Int,title: String,detail: String,done: Boolean,current: Boolean) {
    val ink = if (done) Green else if (current) Red else Muted
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(32.dp).background(if (done) Success else if (current) Pale else Mist,CircleShape),
            contentAlignment=Alignment.Center) { Txt(if (done) "✓" else index.toString(),15,ink,bold=true) }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Txt(title,15,if (current) AccentText else Ink,bold=true)
            Txt(detail,13,Muted)
        }
    }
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

const val SHIZUKU_DESCRIPTION = "Shizuku 是权限工具。授权后，NS2ProCon 可创建安卓系统手柄，让支持外接手柄的游戏收到按键和摇杆输入。"
const val DSU_DESCRIPTION = "DSU 是模拟器接收手柄数据的协议。它能把按键、摇杆和六轴体感直接传给同一台设备上的兼容模拟器，无需 Shizuku。"

private fun Context.copyGuideText(text: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("NS2ProCon",text))
    if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(this,"已复制 $text",Toast.LENGTH_SHORT).show()
}

fun Context.openGuideLink(url: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW,url.toUri())) }
        .onFailure { Toast.makeText(this,"未找到浏览器，请访问 $url",Toast.LENGTH_LONG).show() }
}

@Composable private fun ShizukuSetup(sh: Access,action: () -> Unit,refresh: () -> Unit,select: (Int)->Unit) {
    val ctx = LocalContext.current
    val install = sh == Access.MISSING
    val start = sh == Access.STOPPED
    val manage = sh == Access.MANAGE
    val running = !install && !start
    val wide = LocalWide.current
    val index = if (install) 1 else if (start) 2 else 3
    val steps: @Composable (Modifier)->Unit = { m ->
        PanelBox(m,pad=18,gap=12) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Txt("设置 Shizuku",18,Ink,Modifier.weight(1f),bold=true)
                Txt("第 $index 步，共 3 步",12,AccentText,bold=true)
            }
            Txt(SHIZUKU_DESCRIPTION,14,Muted)
            Rule()
            Step(1,"安装 Shizuku",if (install)
                "在官网选择应用商店安装，或点 GitHub Release，下载以 .apk 结尾的文件并打开安装。"
                else "已安装",!install,install)
            if (install) {
                Action("打开 Shizuku 官网下载",Modifier.fillMaxWidth(),primary=true,click=action)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
                    verticalAlignment=Alignment.CenterVertically) {
                    Txt("shizuku.rikka.app",13,Muted,Modifier.weight(1f))
                    Link("复制官网链接") { ctx.copyGuideText(DOWNLOAD) }
                }
            }
            Rule()
            Step(2,"启动服务",when {
                running -> "Shizuku 正在运行"
                start -> "在 Shizuku 中选择无线调试，首次使用先配对，再点「启动」。也可以连接电脑，按官方指南用 ADB 启动。"
                else -> "安装后打开 Shizuku，用无线调试或电脑启动服务，无需 Root。"
            },running,start)
            if (start) {
                Action("打开 Shizuku",Modifier.fillMaxWidth(),primary=true,click=action)
                Link("查看无线调试和电脑启动教程  ›") { ctx.openGuideLink(MANUAL) }
                Txt("看到「正在运行」后回到这里。设备重启后，可能需要再次启动服务。",13,Muted)
            }
            Rule()
            Step(3,"授权给 NS2ProCon",when {
                manage -> "在 Shizuku 的应用管理中找到 NS2ProCon，打开授权后返回。"
                running -> "点击下方按钮，在 Shizuku 弹窗中允许 NS2ProCon 使用 ADB 权限。可在 Shizuku 中随时撤销。"
                else -> "服务运行后返回本页，允许 NS2ProCon 使用 Shizuku，再连接手柄并启用游戏手柄。"
            },false,running)
            if (running) Action(if (manage) "打开 Shizuku 管理授权" else "请求 Shizuku 授权",
                Modifier.fillMaxWidth(),primary=true,click=action)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Txt("回到本页会自动检查进度",12,Muted,Modifier.weight(1f))
                Link("重新检测",refresh)
            }
        }
    }
    val alternatives: @Composable (Modifier)->Unit = { m ->
        PanelBox(m,pad=18,gap=10) {
            Txt("需要安装吗？",17,Ink,bold=true)
            Txt("要让安卓游戏识别系统手柄，需要 Shizuku。游戏本身也要支持外接手柄，无法用它模拟触屏。",14,Muted)
            Rule()
            Txt("只想测试手柄",15,Ink,bold=true)
            Txt("连接蓝牙就能检查按键、摇杆、震动和六轴。",14,Muted)
            Link("去本机测试  ›") { select(1) }
            Rule()
            Txt("在模拟器里玩",15,Ink,bold=true)
            Txt("如果模拟器有 DSU 或 Cemuhook 选项，可以直接传入按键和体感，跳过 Shizuku。",14,Muted)
            Link("设置模拟器 DSU  ›") { select(DSU) }
        }
    }
    if (wide) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(16.dp)) {
        steps(Modifier.weight(1.35f))
        alternatives(Modifier.weight(1f))
    } else {
        steps(Modifier.fillMaxWidth())
        alternatives(Modifier.fillMaxWidth())
    }
}

@Composable fun GamePage(live: Live,state: OutputState,connect: ()->Unit,virtual: ()->Unit,select: (Int)->Unit,refresh: ()->Unit) {
    val sh = state.access
    val stage = state.game
    if (stage == GameStep.PREPARE) {
        ShizukuSetup(sh,virtual,refresh,select)
        return
    }
    val ready = stage == GameStep.READY
    val blocked = stage == GameStep.ENABLE && live.virtual != "未开启"
    val message = when (stage) {
        GameStep.PREPARE -> return
        GameStep.CONNECT -> "拔掉手柄 USB 线，点「连接手柄」，再长按顶部 SYNC 直到指示灯循环闪烁。"
        GameStep.WAIT_INPUT -> live.info
        GameStep.RESUME -> "请先完成或取消背键录入，并松开所有按键。"
        GameStep.ENABLE -> if (blocked) live.virtual else "启用后，按键和摇杆会发送给前台应用。仅本次连接有效，断开后自动移除。"
        GameStep.CHECK -> "正在核对 Android 识别的按键与摇杆。请稍候。"
        GameStep.READY -> "现在可以切换到支持手柄的游戏。保持本应用在后台运行，在游戏里选择 NS2ProCon Virtual Pad。"
    }
    val button = when (stage) {
        GameStep.PREPARE -> return
        GameStep.CONNECT -> "连接手柄"
        GameStep.WAIT_INPUT -> if (live.connected) "断开连接" else "停止搜索"
        GameStep.RESUME -> "返回按键映射"
        GameStep.ENABLE -> if (blocked) "重试启用" else "启用游戏手柄"
        GameStep.CHECK -> "取消检测"
        GameStep.READY -> "关闭游戏手柄"
    }
    PanelBox(pad=18,gap=12) {
        Txt(gameLabel(live,state),19,if (ready) Green else Ink,bold=true)
        Txt(message,14,if (blocked) AccentText else Ink)
        if (stage == GameStep.CONNECT && live.logs.isNotEmpty()) Txt(live.info,13,Muted)
        Action(button,if (LocalWide.current) Modifier.widthIn(min=174.dp) else Modifier.fillMaxWidth(),
            primary=stage !in listOf(GameStep.READY,GameStep.WAIT_INPUT,GameStep.CHECK)) {
            when(stage) {
                GameStep.CONNECT,GameStep.WAIT_INPUT -> connect()
                GameStep.RESUME -> select(2)
                else -> virtual()
            }
        }
        if (live.virtualEnabled && stage !in listOf(GameStep.CHECK,GameStep.READY)) Link("关闭游戏手柄",virtual)
    }
    val progress: @Composable (Modifier)->Unit = { m ->
        PanelBox(m,gap=13) {
            Txt("连接进度",16,Ink,bold=true)
            Step(1,"Shizuku 已授权","允许本应用创建安卓系统手柄",true,false)
            Rule()
            Step(2,"连接手柄",when {
                state.input -> "已收到真实按键报告"
                live.running -> "正在等待手柄输入"
                else -> "通过蓝牙连接 Switch 2 Pro"
            },state.input,stage == GameStep.CONNECT || stage == GameStep.WAIT_INPUT)
            Rule()
            Step(3,"创建系统手柄",when {
                ready -> live.virtual
                stage == GameStep.CHECK -> "正在等待 Android 识别"
                else -> "检查系统权限、按键和双摇杆"
            },ready,stage == GameStep.ENABLE || stage == GameStep.CHECK)
        }
    }
    val help: @Composable (Modifier)->Unit = { m ->
        PanelBox(m,gap=10) {
            if (ready) SystemEcho(live)
            else {
                Txt(if (blocked) "如何继续" else "哪些游戏可以用？",16,Ink,bold=true)
                Txt(if (blocked) "确认 Shizuku 仍在运行，再试一次。若系统拒绝访问 uinput 或缺少按键和轴，这台设备可能不支持系统手柄。"
                    else "支持外接手柄的安卓游戏可以使用系统手柄。只支持触屏的游戏无法通过它模拟点击。",14,Muted)
                Txt("只想确认按键和震动，可直接去本机测试。支持 DSU 的模拟器可以直接接收按键和体感。",14,Muted)
                Link("本机测试  ›") { select(1) }
                Link("模拟器 DSU  ›") { select(DSU) }
            }
        }
    }
    if (LocalWide.current) Row(horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        progress(Modifier.weight(1f))
        help(Modifier.weight(1f))
    } else { progress(Modifier.fillMaxWidth()); help(Modifier.fillMaxWidth()) }
    if (state.dsu && live.virtualEnabled) Txt("若模拟器出现重复按键，请只保留一种输入来源。",13,Pending)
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
        Txt("先在模拟器里找「DSU」或「Cemuhook」。如果只支持系统手柄，请改用「安卓游戏」。",14,Muted)
        Txt("开启后，本机其他应用也可以接收输入。DSU 不会创建安卓系统手柄。",13,Muted)
        if (o.dsu && live.running) Txt(live.dsu,13,Muted)
        Action(if (o.dsu) "关闭 DSU" else "开启 DSU",primary=!o.dsu) { Panel.change(ctx,o.copy(dsu=!o.dsu)) }
        if (o.dsu && !live.running) Action("连接手柄",primary=true,click=connect)
        if (o.dsu && !state.input) Txt(if (live.running) live.info else "点击连接后，长按手柄顶部 SYNC 键。",13,Muted)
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
