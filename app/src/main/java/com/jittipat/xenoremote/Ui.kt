package com.jittipat.xenoremote

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

// ======================================================================
// พื้นฐาน
// ======================================================================

@Composable
fun T(
    text: String, modifier: Modifier = Modifier, size: TextUnit = 14.sp, color: Color = C.text,
    bold: Boolean = false, align: TextAlign = TextAlign.Start, glow: Boolean = false, mono: Boolean? = null,
) {
    BasicText(
        text, modifier,
        style = TextStyle(
            color = color, fontSize = size,
            fontFamily = if (mono ?: Theme.pal.mono) FontFamily.Monospace else FontFamily.Default,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, textAlign = align,
            shadow = if (glow && Theme.pal.glow) Shadow(color, Offset.Zero, 18f) else null,
        )
    )
}

fun themeShape(): Shape = RoundedCornerShape(Theme.pal.radius.dp)

fun Modifier.panel(color: Color? = null, fill: Color? = null): Modifier {
    val s = themeShape()
    val b = when {
        color == null -> C.border
        Theme.pal.glow -> color.copy(alpha = 0.6f)
        else -> color
    }
    return this.clip(s).background(fill ?: C.panel).border(1.dp, b, s)
}

@Composable
fun MatrixRain(modifier: Modifier, color: Color, glyphs: String) {
    val inf = rememberInfiniteTransition(label = "rain")
    val t by inf.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart),
        label = "t",
    )
    val paint = remember { Paint().apply { isAntiAlias = true; typeface = Typeface.MONOSPACE } }
    val r = (color.red * 255).toInt(); val g = (color.green * 255).toInt(); val b = (color.blue * 255).toInt()
    Canvas(modifier) {
        val colW = 20.dp.toPx()
        val lineH = 16.dp.toPx()
        paint.textSize = 13.dp.toPx()
        val cols = (size.width / colW).toInt() + 1
        val tail = 10
        drawIntoCanvas { c ->
            for (i in 0 until cols) {
                val speed = 1 + (i * 7) % 3
                val phase = ((i * 37) % 100) / 100f
                val head = ((t * speed + phase) % 1f) * (size.height + tail * lineH)
                for (k in 0 until tail) {
                    val y = head - k * lineH
                    if (y < 0f || y > size.height) continue
                    val idx = (i * 13 + k * 7 + (t * 60).toInt() / 3) % glyphs.length
                    paint.color = if (k == 0) android.graphics.Color.argb(150, 255, 235, 240)
                    else android.graphics.Color.argb(((1f - k / tail.toFloat()) * 70).toInt(), r, g, b)
                    c.nativeCanvas.drawText(glyphs[idx].toString(), i * colW, y, paint)
                }
            }
        }
    }
}

@Composable
fun Backdrop() {
    val p = Theme.pal
    Box(Modifier.fillMaxSize().background(p.bg)) {
        p.rain?.let {
            MatrixRain(Modifier.fillMaxSize(), it,
                if (Theme.current == ThemeId.RED) "01ERRX#!<>/\\%RED" else "01ABCDEF<>/{}[]#%&*+=:;XENO")
        }
        if (p.scan) {
            Canvas(Modifier.fillMaxSize()) {
                val step = 4.dp.toPx()
                var y = 0f
                while (y < size.height) {
                    drawLine(Color.Black.copy(alpha = 0.22f), Offset(0f, y), Offset(size.width, y), 1f)
                    y += step
                }
            }
        }
        if (Theme.current == ThemeId.RED) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Brush.radialGradient(
                    listOf(Color.Transparent, Color(0xAA2A0008)),
                    center = Offset(size.width / 2, size.height / 2), radius = size.maxDimension * 0.75f,
                ))
            }
        }
    }
}

@Composable
fun GlitchTitle(text: String, size: TextUnit) {
    if (Theme.current != ThemeId.RED) {
        T(text, size = size, color = C.green, bold = true, glow = true, mono = true)
        return
    }
    val inf = rememberInfiniteTransition(label = "g")
    val t by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "gt")
    val on = t > 0.84f && t < 0.95f
    val j = if (on) ((t * 1000).toInt() % 7 - 3).toFloat() else 0f
    Box {
        if (on) {
            T(text, Modifier.offset(x = j.dp), size, Color(0xAA00E5FF), bold = true, mono = true)
            T(text, Modifier.offset(x = (-j).dp, y = 1.dp), size, Color(0x99FFFFFF), bold = true, mono = true)
        }
        T(text, size = size, color = C.green, bold = true, glow = true, mono = true)
    }
}

@Composable
fun BootOverlay(onDone: () -> Unit) {
    val red = Theme.current == ThemeId.RED
    val lines = if (red) listOf(
        "> RED PROTOCOL v2.0",
        "> ARMING PAYLOAD MODULES ......... OK",
        "> OVERCLOCKING ALIEN CORE ........ OK",
        "> BYPASSING BORING REMOTES ....... OK",
        "> ULTIMATE MODE ENGAGED",
    ) else listOf(
        "> XENO//REMOTE BOOT",
        "> LOADING ALIEN DRIVERS .......... OK",
        "> SCANNING SIGNAL BANDS .......... OK",
        "> TERMINAL READY",
    )
    var shown by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        for (i in 1..lines.size) { delay(300); shown = i }
        delay(500)
        onDone()
    }
    Box(Modifier.fillMaxSize().background(C.bg).clickable { onDone() }.padding(24.dp), contentAlignment = Alignment.CenterStart) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Image(painterResource(R.drawable.ic_alien), null, Modifier.size(84.dp))
            GlitchTitle("XENO//REMOTE", 26.sp)
            Spacer(Modifier.height(8.dp))
            lines.take(shown).forEach { T(it, size = 13.sp, color = C.green, mono = true) }
            T("█", size = 13.sp, color = C.green, mono = true)
        }
    }
}

@Composable
fun NeonButton(label: String, modifier: Modifier = Modifier, color: Color = C.green, filled: Boolean = false, onClick: () -> Unit) {
    val useFill = filled && !Theme.pal.glow
    Box(
        modifier.fillMaxWidth()
            .panel(color, if (useFill) color else if (!Theme.pal.glow) color.copy(alpha = 0.10f) else null)
            .clickable(onClick = onClick).padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) { T(label, size = 15.sp, color = if (useFill) C.onAccent else color, bold = true, glow = true) }
}

@Composable
fun HackKey(
    label: String, modifier: Modifier = Modifier, color: Color = C.key, strong: Boolean = false,
    shape: Shape = themeShape(), size: TextUnit = 17.sp, repeat: Boolean = false, onKey: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val cur by rememberUpdatedState(onKey)
    var down by remember { mutableStateOf(false) }
    val glow = Theme.pal.glow
    val border = if (glow || strong) color.copy(alpha = if (down) 1f else 0.6f) else if (down) color else C.border
    val fill = when {
        down -> color.copy(alpha = 0.30f)
        strong && !glow -> color.copy(alpha = 0.12f)
        else -> C.panel
    }
    Box(
        modifier
            .clip(shape)
            .background(fill)
            .border(1.dp, border, shape)
            .pointerInput(repeat) {
                detectTapGestures(onPress = {
                    down = true
                    if (Theme.haptic) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    cur()
                    val job = if (repeat) scope.launch {
                        delay(380)
                        while (true) { cur(); delay(110) }
                    } else null
                    tryAwaitRelease()
                    job?.cancel()
                    down = false
                })
            },
        contentAlignment = Alignment.Center,
    ) { T(label, size = size, color = color, bold = true, glow = down, align = TextAlign.Center) }
}

@Composable
fun Section(title: String) {
    Spacer(Modifier.height(18.dp))
    T("[ $title ]", size = 13.sp, color = C.cyan, bold = true, glow = true, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(8.dp))
}

@Composable
fun Footer(vm: RemoteVM) {
    Spacer(Modifier.height(26.dp))
    Box(Modifier.fillMaxWidth().height(1.dp).background(C.border))
    Spacer(Modifier.height(10.dp))
    T("สร้างและพัฒนาโดย Jittipat", size = 13.sp, color = C.green, bold = true, glow = true,
        align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    T("XENO//REMOTE ${vm.versionText} · LG + TCL", size = 10.sp, color = C.dim,
        align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(16.dp))
}

@Composable
fun Field(
    value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier,
    keyboard: KeyboardOptions = KeyboardOptions.Default, big: Boolean = false,
) {
    BasicTextField(
        value = value, onValueChange = onChange, singleLine = true,
        textStyle = TextStyle(
            color = C.text, fontSize = if (big) 34.sp else 16.sp,
            fontFamily = if (Theme.pal.mono || big) FontFamily.Monospace else FontFamily.Default,
            fontWeight = if (big) FontWeight.Bold else FontWeight.Normal,
            textAlign = if (big) TextAlign.Center else TextAlign.Start,
        ),
        cursorBrush = SolidColor(C.green),
        keyboardOptions = keyboard,
        modifier = modifier.fillMaxWidth().panel().padding(14.dp),
        decorationBox = { inner ->
            Box(Modifier.fillMaxWidth(), contentAlignment = if (big) Alignment.Center else Alignment.CenterStart) {
                if (value.isEmpty()) T(hint, size = if (big) 34.sp else 15.sp, color = C.dim)
                inner()
            }
        },
    )
}

@Composable
fun Chip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.panel(if (selected) C.green else null, if (selected) C.green.copy(alpha = 0.16f) else null)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) { T(label, size = 12.sp, color = if (selected) C.green else C.text, bold = selected, align = TextAlign.Center) }
}

@Composable
fun <V> ChipRow(options: List<Pair<String, V>>, selected: V, onPick: (V) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (l, v) -> Chip(l, v == selected, Modifier.weight(1f)) { onPick(v) } }
    }
}

/** วางปุ่มเป็นตาราง n คอลัมน์ */
@Composable
fun <V> Grid(items: List<V>, cols: Int, cell: @Composable RowScope.(V) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(cols).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { cell(it) }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
fun SlidersIcon(color: Color) {
    Canvas(Modifier.size(22.dp)) {
        val s = size.width
        val w = 2.dp.toPx()
        drawLine(color, Offset(s * .1f, s * .3f), Offset(s * .9f, s * .3f), w, cap = StrokeCap.Round)
        drawLine(color, Offset(s * .1f, s * .7f), Offset(s * .9f, s * .7f), w, cap = StrokeCap.Round)
        drawCircle(color, s * .12f, Offset(s * .66f, s * .3f))
        drawCircle(color, s * .12f, Offset(s * .34f, s * .7f))
    }
}

@Composable
fun IconBtn(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.size(46.dp).panel().clickable(onClick = onClick), contentAlignment = Alignment.Center) { content() }
}

@Composable
fun Toggle(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).panel().clickable { onChange(!on) }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            T(title, size = 15.sp, color = C.text, bold = true)
            T(sub, size = 12.sp, color = C.dim)
        }
        Box(
            Modifier.size(52.dp, 30.dp).clip(RoundedCornerShape(15.dp))
                .background(if (on) C.green else C.border).padding(3.dp),
            contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
        ) { Box(Modifier.size(24.dp).clip(CircleShape).background(if (on) C.onAccent else C.dim)) }
    }
}

// ======================================================================
// แอป
// ======================================================================

@Composable
fun XenoApp(vm: RemoteVM) {
    BackHandler(enabled = vm.screen != Screen.HOME) {
        if (vm.screen == Screen.SETTINGS) vm.closeSettings() else vm.goHome()
    }
    Box(Modifier.fillMaxSize()) {
        Backdrop()
        when (vm.screen) {
            Screen.HOME -> HomeScreen(vm)
            Screen.PAIR -> PairScreen(vm)
            Screen.REMOTE -> RemoteScreen(vm)
            Screen.SETTINGS -> SettingsScreen(vm)
        }
        if (vm.booting) BootOverlay { vm.bootDone() }
    }
}

@Composable
fun HomeScreen(vm: RemoteVM) {
    var ip by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(TvType.TCL) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            IconBtn({ vm.openSettings() }) { SlidersIcon(C.text) }
        }
        Image(painterResource(R.drawable.ic_alien), null, Modifier.size(110.dp))
        GlitchTitle("XENO//REMOTE", 28.sp)
        T(if (Theme.current == ThemeId.RED) "// RED ULTIMATE · ร่างเอาจริง" else "ระบบแทรกซึมทีวีจากต่างดาว // TV INFILTRATION TERMINAL",
            size = 11.sp, color = C.cyan, align = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))

        val u = vm.upd
        if (u is UpdState.Available) {
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().panel(C.amber).clickable { vm.openSettings() }.padding(12.dp)) {
                T("มีอัปเดตใหม่ ${u.info.versionName} — แตะเพื่อไปที่ตั้งค่า", size = 13.sp, color = C.amber, bold = true)
            }
        }

        Section("SAVED TARGETS // ทีวีที่บันทึกไว้")
        if (vm.devices.isEmpty()) T("ยังไม่มีทีวี — สแกนหรือเพิ่มด้วย IP ด้านล่าง", size = 12.sp, color = C.dim)
        vm.devices.forEach { d -> SavedRow(vm, d) }

        if (vm.devices.size >= 2) BroadcastPanel(vm)

        Section("SCAN NETWORK // สแกนหาในวงไวไฟ")
        T("เปิดทีวีและเชื่อมไวไฟเครือข่ายเดียวกับมือถือก่อน", size = 11.sp, color = C.dim, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(6.dp))
        NeonButton(if (vm.scanning) "กำลังสแกน…" else "▶ สแกนหาทีวี", filled = true) { vm.scan() }
        if (!vm.scanning && vm.found.isNotEmpty()) T("เจอ ${vm.found.size} เครื่อง — แตะเพื่อเชื่อมต่อ", size = 12.sp, color = C.dim, modifier = Modifier.padding(top = 8.dp).fillMaxWidth())
        vm.found.forEach { d ->
            val saved = vm.devices.any { it.ip == d.ip }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp).panel(C.cyan).clickable { vm.addAndConnect(d) }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T(d.name, size = 15.sp, color = C.cyan, bold = true)
                    T("${d.type.label} · ${d.ip}", size = 11.sp, color = C.dim, mono = true)
                }
                T(if (saved) "บันทึกแล้ว" else "+ เพิ่ม", size = 12.sp, color = C.cyan, bold = true)
            }
        }

        Section("MANUAL TARGET // เพิ่มด้วย IP")
        ChipRow(TvType.values().map { it.label to it }, type) { type = it }
        Spacer(Modifier.height(8.dp))
        Field(ip, { v -> ip = v.filter { c -> c.isDigit() || c == '.' }.take(15) }, "เช่น 192.168.1.50",
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        Spacer(Modifier.height(8.dp))
        NeonButton("+ เพิ่มและเชื่อมต่อ", color = C.cyan) { vm.addManual(ip, type) }
        Footer(vm)
    }
}

@Composable
fun SavedRow(vm: RemoteVM, d: TvDevice) {
    var editing by remember { mutableStateOf(false) }
    var name by remember(d.name) { mutableStateOf(d.name) }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).panel()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable { vm.connect(d) }.padding(14.dp)) {
                T("▶ ${d.name}", size = 15.sp, color = C.key, bold = true)
                T("${d.type.label} · ${d.ip}" + if (d.paired || d.clientKey.isNotBlank()) " · จำไว้แล้ว" else " · ยังไม่จับคู่",
                    size = 11.sp, color = C.dim)
            }
            Box(Modifier.clickable { editing = !editing }.padding(horizontal = 10.dp, vertical = 16.dp)) {
                T("✎", size = 16.sp, color = C.cyan, bold = true)
            }
            Box(Modifier.clickable { vm.forget(d) }.padding(16.dp)) { T("✕", size = 16.sp, color = C.red, bold = true) }
        }
        if (editing) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(name, { name = it.take(40) }, "ตั้งชื่อทีวี เช่น บ้านของฉัน")
                NeonButton("บันทึกชื่อ", filled = true) { vm.rename(d, name); editing = false }
            }
        }
    }
}

@Composable
fun BroadcastPanel(vm: RemoteVM) {
    var msg by remember { mutableStateOf("") }
    Section("ALL TARGETS // คุมทุกเครื่องพร้อมกัน")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HackKey("ปิดทุกเครื่อง", Modifier.weight(1f).height(54.dp), color = C.red, strong = true, size = 13.sp) { vm.broadcast("off") }
        HackKey("ปิดเสียงหมด", Modifier.weight(1f).height(54.dp), color = C.amber, size = 13.sp) { vm.broadcast("mute") }
        HackKey("HOME หมด", Modifier.weight(1f).height(54.dp), size = 13.sp) { vm.broadcast("home") }
    }
    Spacer(Modifier.height(8.dp))
    Field(msg, { msg = it.take(80) }, "ข้อความขึ้นจอทุกเครื่อง (LG)")
    Spacer(Modifier.height(6.dp))
    NeonButton("ยิงข้อความขึ้นจอทุกเครื่อง", color = C.cyan) { if (msg.isNotBlank()) vm.broadcast("toast", msg) }
    if (vm.bcStatus.isNotEmpty()) T(vm.bcStatus, size = 12.sp, color = C.amber, modifier = Modifier.padding(top = 6.dp).fillMaxWidth())
}

@Composable
fun PairScreen(vm: RemoteVM) {
    var code by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(30.dp))
        Image(painterResource(R.drawable.ic_alien), null, Modifier.size(90.dp))
        GlitchTitle("[ HANDSHAKE ]", 24.sp)
        T("จับคู่กับ ${vm.current?.name ?: ""}", size = 12.sp, color = C.cyan, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(18.dp))
        val bad = vm.pairMsg.startsWith("เชื่อมต่อไม่สำเร็จ") || vm.pairMsg.startsWith("ผิดพลาด")
        T(vm.pairMsg, size = 13.sp, color = if (bad) C.amber else C.text, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(16.dp))
        if (vm.pairReady) {
            Field(code, { v -> code = v.uppercase().filter { it in "0123456789ABCDEF" }.take(6) }, "······",
                keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii), big = true)
            Spacer(Modifier.height(12.dp))
            NeonButton(if (vm.pairBusy) "กำลังตรวจ…" else "AUTHORIZE ▶", filled = true) { if (code.length == 6 && !vm.pairBusy) vm.submitCode(code) }
        } else if (!vm.pairBusy) {
            NeonButton("↻ ลองใหม่", color = C.cyan) { vm.current?.let { vm.startPairing(it) } }
        }
        Spacer(Modifier.height(10.dp))
        NeonButton("ยกเลิก", color = C.red) { vm.goHome() }
        Footer(vm)
    }
}

@Composable
fun StatusLine(conn: ConnState) {
    val (txt, col) = when (conn) {
        ConnState.IDLE -> "STANDBY" to C.dim
        ConnState.CONNECTING -> "● กำลังเจาะระบบ…" to C.amber
        ConnState.WAIT_APPROVAL -> "● รอกดอนุญาตบนทีวี" to C.amber
        ConnState.NEED_PAIRING -> "● ต้องจับคู่" to C.amber
        ConnState.CONNECTED -> "● ONLINE // เชื่อมต่อแล้ว" to C.green
        ConnState.OFFLINE -> "○ ทีวีปิด/หลุด กำลังรอ…" to C.red
        ConnState.DENIED -> "✖ ถูกปฏิเสธ (แตะเพื่อลองใหม่)" to C.red
    }
    T(txt, size = 12.sp, color = col, bold = true, glow = conn == ConnState.CONNECTED, mono = true)
}

enum class Module(val label: String) {
    TOUCH("TOUCHPAD"), APPS("APPS"), INPUT("INPUT"),
    CAST("ส่งรูป"), MACRO("MACRO"), TEXT("พิมพ์/พูด"),
    NUM("NUMPAD"), INFO("INFO"), LGOPS("LG OPS"),
}

@Composable
fun RemoteScreen(vm: RemoteVM) {
    val d = vm.current
    var mod by remember { mutableStateOf<Module?>(null) }
    val keyH = Modifier.fillMaxWidth().height(54.dp)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.panel().clickable { vm.goHome() }.padding(horizontal = 12.dp, vertical = 12.dp)) {
                T("◀ TARGETS", size = 12.sp, color = C.key, mono = true)
            }
            Column(Modifier.weight(1f).clickable { if (vm.conn == ConnState.DENIED || vm.conn == ConnState.OFFLINE) vm.retryNow() },
                horizontalAlignment = Alignment.End) {
                T(d?.name ?: "", size = 12.sp, color = C.text)
                StatusLine(vm.conn)
            }
            IconBtn({ vm.openSettings() }) { SlidersIcon(C.text) }
        }

        if (vm.conn == ConnState.WAIT_APPROVAL) {
            Box(Modifier.fillMaxWidth().panel(C.amber).padding(12.dp)) {
                T("กด “ใช่ / อนุญาต” บนหน้าจอทีวี เพื่อเชื่อมต่อ (ครั้งเดียว)", size = 13.sp, color = C.amber, bold = true)
            }
        }

        // เทอร์มินัล + ระดับเสียง
        Column(Modifier.fillMaxWidth().panel().padding(10.dp)) {
            vm.logs.takeLast(3).forEach { T(it, size = 11.sp, color = C.dim, mono = true) }
            val v = vm.volume
            if (v != null) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(if (v.third) "VOL MUTED " else "VOL ${v.first.toString().padStart(3)} ", size = 11.sp, color = if (v.third) C.amber else C.green, mono = true)
                    Box(Modifier.weight(1f).height(6.dp).background(C.border)) {
                        val f = if (v.second > 0) (v.first.toFloat() / v.second).coerceIn(0f, 1f) else 0f
                        Box(Modifier.fillMaxWidth(f).height(6.dp).background(if (v.third) C.amber else C.green))
                    }
                }
            }
            T("> █", size = 11.sp, color = C.green, mono = true)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HackKey("POWER", Modifier.weight(2f).height(50.dp), color = C.red, strong = true, size = 15.sp) { vm.key(Key.POWER) }
            HackKey("MUTE", Modifier.weight(1f).height(50.dp), color = C.amber, size = 13.sp) { vm.key(Key.MUTE) }
        }

        // D-pad
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HackKey("▲", Modifier.size(86.dp, 62.dp), repeat = true, size = 22.sp) { vm.key(Key.UP) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HackKey("◀", Modifier.size(62.dp, 86.dp), repeat = true, size = 22.sp) { vm.key(Key.LEFT) }
                HackKey("OK", Modifier.size(86.dp), color = C.green, strong = true, shape = CircleShape, size = 20.sp) { vm.key(Key.OK) }
                HackKey("▶", Modifier.size(62.dp, 86.dp), repeat = true, size = 22.sp) { vm.key(Key.RIGHT) }
            }
            HackKey("▼", Modifier.size(86.dp, 62.dp), repeat = true, size = 22.sp) { vm.key(Key.DOWN) }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HackKey("BACK", Modifier.weight(1f).height(54.dp), size = 14.sp) { vm.key(Key.BACK) }
            HackKey("HOME", Modifier.weight(1f).height(54.dp), size = 14.sp, color = C.cyan, strong = true) { vm.key(Key.HOME) }
            HackKey("MENU", Modifier.weight(1f).height(54.dp), size = 14.sp) { vm.key(Key.MENU) }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                T("VOL", size = 11.sp, color = C.dim, mono = true)
                HackKey("+", keyH, repeat = true, size = 24.sp) { vm.key(Key.VOL_UP) }
                HackKey("−", keyH, repeat = true, size = 24.sp) { vm.key(Key.VOL_DOWN) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                T("CH", size = 11.sp, color = C.dim, mono = true)
                HackKey("+", keyH, repeat = true, size = 24.sp) { vm.key(Key.CH_UP) }
                HackKey("−", keyH, repeat = true, size = 24.sp) { vm.key(Key.CH_DOWN) }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HackKey("<<", Modifier.weight(1f).height(50.dp), size = 15.sp) { vm.key(Key.REWIND) }
            HackKey("▶/❚❚", Modifier.weight(1.4f).height(50.dp), size = 15.sp, color = C.cyan, strong = true) { vm.key(Key.PLAY_PAUSE) }
            HackKey("■", Modifier.weight(1f).height(50.dp), size = 15.sp) { vm.key(Key.STOP) }
            HackKey(">>", Modifier.weight(1f).height(50.dp), size = 15.sp) { vm.key(Key.FFWD) }
        }

        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            APPS.forEach { a -> Chip(a.label, false) { vm.launch(a) } }
        }

        // MODULES
        T(if (Theme.current == ThemeId.RED) "[ ATTACK MODULES ]" else "[ MODULES ]", size = 13.sp, color = C.cyan, bold = true, glow = true, modifier = Modifier.fillMaxWidth())
        val mods = Module.values().filter { it != Module.LGOPS || d?.type == TvType.LG }
        Grid(mods, 3) { m -> Chip(m.label, mod == m, Modifier.weight(1f)) { mod = if (mod == m) null else m } }

        when (mod) {
            Module.TOUCH -> TouchpadPanel(vm)
            Module.APPS -> AppsPanel(vm)
            Module.INPUT -> InputsPanel(vm)
            Module.CAST -> CastPanel(vm)
            Module.MACRO -> MacroPanel(vm)
            Module.TEXT -> TextPanel(vm)
            Module.NUM -> NumpadPanel(vm)
            Module.INFO -> InfoPanel(vm)
            Module.LGOPS -> LgOpsPanel(vm)
            null -> {}
        }

        Footer(vm)
    }
}

// ======================================================================
// โมดูล
// ======================================================================

@Composable
fun PanelBox(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().panel(C.cyan).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        T(title, size = 13.sp, color = C.cyan, bold = true, mono = true)
        content()
    }
}

@Composable
fun TouchpadPanel(vm: RemoteVM) {
    val pointer = Cap.POINTER in vm.caps
    PanelBox("TOUCHPAD") {
        T(if (pointer) "ลากนิ้ว = ขยับเมาส์บนทีวี · แตะ = คลิก · แตะสองครั้ง = BACK"
          else "ปัดนิ้ว = ลูกศร · แตะ = OK · แตะสองครั้ง = BACK", size = 12.sp, color = C.dim)
        Box(
            Modifier.fillMaxWidth().height(240.dp).panel(C.green)
                .pointerInput(pointer) {
                    var fx = 0f; var fy = 0f; var ax = 0f; var ay = 0f
                    detectDragGestures(
                        onDragEnd = { ax = 0f; ay = 0f },
                        onDrag = { change, drag ->
                            change.consume()
                            if (pointer) {
                                fx += drag.x * 1.5f; fy += drag.y * 1.5f
                                val ix = fx.toInt(); val iy = fy.toInt()
                                fx -= ix; fy -= iy
                                if (ix != 0 || iy != 0) vm.pointerMove(ix, iy)
                            } else {
                                ax += drag.x; ay += drag.y
                                val th = 56.dp.toPx()
                                if (abs(ax) > th && abs(ax) > abs(ay)) { vm.key(if (ax > 0) Key.RIGHT else Key.LEFT); ax = 0f; ay = 0f }
                                else if (abs(ay) > th) { vm.key(if (ay > 0) Key.DOWN else Key.UP); ax = 0f; ay = 0f }
                            }
                        },
                    )
                }
                .pointerInput(pointer) {
                    detectTapGestures(
                        onTap = { if (pointer) vm.pointerClick() else vm.key(Key.OK) },
                        onDoubleTap = { vm.key(Key.BACK) },
                    )
                },
            contentAlignment = Alignment.Center,
        ) { T("· · ·  TOUCH  · · ·", size = 13.sp, color = C.dim, mono = true) }
    }
}

@Composable
fun AppsPanel(vm: RemoteVM) {
    var pkg by remember { mutableStateOf("") }
    val isLg = vm.current?.type == TvType.LG
    PanelBox(if (isLg) "APPS ทั้งหมดในทีวี (${vm.tvApps.size})" else "APPS") {
        if (isLg) {
            if (vm.tvApps.isEmpty()) T("กำลังโหลดรายชื่อแอปจากทีวี… (ต้อง ONLINE)", size = 12.sp, color = C.dim)
            Grid(vm.tvApps, 2) { (id, title) -> Chip(title, false, Modifier.weight(1f)) { vm.launchId(id, title) } }
        } else {
            Grid(ATV_APPS, 2) { a -> Chip(a.label, false, Modifier.weight(1f)) { vm.launch(a) } }
            T("เปิดแอปอื่นด้วยชื่อแพ็กเกจ (เช่น com.netflix.ninja)", size = 12.sp, color = C.dim)
            Field(pkg, { pkg = it.trim() }, "ชื่อแพ็กเกจแอป")
            NeonButton("เปิดแอปนี้", color = C.cyan) { vm.launchPackage(pkg) }
        }
    }
}

@Composable
fun InputsPanel(vm: RemoteVM) {
    val list = if (vm.current?.type == TvType.LG) vm.tvInputs else ATV_INPUTS
    PanelBox("INPUT // ช่องสัญญาณภาพ") {
        if (list.isEmpty()) T("กำลังโหลดช่องสัญญาณจากทีวี… (ต้อง ONLINE)", size = 12.sp, color = C.dim)
        Grid(list, 2) { (id, label) -> Chip(label, false, Modifier.weight(1f)) { vm.switchInput(id, label) } }
        if (vm.current?.type == TvType.TCL) T("HDMI 1–4 ใช้ได้กับทีวีที่รองรับปุ่มลัด ถ้าไม่ได้ให้ใช้ 'สลับ INPUT'", size = 11.sp, color = C.dim)
    }
}

@Composable
fun CastPanel(vm: RemoteVM) {
    var delaySec by remember { mutableStateOf(0) }
    var interval by remember { mutableStateOf(5) }
    var msg by remember { mutableStateOf("") }
    val isLg = vm.current?.type == TvType.LG
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) vm.castPhotos(uris, delaySec, interval, msg)
    }
    PanelBox("ส่งรูปขึ้นทีวี // PHOTO DROP") {
        T("เลือกรูปจากมือถือแล้วรูปจะเด้งขึ้นจอทีวีเต็มจอ เลือกหลายรูป = สไลด์โชว์", size = 12.sp, color = C.dim)
        T("หน่วงเวลาก่อนเด้ง", size = 12.sp, color = C.text)
        ChipRow(listOf("ทันที" to 0, "5 วิ" to 5, "10 วิ" to 10, "30 วิ" to 30), delaySec) { delaySec = it }
        T("เปลี่ยนรูปทุก (กรณีหลายรูป)", size = 12.sp, color = C.text)
        ChipRow(listOf("5 วิ" to 5, "10 วิ" to 10, "20 วิ" to 20), interval) { interval = it }
        if (isLg) Field(msg, { msg = it.take(80) }, "ข้อความเด้งก่อนรูป (ไม่ใส่ก็ได้)")
        NeonButton("เลือกรูป แล้วยิงขึ้นจอ", filled = true) { picker.launch("image/*") }
        if (vm.casting) NeonButton("หยุด / ปิดรูปบนจอ", color = C.red) { vm.stopCast() }
        if (vm.castStatus.isNotEmpty()) T(vm.castStatus, size = 12.sp, color = C.amber)
        if (!isLg) T("TCL: ใช้ Google Cast — ทีวีต้องเปิด Chromecast built-in (เปิดอยู่แล้วโดยปกติ)", size = 11.sp, color = C.dim)
    }
}

@Composable
fun MacroPanel(vm: RemoteVM) {
    var building by remember { mutableStateOf(false) }
    PanelBox("MACRO // คำสั่งชุด") {
        T("กดครั้งเดียว ทำหลายอย่างต่อกันอัตโนมัติ", size = 12.sp, color = C.dim)
        vm.macros.forEach { m ->
            Row(Modifier.fillMaxWidth().panel(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(12.dp)) {
                    T(m.name, size = 14.sp, color = C.key, bold = true)
                    T(m.steps.joinToString(" → ") { stepLabel(it) }, size = 11.sp, color = C.dim)
                }
                Box(Modifier.clickable { vm.runMacro(m) }.padding(horizontal = 14.dp, vertical = 16.dp)) {
                    T(if (vm.macroRunning == m.name) "…" else "RUN", size = 13.sp, color = C.green, bold = true, mono = true)
                }
                Box(Modifier.clickable { vm.deleteMacro(m) }.padding(14.dp)) { T("✕", size = 14.sp, color = C.red, bold = true) }
            }
        }
        if (building) MacroBuilder(vm) { building = false }
        else NeonButton("+ สร้างคำสั่งชุดใหม่", color = C.cyan) { building = true }
    }
}

@Composable
fun MacroBuilder(vm: RemoteVM, onDone: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var steps by remember { mutableStateOf(listOf<String>()) }
    fun add(s: String) { if (steps.size < 30) steps = steps + s }
    Column(Modifier.fillMaxWidth().panel(C.green).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Field(name, { name = it.take(24) }, "ชื่อคำสั่งชุด")
        T("ขั้นตอน (แตะเพื่อลบ):", size = 12.sp, color = C.text)
        if (steps.isEmpty()) T("— ยังไม่มี —", size = 12.sp, color = C.dim)
        Grid(steps.withIndex().toList(), 3) { (i, s) ->
            Chip("${i + 1}. ${stepLabel(s)}", true, Modifier.weight(1f)) { steps = steps.filterIndexed { j, _ -> j != i } }
        }
        T("เพิ่ม:", size = 12.sp, color = C.text)
        Grid(listOf("W", "D:1000", "D:3000", "D:5000"), 4) { s -> Chip(stepLabel(s), false, Modifier.weight(1f)) { add(s) } }
        val keys = listOf(Key.POWER, Key.HOME, Key.BACK, Key.OK, Key.UP, Key.DOWN, Key.LEFT, Key.RIGHT,
            Key.VOL_UP, Key.VOL_DOWN, Key.MUTE, Key.CH_UP, Key.CH_DOWN, Key.PLAY_PAUSE, Key.STOP)
        Grid(keys, 4) { k -> Chip(k.label, false, Modifier.weight(1f)) { add("K:${k.name}") } }
        Grid(APPS, 3) { a -> Chip(a.label, false, Modifier.weight(1f)) { add("A:${a.label}") } }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { NeonButton("บันทึก", filled = true) {
                if (name.isNotBlank() && steps.isNotEmpty()) { vm.saveMacro(Macro(name.trim(), steps)); onDone() }
            } }
            Box(Modifier.weight(1f)) { NeonButton("ยกเลิก", color = C.red) { onDone() } }
        }
    }
}

@Composable
fun TextPanel(vm: RemoteVM) {
    var txt by remember { mutableStateOf("") }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val t = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!t.isNullOrBlank()) { vm.sendText(t); vm.log("> VOICE → \"$t\"") }
    }
    PanelBox("พิมพ์ / พูด ส่งข้อความไปทีวี") {
        T("เปิดช่องค้นหาบนทีวีก่อน แล้วพิมพ์หรือพูดข้อความ", size = 12.sp, color = C.dim)
        Field(txt, { txt = it }, "พิมพ์ข้อความ")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HackKey("SEND", Modifier.weight(1f).height(50.dp), size = 14.sp, color = C.green, strong = true) {
                if (txt.isNotEmpty()) { vm.sendText(txt); txt = "" }
            }
            HackKey("⌫", Modifier.weight(1f).height(50.dp), size = 18.sp, color = C.amber, repeat = true) { vm.backspace() }
            HackKey("ENTER", Modifier.weight(1f).height(50.dp), size = 14.sp, color = C.cyan) { vm.key(Key.OK) }
        }
        NeonButton("🎙 กดแล้วพูด (ภาษาไทย)", color = C.cyan) {
            try {
                voice.launch(
                    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "th-TH")
                        .putExtra(RecognizerIntent.EXTRA_PROMPT, "พูดข้อความที่จะส่งไปทีวี")
                )
            } catch (_: ActivityNotFoundException) {
                vm.log("> มือถือนี้ไม่มีระบบแปลงเสียงเป็นข้อความ")
            }
        }
    }
}

@Composable
fun NumpadPanel(vm: RemoteVM) {
    PanelBox("NUMPAD") {
        val rows = listOf(
            listOf(Key.N1, Key.N2, Key.N3), listOf(Key.N4, Key.N5, Key.N6),
            listOf(Key.N7, Key.N8, Key.N9), listOf(Key.INFO, Key.N0, Key.BACK),
        )
        rows.forEach { r ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                r.forEach { k -> HackKey(k.label, Modifier.weight(1f).height(50.dp), size = if (k.label.length > 1) 13.sp else 19.sp) { vm.key(k) } }
            }
        }
    }
}

@Composable
fun InfoPanel(vm: RemoteVM) {
    val d = vm.current
    PanelBox("TARGET INFO // ข้อมูลทีวี") {
        val rows = LinkedHashMap<String, String>()
        rows["LINK"] = vm.conn.name
        rows["TYPE"] = d?.type?.label ?: "-"
        rows["IP"] = d?.ip ?: "-"
        rows["PAIRED"] = if (d?.paired == true || d?.clientKey?.isNotBlank() == true) "YES (จำไว้แล้ว)" else "NO"
        rows["POWER"] = when (vm.power) { true -> "ON"; false -> "STANDBY"; null -> "?" }
        vm.volume?.let { rows["VOLUME"] = "${it.first}/${it.second}" + if (it.third) " (MUTED)" else "" }
        rows.putAll(vm.info)
        if (!rows.containsKey("MAC")) rows["MAC"] = d?.macs?.joinToString(" / ")?.ifEmpty { "?" } ?: "?"
        rows["WAKE-ON-LAN"] = if (d?.macs?.isNotEmpty() == true) "พร้อม" else "ยังไม่รู้ MAC"
        rows.forEach { (k, v) ->
            Row(Modifier.fillMaxWidth()) {
                T(k.padEnd(12), size = 12.sp, color = C.dim, mono = true, modifier = Modifier.width(120.dp))
                T(v, size = 12.sp, color = C.green, mono = true, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun LgOpsPanel(vm: RemoteVM) {
    var msg by remember { mutableStateOf("") }
    PanelBox("LG OPS // ปฏิบัติการพิเศษ") {
        T("ยิงข้อความเด้งขึ้นมุมจอทีวี", size = 12.sp, color = C.text)
        Field(msg, { msg = it.take(80) }, "พิมพ์ข้อความ")
        Grid(listOf("SYSTEM BREACHED 👽", "ทีวีนี้ถูกยึดแล้ว", "มีคนกำลังมองคุณอยู่…", "ไปอาบน้ำได้แล้ว!"), 2) { p ->
            Chip(p, false, Modifier.weight(1f)) { msg = p }
        }
        NeonButton("ยิงข้อความขึ้นจอ", filled = true) { vm.toast(msg) }
        Spacer(Modifier.height(4.dp))
        T("ดับเฉพาะจอ (เสียงยังเล่นต่อ เหมาะกับฟังเพลง)", size = 12.sp, color = C.text)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HackKey("ดับจอ", Modifier.weight(1f).height(50.dp), color = C.red, strong = true, size = 14.sp) { vm.screenOff(true) }
            HackKey("เปิดจอ", Modifier.weight(1f).height(50.dp), color = C.green, size = 14.sp) { vm.screenOff(false) }
        }
    }
}

// ======================================================================
// ตั้งค่า
// ======================================================================

@Composable
fun SettingsScreen(vm: RemoteVM) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBtn({ vm.closeSettings() }) { T("◀", size = 16.sp, color = C.text, bold = true) }
            T("ตั้งค่า", size = 22.sp, color = C.text, bold = true, modifier = Modifier.weight(1f))
            T("// SETTINGS", size = 11.sp, color = C.dim, mono = true)
        }

        Section("THEME // ธีมหน้าตาแอป")
        ThemeId.values().forEach { t -> ThemeCard(t, vm.theme == t) { vm.setThemeId(t) } }

        Section("SYSTEM UPDATE // อัปเดตแอป")
        UpdateSection(vm)

        Section("SYSTEM // ระบบ")
        Toggle("สั่นเมื่อกดปุ่ม", "ให้ความรู้สึกเหมือนกดรีโมตจริง", vm.haptic) { vm.changeHaptic(it) }
        Toggle("แอนิเมชันบูตตอนเปิดแอป", "ฉากโหลดระบบ (ธีม Hacker / RED ULTIMATE)", vm.bootFx) { vm.changeBootFx(it) }

        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth().panel().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.ic_alien), null, Modifier.size(48.dp))
            Spacer(Modifier.width(12.dp))
            Column {
                T("XENO//REMOTE", size = 15.sp, color = C.text, bold = true, mono = true)
                T("สร้างและพัฒนาโดย Jittipat", size = 12.sp, color = C.green, bold = true)
                T(vm.versionText, size = 11.sp, color = C.dim)
            }
        }
        Footer(vm)
    }
}

@Composable
fun ThemeCard(t: ThemeId, selected: Boolean, onClick: () -> Unit) {
    val p = Theme.palOf(t)
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp)
            .panel(if (selected) C.green else null, if (selected && !Theme.pal.glow) C.green.copy(alpha = 0.08f) else null)
            .clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(72.dp).clip(RoundedCornerShape(p.radius.dp)).background(p.bg)
                .border(1.dp, p.border, RoundedCornerShape(p.radius.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(p.panel).border(1.dp, p.accent.copy(alpha = 0.7f), CircleShape),
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(18.dp).clip(CircleShape).background(p.accent))
            }
            if (p.rain != null) T("01", size = 9.sp, color = p.accent.copy(alpha = 0.6f), mono = true,
                modifier = Modifier.align(Alignment.TopStart).padding(4.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            T(t.title, size = 16.sp, color = p.accent, bold = true)
            T(t.desc, size = 12.sp, color = C.dim)
        }
        if (selected) T("✓ ใช้อยู่", size = 12.sp, color = C.green, bold = true)
    }
}

@Composable
fun UpdateSection(vm: RemoteVM) {
    val u = vm.upd
    Column(Modifier.fillMaxWidth().panel(if (u is UpdState.Available || u is UpdState.Ready) C.amber else null).padding(12.dp)) {
        T("เวอร์ชันที่ติดตั้ง ${vm.versionText}", size = 12.sp, color = C.dim)
        Spacer(Modifier.height(8.dp))
        when (u) {
            is UpdState.Idle -> NeonButton("ตรวจหาอัปเดต", color = C.cyan) { vm.checkUpdate() }
            is UpdState.Checking -> T("กำลังตรวจหาเวอร์ชันใหม่…", size = 13.sp, color = C.amber)
            is UpdState.UpToDate -> {
                T("✔ เป็นเวอร์ชันล่าสุดแล้ว", size = 13.sp, color = C.green, bold = true)
                Spacer(Modifier.height(6.dp))
                NeonButton("ตรวจอีกครั้ง", color = C.cyan) { vm.checkUpdate() }
            }
            is UpdState.Available -> {
                T("มีเวอร์ชันใหม่: ${u.info.versionName}", size = 14.sp, color = C.amber, bold = true, glow = true)
                if (u.info.notes.isNotBlank()) T(u.info.notes.take(300), size = 11.sp, color = C.text, modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(8.dp))
                NeonButton("⬇ ดาวน์โหลดและติดตั้ง", color = C.amber, filled = true) { vm.downloadUpdate() }
            }
            is UpdState.Downloading -> {
                T("กำลังดาวน์โหลด… ${u.pct}%", size = 13.sp, color = C.amber, bold = true)
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().height(8.dp).background(C.border)) {
                    Box(Modifier.fillMaxWidth(u.pct / 100f).height(8.dp).background(C.green))
                }
            }
            is UpdState.Ready -> {
                T(if (u.hint.isNotEmpty()) u.hint else "ดาวน์โหลดเสร็จ กดติดตั้งในหน้าต่างที่เด้งขึ้นมา", size = 12.sp, color = C.amber)
                Spacer(Modifier.height(8.dp))
                NeonButton("ติดตั้งเลย", color = C.amber, filled = true) { vm.installUpdate() }
            }
            is UpdState.Error -> {
                T(u.msg, size = 12.sp, color = C.red)
                Spacer(Modifier.height(8.dp))
                NeonButton("ลองใหม่", color = C.cyan) { vm.checkUpdate() }
            }
        }
    }
}
