package com.pocketcoach.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.FilmGrades
import com.pocketcoach.engine.season.WeekPlanner
import com.pocketcoach.engine.sim.FilmGrader
import com.pocketcoach.engine.sim.GameSim

/** Colour for a 0-100 film grade: green for good and up, plain for average, amber below, red for a poor game. */
fun gradeColor(g: Int?): Color = when {
    g == null -> Fo.Faint
    g >= 80 -> Fo.Good
    g >= 70 -> Fo.Good.copy(alpha = 0.8f)
    g >= 60 -> Fo.Text
    g >= 50 -> Fo.Gold
    else -> Fo.Bad
}

/** A film grade as a number in its colour, or a dash when he didn't play enough to grade. */
@Composable
fun GradeText(g: Int?, modifier: Modifier = Modifier, size: Int = 15) {
    Text(g?.toString() ?: "–", style = FoType.data.copy(fontSize = size.sp, color = gradeColor(g)), modifier = modifier, textAlign = TextAlign.End)
}

private fun trendText(t: Int?): Pair<String, Color> = when {
    t == null -> "" to Fo.Faint
    t >= 4 -> "▲$t" to Fo.Good
    t <= -4 -> "▼${-t}" to Fo.Bad
    else -> "▬" to Fo.Muted
}

/** The film room: every player's grade from the last game and the season, what it says about the depth chart. */
@Composable
fun FilmRoomScreen(vm: AppViewModel, back: Screen) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val last = FilmGrades.lastGame(c)
    val positions = Position.entries.filter { WeekPlanner.controlsPosition(c.role, it) }
    var pos by rememberSaveable { mutableStateOf(positions.first()) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            "Film grades", onBack = { vm.go(back) }, subtitle = last?.let { "Week ${it.week}: ${it.label}" } ?: "No games on film yet",
            right = if (back == Screen.DepthChart) null else ({ SmallButton("Depth chart") { vm.go(Screen.DepthChart) } }),
        )
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (last == null) {
                Text(
                    "After every game the staff grade each player's film, snap by snap, from 0 to 100. Play a game and the grades show up here.",
                    style = FoType.body, modifier = Modifier.padding(16.dp),
                )
                GradeScale()
                return@Column
            }
            val notes = FilmGrades.depthNotes(c)
            Panel("What the film says", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), highlight = notes.isNotEmpty()) {
                if (notes.isEmpty()) {
                    Text("No depth chart changes jump off the tape. Your starters are holding their spots.", style = FoType.small, modifier = Modifier.padding(12.dp))
                } else notes.forEachIndexed { i, n ->
                    if (i > 0) Hairline(Fo.LineSoft)
                    Text(n, style = FoType.small.copy(color = Fo.Text), modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                }
            }
            val (best, worst) = FilmGrades.standouts(c)
            if (best.isNotEmpty()) {
                Panel("Last game", Modifier.padding(horizontal = 16.dp)) {
                    Text("BEST", style = FoType.label.copy(fontSize = 10.sp), modifier = Modifier.padding(start = 12.dp, top = 8.dp))
                    best.forEach { (p, g) -> StandoutRow(p, g) { vm.go(Screen.PlayerDetail(p.id, Screen.FilmRoom(back))) } }
                    Hairline(Fo.LineSoft)
                    Text("NEEDS WORK", style = FoType.label.copy(fontSize = 10.sp), modifier = Modifier.padding(start = 12.dp, top = 8.dp))
                    worst.forEach { (p, g) -> StandoutRow(p, g) { vm.go(Screen.PlayerDetail(p.id, Screen.FilmRoom(back))) } }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                positions.forEach { p -> MiniChip(p.label, pos == p, Modifier) { pos = p } }
            }
            TableHeader("Player" to 3f, "Last" to 0.8f, "Season" to 0.9f, "Trend" to 0.8f, end = setOf(1, 2, 3))
            val list = WeekPlanner.ordered(c, pos)
            val starters = com.pocketcoach.engine.data.RosterGen.startersAt(pos)
            list.forEachIndexed { i, p ->
                if (i == starters) {
                    Text("BACKUPS", style = FoType.label, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp))
                    Hairline()
                }
                val s = FilmGrades.summary(c, p.id)
                Row(
                    Modifier.fillMaxWidth().clickable { vm.go(Screen.PlayerDetail(p.id, Screen.FilmRoom(back))) }.heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(3f)) {
                        Text(p.name, style = FoType.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (s == null) "Not graded yet · Ovr ${p.overall}" else "Ovr ${p.overall} · ${s.games} game${if (s.games == 1) "" else "s"}, ${s.snaps} snaps",
                            style = FoType.small,
                        )
                    }
                    GradeText(s?.last, Modifier.weight(0.8f))
                    GradeText(s?.season, Modifier.weight(0.9f), size = 17)
                    val (tt, tc) = trendText(s?.trend)
                    Text(tt, style = FoType.small.copy(color = tc), modifier = Modifier.weight(0.8f), textAlign = TextAlign.End)
                }
                Hairline(Fo.LineSoft)
            }
            GradeScale()
        }
    }
}

@Composable
private fun StandoutRow(p: Player, g: Int, onClick: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).heightIn(min = 44.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(p.position.label, style = FoType.label.copy(fontSize = 12.sp), modifier = Modifier.width(36.dp))
        Text(p.name, style = FoType.body, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(FilmGrader.label(g), style = FoType.small.copy(color = Fo.Text2), modifier = Modifier.padding(end = 10.dp))
        GradeText(g)
    }
}

@Composable
private fun GradeScale() {
    Text(
        "How grades work: the staff grade every snap from the film. 90+ elite, 80s very good, 70s good, 60s average, 50s below average, under 50 a rough day. " +
            "The season grade counts games by snaps played. A backup needs two graded games before the staff compare him with a starter.",
        style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(16.dp),
    )
}

/** A player's film grades game by game, for his player page. */
@Composable
fun PlayerFilmPanel(c: Career, p: Player) {
    val h = FilmGrades.history(c, p.id)
    if (h.isEmpty()) return
    val s = FilmGrades.summary(c, p.id) ?: return
    val (tt, tc) = trendText(s.trend)
    Panel("Film grades", trailing = "Season ${s.season} · ${FilmGrader.label(s.season)}", trailingColor = gradeColor(s.season)) {
        if (tt.isNotEmpty()) {
            Text("Trend over the last two games: $tt", style = FoType.small.copy(color = tc), modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            Hairline(Fo.LineSoft)
        }
        h.reversed().forEachIndexed { i, (g, grade) ->
            if (i > 0) Hairline(Fo.LineSoft)
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Week ${g.week} · ${g.label}", style = FoType.small.copy(color = Fo.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${g.snaps[p.id] ?: 0} snaps", style = FoType.small.copy(fontSize = 11.sp))
                }
                // A small bar so a run of games reads at a glance.
                Box(Modifier.width(60.dp).padding(end = 10.dp)) {
                    Box(Modifier.fillMaxWidth().heightIn(min = 6.dp, max = 6.dp).clip(PanelShape).background(Fo.LineSoft))
                    Box(Modifier.fillMaxWidth(grade / 100f).heightIn(min = 6.dp, max = 6.dp).clip(PanelShape).background(gradeColor(grade)))
                }
                GradeText(grade)
            }
        }
    }
}

/** On the final score screen of a career game: the staff's first look at the film. */
@Composable
fun PostGameFilmCard(sim: GameSim, c: Career) {
    val ours = c.roster.associateBy { it.id }
    val graded = sim.filmGrades().mapNotNull { (id, line) -> ours[id]?.takeIf { line.snaps >= 15 || it.position == Position.K || it.position == Position.P }?.let { it to line.grade } }
    if (graded.isEmpty()) return
    SectionLabel("Film grades")
    Panel("Top graded", trailing = "All grades: Team tab, Film grades") {
        graded.sortedByDescending { it.second }.take(3).forEach { (p, g) -> StandoutRow(p, g, null) }
        Hairline(Fo.LineSoft)
        Text("NEEDS WORK", style = FoType.label.copy(fontSize = 10.sp), modifier = Modifier.padding(start = 12.dp, top = 8.dp))
        graded.sortedBy { it.second }.take(2).forEach { (p, g) -> StandoutRow(p, g, null) }
    }
}
