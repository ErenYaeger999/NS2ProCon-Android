package io.github.ns2pro.android

import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.ns2pro.protocol.*

@Composable private fun GameProgress(state: OutputState) {
    val step = state.game
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        listOf("连手柄","设好 Shizuku","进游戏").forEachIndexed { i, label ->
            val done = when (i) {
                0 -> state.input && state.running
                1 -> state.access == Access.GRANTED
                else -> step == GameStep.READY
            }
            val active = step.stage == i+1
            val color = if (done) Green else if (active) AccentText else Muted
            if (i > 0) Box(Modifier.weight(1f).padding(horizontal=6.dp).height(1.dp).background(Line))
            Row(Modifier.semantics(mergeDescendants=true) {
                stateDescription = if (done) "已完成" else if (active) "当前步骤" else "待完成"
            },verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.size(22.dp).background(if (done) Success else if (active) Pale else Mist,CircleShape),
                    contentAlignment=Alignment.Center) {
                    Txt(if (done) "✓" else (i+1).toString(),12,color,bold=true)
                }
                Spacer(Modifier.width(4.dp))
                Txt(label,12,color,bold=active)
            }
        }
    }
}

@Composable fun GameFlow(live: Live, o: Options, state: OutputState, access: Boolean, connect: () -> Unit,
                         virtual: (GameStep) -> Unit, select: (Int)->Unit, refresh: ()->Unit,guide: ()->Unit) {
    val ctx = LocalContext.current
    val wide = LocalWide.current
    val step = state.game
    val ready = step == GameStep.READY
    val setup by LocalShizuku.state.collectAsState()
    val paired = LocalShizuku.paired(ctx)
    val busy = step == GameStep.START && setup.busy
    val blocked = step == GameStep.ENABLE && live.virtual != "未开启"
    val linking = step == GameStep.CONNECT || step == GameStep.WAIT_INPUT
    val title = when {
        step == GameStep.CONNECT -> "先连接你的手柄"
        step == GameStep.START && setup.waiting -> "在通知里输入配对码"
        step == GameStep.START && !paired && !busy -> "首次配对，自动启动 Shizuku"
        ready -> "可以进入游戏了"
        else -> gameLabel(live,state)
    }
    val description = when (step) {
        GameStep.CONNECT -> if (o.grip == Grip.PRO)
            "拔掉 USB 线，长按充电口旁的 SYNC 小圆键。灯光滚动后点「连接手柄」。"
            else "分别长按两侧 SL 和 SR 之间的 SYNC 键。两边都滚灯后点「连接手柄」，合并为一名玩家。"
        GameStep.WAIT_INPUT -> live.info
        GameStep.RESUME -> "录入背键期间会暂停游戏输入。完成或取消录入后再继续。"
        GameStep.INSTALL -> "手柄已连上。让安卓游戏收到按键，还需要 Shizuku。安装包已备好，无需自己下载。"
        GameStep.START -> when {
            busy -> setup.message
            paired -> "这台设备已经配对。打开无线调试后，连接器会在本机启动 Shizuku。"
            else -> "只需配对一次。连接器会获得本机调试权限，用来启动 Shizuku。配对码只在本机使用。"
        }
        GameStep.AUTHORIZE -> "Shizuku 正在运行。请在弹窗中允许 NS2ProCon 使用它，授权后会自动启用这次连接的游戏手柄。"
        GameStep.MANAGE -> "在 Shizuku 的应用管理中，为 NS2ProCon 打开授权。返回后会自动检查。"
        GameStep.ENABLE -> if (blocked) live.virtual
            else "手柄已连接，Shizuku 已授权。启用后，支持外接手柄的游戏就能收到按键和摇杆输入。"
        GameStep.CHECK -> "正在确认 Android 已经识别手柄的按键和双摇杆。"
        GameStep.READY -> "保持连接器在后台运行。如需选择手柄，请在游戏里选 NS2ProCon Virtual Pad。"
    }

    val instructions: @Composable ColumnScope.()->Unit = {
        Txt(title,if (wide) 21 else 18,if (ready) Green else Ink,
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },bold=true)
        if (step == GameStep.CONNECT) {
            Segments(listOf("Switch 2 Pro","Joy-Con 2 · 左右合并"),o.grip.ordinal) {
                Panel.change(ctx,o.copy(grip=Grip.entries[it]))
            }
        }
        Txt(description,14,if (blocked) AccentText else Ink)
        if (step == GameStep.CONNECT) {
            if (live.info.isNotEmpty() && !live.info.startsWith("已断开连接")) Txt(live.info,13,AccentText)
            if (!access) Txt(if (Build.VERSION.SDK_INT >= 31) "请允许「附近的设备」。首次无线配对还会用到通知。"
                else "请允许定位权限并打开系统定位，以便搜索手柄。",13,Muted)
        }
        if (step == GameStep.INSTALL) {
            Txt("按系统提示允许来自 NS2ProCon 的安装，点「安装」。完成后回到这里。",13,Muted)
        }
        if (step == GameStep.START && !busy) {
            if (!paired) Column(Modifier.fillMaxWidth().background(Mist,Small).padding(12.dp),
                verticalArrangement=Arrangement.spacedBy(5.dp)) {
                Txt("1   连上 Wi-Fi，点下方按钮，在开发者选项里打开「无线调试」。",13,Ink)
                Txt("2   点「使用配对码配对设备」，保持弹窗打开。",13,Ink)
                Txt("3   下拉通知栏，在 NS2ProCon 通知中输入 6 位配对码。",13,Ink)
            }
            if (setup.message.isNotBlank()) Txt(setup.message,13,AccentText)
        }
        if (blocked && live.virtual.contains("Shizuku")) Link("打开 Shizuku  ›") {
            runCatching { ctx.openManager() }
        }
        val button = when (step) {
            GameStep.CONNECT -> "连接手柄"
            GameStep.WAIT_INPUT -> if (live.connected) "断开连接" else "停止搜索"
            GameStep.RESUME -> "返回按键映射"
            GameStep.INSTALL -> "安装 Shizuku"
            GameStep.START -> when {
                busy -> "取消"
                paired -> "启动 Shizuku"
                setup.message.isNotEmpty() -> "重发配对通知"
                else -> "配对并启动"
            }
            GameStep.AUTHORIZE -> "授权并启用"
            GameStep.MANAGE -> "打开应用管理"
            GameStep.ENABLE -> if (blocked) "重试启用" else "启用游戏手柄"
            GameStep.CHECK -> "取消检测"
            GameStep.READY -> "关闭游戏手柄"
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
            Action(button,if (wide) Modifier.widthIn(min=145.dp) else Modifier.weight(1f),
                primary=!busy && !ready && step != GameStep.WAIT_INPUT && step != GameStep.CHECK) {
                when {
                    busy -> LocalShizuku.cancel()
                    linking -> connect()
                    step == GameStep.RESUME -> select(2)
                    else -> virtual(step)
                }
            }
            if (linking) Link("SYNC 在哪？",guide)
            else if (live.running) Action("断开连接",click=connect)
        }
        if (step == GameStep.CONNECT && !access) Link("管理蓝牙权限") {
            runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                "package:${ctx.packageName}".toUri())) }
        }
        if (step == GameStep.START && setup.needsSettings && !busy) Link("打开无线调试设置  ›") {
            runCatching { ctx.openWirelessSettings() }
        }
        if (state.input) Txt("${o.grip.title} · ${live.channels(o.grip)} · MTU ${live.mtu}",12,Muted)
    }

    PanelBox(pad=if (wide) 18 else 14,gap=12) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Icon(0,Ink)
            Spacer(Modifier.width(8.dp))
            Txt("安卓游戏",16,Ink,Modifier.weight(1f),bold=true)
            if (step.stage == 2) Link("重新检测",refresh)
            else Txt(if (ready) "✓  已就绪" else "第 ${step.stage} / 3 步",12,if (ready) Green else Muted,bold=true)
        }
        GameProgress(state)
        Rule()
        if (wide) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(10.dp),content=instructions)
            ControllerFace(o.grip,live.frame,Modifier.fillMaxWidth(.32f).height(214.dp))
        } else {
            if (linking || ready) ControllerFace(o.grip,live.frame,Modifier.fillMaxWidth().height(145.dp))
            instructions()
        }
        if (step.stage == 2) SetupHelp(step,paired)
    }
    if (ready) PanelBox { SystemEcho(live) }
    if (state.dsu && live.virtualEnabled) Txt("若模拟器收到重复按键，请只启用一种输入来源。",13,Pending)
}

@Composable private fun SetupHelp(step: GameStep,paired: Boolean) {
    val ctx = LocalContext.current
    var expanded by rememberSaveable(step) { mutableStateOf(false) }
    Rule()
    Link(if (expanded) "收起帮助  ⌃" else "用电脑一键准备，或查看其他方式  ›") { expanded = !expanded }
    if (!expanded) return
    Txt("已用 USB 连接电脑？",15,Ink,bold=true)
    Txt("开启 USB 调试并允许这台电脑。在 Windows 上运行随附的「安卓手柄助手」，它会安装并启动 Shizuku，无需无线配对。",13,Muted)
    if (step == GameStep.START) {
        Txt("找不到无线调试？",15,Ink,bold=true)
        Txt("先在系统设置的「关于本机」中连续点按版本号，直到提示已启用开发者选项。打开开发者选项，开启无线调试。设备重启后可能需要再次启动服务。",13,Muted)
        Link("查看官方启动教程  ›") { ctx.openGuideLink(MANUAL) }
        if (paired) Link("重新配对") { LocalShizuku.resetPairing(ctx) }
    }
    if (step == GameStep.INSTALL) Link("改用 Shizuku 官方下载页  ›") { ctx.openGuideLink(DOWNLOAD) }
    else Link("打开 Shizuku 管理器  ›") {
        runCatching { ctx.openManager() }.onFailure { Toast.makeText(ctx,"请从桌面打开 Shizuku",Toast.LENGTH_SHORT).show() }
    }
}
