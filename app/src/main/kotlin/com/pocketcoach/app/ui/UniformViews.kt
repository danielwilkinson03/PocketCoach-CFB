package com.pocketcoach.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.engine.model.TeamTheme
import com.pocketcoach.engine.model.Uniform
import com.pocketcoach.engine.model.Uniforms
import com.pocketcoach.engine.season.UniformOption

private fun rgb(c: Int) = Color(0xFF000000.toInt() or c)

/** A simple player figure in a uniform set: helmet (with stripe and facemask), jersey with a number, pants. */
@Composable
fun UniformFigure(u: Uniform, modifier: Modifier = Modifier, number: String = "7") {
    val measurer = rememberTextMeasurer()
    Canvas(modifier) {
        val w = size.width; val h = size.height
        val edge = Color(0xFF0B0D10).copy(alpha = 0.55f)
        // Helmet.
        val hr = w * 0.19f
        val hc = Offset(w / 2, hr + 1f)
        drawCircle(rgb(u.helmet), hr, hc)
        u.stripe?.let { drawRect(rgb(it), Offset(hc.x - hr * 0.16f, hc.y - hr), Size(hr * 0.32f, hr * 1.1f)) }
        drawCircle(edge, hr, hc, style = Stroke(1.5f))
        drawLine(Color(0xFF9EA4AA), Offset(hc.x - hr * 0.7f, hc.y + hr * 0.55f), Offset(hc.x + hr * 0.7f, hc.y + hr * 0.55f), strokeWidth = 3f)
        // Jersey: shoulders, sleeves and body.
        val top = hr * 2 + 4f
        val bodyH = h * 0.42f
        val jersey = Path().apply {
            moveTo(w * 0.22f, top); lineTo(w * 0.78f, top)
            lineTo(w * 0.98f, top + bodyH * 0.38f); lineTo(w * 0.82f, top + bodyH * 0.48f)
            lineTo(w * 0.76f, top + bodyH); lineTo(w * 0.24f, top + bodyH)
            lineTo(w * 0.18f, top + bodyH * 0.48f); lineTo(w * 0.02f, top + bodyH * 0.38f); close()
        }
        drawPath(jersey, rgb(u.jersey))
        drawPath(jersey, edge, style = Stroke(1.5f))
        val numColor = if (TeamTheme.contrast(u.numbers, u.jersey) >= 1.6) rgb(u.numbers) else rgb(if (u.light) 0x16171A else 0xFFFFFF)
        val m = measurer.measure(number, TextStyle(color = numColor, fontSize = (bodyH * 0.42f / density).sp, fontWeight = FontWeight.Bold, fontFamily = Oswald))
        drawText(m, topLeft = Offset(w / 2 - m.size.width / 2f, top + bodyH * 0.55f - m.size.height / 2f))
        // Pants.
        val pTop = top + bodyH + 1f
        val pH = h - pTop
        drawRoundRect(rgb(u.pants), Offset(w * 0.26f, pTop), Size(w * 0.48f, pH), CornerRadius(4f, 4f))
        drawRoundRect(edge, Offset(w * 0.26f, pTop), Size(w * 0.48f, pH), CornerRadius(4f, 4f), style = Stroke(1.5f))
        drawLine(edge, Offset(w / 2, pTop + pH * 0.35f), Offset(w / 2, h), strokeWidth = 1.5f)
    }
}

/** A row of a school's uniform sets to pick from; sets that clash with the home team are dimmed and can't be picked. */
@Composable
fun UniformPicker(options: List<UniformOption>, selected: Int, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, o ->
            PcCard(
                Modifier.width(112.dp).alpha(if (o.legal) 1f else 0.4f),
                highlight = i == selected && o.legal,
                onClick = if (o.legal) ({ onPick(i) }) else null,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    UniformFigure(o.uniform, Modifier.size(width = 64.dp, height = 84.dp))
                    Text(o.uniform.name, style = FoType.small.copy(fontWeight = FontWeight.SemiBold), textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(top = 4.dp))
                    if (!o.legal) Text("Clashes", style = FoType.small.copy(color = Fo.Bad), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

/** One line about a team's look: small figure, team, set name and plain colors. */
@Composable
fun UniformLine(label: String, u: Uniform) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        UniformFigure(u, Modifier.size(width = 34.dp, height = 44.dp))
        Column(Modifier.padding(start = 10.dp)) {
            Text("$label · ${u.name}", style = FoType.bodyStrong)
            Text(Uniforms.describe(u).replaceFirstChar { it.uppercase() } + if (u.note.isNotBlank()) ". ${u.note}" else ".", style = FoType.small)
        }
    }
}
