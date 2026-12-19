package io.github.ns2pro.android

import android.content.Intent
import androidx.compose.foundation.border
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.draw.clip
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.ns2pro.protocol.*
import io.github.ns2pro.protocol.Target

@Composable private fun SwitchRow(title: String, value: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp)
        .semantics { stateDescription = if (value) "开" else "关" }
        .clickable(enabled=enabled,role=Role.Switch) { change(!value) },verticalAlignment=Alignment.CenterVertically) {
        Txt(title,15,if (enabled) Ink else Muted,bold=true,modifier=Modifier.weight(1f))
        Box(Modifier.size(48.dp,28.dp).background(if (value) Red else Color(0xffb6bac3),CircleShape).padding(4.dp),
            contentAlignment=if (value) Alignment.CenterEnd else Alignment.CenterStart) {
            Box(Modifier.size(20.dp).background(Color.White,CircleShape))
        }
    }
}

@Composable private fun Adjust(value: Int, limit: Int, step: Int, change: (Int) -> Unit) {
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        Action("−",Modifier.width(52.dp),enabled=value>0) { change((value-step).coerceAtLeast(0)) }
        Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(5.dp)) {
            Txt("$value%",18,Ink,bold=true)
            Box(Modifier.fillMaxWidth().height(5.dp).background(Mist,CircleShape)) {
                Box(Modifier.fillMaxWidth(value.toFloat()/limit).height(5.dp).background(Red,CircleShape))
            }
        }
        Action("+",Modifier.width(52.dp),enabled=value<limit) { change((value+step).coerceAtMost(limit)) }
    }
}


private fun Target.longName() = when(this) {
    Target.NONE -> "不绑定"
    Target.ZL -> "ZL · 左扳机"
    Target.ZR -> "ZR · 右扳机"
    Target.L -> "L · 左肩键"
    Target.R -> "R · 右肩键"
    Target.LS -> "LS · 左摇杆按下"
    Target.RS -> "RS · 右摇杆按下"
    else -> label
}

@Composable private fun Paddle(slot: String, live: Live, m: Mapping,
                               modifier: Modifier, save: (Mapping)->Unit) {
    val left = slot == "GL"
    val key = if (left) m.gl else m.gr
    val down = (live.frame?.raw ?: 0) and specials.getValue(slot) != 0
    val recording = live.capture == slot
    var open by remember { mutableStateOf(false) }
    Column(modifier.background(Mist,RoundedCornerShape(12.dp)).padding(12.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Txt(slot,13,Color.White,Modifier.background(if (down) Red else Color(0xff41494e),Small)
                .padding(vertical=4.dp,horizontal=13.dp),bold=true)
            Txt(if (left) "  左背键" else "  右背键",14,Ink,Modifier.weight(1f),bold=true)
            Txt(when {
                recording -> "录入中"
                key == Target.NONE -> "仅检测"
                else -> "${key.label}  →  ${key.logical(m.layout).label}"
            },13,if (key == Target.NONE && !recording) Muted else AccentText,bold=true)
        }
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min=44.dp).clip(Small).background(Color.White).border(1.dp,Line,Small)
                .clickable(enabled=live.capture == null) { open = true }.padding(horizontal=12.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Txt(key.longName(),14,Ink,Modifier.weight(1f))
                Txt("⌄",16,Muted)
            }
            Action(if (recording) "取消录入" else "按键录入",selected=recording,
                enabled=live.frame != null && (live.capture == null || recording)) {
                Panel.service?.capture(if (recording) null else slot)
            }
        }
    }
    if (open) Dialog(onDismissRequest={ open = false }) {
        PanelBox(Modifier.verticalScroll(rememberScrollState())) {
            Txt("选择 $slot 模拟的实体键",17,Ink,bold=true)
            for (row in Target.entries.drop(1).chunked(4)) Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                for (t in row) Action(t.label,Modifier.weight(1f),selected=key==t) {
                    save(if (left) m.copy(gl=t) else m.copy(gr=t))
                    open = false
                }
            }
            Action("不绑定",Modifier.fillMaxWidth(),selected=key==Target.NONE) {
                save(if (left) m.copy(gl=Target.NONE) else m.copy(gr=Target.NONE))
                open = false
            }
        }
    }
}

@Composable private fun Diamond(layout: Layout, caption: String) {
    Column(horizontalAlignment=Alignment.CenterHorizontally) {
        Box(Modifier.size(94.dp)) {
            for ((key,align) in listOf(Target.X to Alignment.TopCenter, Target.Y to Alignment.CenterStart,
                Target.A to Alignment.CenterEnd, Target.B to Alignment.BottomCenter)) {
                Box(Modifier.align(align).size(29.dp).background(Color(0xfffce4e6),CircleShape),
                    contentAlignment=Alignment.Center) { Txt(key.logical(layout).label,13,AccentText,bold=true) }
            }
        }
        Spacer(Modifier.height(6.dp))
        Txt(caption,12,Muted)
    }
}

@Composable private fun LayoutOption(m: Mapping,layout: Layout,modifier: Modifier,save: (Mapping)->Unit) {
    val selected = layout == m.layout
    Column(modifier.clip(Round).background(if (selected) Pale else Color.White)
        .border(1.dp,if (selected) Red else Line,Round).clickable { save(m.copy(layout=layout)) }.padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(9.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(20.dp).border(if (selected) 4.dp else 1.dp,if (selected) Red else Muted,CircleShape))
            Spacer(Modifier.width(8.dp))
            Txt(if (layout == Layout.LABELS) "按字母" else "按位置",17,Ink,bold=true)
        }
        Txt("手柄 A → 游戏 ${Target.A.logical(layout).label}",13,AccentText,bold=true)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically) {
            Diamond(Layout.LABELS,"手柄")
            Txt("→",20,Muted)
            Diamond(layout,"游戏输出")
        }
    }
}

@Composable fun Mappings(live: Live, options: Options) {
    val ctx = LocalContext.current
    val m = options.mapping
    fun save(next: Mapping) = Panel.change(ctx,options.copy(mapping=next))
    DisposableEffect(Unit) { onDispose { Panel.service?.capture(null) } }
    if (options.grip == Grip.PAIR) Card("Joy-Con 2 · 左右合并") {
        Txt("两只手柄共用一套布局。内侧 SL 输出 L，SR 输出 R。",14,Ink)
        Txt("切回 Pro 手柄后可继续使用原来的 GL / GR 背键设置。",13,Muted)
    } else PanelBox {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Txt("背键映射",17,Ink,Modifier.weight(1f),bold=true)
            Action("清空背键",enabled=(m.gl != Target.NONE || m.gr != Target.NONE) && live.capture == null) {
                save(m.copy(gl=Target.NONE,gr=Target.NONE))
            }
        }
        if (LocalWide.current) Row(horizontalArrangement=Arrangement.spacedBy(14.dp)) {
            Paddle("GL",live,m,Modifier.weight(1f),::save)
            Paddle("GR",live,m,Modifier.weight(1f),::save)
        } else {
            Paddle("GL",live,m,Modifier.fillMaxWidth(),::save)
            Paddle("GR",live,m,Modifier.fillMaxWidth(),::save)
        }
        Txt(if (live.capture == null) "按下 GL 或 GR 查看高亮。背键跟随 ABXY 布局，两个背键可以绑定同一个键。"
            else "先松开所有按键，再单独按下并松开要绑定的实体键。录入期间暂停游戏输出。",
            13,if (live.capture == null) Muted else AccentText)
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Txt("ABXY 布局",18,Ink,Modifier.weight(1f),bold=true)
        Txt("手柄 A → 游戏 ${Target.A.logical(m.layout).label}",13,Muted)
    }
    if (LocalWide.current) Row(horizontalArrangement=Arrangement.spacedBy(16.dp)) {
        for (layout in Layout.entries) LayoutOption(m,layout,Modifier.weight(1f),::save)
    } else for (layout in Layout.entries) LayoutOption(m,layout,Modifier.fillMaxWidth(),::save)
    Card("双摇杆死区") {
        Adjust(m.deadzone,30,1) { save(m.copy(deadzone=it)) }
        Txt("默认 6%，可调范围 0–30%。提高死区可减少静置漂移。",13,Muted)
    }
    Comparison(live)
    if (options.grip == Grip.PAIR) Action("恢复默认布局和死区",Modifier.fillMaxWidth()) {
        save(Mapping(gl=m.gl,gr=m.gr))
    } else Action("恢复默认布局、背键和死区",Modifier.fillMaxWidth(),enabled=live.capture==null) { save(Mapping()) }
}

@Composable fun SettingsPage(live: Live, o: Options, state: OutputState, select: (Int)->Unit, pair: ()->Unit) {
    val ctx = LocalContext.current
    fun save(next: Options) = Panel.change(ctx,next)
    val left: @Composable ColumnScope.() -> Unit = {
        Card("蓝牙与体感") {
            SwitchRow("意外断开后重新搜索",o.retry) { save(o.copy(retry=it)) }
            Txt(if (o.grip == Grip.PAIR) "最多重试 3 次。请分别长按原来两只手柄的 SYNC 键。"
                else "最多重试 3 次。请长按同一只手柄的 SYNC 键。",13,Muted)
            SwitchRow(if (o.grip == Grip.PAIR) "启用右手柄六轴" else "启用六轴",o.motion,!live.running) { save(o.copy(motion=it)) }
            Txt(if (live.running) "请先断开连接再更改六轴设置。" else "如需陀螺仪和加速度，请在连接前开启。",13,Muted)
            Txt("震动强度",15,Ink,bold=true)
            Adjust(o.strength,100,5) { save(o.copy(strength=it)) }
        }
        Card("模拟器 DSU") {
            Txt(DSU_DESCRIPTION,14,Muted)
            SwitchRow("向本机模拟器输出",o.dsu) { save(o.copy(dsu=it)) }
            Txt(if (o.dsu && !live.running) "等待连接" else live.dsu,14,Ink,bold=true)
            Link("查看地址和连接步骤  ›") { select(DSU) }
        }
    }
    val right: @Composable ColumnScope.() -> Unit = {
        Card("安卓游戏") {
            Txt(gameLabel(live,state),15,if (state.game == GameStep.READY) Green else Ink,bold=true)
            Txt(SHIZUKU_DESCRIPTION,14,Muted)
            Action(if (live.virtualEnabled) "管理游戏手柄" else "继续设置安卓游戏",Modifier.fillMaxWidth(),primary=true) { select(GAME) }
            if (live.ready) SystemEcho(live)
            if (state.access != Access.MISSING) {
                val setup by LocalShizuku.state.collectAsState()
                val paired = LocalShizuku.paired(ctx)
                var expanded by rememberSaveable { mutableStateOf(false) }
                Rule()
                Link(if (expanded) "收起无线配对  ⌃" else if (paired) "无线配对 · 已配对  ›" else "无线配对  ›") {
                    expanded = !expanded
                }
                if (expanded || setup.busy) {
                    Txt(if (paired) "已保存本机配对。服务启动后可以关闭无线调试。系统忘记此设备后才需要重新配对。"
                        else "可提前配对，方便重启后用连接器启动 Shizuku。配对会授予连接器本机调试权限。",13,Muted)
                    if (setup.message.isNotEmpty()) Txt(setup.message,13,if (setup.busy) Ink else AccentText)
                    if (!setup.busy) Txt("在开发者选项里打开无线调试，点「使用配对码配对设备」。保持弹窗打开，下拉通知栏，在 NS2ProCon 通知中输入配对码。",13,Ink)
                    Action(if (setup.busy) "取消配对" else if (paired) "重新配对"
                        else if (setup.message.isNotEmpty()) "重发配对通知" else "发送配对通知",Modifier.fillMaxWidth()) {
                        if (setup.busy) LocalShizuku.cancel() else pair()
                    }
                }
            }
        }
        Card("连接诊断") {
            PairRow("MTU",live.mtu?.toString() ?: "—")
            PairRow("按键报告",live.channels(o.grip))
            PairRow("摇杆校准",live.sticks)
            PairRow("有效报告",live.count.toString())
            PairRow("已丢弃",live.dropped.toString())
            PairRow("最大间隔",if (live.count < 2) "—" else "${live.gap} ms")
            PairRow("震动",live.haptic)
            Txt("最近事件",14,Ink,bold=true)
            Txt(live.logs.joinToString("\n").ifEmpty { "等待连接" },13,Muted,
                modifier=Modifier.fillMaxWidth().background(Mist,RoundedCornerShape(10.dp)).padding(12.dp))
            Action("系统蓝牙设置",Modifier.fillMaxWidth()) {
                runCatching { ctx.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            }
        }
    }
    if (LocalWide.current) Row(horizontalArrangement=Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(14.dp),content=left)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(14.dp),content=right)
    } else Column(verticalArrangement=Arrangement.spacedBy(14.dp)) { left(); right() }
    Txt("NS2ProCon Android $APP_VERSION\n© 2026 ErenYaeger999 and NS2ProCon contributors · MIT",12,Muted)
}
