package com.jittipat.xenoremote

enum class TvType(val label: String) {
    LG("LG webOS"),
    TCL("TCL Google TV")
}

enum class ConnState { IDLE, CONNECTING, WAIT_APPROVAL, NEED_PAIRING, CONNECTED, OFFLINE, DENIED }

enum class Screen { HOME, PAIR, REMOTE, SETTINGS }

enum class ThemeId(val title: String, val desc: String, val clean: Boolean) {
    HACKER("Hacker", "ต้นฉบับ ดำ-เขียวนีออน โค้ดไหล", false),
    CLEAN("Clean Alien", "อ่านง่าย ปุ่มใหญ่ สะอาดตา โทนเขียว", true),
    CLEAN_RED("Clean Red", "อ่านง่ายแบบ Clean แต่โทนแดงเข้ม", true),
    RED("RED ULTIMATE", "ร่างเอาจริง แดงเดือด จอกระตุก", false),
}

enum class Cap { POINTER, TOAST, SCREEN_OFF, BROWSER }

data class TvDevice(
    val ip: String,
    val type: TvType,
    val name: String,
    val clientKey: String = "",
    val macs: List<String> = emptyList(),
    val paired: Boolean = false,
)

data class Macro(val name: String, val steps: List<String>)

/** atv = Android KeyEvent code (Android TV Remote v2), lg = ชื่อปุ่มของ webOS */
enum class Key(val atv: Int, val lg: String, val label: String) {
    UP(19, "UP", "▲"), DOWN(20, "DOWN", "▼"), LEFT(21, "LEFT", "◀"), RIGHT(22, "RIGHT", "▶"), OK(23, "ENTER", "OK"),
    BACK(4, "BACK", "BACK"), HOME(3, "HOME", "HOME"), MENU(82, "MENU", "MENU"), INFO(165, "INFO", "INFO"),
    POWER(26, "POWER", "POWER"),
    VOL_UP(24, "VOLUMEUP", "VOL+"), VOL_DOWN(25, "VOLUMEDOWN", "VOL−"), MUTE(164, "MUTE", "MUTE"),
    CH_UP(166, "CHANNELUP", "CH+"), CH_DOWN(167, "CHANNELDOWN", "CH−"),
    PLAY_PAUSE(85, "PLAY", "▶/❚❚"), STOP(86, "STOP", "STOP"), REWIND(89, "REWIND", "<<"), FFWD(90, "FASTFORWARD", ">>"),
    N0(7, "0", "0"), N1(8, "1", "1"), N2(9, "2", "2"), N3(10, "3", "3"), N4(11, "4", "4"),
    N5(12, "5", "5"), N6(13, "6", "6"), N7(14, "7", "7"), N8(15, "8", "8"), N9(16, "9", "9"),
}

data class AppShortcut(val label: String, val lgId: String, val atvLink: String)

val APPS = listOf(
    AppShortcut("YOUTUBE", "youtube.leanback.v4", "https://www.youtube.com"),
    AppShortcut("NETFLIX", "netflix", "https://www.netflix.com/title"),
    AppShortcut("DISNEY+", "com.disney.disneyplus-prod", "https://www.disneyplus.com"),
    AppShortcut("PRIME", "amazon", "https://app.primevideo.com"),
    AppShortcut("SPOTIFY", "spotify-beehive", "https://open.spotify.com"),
)

/** แอปเพิ่มเติมสำหรับ Google TV (เปิดผ่านลิงก์ / Play Store) */
val ATV_APPS = APPS + listOf(
    AppShortcut("YT MUSIC", "", "market://launch?id=com.google.android.youtube.tvmusic"),
    AppShortcut("YT KIDS", "", "market://launch?id=com.google.android.youtube.tvkids"),
    AppShortcut("PLAY STORE", "", "market://launch?id=com.android.vending"),
)

val ATV_INPUTS = listOf("178" to "สลับ INPUT", "243" to "HDMI 1", "244" to "HDMI 2", "245" to "HDMI 3", "246" to "HDMI 4")

val DEFAULT_MACROS = listOf(
    Macro("โหมดดูหนัง", listOf("W", "D:4000", "A:NETFLIX")),
    Macro("YouTube ด่วน", listOf("W", "D:3000", "A:YOUTUBE")),
    Macro("เงียบทันที", listOf("K:MUTE")),
)

fun stepLabel(s: String): String {
    val t = s.substringBefore(':')
    val v = s.substringAfter(':', "")
    return when (t) {
        "W" -> "ปลุกทีวี"
        "D" -> "รอ ${(v.toLongOrNull() ?: 1000) / 1000}s"
        "K" -> runCatching { Key.valueOf(v).label }.getOrDefault(v)
        "A" -> v
        "T" -> "พิมพ์ \"$v\""
        else -> s
    }
}

interface ClientCallback {
    fun onState(s: ConnState, msg: String = "")
    fun onKey(key: String) {}
    fun onMacs(macs: List<String>) {}
    fun onInfo(info: Map<String, String>) {}
    fun onVolume(level: Int, max: Int, muted: Boolean) {}
    fun onApps(apps: List<Pair<String, String>>) {}
    fun onInputs(inputs: List<Pair<String, String>>) {}
    fun onPower(on: Boolean) {}
    fun onError(msg: String) {}
}

interface TvClient {
    val caps: Set<Cap>
    fun connect()
    fun send(key: Key)
    fun launch(app: AppShortcut)
    fun launchId(id: String)
    fun text(s: String)
    fun backspace()
    fun pointerMove(dx: Int, dy: Int) {}
    fun pointerClick() {}
    fun toast(msg: String) {}
    fun screenOff(off: Boolean) {}
    fun switchInput(id: String) {}
    fun openUrl(url: String) {}
    fun closeUrl() {}
    fun close()
}
