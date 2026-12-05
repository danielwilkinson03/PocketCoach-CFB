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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.HubTab
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.PositionGroup
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.Goals
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.WeekPlanner

@Composable
fun HubScreen(vm: AppViewModel, tab: HubTab) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    Column(Modifier.fillMaxSize()) {
        // Studio-show header: team color strip.
        val tc = teamColor(c.userTeam.primaryColor)
        Row(
            Modifier.fillMaxWidth().background(Pc.NavyDark).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TeamBadge(c.userTeam.abbr, tc, 36.dp)
            HGap()
            Column(Modifier.weight(1f)) {
                Text(c.userTeam.school.uppercase(), style = PcType.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${c.role.longLabel} · ${c.season} · ${c.userSeason.record} · ${SeasonEngine.rankText(c, c.userTeamId)}", style = PcType.small)
            }
        }
        Box(Modifier.weight(1f)) {
            when (tab) {
                HubTab.WEEK -> WeekTab(vm, c)
                HubTab.SCHEDULE -> ScheduleTab(c)
                HubTab.RANKINGS -> RankingsTab(c)
                HubTab.TEAM -> TeamTab(vm, c)
                HubTab.CAREER -> CareerTab(vm, c)
            }
        }
        Row(Modifier.fillMaxWidth().background(Pc.NavyDark)) {
            HubTab.entries.forEach { t ->
                Box(
                    Modifier.weight(1f).heightIn(min = 56.dp).clickable { vm.go(Screen.Hub(t)) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(t.label.uppercase(), style = PcType.label.copy(color = if (t == tab) Pc.Gold else Pc.Text2))
                }
            }
        }
    }
}

@Composable
private fun WeekTab(vm: AppViewModel, c: Career) {
    val game = c.userGameThisWeek()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
        val weekLabel = when {
            c.phase == SeasonPhase.CONF_CHAMP -> "Conference championship week"
            c.phase == SeasonPhase.POSTSEASON -> "Postseason"
            else -> "Week ${c.week}"
        }
        Text(weekLabel.uppercase(), style = PcType.label)
        if (game != null) {
            val oppId = game.opponentOf(c.userTeamId)
            val opp = c.info(oppId)
            val ots = c.ts(oppId)
            val home = game.homeId == c.userTeamId
            PcCard(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TeamBadge(opp.abbr, teamColor(opp.primaryColor), 48.dp)
                    HGap()
                    Column(Modifier.weight(1f)) {
                        Text((if (game.neutral) "vs " else if (home) "vs " else "at ") + opp.school, style = PcType.title)
                        Text(
                            listOfNotNull(
                                ots?.let { "${it.record}" },
                                ots?.let { if (it.rank in 1..25) "No. ${it.rank}" else null },
                                opp.conference.takeIf { oppId != "fcs" },
                                game.label.takeIf { it.isNotBlank() },
                            ).joinToString(" · "),
                            style = PcType.small,
                        )
                    }
                }
                ots?.let {
                    Gap(6.dp)
                    Text("Their offense ${it.offense} · defense ${it.defense}. Yours ${c.userSeason.offense} · ${c.userSeason.defense}.", style = PcType.small)
                }
            }
            SectionLabel("Coach's week")
            val p = c.prep
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WeekTile(
                    "Practice", Modifier.weight(1f),
                    status = "Energy ${WeekPlanner.teamEnergy(c)} · focus ${p.focus.label.lowercase()}",
                    done = p.practiceSet,
                    onOpen = { vm.go(Screen.Practice) },
                    onStaff = { vm.update { WeekPlanner.staffPractice(it) } },
                )
                WeekTile(
                    "Game plan", Modifier.weight(1f),
                    status = if (p.gamePlan.isEmpty()) "Not set" else "${p.gamePlan.size} points prepared",
                    done = p.planSet,
                    onOpen = { vm.go(Screen.GamePlan) },
                    onStaff = { vm.update { WeekPlanner.staffGamePlan(it) } },
                )
            }
            Gap(8.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val warn = WeekPlanner.warnings(c)
                WeekTile(
                    "Depth chart", Modifier.weight(1f),
                    status = if (warn.isEmpty()) "No problems" else "${warn.size} warning${if (warn.size > 1) "s" else ""}",
                    done = p.depthSet,
                    alert = warn.isNotEmpty(),
                    onOpen = { vm.go(Screen.DepthChart) },
                    onStaff = { vm.update { WeekPlanner.bestLineup(it) } },
                )
                WeekTile(
                    "Locker room", Modifier.weight(1f),
                    status = if (c.event != null) "1 situation" else "Chemistry ${WeekPlanner.chemistryLabel(c.chemistry)}",
                    done = p.lockerSet || c.event == null,
                    alert = c.event != null,
                    onOpen = { vm.go(Screen.LockerRoom) },
                    onStaff = { vm.update { cc -> cc.event?.let { WeekPlanner.answerEvent(cc, it.choices.size / 2) }; cc.prep.lockerSet = true } },
                )
            }
            Gap(14.dp)
            BigButton("Play game", Modifier.fillMaxWidth(), gold = true, sub = "Untouched tiles are filled in by your staff") { vm.go(Screen.PreGame) }
        } else {
            PcCard(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Text(if (c.phase == SeasonPhase.POSTSEASON) "No game for you this week." else "Bye week.", style = PcType.title)
                Text("Rest up. Energy recovers.", style = PcType.small)
            }
            Gap()
            BigButton("Advance week", Modifier.fillMaxWidth(), gold = true) { vm.advanceWeek() }
        }

        SectionLabel("Season goals")
        PcCard(Modifier.fillMaxWidth()) {
            c.goals.forEach { g -> KeyValue(g.text, Goals.progress(c, g)) }
            Gap(6.dp)
            Text("Hot seat", style = PcType.small)
            Meter(c.hotSeat, color = if (c.hotSeat >= 70) Pc.Bad else if (c.hotSeat >= 45) Pc.Gold else Pc.Good)
        }
        if (c.lastWeekSummary.isNotEmpty() || c.news.isNotEmpty()) {
            SectionLabel("Around the country")
            PcCard(Modifier.fillMaxWidth()) {
                (c.lastWeekSummary + c.news.take(6)).forEach { Text("• $it", style = PcType.small, modifier = Modifier.padding(vertical = 2.dp)) }
            }
        }
        SectionLabel("Recruiting")
        PcCard(Modifier.fillMaxWidth()) {
            Text("Your staff is recruiting for you in this test build.", style = PcType.small)
            Text("The full recruiting board, transfer portal and NIL bidding come in a later build.", style = PcType.small.copy(color = Pc.Muted))
        }
    }
}

@Composable
private fun WeekTile(title: String, modifier: Modifier, status: String, done: Boolean, alert: Boolean = false, onOpen: () -> Unit, onStaff: () -> Unit) {
    PcCard(modifier, highlight = alert, onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title.uppercase(), style = PcType.title, modifier = Modifier.weight(1f))
            if (done) Text("✓", style = PcType.title.copy(color = Pc.Good))
        }
        Text(status, style = PcType.small, minLines = 2, maxLines = 2)
        Gap(6.dp)
        Text(
            "Let staff handle it",
            style = PcType.small.copy(color = Pc.Gold),
            modifier = Modifier.clickable(onClick = onStaff).padding(vertical = 8.dp),
        )
    }
}

@Composable
private fun ScheduleTab(c: Career) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { SectionLabel("${c.season} schedule") }
        items(c.gamesFor(c.userTeamId)) { g ->
            val oppId = g.opponentOf(c.userTeamId)
            val opp = c.info(oppId)
            val home = g.homeId == c.userTeamId
            PcCard(Modifier.fillMaxWidth(), highlight = g.week == c.week && !g.played) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (g.week <= 12) "W${g.week}" else "PS", style = PcType.label, modifier = Modifier.width(40.dp))
                    TeamBadge(opp.abbr, teamColor(opp.primaryColor), 32.dp)
                    HGap()
                    Column(Modifier.weight(1f)) {
                        val r = c.ts(oppId)?.rank ?: 0
                        Text((if (g.neutral) "vs " else if (home) "vs " else "at ") + (if (r in 1..25) "#$r " else "") + opp.school, style = PcType.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (g.label.isNotBlank()) Text(g.label, style = PcType.small)
                    }
                    if (g.played) {
                        val us = if (home) g.homeScore!! else g.awayScore!!
                        val them = if (home) g.awayScore!! else g.homeScore!!
                        Text("${if (us > them) "W" else "L"} $us-$them", style = PcType.bodyStrong.copy(color = if (us > them) Pc.Good else Pc.Bad))
                    }
                }
            }
        }
    }
}

@Composable
private fun RankingsTab(c: Career) {
    var view by rememberSaveable { mutableStateOf("Top 25") }
    val confs = listOf("Top 25") + c.teamInfo.map { it.conference }.distinct()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            confs.forEach { SmallButton(it, selected = view == it) { view = it } }
        }
        val list = if (view == "Top 25") SeasonEngine.top25(c) else SeasonEngine.standings(c, view)
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(list, key = { it.id }) { t ->
                val info = c.info(t.id)
                val mine = t.id == c.userTeamId
                PcCard(Modifier.fillMaxWidth(), highlight = mine) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (t.rank in 1..25) "${t.rank}" else "–", style = PcType.title, modifier = Modifier.width(36.dp))
                        TeamBadge(info.abbr, teamColor(info.primaryColor), 30.dp)
                        HGap()
                        Text(info.school, style = PcType.bodyStrong, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (view == "Top 25") t.record else "${t.confWins}-${t.confLosses} (${t.record})", style = PcType.body)
                    }
                }
            }
        }
    }
}

@Composable
private fun TeamTab(vm: AppViewModel, c: Career) {
    var group by rememberSaveable { mutableStateOf(PositionGroup.QB) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PositionGroup.entries.forEach { g -> SmallButton(g.label, selected = group == g) { group = g } }
        }
        Text(
            "Team chemistry: ${WeekPlanner.chemistryLabel(c.chemistry)} · ${group.label} chemistry ${WeekPlanner.groupChemistry(c, group)}",
            style = PcType.small, modifier = Modifier.padding(horizontal = 14.dp),
        )
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val positions = Position.entries.filter { it.group == group }
            positions.forEach { pos ->
                items(WeekPlanner.ordered(c, pos), key = { it.id }) { p ->
                    PlayerRow(p, c) { vm.go(Screen.PlayerDetail(p.id, Screen.Hub(HubTab.TEAM))) }
                }
            }
        }
    }
}

@Composable
fun PlayerRow(p: Player, c: Career, trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null) {
    PcCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p.position.label, style = PcType.label, modifier = Modifier.width(30.dp))
            Column(Modifier.weight(1f)) {
                Text(p.name + if (p.injured) "  🩹 ${p.injuryWeeks}w" else "", style = PcType.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${p.year.label}${if (p.redshirted) " (RS)" else ""} · energy ${WeekPlanner.projectedEnergy(c, p)}", style = PcType.small.copy(color = energyColor(WeekPlanner.projectedEnergy(c, p))))
            }
            Text(moraleFace(p.morale), style = PcType.body)
            HGap(8.dp)
            Text("${p.overall}", style = PcType.title.copy(color = Pc.Gold), modifier = Modifier.width(34.dp), textAlign = TextAlign.End)
            trailing?.invoke()
        }
    }
}

@Composable
fun PlayerDetailScreen(vm: AppViewModel, id: Int, back: Screen) {
    val c = vm.career ?: return
    val p = c.roster.firstOrNull { it.id == id } ?: return
    val r = p.ratings
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(p.name, onBack = { vm.go(back) })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(14.dp)) {
            PcCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${p.position.label} · ${p.year.label} · ${p.homeState}", style = PcType.bodyStrong)
                        Text("Potential ${p.potential} · Development: ${if (p.devTraitRevealed) p.devTrait.name.lowercase().replace('_', ' ') else "unknown yet"}", style = PcType.small)
                        Text("Morale ${moraleFace(p.morale)} · Energy ${p.energy}${if (p.injured) " · Injured ${p.injuryWeeks} wk" else ""}", style = PcType.small)
                    }
                    Text("${p.overall}", style = PcType.headline.copy(color = Pc.Gold))
                }
            }
            SectionLabel("Physical")
            PcCard(Modifier.fillMaxWidth()) {
                KeyValue("Speed", "${r.speed}"); KeyValue("Acceleration", "${r.acceleration}"); KeyValue("Strength", "${r.strength}")
                KeyValue("Agility", "${r.agility}"); KeyValue("Stamina", "${r.stamina}"); KeyValue("Injury resistance", "${r.injury}")
                KeyValue("Awareness", "${r.awareness}")
            }
            SectionLabel("Position skills")
            PcCard(Modifier.fillMaxWidth()) {
                positionSkills(p).forEach { (k, v) -> KeyValue(k, "$v") }
            }
        }
    }
}

fun positionSkills(p: Player): List<Pair<String, Int>> {
    val r = p.ratings
    return when (p.position) {
        Position.QB -> listOf("Throw power" to r.throwPower, "Short accuracy" to r.shortAccuracy, "Deep accuracy" to r.deepAccuracy, "Decision making" to r.decisions)
        Position.RB -> listOf("Ball carrying" to r.carrying, "Vision" to r.vision, "Elusiveness" to r.elusiveness, "Catching" to r.catching)
        Position.WR -> listOf("Catching" to r.catching, "Route running" to r.routeRunning, "Release" to r.release)
        Position.TE -> listOf("Catching" to r.catching, "Route running" to r.routeRunning, "Release" to r.release, "Blocking" to r.blocking)
        Position.OL -> listOf("Run block" to r.runBlock, "Pass block" to r.passBlock)
        Position.DL -> listOf("Block shedding" to r.blockShedding, "Tackling" to r.tackling, "Pass rush" to r.passRush, "Run stop" to r.runStop)
        Position.LB -> listOf("Block shedding" to r.blockShedding, "Tackling" to r.tackling, "Pass rush" to r.passRush, "Run stop" to r.runStop, "Coverage" to r.zoneCoverage)
        Position.CB, Position.S -> listOf("Man coverage" to r.manCoverage, "Zone coverage" to r.zoneCoverage, "Tackling" to r.tackling, "Ball skills" to r.ballSkills)
        Position.K, Position.P -> listOf("Kick power" to r.kickPower, "Kick accuracy" to r.kickAccuracy)
    }
}

@Composable
private fun CareerTab(vm: AppViewModel, c: Career) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
        SectionLabel("Coach")
        PcCard(Modifier.fillMaxWidth()) {
            KeyValue("Job", "${c.role.longLabel}, ${c.userTeam.school}")
            KeyValue("Mode", c.mode.label)
            KeyValue("Job security setting", c.difficulty.label)
            KeyValue("Reputation", "${c.reputation} / 100")
            KeyValue("Staff rating", "${c.staffRating}")
            Gap(6.dp)
            Text("Hot seat", style = PcType.small)
            Meter(c.hotSeat, color = if (c.hotSeat >= 70) Pc.Bad else if (c.hotSeat >= 45) Pc.Gold else Pc.Good)
        }
        if (c.history.isNotEmpty()) {
            SectionLabel("History")
            PcCard(Modifier.fillMaxWidth()) {
                c.history.forEach { h -> KeyValue("${h.season} ${c.info(h.teamId).abbr} (${h.role.label})", "${h.wins}-${h.losses} · ${h.finish}") }
            }
        }
        SectionLabel("Settings")
        PcCard(Modifier.fillMaxWidth()) {
            ToggleRow("Vibration", c.settings.vibration) { on -> vm.update { it.settings.vibration = on } }
            ToggleRow("Staff advice during games", c.settings.advice) { on -> vm.update { it.settings.advice = on } }
            ToggleRow("Fast play animation", c.settings.playSpeedFast) { on -> vm.update { it.settings.playSpeedFast = on } }
            Text("Playoff format: ${c.settings.playoffSize} teams (4 and 24 team options come later).", style = PcType.small)
        }
        SectionLabel("Save")
        if (!confirmDelete) {
            SmallButton("Delete this career", Modifier.fillMaxWidth()) { confirmDelete = true }
        } else {
            PcCard(Modifier.fillMaxWidth(), highlight = true) {
                Text("Delete this career for good? This can't be undone.", style = PcType.bodyStrong)
                Gap(8.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallButton("Keep it", Modifier.weight(1f)) { confirmDelete = false }
                    SmallButton("Delete", Modifier.weight(1f)) { vm.deleteCareer() }
                }
            }
        }
        Gap(20.dp)
        Text("Fonts: Oswald and Inter (SIL Open Font License).", style = PcType.small.copy(color = Pc.Muted))
    }
}

@Composable
fun ToggleRow(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = PcType.body, modifier = Modifier.weight(1f))
        Switch(
            checked = value,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Pc.NavyDark, checkedTrackColor = Pc.Gold),
        )
    }
}
