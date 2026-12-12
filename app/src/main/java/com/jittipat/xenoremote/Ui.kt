package com.jittipat.xenoremote

import android.graphics.Paint
import android.graphics.Typeface
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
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

object C {
    val bg = Color(0xFF020805)
    val panel = Color(0xCC06140B)
    val green = Color(0xFF39FF14)
    val dim = Color(0xFF1E7A33)
    val cyan = Color(0xFF00E5FF)
    val red = Color(0xFFFF2E4D)
    val amber = Color(0xFFFFB300)
    val text = Color(0xFFB8FFC8)
}

@Composable
fun T(
    text: String, modifier: Modifier = Modifier, size: TextUnit = 14.sp, color: Color = C.text,
    bold: Boolean = false, align: TextAlign = TextAlign.Start, glow: Boolean = false,
) {
    BasicText(
        text, modifier,
        style = TextStyle(
            color = color, fontSize = size, fontFamily = FontFamily.Monospace,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, textAlign = align,
            shadow = if (glow) Shadow(color, Offset.Zero, 18f) else null,
        )
    )
}

fun Modifier.panel(color: Color = C.green, shape: Shape = RoundedCornerShape(12.dp)): Modifier =
    this.clip(shape).background(C.panel).border(1.dp, color.copy(alpha = 0.55f), shape)

@Composable
fun MatrixRain(modifier: Modifier = Modifier) {
    val inf = rememberInfiniteTransition(label = "rain")
    val t by inf.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart),
        label = "t",
    )
    val paint = remember { Paint().apply { isAntiAlias = true; typeface = Typeface.MONOSPACE } }
    val glyphs = "01ABCDEF<>/{}[]#%&*+=:;XENO"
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
                    paint.color = if (k == 0) android.graphics.Color.argb(150, 200, 255, 210)
                    else android.graphics.Color.argb(((1f - k / tail.toFloat()) * 75).toInt(), 57, 255, 20)
                    c.nativeCanvas.drawText(glyphs[idx].toString(), i * colW, y, paint)
                }
            }
        }
    }
}

@Composable
fun Scanlines(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val step = 4.dp.toPx()
        var y = 0f
        while (y < size.height) {
            drawLine(Color.Black.copy(alpha = 0.22f), Offset(0f, y), Offset(size.width, y), 1f)
            y += step
        }
    }
}

@Composable
fun NeonButton(label: String, modifier: Modifier = Modifier, color: Color = C.green, onClick: () -> Unit) {
    Box(
        modifier.fillMaxWidth().panel(color).clickable(onClick = onClick).padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) { T(label, size = 15.sp, color = color, bold = true, glow = true) }
}

@Composable
fun HackKey(
    label: String, modifier: Modifier = Modifier, color: Color = C.green,
    shape: Shape = RoundedCornerShape(14.dp), size: TextUnit = 17.sp, repeat: Boolean = false,
    onKey: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val cur by rememberUpdatedState(onKey)
    var down by remember { mutableStateOf(false) }
    Box(
        modifier
            .clip(shape)
            .background(if (down) color.copy(alpha = 0.35f) else C.panel)
            .border(1.dp, color.copy(alpha = if (down) 1f else 0.6f), shape)
            .pointerInput(repeat) {
                detectTapGestures(onPress = {
                    down = true
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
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
    ) { T(label, size = size, color = color, bold = true, glow = down) }
}

@Composable
fun Section(title: String) {
    Spacer(Modifier.height(18.dp))
    T("[ $title ]", size = 13.sp, color = C.cyan, bold = true, glow = true, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(8.dp))
}

@Composable
fun Footer() {
    Spacer(Modifier.height(26.dp))
    Box(Modifier.fillMaxWidth().height(1.dp).background(C.dim))
    Spacer(Modifier.height(10.dp))
    T("สร้างและพัฒนาโดย Jittipat", size = 13.sp, color = C.green, bold = true, glow = true,
        align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    T("XENO//REMOTE v1.0 · LG + TCL", size = 10.sp, color = C.dim,
        align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(16.dp))
}

@Composable
fun XenoApp(vm: RemoteVM) {
    BackHandler(enabled = vm.screen != Screen.HOME) { vm.goHome() }
    Box(Modifier.fillMaxSize().background(C.bg)) {
        MatrixRain(Modifier.fillMaxSize())
        Scanlines(Modifier.fillMaxSize())
        when (vm.screen) {
            Screen.HOME -> HomeScreen(vm)
            Screen.PAIR -> PairScreen(vm)
            Screen.REMOTE -> RemoteScreen(vm)
        }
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
        Spacer(Modifier.height(10.dp))
        Image(painterResource(R.drawable.ic_alien), null, Modifier.size(120.dp))
        T("XENO//REMOTE", size = 28.sp, color = C.green, bold = true, glow = true)
        T("ระบบแทรกซึมทีวีจากต่างดาว // TV INFILTRATION TERMINAL", size = 11.sp, color = C.cyan,
            align = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))

        UpdateSection(vm)

        Section("SAVED TARGETS // ทีวีที่บันทึกไว้")
        if (vm.devices.isEmpty()) T("ยังไม่มีทีวี — สแกนหรือเพิ่มด้วย IP ด้านล่าง", size = 12.sp, color = C.dim)
        vm.devices.forEach { d ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp).panel(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).clickable { vm.connect(d) }.padding(12.dp)) {
                    T("▶ ${d.name}", size = 14.sp, color = C.green, bold = true)
                    T(d.type.label + if (d.paired) " · เชื่อมแล้ว (จำไว้)" else " · ยังไม่จับคู่", size = 11.sp, color = C.dim)
                }
                Box(Modifier.clickable { vm.forget(d) }.padding(14.dp)) { T("✕", size = 16.sp, color = C.red, bold = true) }
            }
        }

        Section("SCAN NETWORK // สแกนหาในวงไวไฟ")
        T("เปิดทีวีและเชื่อมไวไฟเครือข่ายเดียวกับมือถือก่อน", size = 11.sp, color = C.dim, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(6.dp))
        NeonButton(if (vm.scanning) "กำลังสแกน…" else "▶ สแกนหาทีวี", color = C.cyan) { vm.scan() }
        vm.found.forEach { d ->
            Box(
                Modifier.fillMaxWidth().padding(top = 6.dp).panel(C.cyan)
                    .clickable { vm.addAndConnect(d) }.padding(12.dp)
            ) { T("+ ${d.name}", size = 13.sp, color = C.cyan, bold = true) }
        }
        if (!vm.scanning && vm.found.isEmpty()) T("", size = 1.sp)

        Section("MANUAL TARGET // เพิ่มด้วย IP")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TvType.values().forEach { t ->
                val on = t == type
                Box(
                    Modifier.weight(1f).panel(if (on) C.green else C.dim)
                        .background(if (on) C.green.copy(alpha = 0.18f) else Color.Transparent)
                        .clickable { type = t }.padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) { T(t.label, size = 13.sp, color = if (on) C.green else C.dim, bold = on) }
            }
        }
        Spacer(Modifier.height(8.dp))
        BasicTextField(
            value = ip, onValueChange = { ip = it.filter { c -> c.isDigit() || c == '.' }.take(15) },
            singleLine = true,
            textStyle = TextStyle(color = C.green, fontSize = 18.sp, fontFamily = FontFamily.Monospace),
            cursorBrush = SolidColor(C.green),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth().panel(C.dim).padding(14.dp),
            decorationBox = { inner ->
                if (ip.isEmpty()) T("เช่น 192.168.1.50", size = 16.sp, color = C.dim)
                inner()
            },
        )
        Spacer(Modifier.height(8.dp))
        NeonButton("+ เพิ่มและเชื่อมต่อ") { vm.addManual(ip, type) }
        Footer()
    }
}

@Composable
fun UpdateSection(vm: RemoteVM) {
    val u = vm.upd
    Spacer(Modifier.height(14.dp))
    Column(Modifier.fillMaxWidth().panel(if (u is UpdState.Available || u is UpdState.Ready) C.amber else C.dim).padding(12.dp)) {
        T("SYSTEM UPDATE // อัปเดตแอป", size = 12.sp, color = C.cyan, bold = true)
        T("เวอร์ชันที่ติดตั้ง ${vm.versionText}", size = 11.sp, color = C.dim)
        Spacer(Modifier.height(8.dp))
        when (u) {
            is UpdState.Idle -> NeonButton("ตรวจหาอัปเดต", color = C.cyan) { vm.checkUpdate() }
            is UpdState.Checking -> T("กำลังตรวจหาเวอร์ชันใหม่…", size = 13.sp, color = C.amber)
            is UpdState.UpToDate -> {
                T("✔ เป็นเวอร์ชันล่าสุดแล้ว", size = 13.sp, color = C.green, bold = true)
                Spacer(Modifier.height(6.dp))
                NeonButton("ตรวจอีกครั้ง", color = C.dim) { vm.checkUpdate() }
            }
            is UpdState.Available -> {
                T("มีเวอร์ชันใหม่: ${u.info.versionName}", size = 14.sp, color = C.amber, bold = true, glow = true)
                if (u.info.notes.isNotBlank()) T(u.info.notes.take(300), size = 11.sp, color = C.text, modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(8.dp))
                NeonButton("⬇ ดาวน์โหลดและติดตั้ง", color = C.amber) { vm.downloadUpdate() }
            }
            is UpdState.Downloading -> {
                T("กำลังดาวน์โหลด… ${u.pct}%", size = 13.sp, color = C.amber, bold = true)
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().height(8.dp).background(C.dim.copy(alpha = 0.4f))) {
                    Box(Modifier.fillMaxWidth(u.pct / 100f).height(8.dp).background(C.green))
                }
            }
            is UpdState.Ready -> {
                T(if (u.hint.isNotEmpty()) u.hint else "ดาวน์โหลดเสร็จ กดติดตั้งในหน้าต่างที่เด้งขึ้นมา", size = 12.sp, color = C.amber)
                Spacer(Modifier.height(8.dp))
                NeonButton("ติดตั้งเลย", color = C.amber) { vm.installUpdate() }
            }
            is UpdState.Error -> {
                T(u.msg, size = 12.sp, color = C.red)
                Spacer(Modifier.height(8.dp))
                NeonButton("ลองใหม่", color = C.cyan) { vm.checkUpdate() }
            }
        }
    }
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
        T("[ HANDSHAKE ]", size = 24.sp, color = C.green, bold = true, glow = true)
        T("จับคู่กับ ${vm.current?.name ?: ""}", size = 12.sp, color = C.cyan, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(18.dp))
        T(vm.pairMsg, size = 13.sp, color = if (vm.pairMsg.startsWith("เชื่อมต่อไม่สำเร็จ") || vm.pairMsg.startsWith("ผิดพลาด")) C.amber else C.text,
            align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(16.dp))
        if (vm.pairReady) {
            BasicTextField(
                value = code,
                onValueChange = { v -> code = v.uppercase().filter { it in "0123456789ABCDEF" }.take(6) },
                singleLine = true,
                textStyle = TextStyle(color = C.green, fontSize = 34.sp, fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
                cursorBrush = SolidColor(C.green),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii),
                modifier = Modifier.fillMaxWidth().panel(C.green).padding(16.dp),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (code.isEmpty()) T("······", size = 34.sp, color = C.dim)
                        inner()
                    }
                },
            )
            Spacer(Modifier.height(12.dp))
            NeonButton(if (vm.pairBusy) "กำลังตรวจ…" else "AUTHORIZE ▶") { if (code.length == 6 && !vm.pairBusy) vm.submitCode(code) }
        } else if (!vm.pairBusy) {
            NeonButton("↻ ลองใหม่", color = C.cyan) { vm.current?.let { vm.startPairing(it) } }
        }
        Spacer(Modifier.height(10.dp))
        NeonButton("ยกเลิก", color = C.red) { vm.goHome() }
        Footer()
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
    T(txt, size = 12.sp, color = col, bold = true, glow = conn == ConnState.CONNECTED)
}

@Composable
fun RemoteScreen(vm: RemoteVM) {
    val d = vm.current
    var numpad by remember { mutableStateOf(false) }
    var kb by remember { mutableStateOf(false) }
    var txt by remember { mutableStateOf("") }
    val keyH = Modifier.fillMaxWidth().height(52.dp)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.panel(C.dim).clickable { vm.goHome() }.padding(horizontal = 10.dp, vertical = 8.dp)) {
                T("◀ TARGETS", size = 12.sp, color = C.green)
            }
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.clickable {
                if (vm.conn == ConnState.DENIED) vm.retryNow()
            }) {
                T(d?.name ?: "", size = 12.sp, color = C.text)
                StatusLine(vm.conn)
            }
        }

        if (vm.conn == ConnState.WAIT_APPROVAL) {
            Box(Modifier.fillMaxWidth().panel(C.amber).padding(12.dp)) {
                T("กด “ใช่ / อนุญาต” บนหน้าจอทีวี เพื่อเชื่อมต่อ (ครั้งเดียว)", size = 13.sp, color = C.amber, bold = true)
            }
        }

        // เทอร์มินัล
        Column(Modifier.fillMaxWidth().panel(C.dim).padding(10.dp)) {
            val lines = vm.logs.takeLast(3)
            lines.forEach { T(it, size = 11.sp, color = C.dim) }
            T("> █", size = 11.sp, color = C.green)
        }

        // Power
        HackKey("POWER", Modifier.fillMaxWidth().height(48.dp), color = C.red, size = 16.sp) { vm.key(Key.POWER) }

        // D-pad
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HackKey("▲", Modifier.size(84.dp, 62.dp), repeat = true, size = 22.sp) { vm.key(Key.UP) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HackKey("◀", Modifier.size(62.dp, 84.dp), repeat = true, size = 22.sp) { vm.key(Key.LEFT) }
                HackKey("OK", Modifier.size(84.dp), color = C.cyan, shape = CircleShape, size = 20.sp) { vm.key(Key.OK) }
                HackKey("▶", Modifier.size(62.dp, 84.dp), repeat = true, size = 22.sp) { vm.key(Key.RIGHT) }
            }
            HackKey("▼", Modifier.size(84.dp, 62.dp), repeat = true, size = 22.sp) { vm.key(Key.DOWN) }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HackKey("BACK", Modifier.weight(1f).height(52.dp), size = 14.sp) { vm.key(Key.BACK) }
            HackKey("HOME", Modifier.weight(1f).height(52.dp), size = 14.sp, color = C.cyan) { vm.key(Key.HOME) }
            HackKey("MENU", Modifier.weight(1f).height(52.dp), size = 14.sp) { vm.key(Key.MENU) }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                T("VOL", size = 11.sp, color = C.dim)
                HackKey("+", keyH, repeat = true, size = 24.sp) { vm.key(Key.VOL_UP) }
                HackKey("MUTE", keyH, color = C.amber, size = 13.sp) { vm.key(Key.MUTE) }
                HackKey("−", keyH, repeat = true, size = 24.sp) { vm.key(Key.VOL_DOWN) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                T("CH", size = 11.sp, color = C.dim)
                HackKey("+", keyH, repeat = true, size = 24.sp) { vm.key(Key.CH_UP) }
                HackKey("INFO", keyH, color = C.amber, size = 13.sp) { vm.key(Key.INFO) }
                HackKey("−", keyH, repeat = true, size = 24.sp) { vm.key(Key.CH_DOWN) }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HackKey("<<", Modifier.weight(1f).height(48.dp), size = 15.sp) { vm.key(Key.REWIND) }
            HackKey("▶/❚❚", Modifier.weight(1.4f).height(48.dp), size = 15.sp, color = C.cyan) { vm.key(Key.PLAY_PAUSE) }
            HackKey("■", Modifier.weight(1f).height(48.dp), size = 15.sp) { vm.key(Key.STOP) }
            HackKey(">>", Modifier.weight(1f).height(48.dp), size = 15.sp) { vm.key(Key.FFWD) }
        }

        T("APPS", size = 11.sp, color = C.dim, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            APPS.forEach { a ->
                Box(
                    Modifier.panel(C.cyan).clickable { vm.launch(a) }.padding(horizontal = 14.dp, vertical = 12.dp),
                ) { T(a.label, size = 12.sp, color = C.cyan, bold = true) }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).panel(if (numpad) C.green else C.dim).clickable { numpad = !numpad }.padding(vertical = 12.dp),
                contentAlignment = Alignment.Center) { T("NUMPAD", size = 12.sp, color = if (numpad) C.green else C.dim, bold = true) }
            Box(Modifier.weight(1f).panel(if (kb) C.green else C.dim).clickable { kb = !kb }.padding(vertical = 12.dp),
                contentAlignment = Alignment.Center) { T("KEYBOARD", size = 12.sp, color = if (kb) C.green else C.dim, bold = true) }
        }

        if (numpad) {
            val rows = listOf(
                listOf(Key.N1, Key.N2, Key.N3), listOf(Key.N4, Key.N5, Key.N6),
                listOf(Key.N7, Key.N8, Key.N9), listOf(null, Key.N0, null),
            )
            rows.forEach { r ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    r.forEach { k ->
                        if (k == null) Spacer(Modifier.weight(1f).height(48.dp))
                        else HackKey(k.lg, Modifier.weight(1f).height(48.dp), size = 18.sp) { vm.key(k) }
                    }
                }
            }
        }

        if (kb) {
            BasicTextField(
                value = txt, onValueChange = { txt = it }, singleLine = true,
                textStyle = TextStyle(color = C.green, fontSize = 16.sp, fontFamily = FontFamily.Monospace),
                cursorBrush = SolidColor(C.green),
                modifier = Modifier.fillMaxWidth().panel(C.dim).padding(12.dp),
                decorationBox = { inner ->
                    if (txt.isEmpty()) T("พิมพ์ข้อความส่งไปที่ทีวี", size = 14.sp, color = C.dim)
                    inner()
                },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HackKey("SEND", Modifier.weight(1f).height(48.dp), size = 14.sp) {
                    if (txt.isNotEmpty()) { vm.sendText(txt); txt = "" }
                }
                HackKey("⌫", Modifier.weight(1f).height(48.dp), size = 18.sp, color = C.amber, repeat = true) { vm.backspace() }
                HackKey("ENTER", Modifier.weight(1f).height(48.dp), size = 14.sp, color = C.cyan) { vm.key(Key.OK) }
            }
        }

        Footer()
    }
}
