package com.pocketcoach.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.engine.model.TeamInfo

/*
 * Building blocks for the "Front Office" screens (docs/design/look-and-feel.md): a top bar with the
 * screen's one main action, text sub-tabs, hairline panels and tables, and the analysis pieces
 * (edge bars, comparison grids, trend lines) used when you dig into a decision.
 */

/** Thin line icons, drawn from 24x24 SVG path data. */
object LineIcons {
    const val Home = "M3 11l9-7 9 7v9a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z"
    const val Squad = "M9 4.5a3.5 3.5 0 1 1 0 7a3.5 3.5 0 1 1 0-7M2 20c0-3.9 3.1-7 7-7s7 3.1 7 7M16 4.5a3.5 3.5 0 0 1 0 7M22 20c0-3-1.8-5.5-4.5-6.5"
    const val Recruit = "M11 4a7 7 0 1 1 0 14a7 7 0 1 1 0-14M21 21l-5-5"
    const val League = "M4 20V10M10 20V4M16 20v-7M22 20H2"
    const val Career = "M3 7h18v13H3zM9 7V4h6v3M3 13h18"
    const val Back = "M15 6l-6 6 6 6"
    const val Chevron = "M9 6l6 6-6 6"
}

@Composable
fun LineIcon(path: String, color: Color, size: Dp = 20.dp, stroke: Float = 1.6f, contentDescription: String? = null) {
    val vector = remember(path, color, stroke) {
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = PathParser().parsePathString(path).toNodes(),
                stroke = SolidColor(color), strokeLineWidth = stroke,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            ).build()
    }
    Image(rememberVectorPainter(vector), contentDescription = contentDescription, modifier = Modifier.size(size))
}

/** Top bar: team logo (or back arrow), title and subtitle, and the screen's main action on the right. */
@Composable
fun FoTopBar(
    title: String,
    subtitle: String? = null,
    team: TeamInfo? = null,
    onBack: (() -> Unit)? = null,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    right: @Composable (RowScope.() -> Unit)? = null,
) {
    val onBar = Color.White
    Column {
        Row(
            Modifier.fillMaxWidth().background(Fo.Bar).heightIn(min = 60.dp).padding(start = if (onBack != null) 4.dp else 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                Box(Modifier.size(48.dp).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                    LineIcon(LineIcons.Back, onBar, 22.dp, 1.8f, contentDescription = "Back")
                }
            } else if (team != null) {
                TeamBadge(team, 30.dp)
                HGap(10.dp)
            }
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(title, style = FoType.title.copy(color = onBar), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, style = FoType.small.copy(color = OnBarSoft), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            CompositionLocalProvider(LocalOnBar provides true) { right?.invoke(this) }
            if (action != null && onAction != null) {
                Row(
                    Modifier.heightIn(min = 44.dp).clip(PanelShape).background(Fo.BarFillBrush).clickable(onClick = onAction).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(action, style = FoType.bodyStrong.copy(color = Fo.OnBarFill, fontWeight = FontWeight.SemiBold, fontSize = 13.sp))
                    HGap(4.dp)
                    LineIcon(LineIcons.Chevron, Fo.OnBarFill, 14.dp, 2.2f)
                }
            }
        }
        // The school's second color as a thin stripe under the bar.
        Box(Modifier.fillMaxWidth().height(3.dp).background(Fo.AccentBrush))
    }
}

/** Secondary text on the top bar: white at 80%, which reads on every bar color (bars carry white at 4.5:1). */
val OnBarSoft = Color.White.copy(alpha = 0.8f)

/** True inside the top bar, so buttons there draw borders that show on the school color. */
val LocalOnBar = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
fun Hairline(color: Color = Fo.Line) = Box(Modifier.fillMaxWidth().height(1.dp).background(color))

/** Text tabs with an accent underline, for switching views inside a section. */
@Composable
fun <T> SubTabs(items: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            items.forEach { (key, label) ->
                val on = key == selected
                Column(Modifier.clickable { onPick(key) }.heightIn(min = 44.dp), verticalArrangement = Arrangement.Bottom) {
                    Text(label, style = FoType.body.copy(color = if (on) Fo.Text else Fo.Text2, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal), modifier = Modifier.padding(top = 12.dp, bottom = 9.dp))
                    Box(Modifier.height(2.dp).fillMaxWidth().background(if (on) LocalAccent.current else Color.Transparent))
                }
            }
        }
        Hairline()
    }
}

/** A hairline panel with a small caps header and optional link on the right. Rows go straight inside. */
@Composable
fun Panel(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    onTrailing: (() -> Unit)? = null,
    trailingColor: Color = Color.Unspecified,
    highlight: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth().clip(PanelShape).background(Fo.Card).border(BorderStroke(1.dp, if (highlight) Fo.Gold else Fo.Line), PanelShape)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 38.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title.uppercase(), style = FoType.label, modifier = Modifier.weight(1f))
            if (trailing != null) {
                val col = if (trailingColor != Color.Unspecified) trailingColor else if (onTrailing != null) LocalAccent.current else Fo.Text2
                Text(
                    trailing, style = FoType.small.copy(color = col, fontWeight = FontWeight.Medium),
                    modifier = (if (onTrailing != null) Modifier.clickable(onClick = onTrailing) else Modifier).padding(vertical = 10.dp),
                )
            }
        }
        Hairline()
        content()
    }
}

/** A tappable row inside a panel: title, detail, status on the right, chevron. */
@Composable
fun PanelRow(
    title: String,
    detail: String? = null,
    status: String? = null,
    statusColor: Color = Fo.Text2,
    first: Boolean = false,
    leading: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    if (!first) Hairline(Fo.LineSoft)
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).heightIn(min = 50.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) { leading(); HGap(10.dp) }
        Column(Modifier.weight(1f)) {
            Text(title, style = FoType.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, style = FoType.small, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (status != null) { HGap(8.dp); Text(status, style = FoType.small.copy(color = statusColor, fontWeight = FontWeight.SemiBold)) }
        if (onClick != null) { HGap(6.dp); LineIcon(LineIcons.Chevron, Fo.Faint, 14.dp, 2f) }
    }
}

/** Column header row for a table: small caps, muted. Weights must match the rows below. */
@Composable
fun TableHeader(vararg cols: Pair<String, Float>, end: Set<Int> = emptySet(), hPad: Dp = 16.dp, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = hPad, vertical = 7.dp)) {
        cols.forEachIndexed { i, (label, w) ->
            Text(label.uppercase(), style = FoType.label.copy(fontSize = 10.sp), modifier = Modifier.weight(w), textAlign = if (i in end) TextAlign.End else TextAlign.Start, maxLines = 1)
        }
    }
    Hairline()
}

/** Star rating as small squares: steadier and easier to scan than star glyphs. */
@Composable
fun StarDots(stars: Int, max: Int = 5, size: Dp = 6.dp) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        repeat(max) { i -> Box(Modifier.size(size).background(if (i < stars) Fo.Gold else Fo.Line)) }
    }
}

/** A bottom navigation item: thin icon over a small label. */
@Composable
fun RowScope.NavItem(label: String, icon: String, selected: Boolean, onClick: () -> Unit) {
    val col = if (selected) Fo.Text else Fo.Muted
    Column(
        Modifier.weight(1f).heightIn(min = 52.dp).clickable(onClick = onClick).padding(top = 6.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        LineIcon(icon, col, 21.dp)
        Text(label, style = FoType.small.copy(fontSize = 11.sp, color = col, fontWeight = FontWeight.Medium), modifier = Modifier.padding(top = 3.dp), maxLines = 1)
        Box(Modifier.padding(top = 3.dp).width(16.dp).height(2.dp).background(if (selected) LocalAccent.current else Color.Transparent))
    }
}

// ---------- analysis pieces ----------

/**
 * One unit-vs-unit edge: a bar grows left in your color when you have the edge, right in theirs when they do.
 * [edge] is your rating minus theirs.
 */
@Composable
fun EdgeRow(label: String, edge: Int, flagged: Boolean = false) {
    val accent = LocalAccent.current
    val scale = 0.07f // 1 point = 7% of a half
    Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = FoType.small.copy(color = if (flagged) Fo.Gold else Fo.Text2), modifier = Modifier.width(118.dp), maxLines = 1)
        Row(Modifier.weight(1f).height(12.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterEnd) {
                if (edge > 0) Box(Modifier.fillMaxWidth((edge * scale).coerceIn(0.04f, 1f)).fillMaxHeight().background(accent))
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(Fo.Faint))
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                if (edge < 0) Box(Modifier.fillMaxWidth((-edge * scale).coerceIn(0.04f, 1f)).fillMaxHeight().background(Fo.Them))
            }
        }
        Text(
            when { edge > 0 -> "+$edge"; edge < 0 -> "−${-edge}"; else -> "0" },
            style = FoType.data.copy(fontSize = 12.sp, color = if (flagged) Fo.Gold else Fo.Text),
            modifier = Modifier.width(38.dp), textAlign = TextAlign.End,
        )
    }
    Hairline(Fo.LineSoft)
}

/** Two-team win probability: big number plus a split bar. */
@Composable
fun WinProbability(percent: Int, note: String?) {
    val accent = LocalAccent.current
    Column {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("$percent%", style = FoType.bigData.copy(color = accent), modifier = Modifier.weight(1f))
            if (note != null) Text(note, style = FoType.data.copy(fontSize = 11.sp, color = Fo.Text2), textAlign = TextAlign.End, modifier = Modifier.padding(bottom = 6.dp))
        }
        Row(Modifier.fillMaxWidth().height(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Box(Modifier.weight(percent.coerceIn(1, 99).toFloat()).fillMaxHeight().background(accent))
            Box(Modifier.weight((100 - percent).coerceIn(1, 99).toFloat()).fillMaxHeight().background(Fo.Them))
        }
    }
}

/**
 * Side-by-side comparison: a column per candidate, a row per skill, best value in each row lit.
 * [columns] are (name, sub line, overall). [rows] are (skill, values in column order); null = unknown.
 */
@Composable
fun CompareGrid(columns: List<Triple<String, String, Int?>>, rows: List<Pair<String, List<Int?>>>, picked: Int = 0) {
    val accent = LocalAccent.current
    val pickBg = Fo.CardHi
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) {
            Box(Modifier.width(96.dp))
            columns.forEachIndexed { i, (name, sub, ovr) ->
                Column(Modifier.weight(1f).background(if (i == picked) pickBg else Color.Transparent).padding(horizontal = 6.dp, vertical = 8.dp)) {
                    Text(name, style = FoType.bodyStrong.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(sub, style = FoType.data.copy(fontSize = 10.sp, color = Fo.Text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(ovr?.toString() ?: "?", style = FoType.data.copy(fontSize = 22.sp, color = if (i == picked) accent else Fo.Text))
                }
            }
        }
        Hairline()
        rows.forEach { (label, vals) ->
            val best = vals.filterNotNull().maxOrNull()
            Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = FoType.small, modifier = Modifier.width(96.dp).padding(start = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                vals.forEachIndexed { i, v ->
                    val top = v != null && v == best
                    Column(
                        Modifier.weight(1f).fillMaxHeight().background(if (i == picked) pickBg else Color.Transparent).padding(horizontal = 6.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(v?.toString() ?: "?", style = FoType.data.copy(fontSize = 12.sp, color = if (top) Fo.Text else Fo.Text2))
                        Box(Modifier.padding(top = 3.dp).fillMaxWidth().height(3.dp).background(Fo.Line)) {
                            if (v != null) Box(Modifier.fillMaxWidth(v / 100f).fillMaxHeight().background(if (top) accent else Fo.Faint))
                        }
                    }
                }
            }
            Hairline(Fo.LineSoft)
        }
    }
}

/** Line chart of weekly values (0..100): one line per series, latest point marked. */
@Composable
fun TrendChart(series: List<Pair<Color, List<Int>>>, modifier: Modifier = Modifier) {
    val grid = Fo.LineSoft
    Canvas(modifier.fillMaxWidth().height(110.dp)) {
        val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
        for (k in 1..3) {
            val y = size.height * k / 4f
            drawLine(grid, Offset(0f, y), Offset(size.width, y), 1f, pathEffect = dash)
        }
        drawLine(Fo.Line, Offset(0f, size.height), Offset(size.width, size.height), 1f)
        val n = series.maxOfOrNull { it.second.size } ?: 0
        if (n < 2) return@Canvas
        val step = size.width / (n - 1)
        series.forEach { (color, pts) ->
            if (pts.size < 2) return@forEach
            val path = Path()
            val start = n - pts.size
            pts.forEachIndexed { i, v ->
                val x = (start + i) * step
                val y = size.height * (1f - v.coerceIn(0, 100) / 100f)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            val last = pts.last()
            drawCircle(color, 3.5.dp.toPx(), Offset((n - 1) * step, size.height * (1f - last.coerceIn(0, 100) / 100f)))
        }
    }
}

/** A rating with a thin bar, for player and prospect pages. Null shows as unknown. */
@Composable
fun RatingRow(label: String, value: Int?, first: Boolean = false, note: String? = null) {
    if (!first) Hairline(Fo.LineSoft)
    Row(Modifier.fillMaxWidth().height(38.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = FoType.small.copy(fontSize = 13.sp, color = Fo.Text), modifier = Modifier.width(132.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(Modifier.weight(1f).height(4.dp).background(Fo.Line)) {
            if (value != null) Box(Modifier.fillMaxWidth(value.coerceIn(0, 100) / 100f).fillMaxHeight().background(if (value >= 85) LocalAccent.current else Fo.Faint))
        }
        Text(value?.toString() ?: "?", style = FoType.data.copy(color = if (value == null) Fo.Muted else Fo.Text), modifier = Modifier.width(40.dp), textAlign = TextAlign.End)
        if (note != null) Text(note, style = FoType.small, modifier = Modifier.padding(start = 8.dp))
    }
}
