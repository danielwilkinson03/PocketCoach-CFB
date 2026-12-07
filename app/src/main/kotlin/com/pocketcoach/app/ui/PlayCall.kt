package com.pocketcoach.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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

/** First-read and run colors for overlays drawn outside play art (the play editor), following colorblind mode. */
internal val ReadGold: Color get() = if (A11y.colorblind) ColorblindArt.read else StandardArt.read
internal val RunRed: Color get() = if (A11y.colorblind) ColorblindArt.run else StandardArt.run

/**
 * A printed-playbook style diagram: chalkboard field, offense as circles, defense as X's.
 * Routes end in arrowheads, the first read is gold, runs are red, blocks end in a T, zones are shaded bubbles.
 */
@Composable
fun PlayArtCanvas(lines: List<ArtLine>, offense: Boolean, modifier: Modifier = Modifier, ghost: List<ArtLine> = emptyList()) {
    // Colorblind mode also adds shape cues, so nothing depends on color alone: zones get different
    // outline patterns (deep solid, hook dashed, flat dotted) and the first read is a filled circle.
    val cb = A11y.colorblind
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
        drawPlayArt(lines, ghost, ::p, r, cb)
    }
}

/** Draws play art lines with printed-playbook symbols. Shared by the play-call cards and the play editor. */
internal fun DrawScope.drawPlayArt(lines: List<ArtLine>, ghost: List<ArtLine>, p: (Pt) -> Offset, r: Float, cb: Boolean = A11y.colorblind) {
    val scale = r / 0.8f
    val k = if (cb) ColorblindArt else StandardArt
    val RouteWhite = k.route; val ReadGold = k.read; val RunRed = k.run; val BlockGrey = k.block
    val DeepBlue = k.deep; val UnderYellow = k.under; val FlatPurple = k.flat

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
            ArtKind.MOTION -> drawZigzag(pts, RouteWhite.copy(alpha = 0.85f), r)
        }
    }
    // Players on top of the lines.
    for (l in lines) {
        if (!l.drawPlayer) continue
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

internal fun DrawScope.drawPolyline(pts: List<Offset>, color: Color, width: Float, dashed: Boolean = false) {
    if (pts.size < 2) return
    val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(10f, 8f)) else null))
}

/** Pre-snap motion: the standard zigzag from where he lines up to where he is at the snap. */
private fun DrawScope.drawZigzag(pts: List<Offset>, color: Color, r: Float) {
    if (pts.size < 2) return
    val a = pts.first(); val b = pts.last()
    val len = kotlin.math.hypot(b.x - a.x, b.y - a.y)
    if (len < 1f) return
    val ux = (b.x - a.x) / len; val uy = (b.y - a.y) / len
    val step = r * 0.9f
    val n = (len / step).toInt().coerceAtLeast(2)
    val path = Path().apply {
        moveTo(a.x, a.y)
        for (i in 1 until n) {
            val d = i * len / n
            val off = if (i % 2 == 0) -r * 0.45f else r * 0.45f
            lineTo(a.x + ux * d - uy * off, a.y + uy * d + ux * off)
        }
        lineTo(b.x, b.y)
    }
    drawPath(path, color, style = Stroke(3f, cap = StrokeCap.Round))
}

internal fun DrawScope.drawArrow(pts: List<Offset>, color: Color, size: Float) {
    if (pts.size < 2) return
    val a = pts[pts.size - 2]; val b = pts.last()
    val ang = atan2(b.y - a.y, b.x - a.x)
    val l = Offset(b.x - size * cos(ang - 0.5f), b.y - size * sin(ang - 0.5f))
    val rr = Offset(b.x - size * cos(ang + 0.5f), b.y - size * sin(ang + 0.5f))
    drawPath(Path().apply { moveTo(b.x, b.y); lineTo(l.x, l.y); lineTo(rr.x, rr.y); close() }, color)
}

internal fun DrawScope.drawT(a: Offset, b: Offset, color: Color, size: Float) {
    val ang = atan2(b.y - a.y, b.x - a.x) + (Math.PI / 2).toFloat()
    drawLine(color, Offset(b.x - size * cos(ang), b.y - size * sin(ang)), Offset(b.x + size * cos(ang), b.y + size * sin(ang)), 3f)
}

internal fun DrawScope.drawX(c: Offset, s: Float, color: Color) {
    drawLine(color, Offset(c.x - s, c.y - s), Offset(c.x + s, c.y + s), 4f, cap = StrokeCap.Round)
    drawLine(color, Offset(c.x - s, c.y + s), Offset(c.x + s, c.y - s), 4f, cap = StrokeCap.Round)
}

/** Concept tabs (scrolls sideways). Null = every play. */
@Composable
internal fun <T> TabRow(items: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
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

/** A concept button on the first step of the play picker. */
internal data class ConceptTile(val key: String, val label: String, val sub: String)

/** Step 1 of the play picker: big concept buttons in a 2-column grid (style guide: play-call buttons are a 2-column grid). */
@Composable
internal fun ConceptGrid(tiles: List<ConceptTile>, onPick: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        tiles.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { t ->
                    Column(
                        Modifier.weight(1f).fillMaxHeight().heightIn(min = 56.dp).clip(CardShape).background(Pc.Card)
                            .clickable { onPick(t.key) }.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(t.label.uppercase(), style = PcType.title.copy(fontSize = 16.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(t.sub, style = PcType.small.copy(fontSize = 12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (row.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

/** Step 2 header: back to the concepts, plus the concept's name and how many plays it has. */
@Composable
private fun PickerHeader(title: String, count: Int, noun: String = "play", onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.heightIn(min = 44.dp).clip(CardShape).background(Pc.Card).clickable(onClick = onBack).padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) { Text("◀ CONCEPTS", style = PcType.label.copy(color = Pc.Gold, fontSize = 13.sp), maxLines = 1) }
        Text(
            title.uppercase(), style = PcType.title.copy(fontSize = 17.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 10.dp),
        )
        Text("$count $noun${if (count == 1) "" else "s"}", style = PcType.small.copy(fontSize = 12.sp), maxLines = 1)
    }
}

/**
 * Step 2 of the play picker: every play in the concept at once, as small play-art cards in a 2-column grid.
 * Tap a card to select it (gold border). The grid scrolls on its own so the call button below stays in reach.
 */
@Composable
private fun <T> PlayGrid(
    plays: List<T>, selected: Int, onSelect: (Int) -> Unit,
    idOf: (T) -> String, title: (T) -> String, sub: (T) -> String,
    art: @Composable (T, Modifier) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(max = 300.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        plays.withIndex().chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { (i, play) ->
                    key(idOf(play)) {
                        val on = i == selected
                        Column(
                            Modifier.weight(1f).fillMaxHeight().clip(CardShape).background(if (on) Pc.CardHi else Pc.Card)
                                .border(if (on) 2.dp else 1.dp, if (on) Pc.Gold else Pc.CardHi, CardShape)
                                .clickable { onSelect(i) },
                        ) {
                            art(play, Modifier.fillMaxWidth().height(78.dp))
                            Text(
                                title(play).uppercase(), style = PcType.label.copy(color = if (on) Pc.Gold else Pc.Text, fontSize = 13.sp),
                                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 4.dp),
                            )
                            Text(
                                sub(play), style = PcType.small.copy(fontSize = 11.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 6.dp),
                            )
                        }
                    }
                }
                if (row.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

/** The selected play's note and the big gold call button, naming the play so there's no doubt what goes in. */
@Composable
private fun CallButton(label: String, playName: String, blurb: String, onCall: () -> Unit) {
    Text(blurb, style = PcType.small.copy(fontSize = 12.sp), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
    Box(
        Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 54.dp).clip(CardShape).background(Pc.Gold).clickable(onClick = onCall).padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "$label: ${playName.uppercase()}", style = PcType.title.copy(color = Pc.NavyDark, fontWeight = FontWeight.Bold),
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PinChip(pinned: Boolean, onClick: () -> Unit) {
    MiniChip(if (pinned) "📌 On your call sheet (tap to remove)" else "📌 Pin to call sheet for this situation", pinned, Modifier.fillMaxWidth().padding(top = 6.dp), onClick)
}

/** Plays you drew, filtered for the field position (goal-line sets only near the goal line). */
private fun minePlays(custom: List<OffPlay>, nearGoal: Boolean) = custom.filter { nearGoal || it.formation != Formation.GOAL_LINE }.ifEmpty { custom }

/**
 * Offense play call, in two steps like a console playbook: tap a concept (inside run, quick pass, ★ My plays...),
 * then see all its plays at once as play-art cards. Tap one to select it, flip it or filter by formation,
 * set the tempo, then CALL. The tempo row stays on both steps.
 */
@Composable
fun OffensePicker(
    nearGoal: Boolean,
    custom: List<OffPlay> = emptyList(),
    isPinned: (String) -> Boolean = { false },
    onPin: ((String) -> Unit)? = null,
    /** The tempo is the game's, not the picker's: hurry-up stays on between snaps until you turn it off. */
    tempo: Tempo = Tempo.NORMAL,
    onTempo: (Tempo) -> Unit = {},
    /** Opens straight on one concept's plays (screenshots and tests); null starts on the concept buttons. */
    startConcept: String? = null,
    onCall: (OffPlay, Boolean, Tempo) -> Unit,
) {
    // Concept keys: null (the concept buttons), "mine" (plays you drew) or an OffConcept name.
    var concept by remember { mutableStateOf(startConcept) }
    var formation by remember { mutableStateOf<Formation?>(null) }
    var index by remember { mutableIntStateOf(0) }
    var flipped by remember { mutableStateOf(false) }
    val ghost = remember { PlayArt.defense(Playbook.def("c3_sky")) }

    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("TEMPO", style = PcType.label.copy(fontSize = 12.sp), modifier = Modifier.padding(end = 2.dp))
        Tempo.entries.forEach { t -> MiniChip(t.label, tempo == t, Modifier.weight(1f)) { onTempo(t) } }
    }

    val c = concept
    if (c == null || (c == "mine" && custom.isEmpty())) {
        val tiles = buildList {
            if (custom.isNotEmpty()) add(ConceptTile("mine", "★ My plays", "${minePlays(custom, nearGoal).size} drawn by you"))
            OffConcept.entries.forEach { oc ->
                add(ConceptTile(oc.name, oc.label, "${PlayArt.carousel(oc, nearGoal, null, custom).size} plays"))
            }
        }
        ConceptGrid(tiles) { concept = it; formation = null; index = 0 }
        return
    }

    val inConcept = remember(c, nearGoal, custom) {
        if (c == "mine") minePlays(custom, nearGoal) else PlayArt.carousel(OffConcept.entries.firstOrNull { it.name == c }, nearGoal, null, custom)
    }
    val plays = remember(inConcept, formation) { formation?.let { f -> inConcept.filter { it.formation == f }.ifEmpty { inConcept } } ?: inConcept }
    val title = if (c == "mine") "★ My plays" else OffConcept.entries.firstOrNull { it.name == c }?.label ?: "Plays"
    PickerHeader(title, plays.size) { concept = null; formation = null; index = 0 }
    val formations = inConcept.map { it.formation }.distinct()
    if (formations.size > 1) {
        TabRow(listOf<Pair<Formation?, String>>(null to "Any formation") + formations.map { it to it.short }, formation) { formation = it; index = 0 }
    }
    val sel = index.coerceIn(0, plays.size - 1)
    PlayGrid(
        plays, sel, onSelect = { index = it },
        idOf = { it.id }, title = { (if (it.isCustom) "★ " else "") + it.name }, sub = { it.formation.short },
    ) { play, m -> PlayArtCanvas(remember(play, flipped) { PlayArt.offense(play, flipped) }, true, m, ghost) }
    // In colorblind mode the key stays on screen, since the colors differ from the usual playbook ones.
    if (A11y.colorblind) ArtLegend(true)
    val play = plays[sel]
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        MiniChip(if (flipped) "⇆ Flipped (tap to undo)" else "⇆ Flip all plays", flipped, Modifier.weight(1f)) { flipped = !flipped }
    }
    if (onPin != null && !play.isCustom) PinChip(isPinned(play.id)) { onPin(play.id) }
    CallButton("CALL", play.name, "${play.formation.label}${if (flipped) " (flipped)" else ""} · ${play.blurb}") { onCall(play, flipped, tempo) }
}

/**
 * Defense call, the same two steps as offense: tap a call type (base zone, blitz, ★ My plays...),
 * then see its defenses at once with their coverage art, tap one and CALL.
 */
@Composable
fun DefensePicker(
    goalLine: Boolean,
    custom: List<DefPlay> = emptyList(),
    isPinned: (String) -> Boolean = { false },
    onPin: ((String) -> Unit)? = null,
    /** Opens straight on one call type's defenses (screenshots and tests); null starts on the call-type buttons. */
    startCategory: String? = null,
    onCall: (DefPlay) -> Unit,
) {
    var cat by remember { mutableStateOf(startCategory) }
    var index by remember { mutableIntStateOf(0) }
    val ghost = remember { PlayArt.offense(Playbook.off("inside_zone"), false) }
    fun inCat(key: String): List<DefPlay> {
        if (key == "mine") return custom
        val dc = DefCall.entries.firstOrNull { it.name == key }
        return (custom + Playbook.defense).filter { (dc == null || it.category == dc) && (goalLine || it.category != DefCall.GOAL_LINE || it.id.startsWith("cd_")) }
            .ifEmpty { Playbook.defense }
    }

    val c = cat
    if (c == null || (c == "mine" && custom.isEmpty())) {
        val tiles = buildList {
            if (custom.isNotEmpty()) add(ConceptTile("mine", "★ My plays", "${custom.size} drawn by you"))
            DefCall.entries.filter { it != DefCall.GOAL_LINE || goalLine }.forEach { dc ->
                val n = inCat(dc.name).size
                add(ConceptTile(dc.name, dc.label, "${dc.rushers} rush · $n ${if (n == 1) "call" else "calls"}"))
            }
        }
        ConceptGrid(tiles) { cat = it; index = 0 }
        return
    }

    val plays = remember(c, goalLine, custom) { inCat(c) }
    val title = if (c == "mine") "★ My plays" else DefCall.entries.firstOrNull { it.name == c }?.label ?: "Defenses"
    PickerHeader(title, plays.size, noun = "call") { cat = null; index = 0 }
    val sel = index.coerceIn(0, plays.size - 1)
    PlayGrid(
        plays, sel, onSelect = { index = it },
        idOf = { it.id }, title = { (if (it.id.startsWith("cd_")) "★ " else "") + it.name },
        sub = { "${it.rushers.size} rush · ${if (it.man) "man" else "zone"}" },
    ) { play, m -> PlayArtCanvas(remember(play) { PlayArt.defense(play) }, false, m, ghost) }
    if (A11y.colorblind) ArtLegend(false)
    val play = plays[sel]
    if (onPin != null && !play.id.startsWith("cd_")) PinChip(isPinned(play.id)) { onPin(play.id) }
    CallButton("CALL", play.name, play.blurb) { onCall(play) }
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
