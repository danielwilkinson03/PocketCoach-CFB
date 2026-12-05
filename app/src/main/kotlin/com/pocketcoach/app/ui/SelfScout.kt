package com.pocketcoach.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.pocketcoach.engine.sim.ScoutItem
import com.pocketcoach.engine.sim.SelfScoutReport

/** Halftime self-scout: how your calls look from the other sideline, and what they've done about it. */
@Composable
fun SelfScoutCard(report: SelfScoutReport, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Pc.Card).padding(14.dp)) {
        Text("SELF-SCOUT", style = PcType.label.copy(color = Pc.Gold))
        Text("What their film room sees", style = PcType.small)
        Gap(8.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(report.predictabilityLabel, style = PcType.title, modifier = Modifier.weight(1f))
            Text("${report.predictability}/100", style = PcType.bodyStrong.copy(color = meterColor(report.predictability)))
        }
        // Predictability meter: green = hard to read, red = they know what's coming.
        Box(Modifier.fillMaxWidth().padding(top = 6.dp).height(8.dp).clip(RoundedCornerShape(4.dp)).background(Pc.NavyDark)) {
            Box(Modifier.fillMaxWidth(report.predictability.coerceIn(3, 100) / 100f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(meterColor(report.predictability)))
        }
        if (report.offense.isNotEmpty()) {
            SectionLabel("Your offense")
            report.offense.forEach { ItemLine(it) }
        }
        if (report.defense.isNotEmpty()) {
            SectionLabel("Your defense")
            report.defense.forEach { ItemLine(it) }
        }
        if (report.theirAdjustments.isNotEmpty()) {
            SectionLabel("What they've changed")
            report.theirAdjustments.forEach { Bullet(it, Pc.Gold) }
        }
        if (report.tips.isNotEmpty()) {
            SectionLabel("Break the tendency")
            report.tips.forEach { Bullet(it, Pc.Good) }
        }
        if (report.offense.isEmpty() && report.defense.isEmpty()) {
            Text("You haven't called enough plays yet for a read.", style = PcType.small)
        }
    }
}

private fun meterColor(v: Int) = when {
    v < 35 -> Pc.Good
    v < 60 -> Pc.Gold
    else -> Pc.Bad
}

@Composable
private fun ItemLine(item: ScoutItem) =
    if (item.warn) Bullet(item.text, Pc.Bad, "!", Pc.Text) else Bullet(item.text, Pc.Muted, "•", Pc.Text2)

@Composable
private fun Bullet(
    text: String,
    markColor: androidx.compose.ui.graphics.Color,
    mark: String = "•",
    textColor: androidx.compose.ui.graphics.Color = Pc.Text,
) {
    Row(Modifier.padding(vertical = 3.dp)) {
        Text(mark, style = PcType.bodyStrong.copy(color = markColor), modifier = Modifier.padding(end = 8.dp))
        Text(text, style = PcType.body.copy(color = textColor))
    }
}
