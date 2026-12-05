package com.pocketcoach.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.TeamInfo

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.engine.model.Morale

val CardShape = RoundedCornerShape(8.dp)

@Composable
fun PcCard(
    modifier: Modifier = Modifier,
    highlight: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var m = modifier
        .clip(CardShape)
        .background(Pc.Card)
    if (highlight) m = m.border(BorderStroke(2.dp, Pc.Gold), CardShape)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Column(m.padding(14.dp), content = content)
}

@Composable
fun BigButton(
    text: String,
    modifier: Modifier = Modifier,
    gold: Boolean = false,
    enabled: Boolean = true,
    sub: String? = null,
    onClick: () -> Unit,
) {
    val bg = when {
        !enabled -> Pc.Card.copy(alpha = 0.5f)
        gold -> Pc.Gold
        else -> Pc.CardHi
    }
    val fg = if (gold && enabled) Pc.NavyDark else Pc.Text
    Column(
        modifier
            .heightIn(min = 52.dp)
            .clip(CardShape)
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text.uppercase(), style = PcType.title.copy(color = fg), textAlign = TextAlign.Center)
        if (sub != null) Text(sub, style = PcType.small.copy(color = if (gold && enabled) Pc.NavyDark else Pc.Text2), textAlign = TextAlign.Center)
    }
}

@Composable
fun SmallButton(text: String, modifier: Modifier = Modifier, selected: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(CardShape)
            .background(if (selected) Pc.CardHi else Pc.Card)
            .then(if (selected) Modifier.border(BorderStroke(2.dp, Pc.Gold), CardShape) else Modifier)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = PcType.bodyStrong.copy(color = if (enabled) Pc.Text else Pc.Muted), textAlign = TextAlign.Center)
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = PcType.label, modifier = modifier.padding(top = 14.dp, bottom = 6.dp))
}

/** Team logos from the data pack (decoded once, then cached). Dark-background versions are preferred on our navy screens. */
object Logos {
    private val cache = HashMap<String, ImageBitmap?>()
    fun get(path: String): ImageBitmap? {
        if (path.isBlank()) return null
        return cache.getOrPut(path) {
            runCatching { DataPackLoader.bytes(path)?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }.getOrNull()
        }
    }
    fun forTeam(info: TeamInfo, onDark: Boolean = true): ImageBitmap? =
        (if (onDark) get(info.logoDark) ?: get(info.logo) else get(info.logo) ?: get(info.logoDark))
}

/** A team's logo, or its abbreviation on a team-color disc when the pack has no logo. */
@Composable
fun TeamBadge(info: TeamInfo, size: Dp = 40.dp, onDark: Boolean = true) {
    val logo = remember(info.id, onDark) { Logos.forTeam(info, onDark) }
    if (logo != null) {
        Image(logo, contentDescription = info.school, modifier = Modifier.size(size), contentScale = ContentScale.Fit)
    } else {
        val color = teamColor(info.primaryColor)
        Box(Modifier.size(size).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
            Text(info.abbr.take(4), style = PcType.label.copy(color = onColor(color), fontSize = (size.value / 3.4f).sp))
        }
    }
}

/** Star tier row like a recruiting or team rating ("★★★★½"). */
fun starText(stars: Double): String {
    val full = stars.toInt().coerceIn(0, 5)
    val half = stars - full >= 0.5
    return "★".repeat(full) + (if (half) "½" else "") 
}

@Composable
fun Meter(value: Int, modifier: Modifier = Modifier, color: Color = Pc.Gold, height: Dp = 8.dp) {
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(4.dp)).background(Pc.NavyDark)) {
        Box(Modifier.fillMaxWidth(value.coerceIn(0, 100) / 100f).height(height).clip(RoundedCornerShape(4.dp)).background(color))
    }
}

fun moraleFace(m: Morale) = when (m) {
    Morale.HAPPY -> "🙂"
    Morale.NEUTRAL -> "😐"
    Morale.UPSET -> "😠"
}

fun energyColor(e: Int) = when {
    e >= 80 -> Pc.Good
    e >= 65 -> Pc.Gold
    else -> Pc.Bad
}

@Composable
fun Gap(h: Dp = 10.dp) = Spacer(Modifier.height(h))

@Composable
fun HGap(w: Dp = 10.dp) = Spacer(Modifier.width(w))

@Composable
fun KeyValue(k: String, v: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(k, style = PcType.small, modifier = Modifier.weight(1f))
        Text(v, style = PcType.bodyStrong)
    }
}
