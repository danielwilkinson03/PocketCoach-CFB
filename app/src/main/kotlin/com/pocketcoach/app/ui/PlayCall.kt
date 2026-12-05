package com.pocketcoach.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.engine.sim.ArtKind
import com.pocketcoach.engine.sim.ArtLine
import com.pocketcoach.engine.sim.DefCall
import com.pocketcoach.engine.sim.DefPlay
import com.pocketcoach.engine.sim.Formation
import com.pocketcoach.engine.sim.OffConcept
import com.pocketcoach.engine.sim.OffPlay
import com.pocketcoach.engine.sim.PlayArt
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.Pt
import com.pocketcoach.engine.sim.Tempo
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Line colors for play art. The colorblind set uses the Okabe-Ito palette, tuned to show on the dark chalkboard. */
private class ArtColors(
    val route: Color, val read: Color, val run: Color, val block: Color,
    val deep: Color, val under: Color, val flat: Color,
)
private val StandardArt = ArtColors(
    route = Color(0xFFF2F4FA), read = Color(0xFFFFC72C), run = Color(0xFFFF5A5F), block = Color(0xFF9AA6C4),
    deep = Color(0xFF4FA8FF), under = Color(0xFFFFD84D), flat = Color(0xFFB98CFF),
)
private val ColorblindArt = ArtColors(
    route = Color(0xFFF2F4FA), read = Color(0xFFF0E442), run = Color(0xFFE8711E), block = Color(0xFF9AA6C4),
    deep = Color(0xFF56B4E9), under = Color(0xFF2BC59A), flat = Color(0xFFE08CBF),
)

/**
 * A printed-playbook style diagram: chalkboard field, offense as circles, defense as X's.
 * Routes end in arrowheads, the first read is gold, runs are red, blocks end in a T, zones are shaded bubbles.
 */
@Composable
fun PlayArtCanvas(lines: List<ArtLine>, offense: Boolean, modifier: Modifier = Modifier, ghost: List<ArtLine> = emptyList()) {
    // Colorblind mode also adds shape cues, so nothing depends on color alone: zones get different
    // outline patterns (deep solid, hook dashed, flat dotted) and the first read is a filled circle.
    val cb = A11y.colorblind
    val k = if (cb) ColorblindArt else StandardArt
    val RouteWhite = k.route; val ReadGold = k.read; val RunRed = k.run; val BlockGrey = k.block
    val DeepBlue = k.deep; val UnderYellow = k.under; val FlatPurple = k.flat
    Canvas(modifier.background(Color(0xFF13284A))) {
        // Visible window: 50 yards wide, from 9 yards behind the line to 26 yards downfield.
        val minY = -8.5f; val maxY = if (offense) 24f else 22f
        // Like a printed playbook, the diagram squeezes depth so the whole field width fits a wide card.
        val xs = size.width / 54f
        val ys = minOf(size.height / (maxY - minY), xs * 1.4f)
        val scale = minOf(xs, ys) * 1.15f
        val ox = size.width / 2f
        val oy = size.height - (-minY) * ys
        fun p(pt: Pt) = Offset(ox + pt.x.coerceIn(-26.5f, 26.5f) * xs, oy - pt.y.coerceIn(minY, maxY + 6f) * ys)

        // Chalk yard lines every 5 yards and the line of scrimmage.
        var y = -5f
        while (y <= maxY) {
            drawLine(Color.White.copy(alpha = if (y == 0f) 0.0f else 0.08f), p(Pt(-26f, y)), p(Pt(26f, y)), 1.5f)
            y += 5f
        }
        drawLine(Color(0xFF4FA8FF).copy(alpha = 0.7f), p(Pt(-26f, 0f)), p(Pt(26f, 0f)), 3f)
        val r = 0.8f * scale

        // Opponent shown faintly for context (the defense's base look on offense art, and vice versa).
        for (g in ghost) {
            val c = p(g.start)
            if (g.kind in setOf(ArtKind.RUSH, ArtKind.ZONE_DEEP, ArtKind.ZONE_UNDER, ArtKind.ZONE_FLAT, ArtKind.MAN)) drawX(c, r * 0.7f, Color.White.copy(alpha = 0.25f))
            else drawCircle(Color.White.copy(alpha = 0.2f), r * 0.8f, c, style = Stroke(2f))
        }

        for (l in lines) {
            val pts = l.path.map { p(it) }
            when (l.kind) {
                ArtKind.ZONE_DEEP, ArtKind.ZONE_UNDER, ArtKind.ZONE_FLAT -> {
                    val col = when (l.kind) { ArtKind.ZONE_DEEP -> DeepBlue; ArtKind.ZONE_FLAT -> FlatPurple; else -> UnderYellow }
                    val end = pts.last()
                    val w = when (l.kind) { ArtKind.ZONE_DEEP -> 8.5f; ArtKind.ZONE_FLAT -> 5.5f; else -> 5f } * scale
                    val h = when (l.kind) { ArtKind.ZONE_DEEP -> 6f; else -> 3.6f } * scale
                    drawOval(col.copy(alpha = 0.28f), Offset(end.x - w / 2, end.y - h / 2), Size(w, h))
                    val outline = when {
                        !cb || l.kind == ArtKind.ZONE_DEEP -> null
                        l.kind == ArtKind.ZONE_UNDER -> PathEffect.dashPathEffect(floatArrayOf(12f, 7f))
                        else -> PathEffect.dashPathEffect(floatArrayOf(2f, 7f))
                    }
                    drawOval(col.copy(alpha = if (cb) 0.95f else 0.8f), Offset(end.x - w / 2, end.y - h / 2), Size(w, h),
                        style = Stroke(if (cb) 3.5f else 2f, cap = StrokeCap.Round, pathEffect = outline))
                    drawPolyline(pts, col.copy(alpha = 0.85f), 3f, dashed = true)
                }
                ArtKind.RUSH -> { drawPolyline(pts, RunRed, 4f); drawArrow(pts, RunRed, r) }
                ArtKind.MAN -> { drawPolyline(pts, RouteWhite.copy(alpha = 0.9f), 3f, dashed = true); drawArrow(pts, RouteWhite, r * 0.8f) }
                ArtKind.RUN -> { drawPolyline(pts, RunRed, 5f); drawArrow(pts, RunRed, r * 1.1f) }
                ArtKind.PRIMARY -> { drawPolyline(pts, ReadGold, 5f); drawArrow(pts, ReadGold, r * 1.1f) }
                ArtKind.ROUTE -> { drawPolyline(pts, RouteWhite, 3.5f); drawArrow(pts, RouteWhite, r) }
                ArtKind.BLOCK, ArtKind.LINE -> {
                    drawPolyline(pts, BlockGrey, 3f)
                    if (pts.size >= 2) drawT(pts[pts.size - 2], pts.last(), BlockGrey, r * 0.8f)
                }
                ArtKind.QB -> drawPolyline(pts, BlockGrey, 2.5f, dashed = true)
            }
        }
        // Players on top of the lines.
        for (l in lines) {
            val c = p(l.start)
            val isDefense = l.kind in setOf(ArtKind.RUSH, ArtKind.ZONE_DEEP, ArtKind.ZONE_UNDER, ArtKind.ZONE_FLAT, ArtKind.MAN)
            if (isDefense) {
                val col = when (l.kind) { ArtKind.RUSH -> RunRed; ArtKind.ZONE_DEEP -> DeepBlue; ArtKind.ZONE_FLAT -> FlatPurple; ArtKind.ZONE_UNDER -> UnderYellow; else -> Color.White }
                drawX(c, r * 0.85f, col)
            } else {
                val col = when (l.kind) { ArtKind.PRIMARY -> ReadGold; ArtKind.RUN -> RunRed; else -> Color.White }
                drawCircle(if (cb && l.kind == ArtKind.PRIMARY) col else Color(0xFF13284A), r, c)
                drawCircle(col, r, c, style = Stroke(3.5f))
            }
        }
    }
}

private fun DrawScope.drawPolyline(pts: List<Offset>, color: Color, width: Float, dashed: Boolean = false) {
    if (pts.size < 2) return
    val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(10f, 8f)) else null))
}

private fun DrawScope.drawArrow(pts: List<Offset>, color: Color, size: Float) {
    if (pts.size < 2) return
    val a = pts[pts.size - 2]; val b = pts.last()
    val ang = atan2(b.y - a.y, b.x - a.x)
    val l = Offset(b.x - size * cos(ang - 0.5f), b.y - size * sin(ang - 0.5f))
    val rr = Offset(b.x - size * cos(ang + 0.5f), b.y - size * sin(ang + 0.5f))
    drawPath(Path().apply { moveTo(b.x, b.y); lineTo(l.x, l.y); lineTo(rr.x, rr.y); close() }, color)
}

private fun DrawScope.drawT(a: Offset, b: Offset, color: Color, size: Float) {
    val ang = atan2(b.y - a.y, b.x - a.x) + (Math.PI / 2).toFloat()
    drawLine(color, Offset(b.x - size * cos(ang), b.y - size * sin(ang)), Offset(b.x + size * cos(ang), b.y + size * sin(ang)), 3f)
}

private fun DrawScope.drawX(c: Offset, s: Float, color: Color) {
    drawLine(color, Offset(c.x - s, c.y - s), Offset(c.x + s, c.y + s), 4f, cap = StrokeCap.Round)
    drawLine(color, Offset(c.x - s, c.y + s), Offset(c.x + s, c.y - s), 4f, cap = StrokeCap.Round)
}

/** Concept tabs (scrolls sideways). Null = every play. */
@Composable
private fun <T> TabRow(items: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { (k, label) ->
            val on = k == selected
            Box(
                Modifier.heightIn(min = 36.dp).clip(CardShape).background(if (on) Pc.Gold else Pc.Card).clickable { onPick(k) }.padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label.uppercase(), style = PcType.label.copy(color = if (on) Pc.NavyDark else Pc.Text2, fontSize = 13.sp), maxLines = 1) }
        }
    }
}

/** ◀ play card ▶ with swipe. */
@Composable
private fun CarouselCard(
    index: Int, count: Int, title: String, sub: String, blurb: String,
    onPrev: () -> Unit, onNext: () -> Unit, offense: Boolean, art: @Composable (Modifier) -> Unit,
) {
    var drag by remember { mutableStateOf(0f) }
    Column(
        Modifier.fillMaxWidth().clip(CardShape).background(Pc.Card)
            .pointerInput(count) {
                detectHorizontalDragGestures(
                    onDragEnd = { if (drag < -60) onNext() else if (drag > 60) onPrev(); drag = 0f },
                    onHorizontalDrag = { _, d -> drag += d },
                )
            },
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(48.dp).height(44.dp).clip(CardShape).clickable(onClick = onPrev), contentAlignment = Alignment.Center) {
                Text("◀", style = PcType.title.copy(color = Pc.Gold))
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title.uppercase(), style = PcType.title.copy(fontSize = 18.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("$sub  ·  ${index + 1} of $count", style = PcType.small.copy(fontSize = 12.sp), maxLines = 1)
            }
            Box(Modifier.width(48.dp).height(44.dp).clip(CardShape).clickable(onClick = onNext), contentAlignment = Alignment.Center) {
                Text("▶", style = PcType.title.copy(color = Pc.Gold))
            }
        }
        art(Modifier.fillMaxWidth().height(150.dp))
        // In colorblind mode the key stays on screen, since the colors differ from the usual playbook ones.
        if (A11y.colorblind) Box(Modifier.padding(horizontal = 10.dp)) { ArtLegend(offense) }
        Text(blurb, style = PcType.small.copy(fontSize = 12.sp), maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
    }
}

/**
 * Offense play call: pick a concept tab (or a formation), cycle plays with ◀ ▶ or a swipe while looking at the
 * play art, flip it, set the tempo, then CALL PLAY.
 */
@Composable
fun OffenseCarousel(
    nearGoal: Boolean,
    isPinned: (String) -> Boolean = { false },
    onPin: ((String) -> Unit)? = null,
    onCall: (OffPlay, Boolean, Tempo) -> Unit,
) {
    var concept by remember { mutableStateOf<OffConcept?>(null) }
    var formation by remember { mutableStateOf<Formation?>(null) }
    var index by remember { mutableIntStateOf(0) }
    var flipped by remember { mutableStateOf(false) }
    var tempo by remember { mutableStateOf(Tempo.NORMAL) }
    val plays = remember(concept, formation, nearGoal) { PlayArt.carousel(concept, nearGoal, formation) }
    val play = plays[index.mod(plays.size)]
    val ghost = remember { PlayArt.defense(Playbook.def("c3_sky")) }

    TabRow(listOf<Pair<OffConcept?, String>>(null to "All") + OffConcept.entries.map { it to it.label }, concept) { concept = it; index = 0 }
    TabRow(listOf<Pair<Formation?, String>>(null to "Any formation") + Formation.entries.filter { nearGoal || it != Formation.GOAL_LINE }.map { it to it.short }, formation) { formation = it; index = 0 }
    CarouselCard(
        index.mod(plays.size), plays.size, play.name, "${play.formation.label}${if (flipped) " (flipped)" else ""}", play.blurb,
        onPrev = { index-- }, onNext = { index++ }, offense = true,
    ) { m -> PlayArtCanvas(remember(play, flipped) { PlayArt.offense(play, flipped) }, true, m, ghost) }
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        MiniChip(if (flipped) "⇆ Flipped" else "⇆ Flip", flipped, Modifier.weight(1f)) { flipped = !flipped }
        Tempo.entries.forEach { t -> MiniChip(t.label, tempo == t, Modifier.weight(1f)) { tempo = t } }
    }
    if (onPin != null) {
        val pinned = isPinned(play.id)
        MiniChip(if (pinned) "📌 On your call sheet (tap to remove)" else "📌 Pin to call sheet for this situation", pinned, Modifier.fillMaxWidth().padding(top = 6.dp)) { onPin(play.id) }
    }
    Box(
        Modifier.fillMaxWidth().padding(top = 6.dp).height(54.dp).clip(CardShape).background(Pc.Gold).clickable { onCall(play, flipped, tempo) },
        contentAlignment = Alignment.Center,
    ) { Text("CALL PLAY", style = PcType.title.copy(color = Pc.NavyDark, fontWeight = FontWeight.Bold), textAlign = TextAlign.Center) }
}

/** Defense call: category tabs, cycle defenses with their coverage art, CALL DEFENSE. */
@Composable
fun DefenseCarousel(
    goalLine: Boolean,
    isPinned: (String) -> Boolean = { false },
    onPin: ((String) -> Unit)? = null,
    onCall: (DefPlay) -> Unit,
) {
    var cat by remember { mutableStateOf<DefCall?>(null) }
    var index by remember { mutableIntStateOf(0) }
    val cats = DefCall.entries.filter { it != DefCall.GOAL_LINE || goalLine }
    val plays = remember(cat, goalLine) { Playbook.defense.filter { (cat == null || it.category == cat) && (goalLine || it.category != DefCall.GOAL_LINE) } }
    val play = plays[index.mod(plays.size)]
    val ghost = remember { PlayArt.offense(Playbook.off("inside_zone"), false) }
    TabRow(listOf<Pair<DefCall?, String>>(null to "All") + cats.map { it to it.label }, cat) { cat = it; index = 0 }
    CarouselCard(
        index.mod(plays.size), plays.size, play.name, "${play.category.label} · ${play.rushers.size} rush${if (play.man) " · man" else " · zone"}", play.blurb,
        onPrev = { index-- }, onNext = { index++ }, offense = false,
    ) { m -> PlayArtCanvas(remember(play) { PlayArt.defense(play) }, false, m, ghost) }
    if (onPin != null) {
        val pinned = isPinned(play.id)
        MiniChip(if (pinned) "📌 On your call sheet (tap to remove)" else "📌 Pin to call sheet for this situation", pinned, Modifier.fillMaxWidth().padding(top = 6.dp)) { onPin(play.id) }
    }
    Box(
        Modifier.fillMaxWidth().padding(top = 6.dp).height(54.dp).clip(CardShape).background(Pc.Gold).clickable { onCall(play) },
        contentAlignment = Alignment.Center,
    ) { Text("CALL DEFENSE", style = PcType.title.copy(color = Pc.NavyDark, fontWeight = FontWeight.Bold), textAlign = TextAlign.Center) }
}

/** Key to the play-art colors and shapes. Shown under the art in colorblind mode. */
@Composable
fun ArtLegend(offense: Boolean) {
    Text(
        when {
            A11y.colorblind && offense -> "Yellow, filled = first read · White = routes · Orange = run · T = block"
            A11y.colorblind -> "Orange = rush · Blue solid = deep zone · Green dashed = hook · Pink dotted = flat · Dashed line = man"
            offense -> "Gold = first read · White = routes · Red = run · T = block"
            else -> "Red = rush · Blue = deep zone · Yellow = hook · Purple = flat · Dashed = man"
        },
        style = PcType.small.copy(fontSize = 11.sp, color = Pc.Muted), modifier = Modifier.padding(top = 2.dp),
    )
}

@Suppress("unused")
private fun unusedFill(m: Modifier) = m.fillMaxSize()
