package com.pocketcoach.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import com.pocketcoach.engine.sim.DefPackage
import com.pocketcoach.engine.sim.DefPlay
import com.pocketcoach.engine.sim.Formation
import com.pocketcoach.engine.sim.OffConcept
import com.pocketcoach.engine.sim.OffPlay
import com.pocketcoach.engine.sim.Personnel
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
internal fun <T> TabRow(items: List<Pair<T, String>>, selected: T, modifier: Modifier = Modifier.fillMaxWidth(), onPick: (T) -> Unit) {
    Row(modifier.horizontalScroll(rememberScrollState()).padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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

/**
 * Step 1 of the play picker: big concept buttons, 3 across on a normal phone (2 with big display settings), so every
 * concept shows without scrolling.
 */
@Composable
internal fun ConceptGrid(tiles: List<ConceptTile>, compact: Boolean = false, onPick: (String) -> Unit) = androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
    // Compact (16 formations): 4 across with smaller names, so the whole list still fits without scrolling.
    val cols = if (compact && maxWidth >= 340.dp) 4 else if (maxWidth >= 300.dp) 3 else 2
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp)) {
        tiles.chunked(cols).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { t ->
                    Column(
                        Modifier.weight(1f).fillMaxHeight().heightIn(min = if (compact) 42.dp else 52.dp).clip(CardShape).background(Pc.Card)
                            .clickable { onPick(t.key) }.padding(horizontal = if (compact) 6.dp else 8.dp, vertical = if (compact) 3.dp else 5.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(t.label.uppercase(), style = PcType.title.copy(fontSize = if (compact) 12.sp else 15.sp, lineHeight = if (compact) 13.sp else androidx.compose.ui.unit.TextUnit.Unspecified), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(t.sub, style = PcType.small.copy(fontSize = if (compact) 10.sp else 11.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                repeat(cols - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * Step 2 header, one row: a back button that names the group and how many plays it holds, then the filter tabs
 * (formations, concepts or calls) beside it, swiping sideways. One row instead of two keeps the CALL button on screen.
 */
@Composable
private fun PickerHeader(title: String, count: Int, noun: String = "play", onBack: () -> Unit, tabs: (@Composable (Modifier) -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(
            // With filters beside it, the back button shares the row (about 2 to 3) so big text never squeezes them out.
            (if (tabs == null) Modifier.widthIn(max = 400.dp) else Modifier.weight(1f).widthIn(max = 168.dp)).heightIn(min = 42.dp).clip(CardShape).background(Pc.Card)
                .clickable(onClick = onBack).padding(horizontal = 10.dp, vertical = 3.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text("◀ ${title.uppercase()}", style = PcType.label.copy(color = Pc.Gold, fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("$count $noun${if (count == 1) "" else "s"} · tap to go back", style = PcType.small.copy(fontSize = 10.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        tabs?.invoke(Modifier.weight(1.5f))
    }
}

/**
 * Step 2 of the play picker: every play in the group at once, as play-art cards (3 across on a normal phone, 2 with
 * big display settings). Tap a card to select it (gold border).
 * With [fit] (the game screen), the grid gets whatever height is left above the CALL button and sizes the cards to
 * fit in it, so no scrolling is needed; only if even the smallest cards can't fit does it scroll on its own.
 */
@Composable
private fun <T> PlayGrid(
    plays: List<T>, selected: Int, onSelect: (Int) -> Unit,
    idOf: (T) -> String, title: (T) -> String, sub: (T) -> String,
    fit: Boolean = false,
    modifier: Modifier = Modifier,
    /** Paging for big groups: the page shown and how to turn it. Null = every card at once (the defense). */
    page: Int? = null,
    onPage: (Int) -> Unit = {},
    art: @Composable (T, Modifier) -> Unit,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth().padding(top = 4.dp)) {
        val gap = 6.dp
        val baseCols = if (maxWidth >= 300.dp) 3 else 2
        if (page != null) {
            // Paged: as many cards as fit at a readable size (at most PAGE_ROWS rows), with the page row on top.
            // Like the fitted grid below: the usual columns first, then without the formation line, then one more column.
            val density0 = androidx.compose.ui.platform.LocalDensity.current
            val nameH0 = with(density0) { 17.sp.toDp() } + 6.dp
            val subH0 = with(density0) { 14.sp.toDp() } + 2.dp
            val pageRowH = 36.dp
            val boundedH = fit && constraints.hasBoundedHeight
            fun capacity(h: androidx.compose.ui.unit.Dp, cols: Int, withSub: Boolean): Int {
                val rowH = nameH0 + (if (withSub) subH0 else 0.dp) + PAGE_MIN_ART + gap
                return cols * ((h + gap) / rowH).toInt().coerceIn(0, PAGE_ROWS)
            }
            fun best(h: androidx.compose.ui.unit.Dp): Int {
                val options = listOf(baseCols to true, baseCols to false, baseCols + 1 to true, baseCols + 1 to false).map { (c, sub) -> capacity(h, c, sub) }
                return (options.firstOrNull { it >= baseCols * 2 } ?: options.max()).coerceAtLeast(1)
            }
            val single = !boundedH && plays.size <= baseCols * PAGE_ROWS || boundedH && plays.size <= best(maxHeight)
            val perPage = if (!boundedH) baseCols * PAGE_ROWS else if (single) plays.size.coerceAtLeast(1) else best(maxHeight - pageRowH)
            val pages = if (single) 1 else (plays.size + perPage - 1) / perPage
            val pg = page.coerceIn(0, pages - 1)
            val from = pg * perPage
            val shown = plays.subList(from, minOf(plays.size, from + perPage))
            // Turning the page selects its first play, so the CALL button always names a card you can see.
            val turn = { to: Int -> onPage(to); onSelect(to * perPage) }
            var drag by remember { mutableStateOf(0f) }
            Column(Modifier.fillMaxWidth()) {
                if (pages > 1) PageRow(pg, pages, plays.size, turn)
                PlayGrid(
                    shown, selected - from, onSelect = { onSelect(from + it) }, idOf = idOf, title = title, sub = sub, fit = fit,
                    modifier = Modifier.pointerInput(pg, pages) {
                        detectHorizontalDragGestures(
                            onDragStart = { drag = 0f },
                            onDragEnd = {
                                if (drag < -60f && pg < pages - 1) turn(pg + 1)
                                if (drag > 60f && pg > 0) turn(pg - 1)
                            },
                        ) { _, dx -> drag += dx }
                    },
                    art = art,
                )
            }
            return@BoxWithConstraints
        }
        // Name line, and the formation line under it, at the current text size.
        val density = androidx.compose.ui.platform.LocalDensity.current
        val nameH = with(density) { 17.sp.toDp() } + 6.dp
        val subH = with(density) { 14.sp.toDp() } + 2.dp
        val bounded = fit && constraints.hasBoundedHeight
        // Fitted: the roomiest layout whose cards still fit. First the usual columns, then without the formation line,
        // then one more column. Only if none fits does the grid scroll (largest display settings).
        fun rowsFor(c: Int) = (plays.size + c - 1) / c
        fun fits(c: Int, textH: androidx.compose.ui.unit.Dp) = (textH + MIN_ART) * rowsFor(c) + gap * (rowsFor(c) - 1) <= maxHeight
        val layouts = listOf(baseCols to true, baseCols to false, baseCols + 1 to true, baseCols + 1 to false)
        val (cols, showSub) = if (!bounded) layouts.first() else layouts.firstOrNull { (c, sub) -> fits(c, nameH + if (sub) subH else 0.dp) } ?: layouts.last()
        val textH = nameH + if (showSub) subH else 0.dp
        val rows = rowsFor(cols)
        val fitRow = if (bounded && rows > 0) (maxHeight - gap * (rows - 1)) / rows else 0.dp
        val rowH = when {
            bounded && fitRow >= textH + MIN_ART -> minOf(fitRow, textH + MAX_ART)
            bounded -> textH + MIN_ART
            else -> textH + 70.dp
        }
        val scroll = rememberScrollState()
        val report = LocalFitReport.current
        Column(
            Modifier.fillMaxWidth().then(if (bounded) Modifier else Modifier.heightIn(max = 300.dp)).verticalScroll(scroll)
                .then(if (report != null) Modifier.onGloballyPositioned { report("play grid", scroll.maxValue) } else Modifier),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            plays.withIndex().chunked(cols).forEach { row ->
                Row(Modifier.fillMaxWidth().height(rowH), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEach { (i, play) ->
                        key(idOf(play)) {
                            val on = i == selected
                            Column(
                                Modifier.weight(1f).fillMaxHeight().clip(CardShape).background(if (on) Pc.CardHi else Pc.Card)
                                    .border(if (on) 2.dp else 1.dp, if (on) Pc.Gold else Pc.CardHi, CardShape)
                                    .clickable { onSelect(i) },
                            ) {
                                art(play, Modifier.fillMaxWidth().weight(1f))
                                Text(
                                    title(play).uppercase(), style = PcType.label.copy(color = if (on) Pc.Gold else Pc.Text, fontSize = 12.sp),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 3.dp),
                                )
                                if (showSub) {
                                    Text(
                                        sub(play), style = PcType.small.copy(fontSize = 10.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(start = 6.dp, end = 6.dp),
                                    )
                                }
                                Box(Modifier.height(3.dp))
                            }
                        }
                    }
                    repeat(cols - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Smallest and largest play-art height on a fitted card. */
private val MIN_ART = 28.dp
private val MAX_ART = 86.dp

/**
 * The selected play's note, then one row: flip and pin as small square buttons, and the big gold call button naming
 * the play so there's no doubt what goes in. Always the last thing in the picker, so it is never pushed off screen.
 */
@Composable
private fun CallFooter(
    label: String, playName: String, blurb: String,
    flipped: Boolean? = null, onFlip: (() -> Unit)? = null,
    pinned: Boolean? = null, onPin: (() -> Unit)? = null,
    onCall: () -> Unit,
) {
    Text(blurb, style = PcType.small.copy(fontSize = 12.sp), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
    Row(Modifier.fillMaxWidth().padding(top = 4.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (onFlip != null) SquareTool("⇆", if (flipped == true) "FLIPPED" else "FLIP", flipped == true, onFlip)
        if (onPin != null) SquareTool("📌", if (pinned == true) "PINNED" else "PIN", pinned == true, onPin)
        Box(
            Modifier.weight(1f).fillMaxHeight().heightIn(min = 54.dp).clip(CardShape).background(Pc.Gold).clickable(onClick = onCall).padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "$label: ${playName.uppercase()}", style = PcType.title.copy(color = Pc.NavyDark, fontWeight = FontWeight.Bold),
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A small square button beside CALL: an icon over a one-word label, gold when it's on. */
@Composable
private fun SquareTool(icon: String, label: String, on: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.widthIn(min = 58.dp).fillMaxHeight().heightIn(min = 54.dp).clip(CardShape).background(if (on) Pc.Gold else Pc.Card)
            .clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(icon, style = PcType.bodyStrong.copy(fontSize = 16.sp, color = if (on) Pc.NavyDark else Pc.Text), maxLines = 1)
        Text(label, style = PcType.label.copy(fontSize = 10.sp, color = if (on) Pc.NavyDark else Pc.Text2), maxLines = 1)
    }
}

/** Plays you drew, filtered for the field position (goal-line sets only near the goal line). */
private fun minePlays(custom: List<OffPlay>, nearGoal: Boolean) = custom.filter { nearGoal || it.formation != Formation.GOAL_LINE }.ifEmpty { custom }

/** Key prefix for a personnel package on the first step of the picker (the rest is the enum name). */
private const val PKG = "P:"

/** Key prefix for a formation on the first step of the offense picker (the rest is the enum name). */
private const val FORM = "F:"

/** How the first step of the offense picker groups the plays. Remembered on the phone. */
enum class PlayGroup(val label: String) { CONCEPT("Concept"), FORMATION("Formation"), PERSONNEL("Personnel") }

/** "By concept" / "By personnel": how the first step of the defense picker groups the calls. Remembered on the phone. */
@Composable
private fun GroupToggle(byPersonnel: Boolean, onChange: (Boolean) -> Unit) {
    TabRow(listOf(false to "By concept", true to "By personnel"), byPersonnel, onPick = onChange)
}

/** The three filters of the offense picker. Null = any. */
private data class OffFilter(val concept: OffConcept? = null, val formation: Formation? = null, val personnel: Personnel? = null, val mine: Boolean = false)

/** Every play (yours first) that passes all the filters that are set. */
private fun filtered(f: OffFilter, nearGoal: Boolean, custom: List<OffPlay>): List<OffPlay> {
    val mine = minePlays(custom, nearGoal)
    if (f.mine) return mine.filter { (f.concept == null || it.concept == f.concept) && (f.formation == null || it.formation == f.formation) && (f.personnel == null || it.personnel == f.personnel) }
    return Playbook.browse(f.concept, f.formation, f.personnel, nearGoal, mine)
}

/** Which filter chip is open (its choices replace the play cards until one is picked). */
private enum class FilterKind(val label: String) { CONCEPT("Concept"), FORMATION("Formation"), PERSONNEL("Personnel") }

/** Most rows of play cards on one page (3 across on a normal phone): swipe or tap the arrows for more. */
private const val PAGE_ROWS = 3

/** Smallest play-art height on a paged card: a page holds fewer rows rather than shrinking art below this. */
private val PAGE_MIN_ART = 32.dp

/**
 * Offense play call, in two steps like a console playbook: first pick a concept (inside run, quick pass, ★ My plays...),
 * a formation (Gun Trips, I-Form Pro...) or a personnel package (10, 11, 12...); then see its plays as play-art cards,
 * narrowed by the other two with the filter buttons beside the back button. Tap a card to select it, flip it, set the
 * tempo, then CALL. Big groups go on pages: swipe the cards or tap the arrows.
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
    /**
     * Opens straight on one group's plays (screenshots and tests): a concept name, "mine", "P:" + a personnel name or
     * "F:" + a formation name. Null starts on the group buttons.
     */
    startConcept: String? = null,
    /** How the first step groups the plays (the phone remembers the choice). */
    group: PlayGroup = PlayGroup.CONCEPT,
    onGroup: (PlayGroup) -> Unit = {},
    /** The package the defense will most likely send out against a personnel group at this tempo, if known. */
    answer: ((Personnel, Tempo) -> DefPackage)? = null,
    /** Show the tempo row (off on the game screen, where the tempo lives in the clock tray). */
    showTempo: Boolean = true,
    /**
     * Fit the picker into the height it is given (the game screen gives it `Modifier.weight(1f, fill = false)`):
     * the play cards shrink to fit and the CALL button stays on screen without scrolling.
     */
    fitHeight: Boolean = false,
    modifier: Modifier = Modifier,
    onCall: (OffPlay, Boolean, Tempo) -> Unit,
) {
    // One Column around every row, so the picker stacks top to bottom wherever it is placed
    // (inside a Box its rows were drawn on top of each other, covering the clock tools: v0.3.0 bug).
    Column(modifier.fillMaxWidth()) {
        OffensePickerRows(nearGoal, custom, isPinned, onPin, tempo, onTempo, startConcept, group, onGroup, answer, showTempo, fitHeight, onCall)
    }
}

/** The group key of the first step as filters ("MEDIUM_PASS", "mine", "P:TEN", "F:BUNCH"). */
private fun filterFor(key: String): OffFilter = when {
    key == "mine" -> OffFilter(mine = true)
    key.startsWith(PKG) -> OffFilter(personnel = Personnel.entries.firstOrNull { it.name == key.removePrefix(PKG) })
    key.startsWith(FORM) -> OffFilter(formation = Formation.entries.firstOrNull { it.name == key.removePrefix(FORM) })
    else -> OffFilter(concept = OffConcept.entries.firstOrNull { it.name == key })
}

@Composable
private fun ColumnScope.OffensePickerRows(
    nearGoal: Boolean,
    custom: List<OffPlay>,
    isPinned: (String) -> Boolean,
    onPin: ((String) -> Unit)?,
    tempo: Tempo,
    onTempo: (Tempo) -> Unit,
    startConcept: String?,
    group: PlayGroup,
    onGroup: (PlayGroup) -> Unit,
    answer: ((Personnel, Tempo) -> DefPackage)?,
    showTempo: Boolean,
    fit: Boolean,
    onCall: (OffPlay, Boolean, Tempo) -> Unit,
) {
    // The group picked on the first step (null = still on it), and the filters narrowing it down.
    var groupKey by remember { mutableStateOf(startConcept) }
    var filter by remember { mutableStateOf(startConcept?.let { filterFor(it) } ?: OffFilter()) }
    var open by remember { mutableStateOf<FilterKind?>(null) }
    var index by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(0) }
    var flipped by remember { mutableStateOf(false) }
    val ghost = remember { PlayArt.defense(Playbook.def("c3_sky")) }

    if (showTempo) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("SNAP", style = PcType.label.copy(fontSize = 12.sp), modifier = Modifier.padding(end = 2.dp))
            Tempo.entries.forEach { t -> MiniChip(t.label, tempo == t, Modifier.widthIn(min = 76.dp)) { onTempo(t) } }
        }
    }

    val key = groupKey
    if (key == null || (key == "mine" && custom.isEmpty())) {
        TabRow(PlayGroup.entries.map { it to it.label }, group, onPick = onGroup)
        val tiles = buildList {
            when (group) {
                PlayGroup.CONCEPT -> {
                    if (custom.isNotEmpty()) add(ConceptTile("mine", "★ My plays", "${minePlays(custom, nearGoal).size} drawn by you"))
                    OffConcept.entries.forEach { oc -> add(ConceptTile(oc.name, oc.label, "${filtered(OffFilter(concept = oc), nearGoal, custom).size} plays")) }
                }
                PlayGroup.FORMATION -> Formation.entries.forEach { f ->
                    val plays = filtered(OffFilter(formation = f), nearGoal, custom)
                    if (plays.isNotEmpty() && (nearGoal || f != Formation.GOAL_LINE)) {
                        add(ConceptTile(FORM + f.name, f.label, "${plays.size} plays · ${plays.map { it.personnel }.distinct().sortedBy { Personnel.order.indexOf(it) }.joinToString("/") { it.code }}"))
                    }
                }
                PlayGroup.PERSONNEL -> Personnel.order.forEach { p ->
                    val n = filtered(OffFilter(personnel = p), nearGoal, custom).size
                    if (n > 0) add(ConceptTile(PKG + p.name, "${p.code} · ${p.label}", "$n plays"))
                }
            }
        }
        FitBody("offense concepts", fit) {
            ConceptGrid(tiles, compact = group == PlayGroup.FORMATION) { k ->
                groupKey = k; filter = filterFor(k); open = null; index = 0; page = 0
            }
        }
        return
    }

    val inGroup = remember(key, nearGoal, custom) { filtered(filterFor(key), nearGoal, custom) }
    val plays = remember(filter, nearGoal, custom) { filtered(filter, nearGoal, custom).ifEmpty { inGroup } }
    val base = filterFor(key)
    val title = when {
        base.mine -> "★ My plays"
        base.personnel != null -> "${base.personnel.code} personnel"
        base.formation != null -> base.formation.label
        else -> base.concept?.label ?: "Plays"
    }
    // The two filters the group doesn't already fix (three for your own plays, which can be anything).
    val kinds = buildList {
        if (base.concept == null) add(FilterKind.CONCEPT)
        if (base.formation == null) add(FilterKind.FORMATION)
        if (base.personnel == null) add(FilterKind.PERSONNEL)
    }.let { if (base.mine) it.take(2) else it }
    fun valueOf(k: FilterKind): String? = when (k) {
        FilterKind.CONCEPT -> filter.concept?.label
        FilterKind.FORMATION -> filter.formation?.short
        FilterKind.PERSONNEL -> filter.personnel?.code
    }
    val back = { groupKey = null; filter = OffFilter(); open = null; index = 0; page = 0 }
    PickerHeader(title, plays.size, onBack = back) { m ->
        Row(m, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            kinds.forEach { k -> FilterChip(k.label, valueOf(k), open == k, Modifier.weight(1f)) { open = if (open == k) null else k } }
        }
    }

    val openKind = open
    if (openKind != null) {
        // The choices for one filter, given the others: each with how many plays it leaves.
        val without = when (openKind) {
            FilterKind.CONCEPT -> filter.copy(concept = null)
            FilterKind.FORMATION -> filter.copy(formation = null)
            FilterKind.PERSONNEL -> filter.copy(personnel = null)
        }
        val pool = filtered(without, nearGoal, custom)
        val tiles = buildList {
            add(ConceptTile("", "Any", "${pool.size} plays"))
            when (openKind) {
                FilterKind.CONCEPT -> OffConcept.entries.forEach { oc -> pool.count { it.concept == oc }.takeIf { it > 0 }?.let { add(ConceptTile(oc.name, oc.label, "$it plays")) } }
                FilterKind.FORMATION -> Formation.entries.forEach { f -> pool.count { it.formation == f }.takeIf { it > 0 }?.let { add(ConceptTile(f.name, f.label, "$it plays")) } }
                FilterKind.PERSONNEL -> Personnel.order.forEach { p -> pool.count { it.personnel == p }.takeIf { it > 0 }?.let { add(ConceptTile(p.name, "${p.code} · ${p.label}", "$it plays")) } }
            }
        }
        FitBody("offense filter", fit) {
            ConceptGrid(tiles, compact = tiles.size > 9) { k ->
                filter = when (openKind) {
                    FilterKind.CONCEPT -> filter.copy(concept = OffConcept.entries.firstOrNull { it.name == k })
                    FilterKind.FORMATION -> filter.copy(formation = Formation.entries.firstOrNull { it.name == k })
                    FilterKind.PERSONNEL -> filter.copy(personnel = Personnel.entries.firstOrNull { it.name == k })
                }
                open = null; index = 0; page = 0
            }
        }
        return
    }

    val sel = index.coerceIn(0, plays.size - 1)
    PlayGrid(
        plays, sel, onSelect = { index = it }, page = page, onPage = { page = it },
        idOf = { it.id }, title = { (if (it.isCustom) "★ " else "") + it.name },
        sub = { p ->
            when {
                base.personnel != null || filter.personnel != null -> "${p.formation.short} · ${p.concept.label}"
                base.formation != null || filter.formation != null -> "${p.personnel.code} · ${p.concept.label}"
                else -> "${p.formation.short} · ${p.personnel.code}"
            }
        },
        fit = fit, modifier = if (fit) Modifier.weight(1f, fill = false) else Modifier,
    ) { play, m -> PlayArtCanvas(remember(play, flipped) { PlayArt.offense(play, flipped) }, true, m, ghost) }
    // In colorblind mode the key stays on screen, since the colors differ from the usual playbook ones.
    if (A11y.colorblind) ArtLegend(true)
    val play = plays[sel]
    val vs = answer?.let { a -> " · They'll likely answer in ${a(play.personnel, tempo).label.lowercase()}." } ?: ""
    CallFooter(
        "CALL", play.name, "${play.formation.label}, ${play.personnel.code} personnel${if (flipped) " (flipped)" else ""}$vs · ${play.blurb}",
        flipped = flipped, onFlip = { flipped = !flipped },
        pinned = isPinned(play.id), onPin = if (onPin != null && !play.isCustom) ({ onPin(play.id) }) else null,
    ) { onCall(play, flipped, tempo) }
}

/** A filter button beside the back button: its name over what it is set to, gold while its choices are open. */
@Composable
private fun FilterChip(label: String, value: String?, open: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val set = value != null
    Column(
        modifier.heightIn(min = 42.dp).clip(CardShape).background(if (open) Pc.Gold else if (set) Pc.CardHi else Pc.Card)
            .border(1.dp, if (set) Pc.Gold else Pc.CardHi, CardShape).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(label.uppercase(), style = PcType.small.copy(fontSize = 10.sp, color = if (open) Pc.NavyDark else Pc.Text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            "${value ?: "Any"} ▾", style = PcType.label.copy(fontSize = 13.sp, color = if (open) Pc.NavyDark else if (set) Pc.Gold else Pc.Text),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** "◀  Page 2 of 4 · 31 plays  ▶": turns the page of play cards. */
@Composable
private fun PageRow(page: Int, pages: Int, total: Int, onPage: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().height(36.dp).padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        PageArrow("◀", page > 0) { onPage(page - 1) }
        Text(
            "Page ${page + 1} of $pages · $total plays", style = PcType.small.copy(fontSize = 11.sp),
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        PageArrow("▶", page < pages - 1) { onPage(page + 1) }
    }
}

@Composable
private fun PageArrow(icon: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.widthIn(min = 72.dp).fillMaxHeight().clip(CardShape).background(if (enabled) Pc.CardHi else Pc.Card)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) { Text(icon, style = PcType.label.copy(fontSize = 14.sp, color = if (enabled) Pc.Gold else Pc.Muted)) }
}

/**
 * Defense call, the same two steps as offense: tap a call type (base zone, blitz, ★ My plays...) or a personnel
 * package (base, nickel, dime...), then see its defenses at once with their coverage art, tap one and CALL.
 * By call type, your staff subs in the package that matches the offense; by personnel, you pick it.
 */
@Composable
fun DefensePicker(
    goalLine: Boolean,
    custom: List<DefPlay> = emptyList(),
    isPinned: (String) -> Boolean = { false },
    onPin: ((String) -> Unit)? = null,
    /** Opens straight on one call type's defenses (screenshots and tests); null starts on the call-type buttons. */
    startCategory: String? = null,
    byPersonnel: Boolean = false,
    onByPersonnel: (Boolean) -> Unit = {},
    /** The package your staff would send against the offense on the field. */
    match: DefPackage? = null,
    /** No-huddle with the same players: there's no time to sub, so only this package is possible. */
    locked: DefPackage? = null,
    /** Fit the picker into the height it is given, like the offense picker on the game screen. */
    fitHeight: Boolean = false,
    modifier: Modifier = Modifier,
    /** The call, and the package you picked (null = let the staff match the offense). */
    onCall: (DefPlay, DefPackage?) -> Unit,
) {
    // One Column around every row, like the offense picker, so it never stacks its rows on top of each other.
    Column(modifier.fillMaxWidth()) {
        DefensePickerRows(goalLine, custom, isPinned, onPin, startCategory, byPersonnel, onByPersonnel, match, locked, fitHeight, onCall)
    }
}

@Composable
private fun ColumnScope.DefensePickerRows(
    goalLine: Boolean,
    custom: List<DefPlay>,
    isPinned: (String) -> Boolean,
    onPin: ((String) -> Unit)?,
    startCategory: String?,
    byPersonnel: Boolean,
    onByPersonnel: (Boolean) -> Unit,
    match: DefPackage?,
    locked: DefPackage?,
    fit: Boolean,
    onCall: (DefPlay, DefPackage?) -> Unit,
) {
    var cat by remember { mutableStateOf(startCategory) }
    var callFilter by remember { mutableStateOf<DefCall?>(null) }
    var index by remember { mutableIntStateOf(0) }
    val ghost = remember { PlayArt.offense(Playbook.off("inside_zone"), false) }
    fun allowed(d: DefPlay) = goalLine || d.category != DefCall.GOAL_LINE || d.id.startsWith("cd_")
    fun inCat(key: String): List<DefPlay> {
        if (key == "mine") return custom
        if (key.startsWith(PKG)) {
            val pkg = DefPackage.entries.firstOrNull { it.name == key.removePrefix(PKG) } ?: return Playbook.defense
            return (custom + Playbook.defense).filter { allowed(it) && DefPackage.fits(pkg, it) }.ifEmpty { Playbook.defense.filter { DefPackage.fits(pkg, it) } }
        }
        val dc = DefCall.entries.firstOrNull { it.name == key }
        return (custom + Playbook.defense).filter { (dc == null || it.category == dc) && allowed(it) }
            .ifEmpty { Playbook.defense }
    }
    if (locked != null) {
        Text(
            "No-huddle: no time to sub. You stay in ${locked.label.lowercase()}.",
            style = PcType.small.copy(fontSize = 12.sp, color = Pc.Gold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
        )
    }

    val c = cat
    if (c == null || (c == "mine" && custom.isEmpty())) {
        GroupToggle(byPersonnel, onByPersonnel)
        val tiles = buildList {
            if (custom.isNotEmpty() && !byPersonnel) add(ConceptTile("mine", "★ My plays", "${custom.size} drawn by you"))
            if (byPersonnel) {
                DefPackage.entries.filter { locked == null || it == locked }.forEach { pkg ->
                    val n = inCat(PKG + pkg.name).size
                    val staff = if (pkg == match) " · staff pick" else ""
                    add(ConceptTile(PKG + pkg.name, pkg.label, "${pkg.dbs} DBs · $n ${if (n == 1) "call" else "calls"}$staff"))
                }
            } else {
                DefCall.entries.filter { it != DefCall.GOAL_LINE || goalLine }.forEach { dc ->
                    val n = inCat(dc.name).size
                    add(ConceptTile(dc.name, dc.label, "${dc.rushers} rush · $n ${if (n == 1) "call" else "calls"}"))
                }
            }
        }
        FitBody("defense concepts", fit) {
            ConceptGrid(tiles) { cat = it; callFilter = null; index = 0 }
        }
        return
    }

    val pkg = if (c.startsWith(PKG)) DefPackage.entries.firstOrNull { it.name == c.removePrefix(PKG) } else null
    val inGroup = remember(c, goalLine, custom) { inCat(c) }
    val plays = remember(inGroup, callFilter) { inGroup.filter { callFilter == null || it.category == callFilter }.ifEmpty { inGroup } }
    val title = when {
        pkg != null -> pkg.label
        c == "mine" -> "★ My plays"
        else -> DefCall.entries.firstOrNull { it.name == c }?.label ?: "Defenses"
    }
    val calls = if (pkg != null) inGroup.map { it.category }.distinct() else emptyList()
    val tabs: (@Composable (Modifier) -> Unit)? = if (calls.size > 1) {
        { m -> TabRow(listOf<Pair<DefCall?, String>>(null to "Every call") + calls.map { it to it.label }, callFilter, m) { callFilter = it; index = 0 } }
    } else null
    PickerHeader(title, plays.size, noun = "call", onBack = { cat = null; callFilter = null; index = 0 }, tabs = tabs)
    val sel = index.coerceIn(0, plays.size - 1)
    PlayGrid(
        plays, sel, onSelect = { index = it },
        idOf = { it.id }, title = { (if (it.id.startsWith("cd_")) "★ " else "") + it.name },
        sub = { "${it.rushers.size} rush · ${if (it.man) "man" else "zone"}" },
        fit = fit, modifier = if (fit) Modifier.weight(1f, fill = false) else Modifier,
    ) { play, m -> PlayArtCanvas(remember(play) { PlayArt.defense(play) }, false, m, ghost) }
    if (A11y.colorblind) ArtLegend(false)
    val play = plays[sel]
    // A package picked here wins; otherwise a drawn defense's own package, otherwise the staff matches the offense.
    val sendPkg = locked ?: pkg
    val who = (sendPkg ?: play.pkg ?: match)?.let { " · In ${it.label.lowercase()}." } ?: ""
    CallFooter(
        "CALL", play.name, play.blurb + who,
        pinned = isPinned(play.id), onPin = if (onPin != null && !play.id.startsWith("cd_")) ({ onPin(play.id) }) else null,
    ) { onCall(play, if (locked != null) null else pkg) }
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
