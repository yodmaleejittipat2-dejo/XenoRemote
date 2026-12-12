package com.jittipat.xenoremote

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** ตรวจ/ดาวน์โหลด/ติดตั้งอัปเดตจาก GitHub Releases */
object Updater {
    const val REPO = "yodmaleejittipat2-dejo/XenoRemote"

    data class Info(val versionCode: Int, val versionName: String, val url: String, val notes: String)

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun installedCode(ctx: Context): Long {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        @Suppress("DEPRECATION")
        return if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
    }

    fun installedName(ctx: Context): String =
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"

    /** บล็อกเธรด: เรียกจาก IO เท่านั้น */
    fun check(): Info {
        val req = Request.Builder()
            .url("https://api.github.com/repos/$REPO/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "XenoRemote")
            .build()
        http.newCall(req).execute().use { r ->
            if (r.code == 404) throw IOException("ไม่พบ Release (repo ต้องเป็น Public และ build สำเร็จอย่างน้อย 1 ครั้ง)")
            if (!r.isSuccessful) throw IOException("GitHub ตอบกลับ ${r.code}")
            val j = JSONObject(r.body?.string() ?: throw IOException("ไม่มีข้อมูลตอบกลับ"))
            val tag = j.getString("tag_name")
            val code = tag.filter { it.isDigit() }.toIntOrNull() ?: throw IOException("แท็กเวอร์ชันไม่ถูกต้อง: $tag")
            val assets = j.getJSONArray("assets")
            var url = ""
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.getString("name").endsWith(".apk")) { url = a.getString("browser_download_url"); break }
            }
            if (url.isEmpty()) throw IOException("Release นี้ไม่มีไฟล์ .apk")
            return Info(code, j.optString("name", tag), url, j.optString("body", ""))
        }
    }

    /** บล็อกเธรด: ดาวน์โหลด APK คืนไฟล์ */
    fun download(ctx: Context, info: Info, onProgress: (Int) -> Unit): File {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        val f = File(dir, "update.apk")
        val req = Request.Builder().url(info.url).header("User-Agent", "XenoRemote").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("ดาวน์โหลดไม่สำเร็จ (${r.code})")
            val body = r.body ?: throw IOException("ไม่มีข้อมูลไฟล์")
            val total = body.contentLength()
            var done = 0L
            var last = -1
            body.byteStream().use { inp ->
                f.outputStream().use { out ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt()
                            if (pct != last) { last = pct; onProgress(pct) }
                        }
                    }
                }
            }
        }
        return f
    }

    /** คืน false ถ้าต้องไปเปิดสิทธิ์ "ติดตั้งแอปที่ไม่รู้จัก" ก่อน */
    fun install(ctx: Context, f: File): Boolean {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return false
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return true
    }
}
