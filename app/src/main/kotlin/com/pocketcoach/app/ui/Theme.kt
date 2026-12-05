package com.pocketcoach.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.sp
import com.pocketcoach.app.R

/** "Saturday Broadcast" palette from docs/design/look-and-feel.md. */
object Pc {
    val Navy = Color(0xFF0B1530)
    val NavyDark = Color(0xFF050B1C)
    val Card = Color(0xFF16244A)
    val CardHi = Color(0xFF1E3060)
    val Gold = Color(0xFFFFC72C)
    val Text = Color.White
    val Text2 = Color(0xFFC8D0E6)
    val Muted = Color(0xFF7D88A8)
    val Field = Color(0xFF1E6B34)
    val FieldBorder = Color(0xFF2E8A47)
    val Los = Color(0xFF4FA8FF)
    /** Good/bad result colors. Colorblind mode swaps green/red for blue/orange, which every common type of colorblindness can tell apart. */
    val Good: Color get() = if (A11y.colorblind) Color(0xFF56B4E9) else Color(0xFF4CD787)
    val Bad: Color get() = if (A11y.colorblind) Color(0xFFFF8A3D) else Color(0xFFFF5A5F)
}

/**
 * Accessibility settings for the whole app. Compose state, so changing one redraws every screen.
 * Loaded from and saved to [com.pocketcoach.app.AppPrefs].
 */
object A11y {
    /** Multiplies all text on top of the phone's own font size (1.0, 1.15 or 1.3). */
    var textScale by mutableFloatStateOf(1f)
    /** Colorblind-safe colors (Okabe-Ito palette) plus shape cues in play art and results. */
    var colorblind by mutableStateOf(false)
}

@OptIn(ExperimentalTextApi::class)
val Oswald = FontFamily(
    Font(R.font.oswald, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.oswald, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

@OptIn(ExperimentalTextApi::class)
val Inter = FontFamily(
    Font(R.font.inter, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.inter, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.inter, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.inter, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

object PcType {
    val headline = TextStyle(fontFamily = Oswald, fontWeight = FontWeight.Bold, fontSize = 26.sp, color = Pc.Text, letterSpacing = 0.5.sp)
    val title = TextStyle(fontFamily = Oswald, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Pc.Text)
    val label = TextStyle(fontFamily = Oswald, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = Pc.Text2, letterSpacing = 1.sp)
    val body = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 15.sp, color = Pc.Text)
    val bodyStrong = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Pc.Text)
    val small = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 13.sp, color = Pc.Text2)
    val score = TextStyle(fontFamily = Oswald, fontWeight = FontWeight.Bold, fontSize = 28.sp, color = Pc.Text)
}


/**
 * "Front Office" palette for every screen away from the field (docs/design/look-and-feel.md):
 * graphite panels, hairline dividers, one team-color action per screen. Member names mirror [Pc]
 * so studio screens read the same way; Gold here is the accent for the one thing that needs you.
 */
object Fo {
    val Navy = Color(0xFF111316)        // screen background
    val NavyDark = Color(0xFF0D0F12)    // top and bottom bars
    val Card = Color(0xFF181B1F)        // panels
    val CardHi = Color(0xFF1F2328)      // raised rows, pressed buttons
    val Line = Color(0xFF2A2F36)        // panel borders and dividers
    val LineSoft = Color(0xFF22262C)    // row dividers inside panels
    val Gold = Color(0xFFE5B04A)        // needs-you amber
    val Accent = Color(0xFFE08A55)      // links and selected tabs (team color takes over where it reads well)
    val Text = Color(0xFFECEEF1)
    val Text2 = Color(0xFFA3AAB4)
    val Muted = Color(0xFF7D8590)
    val Faint = Color(0xFF5C636D)
    /** Colorblind mode swaps green/red for blue/orange, as on game day. */
    val Good: Color get() = if (A11y.colorblind) Color(0xFF56B4E9) else Color(0xFF6CC28A)
    val Bad: Color get() = if (A11y.colorblind) Color(0xFFFF8A3D) else Color(0xFFE0645F)
    val Them = Color(0xFF6C8FD6)        // the other team in comparison charts
}

@OptIn(ExperimentalTextApi::class)
private fun plex(weight: Int, width: Float = 100f) =
    Font(R.font.ibm_plex_sans, FontWeight(weight), FontStyle.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width)))

/** IBM Plex Sans (variable): body text and tables. */
val Plex = FontFamily(plex(400), plex(500), plex(600), plex(700))

/** IBM Plex Sans at its condensed width: small caps labels and column headers. */
val PlexCondensed = FontFamily(plex(500, 85f), plex(600, 85f))

@OptIn(ExperimentalTextApi::class)
val Mono = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.jetbrains_mono, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.jetbrains_mono, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

/** Text styles for Front Office screens. Same names as [PcType]. */
object FoType {
    val headline = TextStyle(fontFamily = Plex, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, color = Fo.Text)
    val title = TextStyle(fontFamily = Plex, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = Fo.Text)
    val label = TextStyle(fontFamily = PlexCondensed, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, color = Fo.Muted, letterSpacing = 0.9.sp)
    val body = TextStyle(fontFamily = Plex, fontWeight = FontWeight.Normal, fontSize = 14.sp, color = Fo.Text)
    val bodyStrong = TextStyle(fontFamily = Plex, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = Fo.Text)
    val small = TextStyle(fontFamily = Plex, fontWeight = FontWeight.Normal, fontSize = 12.sp, color = Fo.Text2)
    val score = TextStyle(fontFamily = Plex, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, color = Fo.Text)
    /** Numbers in analysis panels. */
    val data = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = 13.sp, color = Fo.Text)
    val bigData = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = 40.sp, color = Fo.Text, letterSpacing = (-1).sp)
}

/** True on Front Office screens, false on game day (broadcast look). Shared components read it. */
val LocalStudio = staticCompositionLocalOf { false }

@Composable
fun PocketCoachTheme(content: @Composable () -> Unit) {
    val base = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(base.density, base.fontScale * A11y.textScale)) {
        PcMaterial(content)
    }
}

@Composable
private fun PcMaterial(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Pc.Gold,
            onPrimary = Pc.NavyDark,
            background = Pc.Navy,
            surface = Pc.Card,
            onSurface = Pc.Text,
            onBackground = Pc.Text,
        ),
        content = content,
    )
}

/** Team colors come from the data pack as "#RRGGBB". */
fun teamColor(hex: String): Color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Pc.Card)

/** Pick white or navy text for readability on a team color. */
fun onColor(c: Color): Color = if ((0.299 * c.red + 0.587 * c.green + 0.114 * c.blue) > 0.6) Pc.NavyDark else Color.White

/** The user's team color, lightened until it reads on graphite. Fills the one main action and marks selection. */
val LocalAccent = staticCompositionLocalOf { Fo.Accent }

fun accentFor(hex: String): Color {
    var c = teamColor(hex)
    if (c == Pc.Card) return Fo.Accent
    var i = 0
    while (c.luminance() < 0.2f && i++ < 12) c = lerp(c, Color.White, 0.12f)
    return c
}
