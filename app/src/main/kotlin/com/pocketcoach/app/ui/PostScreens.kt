package com.pocketcoach.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.TeamSide

@Composable
fun PostGameScreen(vm: AppViewModel) {
    val sim = vm.game ?: return
    val home = sim.setup.home.info
    val away = sim.setup.away.info
    val userWon = sim.score(sim.userSide) > sim.score(sim.userSide.other())
    val scenario = com.pocketcoach.engine.exhibition.Exhibition.scenario(vm.exhibition?.scenarioId)
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().background(Pc.NavyDark).padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("FINAL${if (sim.overtime > 0) " / ${if (sim.overtime > 1) "${sim.overtime}OT" else "OT"}" else ""}", style = PcType.label)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TeamBadge(away, 44.dp)
                Text("  ${sim.awayScore} - ${sim.homeScore}  ", style = PcType.headline)
                TeamBadge(home, 44.dp)
            }
            Text(if (userWon) "WIN" else "LOSS", style = PcType.title.copy(color = if (userWon) Pc.Good else Pc.Bad))
            val hg = com.pocketcoach.engine.exhibition.Historic.game(vm.exhibition?.historicId)
            if (hg != null) Text(hg.title.uppercase(), style = PcType.label.copy(color = Pc.Gold))
            if (scenario != null) {
                Text(
                    "${scenario.title.uppercase()}: ${if (userWon) "CHALLENGE BEATEN" else "CHALLENGE FAILED"}",
                    style = PcType.label.copy(color = if (userWon) Pc.Gold else Pc.Text2),
                )
            }
            if (vm.exhibition == null) vm.career?.let { c ->
                val s = com.pocketcoach.engine.season.Rivalries.series(c, home.id, away.id)
                if (s != null && s.trophy.isNotEmpty()) {
                    val opp = if (home.id == c.userTeamId) away else home
                    Text(
                        if (userWon) "🏆 The ${s.trophy} belongs to ${c.userTeam.school}" else "🏆 The ${s.trophy} goes to ${opp.school}",
                        style = PcType.bodyStrong.copy(color = Pc.Gold),
                    )
                }
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            SectionLabel("Team stats")
            PcCard(Modifier.fillMaxWidth()) {
                Row { Text("", Modifier.weight(1f)); Text(away.abbr, style = PcType.label, modifier = Modifier.width(60.dp), textAlign = TextAlign.End); Text(home.abbr, style = PcType.label, modifier = Modifier.width(60.dp), textAlign = TextAlign.End) }
                StatRow("Total yards", sim.awayStats.totalYds, sim.homeStats.totalYds)
                StatRow("Passing", sim.awayStats.passYds, sim.homeStats.passYds)
                StatRow("Rushing", sim.awayStats.rushYds, sim.homeStats.rushYds)
                StatRow("First downs", sim.awayStats.firstDowns, sim.homeStats.firstDowns)
                StatRow("Turnovers", sim.awayStats.turnovers, sim.homeStats.turnovers)
                StatRow("Sacks", sim.awayStats.sacks, sim.homeStats.sacks)
                StatRow("Plays", sim.awayStats.plays, sim.homeStats.plays)
            }
            SectionLabel("Leaders")
            PcCard(Modifier.fillMaxWidth()) {
                for (side in listOf(TeamSide.AWAY, TeamSide.HOME)) {
                    val ids = sim.team(side).players.map { it.id }.toSet()
                    val lines = sim.playerStats.filterKeys { it in ids }
                    val passer = lines.maxByOrNull { it.value.passAtt }
                    val rusher = lines.maxByOrNull { it.value.rushYds }
                    val receiver = lines.maxByOrNull { it.value.recYds }
                    Text(sim.team(side).info.school, style = PcType.bodyStrong)
                    passer?.takeIf { it.value.passAtt > 0 }?.let { (id, s) -> Text("Passing: ${sim.nameOf(id)} ${s.passComp}/${s.passAtt}, ${s.passYds} yds, ${s.passTd} TD, ${s.ints} INT", style = PcType.small) }
                    rusher?.takeIf { it.value.rushAtt > 0 }?.let { (id, s) -> Text("Rushing: ${sim.nameOf(id)} ${s.rushAtt} car, ${s.rushYds} yds, ${s.rushTd} TD", style = PcType.small) }
                    receiver?.takeIf { it.value.rec > 0 }?.let { (id, s) -> Text("Receiving: ${sim.nameOf(id)} ${s.rec} rec, ${s.recYds} yds, ${s.recTd} TD", style = PcType.small) }
                    Gap(6.dp)
                }
            }
            SectionLabel("Conditions")
            PcCard(Modifier.fillMaxWidth()) {
                Text(sim.conditions.summary(), style = PcType.small)
                if (!sim.setup.neutralSite) Text("Crowd at the final whistle: ${sim.pulse.level.label.lowercase()}.", style = PcType.small)
                val crowdFlags = sim.awayCrowdPenalties + sim.homeCrowdPenalties
                if (crowdFlags > 0) Text("Crowd-noise penalties: ${sim.setup.away.info.abbr} ${sim.awayCrowdPenalties}, ${sim.setup.home.info.abbr} ${sim.homeCrowdPenalties}.", style = PcType.small)
            }
            SectionLabel("Scoring")
            PcCard(Modifier.fillMaxWidth()) {
                if (sim.scoringSummary.isEmpty()) Text("No scoring.", style = PcType.small)
                sim.scoringSummary.forEach { Text(it, style = PcType.small, modifier = Modifier.padding(vertical = 2.dp)) }
            }
            val historic = com.pocketcoach.engine.exhibition.Historic.game(vm.exhibition?.historicId)
            if (historic != null) RealOutcomeCard(vm.pack, historic, userWon, vm.gameGrades)
            else if (vm.exhibition != null) GradesCard(vm.gameGrades)
        }
        if (vm.exhibition != null) {
            Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton(if (scenario != null || vm.exhibition?.historicId != null) "Try again" else "Rematch", Modifier.weight(1f)) { vm.playAgain() }
                BigButton("Done", Modifier.weight(1f), gold = true) { vm.finishGame() }
            }
        } else Box(Modifier.padding(14.dp)) {
            BigButton("Continue", Modifier.fillMaxWidth(), gold = true) { vm.finishGame() }
        }
    }
}

@Composable
private fun StatRow(label: String, a: Int, h: Int) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, style = PcType.small, modifier = Modifier.weight(1f))
        Text("$a", style = PcType.bodyStrong, modifier = Modifier.width(60.dp), textAlign = TextAlign.End)
        Text("$h", style = PcType.bodyStrong, modifier = Modifier.width(60.dp), textAlign = TextAlign.End)
    }
}

@Composable
fun ReviewScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val h = c.history.lastOrNull()
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("${c.season} season review", onBack = null, right = { SmallButton("News") { vm.go(Screen.News(Screen.Review)) } })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            PcCard(Modifier.fillMaxWidth(), highlight = true) {
                Text("${c.userTeam.school}: ${c.userSeason.record}", style = PcType.title)
                h?.let { Text(it.finish, style = PcType.bodyStrong.copy(color = Pc.Gold)) }
                c.champion?.let { Text("National champion: ${c.info(it).school}", style = PcType.small) }
            }
            SectionLabel("Your goals")
            PcCard(Modifier.fillMaxWidth()) {
                c.goals.forEach { g ->
                    Row(Modifier.padding(vertical = 3.dp)) {
                        Text(if (g.met == true) "✓" else "✗", style = PcType.bodyStrong.copy(color = if (g.met == true) Pc.Good else Pc.Bad), modifier = Modifier.width(24.dp))
                        Text(g.text, style = PcType.body)
                    }
                }
            }
            SectionLabel("Job security")
            PcCard(Modifier.fillMaxWidth()) {
                Text("Hot seat", style = PcType.small)
                Meter(c.hotSeat, color = if (c.hotSeat >= 70) Pc.Bad else if (c.hotSeat >= 45) Pc.Gold else Pc.Good)
                Gap(6.dp)
                Text(
                    if (c.fired) "You've been fired. You'll need to take a job elsewhere."
                    else if (c.missedGoalSeasons > 0) "The boss is not happy. Missing goals again could cost you your job."
                    else "The boss is pleased. Your job is safe.",
                    style = PcType.bodyStrong.copy(color = if (c.fired) Pc.Bad else Pc.Text),
                )
                KeyValue("Reputation", "${c.reputation} / 100")
            }
            SectionLabel("Final top 10")
            PcCard(Modifier.fillMaxWidth()) {
                com.pocketcoach.engine.season.SeasonEngine.top25(c).take(10).forEach { t -> KeyValue("${t.rank}. ${c.info(t.id).school}", t.record) }
            }
        }
        Box(Modifier.padding(14.dp)) {
            BigButton("Coaching carousel", Modifier.fillMaxWidth(), gold = true) { vm.go(Screen.Carousel) }
        }
    }
}

@Composable
private fun StubCard(text: String) {
    PcCard(Modifier.fillMaxWidth()) { Text(text, style = PcType.small) }
}

@Suppress("unused")
private fun clockText(s: Int) = GameSim.fmtClock(s)
