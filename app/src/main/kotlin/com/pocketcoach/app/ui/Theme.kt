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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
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
