package com.pocketcoach.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.engine.sim.CrowdSetup
import com.pocketcoach.engine.sim.GameConditions
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.KickoffSlot
import com.pocketcoach.engine.sim.PulseLevel
import com.pocketcoach.engine.sim.Sky
import kotlin.math.sin
import kotlin.random.Random

/** Color for a crowd level: calm blue up to red-hot. */
internal fun pulseColor(level: PulseLevel): Color = when (level) {
    PulseLevel.CALM -> Color(0xFF6E8BC4)
    PulseLevel.LOUD -> Pc.Gold
    PulseLevel.ROCKING -> Color(0xFFFF9F2E)
    PulseLevel.DEAFENING -> Color(0xFFFF5A3C)
    PulseLevel.SHAKING -> Color(0xFFFF2D55)
}

private fun kickoffText(wx: GameConditions) =
    if (wx.kickoffLocal.isNotBlank()) "${wx.kickoff.label} · ${wx.kickoffLocal} local" else wx.kickoff.label

/** "Expected crowd 97,250 of 105,708 (92%)" or "Sellout: 105,708". */
internal fun gateText(g: com.pocketcoach.engine.season.GateForecast, short: Boolean): String {
    val n = "%,d".format(g.attendance)
    return when {
        g.sellout -> if (short) "Sellout ($n)" else "Expected crowd: sellout, $n"
        short -> "Crowd ~$n"
        else -> "Expected crowd: $n of ${"%,d".format(g.capacity)} (${(g.fill * 100).toInt()}% full)"
    }
}

/** One-line forecast for the week hub's opponent card. */
@Composable
internal fun ForecastLine(wx: GameConditions, crowd: CrowdSetup, userHome: Boolean, neutral: Boolean, gate: com.pocketcoach.engine.season.GateForecast? = null) {
    val level = PulseLevel.of(crowd.base.toDouble())
    Text(
        listOfNotNull(
            kickoffText(wx),
            wx.summary(),
            if (neutral) "Neutral site" else if (userHome) "Home crowd: ${level.label}" else "Road crowd: ${level.label}",
            gate?.let { gateText(it, short = true) },
        ).joinToString(" · "),
        style = FoType.small.copy(color = Fo.Text2),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Pre-game card: kickoff, weather and what it does, and what the crowd will be like. */
@Composable
internal fun ConditionsCard(wx: GameConditions, crowd: CrowdSetup, userHome: Boolean, neutral: Boolean, gate: com.pocketcoach.engine.season.GateForecast? = null) {
    PcCard(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text("GAME-DAY CONDITIONS", style = FoType.label.copy(color = Fo.Gold))
        Text(kickoffText(wx), style = FoType.bodyStrong)
        Text(wx.summary() + (if (wx.turf) " · Turf" else if (!wx.indoor) " · Grass" else ""), style = FoType.title.copy(fontSize = 18.sp))
        wx.impacts().forEach { Text("• $it", style = FoType.small) }
        Gap(8.dp)
        val level = PulseLevel.of(crowd.base.toDouble())
        Text("STADIUM PULSE", style = FoType.label.copy(color = Fo.Gold))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (neutral) "Neutral site" else level.label.uppercase(), style = FoType.title.copy(fontSize = 18.sp, color = pulseColor(level)))
            HGap(10.dp)
            Meter(crowd.base, Modifier.weight(1f), color = pulseColor(level))
        }
        gate?.let { Text(gateText(it, short = false), style = FoType.bodyStrong) }
        if (crowd.reasons.isNotEmpty() && !neutral) Text(crowd.reasons.joinToString(" · "), style = FoType.small)
        Text(
            when {
                neutral -> "Both fan bases split the stands. Noise won't decide this one."
                userHome -> "Your crowd is a weapon: when it's loud their offense jumps early, misses calls and their QB gets rattled. Big plays and third-down stops make it louder."
                else -> "Hostile road crowd. Expect false starts and a crackling headset on big downs. Use the silent count when it gets loud (fewer false starts, but your line gets off the ball a step late). Quiet them with early scores."
            },
            style = FoType.small.copy(color = Fo.Text2),
        )
    }
}

/** Strip under the score bar: weather on the left, the live stadium pulse on the right. */
@Composable
internal fun PulseStrip(sim: GameSim, frozen: com.pocketcoach.engine.sim.Scoreboard? = null) = CapTextScale(SCORE_BAR_TEXT_CAP) {
    val wx = sim.conditions
    val p = sim.pulse
    // Wind "at their back" follows the offense, so during a play it uses the pre-snap offense (a turnover would show).
    val tail = if (frozen != null) wx.tailwind(frozen.possession, frozen.quarter, frozen.overtime) else wx.tailwind(sim.possession, sim.quarter, sim.overtime)
    Row(
        Modifier.fillMaxWidth().background(Pc.NavyDark).padding(horizontal = 10.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val windText = if (!wx.indoor && wx.windMph >= 8) " · ${wx.windMph} mph " + (when (tail) { 1 -> "at their back"; -1 -> "in their face"; else -> "" }) else ""
        Text("${wx.summary().substringBefore(" · Wind")}$windText", style = PcType.small.copy(fontSize = 11.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (!sim.setup.neutralSite) {
            val level = p.level
            Text(level.label.uppercase(), style = PcType.label.copy(fontSize = 11.sp, color = pulseColor(level), fontWeight = FontWeight.Bold))
            HGap(6.dp)
            Box(Modifier.width(56.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Pc.Card)) {
                Box(Modifier.fillMaxWidth(p.percent / 100f).height(6.dp).background(pulseColor(level)))
            }
        }
    }
}

/** Rain, snow and night lights drawn over the field. */
@Composable
internal fun WeatherOverlay(wx: GameConditions) {
    val precip = !wx.indoor && (wx.sky == Sky.RAIN || wx.sky == Sky.DOWNPOUR || wx.sky == Sky.SNOW)
    if (!precip && wx.kickoff != KickoffSlot.NIGHT) return
    val t by rememberInfiniteTransition(label = "wx").animateFloat(
        0f, 1f, infiniteRepeatable(tween(if (wx.sky == Sky.SNOW) 6000 else 1400, easing = LinearEasing), RepeatMode.Restart), label = "wxT",
    )
    val count = when (wx.sky) { Sky.DOWNPOUR -> 140; Sky.RAIN -> 70; Sky.SNOW -> 90; else -> 0 }
    val drops = remember(count) { val r = Random(5); List(count) { Triple(r.nextFloat(), r.nextFloat(), 0.6f + r.nextFloat() * 0.8f) } }
    Canvas(Modifier.fillMaxSize()) {
        if (wx.kickoff == KickoffSlot.NIGHT && !wx.indoor) {
            // Under the lights: darker edges, bright middle.
            drawRect(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.38f)), center = center, radius = size.maxDimension * 0.75f))
        }
        if (!precip) return@Canvas
        val windSlant = (if (wx.windNorth) 1f else -1f) * (wx.windMph / 25f).coerceAtMost(1f)
        for ((x0, y0, sp) in drops) {
            if (wx.sky == Sky.SNOW) {
                val y = ((y0 + t * sp) % 1f) * size.height
                val x = ((x0 + sin((t * 6.28f + x0 * 10f).toDouble()).toFloat() * 0.015f + windSlant * t * 0.1f) % 1f + 1f) % 1f * size.width
                drawCircle(Color.White.copy(alpha = 0.75f), radius = 2.2f * sp, center = Offset(x, y))
            } else {
                val y = ((y0 + t * sp * 1.5f) % 1f) * size.height
                val x = ((x0 + windSlant * 0.05f * t) % 1f + 1f) % 1f * size.width
                val len = 18f * sp
                drawLine(Color(0xFFBFD8FF).copy(alpha = 0.45f), Offset(x, y), Offset(x + windSlant * len * 0.4f, y + len), strokeWidth = 1.6f)
            }
        }
    }
}

/** Shakes the play-call area when a road crowd is deafening. [noise] 0..1.15. */
@Composable
internal fun Modifier.crowdShake(noise: Float): Modifier {
    if (noise < 0.75f) return this
    val t by rememberInfiniteTransition(label = "shake").animateFloat(0f, 1f, infiniteRepeatable(tween(260, easing = LinearEasing)), label = "shakeT")
    val amp = (noise - 0.7f) * 6f
    return this.graphicsLayer { translationX = sin(t * 6.283f * 2).toFloat() * amp * density }
}

/** Silent count switch for a road offense. */
/** Hard count on the next snap only: the defense may jump offside; your own line may flinch (worse on the road). */
@Composable
internal fun HardCountChip(on: Boolean, silentOn: Boolean, onToggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        MiniChip(if (on) "📣 Hard count: ON" else "📣 Hard count", on, Modifier) { onToggle() }
        Text(
            when {
                on && silentOn -> "This snap only. Replaces the silent count for this snap."
                on -> "This snap only. They might jump; your line might too."
                else -> "Try to draw them offside on this snap."
            },
            style = PcType.small.copy(fontSize = 11.sp, color = Pc.Muted),
            maxLines = 2,
        )
    }
}

@Composable
internal fun SilentCountChip(on: Boolean, noise: Float, onToggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        MiniChip(if (on) "🤫 Silent count: ON" else "🤫 Silent count: off", on, Modifier) { onToggle() }
        Text(
            if (on) "Fewer false starts; your line is a step late." else if (noise >= 0.5f) "It's loud. False starts likely." else "Crowd noise is manageable.",
            style = PcType.small.copy(fontSize = 11.sp, color = if (!on && noise >= 0.5f) Pc.Bad else Pc.Muted),
            maxLines = 2,
        )
    }
}


/** A change in the weather during the game ("Rain starting to fall."), shown at the bottom of the field. */
@Composable
internal fun WeatherBanner(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().background(Pc.NavyDark.copy(alpha = 0.85f)).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("WEATHER", style = PcType.label.copy(fontSize = 11.sp, color = Pc.Gold, fontWeight = FontWeight.Bold))
        Box(Modifier.width(8.dp))
        Text(text, style = PcType.small.copy(fontSize = 12.sp, color = Pc.Text), maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}
