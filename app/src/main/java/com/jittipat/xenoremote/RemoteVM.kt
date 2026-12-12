package com.jittipat.xenoremote

import android.app.Application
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

    private var client: TvClient? = null
    private var retry: Job? = null
    private var pairing: AtvPairing? = null
    private var gen = 0
    private var sslFails = 0
    private var foreground = true

    init {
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

    fun forget(d: TvDevice) {
        store.remove(d.ip)
        refresh()
    }

    fun goHome() {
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
            found = r
            scanning = false
        }
    }

    // ---------- การเชื่อมต่อ ----------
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
        val g = ++gen
        val cb = object : ClientCallback {
            override fun onState(s: ConnState, msg: String) { main.post { if (g == gen) handleState(s, msg) } }
            override fun onKey(key: String) { main.post { if (g == gen) saveKey(key) } }
            override fun onMacs(macs: List<String>) { main.post { if (g == gen) saveMacs(macs) } }
        }
        client = when (d.type) {
            TvType.LG -> {
                val json = ctx.assets.open("handshake.json").bufferedReader().use { it.readText() }
                LgClient(d, json, cb)
            }
            TvType.TCL -> AtvClient(d, store, cb)
        }
        client?.connect()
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
        current?.let { update(it.copy(macs = macs)) }
    }

    fun onForeground(fg: Boolean) {
        foreground = fg
        if (fg) {
            if (screen == Screen.REMOTE && current != null && client == null) startClient()
        } else {
            retry?.cancel()
            if (screen == Screen.REMOTE) { gen++; client?.close(); client = null; conn = ConnState.IDLE }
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
    fun sendText(s: String) { client?.text(s) }
    fun backspace() { client?.backspace() }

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
