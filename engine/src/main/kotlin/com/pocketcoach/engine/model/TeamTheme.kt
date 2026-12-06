package com.pocketcoach.engine.model

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The app's colors, worked out from a school's two colors in the data pack (or one of the
 * no-school menu looks). All colors are 0xRRGGBB.
 *
 * - [bar]: the top bar behind white text, so it always carries white text at 4.5:1 or better.
 * - [accent]: links, selected tabs, chart bars and numbers on the dark graphite screens; reads at 4.5:1 on them.
 * - [fill] / [onFill]: the one main button, which sits on the bar; [onFill] text reads on it at 4.5:1.
 *
 * The same rule colors the launcher icon: headset in [fill] on a [bar] background.
 */
data class ThemeColors(
    val bar: Int,
    val accent: Int,
    val fill: Int,
    val onFill: Int,
    /** Gradient stops for a metallic sheen on the stripe and main buttons (null = flat color). [onFill] reads on every stop. */
    val sheen: List<Int>? = null,
) {
    /** Name of the launcher icon that shows these colors (one per distinct pair, so schools that share colors share an icon). */
    val iconKey: String get() = "I%06X_%06X".format(bar, fill)
}

/** Looks for menus where no school is picked yet. Daniel picks one; [DEFAULT_MENU] is used. */
enum class MenuLook(val label: String, val colors: ThemeColors) {
    CLASSIC("Black and white", ThemeColors(bar = 0x000000, accent = 0xFFFFFF, fill = 0xFFFFFF, onFill = 0x000000)),
    /** Metallic gold (Daniel, Dec 2026: "more gold, less yellow/mustard, shiny"): deep gold shadow, bright highlight, gold body. */
    PLAYOFF("Black and gold", ThemeColors(
        bar = 0x000000, accent = 0xD4AF37, fill = 0xD4AF37, onFill = 0x000000,
        sheen = listOf(0xA97D2C, 0xD4AF37, 0xF7E6A4, 0xD9B44A, 0xA97D2C),
    )),
    NETWORK("Red and white", ThemeColors(bar = 0xC8102E, accent = 0xFF5468, fill = 0xFFFFFF, onFill = 0xC8102E)),
}

object TeamTheme {
    val DEFAULT_MENU = MenuLook.PLAYOFF

    /** The graphite screen background the accent must read on (Fo.Navy in the app, before any tint). */
    const val GRAPHITE = 0x111316
    private const val WHITE = 0xFFFFFF
    private const val INK = 0x121214

    fun of(team: TeamInfo): ThemeColors = of(team.primaryColor, team.secondaryColor)

    fun of(primaryHex: String, secondaryHex: String): ThemeColors {
        val p = parse(primaryHex) ?: return DEFAULT_MENU.colors
        val s = parse(secondaryHex) ?: p
        // Bar: the school color that carries white text; if neither does, darken the primary until it does.
        val barSource: Int? = when {
            contrast(p, WHITE) >= 4.5 -> p
            contrast(s, WHITE) >= 4.5 -> s
            else -> null
        }
        var bar = barSource ?: p
        while (contrast(bar, WHITE) < 4.5) bar = mix(bar, 0x000000, 0.08)
        val barFrom = barSource ?: p
        // Accent: prefer the school color that isn't on the bar, as long as it isn't grey/white and reads on graphite.
        val order = listOf(p, s).filter { it != barFrom } + listOf(p, s).filter { it == barFrom }
        val src = order.firstOrNull { !neutral(it) && contrast(it, GRAPHITE) >= 4.5 }
            ?: listOf(p, s).firstOrNull { !neutral(it) } ?: p
        val accent = brighten(src)
        // Main button on the bar: the accent if it stands out from the bar, else white with bar-colored text.
        val fill = if (contrast(accent, bar) >= 2.2) accent else WHITE
        val onFill = if (fill == WHITE) bar else if (contrast(fill, WHITE) >= contrast(fill, INK)) WHITE else INK
        return ThemeColors(bar, accent, fill, onFill)
    }

    /** Raise lightness (keeping hue and saturation) until the color reads on graphite. */
    private fun brighten(c: Int): Int {
        if (contrast(c, GRAPHITE) >= 4.5) return c
        val hsl = toHsl(c)
        var l = hsl[2]
        var out = c
        while (contrast(out, GRAPHITE) < 4.5 && l < 0.97) {
            l += 0.02
            out = fromHsl(hsl[0], hsl[1], l)
        }
        return out
    }

    fun parse(hex: String): Int? = hex.trim().removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16)

    fun neutral(c: Int): Boolean {
        val r = (c shr 16 and 255) / 255.0; val g = (c shr 8 and 255) / 255.0; val b = (c and 255) / 255.0
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
        return mx < 0.12 || (mx - mn) / mx < 0.18
    }

    /** WCAG relative luminance. */
    fun luminance(c: Int): Double {
        fun ch(v: Int): Double { val x = v / 255.0; return if (x <= 0.03928) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * ch(c shr 16 and 255) + 0.7152 * ch(c shr 8 and 255) + 0.0722 * ch(c and 255)
    }

    /** WCAG contrast ratio, 1..21. */
    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a); val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    fun mix(a: Int, b: Int, t: Double): Int {
        fun m(sh: Int) = ((a shr sh and 255) + ((b shr sh and 255) - (a shr sh and 255)) * t).toInt().coerceIn(0, 255)
        return (m(16) shl 16) or (m(8) shl 8) or m(0)
    }

    private fun toHsl(c: Int): DoubleArray {
        val r = (c shr 16 and 255) / 255.0; val g = (c shr 8 and 255) / 255.0; val b = (c and 255) / 255.0
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val l = (mx + mn) / 2
        if (mx == mn) return doubleArrayOf(0.0, 0.0, l)
        val d = mx - mn
        val s = if (l > 0.5) d / (2 - mx - mn) else d / (mx + mn)
        val h = when (mx) { r -> ((g - b) / d + (if (g < b) 6 else 0)); g -> (b - r) / d + 2; else -> (r - g) / d + 4 } / 6
        return doubleArrayOf(h, s, l)
    }

    private fun fromHsl(h: Double, s: Double, l: Double): Int {
        fun hue(p: Double, q: Double, t0: Double): Double {
            var t = t0; if (t < 0) t += 1; if (t > 1) t -= 1
            return when { t < 1.0 / 6 -> p + (q - p) * 6 * t; t < 0.5 -> q; t < 2.0 / 3 -> p + (q - p) * (2.0 / 3 - t) * 6; else -> p }
        }
        val (r, g, b) = if (s == 0.0) Triple(l, l, l) else {
            val q = if (l < 0.5) l * (1 + s) else l + s - l * s; val p = 2 * l - q
            Triple(hue(p, q, h + 1.0 / 3), hue(p, q, h), hue(p, q, h - 1.0 / 3))
        }
        fun c(v: Double) = (v * 255).toInt().coerceIn(0, 255)
        return (c(r) shl 16) or (c(g) shl 8) or c(b)
    }
}
