package com.jittipat.xenoremote

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.Executors
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import java.math.BigInteger

private fun unsigned(n: BigInteger): ByteArray {
    val b = n.toByteArray()
    return if (b.size > 1 && b[0] == 0.toByte()) b.copyOfRange(1, b.size) else b
}

private fun outer(inner: ByteArray): ByteArray = Pb.vint(1, 2) + Pb.vint(2, 200) + inner

/** จับคู่กับ Google TV / Android TV (พอร์ต 6467) — ทำครั้งเดียว */
class AtvPairing(private val ip: String, private val id: Identity) {
    private var sock: SSLSocket? = null
    private var out: OutputStream? = null
    private var inp: InputStream? = null
    private val enc = Pb.vint(1, 3) + Pb.vint(2, 6) // HEX 6 หลัก

    fun start() {
        val s = id.open(ip, 6467, 10_000)
        sock = s; out = s.outputStream; inp = s.inputStream
        send(outer(Pb.bytes(10, Pb.str(1, "atvremote") + Pb.str(2, "XENO REMOTE"))))
        while (true) {
            val f = readOuter()
            when {
                f.any { it.num == 11 } -> send(outer(Pb.bytes(20, Pb.bytes(1, enc) + Pb.vint(3, 1))))
                f.any { it.num == 20 } -> send(outer(Pb.bytes(30, Pb.bytes(1, enc) + Pb.vint(2, 1))))
                f.any { it.num == 31 } -> return
            }
        }
    }

    fun finish(codeRaw: String) {
        val code = codeRaw.trim().uppercase()
        if (code.length != 6 || !code.all { it in "0123456789ABCDEF" }) throw IOException("รหัสต้องเป็น 6 ตัว (0-9, A-F)")
        val s = sock ?: throw IOException("ยังไม่ได้เชื่อมต่อ")
        val cp = id.cert.publicKey as RSAPublicKey
        val sp = s.session.peerCertificates[0].publicKey as RSAPublicKey
        val md = MessageDigest.getInstance("SHA-256")
        md.update(unsigned(cp.modulus)); md.update(unsigned(cp.publicExponent))
        md.update(unsigned(sp.modulus)); md.update(unsigned(sp.publicExponent))
        val tail = code.substring(2)
        md.update(ByteArray(2) { tail.substring(it * 2, it * 2 + 2).toInt(16).toByte() })
        val hash = md.digest()
        if ((hash[0].toInt() and 0xFF) != code.substring(0, 2).toInt(16)) throw IOException("รหัสไม่ถูกต้อง ลองดูรหัสบนทีวีอีกครั้ง")
        send(outer(Pb.bytes(40, Pb.bytes(1, hash))))
        while (true) {
            val f = readOuter()
            if (f.any { it.num == 41 }) { close(); return }
        }
    }

    private fun readOuter(): List<Pb.Field> {
        val raw = Pb.readFrame(inp ?: throw IOException("ปิดแล้ว")) ?: throw IOException("ทีวีตัดการเชื่อมต่อ")
        val f = Pb.parse(raw)
        val st = f.firstOrNull { it.num == 2 }?.v ?: 200L
        if (st != 200L) throw IOException("ทีวีตอบกลับสถานะ $st (รหัสผิด?)")
        return f
    }

    private fun send(b: ByteArray) { Pb.writeFrame(out ?: throw IOException("ปิดแล้ว"), b) }

    fun close() { try { sock?.close() } catch (_: Exception) {} }
}

/** รีโมท Google TV / Android TV (พอร์ต 6466) ด้วยใบรับรองที่จับคู่ไว้ */
class AtvClient(
    private val dev: TvDevice,
    private val store: Store,
    private val cb: ClientCallback,
) : TvClient {
    override val caps: Set<Cap> = emptySet()
    @Volatile private var closed = false
    @Volatile private var started = false
    @Volatile private var sock: SSLSocket? = null
    @Volatile private var out: OutputStream? = null
    private val writer = Executors.newSingleThreadExecutor()
    private val lock = Any()
    private var imeCounter = 0L
    private var fieldCounter = 0L

    override fun connect() {
        Thread { run() }.apply { isDaemon = true; start() }
    }

    private fun run() {
        try {
            cb.onState(ConnState.CONNECTING, "> เชื่อมต่อ TCL ${dev.ip} ...")
            val s = Identity.load(store).open(dev.ip, 6466, 20_000)
            sock = s
            out = s.outputStream
            val inp = s.inputStream
            while (!closed) {
                val raw = Pb.readFrame(inp) ?: break
                handle(raw)
            }
            if (!closed) cb.onState(ConnState.OFFLINE, "> ทีวีตัดการเชื่อมต่อ")
        } catch (e: SSLException) {
            if (!closed) cb.onState(ConnState.NEED_PAIRING, "> ทีวียังไม่รู้จักแอป (SSL)")
        } catch (e: SocketTimeoutException) {
            if (!closed) cb.onState(ConnState.OFFLINE, "> ทีวีไม่ตอบสนอง")
        } catch (e: IOException) {
            if (!closed) cb.onState(ConnState.OFFLINE, "> ติดต่อทีวีไม่ได้")
        } catch (e: Exception) {
            if (!closed) cb.onState(ConnState.OFFLINE, "> ผิดพลาด: ${e.message}")
        }
    }

    private fun handle(raw: ByteArray) {
        for (f in Pb.parse(raw)) {
            when (f.num) {
                1 -> { // remote_configure
                    val supported = Pb.parse(f.data).firstOrNull { it.num == 1 }?.v ?: 0L
                    val active = (1L or 2L or 4L or 32L or 64L or 512L) and supported
                    val info = Pb.vint(3, 1) + Pb.str(4, "1") + Pb.str(5, "atvremote") + Pb.str(6, "1.0.0")
                    write(Pb.bytes(1, Pb.vint(1, active) + Pb.bytes(2, info)))
                    activeFeatures = active
                    Pb.parse(f.data).firstOrNull { it.num == 2 }?.let { di ->
                        val p = Pb.parse(di.data)
                        val m = LinkedHashMap<String, String>()
                        p.firstOrNull { it.num == 2 }?.let { m["VENDOR"] = String(it.data, Charsets.UTF_8) }
                        p.firstOrNull { it.num == 1 }?.let { m["MODEL"] = String(it.data, Charsets.UTF_8) }
                        p.firstOrNull { it.num == 6 }?.let { m["REMOTE SVC"] = String(it.data, Charsets.UTF_8) }
                        if (m.isNotEmpty()) cb.onInfo(m)
                    }
                }
                2 -> write(Pb.bytes(2, Pb.vint(1, if (activeFeatures != 0L) activeFeatures else 615L))) // set_active
                8 -> { // ping
                    val v = Pb.parse(f.data).firstOrNull { it.num == 1 }?.v ?: 0L
                    write(Pb.bytes(9, Pb.vint(1, v)))
                }
                40 -> {
                    val on = Pb.parse(f.data).firstOrNull { it.num == 1 }?.v == 1L
                    cb.onPower(on)
                    if (!started) { started = true; cb.onState(ConnState.CONNECTED) }
                }
                50 -> {
                    val p = Pb.parse(f.data)
                    val max = p.firstOrNull { it.num == 6 }?.v ?: 0L
                    val lvl = p.firstOrNull { it.num == 7 }?.v ?: 0L
                    val mu = (p.firstOrNull { it.num == 8 }?.v ?: 0L) == 1L
                    if (max > 0) cb.onVolume(lvl.toInt(), max.toInt(), mu)
                }
                20 -> { // ime_key_inject
                    val p = Pb.parse(f.data)
                    p.firstOrNull { it.num == 1 }?.let { a ->
                        Pb.parse(a.data).firstOrNull { it.num == 1 }?.let { imeCounter = it.v }
                    }
                    p.firstOrNull { it.num == 2 }?.let { t ->
                        Pb.parse(t.data).firstOrNull { it.num == 1 }?.let { fieldCounter = it.v }
                    }
                }
                22 -> { // ime_show_request
                    Pb.parse(f.data).firstOrNull { it.num == 2 }?.let { t ->
                        Pb.parse(t.data).firstOrNull { it.num == 1 }?.let { fieldCounter = it.v }
                    }
                }
            }
        }
    }

    @Volatile private var activeFeatures = 0L

    private fun write(msg: ByteArray) {
        writer.execute {
            try {
                synchronized(lock) { out?.let { Pb.writeFrame(it, msg) } }
            } catch (_: Exception) {}
        }
    }

    private fun keyCode(code: Int) = write(Pb.bytes(10, Pb.vint(1, code.toLong()) + Pb.vint(2, 3)))

    override fun send(key: Key) = keyCode(key.atv)
    override fun backspace() = keyCode(67)

    override fun launch(app: AppShortcut) = launchId(app.atvLink)

    override fun launchId(id: String) {
        write(Pb.bytes(90, Pb.str(1, id)))
    }

    override fun switchInput(id: String) {
        id.toIntOrNull()?.let { keyCode(it) }
    }

    override fun text(s: String) {
        if (s.isEmpty()) return
        val len = s.length.toLong()
        val obj = Pb.vint(1, len) + Pb.vint(2, len) + Pb.str(3, s)
        val edit = Pb.vint(1, 1) + Pb.bytes(2, obj)
        write(Pb.bytes(21, Pb.vint(1, imeCounter) + Pb.vint(2, fieldCounter) + Pb.bytes(3, edit)))
    }

    override fun close() {
        closed = true
        try { sock?.close() } catch (_: Exception) {}
        writer.shutdown()
    }
}
