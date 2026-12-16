package com.jittipat.xenoremote

import android.app.Application
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed class UpdState {
    object Idle : UpdState()
    object Checking : UpdState()
    object UpToDate : UpdState()
    data class Available(val info: Updater.Info) : UpdState()
    data class Downloading(val pct: Int) : UpdState()
    data class Ready(val file: java.io.File, val hint: String = "") : UpdState()
    data class Error(val msg: String) : UpdState()
}

class RemoteVM(app: Application) : AndroidViewModel(app) {
    private val ctx = app.applicationContext
    private val store = Store(ctx)
    private val main = Handler(Looper.getMainLooper())

    var screen by mutableStateOf(Screen.HOME)
        private set
    private var backScreen = Screen.HOME
    var devices by mutableStateOf(store.devices())
        private set
    var found by mutableStateOf<List<TvDevice>>(emptyList())
        private set
    var scanning by mutableStateOf(false)
        private set
    var conn by mutableStateOf(ConnState.IDLE)
        private set
    var current by mutableStateOf<TvDevice?>(null)
        private set
    var pairMsg by mutableStateOf("")
        private set
    var pairReady by mutableStateOf(false)
        private set
    var pairBusy by mutableStateOf(false)
        private set
    val logs = mutableStateListOf<String>()
    var upd by mutableStateOf<UpdState>(UpdState.Idle)
        private set
    val versionText: String = try { "v${Updater.installedName(app)} (build ${Updater.installedCode(app)})" } catch (_: Exception) { "" }

    // ธีม / ตั้งค่า
    var theme by mutableStateOf(runCatching { ThemeId.valueOf(store.theme ?: "") }.getOrDefault(ThemeId.HACKER))
        private set
    var haptic by mutableStateOf(store.haptic)
        private set
    var bootFx by mutableStateOf(store.bootFx)
        private set
    var booting by mutableStateOf(false)
        private set

    // ข้อมูลทีวีที่เชื่อมอยู่
    var info by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var volume by mutableStateOf<Triple<Int, Int, Boolean>?>(null)
        private set
    var power by mutableStateOf<Boolean?>(null)
        private set
    var tvApps by mutableStateOf<List<Pair<String, String>>>(emptyList())
        private set
    var tvInputs by mutableStateOf<List<Pair<String, String>>>(emptyList())
        private set
    var caps by mutableStateOf<Set<Cap>>(emptySet())
        private set

    var macros by mutableStateOf(store.macros())
        private set
    var macroRunning by mutableStateOf<String?>(null)
        private set
    var castStatus by mutableStateOf("")
        private set
    var casting by mutableStateOf(false)
        private set
    var bcStatus by mutableStateOf("")
        private set

    private var client: TvClient? = null
    private var retry: Job? = null
    private var pairing: AtvPairing? = null
    private var gen = 0
    private var sslFails = 0
    private var foreground = true
    private var macroJob: Job? = null
    private var castJob: Job? = null
    private var server: PhotoServer? = null
    private var caster: AtvCaster? = null
    private var screenIsOff = false

    init {
        Theme.current = theme
        Theme.haptic = haptic
        booting = bootFx && !theme.clean
        val last = store.last
        val d = devices.firstOrNull { it.ip == last }
        if (d != null) connect(d)
        checkUpdate(silent = true)
    }

    fun log(s: String) {
        logs.add(s)
        if (logs.size > 40) logs.removeAt(0)
    }

    private fun refresh() { devices = store.devices() }

    // ---------- ตั้งค่า ----------
    fun openSettings() {
        if (screen != Screen.SETTINGS) backScreen = screen
        screen = Screen.SETTINGS
    }

    fun closeSettings() {
        screen = backScreen
        if (screen == Screen.REMOTE && conn != ConnState.CONNECTED) startClient()
    }

    fun setThemeId(t: ThemeId) {
        theme = t
        Theme.current = t
        store.theme = t.name
    }

    fun changeHaptic(v: Boolean) { haptic = v; Theme.haptic = v; store.haptic = v }
    fun changeBootFx(v: Boolean) { bootFx = v; store.bootFx = v }
    fun bootDone() { booting = false }

    // ---------- เลือก / เพิ่มทีวี ----------
    fun connect(d: TvDevice) {
        stopClient()
        current = d
        store.last = d.ip
        sslFails = 0
        if (d.type == TvType.TCL && !d.paired) {
            startPairing(d)
        } else {
            screen = Screen.REMOTE
            startClient()
        }
    }

    fun addAndConnect(d: TvDevice) {
        val existing = store.devices().firstOrNull { it.ip == d.ip }
        val dev = existing ?: d
        store.save(dev)
        refresh()
        connect(dev)
    }

    fun addManual(ip: String, type: TvType) {
        val clean = ip.trim()
        if (clean.isEmpty()) return
        addAndConnect(TvDevice(clean, type, "${type.label} ($clean)"))
    }

    fun rename(d: TvDevice, name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        val nd = d.copy(name = n)
        store.save(nd)
        if (current?.ip == d.ip) current = current?.copy(name = n)
        refresh()
    }

    fun forget(d: TvDevice) {
        store.remove(d.ip)
        refresh()
    }

    fun goHome() {
        stopCast()
        macroJob?.cancel(); macroRunning = null
        stopClient()
        pairing?.close(); pairing = null
        conn = ConnState.IDLE
        screen = Screen.HOME
    }

    fun scan() {
        if (scanning) return
        scanning = true
        found = emptyList()
        viewModelScope.launch {
            val r = try { Scanner.scan(ctx) } catch (_: Exception) { emptyList() }
            // ทีวีที่บันทึกไว้ด้วยชื่อ IP → เปลี่ยนเป็นชื่อจริงของทีวีอัตโนมัติ
            val saved = store.devices()
            r.forEach { f ->
                saved.firstOrNull { it.ip == f.ip }?.let { s ->
                    if (Scanner.isDefaultName(s) && !Scanner.isDefaultName(f)) store.save(s.copy(name = f.name))
                }
            }
            refresh()
            found = r
            scanning = false
        }
    }

    // ---------- การเชื่อมต่อ ----------
    private fun handshake() = ctx.assets.open("handshake.json").bufferedReader().use { it.readText() }

    private fun makeClient(d: TvDevice, cb: ClientCallback): TvClient = when (d.type) {
        TvType.LG -> LgClient(d, handshake(), cb)
        TvType.TCL -> AtvClient(d, store, cb)
    }

    private fun stopClient() {
        retry?.cancel()
        gen++
        client?.close()
        client = null
    }

    private fun startClient() {
        val d = current ?: return
        retry?.cancel()
        client?.close()
        client = null
        conn = ConnState.CONNECTING
        info = emptyMap(); volume = null; power = null; tvApps = emptyList(); tvInputs = emptyList()
        val g = ++gen
        val cb = object : ClientCallback {
            fun post(f: () -> Unit) { main.post { if (g == gen) f() } }
            override fun onState(s: ConnState, msg: String) = post { handleState(s, msg) }
            override fun onKey(key: String) = post { saveKey(key) }
            override fun onMacs(macs: List<String>) = post { saveMacs(macs) }
            override fun onInfo(info: Map<String, String>) = post { this@RemoteVM.info = this@RemoteVM.info + info }
            override fun onVolume(level: Int, max: Int, muted: Boolean) = post { volume = Triple(level, max, muted) }
            override fun onApps(apps: List<Pair<String, String>>) = post { tvApps = apps }
            override fun onInputs(inputs: List<Pair<String, String>>) = post { tvInputs = inputs }
            override fun onPower(on: Boolean) = post { power = on }
            override fun onError(msg: String) = post { log("> $msg") }
        }
        val c = makeClient(d, cb)
        client = c
        caps = c.caps
        c.connect()
    }

    private fun handleState(s: ConnState, msg: String) {
        if (msg.isNotEmpty()) log(msg)
        when (s) {
            ConnState.CONNECTED -> {
                conn = s
                sslFails = 0
                log("> เชื่อมต่อสำเร็จ // LINK ESTABLISHED")
                current?.let { d ->
                    if (!d.paired) update(d.copy(paired = true))
                    if (d.type == TvType.TCL && d.macs.isEmpty()) {
                        viewModelScope.launch(Dispatchers.IO) {
                            Arp.lookup(d.ip)?.let { mac -> withContext(Dispatchers.Main) { saveMacs(listOf(mac)) } }
                        }
                    }
                }
            }
            ConnState.NEED_PAIRING -> {
                conn = ConnState.OFFLINE
                sslFails++
                val d = current
                if (d != null && (sslFails >= 3 || !d.paired)) {
                    startPairing(d.copy(paired = false))
                } else scheduleRetry()
            }
            ConnState.OFFLINE -> { conn = s; scheduleRetry() }
            else -> conn = s
        }
    }

    private fun scheduleRetry() {
        if (screen != Screen.REMOTE || !foreground) return
        retry?.cancel()
        retry = viewModelScope.launch {
            delay(3000)
            if (screen == Screen.REMOTE && foreground) startClient()
        }
    }

    fun retryNow() { if (screen == Screen.REMOTE) startClient() }

    private fun update(d: TvDevice) {
        current = d
        store.save(d)
        refresh()
    }

    private fun saveKey(key: String) {
        current?.let { update(it.copy(clientKey = key, paired = true)) }
    }

    private fun saveMacs(macs: List<String>) {
        current?.let { if (it.macs != macs) update(it.copy(macs = macs)) }
    }

    fun onForeground(fg: Boolean) {
        foreground = fg
        if (fg) {
            if (screen == Screen.REMOTE && current != null && client == null) startClient()
        } else {
            retry?.cancel()
            if (screen == Screen.REMOTE && !casting) { gen++; client?.close(); client = null; conn = ConnState.IDLE }
        }
    }

    // ---------- จับคู่ TCL ----------
    fun startPairing(d: TvDevice) {
        stopClient()
        pairing?.close()
        current = d
        screen = Screen.PAIR
        pairReady = false
        pairBusy = true
        pairMsg = "กำลังเชื่อมต่อกับทีวี… (ทีวีต้องเปิดอยู่และต่อไวไฟเดียวกัน)"
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val p = AtvPairing(d.ip, Identity.load(store))
                pairing = p
                p.start()
                withContext(Dispatchers.Main) {
                    pairReady = true; pairBusy = false
                    pairMsg = "ดูรหัส 6 หลักบนหน้าจอทีวี แล้วพิมพ์ด้านล่าง (ทำครั้งเดียว)"
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    pairBusy = false
                    pairMsg = "เชื่อมต่อไม่สำเร็จ: ${e.message ?: "ไม่ทราบสาเหตุ"}"
                }
            }
        }
    }

    fun submitCode(code: String) {
        val d = current ?: return
        val p = pairing ?: return
        pairBusy = true
        pairMsg = "กำลังตรวจรหัส…"
        viewModelScope.launch(Dispatchers.IO) {
            try {
                p.finish(code)
                withContext(Dispatchers.Main) {
                    pairBusy = false
                    pairing = null
                    val ok = d.copy(paired = true)
                    store.save(ok); refresh()
                    log("> จับคู่สำเร็จ ครั้งต่อไปไม่ต้องใส่รหัส")
                    connect(ok)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    pairBusy = false
                    pairMsg = "ผิดพลาด: ${e.message ?: "รหัสไม่ถูกต้อง"} — กด 'ลองใหม่' เพื่อขอรหัสใหม่"
                    pairReady = false
                }
            }
        }
    }

    // ---------- สั่งงาน ----------
    fun key(k: Key) {
        if (k == Key.POWER && conn != ConnState.CONNECTED) {
            val d = current ?: return
            if (d.macs.isEmpty()) {
                log("> ยังไม่รู้ MAC ของทีวี — เปิดทีวีด้วยรีโมตจริงแล้วเชื่อมต่อสักครั้ง")
            } else {
                log("> ส่งสัญญาณปลุกทีวี (Wake-on-LAN)")
                viewModelScope.launch(Dispatchers.IO) { Wol.send(d.macs, d.ip) }
            }
            return
        }
        client?.send(k)
    }

    fun launch(a: AppShortcut) { log("> เปิดแอป ${a.label}"); client?.launch(a) }
    fun launchId(id: String, label: String) { log("> เปิดแอป $label"); client?.launchId(id) }
    fun launchPackage(pkg: String) {
        val p = pkg.trim()
        if (p.isNotEmpty()) launchId("market://launch?id=$p", p)
    }
    fun sendText(s: String) { client?.text(s) }
    fun backspace() { client?.backspace() }
    fun pointerMove(dx: Int, dy: Int) { client?.pointerMove(dx, dy) }
    fun pointerClick() { client?.pointerClick() }
    fun switchInput(id: String, label: String) { log("> สลับไป $label"); client?.switchInput(id) }
    fun toast(msg: String) {
        if (msg.isBlank()) return
        log("> ยิงข้อความขึ้นจอ: $msg")
        client?.toast(msg)
    }
    fun screenOff(off: Boolean) {
        screenIsOff = off
        log(if (off) "> ดับจอ (เสียงยังเล่นอยู่)" else "> เปิดจอ")
        client?.screenOff(off)
    }

    // ---------- Macro ----------
    fun saveMacro(m: Macro) {
        val list = macros.filter { it.name != m.name } + m
        macros = list
        store.saveMacros(list)
    }

    fun deleteMacro(m: Macro) {
        macros = macros.filter { it.name != m.name }
        store.saveMacros(macros)
    }

    fun runMacro(m: Macro) {
        macroJob?.cancel()
        macroJob = viewModelScope.launch {
            macroRunning = m.name
            log("> RUN MACRO // ${m.name}")
            for (st in m.steps) {
                val t = st.substringBefore(':')
                val v = st.substringAfter(':', "")
                when (t) {
                    "W" -> {
                        if (conn != ConnState.CONNECTED) {
                            key(Key.POWER)
                            withTimeoutOrNull(25_000) { while (conn != ConnState.CONNECTED) delay(300) }
                        } else if (power == false) {
                            client?.send(Key.POWER)
                        }
                    }
                    "D" -> delay(v.toLongOrNull() ?: 1000L)
                    "K" -> runCatching { Key.valueOf(v) }.getOrNull()?.let { key(it) }
                    "A" -> ATV_APPS.firstOrNull { it.label == v }?.let { launch(it) }
                    "T" -> sendText(v)
                }
                delay(350)
            }
            macroRunning = null
        }
    }

    // ---------- คุมทุกเครื่อง ----------
    fun broadcast(action: String, msg: String = "") {
        val targets = devices.filter { (it.type == TvType.TCL && it.paired) || (it.type == TvType.LG && it.clientKey.isNotBlank()) }
        if (targets.isEmpty()) { bcStatus = "ยังไม่มีทีวีที่จับคู่ไว้"; return }
        bcStatus = "กำลังยิงคำสั่งไป ${targets.size} เครื่อง…"
        var done = 0
        var ok = 0
        targets.forEach { d ->
            var c: TvClient? = null
            var finished = false
            var isOn: Boolean? = null
            fun finish(success: Boolean) {
                if (finished) return
                finished = true
                done++
                if (success) ok++
                val cc = c
                main.postDelayed({ cc?.close() }, 1500)
                bcStatus = if (done == targets.size) "เสร็จ: สำเร็จ $ok จาก ${targets.size} เครื่อง" else "สำเร็จ $ok/${targets.size} …"
            }
            val cb = object : ClientCallback {
                override fun onPower(on: Boolean) { main.post { isOn = on } }
                override fun onState(s: ConnState, msg2: String) {
                    main.post {
                        when (s) {
                            ConnState.CONNECTED -> {
                                val cl = c ?: return@post
                                when (action) {
                                    "off" -> if (d.type == TvType.LG || isOn != false) cl.send(Key.POWER)
                                    "mute" -> cl.send(Key.MUTE)
                                    "home" -> cl.send(Key.HOME)
                                    "toast" -> cl.toast(msg)
                                }
                                finish(true)
                            }
                            ConnState.OFFLINE, ConnState.DENIED, ConnState.NEED_PAIRING, ConnState.WAIT_APPROVAL -> finish(false)
                            else -> {}
                        }
                    }
                }
            }
            try {
                c = makeClient(d, cb)
                c?.connect()
                main.postDelayed({ finish(false) }, 10_000)
            } catch (_: Exception) { finish(false) }
        }
    }

    // ---------- ส่งรูปขึ้นทีวี ----------
    fun castPhotos(uris: List<Uri>, delaySec: Int, intervalSec: Int, msg: String) {
        val d = current ?: return
        if (d.type == TvType.LG && conn != ConnState.CONNECTED) {
            castStatus = "ต้องเชื่อมต่อทีวีให้ได้ก่อน (สถานะ ONLINE)"
            return
        }
        castJob?.cancel()
        server?.stop()
        casting = true
        castJob = viewModelScope.launch {
            castStatus = "กำลังเตรียมรูป ${uris.size} รูป…"
            val files = withContext(Dispatchers.IO) { PhotoPrep.prepare(ctx, uris) }
            if (files.isEmpty()) { castStatus = "อ่านรูปไม่ได้"; casting = false; return@launch }
            val ip = Scanner.localIp(ctx)
            if (ip == null) { castStatus = "มือถือยังไม่ได้ต่อไวไฟ"; casting = false; return@launch }
            val srv = PhotoServer(files, intervalSec)
            try { withContext(Dispatchers.IO) { srv.start() } } catch (e: Exception) {
                castStatus = "เปิดเซิร์ฟเวอร์ไม่ได้: ${e.message}"; casting = false; return@launch
            }
            server = srv
            for (s in delaySec downTo 1) { castStatus = "⏱ ยิงขึ้นจอใน $s วินาที…"; delay(1000) }
            log("> CAST ${files.size} รูป → ${d.name}")
            when (d.type) {
                TvType.LG -> {
                    if (msg.isNotBlank()) { client?.toast(msg); delay(600) }
                    client?.openUrl(srv.pageUrl(ip))
                    castStatus = "ขึ้นจอแล้ว 👽 (กด BACK บนรีโมตหรือ 'หยุด' เพื่อปิด)"
                }
                TvType.TCL -> {
                    val cs = caster ?: try { AtvCaster(ctx).also { caster = it } } catch (e: Exception) {
                        castStatus = "มือถือนี้ใช้ Google Cast ไม่ได้ (ไม่มี Google Play services)"
                        casting = false; return@launch
                    }
                    var i = 0
                    while (isActive) {
                        cs.show(d.ip, srv.url(ip, i)) { st -> castStatus = st }
                        if (files.size == 1) break
                        delay(intervalSec.coerceAtLeast(3) * 1000L)
                        i = (i + 1) % files.size
                    }
                }
            }
        }
    }

    fun stopCast() {
        castJob?.cancel()
        castJob = null
        if (casting) {
            if (current?.type == TvType.LG) client?.closeUrl()
            caster?.stop()
        }
        server?.stop()
        server = null
        casting = false
        castStatus = ""
    }

    override fun onCleared() {
        castJob?.cancel()
        server?.stop()
        client?.close()
        super.onCleared()
    }

    // ---------- อัปเดตแอป ----------
    fun checkUpdate(silent: Boolean = false) {
        if (upd is UpdState.Checking || upd is UpdState.Downloading) return
        if (!silent) upd = UpdState.Checking
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val info = Updater.check()
                val mine = Updater.installedCode(ctx)
                withContext(Dispatchers.Main) {
                    upd = if (info.versionCode > mine) UpdState.Available(info)
                    else if (silent) UpdState.Idle else UpdState.UpToDate
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    upd = if (silent) UpdState.Idle else UpdState.Error(e.message ?: "ตรวจอัปเดตไม่สำเร็จ")
                }
            }
        }
    }

    fun downloadUpdate() {
        val a = upd as? UpdState.Available ?: return
        upd = UpdState.Downloading(0)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val f = Updater.download(ctx, a.info) { p -> main.post { upd = UpdState.Downloading(p) } }
                withContext(Dispatchers.Main) { upd = UpdState.Ready(f); installUpdate() }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { upd = UpdState.Error(e.message ?: "ดาวน์โหลดไม่สำเร็จ") }
            }
        }
    }

    fun installUpdate() {
        val r = upd as? UpdState.Ready ?: return
        try {
            val ok = Updater.install(ctx, r.file)
            upd = if (ok) UpdState.Ready(r.file) else UpdState.Ready(r.file, "เปิดสิทธิ์ “ติดตั้งแอปที่ไม่รู้จัก” ให้แอปนี้ แล้วกลับมากดติดตั้งอีกครั้ง")
        } catch (e: Exception) {
            upd = UpdState.Error(e.message ?: "ติดตั้งไม่สำเร็จ")
        }
    }
}
