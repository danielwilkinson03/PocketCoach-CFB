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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
            TeamBadge(c.userTeam, 36.dp)
            HGap()
            Column(Modifier.weight(1f)) {
                Text(c.userTeam.school.uppercase(), style = PcType.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${c.role.longLabel} · ${c.season} · ${c.userSeason.record} · ${SeasonEngine.rankText(c, c.userTeamId)}", style = PcType.small)
            }
        }
        Box(Modifier.weight(1f)) {
            when (tab) {
                HubTab.WEEK -> WeekTab(vm, c)
                HubTab.RECRUIT -> RecruitTab(vm, c)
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
                    Text(t.label.uppercase(), style = PcType.label.copy(color = if (t == tab) Pc.Gold else Pc.Text2, fontSize = 12.sp), maxLines = 1)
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
        SimReportCard(vm)
        Text(weekLabel.uppercase(), style = PcType.label)
        ClinicTipCard(vm, Screen.Hub())
        PressCard(vm, c)
        if (game != null) {
            val oppId = game.opponentOf(c.userTeamId)
            val opp = c.info(oppId)
            val ots = c.ts(oppId)
            val home = game.homeId == c.userTeamId
            PcCard(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TeamBadge(opp, 48.dp)
                    HGap()
                    Column(Modifier.weight(1f)) {
                        Text((if (game.neutral) "vs " else if (home) "vs " else "at ") + opp.school, style = PcType.title)
                        RivalryBanner(c, c.userTeamId, oppId, game.rivalry)
                        val where = listOf(game.venue, game.city).filter { it.isNotBlank() }.joinToString(", ")
                        if (where.isNotBlank()) Text(where, style = PcType.small.copy(color = Pc.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                val wx = remember(c.season, c.week) { com.pocketcoach.engine.season.GameDay.conditions(c, game) }
                val crowd = remember(c.season, c.week) { com.pocketcoach.engine.season.GameDay.crowd(c, game, wx) }
                Gap(4.dp)
                ForecastLine(wx, crowd, userHome = home, neutral = game.neutral)
            }
            WeekTodoCard(vm, c)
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
            Gap(8.dp)
            SmallButton("Call sheet (${c.callSheet.offense.values.sumOf { it.size } + c.callSheet.defense.values.sumOf { it.size }} plays pinned)", Modifier.fillMaxWidth()) { vm.go(Screen.CallSheet(Screen.Hub())) }
            Gap(14.dp)
            BigButton("Play game", Modifier.fillMaxWidth(), gold = true, sub = "Untouched tiles are filled in by your staff") { vm.go(Screen.PreGame) }
            SimAheadButtons(vm, c)
        } else {
            PcCard(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Text(if (c.phase == SeasonPhase.POSTSEASON) "No game for you this week." else if (c.phase == SeasonPhase.CONF_CHAMP) "No title game for you this week." else "Bye week.", style = PcType.title)
                Text("Rest up: energy recovers. A good week to work the recruiting trail.", style = PcType.small)
            }
            Gap()
            SmallButton("Recruiting board (${com.pocketcoach.engine.season.Recruiting.state(c).hoursLeft} hours left)", Modifier.fillMaxWidth()) { vm.go(Screen.Hub(HubTab.RECRUIT)) }
            Gap(8.dp)
            BigButton("Advance week", Modifier.fillMaxWidth(), gold = true) { vm.advanceWeek() }
            SimAheadButtons(vm, c)
        }

        if (com.pocketcoach.engine.season.News.hasShow(c)) {
            Gap(14.dp)
            PreviewShowTeaser(vm, c)
        }
        SectionLabel("Highlights")
        PcCard(Modifier.fillMaxWidth(), onClick = { vm.go(Screen.Highlights) }) {
            val top = c.topPlays.firstOrNull()
            if (top != null) {
                Text("TOP 5 PLAYS · ${c.topPlaysLabel.uppercase()}", style = PcType.label.copy(color = Pc.Gold))
                Text("No. 1: ${top.title}", style = PcType.bodyStrong, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(top.game, style = PcType.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Text("Top 5 plays of the week", style = PcType.bodyStrong)
                Text("The first show arrives after this week's games.", style = PcType.small)
            }
            Text("${c.savedHighlights.size} saved plays · tap to watch", style = PcType.small.copy(color = Pc.Muted))
        }
        SectionLabel("Season goals")
        PcCard(Modifier.fillMaxWidth()) {
            c.goals.forEach { g -> KeyValue(g.text, Goals.progress(c, g)) }
            Gap(6.dp)
            Text("Hot seat", style = PcType.small)
            Meter(c.hotSeat, color = if (c.hotSeat >= 70) Pc.Bad else if (c.hotSeat >= 45) Pc.Gold else Pc.Good)
        }
        StorylinesCard(vm, c)
        SectionLabel("News around the country")
        NewsTeaser(vm, c)
        SectionLabel("Recruiting")
        val rst = com.pocketcoach.engine.season.Recruiting.state(c)
        PcCard(Modifier.fillMaxWidth(), onClick = { vm.go(Screen.Hub(HubTab.RECRUIT)) }) {
            Text("${rst.hoursLeft} hours left this week · ${rst.prospects.count { it.committedTo == c.userTeamId && !it.transfer }} commits · class No. ${com.pocketcoach.engine.season.Recruiting.classRank(c)}", style = PcType.bodyStrong)
            rst.weekLog.take(3).forEach { Text("• $it", style = PcType.small.copy(color = Pc.Gold)) }
            Text("Tap to open your board.", style = PcType.small.copy(color = Pc.Muted))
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
        val games = c.gamesFor(c.userTeamId)
        val byes = (1..c.regularWeeks).filter { w -> games.none { it.week == w } }.toSet()
        val rows: List<Any> = ((games.map { it.week } + byes).distinct().sorted()).flatMap { w -> if (w in byes) listOf(w) else games.filter { it.week == w } }
        items(rows) { row ->
            if (row is Int) {
                Text("W$row  ·  BYE WEEK", style = PcType.label.copy(color = Pc.Muted), modifier = Modifier.padding(vertical = 6.dp))
                return@items
            }
            val g = row as com.pocketcoach.engine.season.ScheduledGame
            val oppId = g.opponentOf(c.userTeamId)
            val opp = c.info(oppId)
            val home = g.homeId == c.userTeamId
            PcCard(Modifier.fillMaxWidth(), highlight = g.week == c.week && !g.played) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (g.week <= c.regularWeeks) "W${g.week}" else if (g.week == c.regularWeeks + 1 && g.label.contains("Championship")) "CCG" else "PS", style = PcType.label, modifier = Modifier.width(40.dp))
                    TeamBadge(opp, 32.dp)
                    HGap()
                    Column(Modifier.weight(1f)) {
                        val r = c.ts(oppId)?.rank ?: 0
                        Text((if (g.neutral) "vs " else if (home) "vs " else "at ") + (if (r in 1..25) "#$r " else "") + opp.school, style = PcType.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val tag = listOf(g.rivalry, g.label).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                        if (tag.isNotBlank()) Text(tag, style = PcType.small.copy(color = if (g.rivalry.isNotBlank()) Pc.Gold else Pc.Text2))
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
                        TeamBadge(info, 30.dp)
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
        val book = c.customPlays
        BigButton(
            "My playbook", Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 10.dp),
            sub = "Draw your own plays · ${book.offense.size} offense, ${book.defense.size} defense",
        ) { vm.go(Screen.Playbook) }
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
                        com.pocketcoach.engine.season.Pros.projection(c, p)?.let { Text(it, style = PcType.small.copy(color = Pc.Gold)) }
                    }
                    Text("${p.overall}", style = PcType.headline.copy(color = Pc.Gold))
                }
            }
            c.media.storylines.filter { it.playerId == p.id && it.season == c.season }.forEach { st ->
                SectionLabel(st.kind.label)
                PcCard(Modifier.fillMaxWidth()) { st.chapters.forEach { Text("• $it", style = PcType.small) } }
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
            val legacy = com.pocketcoach.engine.season.Honors.honorsFor(c, c.userTeamId, p)
            if (legacy != null && (legacy.honors.isNotEmpty() || legacy.totals.any { it > 0 })) {
                SectionLabel("Honors and career")
                PcCard(Modifier.fillMaxWidth()) {
                    legacy.honors.forEach { Text(it, style = PcType.small.copy(color = Pc.Gold)) }
                    com.pocketcoach.engine.season.Stat.RECORDS.filter { legacy.totals[it.ordinal] > 0 }.forEach { s ->
                        KeyValue("Career ${s.label.lowercase()}", "%,d".format(legacy.totals[s.ordinal]))
                    }
                }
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
            Gap(6.dp)
            Text("Hot seat", style = PcType.small)
            Meter(c.hotSeat, color = if (c.hotSeat >= 70) Pc.Bad else if (c.hotSeat >= 45) Pc.Gold else Pc.Good)
        }
        SectionLabel("Awards & history")
        PcCard(Modifier.fillMaxWidth(), onClick = { vm.go(Screen.Honors()) }) {
            val last = com.pocketcoach.engine.season.Honors.state(c).seasons.lastOrNull()
            val heisman = last?.awards?.firstOrNull { it.award == com.pocketcoach.engine.season.Award.HEISMAN }?.winner
            Text(if (heisman != null && last != null) "${last.season} Heisman: ${heisman.name}, ${c.info(heisman.teamId).school}" else "Heisman watch, national leaders and awards night", style = PcType.bodyStrong)
            Text("Awards, All-Americans, record books, Ring of Honor and the Hall of Fame.", style = PcType.small.copy(color = Pc.Muted))
        }
        if (c.history.isNotEmpty()) {
            SectionLabel("History")
            PcCard(Modifier.fillMaxWidth()) {
                c.history.forEach { h -> KeyValue("${h.season} ${c.info(h.teamId).abbr} (${h.role.label})", "${h.wins}-${h.losses} · ${h.finish}") }
            }
        }
        SectionLabel("Trophies & history")
        PcCard(Modifier.fillMaxWidth(), onClick = { vm.go(Screen.Legacy) }) {
            val st = com.pocketcoach.engine.season.Rivalries.state(c)
            val p = com.pocketcoach.engine.season.Rivalries.program(c, c.userTeamId)
            val held = st.series.count { it.trophy.isNotEmpty() && it.holder == c.userTeamId } + st.groups.count { it.holder == c.userTeamId }
            if (p != null) KeyValue(if (p.allTime) "All-time record" else "Record since ${p.firstSeason}", p.record)
            KeyValue("Trophies in the case", "$held")
            KeyValue("Your career trophy wins", "${st.trophyCase.size}")
            Text("Tap for the trophy case, rivalry series records, streaks and program history.", style = PcType.small.copy(color = Pc.Muted))
        }
        SectionLabel("Settings")
        PcCard(Modifier.fillMaxWidth()) {
            ToggleRow("Vibration", c.settings.vibration) { on -> vm.update { it.settings.vibration = on } }
            ToggleRow("Staff advice during games", c.settings.advice) { on -> vm.update { it.settings.advice = on } }
            ToggleRow("Fast play animation", c.settings.playSpeedFast) { on -> vm.update { it.settings.playSpeedFast = on } }
            ToggleRow("Crowd and band sound", c.settings.sound) { on -> vm.update { it.settings.sound = on } }
            Text("Crowd volume", style = PcType.small)
            Slider(value = c.settings.crowdVolume / 100f, onValueChange = { f -> vm.update { it.settings.crowdVolume = (f * 100).toInt() } },
                colors = SliderDefaults.colors(thumbColor = Pc.Gold, activeTrackColor = Pc.Gold))
            Text("Band volume", style = PcType.small)
            Slider(value = c.settings.bandVolume / 100f, onValueChange = { f -> vm.update { it.settings.bandVolume = (f * 100).toInt() } },
                colors = SliderDefaults.colors(thumbColor = Pc.Gold, activeTrackColor = Pc.Gold))
            Gap(6.dp)
            Text("Playoff format", style = PcType.small)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                listOf(0 to "Real", 4 to "4", 12 to "12", 24 to "24").forEach { (n, label) ->
                    MiniChip(label, c.settings.playoffSize == n, Modifier.weight(1f)) { vm.update { it.settings.playoffSize = n } }
                }
            }
            Text("Real = what the sport uses that year: 12 teams in 2026, 24 teams from 2027.", style = PcType.small.copy(color = Pc.Muted))
            SimStopSettings(vm, c)
        }
        SectionLabel("Your players in the NFL")
        PcCard(Modifier.fillMaxWidth(), onClick = { vm.go(Screen.Pros()) }) {
            val pros = com.pocketcoach.engine.season.Pros.alumni(c)
            KeyValue("Active NFL players", "${pros.count { it.active }}")
            KeyValue("Coached by you", "${pros.count { it.coached }}")
            c.pros.lastSeason?.let { KeyValue("Super Bowl ${it.year}", com.pocketcoach.engine.season.Pros.teamName(it.champion)) }
            Text("Tap for draft history, pro careers and alumni who came home.", style = PcType.small.copy(color = Pc.Muted))
        }
        SectionLabel("Coach's clinic")
        PcCard(Modifier.fillMaxWidth(), onClick = { vm.go(Screen.Clinic(Screen.Hub(HubTab.CAREER))) }) {
            Text("${vm.clinic.doneCount} of ${vm.clinic.total} lessons finished", style = PcType.bodyStrong)
            Text("Lessons on every system, plus film-room reps for reading defenses.", style = PcType.small.copy(color = Pc.Muted))
        }
        SectionLabel("Text and colors")
        AccessibilityCard(vm)
        SectionLabel("Coaching staff")
        PcCard(Modifier.fillMaxWidth(), onClick = { vm.go(Screen.Staff) }) {
            c.staff.sortedBy { it.role.ordinal }.forEach { co -> KeyValue("${co.role.label}: ${co.name}", "calling ${co.calling}") }
            Text("Tap to see your staff${if (c.role == com.pocketcoach.engine.model.Role.HC) " and hire coordinators" else ""}.", style = PcType.small.copy(color = Pc.Muted))
        }
        SectionLabel("Facilities")
        PcCard(Modifier.fillMaxWidth(), onClick = { vm.go(Screen.Facilities) }) {
            Text(facilitiesLine(c), style = PcType.bodyStrong)
            Text("Tap to see your weight room, training room, indoor facility, football building and stadium${if (c.role == com.pocketcoach.engine.model.Role.HC) ", and fund upgrades" else ""}.", style = PcType.small.copy(color = Pc.Muted))
        }
        SectionLabel("Save")
        if (!confirmDelete) {
            SmallButton("Switch save file (slot ${vm.slot})", Modifier.fillMaxWidth()) { vm.toTitle() }
            Gap(6.dp)
            BackupToFileButton(vm, "PocketCoach-${c.userTeam.abbr}-${c.season}.json")
            Text("Saves are also backed up to your Google account automatically, if backup is on in your phone's settings.",
                style = PcType.small.copy(color = Pc.Muted), modifier = Modifier.padding(vertical = 4.dp))
            Gap(6.dp)
            SmallButton("Delete this career", Modifier.fillMaxWidth()) { confirmDelete = true }
        } else {
            PcCard(Modifier.fillMaxWidth(), highlight = true) {
                Text("Delete this career for good? This can't be undone.", style = PcType.bodyStrong)
                Gap(8.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallButton("Keep it", Modifier.weight(1f)) { confirmDelete = false }
                    SmallButton("Delete", Modifier.weight(1f)) { vm.deleteSlot(vm.slot) }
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
