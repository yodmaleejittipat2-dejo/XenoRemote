package com.jittipat.xenoremote

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.util.Collections
import kotlin.coroutines.resume

/** หา "ชื่อที่ตั้งไว้ในทีวี" ผ่าน mDNS (Google TV) และ SSDP (LG) */
object Discovery {
    data class Names(
        val atv: Map<String, String>,   // _androidtvremote2._tcp  (ชื่ออุปกรณ์)
        val cast: Map<String, String>,  // _googlecast._tcp TXT fn
        val lg: Map<String, String>,    // SSDP friendlyName
    ) {
        fun nameFor(ip: String, t: TvType): String? =
            if (t == TvType.TCL) atv[ip] ?: cast[ip] else lg[ip]
    }

    suspend fun discover(ctx: Context, ms: Long = 4000): Names = coroutineScope {
        val a = async { nsd(ctx, "_androidtvremote2._tcp.", ms, null) }
        val c = async { nsd(ctx, "_googlecast._tcp.", ms, "fn") }
        val l = async(Dispatchers.IO) { ssdpLg(ms) }
        Names(a.await(), c.await(), l.await())
    }

    private suspend fun nsd(ctx: Context, type: String, ms: Long, txtKey: String?): Map<String, String> {
        val mgr = ctx.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return emptyMap()
        val found = Collections.synchronizedList(ArrayList<NsdServiceInfo>())
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceFound(serviceInfo: NsdServiceInfo) { found.add(serviceInfo) }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
        }
        try { mgr.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener) } catch (_: Exception) { return emptyMap() }
        delay(ms * 6 / 10)
        try { mgr.stopServiceDiscovery(listener) } catch (_: Exception) {}
        val list = synchronized(found) { found.distinctBy { it.serviceName } }
        val out = HashMap<String, String>()
        for (s in list) {
            val r = withTimeoutOrNull(1500) { resolve(mgr, s) } ?: continue
            @Suppress("DEPRECATION")
            val host = r.host
            if (host !is Inet4Address) continue
            val ip = host.hostAddress ?: continue
            val name = if (txtKey != null) r.attributes[txtKey]?.let { String(it, Charsets.UTF_8) }
            else unescape(r.serviceName)
            if (!name.isNullOrBlank()) out[ip] = name.trim()
        }
        return out
    }

    @Suppress("DEPRECATION")
    private suspend fun resolve(mgr: NsdManager, s: NsdServiceInfo): NsdServiceInfo? =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                try {
                    mgr.resolveService(s, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                            if (cont.isActive) cont.resume(null)
                        }
                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            if (cont.isActive) cont.resume(serviceInfo)
                        }
                    })
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }

    /** ถอดรหัสชื่อแบบ DNS-SD เช่น "My\032TV" หรือ byte แบบ \DDD ให้เป็นข้อความ UTF-8 */
    fun unescape(s: String): String {
        if (!s.contains('\\')) return s
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 3 < s.length &&
                s[i + 1].isDigit() && s[i + 2].isDigit() && s[i + 3].isDigit()
            ) {
                out.write(s.substring(i + 1, i + 4).toInt() and 0xFF)
                i += 4
            } else if (c == '\\' && i + 1 < s.length) {
                out.write(s[i + 1].toString().toByteArray(Charsets.UTF_8))
                i += 2
            } else {
                var j = i
                while (j < s.length && s[j] != '\\') j++
                out.write(s.substring(i, j).toByteArray(Charsets.UTF_8))
                i = j
            }
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    private fun ssdpLg(ms: Long): Map<String, String> {
        val locs = LinkedHashMap<String, String>()
        try {
            DatagramSocket().use { sock ->
                sock.soTimeout = 400
                val msg = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\n" +
                    "MX: 2\r\nST: urn:lge-com:service:webos-second-screen:1\r\n\r\n").toByteArray()
                val group = InetAddress.getByName("239.255.255.250")
                repeat(2) { sock.send(DatagramPacket(msg, msg.size, group, 1900)) }
                val end = System.currentTimeMillis() + ms * 6 / 10
                val buf = ByteArray(4096)
                while (System.currentTimeMillis() < end) {
                    val p = DatagramPacket(buf, buf.size)
                    try { sock.receive(p) } catch (_: SocketTimeoutException) { continue }
                    val txt = String(p.data, 0, p.length)
                    val loc = Regex("(?im)^location:\\s*(\\S+)").find(txt)?.groupValues?.get(1) ?: continue
                    val ip = p.address?.hostAddress ?: continue
                    if (!locs.containsKey(ip)) locs[ip] = loc
                }
            }
        } catch (_: Exception) {}
        val out = HashMap<String, String>()
        for ((ip, loc) in locs) {
            try {
                val con = URL(loc).openConnection() as HttpURLConnection
                con.connectTimeout = 1500
                con.readTimeout = 1500
                val xml = con.inputStream.use { String(it.readBytes(), Charsets.UTF_8) }
                con.disconnect()
                val name = Regex("<friendlyName>(.*?)</friendlyName>", RegexOption.DOT_MATCHES_ALL)
                    .find(xml)?.groupValues?.get(1)?.let { xmlDecode(it).trim() }
                if (!name.isNullOrBlank()) out[ip] = name
            } catch (_: Exception) {}
        }
        return out
    }

    private fun xmlDecode(s: String) = s.replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&amp;", "&")
}
