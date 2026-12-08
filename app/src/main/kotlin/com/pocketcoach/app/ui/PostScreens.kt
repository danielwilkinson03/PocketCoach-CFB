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
import com.pocketcoach.engine.sim.Clip
import com.pocketcoach.engine.sim.PlayRecord
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import com.pocketcoach.engine.sim.TeamSide

@Composable
fun PostGameScreen(vm: AppViewModel) {
    val sim = vm.game ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val home = sim.setup.home.info
    val away = sim.setup.away.info
    val userWon = sim.score(sim.userSide) > sim.score(sim.userSide.other())
    val scenario = com.pocketcoach.engine.exhibition.Exhibition.scenario(vm.exhibition?.scenarioId)
    val hg = com.pocketcoach.engine.exhibition.Historic.game(vm.exhibition?.historicId)
    var tab by remember { mutableStateOf(StatsTab.BOX) }
    var replay by remember { mutableStateOf<PlayRecord?>(null) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().background(Fo.NavyDark).padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("FINAL${if (sim.overtime > 0) " / ${if (sim.overtime > 1) "${sim.overtime}OT" else "OT"}" else ""}", style = FoType.label)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TeamBadge(away, 44.dp)
                    Text("  ${sim.awayScore} - ${sim.homeScore}  ", style = FoType.headline)
                    TeamBadge(home, 44.dp)
                }
                if (vm.springGame) {
                    val winner = if (sim.homeScore >= sim.awayScore) home else away
                    Text("SPRING GAME", style = FoType.label.copy(color = Fo.Gold))
                    Text(if (sim.homeScore == sim.awayScore) "A tie" else "${winner.school} wins", style = FoType.title)
                } else Text(if (userWon) "WIN" else "LOSS", style = FoType.title.copy(color = if (userWon) Fo.Good else Fo.Bad))
                if (hg != null) Text(hg.title.uppercase(), style = FoType.label.copy(color = Fo.Gold))
                if (scenario != null) {
                    Text(
                        "${scenario.title.uppercase()}: ${if (userWon) "CHALLENGE BEATEN" else "CHALLENGE FAILED"}",
                        style = FoType.label.copy(color = if (userWon) Fo.Gold else Fo.Text2),
                    )
                }
                if (vm.exhibition == null && !vm.springGame) vm.career?.let { c ->
                    val s = com.pocketcoach.engine.season.Rivalries.series(c, home.id, away.id)
                    if (s != null && s.trophy.isNotEmpty()) {
                        val opp = if (home.id == c.userTeamId) away else home
                        Text(
                            if (userWon) "The ${s.trophy} belongs to ${c.userTeam.school}" else "The ${s.trophy} goes to ${opp.school}",
                            style = FoType.bodyStrong.copy(color = Fo.Gold),
                        )
                    }
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
                if (hg != null) RealOutcomeCard(vm.pack, hg, userWon, vm.gameGrades)
                else if (vm.exhibition != null) GradesCard(vm.gameGrades)
                else if (vm.springGame) vm.career?.let { SpringBattlesCard(it, com.pocketcoach.engine.season.SpringGame.judge(it, sim), decided = true) }
                else vm.career?.let { c ->
                    // The report card: coach grades right away, key calls graded in the background.
                    androidx.compose.runtime.LaunchedEffect(sim) { vm.startKeyCallGrading() }
                    val calls = vm.keyCalls
                    val report = remember(sim, calls) { com.pocketcoach.engine.season.GameGrades.preview(c, sim, calls ?: emptyList()) }
                    if (report != null) {
                        ReportCard(c, report, if (calls == null) vm.keyCallProgress else null,
                            canReplay = { idx -> sim.plays.getOrNull(idx)?.canReplay == true },
                            onReplay = { idx -> sim.plays.getOrNull(idx)?.let { replay = it } })
                        Gap(6.dp)
                    }
                }
                val hl = sim.highlights(5)
                if (hl.isNotEmpty()) {
                    SectionLabel("Game highlights")
                    hl.forEach { r ->
                        val off = sim.team(r.offense).info
                        val def = sim.team(r.offense.other()).info
                        val saved = vm.isSaved(vm.clipIdOf(r))
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(PanelShape).background(Fo.Card).clickable { replay = r }
                                .heightIn(min = 56.dp).padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(Clip.headline(r, off.school, def.school) + if (saved) "  · saved" else "", style = FoType.bodyStrong, maxLines = 2)
                                Text("${r.period} ${GameSim.fmtClock(r.clock)} · ${r.situation}", style = FoType.small, maxLines = 1)
                            }
                            Text("▶", style = FoType.title.copy(color = Fo.Gold))
                        }
                    }
                    if (!vm.noHighlights) Text("Your best plays can make the national Top 5 of the week.", style = FoType.small.copy(color = Fo.Muted))
                }
                if (vm.exhibition == null) vm.career?.let { c -> PostGameFilmCard(sim, c) }
                SectionLabel("Conditions")
                PcCard(Modifier.fillMaxWidth()) {
                    val kickoffWx = sim.setup.conditions.summary()
                    val finalWx = sim.conditions.summary()
                    Text(if (kickoffWx == finalWx) finalWx else "Kickoff: $kickoffWx. Final whistle: $finalWx.", style = FoType.small)
                    val changes = sim.plays.count { com.pocketcoach.engine.sim.GameEvent.WEATHER in it.events }
                    if (changes > 0) Text("The weather changed $changes time${if (changes == 1) "" else "s"} during the game (see the play-by-play).", style = FoType.small)
                    if (!sim.setup.neutralSite) Text("Crowd at the final whistle: ${sim.pulse.level.label.lowercase()}.", style = FoType.small)
                    val crowdFlags = sim.awayCrowdPenalties + sim.homeCrowdPenalties
                    if (crowdFlags > 0) Text("Crowd-noise penalties: ${sim.setup.away.info.abbr} ${sim.awayCrowdPenalties}, ${sim.setup.home.info.abbr} ${sim.homeCrowdPenalties}.", style = FoType.small)
                }
                Gap(10.dp)
                StatsTabs(tab) { tab = it }
                Gap(8.dp)
                GameStats(sim, tab) { replay = it }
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
        replay?.let { r ->
            val id = vm.clipIdOf(r)
            replayItemOf(r, sim, null, id)?.let { item ->
                ReplayViewer(item, starred = if (vm.noHighlights) null else vm.isSaved(id), onStar = { vm.clipOf(r)?.let { vm.saveHighlight(it) } }, onClose = { replay = null })
            }
        }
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
                Text("${c.userTeam.school}: ${c.userSeason.record}", style = FoType.title)
                h?.let { Text(it.finish, style = FoType.bodyStrong.copy(color = Fo.Gold)) }
                c.champion?.let { Text("National champion: ${c.info(it).school}", style = FoType.small) }
            }
            if (com.pocketcoach.engine.season.Scrapbook.state(c).pages.any { it.season == c.season }) {
                Gap(8.dp)
                PcCard(Modifier.fillMaxWidth(), onClick = { vm.go(Screen.YearbookPage(c.season, Screen.Review)) }) {
                    Text("Your ${c.season} yearbook page is ready ›", style = FoType.bodyStrong)
                    Text("Results, best wins, stars, awards and the signature play. Every page is kept in the Career tab's scrapbook.", style = FoType.small.copy(color = Fo.Muted))
                }
            }
            SectionLabel("Your goals")
            PcCard(Modifier.fillMaxWidth()) {
                c.goals.forEach { g ->
                    Row(Modifier.padding(vertical = 3.dp)) {
                        Text(if (g.met == true) "✓" else "✗", style = FoType.bodyStrong.copy(color = if (g.met == true) Fo.Good else Fo.Bad), modifier = Modifier.width(24.dp))
                        Column {
                            Text(g.text, style = FoType.body)
                            if (g.note.isNotEmpty()) Text(g.note, style = FoType.small)
                        }
                    }
                }
            }
            SectionLabel("Job security")
            PcCard(Modifier.fillMaxWidth()) {
                Text("Hot seat", style = FoType.small)
                Meter(c.hotSeat, color = if (c.hotSeat >= 70) Fo.Bad else if (c.hotSeat >= 45) Fo.Gold else Fo.Good)
                Gap(6.dp)
                Text(
                    if (c.fired && c.contracts.notRenewed) "Your contract ran out and the school won't renew it. You'll need to take a job elsewhere."
                    else if (c.fired) "You've been fired. You'll need to take a job elsewhere."
                    else if (c.missedGoalSeasons > 0 && com.pocketcoach.engine.season.Goals.seasonsInJob(c) == 0) "A rough first year, but the boss is giving you time. Next year counts."
                    else if (c.missedGoalSeasons > 0) "The boss is not happy. Missing goals again could cost you your job."
                    else "The boss is pleased. Your job is safe.",
                    style = FoType.bodyStrong.copy(color = if (c.fired) Fo.Bad else Fo.Text),
                )
                val rec = c.history.lastOrNull { it.season == c.season }
                if (rec != null && rec.grade >= 0 && rec.reputationBefore >= 0) {
                    KeyValue("Season grade", "${rec.grade} / 100")
                    val diff = c.reputation - rec.reputationBefore
                    KeyValue("Reputation", "${rec.reputationBefore} → ${c.reputation} (${if (diff >= 0) "+" else ""}$diff)")
                } else KeyValue("Reputation", "${c.reputation} / 100")
                val deal = com.pocketcoach.engine.season.Contracts.state(c)
                if (deal.lastPayoutK > 0) KeyValue("Buyout paid to you", com.pocketcoach.engine.season.Recruiting.money(deal.lastPayoutK))
                deal.extension?.let { KeyValue("Extension offered", com.pocketcoach.engine.season.Contracts.termsLine(it)) }
            }
            if (c.role == com.pocketcoach.engine.model.Role.HC) {
                PcCard(Modifier.fillMaxWidth().padding(top = 8.dp), highlight = c.ad?.meeting != null, onClick = { vm.go(Screen.AthleticDirector) }) {
                    Text(if (c.ad?.meeting != null) "Athletic director: end-of-season meeting" else "Athletic director", style = FoType.bodyStrong)
                    Text(adLine(c) + ". Tap to meet.", style = FoType.small)
                }
            }
            SectionLabel("Retirement")
            RetirementCard(vm, c)
            SectionLabel("Final top 10")
            PcCard(Modifier.fillMaxWidth()) {
                com.pocketcoach.engine.season.SeasonEngine.top25(c).take(10).forEach { t -> KeyValue("${t.rank}. ${c.info(t.id).school}", t.record) }
            }
        }
        Box(Modifier.padding(14.dp)) {
            if (com.pocketcoach.engine.season.Retirement.finalReview(c)) BigButton("Retire and open your yearbook", Modifier.fillMaxWidth(), gold = true) { vm.retireNow() }
            else BigButton("Coaching carousel", Modifier.fillMaxWidth(), gold = true) { vm.go(Screen.Carousel) }
        }
    }
}

@Composable
private fun StubCard(text: String) {
    PcCard(Modifier.fillMaxWidth()) { Text(text, style = FoType.small) }
}

@Suppress("unused")
private fun clockText(s: Int) = GameSim.fmtClock(s)
