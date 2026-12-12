package com.jittipat.xenoremote

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** LG webOS: WebSocket (SSAP) พอร์ต 3000 / 3001 — จับคู่ครั้งเดียว แล้วใช้ client-key เดิมตลอด */
class LgClient(
    private val dev: TvDevice,
    private val registerJson: String,
    private val cb: ClientCallback,
) : TvClient {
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
    private var muted = false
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
        when {
            type == "response" && id == "register_0" ->
                if (p?.optString("pairingType") == "PROMPT") cb.onState(ConnState.WAIT_APPROVAL, "> รอกดอนุญาตบนทีวี")
            type == "registered" -> {
                val key = p?.optString("client-key").orEmpty()
                if (key.isNotEmpty()) cb.onKey(key)
                request("ssap://com.webos.service.networkinput/getPointerInputSocket", null, "ptr")
                request("ssap://com.webos.service.connectionmanager/getinfo", null, "net")
            }
            type == "error" && id == "register_0" ->
                cb.onState(ConnState.DENIED, "> ทีวีปฏิเสธการจับคู่")
            id == "ptr" && p != null -> {
                val path = p.optString("socketPath")
                if (path.isNotEmpty()) openPointer(path)
            }
            id == "net" && p != null -> {
                val macs = LinkedHashSet<String>()
                collectMacs(p, macs)
                if (macs.isNotEmpty()) cb.onMacs(macs.toList())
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
            is org.json.JSONArray -> for (i in 0 until o.length()) collectMacs(o.opt(i), out)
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
            Key.MUTE -> { muted = !muted; request("ssap://audio/setMute", JSONObject().put("mute", muted)) }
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

    override fun launch(app: AppShortcut) {
        request("ssap://system.launcher/launch", JSONObject().put("id", app.lgId))
    }

    override fun text(s: String) {
        request("ssap://com.webos.service.ime/insertText", JSONObject().put("text", s).put("replace", 0))
    }

    override fun backspace() {
        request("ssap://com.webos.service.ime/deleteCharacters", JSONObject().put("count", 1))
    }

    override fun close() {
        closed = true
        try { ptr?.close(1000, null) } catch (_: Exception) {}
        try { ws?.close(1000, null) } catch (_: Exception) {}
        http.dispatcher.executorService.shutdown()
    }
}
