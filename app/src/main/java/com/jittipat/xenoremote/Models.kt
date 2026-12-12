package com.jittipat.xenoremote

enum class TvType(val label: String) {
    LG("LG webOS"),
    TCL("TCL Google TV")
}

enum class ConnState { IDLE, CONNECTING, WAIT_APPROVAL, NEED_PAIRING, CONNECTED, OFFLINE, DENIED }

enum class Screen { HOME, PAIR, REMOTE }

data class TvDevice(
    val ip: String,
    val type: TvType,
    val name: String,
    val clientKey: String = "",
    val macs: List<String> = emptyList(),
    val paired: Boolean = false,
)

/** atv = Android KeyEvent code (Android TV Remote v2), lg = ชื่อปุ่มของ webOS */
enum class Key(val atv: Int, val lg: String) {
    UP(19, "UP"), DOWN(20, "DOWN"), LEFT(21, "LEFT"), RIGHT(22, "RIGHT"), OK(23, "ENTER"),
    BACK(4, "BACK"), HOME(3, "HOME"), MENU(82, "MENU"), INFO(165, "INFO"),
    POWER(26, "POWER"),
    VOL_UP(24, "VOLUMEUP"), VOL_DOWN(25, "VOLUMEDOWN"), MUTE(164, "MUTE"),
    CH_UP(166, "CHANNELUP"), CH_DOWN(167, "CHANNELDOWN"),
    PLAY_PAUSE(85, "PLAY"), STOP(86, "STOP"), REWIND(89, "REWIND"), FFWD(90, "FASTFORWARD"),
    N0(7, "0"), N1(8, "1"), N2(9, "2"), N3(10, "3"), N4(11, "4"),
    N5(12, "5"), N6(13, "6"), N7(14, "7"), N8(15, "8"), N9(16, "9"),
}

data class AppShortcut(val label: String, val lgId: String, val atvLink: String)

val APPS = listOf(
    AppShortcut("YOUTUBE", "youtube.leanback.v4", "https://www.youtube.com"),
    AppShortcut("NETFLIX", "netflix", "https://www.netflix.com/title"),
    AppShortcut("DISNEY+", "com.disney.disneyplus-prod", "https://www.disneyplus.com"),
    AppShortcut("PRIME", "amazon", "https://app.primevideo.com"),
    AppShortcut("SPOTIFY", "spotify-beehive", "https://open.spotify.com"),
)

interface ClientCallback {
    fun onState(s: ConnState, msg: String = "")
    fun onKey(key: String) {}
    fun onMacs(macs: List<String>) {}
}

interface TvClient {
    fun connect()
    fun send(key: Key)
    fun launch(app: AppShortcut)
    fun text(s: String)
    fun backspace()
    fun close()
}
