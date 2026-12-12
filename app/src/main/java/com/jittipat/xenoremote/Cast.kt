package com.jittipat.xenoremote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastDevice
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.SessionProvider
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/** ย่อรูปให้ไม่เกิน 1920px แล้วเก็บเป็น JPEG ในแคช */
object PhotoPrep {
    private const val MAX = 1920

    fun prepare(ctx: Context, uris: List<Uri>): List<File> {
        val dir = File(ctx.cacheDir, "cast").apply { deleteRecursively(); mkdirs() }
        val out = ArrayList<File>()
        uris.take(30).forEachIndexed { i, u ->
            try {
                val bmp = decode(ctx, u)
                val f = File(dir, "p$i.jpg")
                f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                bmp.recycle()
                out.add(f)
            } catch (_: Exception) {}
        }
        return out
    }

    private fun decode(ctx: Context, u: Uri): Bitmap {
        if (Build.VERSION.SDK_INT >= 28) {
            val src = ImageDecoder.createSource(ctx.contentResolver, u)
            return ImageDecoder.decodeBitmap(src) { dec, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val s = maxOf(w, h).toFloat() / MAX
                if (s > 1f) dec.setTargetSize((w / s).toInt().coerceAtLeast(1), (h / s).toInt().coerceAtLeast(1))
                dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, o) }
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= MAX) sample *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = sample }
        return ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, o2) }
            ?: throw IOException("อ่านรูปไม่ได้")
    }
}

/** เว็บเซิร์ฟเวอร์จิ๋วในมือถือ ให้ทีวีดึงรูปไปแสดง (ทำงานเฉพาะในวงไวไฟ) */
class PhotoServer(private val files: List<File>, private val intervalSec: Int) {
    @Volatile private var ss: ServerSocket? = null
    val port: Int get() = ss?.localPort ?: 0

    fun start() {
        val s = ServerSocket(0)
        ss = s
        Thread {
            while (!s.isClosed) {
                val c = try { s.accept() } catch (_: Exception) { break }
                Thread { serve(c) }.apply { isDaemon = true }.start()
            }
        }.apply { isDaemon = true }.start()
    }

    fun url(ip: String, i: Int) = "http://$ip:$port/p/$i.jpg"
    fun pageUrl(ip: String) = "http://$ip:$port/show"

    fun stop() { try { ss?.close() } catch (_: Exception) {} }

    private fun serve(c: Socket) {
        try {
            c.use { sock ->
                sock.soTimeout = 15000
                val inp = BufferedReader(InputStreamReader(sock.getInputStream()))
                val line = inp.readLine() ?: return
                while (true) {
                    val h = inp.readLine() ?: break
                    if (h.isEmpty()) break
                }
                val parts = line.split(" ")
                val method = parts.getOrNull(0) ?: "GET"
                val path = (parts.getOrNull(1) ?: "/").substringBefore('?')
                val out = BufferedOutputStream(sock.getOutputStream())
                when {
                    path.startsWith("/p/") -> {
                        val i = path.removePrefix("/p/").removeSuffix(".jpg").toIntOrNull()
                        val f = i?.let { files.getOrNull(it) }
                        if (f == null) reply(out, 404, "text/plain", "not found".toByteArray(), method)
                        else reply(out, 200, "image/jpeg", f.readBytes(), method)
                    }
                    path == "/" || path == "/show" ->
                        reply(out, 200, "text/html; charset=utf-8", page().toByteArray(), method)
                    else -> reply(out, 404, "text/plain", "not found".toByteArray(), method)
                }
                out.flush()
            }
        } catch (_: Exception) {}
    }

    private fun reply(out: OutputStream, code: Int, type: String, body: ByteArray, method: String) {
        val status = if (code == 200) "200 OK" else "404 Not Found"
        val head = "HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n" +
            "Access-Control-Allow-Origin: *\r\nCache-Control: no-cache\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray())
        if (method != "HEAD") out.write(body)
    }

    private fun page(): String {
        val n = files.size
        val ms = intervalSec.coerceAtLeast(2) * 1000
        return "<!doctype html><html><head><meta name=\"viewport\" content=\"width=device-width\">" +
            "<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}" +
            "img{position:fixed;top:0;left:0;width:100%;height:100%;object-fit:contain}</style></head>" +
            "<body><img id=\"i\" src=\"/p/0.jpg\"><script>var n=$n,k=0;" +
            "if(n>1)setInterval(function(){k=(k+1)%n;document.getElementById('i').src='/p/'+k+'.jpg?t='+Date.now();},$ms);" +
            "</script></body></html>"
    }
}

/** ตั้งค่า Google Cast (ใช้ตัวรับมาตรฐานของ Google แสดงรูป) */
class CastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions =
        CastOptions.Builder()
            .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
            .build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

/** แคสต์รูปไปทีวี Google TV ที่มี IP ตรงกับทีวีที่เลือก (ไม่ต้องกดเลือกเครื่องเอง) */
class AtvCaster(ctx: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val router = MediaRouter.getInstance(ctx)
    private val selector = MediaRouteSelector.Builder()
        .addControlCategory(CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID))
        .build()
    @Suppress("DEPRECATION")
    private val castCtx: CastContext = CastContext.getSharedInstance(ctx)
    private var pendingUrl: String? = null
    private var targetIp = ""
    private var status: (String) -> Unit = {}
    private var scanning = false

    private val routeCb = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = tryPick()
        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = tryPick()
    }

    private val sessCb = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) { status("กำลังเปิดตัวรับภาพบนทีวี…") }
        override fun onSessionStarted(session: CastSession, sessionId: String) = loadPending(session)
        override fun onSessionStartFailed(session: CastSession, error: Int) { status("แคสต์ไม่สำเร็จ (รหัส $error)") }
        override fun onSessionEnding(session: CastSession) {}
        override fun onSessionEnded(session: CastSession, error: Int) {}
        override fun onSessionResuming(session: CastSession, sessionId: String) {}
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) = loadPending(session)
        override fun onSessionResumeFailed(session: CastSession, error: Int) {}
        override fun onSessionSuspended(session: CastSession, reason: Int) {}
    }

    init {
        castCtx.sessionManager.addSessionManagerListener(sessCb, CastSession::class.java)
    }

    fun show(tvIp: String, url: String, onStatus: (String) -> Unit) {
        status = onStatus
        targetIp = tvIp
        val s = castCtx.sessionManager.currentCastSession
        if (s != null && s.isConnected && ipOfDevice(s.castDevice) == tvIp) {
            load(s, url)
            return
        }
        pendingUrl = url
        startScan()
    }

    private fun loadPending(s: CastSession) {
        val u = pendingUrl ?: return
        pendingUrl = null
        load(s, u)
    }

    private fun startScan() {
        if (scanning) { tryPick(); return }
        scanning = true
        status("กำลังหาทีวีสำหรับแคสต์…")
        router.addCallback(selector, routeCb, MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
        tryPick()
        main.postDelayed({
            if (scanning) {
                val r = candidates()
                if (r.size == 1) select(r[0])
                else {
                    stopScan()
                    status(if (r.isEmpty()) "ไม่พบทีวีที่รับแคสต์ได้ (ต้องอยู่ไวไฟเดียวกัน และทีวีเปิดอยู่)"
                    else "เจอทีวีหลายเครื่องแต่ IP ไม่ตรง ลองใหม่อีกครั้ง")
                }
            }
        }, 9000)
    }

    private fun candidates() = router.routes.filter { !it.isDefault && it.isEnabled && it.matchesSelector(selector) }

    private fun ipOfDevice(dev: CastDevice?): String? {
        if (dev == null) return null
        for (m in listOf("getInetAddress", "getIpAddress")) {
            try {
                val a = dev.javaClass.getMethod(m).invoke(dev) as? InetAddress
                if (a != null) return a.hostAddress
            } catch (_: Exception) {}
        }
        return null
    }

    private fun ipOf(r: MediaRouter.RouteInfo): String? =
        try { ipOfDevice(CastDevice.getFromBundle(r.extras)) } catch (_: Exception) { null }

    private fun tryPick() {
        if (!scanning) return
        candidates().firstOrNull { ipOf(it) == targetIp }?.let { select(it) }
    }

    private fun select(r: MediaRouter.RouteInfo) {
        stopScan()
        status("กำลังเชื่อมแคสต์กับ ${r.name}…")
        router.selectRoute(r)
    }

    private fun stopScan() {
        if (scanning) {
            scanning = false
            router.removeCallback(routeCb)
        }
    }

    private fun load(s: CastSession, url: String) {
        val client = s.remoteMediaClient
        if (client == null) { status("ตัวรับภาพบนทีวียังไม่พร้อม"); return }
        val md = MediaMetadata(MediaMetadata.MEDIA_TYPE_PHOTO)
        md.putString(MediaMetadata.KEY_TITLE, "XENO//REMOTE")
        val info = MediaInfo.Builder(url)
            .setStreamType(MediaInfo.STREAM_TYPE_NONE)
            .setContentType("image/jpeg")
            .setMetadata(md)
            .build()
        client.load(MediaLoadRequestData.Builder().setMediaInfo(info).setAutoplay(true).build())
        status("ขึ้นจอแล้ว 👽")
    }

    fun stop() {
        stopScan()
        pendingUrl = null
        try { castCtx.sessionManager.endCurrentSession(true) } catch (_: Exception) {}
    }
}
