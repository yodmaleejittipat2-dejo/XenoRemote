package com.jittipat.xenoremote

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/** เก็บรายการทีวี + ใบรับรองของแอป (ทำให้ไม่ต้องกรอกรหัสซ้ำ) */
class Store(ctx: Context) {
    private val sp: SharedPreferences = ctx.getSharedPreferences("xeno", Context.MODE_PRIVATE)

    fun devices(): List<TvDevice> {
        val arr = JSONArray(sp.getString("devices", "[]") ?: "[]")
        val out = ArrayList<TvDevice>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val macs = ArrayList<String>()
            val ma = o.optJSONArray("macs")
            if (ma != null) for (j in 0 until ma.length()) macs.add(ma.getString(j))
            out.add(
                TvDevice(
                    ip = o.getString("ip"),
                    type = TvType.valueOf(o.getString("type")),
                    name = o.optString("name", o.getString("ip")),
                    clientKey = o.optString("key", ""),
                    macs = macs,
                    paired = o.optBoolean("paired", false),
                )
            )
        }
        return out
    }

    private fun write(list: List<TvDevice>) {
        val arr = JSONArray()
        for (d in list) {
            arr.put(
                JSONObject().put("ip", d.ip).put("type", d.type.name).put("name", d.name)
                    .put("key", d.clientKey).put("paired", d.paired)
                    .put("macs", JSONArray(d.macs))
            )
        }
        sp.edit().putString("devices", arr.toString()).apply()
    }

    fun save(d: TvDevice) {
        val list = devices().toMutableList()
        val i = list.indexOfFirst { it.ip == d.ip }
        if (i >= 0) list[i] = d else list.add(d)
        write(list)
    }

    fun remove(ip: String) {
        write(devices().filter { it.ip != ip })
        if (last == ip) last = null
    }

    var theme: String?
        get() = sp.getString("theme", null)
        set(v) { sp.edit().putString("theme", v).apply() }

    var haptic: Boolean
        get() = sp.getBoolean("haptic", true)
        set(v) { sp.edit().putBoolean("haptic", v).apply() }

    var bootFx: Boolean
        get() = sp.getBoolean("bootfx", true)
        set(v) { sp.edit().putBoolean("bootfx", v).apply() }

    fun macros(): List<Macro> {
        if (!sp.contains("macros")) return DEFAULT_MACROS
        return try {
            val arr = JSONArray(sp.getString("macros", "[]"))
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val st = o.getJSONArray("steps")
                Macro(o.getString("name"), (0 until st.length()).map { st.getString(it) })
            }
        } catch (_: Exception) { DEFAULT_MACROS }
    }

    fun saveMacros(list: List<Macro>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("name", it.name).put("steps", JSONArray(it.steps))) }
        sp.edit().putString("macros", arr.toString()).apply()
    }

    var last: String?
        get() = sp.getString("last", null)
        set(v) { sp.edit().putString("last", v).apply() }

    var certB64: String?
        get() = sp.getString("cert", null)
        set(v) { sp.edit().putString("cert", v).apply() }

    var keyB64: String?
        get() = sp.getString("pkey", null)
        set(v) { sp.edit().putString("pkey", v).apply() }
}

object TrustAll {
    val manager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
    }
    val context: SSLContext = SSLContext.getInstance("TLS").apply {
        init(null, arrayOf<TrustManager>(manager), SecureRandom())
    }
}

/** ตัวตนของแอป (ใบรับรอง self-signed) ที่ทีวี Google TV จดจำหลังจับคู่ */
class Identity(private val key: PrivateKey, val cert: X509Certificate) {
    private val ctx: SSLContext by lazy {
        val pw = "xeno".toCharArray()
        val ks = KeyStore.getInstance("PKCS12")
        ks.load(null, null)
        ks.setKeyEntry("xeno", key, pw, arrayOf<java.security.cert.Certificate>(cert))
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(ks, pw)
        SSLContext.getInstance("TLS").apply {
            init(kmf.keyManagers, arrayOf<TrustManager>(TrustAll.manager), SecureRandom())
        }
    }

    fun open(host: String, port: Int, readTimeoutMs: Int): SSLSocket {
        val s = ctx.socketFactory.createSocket() as SSLSocket
        try {
            s.connect(InetSocketAddress(host, port), 5000)
            s.soTimeout = readTimeoutMs
            s.startHandshake()
        } catch (e: Exception) {
            try { s.close() } catch (_: Exception) {}
            throw e
        }
        return s
    }

    companion object {
        @Volatile private var inst: Identity? = null

        @Synchronized
        fun load(store: Store): Identity {
            inst?.let { return it }
            val k = store.keyB64
            val c = store.certB64
            if (k != null && c != null) {
                try {
                    val priv = KeyFactory.getInstance("RSA")
                        .generatePrivate(PKCS8EncodedKeySpec(Base64.decode(k, Base64.NO_WRAP)))
                    val cert = CertificateFactory.getInstance("X.509")
                        .generateCertificate(ByteArrayInputStream(Base64.decode(c, Base64.NO_WRAP))) as X509Certificate
                    return Identity(priv, cert).also { inst = it }
                } catch (_: Exception) { /* สร้างใหม่ */ }
            }
            val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val name = X500Name("CN=xeno-remote")
            val now = System.currentTimeMillis()
            val builder = JcaX509v3CertificateBuilder(
                name, BigInteger.valueOf(now), Date(now - 86_400_000L),
                Date(now + 3650L * 86_400_000L), name, kp.public
            )
            builder.addExtension(Extension.basicConstraints, false, BasicConstraints(true))
            val signer = JcaContentSignerBuilder("SHA256withRSA").build(kp.private)
            val cert = JcaX509CertificateConverter().getCertificate(builder.build(signer))
            store.keyB64 = Base64.encodeToString(kp.private.encoded, Base64.NO_WRAP)
            store.certB64 = Base64.encodeToString(cert.encoded, Base64.NO_WRAP)
            return Identity(kp.private, cert).also { inst = it }
        }
    }
}

/** protobuf แบบเขียนเอง (พอสำหรับโปรโตคอลรีโมท Android TV) */
object Pb {
    class Field(val num: Int, val wt: Int, val v: Long, val data: ByteArray)

    fun varint(v0: Long): ByteArray {
        var v = v0
        val o = ByteArrayOutputStream()
        while (true) {
            if (v < 0x80) { o.write(v.toInt()); break }
            o.write(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
        return o.toByteArray()
    }

    fun vint(f: Int, v: Long): ByteArray = varint(((f shl 3) or 0).toLong()) + varint(v)
    fun bytes(f: Int, b: ByteArray): ByteArray = varint(((f shl 3) or 2).toLong()) + varint(b.size.toLong()) + b
    fun str(f: Int, s: String): ByteArray = bytes(f, s.toByteArray(Charsets.UTF_8))

    fun parse(b: ByteArray): List<Field> {
        var i = 0
        val out = ArrayList<Field>()
        fun rv(): Long {
            var shift = 0
            var r = 0L
            while (i < b.size) {
                val x = b[i++].toInt() and 0xFF
                r = r or ((x and 0x7F).toLong() shl shift)
                if ((x and 0x80) == 0) break
                shift += 7
            }
            return r
        }
        while (i < b.size) {
            val tag = rv()
            val num = (tag shr 3).toInt()
            val wt = (tag and 7).toInt()
            when (wt) {
                0 -> out.add(Field(num, wt, rv(), ByteArray(0)))
                2 -> {
                    val len = rv().toInt()
                    val end = minOf(i + len, b.size)
                    out.add(Field(num, wt, 0, b.copyOfRange(i, end)))
                    i = end
                }
                1 -> i += 8
                5 -> i += 4
                else -> return out
            }
        }
        return out
    }

    fun writeFrame(out: OutputStream, msg: ByteArray) {
        out.write(varint(msg.size.toLong()) + msg)
        out.flush()
    }

    fun readFrame(inp: InputStream): ByteArray? {
        var len = 0
        var shift = 0
        while (true) {
            val b = inp.read()
            if (b < 0) return null
            len = len or ((b and 0x7F) shl shift)
            if ((b and 0x80) == 0) break
            shift += 7
        }
        val buf = ByteArray(len)
        var off = 0
        while (off < len) {
            val n = inp.read(buf, off, len - off)
            if (n < 0) return null
            off += n
        }
        return buf
    }
}

object Wol {
    fun send(macs: List<String>, ip: String) {
        val targets = listOf("255.255.255.255", ip.substringBeforeLast('.') + ".255")
        DatagramSocket().use { sock ->
            sock.broadcast = true
            for (mac in macs) {
                val hex = mac.split(':', '-').filter { it.isNotBlank() }
                if (hex.size != 6) continue
                val mb = ByteArray(6) { hex[it].toInt(16).toByte() }
                val payload = ByteArray(6) { 0xFF.toByte() } + ByteArray(16 * 6) { mb[it % 6] }
                for (t in targets) for (port in intArrayOf(9, 7)) {
                    try { sock.send(DatagramPacket(payload, payload.size, InetAddress.getByName(t), port)) } catch (_: Exception) {}
                }
            }
        }
    }
}

object Arp {
    /** พยายามอ่าน MAC จากตาราง ARP (ใช้ไม่ได้บน Android บางรุ่น) */
    fun lookup(ip: String): String? = try {
        File("/proc/net/arp").readLines().drop(1).map { it.trim().split(Regex("\\s+")) }
            .firstOrNull { it.size >= 4 && it[0] == ip && it[3] != "00:00:00:00:00:00" }?.get(3)
    } catch (_: Exception) { null }
}

object Scanner {
    fun localIp(ctx: Context): String? {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val lp = cm.getLinkProperties(cm.activeNetwork) ?: return null
        return lp.linkAddresses.map { it.address }.filterIsInstance<Inet4Address>()
            .firstOrNull()?.hostAddress
    }

    fun defaultName(t: TvType, ip: String) =
        (if (t == TvType.TCL) "TCL / Google TV" else "LG webOS") + " ($ip)"

    fun isDefaultName(d: TvDevice) = d.name.endsWith("(${d.ip})")

    private fun open(host: String, port: Int): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(host, port), 450); true }
    } catch (_: Exception) { false }

    private suspend fun portScan(ctx: Context): List<Pair<String, TvType>> = coroutineScope {
        val me = localIp(ctx) ?: return@coroutineScope emptyList<Pair<String, TvType>>()
        val base = me.substringBeforeLast('.')
        val sem = Semaphore(64)
        (1..254).map { n ->
            async(Dispatchers.IO) {
                sem.withPermit {
                    val host = "$base.$n"
                    when {
                        host == me -> null
                        open(host, 6466) -> host to TvType.TCL
                        open(host, 3000) -> host to TvType.LG
                        else -> null
                    }
                }
            }
        }.awaitAll().filterNotNull()
    }

    /** สแกนพอร์ต + ดึงชื่อทีวีจริงพร้อมกัน */
    suspend fun scan(ctx: Context): List<TvDevice> = coroutineScope {
        val lock = try {
            (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                .createMulticastLock("xeno-scan").apply { setReferenceCounted(false); acquire() }
        } catch (_: Exception) { null }
        try {
            val names = async { try { Discovery.discover(ctx) } catch (_: Exception) { Discovery.Names(emptyMap(), emptyMap(), emptyMap()) } }
            val ports = portScan(ctx)
            val n = names.await()
            val out = LinkedHashMap<String, TvDevice>()
            for ((ip, t) in ports) out[ip] = TvDevice(ip, t, n.nameFor(ip, t) ?: defaultName(t, ip))
            n.atv.forEach { (ip, nm) -> if (ip !in out) out[ip] = TvDevice(ip, TvType.TCL, nm) }
            n.lg.forEach { (ip, nm) -> if (ip !in out) out[ip] = TvDevice(ip, TvType.LG, nm) }
            out.values.toList()
        } finally {
            try { lock?.release() } catch (_: Exception) {}
        }
    }
}
