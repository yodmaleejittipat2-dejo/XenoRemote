package com.jittipat.xenoremote

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** LG webOS: WebSocket (SSAP) พอร์ต 3000 / 3001 — จับคู่ครั้งเดียว แล้วใช้ client-key เดิมตลอด */
class LgClient(
    private val dev: TvDevice,
    private val registerJson: String,
    private val cb: ClientCallback,
) : TvClient {
    override val caps = setOf(Cap.POINTER, Cap.TOAST, Cap.SCREEN_OFF, Cap.BROWSER)

    private val http = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(12, TimeUnit.SECONDS)
        .sslSocketFactory(TrustAll.context.socketFactory, TrustAll.manager)
        .hostnameVerifier { _, _ -> true }
        .build()

    @Volatile private var closed = false
    @Volatile private var ws: WebSocket? = null
    @Volatile private var ptr: WebSocket? = null
    @Volatile private var gotReply = false
    private var triedSecure = false
    @Volatile private var muted = false
    private var playing = true
    private var idc = 0

    override fun connect() {
        cb.onState(ConnState.CONNECTING, "> เชื่อมต่อ LG ${dev.ip} ...")
        open("ws://${dev.ip}:3000")
    }

    private fun open(url: String) {
        val req = Request.Builder().url(url).build()
        ws = http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val j = JSONObject(registerJson)
                if (dev.clientKey.isNotBlank()) j.getJSONObject("payload").put("client-key", dev.clientKey)
                webSocket.send(j.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                gotReply = true
                try { handle(text) } catch (_: Exception) {}
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = lost(webSocket)
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = lost(webSocket)

            private fun lost(webSocket: WebSocket) {
                if (closed || webSocket !== ws) return
                if (!gotReply && !triedSecure && url.startsWith("ws://")) {
                    triedSecure = true
                    open("wss://${dev.ip}:3001")
                } else {
                    cb.onState(ConnState.OFFLINE, "> หลุดการเชื่อมต่อ")
                }
            }
        })
    }

    private fun handle(text: String) {
        val j = JSONObject(text)
        val type = j.optString("type")
        val id = j.optString("id")
        val p = j.optJSONObject("payload")
        if (type == "error") {
            when (id) {
                "register_0" -> cb.onState(ConnState.DENIED, "> ทีวีปฏิเสธการจับคู่")
                "scroff", "scron" -> cb.onError("ทีวีรุ่นนี้ไม่รองรับคำสั่งปิด/เปิดเฉพาะจอ")
                "toast" -> cb.onError("ส่งข้อความขึ้นจอไม่สำเร็จ")
            }
            return
        }
        if (type == "response" && id == "register_0") {
            if (p?.optString("pairingType") == "PROMPT") cb.onState(ConnState.WAIT_APPROVAL, "> รอกดอนุญาตบนทีวี")
            return
        }
        if (type == "registered") {
            val key = p?.optString("client-key").orEmpty()
            if (key.isNotEmpty()) cb.onKey(key)
            request("ssap://com.webos.service.networkinput/getPointerInputSocket", null, "ptr")
            request("ssap://com.webos.service.connectionmanager/getinfo", null, "net")
            request("ssap://system/getSystemInfo", null, "sys")
            request("ssap://com.webos.service.update/getCurrentSWInformation", null, "sw")
            request("ssap://com.webos.applicationManager/listLaunchPoints", null, "apps")
            request("ssap://tv/getExternalInputList", null, "inputs")
            j0("subscribe", "ssap://audio/getVolume", "vol")
            return
        }
        val pl: JSONObject = p ?: return
        when (id) {
            "ptr" -> {
                val path = pl.optString("socketPath")
                if (path.isNotEmpty()) openPointer(path)
            }
            "net" -> {
                val macs = LinkedHashSet<String>()
                collectMacs(pl, macs)
                if (macs.isNotEmpty()) {
                    cb.onMacs(macs.toList())
                    cb.onInfo(mapOf("MAC" to macs.joinToString(" / ")))
                }
            }
            "sys" -> {
                val m = pl.optString("modelName")
                if (m.isNotEmpty()) cb.onInfo(mapOf("MODEL" to m))
            }
            "sw" -> {
                val info = LinkedHashMap<String, String>()
                pl.optString("product_name").takeIf { it.isNotEmpty() }?.let { info["WEBOS"] = it }
                val maj = pl.optString("major_ver"); val min = pl.optString("minor_ver")
                if (maj.isNotEmpty()) info["FIRMWARE"] = "$maj.$min"
                pl.optString("model_name").takeIf { it.isNotEmpty() }?.let { info["BOARD"] = it }
                if (info.isNotEmpty()) cb.onInfo(info)
            }
            "apps" -> {
                val arr = pl.optJSONArray("launchPoints") ?: return
                val list = (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val aid = o.optString("id"); val t = o.optString("title")
                    if (aid.isEmpty()) null else aid to (t.ifEmpty { aid })
                }.sortedBy { it.second.lowercase() }
                cb.onApps(list)
            }
            "inputs" -> {
                val arr = pl.optJSONArray("devices") ?: return
                val list = (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val iid = o.optString("id")
                    if (iid.isEmpty()) null else iid to o.optString("label", iid).ifEmpty { iid }
                }
                cb.onInputs(list)
            }
            "vol" -> {
                val vs = pl.optJSONObject("volumeStatus")
                val level = vs?.optInt("volume", -1) ?: pl.optInt("volume", -1)
                val max = vs?.optInt("maxVolume", 100) ?: 100
                val mu = vs?.optBoolean("muteStatus", false) ?: pl.optBoolean("muted", false)
                muted = mu
                if (level >= 0) cb.onVolume(level, max, mu)
            }
        }
    }

    private fun collectMacs(o: Any?, out: MutableSet<String>) {
        when (o) {
            is JSONObject -> for (k in o.keys()) {
                val v = o.opt(k)
                if (v is String && k.contains("mac", ignoreCase = true) &&
                    Regex("([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}").matches(v)
                ) out.add(v.replace('-', ':').lowercase())
                else collectMacs(v, out)
            }
            is JSONArray -> for (i in 0 until o.length()) collectMacs(o.opt(i), out)
        }
    }

    private fun openPointer(path: String) {
        val req = Request.Builder().url(path).build()
        ptr = http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                cb.onState(ConnState.CONNECTED)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = lost(webSocket)
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = lost(webSocket)
            private fun lost(webSocket: WebSocket) {
                if (!closed && webSocket === ptr) cb.onState(ConnState.OFFLINE, "> ช่องคำสั่งหลุด")
            }
        })
    }

    private fun j0(type: String, uri: String, id: String) {
        ws?.send(JSONObject().put("id", id).put("type", type).put("uri", uri).toString())
    }

    private fun request(uri: String, payload: JSONObject? = null, id: String = "r${++idc}") {
        val j = JSONObject().put("id", id).put("type", "request").put("uri", uri)
        if (payload != null) j.put("payload", payload)
        ws?.send(j.toString())
    }

    private fun button(name: String) {
        ptr?.send("type:button\nname:$name\n\n")
    }

    override fun send(key: Key) {
        when (key) {
            Key.VOL_UP -> request("ssap://audio/volumeUp")
            Key.VOL_DOWN -> request("ssap://audio/volumeDown")
            Key.MUTE -> request("ssap://audio/setMute", JSONObject().put("mute", !muted))
            Key.CH_UP -> request("ssap://tv/channelUp")
            Key.CH_DOWN -> request("ssap://tv/channelDown")
            Key.POWER -> request("ssap://system/turnOff")
            Key.PLAY_PAUSE -> {
                request(if (playing) "ssap://media.controls/pause" else "ssap://media.controls/play")
                playing = !playing
            }
            Key.STOP -> request("ssap://media.controls/stop")
            Key.REWIND -> request("ssap://media.controls/rewind")
            Key.FFWD -> request("ssap://media.controls/fastForward")
            else -> button(key.lg)
        }
    }

    override fun launch(app: AppShortcut) = launchId(app.lgId)

    override fun launchId(id: String) {
        request("ssap://system.launcher/launch", JSONObject().put("id", id))
    }

    override fun text(s: String) {
        request("ssap://com.webos.service.ime/insertText", JSONObject().put("text", s).put("replace", 0))
    }

    override fun backspace() {
        request("ssap://com.webos.service.ime/deleteCharacters", JSONObject().put("count", 1))
    }

    override fun pointerMove(dx: Int, dy: Int) {
        ptr?.send("type:move\ndx:$dx\ndy:$dy\ndown:0\n\n")
    }

    override fun pointerClick() {
        ptr?.send("type:click\n\n")
    }

    override fun toast(msg: String) {
        request("ssap://system.notifications/createToast", JSONObject().put("message", msg), "toast")
    }

    override fun screenOff(off: Boolean) {
        if (off) request("ssap://com.webos.service.tvpower/power/turnOffScreen", null, "scroff")
        else request("ssap://com.webos.service.tvpower/power/turnOnScreen", null, "scron")
    }

    override fun switchInput(id: String) {
        request("ssap://tv/switchInput", JSONObject().put("inputId", id))
    }

    override fun openUrl(url: String) {
        request("ssap://system.launcher/open", JSONObject().put("target", url))
    }

    override fun closeUrl() {
        request("ssap://system.launcher/close", JSONObject().put("id", "com.webos.app.browser"))
    }

    override fun close() {
        closed = true
        try { ptr?.close(1000, null) } catch (_: Exception) {}
        try { ws?.close(1000, null) } catch (_: Exception) {}
        http.dispatcher.executorService.shutdown()
    }
}
