package io.github.ns2pro.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import io.github.ns2pro.protocol.*
import io.github.ns2pro.protocol.Target
import java.util.Locale
import kotlin.math.roundToInt

private val physical = Target.entries.drop(1).associate { it.label to it.raw } + specials
private fun names(frame: Frame?, mapped: Boolean): String {
    if (frame == null) return "—"
    return (if (mapped) Target.entries.filter { it.out and frame.output.keys != 0 }.map { it.label }
        else physical.filterValues { frame.raw and it != 0 }.keys).joinToString("  ").ifEmpty { "已松开" }
}

@Composable fun Comparison(live: Live) {
    Card("输入对照") {
        PairRow("实体按键",names(live.frame,false))
        PairRow("映射输出",names(live.frame,true))
        Txt("最近 1 秒新按下时的组合",13,Muted)
        Txt(if (live.recent == null) "—" else "${names(live.recent,false)}   →   ${names(live.recent,mapped=true)}",15,Red,bold=true)
    }
}

private fun Stick.label() = "${(x*100).roundToInt()}  /  ${(y*100).roundToInt()}"


@Composable private fun StickPlot(modifier: Modifier,label: String,raw: Stick?,mapped: Stick?,
                                  trail: List<Stick>,zone: Int) {
    PanelBox(modifier,pad=12,gap=5) {
        Txt(label,15,Ink,bold=true)
        Canvas(Modifier.align(Alignment.CenterHorizontally).widthIn(max=210.dp).fillMaxWidth().aspectRatio(1f).padding(10.dp)) {
            val r = size.minDimension*.5f
            fun point(s: Stick) = center + Offset(s.x.toFloat()*r,-s.y.toFloat()*r)
            drawCircle(Color(0xfffafafa))
            drawCircle(Color.LightGray,style=Stroke(1.dp.toPx()))
            drawLine(Line,Offset(0f,center.y),Offset(size.width,center.y),1.dp.toPx())
            drawLine(Line,Offset(center.x,0f),Offset(center.x,size.height),1.dp.toPx())
            drawCircle(Red.copy(alpha=.12f),r*zone/100)
            for (i in 1 until trail.size) drawLine(Red.copy(alpha=.41f),point(trail[i-1]),point(trail[i]),1.8.dp.toPx(),StrokeCap.Round)
            if (mapped != null) drawCircle(Ink,7.dp.toPx(),point(mapped),style=Stroke(1.6.dp.toPx()))
            if (raw != null) drawCircle(Red,4.4.dp.toPx(),point(raw))
        }
        Txt("原始  " + (raw?.label() ?: "—"),13,AccentText,Modifier.align(Alignment.CenterHorizontally))
        Txt("输出  " + (mapped?.label() ?: "—"),13,Ink,Modifier.align(Alignment.CenterHorizontally))
    }
}

@Composable private fun InputRow(title: String, value: String, physical: Boolean = false) {
    Row(Modifier.fillMaxWidth().heightIn(min=38.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Txt(title,13,Muted,Modifier.weight(1f))
        Txt(value,15,if (physical) AccentText else Ink,
            Modifier.widthIn(max=172.dp).background(if (physical) Pale else Mist,Small)
                .padding(horizontal=12.dp,vertical=6.dp),bold=true)
    }
}

@Composable private fun LiveReadout(live: Live,o: Options,modifier: Modifier,select: (Int)->Unit) {
    Column(modifier,verticalArrangement=Arrangement.spacedBy(12.dp)) {
        PanelBox(pad=16,gap=12) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Txt("实时输入",16,Ink,Modifier.weight(1f),bold=true)
                Txt(if (live.frame != null) "正在接收" else "等待输入",13,Muted)
            }
            Row {
                Column(Modifier.weight(1f)) {
                    Txt(if (o.grip == Grip.PAIR) "合并更新率" else "回报率",12,Muted)
                    Txt(if (live.frame == null) "—" else "${live.hz} Hz",21,Ink,bold=true)
                }
                Column(Modifier.weight(1f)) {
                    Txt("累计报告",12,Muted)
                    Txt(if (live.frame == null) "—" else live.count.toString(),21,Ink,bold=true)
                }
            }
        }
        PanelBox(pad=16,gap=15) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Txt("按键映射",16,Ink,Modifier.weight(1f),bold=true)
                Link(if (o.mapping.layout == Layout.LABELS) "按字母  ›" else "按位置  ›") { select(2) }
            }
            InputRow("手柄按键",names(live.frame,false),true)
            InputRow("逻辑按键",names(live.frame,true))
            InputRow("最近组合",names(live.recent,false))
            Rule()
            Txt("松开后保留最近记录 1 秒。",12,Muted)
        }
    }
}

@Composable private fun TestControls(live: Live, o: Options,select: (Int)->Unit) {
    var trail by rememberSaveable { mutableStateOf(true) }
    val controller: @Composable (Modifier)->Unit = { modifier ->
        PanelBox(modifier,pad=16,gap=6) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Txt(o.grip.title,if (LocalWide.current) 17 else 15,Ink,Modifier.weight(1f),bold=true)
                Box(Modifier.size(8.dp).background(Red,CircleShape))
                Txt("  按下时高亮",12,Muted)
            }
            ControllerFace(o.grip,live.frame,Modifier.fillMaxWidth().height(if (LocalWide.current) 340.dp else 288.dp))
        }
    }
    if (LocalWide.current) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(16.dp)) {
        controller(Modifier.weight(1.72f))
        LiveReadout(live,o,Modifier.weight(1f),select)
    } else {
        controller(Modifier.fillMaxWidth())
        LiveReadout(live,o,Modifier.fillMaxWidth(),select)
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Txt("摇杆与扳机",17,Ink,bold=true)
            Txt("● 原始输入    ○ 死区处理后",12,Muted)
        }
        Link(if (trail) "✓  显示轨迹" else "显示轨迹") { trail = !trail }
        Spacer(Modifier.width(5.dp))
        Action("清空轨迹") { Panel.service?.clearTrail() }
    }
    Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        StickPlot(Modifier.weight(1f),"左摇杆",live.frame?.left,live.frame?.output?.left,
            if (trail) live.trail.map { it.first } else emptyList(),o.mapping.deadzone)
        StickPlot(Modifier.weight(1f),"右摇杆",live.frame?.right,live.frame?.output?.right,
            if (trail) live.trail.map { it.second } else emptyList(),o.mapping.deadzone)
    }
    PanelBox {
        PairRow("左扳机 ZL",live.frame?.let { if (it.output.keys and 1024 != 0) "100%" else "0%" } ?: "—")
        PairRow("右扳机 ZR",live.frame?.let { if (it.output.keys and 2048 != 0) "100%" else "0%" } ?: "—")
    }
}

@Composable fun Tester(live: Live,o: Options,connect: ()->Unit,select: (Int)->Unit,startWithMotion: Boolean) {
    var page by rememberSaveable { mutableIntStateOf(if (startWithMotion) 2 else 0) }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
        Segments(listOf("按键与摇杆","震动","六轴"),page) { page = it }
        if (LocalWide.current) Action(if (live.connected) "断开连接" else if (live.running) "停止搜索" else "连接手柄",click=connect)
    }
    when(page) {
        0 -> TestControls(live,o,select)
        1 -> Haptics(live,o.strength)
        else -> Sensors(live,o.motion,o.grip == Grip.PAIR)
    }
}

@Composable private fun Haptics(live: Live,gain: Int) {
    PanelBox(pad=20,gap=14) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Txt("震动测试",17,Ink,Modifier.weight(1f),bold=true)
            Action("立即停止",enabled=live.canRumble) { Panel.service?.test(null) }
        }
        Txt("轻握手柄，选择一种效果。测试会自动停止，当前强度为 $gain%。",13,Muted)
        val patterns = listOf(Pattern.LOW,Pattern.HIGH,Pattern.LEFT,Pattern.RIGHT,Pattern.CLICK,Pattern.PULSES)
        for (row in patterns.chunked(if (LocalWide.current) 6 else 3)) Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            for (p in row) Action(p.label,Modifier.weight(1f),enabled=live.canRumble && gain > 0) { Panel.service?.test(p) }
        }
        Rule()
        Txt(if (gain == 0) "震动强度为零，请到设置调整。" else live.haptic,13,Muted)
    }
}

@Composable private fun Axis(name: String,reading: Double?) {
    Row(Modifier.fillMaxWidth().heightIn(min=32.dp),verticalAlignment=Alignment.CenterVertically) {
        Txt(name,14,Muted,Modifier.width(70.dp))
        Canvas(Modifier.weight(1f).height(32.dp)) {
            val margin = 5.dp.toPx()
            val span = (center.x - margin).coerceAtLeast(0f)
            drawLine(Line,Offset(margin,center.y),Offset(size.width-margin,center.y),4.dp.toPx())
            drawLine(Muted,Offset(center.x,center.y/2),Offset(center.x,1.5f*center.y),1.dp.toPx())
            if (reading != null) {
                val dot = center + Offset((reading/180).coerceIn(-1.0,1.0).toFloat()*span,0f)
                drawLine(Red,center,dot,4.dp.toPx())
                drawCircle(Red,margin,dot)
            }
        }
        Box(Modifier.width(92.dp),contentAlignment=Alignment.CenterEnd) {
            Txt(reading?.let { String.format(Locale.ROOT,"%.1f °/s",it) } ?: "—",13,Muted)
        }
    }
}

@Composable private fun Sensors(live: Live, enabled: Boolean, paired: Boolean) {
    val motion = live.motion
    PanelBox(pad=20,gap=12) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Txt(if (paired) "右手柄体感测试" else "体感测试",17,Ink,Modifier.weight(1f),bold=true)
            Action("校准体感",enabled=motion != null) { Panel.service?.calibrate() }
        }
        Txt("指示条显示转动速度，手柄静止时应接近零。",13,Muted)
        Column(Modifier.fillMaxWidth().background(Mist,RoundedCornerShape(10.dp)).padding(14.dp),
            verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Txt(when { !enabled -> "六轴未开启"; motion == null && !live.running -> "等待连接"; else -> live.motionStatus },
                14,Ink,bold=true)
            Txt(if (enabled) "将${if (paired) "右手柄" else "手柄"}平放在桌面，点击校准后静置约 2 秒。校准期间暂停震动，零点保存在本机。"
                else "请先断开手柄，在设置中开启六轴，再重新连接。",13,Muted)
        }
        Axis("俯仰",motion?.gyro?.x)
        Axis("左右转动",motion?.gyro?.y)
        Axis("侧倾",motion?.gyro?.z)
        Rule()
        Txt("加速度（g）",14,Ink,bold=true)
        Row(Modifier.fillMaxWidth()) {
            for ((i,value) in listOf(motion?.accel?.x,motion?.accel?.y,motion?.accel?.z).withIndex()) {
                val v = value?.let { String.format(Locale.ROOT,"%+.2f",it) } ?: "—"
                Txt("${"XYZ"[i]}   $v",14,Muted,Modifier.weight(1f))
            }
        }
    }
}
