package com.pocketcoach.app.ui

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.exhibition.Exhibition
import com.pocketcoach.engine.exhibition.ExhibitionConfig
import com.pocketcoach.engine.exhibition.Matchup
import com.pocketcoach.engine.exhibition.Scenario
import com.pocketcoach.engine.exhibition.Venue
import com.pocketcoach.engine.model.TeamInfo
import com.pocketcoach.engine.sim.PlayMode

/** Title-screen block: resume a standalone game, or start an exhibition or a scenario. */
@Composable
fun QuickPlayBlock(vm: AppViewModel) {
    Text("QUICK PLAY", style = FoType.label)
    Gap(6.dp)
    DailyMomentCard(vm)
    vm.exSave.live?.let { live ->
        val me = vm.pack.teams.firstOrNull { it.id == live.config.userTeamId }
        val opp = vm.pack.teams.firstOrNull { it.id == live.config.opponentId }
        val sc = Exhibition.scenario(live.config.scenarioId)
        if (me != null && opp != null) {
            PcCard(Modifier.fillMaxWidth().padding(vertical = 4.dp), highlight = true, onClick = { vm.resumeExhibition() }) {
                Text("Resume: ${me.school} vs ${opp.school}", style = FoType.bodyStrong)
                val hg = com.pocketcoach.engine.exhibition.Historic.game(live.config.historicId)
                Text(hg?.let { "Historic moment · ${it.title}" } ?: sc?.let { "Scenario · ${it.title}" } ?: "Exhibition in progress", style = FoType.small)
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BigButton("Exhibition", Modifier.weight(1f), sub = "Pick any two teams") { vm.go(Screen.Exhibition()) }
        BigButton("Scenarios", Modifier.weight(1f), sub = "Win from a tough spot") { vm.go(Screen.Scenarios) }
    }
    BigButton("Historic moments", Modifier.fillMaxWidth().padding(vertical = 4.dp), sub = "Famous finishes with the real players") { vm.go(Screen.HistoricList) }
}

@Composable
fun ScenariosScreen(vm: AppViewModel) {
    val save = vm.exSave
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Scenarios", onBack = { vm.go(Screen.Title) })
        LazyColumn(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Gap(6.dp)
                val beaten = Exhibition.scenarios.count { (save.scenarioWins[it.id] ?: 0) > 0 }
                Text("Beaten $beaten of ${Exhibition.scenarios.size}", style = FoType.bodyStrong.copy(color = Fo.Gold))
                Text("You're the head coach and call every snap. Pick the teams on the next screen.", style = FoType.small)
            }
            items(Exhibition.scenarios, key = { it.id }) { sc ->
                val wins = save.scenarioWins[sc.id] ?: 0
                val tries = save.scenarioTries[sc.id] ?: 0
                ScenarioRow(sc, wins, tries) { vm.go(Screen.Exhibition(sc.id)) }
            }
            item { Gap(12.dp) }
        }
    }
}

@Composable
fun ExhibitionScreen(vm: AppViewModel, scenarioId: String?) {
    val sc = remember(scenarioId) { Exhibition.scenario(scenarioId) }
    val teams = vm.pack.teams
    fun team(id: String?) = teams.firstOrNull { it.id == id }
    var rollSeed by rememberSaveable { mutableStateOf(System.currentTimeMillis()) }
    val first = remember(scenarioId) {
        val last = team(vm.exSave.lastUserTeamId) to team(vm.exSave.lastOpponentId)
        if (sc == null && last.first != null && last.second != null) last.first!! to last.second!!
        else Exhibition.suggestMatchup(vm.pack, sc?.matchup ?: Matchup.EVEN, rollSeed)
    }
    var userId by rememberSaveable(scenarioId) { mutableStateOf(first.first.id) }
    var oppId by rememberSaveable(scenarioId) { mutableStateOf(first.second.id) }
    var venue by rememberSaveable(scenarioId) { mutableStateOf(sc?.venue ?: Venue.HOME) }
    var calls by rememberSaveable { mutableIntStateOf(2) } // 0 offense, 1 defense, 2 both, 3 neither
    var mode by rememberSaveable { mutableStateOf(PlayMode.FULL) }
    var uniform by rememberSaveable(userId) { mutableIntStateOf(-1) }
    var chosenUniforms by remember { mutableStateOf(-1 to -1) }
    // 0 = setup, 1 = picking your team, 2 = picking the opponent
    var picking by rememberSaveable { mutableIntStateOf(0) }

    val me = team(userId) ?: first.first
    val opp = team(oppId) ?: first.second

    if (picking != 0) {
        TeamPicker(
            vm,
            title = if (picking == 1) "Your team" else "Opponent",
            selectedId = if (picking == 1) userId else oppId,
            excludeId = if (picking == 1) oppId else userId,
            onBack = { picking = 0 },
        ) { t ->
            if (picking == 1) userId = t.id else oppId = t.id
            picking = 0
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(if (sc != null) "Scenario" else "Exhibition", onBack = { vm.go(if (sc != null) Screen.Scenarios else Screen.Title) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            if (sc != null) {
                Gap(8.dp)
                ScenarioBriefCard(sc)
            }
            SectionLabel("Matchup")
            TeamRow("YOU", me) { picking = 1 }
            Gap(6.dp)
            TeamRow("OPPONENT", opp) { picking = 2 }
            Gap(8.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("⇄ Swap teams", Modifier.weight(1f)) { val u = userId; userId = oppId; oppId = u; vm.haptics.tick() }
                SmallButton(if (sc?.matchup == Matchup.UNDERDOG) "🎲 Random underdog" else "🎲 Random matchup", Modifier.weight(1f)) {
                    rollSeed += 7919
                    val (a, b) = Exhibition.suggestMatchup(vm.pack, sc?.matchup ?: Matchup.EVEN, rollSeed)
                    userId = a.id; oppId = b.id
                    vm.haptics.tick()
                }
            }
            val gap = me.overall - opp.overall
            Text(
                when {
                    gap >= 6 -> "You're the clear favorite (OVR ${me.overall} vs ${opp.overall})."
                    gap <= -6 -> "You're the underdog (OVR ${me.overall} vs ${opp.overall})."
                    else -> "Even matchup (OVR ${me.overall} vs ${opp.overall})."
                },
                style = FoType.small,
                modifier = Modifier.padding(top = 6.dp),
            )
            if (sc == null) {
                SectionLabel("Where")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Venue.entries.forEach { v ->
                        val label = when (v) { Venue.HOME -> "At ${me.abbr}"; Venue.AWAY -> "At ${opp.abbr}"; Venue.NEUTRAL -> "Neutral" }
                        SmallButton(label, Modifier.weight(1f), selected = venue == v) { venue = v }
                    }
                }
                Text(
                    when (venue) {
                        Venue.HOME -> "Your crowd, your stadium: ${me.stadiumOrSchool()}."
                        Venue.AWAY -> "Hostile road crowd at ${opp.stadiumOrSchool()}. Expect noise on your snaps."
                        Venue.NEUTRAL -> "Neutral field. Neither crowd gets an edge."
                    },
                    style = FoType.small, modifier = Modifier.padding(top = 4.dp),
                )
                SectionLabel("Uniforms")
                val userHome = venue != Venue.AWAY
                val mySets = remember(me.id) { com.pocketcoach.engine.model.Uniforms.forTeam(me) }
                val oppHomeLook = remember(opp.id, rollSeed) { com.pocketcoach.engine.model.Uniforms.homePick(opp, rollSeed) }
                val options = mySets.map { u ->
                    val clash = !userHome && com.pocketcoach.engine.model.Uniforms.clash(u, oppHomeLook)
                    com.pocketcoach.engine.season.UniformOption(u, !clash, if (clash) "Clashes" else "")
                }
                val mine = options.getOrNull(uniform)?.takeIf { it.legal }?.uniform
                    ?: options.firstOrNull { it.legal && it.uniform.index == (if (userHome) 0 else 1) }?.uniform
                    ?: options.firstOrNull { it.legal }?.uniform
                    // Every set clashes: wear the usual one anyway, as UniformDay.defaultPick does.
                    ?: (options.getOrNull(if (userHome) 0 else 1) ?: options.first()).uniform
                if (!userHome) UniformLine(opp.school, oppHomeLook)
                UniformPicker(options, mine.index) { uniform = it; vm.haptics.tick() }
                val theirs = if (userHome) com.pocketcoach.engine.model.Uniforms.awayPick(opp, mine) else oppHomeLook
                Gap(4.dp)
                UniformLine(me.school, mine)
                if (userHome) UniformLine(opp.school, theirs)
                chosenUniforms = mine.index to theirs.index
                SectionLabel("You call")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Offense", "Defense", "Both", "Neither").forEachIndexed { i, l ->
                        SmallButton(l, Modifier.weight(1f), selected = calls == i) { calls = i }
                    }
                }
                Text(
                    when (calls) {
                        0 -> "You call the offense. Your defensive coordinator calls the defense."
                        1 -> "You call the defense. Your offensive coordinator calls the offense."
                        2 -> "You call every snap on both sides."
                        else -> "Watch your coordinators call it. You still make 4th-down, 2-point and timeout decisions."
                    },
                    style = FoType.small, modifier = Modifier.padding(top = 4.dp),
                )
                SectionLabel("Game length")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PlayMode.entries.forEach { m -> SmallButton(m.label, Modifier.weight(1f), selected = mode == m) { mode = m } }
                }
                Text(mode.blurb, style = FoType.small, modifier = Modifier.padding(top = 4.dp))
            }
            Gap(12.dp)
        }
        Box(Modifier.padding(14.dp)) {
            BigButton(if (sc != null) "Start scenario" else "Kick off", Modifier.fillMaxWidth(), gold = true) {
                vm.startExhibition(
                    ExhibitionConfig(
                        userTeamId = me.id,
                        opponentId = opp.id,
                        venue = venue,
                        callsOffense = calls == 0 || calls == 2,
                        callsDefense = calls == 1 || calls == 2,
                        mode = if (sc != null) PlayMode.FULL else mode,
                        seed = System.currentTimeMillis(),
                        scenarioId = sc?.id,
                        uniform = if (sc == null) chosenUniforms.first else -1,
                        opponentUniform = if (sc == null) chosenUniforms.second else -1,
                    ),
                )
            }
        }
    }
}

@Composable
internal fun ScenarioRow(sc: Scenario, wins: Int, tries: Int, onClick: () -> Unit) {
    PcCard(Modifier.fillMaxWidth(), highlight = wins > 0, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(sc.title, style = FoType.bodyStrong, modifier = Modifier.weight(1f))
            Text(sc.difficultyLabel, style = FoType.label.copy(color = if (sc.difficulty >= 3) Fo.Bad else Fo.Gold))
        }
        Text(sc.situation, style = FoType.small)
        Text(
            if (wins > 0) "✓ Beaten $wins of $tries tries" else if (tries > 0) "Not beaten yet · $tries tries" else "Not tried yet",
            style = FoType.small.copy(color = if (wins > 0) Fo.Good else Fo.Muted),
        )
    }
}

@Composable
internal fun ScenarioBriefCard(sc: Scenario) {
    PcCard(Modifier.fillMaxWidth(), highlight = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(sc.title.uppercase(), style = FoType.title.copy(color = Fo.Gold), modifier = Modifier.weight(1f))
            Text(sc.difficultyLabel, style = FoType.label)
        }
        Gap(4.dp)
        Text(sc.situation, style = FoType.body)
        Gap(6.dp)
        KeyValue("Score", "You ${sc.userScore}, them ${sc.oppScore}")
        KeyValue("Clock", if (sc.overtime) "Overtime" else "Q${sc.quarter} ${com.pocketcoach.engine.sim.GameSim.fmtClock(sc.clock)}")
        KeyValue("Ball", sc.spotText)
        if (!sc.overtime) KeyValue("Timeouts", "You ${sc.userTimeouts}, them ${sc.oppTimeouts}")
        KeyValue("Where", if (sc.venue == Venue.AWAY) "On the road" else if (sc.venue == Venue.HOME) "At home" else "Neutral site")
        Gap(4.dp)
        Text("Goal: ${sc.goal}", style = FoType.bodyStrong)
    }
}

private fun TeamInfo.stadiumOrSchool(): String = stadium.ifBlank { school }

@Composable
private fun TeamRow(label: String, t: TeamInfo, onClick: () -> Unit) {
    PcCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TeamBadge(t)
            HGap()
            Column(Modifier.weight(1f)) {
                Text(label, style = FoType.label)
                Text(t.school + if (t.apRank in 1..25) "  #${t.apRank}" else "", style = FoType.bodyStrong)
                Text("${t.nickname} · OVR ${t.overall} · OFF ${t.offOverall} · DEF ${t.defOverall}", style = FoType.small)
            }
            Text("Change", style = FoType.small.copy(color = Fo.Gold))
        }
    }
}

/** Full-screen team list: conference chips, then teams by rating. One-handed, no keyboard. */
@Composable
private fun TeamPicker(vm: AppViewModel, title: String, selectedId: String, excludeId: String, onBack: () -> Unit, onPick: (TeamInfo) -> Unit) {
    val teams = vm.pack.teams
    val confs = remember { teams.map { it.conference }.distinct() }
    var conf by rememberSaveable(title) { mutableStateOf(teams.firstOrNull { it.id == selectedId }?.conference ?: confs.first()) }
    androidx.activity.compose.BackHandler { onBack() }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Pick $title", onBack = onBack)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("Top 25", selected = conf == TOP25) { conf = TOP25 }
            confs.forEach { cf -> SmallButton(cf, selected = conf == cf) { conf = cf } }
        }
        val list = if (conf == TOP25) teams.filter { it.apRank in 1..25 }.sortedBy { it.apRank }
        else teams.filter { it.conference == conf }.sortedByDescending { it.overall }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(list, key = { it.id }) { t ->
                val taken = t.id == excludeId
                PcCard(Modifier.fillMaxWidth(), highlight = t.id == selectedId, onClick = if (taken) null else ({ vm.haptics.tick(); onPick(t) })) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TeamBadge(t)
                        HGap()
                        Column(Modifier.weight(1f)) {
                            Text(t.school + if (t.apRank in 1..25) "  #${t.apRank}" else "", style = FoType.bodyStrong.copy(color = if (taken) Fo.Muted else Fo.Text))
                            Text(if (taken) "Already in this game" else "${t.nickname} · OVR ${t.overall} · OFF ${t.offOverall} · DEF ${t.defOverall}", style = FoType.small)
                        }
                        Text(starText(t.starTier), style = FoType.body.copy(color = Fo.Gold), modifier = Modifier.width(80.dp))
                    }
                }
            }
            item { Gap(12.dp) }
        }
    }
}

private const val TOP25 = "__top25"
