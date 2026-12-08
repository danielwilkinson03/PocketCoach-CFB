package com.pocketcoach.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.HubTab
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CoachGrade
import com.pocketcoach.engine.season.GameGrades
import com.pocketcoach.engine.season.GameReport
import com.pocketcoach.engine.season.KeyCallGrade

// Grade colors and words are the player film grades' own (gradeColor in FilmScreens.kt, FilmGrader.label).

private fun roleName(r: Role) = when (r) {
    Role.HC -> "Head coach"
    Role.OC -> "Offensive coordinator"
    Role.DC -> "Defensive coordinator"
}

/**
 * The report card for one game: your head coach and coordinators with the reasons behind each grade, the other
 * sideline's grades, then your key calls. [progress] = (graded, total) while key calls are still being graded.
 * [onReplay] watches a key call's snap again, where [canReplay] (only while the game is open).
 */
@Composable
fun ReportCard(c: Career, report: GameReport, progress: Pair<Int, Int>? = null, canReplay: (Int) -> Boolean = { false }, onReplay: (Int) -> Unit = {}) {
    SectionLabel("Report card")
    PcCard(Modifier.fillMaxWidth()) {
        val mine = report.coaches.filter { it.teamId == report.teamId }
        mine.forEachIndexed { i, g ->
            if (i > 0) { Gap(8.dp); Hairline(Fo.LineSoft); Gap(8.dp) }
            CoachGradeRow(g)
        }
        Gap(10.dp)
        Hairline()
        Gap(8.dp)
        val opp = c.info(report.opponentId)
        Text("${opp.school.uppercase()} SIDELINE", style = FoType.label)
        Gap(4.dp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            report.coaches.filter { it.teamId == report.opponentId }.forEach { g ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(g.role.label, style = FoType.small)
                    Text("${g.grade}", style = FoType.data.copy(color = gradeColor(g.grade)))
                }
            }
        }
        Gap(4.dp)
        Text("Grades are 0-100, like player film grades: 60s is an ordinary day, 80+ very good, 90+ elite.", style = FoType.small.copy(color = Fo.Muted))
    }
    SectionLabel("Key calls")
    if (progress != null) {
        PcCard(Modifier.fillMaxWidth()) {
            val (done, total) = progress
            Text("Grading the film${if (total > 0) ": $done of $total key calls" else "..."}", style = FoType.bodyStrong)
            Gap(6.dp)
            Meter(if (total > 0) done * 100 / total else 5, color = Fo.Gold)
            Gap(4.dp)
            Text("Each big call is replayed with every other choice to see how your win chance would have changed.", style = FoType.small.copy(color = Fo.Muted))
        }
    } else if (report.keyCalls.isEmpty() && report.keyCallCount > 0) {
        PcCard(Modifier.fillMaxWidth()) {
            Text("${report.keyCallCount} key calls were graded. Details are kept for the current season only.", style = FoType.small)
        }
    } else if (report.keyCalls.isEmpty()) {
        PcCard(Modifier.fillMaxWidth()) {
            Text("No key calls this game: no 4th down, big 3rd down, two-minute drive or two-point decision swung it.", style = FoType.small)
        }
    } else {
        report.keyCalls.forEach { k -> KeyCallRow(k, canReplay(k.playIndex), onReplay) }
        Text("Win chance = how often your team won when the rest of the game was simulated from that snap.", style = FoType.small.copy(color = Fo.Muted))
    }
}

@Composable
private fun CoachGradeRow(g: CoachGrade) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(roleName(g.role).uppercase(), style = FoType.label.copy(color = if (g.user) Fo.Gold else Fo.Muted))
            Text(g.name.ifEmpty { "Staff" }, style = FoType.bodyStrong)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("${g.grade}", style = FoType.score.copy(color = gradeColor(g.grade)))
            Text(GameGrades.word(g.grade), style = FoType.small)
        }
    }
    g.notes.forEach { Text("• $it", style = FoType.small) }
}

@Composable
private fun KeyCallRow(k: KeyCallGrade, canWatch: Boolean, onReplay: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(PanelShape).background(Fo.Card)
            .let { if (canWatch) it.clickable { onReplay(k.playIndex) } else it }
            .heightIn(min = 56.dp).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("${k.situation} · ${k.role.label}${if (k.byUser) " (you)" else ""}", style = FoType.small, maxLines = 1)
            Text(k.call, style = FoType.bodyStrong, maxLines = 1)
            Text(
                "${k.winPct}% win chance" + if (k.best != k.call) ". Best: ${k.best} (${k.bestPct}%)" else ". As good as any choice.",
                style = FoType.small.copy(color = Fo.Text2), maxLines = 2,
            )
        }
        Column(Modifier.width(78.dp), horizontalAlignment = Alignment.End) {
            Text("${k.grade}", style = FoType.title.copy(color = gradeColor(k.grade)))
            Text(k.verdict, style = FoType.small.copy(color = gradeColor(k.grade)), textAlign = TextAlign.End)
            if (canWatch) Text("▶ watch", style = FoType.small.copy(color = Fo.Accent))
        }
    }
}

/** Every graded game this season and last, with season averages for your staff. Tap a game for its report card. */
@Composable
fun GradesScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    var open by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Coaching grades", onBack = { vm.go(Screen.Hub(HubTab.CAREER)) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            val games = c.grades.games
            if (games.isEmpty()) {
                PcCard(Modifier.fillMaxWidth()) {
                    Text("No graded games yet. After every game, you, your head coach and both coordinators get a 0-100 grade, and your biggest calls are graded too.", style = FoType.body)
                }
            } else {
                SeasonAverages(c)
                SectionLabel("Games")
                games.forEachIndexed { i, r ->
                    val opp = c.info(r.opponentId)
                    PcCard(Modifier.fillMaxWidth().padding(vertical = 3.dp), highlight = i == open, onClick = { open = if (open == i) -1 else i }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${r.season} week ${r.week}: ${if (r.won) "W" else "L"} ${r.pointsFor}-${r.pointsAgainst} ${if (r.home) "vs" else "at"} ${opp.abbr}", style = FoType.bodyStrong)
                                Text("${r.keyCallCount} key calls graded", style = FoType.small.copy(color = Fo.Muted))
                            }
                            listOf(Role.HC, Role.OC, Role.DC).forEach { role ->
                                val g = r.grade(r.teamId, role)
                                Column(Modifier.width(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(role.label, style = FoType.label)
                                    Text(g?.grade?.toString() ?: "-", style = FoType.data.copy(color = g?.let { gradeColor(it.grade) } ?: Fo.Muted))
                                }
                            }
                        }
                    }
                    if (i == open) ReportCard(c, r)
                }
            }
            Gap(24.dp)
        }
    }
}

@Composable
private fun SeasonAverages(c: Career) {
    val season = c.grades.games.first().season
    SectionLabel("$season season averages")
    PcCard(Modifier.fillMaxWidth()) {
        val games = c.grades.season(season)
        listOf(Role.HC, Role.OC, Role.DC).forEach { role ->
            val avg = c.grades.average(season, c.userTeamId, role) ?: return@forEach
            val name = games.firstNotNullOfOrNull { it.grade(c.userTeamId, role) }?.name.orEmpty()
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(roleName(role), style = FoType.bodyStrong)
                    if (name.isNotEmpty()) Text(name, style = FoType.small)
                }
                Text("$avg ${GameGrades.word(avg)}", style = FoType.title.copy(color = gradeColor(avg)))
            }
        }
        val calls = games.flatMap { it.keyCalls }
        if (calls.isNotEmpty()) {
            Gap(6.dp)
            Text("Key calls: ${calls.size} graded, average ${calls.map { it.grade }.average().toInt()}. " +
                "${calls.count { it.verdict == "Great call" }} great, ${calls.count { it.verdict == "Costly call" }} costly.", style = FoType.small)
        }
    }
}

/** The Career tab's entry to the grades screen. */
@Composable
fun GradesEntry(vm: AppViewModel, c: Career) {
    SectionLabel("Coaching grades")
    PcCard(Modifier.fillMaxWidth(), onClick = { vm.go(Screen.Grades) }) {
        val last = c.grades.games.firstOrNull()
        if (last == null) {
            Text("Report cards after every game", style = FoType.bodyStrong)
        } else {
            val mine = last.grade(last.teamId, c.role)
            Text("Last game: ${c.role.label} ${mine?.grade ?: "-"}${mine?.let { " (" + GameGrades.word(it.grade) + ")" } ?: ""}", style = FoType.bodyStrong)
            c.grades.average(last.season, c.userTeamId, c.role)?.let { KeyValue("${last.season} average", "$it") }
        }
        Text("Grades for you, your head coach and coordinators, plus your key calls.", style = FoType.small.copy(color = Fo.Muted))
    }
}
