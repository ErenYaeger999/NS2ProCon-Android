package io.github.ns2pro.android

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import io.github.ns2pro.protocol.GameStep
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.window.Dialog
import io.github.ns2pro.protocol.Access
import io.github.ns2pro.protocol.Layout
import io.github.ns2pro.protocol.Source
import io.github.ns2pro.protocol.Grip
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {
    private var hint by mutableStateOf("")
    private var access by mutableStateOf(false)
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = hasRadioAccess()
        if (access && !Panel.live.value.running) connect() else if (!access) hint = "请在应用权限中允许" + if (Build.VERSION.SDK_INT >= 31) "附近的设备" else "定位"
    }
    private var shizuku by mutableStateOf(Access.MISSING)
    private fun refreshAccess() {
        shizuku = gameAccess(this)
    }
    private val received = Shizuku.OnBinderReceivedListener { runOnUiThread { refreshAccess() } }
    private val lost = Shizuku.OnBinderDeadListener { runOnUiThread { refreshAccess() } }
    private val gameSetup = GameSetup(this,::refreshAccess) { hint = it }
    private val grant = Shizuku.OnRequestPermissionResultListener { code, result ->
        if (code == 12) runOnUiThread { gameSetup.onGrant(result) }
    }
    private val enableBluetooth = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK && !Panel.live.value.running) connect()
        else if (it.resultCode != RESULT_OK) hint = "请打开蓝牙，再点「连接手柄」。"
    }
    @android.annotation.SuppressLint("MissingPermission")
    private fun connect() {
        hint = ""
        if (Panel.live.value.running) {
            Panel.service?.disconnect()
            return
        }
        if (!hasRadioAccess()) {
            val extra = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()
            permissions.launch(requiredPermissions() + extra)
            return
        }
        try {
            val adapter = getSystemService(BluetoothManager::class.java)?.adapter
            if (adapter != null && !adapter.isEnabled) {
                enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                return
            }
            startForegroundService(Intent(this,ControllerService::class.java))
        }
        catch (_: RuntimeException) { hint = "启动失败，请在前台重试并检查蓝牙权限" }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent) =
        SystemProbe.key(event) || super.onKeyDown(keyCode,event)
    override fun onKeyUp(keyCode: Int, event: KeyEvent) =
        SystemProbe.key(event) || super.onKeyUp(keyCode,event)
    override fun dispatchGenericMotionEvent(event: MotionEvent) =
        SystemProbe.motion(event) || super.dispatchGenericMotionEvent(event)

    override fun onResume() {
        super.onResume()
        refreshAccess()
        access = hasRadioAccess()
        if (access && hint.startsWith("请在应用权限")) hint = ""
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Panel.load(this)
        Shizuku.addRequestPermissionResultListener(grant)
        Shizuku.addBinderReceivedListenerSticky(received)
        Shizuku.addBinderDeadListener(lost)
        enableEdgeToEdge()
        setContent {
            val live by Panel.live.collectAsState()
            val options by Panel.options.collectAsState()
            ControllerApp(live,options,access,hint,::connect,gameSetup::perform,shizuku,
                pair=gameSetup::pairNow,refresh={ hint = ""; refreshAccess() }) { hint = "" }
        }
    }
    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(grant)
        Shizuku.removeBinderReceivedListener(received)
        Shizuku.removeBinderDeadListener(lost)
        super.onDestroy()
    }
}


val Ink = Color(0xff292929)
val Muted = Color(0xff707070)
val Red = Color(0xffe60012)
val AccentText = Color(0xffc60010)
val Pale = Color(0xfffff1f2)
val Line = Color(0xffe5e5e5)
val Mist = Color(0xfff7f7f7)
val Green = Color(0xff007044)
val Round = RoundedCornerShape(16.dp)
val Small = RoundedCornerShape(6.dp)
private val tabs = listOf("连接总览","手柄测试","按键映射","设置与诊断")
val LocalWide = staticCompositionLocalOf { false }
const val APP_VERSION = "0.4.0"

@Composable fun Txt(text: String, size: Int, color: Color, modifier: Modifier = Modifier,
                    bold: Boolean = false, center: Boolean = false) {
    BasicText(text,modifier,style=TextStyle(color=color,fontSize=size.sp,lineHeight=(size*1.36).sp,
        fontWeight=if (bold) FontWeight.SemiBold else FontWeight.Normal,
        textAlign=if (center) TextAlign.Center else TextAlign.Start))
}

@Composable fun Action(label: String, modifier: Modifier = Modifier, primary: Boolean = false,
                       enabled: Boolean = true, selected: Boolean = false, click: () -> Unit) {
    val bg = when { !enabled -> Mist; primary -> Red; selected -> Pale; else -> Color.White }
    val fg = when { !enabled -> Color(0xff939393); primary -> Color.White; selected -> AccentText; else -> Ink }
    Box(modifier.heightIn(min=44.dp).clip(Small).background(bg)
        .border(1.dp,if (primary || selected) bg else Line,Small)
        .clickable(enabled=enabled,role=Role.Button,onClick=click).padding(horizontal=12.dp,vertical=8.dp),
        contentAlignment=Alignment.Center) { Txt(label,14,fg,center=true) }
}

@Composable fun Link(label: String, click: () -> Unit) {
    Box(Modifier.heightIn(min=42.dp).clip(Small).clickable(onClick=click).padding(horizontal=5.dp),
        contentAlignment=Alignment.Center) { Txt(label,14,AccentText) }
}
@Composable fun PanelBox(modifier: Modifier = Modifier, pad: Int = 16, gap: Int = 10, inner: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().background(Color.White,Round).border(1.dp,Line,Round).padding(pad.dp),
        verticalArrangement=Arrangement.spacedBy(gap.dp),content=inner)
}
@Composable fun Card(title: String,inner: @Composable ColumnScope.() -> Unit) {
    PanelBox {
        Txt(title,17,Ink,bold=true)
        inner()
    }
}
@Composable fun Rule() = Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xffefefef)))
@Composable fun PairRow(title: String, value: String) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Txt(title,14,Muted,Modifier.weight(1f))
        Txt(value,14,Ink,Modifier.widthIn(max=195.dp),bold=true)
    }
}
@Composable fun Segments(values: List<String>, index: Int, change: (Int)->Unit) {
    Row(Modifier.background(Color.White,RoundedCornerShape(12.dp))
        .border(1.dp,Line,RoundedCornerShape(12.dp)).padding(4.dp)) {
        values.forEachIndexed { i,title ->
            Box(Modifier.heightIn(min=38.dp).clip(RoundedCornerShape(8.dp))
                .background(if (i == index) Pale else Color.Transparent).clickable(role=Role.Tab) { change(i) }
                .padding(horizontal=if (LocalWide.current) 16.dp else 11.dp,vertical=6.dp),
                contentAlignment=Alignment.Center) {
                Txt(title,13,if (index == i) AccentText else Muted,bold=true)
            }
        }
    }
}

@Composable fun Icon(index: Int, color: Color) {
    Canvas(Modifier.size(20.dp)) {
        val u = size.width/24
        fun pt(x: Int,y: Int) = Offset(x*u,y*u)
        fun line(a: Int,b: Int,c: Int,d: Int) = drawLine(color,pt(a,b),pt(c,d),1.55f*u,StrokeCap.Round)
        when (index) {
            4 -> {
                for (r in listOf(4f,8f,12f)) drawArc(color,211f,118f,false,Offset((12-r)*u,(19-r)*u),
                    androidx.compose.ui.geometry.Size(2*r*u,2*r*u),style=Stroke(1.6f*u,cap=StrokeCap.Round))
                drawCircle(color,1.5f*u,pt(12,19))
            }
            0 -> {
                val path = Path().apply {
                    moveTo(7*u,5*u); lineTo(17*u,5*u)
                    cubicTo(21*u,5*u,22*u,14*u,22*u,17*u)
                    cubicTo(22*u,22*u,17*u,18*u,16*u,16*u)
                    lineTo(8*u,16*u)
                    cubicTo(7*u,18*u,2*u,22*u,2*u,17*u)
                    cubicTo(2*u,14*u,3*u,5*u,7*u,5*u)
                }
                drawPath(path,color,style=Stroke(1.6f*u))
                line(6,11,10,11); line(8,9,8,13)
                drawCircle(color,1.2f*u,pt(15,12)); drawCircle(color,1.2f*u,pt(18,9))
            }
            1 -> {
                drawCircle(color,9*u,style=Stroke(1.8f*u))
                drawCircle(color,3*u)
                line(12,1,12,6); line(12,18,12,23); line(1,12,6,12); line(18,12,23,12)
            }
            2 -> {
                line(3,7,20,7); line(16,3,20,7); line(16,11,20,7)
                line(4,17,21,17); line(8,13,4,17); line(8,21,4,17)
            }
            else -> for (i in 0..2) {
                val y = 5+i*7
                val x = if (i == 1) 8 else 16
                line(3,y,x-3,y); line(x+3,y,21,y)
                drawCircle(color,2.4f*u,pt(x,y),style=Stroke(1.8f*u))
            }
        }
    }
}


@Composable private fun Navigation(tab: Int, full: Boolean, select: (Int)->Unit, help: ()->Unit) {
    Column(Modifier.width(if (full) 194.dp else 76.dp).fillMaxHeight().background(Mist)
        .padding(horizontal=if (full) 12.dp else 6.dp,vertical=20.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal=8.dp),horizontalAlignment=if (full) Alignment.Start else Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.brand),null,Modifier.size(44.dp))
            if (full) {
                Spacer(Modifier.height(9.dp))
                Txt("NS2Pro 手柄连接器",17,Ink,bold=true)
                Spacer(Modifier.height(5.dp))
                Txt("一只手柄，自在切换",12,Muted)
            }
        }
        Spacer(Modifier.height(24.dp))
        tabs.forEachIndexed { i,title ->
            val selected = i == tab
            Box(Modifier.fillMaxWidth().height(if (full) 46.dp else 64.dp).clip(Small)
                .background(if (selected) Color(0xffececec) else Color.Transparent)
                .clickable(role=Role.Tab) { select(i) },contentAlignment=Alignment.CenterStart) {
                if (selected) Box(Modifier.width(3.dp).height(20.dp).background(Red,Small))
                if (full) Row(Modifier.padding(start=11.dp),verticalAlignment=Alignment.CenterVertically) {
                    Icon(listOf(4,0,2,3)[i],Ink)
                    Spacer(Modifier.width(15.dp))
                    Txt(title,15,Ink)
                } else Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally) {
                    Icon(listOf(4,0,2,3)[i],Ink)
                    Txt(listOf("连接","测试","映射","设置")[i],12,Ink)
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        Spacer(Modifier.weight(1f))
        Box(Modifier.fillMaxWidth().padding(horizontal=8.dp).height(1.dp).background(Line))
        Row(Modifier.fillMaxWidth().height(52.dp).clip(Small).clickable(onClick=help),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=if (full) Arrangement.Start else Arrangement.Center) {
            Txt("?",18,Ink,Modifier.padding(horizontal=16.dp))
            if (full) Txt("连接指南",14,Ink)
        }
        if (full) Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),horizontalArrangement=Arrangement.SpaceBetween) {
            Txt("Android",12,Muted)
            Txt("v$APP_VERSION",12,Muted)
        }
    }
}

@Composable internal fun ControllerApp(live: Live,options: Options,access: Boolean,hint: String,
                                      connect: ()->Unit, virtual: (GameStep)->Unit, shizuku: Access = Access.MISSING,
                                      pair: ()->Unit = {}, refresh: ()->Unit = {}, dismiss: ()->Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var guide by rememberSaveable { mutableStateOf(false) }
    var startWithMotion by rememberSaveable { mutableStateOf(false) }
    var origin by rememberSaveable { mutableIntStateOf(0) }
    val subpage = tab == GAME || tab == DSU
    val selectedTab = if (subpage) origin else tab
    val state = live.outputState(shizuku,options)
    val select: (Int)->Unit = {
        if (!subpage && (it == GAME || it == DSU)) origin = tab
        startWithMotion = it == 4
        tab = if (startWithMotion) 1 else it
        dismiss()
    }
    BackHandler(tab != 0) { select(if (subpage) origin else 0) }
    BoxWithConstraints(Modifier.fillMaxSize().onPreviewKeyEvent { SystemProbe.key(it.nativeKeyEvent) }
        .background(Mist).safeDrawingPadding()) {
        val rail = maxWidth >= 650.dp && maxHeight >= 470.dp
        val full = maxWidth >= 920.dp && maxHeight >= 515.dp
        val wide = maxWidth >= (if (full) 920.dp else 755.dp)
        CompositionLocalProvider(LocalWide provides wide) {
            Row(Modifier.fillMaxSize()) {
                if (rail) Navigation(selectedTab,full,select) { guide = true }
                Column(Modifier.weight(1f).fillMaxHeight().background(Color(0xfffafafa))) {
                    key(tab) {
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                            .padding(horizontal=if (wide) 26.dp else 16.dp, vertical=16.dp),
                            verticalArrangement=Arrangement.spacedBy(14.dp)) {
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                if (subpage) {
                                    Link("‹  返回") { select(origin) }
                                    Spacer(Modifier.width(10.dp))
                                } else if (!rail) {
                                    Image(painterResource(R.drawable.brand),null,Modifier.size(32.dp))
                                    Spacer(Modifier.width(9.dp))
                                }
                                Txt(when (tab) { GAME -> "安卓游戏"; DSU -> "模拟器 DSU"; else -> tabs[tab] },if (wide) 27 else 21,Ink,Modifier.weight(1f),bold=!wide)
                                if (!subpage) OutputBadge(live,state,select)
                            }
                            if (hint.isNotEmpty()) Row(Modifier.fillMaxWidth().background(Pale,Small).padding(10.dp),
                                verticalAlignment=Alignment.CenterVertically) {
                                Txt(hint,14,AccentText,Modifier.weight(1f))
                                Link("关闭",dismiss)
                            }
                            when (tab) {
                                0 -> Overview(live,options,access,connect,virtual,select,state,refresh) { guide = true }
                                1 -> Tester(live,options,connect,select,startWithMotion)
                                2 -> Mappings(live,options)
                                3 -> SettingsPage(live,options,state,select,pair)
                                GAME -> GameFlow(live,options,state,access,connect,virtual,select,refresh) { guide = true }
                                DSU -> EmulatorPage(live,options,state,connect,select)
                            }
                        }
                    }
                    if (!rail) Row(Modifier.fillMaxWidth().background(Color.White)) {
                        listOf("连接","测试","映射","设置").forEachIndexed { i,title ->
                            val tint = if (selectedTab == i) Red else Muted
                            Column(Modifier.weight(1f).clickable(role=Role.Tab) { select(i) }.padding(vertical=8.dp),
                                horizontalAlignment=Alignment.CenterHorizontally) {
                                Icon(listOf(4,0,2,3)[i],tint)
                                Txt(title,12,tint,bold=tab == i)
                            }
                        }
                    }
                }
            }
        }
    }
    if (guide) Dialog(onDismissRequest={ guide = false }) {
        PanelBox(Modifier.verticalScroll(rememberScrollState())) {
            Txt("连接指南",18,Ink,bold=true)
            Txt("1   打开系统蓝牙，在连接页选择「${options.grip.title}」。",14,Ink)
            Txt(if (options.grip == Grip.PAIR) "2   取下左右手柄，分别长按内侧 SL 和 SR 之间的小圆键 SYNC，直到两边指示灯循环闪烁。"
                else "2   拔下 USB 线，长按顶部充电口旁的小圆键 SYNC，直到指示灯循环闪烁。",14,Ink)
            Txt("3   点「连接手柄」，允许扫描和连接。",14,Ink)
            Txt("收到有效输入后，打开手柄测试查看按键。应用不会写入主机配对资料。",13,Muted)
            Rule()
            Txt("我该选哪种方式？",16,Ink,bold=true)
            Txt("本机测试只需蓝牙。玩安卓游戏时，首页会显示下一步。",14,Muted)
            Txt(SHIZUKU_DESCRIPTION,14,Ink)
            Action("继续设置安卓游戏",
                Modifier.fillMaxWidth(),primary=true) { guide = false; select(GAME) }
            Txt(DSU_DESCRIPTION,14,Ink)
            Action("连接模拟器",Modifier.fillMaxWidth()) { guide = false; select(DSU) }
            Link("关闭") { guide = false }
        }
    }
}

@Composable private fun Metric(title: String, value: String, modifier: Modifier, power: Int? = null) {
    PanelBox(modifier, if (LocalWide.current) 15 else 10,4) {
        Txt(title,12,Muted)
        Row(verticalAlignment=Alignment.CenterVertically) {
            if (power != null && LocalWide.current) {
                Box(Modifier.width(35.dp).height(21.dp).border(1.5.dp,Muted,RoundedCornerShape(4.dp)).padding(4.dp)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(power/100f).background(if (power<=20) Red else Green,Small))
                }
                Box(Modifier.width(3.dp).height(9.dp).background(Muted,Small))
                Spacer(Modifier.width(9.dp))
            }
            Txt(value,if (LocalWide.current) 22 else 16,Ink,bold=true)
        }
    }
}

@Composable private fun Overview(live: Live,o: Options,access: Boolean,connect: ()->Unit,virtual: (GameStep)->Unit,
                                 select: (Int)->Unit,state: io.github.ns2pro.protocol.OutputState,
                                 refresh: ()->Unit,guide: ()->Unit) {
    val ctx = LocalContext.current
    GameFlow(live,o,state,access,connect,virtual,select,refresh,guide)
    Destinations(state,select)
    if (live.connected) Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Metric(if (o.grip == Grip.PAIR) "合并更新率" else "回报率",if (live.frame == null) "—" else "${live.hz} Hz",Modifier.weight(1f))
        if (o.grip == Grip.PAIR) {
            val left = live.leftPower
            val right = live.rightPower
            Metric("左手柄电量",left?.let { "${it.percent}%" } ?: "—",Modifier.weight(1f),left?.percent)
            Metric(if (live.source == Source.FD2) "右侧上次电量" else "右手柄电量",
                right?.let { "${it.percent}%" } ?: "—",Modifier.weight(1f),right?.percent)
        } else {
            Metric("累计报告",live.count.toString(),Modifier.weight(1f))
            val p = live.power
            Metric(when { live.source == Source.FD2 -> "上次电量"; p?.charging == true -> "充电中"; p?.plugged == true -> "已接电源"; else -> "手柄电量" },
                p?.let { "${it.percent}%" } ?: "—",Modifier.weight(1f),p?.percent)
        }
    }
    PanelBox(pad=14,gap=6) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Txt("按键布局",15,Ink,bold=true)
                Txt(if (o.mapping.layout == Layout.LABELS) "手柄 A → 游戏 A" else "手柄 A → 游戏 B",12,Muted)
            }
            Segments(listOf("按字母","按位置"),o.mapping.layout.ordinal) {
                Panel.change(ctx,o.copy(mapping=o.mapping.copy(layout=Layout.entries[it])))
            }
        }
        Rule()
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Txt("六轴体感",15,Ink,bold=true)
                Txt(when { !o.motion -> "未开启"; !live.running -> "下次连接时启用"; else -> live.motionStatus },12,Muted)
            }
            Link(if (live.motion != null) "体感测试" else "体感设置") { select(if (live.motion != null) 4 else 3) }
        }
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Txt("无需在系统中手动配对，应用不会写入主机配对资料。",12,Muted,Modifier.weight(1f))
        Link("连接帮助",guide)
    }
}
