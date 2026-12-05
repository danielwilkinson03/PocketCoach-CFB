package com.pocketcoach.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.exhibition.CallGrader
import com.pocketcoach.engine.exhibition.ExhibitionSave
import com.pocketcoach.engine.exhibition.Historic
import com.pocketcoach.engine.exhibition.HistoricGame
import com.pocketcoach.engine.model.DataPack

/** Days since 1970 on the phone's own calendar, so the daily moment changes at local midnight. */
fun todayEpochDay(): Long = java.time.LocalDate.now().toEpochDay()

/** Title-screen card for today's Historic Moment, with the daily streak. */
@Composable
fun DailyMomentCard(vm: AppViewModel) {
    val today = todayEpochDay()
    val g = Historic.daily(today) ?: return
    val save = vm.exSave
    val playedToday = save.dailyLastDay == today
    PcCard(Modifier.fillMaxWidth().padding(vertical = 4.dp), highlight = !playedToday, onClick = { vm.go(Screen.HistoricBrief(g.id, daily = true)) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("TODAY'S MOMENT", style = FoType.label.copy(color = Fo.Gold), modifier = Modifier.weight(1f))
            Text(if (save.dailyStreak > 0) "🔥 ${save.dailyStreak} day streak" else "Start a streak", style = FoType.small)
        }
        Text(g.title, style = FoType.bodyStrong)
        Text("${teamName(vm.pack, g.userId)} vs ${teamName(vm.pack, g.opponentId)} · ${g.dateText}", style = FoType.small)
        Text(
            if (playedToday) (if (save.dailyLastWon) "✓ Won today. Come back tomorrow for a new one." else "Lost today. Replay it for fun; the streak counts your first try.")
            else "One try counts for your streak. A new moment every day.",
            style = FoType.small.copy(color = if (playedToday && save.dailyLastWon) Fo.Good else Fo.Muted),
        )
    }
}

private fun teamName(pack: DataPack, id: String) = pack.teams.firstOrNull { it.id == id }?.school ?: id

@Composable
fun HistoricListScreen(vm: AppViewModel) {
    val save = vm.exSave
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Historic moments", onBack = { vm.go(Screen.Title) })
        LazyColumn(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Gap(6.dp)
                val won = Historic.games.count { (save.historicWins[it.id] ?: 0) > 0 }
                Text("Won $won of ${Historic.games.size}", style = FoType.bodyStrong.copy(color = Fo.Gold))
                Text(
                    "Real games, the real score, clock and spot, and the players who were on the field. Call it your way, then see what really happened.",
                    style = FoType.small,
                )
                GradeTally(save)
            }
            items(Historic.games, key = { it.id }) { g -> HistoricRow(vm.pack, g, save) { vm.go(Screen.HistoricBrief(g.id)) } }
            item { Gap(12.dp) }
        }
    }
}

@Composable
private fun GradeTally(save: ExhibitionSave) {
    val total = save.gradeCounts.values.sum()
    if (total == 0) return
    Gap(4.dp)
    Text(
        "Your calls so far: " + CallGrader.Grade.entries.joinToString(" · ") { "${save.gradeCounts[it.name] ?: 0} ${it.label.substringBefore(' ').lowercase()}" },
        style = FoType.small.copy(color = Fo.Text2),
    )
}

@Composable
internal fun HistoricRow(pack: DataPack, g: HistoricGame, save: ExhibitionSave, onClick: () -> Unit) {
    val wins = save.historicWins[g.id] ?: 0
    val tries = save.historicTries[g.id] ?: 0
    val me = pack.teams.firstOrNull { it.id == g.userId }
    PcCard(Modifier.fillMaxWidth(), highlight = wins > 0, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (me != null) { TeamBadge(me, 36.dp); HGap(8.dp) }
            Column(Modifier.weight(1f)) {
                Text(g.title, style = FoType.bodyStrong)
                Text("${g.season} ${teamName(pack, g.userId)} vs ${teamName(pack, g.opponentId)} · ${g.dateText}", style = FoType.small)
            }
        }
        Text(Historic.situationText(g, pack), style = FoType.small.copy(color = Fo.Text2))
        Text(
            if (wins > 0) "✓ Won $wins of $tries tries" else if (tries > 0) "Not won yet · $tries tries" else "Not tried yet",
            style = FoType.small.copy(color = if (wins > 0) Fo.Good else Fo.Muted),
        )
    }
}

@Composable
fun HistoricBriefScreen(vm: AppViewModel, id: String, daily: Boolean) {
    val g = Historic.game(id) ?: return
    val pack = vm.pack
    val me = pack.teams.firstOrNull { it.id == g.userId }
    val opp = pack.teams.firstOrNull { it.id == g.opponentId }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(if (daily) "Today's moment" else "Historic moment", onBack = { vm.go(if (daily) Screen.Title else Screen.HistoricList) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            Gap(8.dp)
            HistoricBriefCard(pack, g)
            SectionLabel("You coach")
            if (me != null && opp != null) {
                PcCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TeamBadge(me)
                        HGap()
                        Column(Modifier.weight(1f)) {
                            Text("${g.season} ${me.school}", style = FoType.bodyStrong)
                            Text("OVR ${g.ratings[me.id] ?: me.overall} · vs ${g.season} ${opp.school} (OVR ${g.ratings[opp.id] ?: opp.overall})", style = FoType.small)
                        }
                    }
                }
            }
            SectionLabel("On the field")
            PcCard(Modifier.fillMaxWidth()) {
                for (tid in listOf(g.userId, g.opponentId)) {
                    val names = g.players[tid].orEmpty().filter { it.pos in setOf("QB", "RB", "WR", "TE") || it.star > 0 }.take(6)
                    Text(teamName(pack, tid), style = FoType.label)
                    Text(names.joinToString(", ") { "${it.f} ${it.l} (${it.pos})" }, style = FoType.small)
                    Gap(6.dp)
                }
                Text("Linemen and others the box score doesn't list are filled in around them.", style = FoType.small.copy(color = Fo.Muted))
            }
            SectionLabel("How it works")
            Text(
                "You call every snap as head coach. In the last six minutes each call is graded by how much win chance it kept, " +
                    "from Great to Costly, before you see how it turned out. After the final whistle you'll see what really happened.",
                style = FoType.small,
            )
            Gap(12.dp)
        }
        Box(Modifier.padding(14.dp)) {
            BigButton(if (daily) "Play today's moment" else "Take the field", Modifier.fillMaxWidth(), gold = true) {
                vm.startHistoric(g.id, daily = if (daily) todayEpochDay() else -1)
            }
        }
    }
}

@Composable
internal fun HistoricBriefCard(pack: DataPack, g: HistoricGame) {
    PcCard(Modifier.fillMaxWidth(), highlight = true) {
        Text(g.title.uppercase(), style = FoType.title.copy(color = Fo.Gold))
        Text("${g.dateText}${if (g.venue.isNotBlank()) " · ${g.venue}" else ""}", style = FoType.small)
        Gap(6.dp)
        Text(g.blurb, style = FoType.body)
        Gap(6.dp)
        Text(Historic.situationText(g, pack), style = FoType.bodyStrong)
        val s = g.start
        if (!s.overtime) {
            val usTo = if (g.userId == g.homeId) s.homeTimeouts else s.awayTimeouts
            val themTo = if (g.userId == g.homeId) s.awayTimeouts else s.homeTimeouts
            Text("Timeouts: you $usTo, them $themTo", style = FoType.small)
        }
    }
}

/** Post-game: what really happened from the same moment, and how your calls graded. */
@Composable
fun RealOutcomeCard(pack: DataPack, g: HistoricGame, userWon: Boolean, grades: List<CallGrader.Result>) {
    SectionLabel("What really happened")
    PcCard(Modifier.fillMaxWidth(), highlight = true) {
        val home = teamName(pack, g.homeId); val away = teamName(pack, g.awayId)
        Text("Final: $away ${g.real.finalAway}, $home ${g.real.finalHome}", style = FoType.bodyStrong)
        Text(
            when {
                userWon && g.userWonForReal -> "You won it like they did."
                userWon -> "You changed history: they lost this one for real."
                g.userWonForReal -> "They pulled it off for real. Try again?"
                else -> "History repeats: they lost this one for real too."
            },
            style = FoType.small.copy(color = if (userWon) Fo.Good else Fo.Text2),
        )
        Gap(6.dp)
        g.real.plays.forEach { p ->
            Row(Modifier.padding(vertical = 2.dp)) {
                Text(if (p.period >= 5) "OT" else p.clock, style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.width(44.dp))
                Text(p.text, style = FoType.small)
            }
        }
    }
    GradesCard(grades)
}

@Composable
fun GradesCard(grades: List<CallGrader.Result>) {
    if (grades.isEmpty()) return
    SectionLabel("Your calls")
    PcCard(Modifier.fillMaxWidth()) {
        Text(CallGrader.Grade.entries.joinToString(" · ") { gr -> "${grades.count { it.grade == gr }} ${gr.label.substringBefore(' ').lowercase()}" }, style = FoType.bodyStrong)
        Gap(4.dp)
        grades.forEach { r -> Text("• ${r.text}", style = FoType.small.copy(color = gradeColor(r.grade))) }
    }
}

fun gradeColor(g: CallGrader.Grade): Color = when (g) {
    CallGrader.Grade.GREAT -> Fo.Good
    CallGrader.Grade.GOOD -> Fo.Gold
    CallGrader.Grade.RISKY -> Color(0xFFFF9F43)
    CallGrader.Grade.COSTLY -> Fo.Bad
}
