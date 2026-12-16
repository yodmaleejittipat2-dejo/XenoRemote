package com.jittipat.xenoremote

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

data class Pal(
    val bg: Color, val panel: Color, val border: Color,
    val accent: Color, val second: Color, val danger: Color, val warn: Color,
    val text: Color, val dim: Color, val key: Color, val onAccent: Color,
    val rain: Color?, val scan: Boolean, val mono: Boolean, val glow: Boolean, val radius: Int,
)

object Theme {
    var current by mutableStateOf(ThemeId.HACKER)
    var haptic by mutableStateOf(true)

    val HACKER = Pal(
        bg = Color(0xFF020805), panel = Color(0xCC06140B), border = Color(0xFF1E7A33),
        accent = Color(0xFF39FF14), second = Color(0xFF00E5FF), danger = Color(0xFFFF2E4D), warn = Color(0xFFFFB300),
        text = Color(0xFFB8FFC8), dim = Color(0xFF3A9E55), key = Color(0xFF39FF14), onAccent = Color(0xFF020805),
        rain = Color(0xFF39FF14), scan = true, mono = true, glow = true, radius = 12,
    )
    val CLEAN = Pal(
        bg = Color(0xFF0A100E), panel = Color(0xFF111A17), border = Color(0xFF22332D),
        accent = Color(0xFF6BFFAE), second = Color(0xFF5EE7FF), danger = Color(0xFFFF5C7A), warn = Color(0xFFFFC857),
        text = Color(0xFFE8F5EE), dim = Color(0xFF8FA89D), key = Color(0xFFE8F5EE), onAccent = Color(0xFF06140D),
        rain = null, scan = false, mono = false, glow = false, radius = 16,
    )
    val CLEAN_RED = Pal(
        bg = Color(0xFF110A0B), panel = Color(0xFF1C1214), border = Color(0xFF3A2428),
        accent = Color(0xFFFF4D5E), second = Color(0xFFFF9F6B), danger = Color(0xFFFF4D5E), warn = Color(0xFFFFC857),
        text = Color(0xFFF7E9EB), dim = Color(0xFFB98F95), key = Color(0xFFF7E9EB), onAccent = Color(0xFF1A0205),
        rain = null, scan = false, mono = false, glow = false, radius = 16,
    )
    val RED = Pal(
        bg = Color(0xFF0B0204), panel = Color(0xD91A0508), border = Color(0xFF5A1220),
        accent = Color(0xFFFF2340), second = Color(0xFFFF8A3D), danger = Color(0xFFFF2340), warn = Color(0xFFFFC233),
        text = Color(0xFFFFD6DB), dim = Color(0xFFB0485A), key = Color(0xFFFF5268), onAccent = Color(0xFF1A0003),
        rain = Color(0xFFFF2340), scan = true, mono = true, glow = true, radius = 4,
    )

    fun palOf(t: ThemeId) = when (t) {
        ThemeId.HACKER -> HACKER
        ThemeId.CLEAN -> CLEAN
        ThemeId.CLEAN_RED -> CLEAN_RED
        ThemeId.RED -> RED
    }

    val pal: Pal get() = palOf(current)
}

/** สีของธีมปัจจุบัน (อ่านจาก state จึงเปลี่ยนสดเมื่อสลับธีม) */
object C {
    val bg get() = Theme.pal.bg
    val panel get() = Theme.pal.panel
    val border get() = Theme.pal.border
    val green get() = Theme.pal.accent
    val cyan get() = Theme.pal.second
    val red get() = Theme.pal.danger
    val amber get() = Theme.pal.warn
    val text get() = Theme.pal.text
    val dim get() = Theme.pal.dim
    val key get() = Theme.pal.key
    val onAccent get() = Theme.pal.onAccent
}
