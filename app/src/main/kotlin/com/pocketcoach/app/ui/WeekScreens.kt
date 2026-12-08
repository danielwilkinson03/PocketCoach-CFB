package com.pocketcoach.app.ui

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import com.pocketcoach.engine.season.Career
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.injuryStatus
import com.pocketcoach.engine.model.PositionGroup
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.Focus
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.Intensity
import com.pocketcoach.engine.season.WeekPlanner
import com.pocketcoach.engine.sim.PlayMode

private val Days = listOf("Mon", "Tue", "Wed", "Thu")

private fun intensityColor(i: Intensity) = when (i) {
    Intensity.REST -> Color(0xFF3A4A70)
    Intensity.LIGHT -> Color(0xFF2E8A47)
    Intensity.NORMAL -> Color(0xFFB08A1E)
    Intensity.HARD -> Color(0xFFB0353A)
}

@Composable
fun PracticeScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val canSet = WeekPlanner.canSetIntensity(c.role)
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Practice", onBack = { vm.go(Screen.Hub()) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            PcCard(Modifier.fillMaxWidth()) {
                Text("Team energy on game day: ${WeekPlanner.teamEnergy(c)}", style = FoType.bodyStrong)
                Meter(WeekPlanner.teamEnergy(c), color = energyColor(WeekPlanner.teamEnergy(c)))
                Gap(6.dp)
                Text("Hard days grow players faster but tire them and risk injuries. Rest fully recovers.", style = FoType.small)
                if (!canSet) Text("As ${c.role.label}, the head coach sets practice intensity. You pick the focus and who rests.", style = FoType.small.copy(color = Fo.Gold))
            }
            SectionLabel("Plan (tap a day to change it)")
            Row(Modifier.padding(start = 64.dp)) {
                Days.forEach { Text(it, style = FoType.label, modifier = Modifier.weight(1f), textAlign = TextAlign.Center) }
                Text("Energy", style = FoType.label, modifier = Modifier.width(56.dp), textAlign = TextAlign.Center)
            }
            PositionGroup.entries.forEach { g ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (g == PositionGroup.ST) "ST" else g.label, style = FoType.bodyStrong, modifier = Modifier.width(64.dp))
                    val days = c.prep.practice[g] ?: mutableListOf()
                    days.forEachIndexed { d, inten ->
                        Box(
                            Modifier.weight(1f).height(48.dp).padding(2.dp).clip(CardShape).background(intensityColor(inten))
                                .clickable(enabled = canSet) {
                                    vm.haptics.tick()
                                    vm.update { cc -> cc.prep.practice[g]?.set(d, inten.next()); cc.prep.practiceSet = true }
                                },
                            contentAlignment = Alignment.Center,
                        ) { Text(inten.label, style = FoType.small.copy(color = Color.White)) }
                    }
                    val e = WeekPlanner.projectedEnergy(c, g)
                    Text("$e", style = FoType.bodyStrong.copy(color = energyColor(e)), modifier = Modifier.width(56.dp), textAlign = TextAlign.Center)
                }
            }
            if (canSet) {
                Gap(6.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallButton("Copy QB plan to all", Modifier.weight(1f)) {
                        vm.update { cc ->
                            val qb = cc.prep.practice[PositionGroup.QB]!!.toList()
                            PositionGroup.entries.forEach { cc.prep.practice[it] = qb.toMutableList() }
                            cc.prep.practiceSet = true
                        }
                    }
                    SmallButton("Light week", Modifier.weight(1f)) {
                        vm.update { cc ->
                            PositionGroup.entries.forEach { cc.prep.practice[it] = mutableListOf(Intensity.LIGHT, Intensity.NORMAL, Intensity.LIGHT, Intensity.REST) }
                            cc.prep.practiceSet = true
                        }
                    }
                }
            }
            SectionLabel("Focus of the week")
            Text("Players grow a little during the season (most growth comes in the offseason). A focus speeds up its groups a bit; Fundamentals spreads reps evenly.", style = FoType.small)
            Gap(4.dp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Focus.entries.forEach { f ->
                    SmallButton(f.label, selected = c.prep.focus == f) { vm.update { it.prep.focus = f; it.prep.practiceSet = true } }
                }
            }
            PracticePlansSection(vm, c)
            SectionLabel("Rest individual players")
            Text("Tap a player to rest him this week (his group still practices).", style = FoType.small)
            Gap(4.dp)
            val tired = c.roster.filter { !it.injured && WeekPlanner.controlsPosition(c.role, it.position) }
                .sortedBy { it.energy }.take(12)
            tired.forEach { p ->
                val rested = p.id in c.prep.rested
                PlayerRow(p, c, trailing = { HGap(6.dp); Text(if (rested) "RESTING" else "", style = FoType.label.copy(color = Fo.Gold)) }) {
                    vm.update { cc -> if (rested) cc.prep.rested.remove(p.id) else cc.prep.rested.add(p.id); cc.prep.practiceSet = true }
                }
                Gap(4.dp)
            }
        }
        Box(Modifier.padding(14.dp)) {
            BigButton("Done", Modifier.fillMaxWidth(), gold = true) {
                vm.update { it.prep.practiceSet = true }
                vm.go(Screen.Hub())
            }
        }
    }
}

@Composable
fun GamePlanScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val report = WeekPlanner.scoutingReport(c)
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Game plan", onBack = { vm.go(Screen.Hub()) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            SectionLabel("Scouting report")
            PcCard(Modifier.fillMaxWidth()) {
                if (report.isEmpty()) Text("Not much film on this opponent.", style = FoType.small)
                report.forEach { Text("• ${it.text}", style = FoType.body, modifier = Modifier.padding(vertical = 3.dp)) }
                Gap(4.dp)
                Text("Other habits only show up during the game. Watch the field.", style = FoType.small.copy(color = Fo.Muted))
            }
            if (com.pocketcoach.engine.season.OpponentFilm.available(c)) {
                Gap(6.dp)
                PcCard(Modifier.fillMaxWidth(), onClick = { vm.go(Screen.OpponentFilm) }) {
                    Text("FILM ROOM", style = FoType.label.copy(color = Fo.Gold))
                    Text(com.pocketcoach.engine.season.OpponentFilm.summary(c), style = FoType.bodyStrong)
                    Text("Watch their favorite calls and name what you see. Every call you spot is a small edge on game day.", style = FoType.small)
                }
            }
            SectionLabel("Prepare for up to ${com.pocketcoach.engine.season.BowlSeason.maxPlanPoints(c)}")
            Text("Each point gives a small boost when your call matches what you prepared.", style = FoType.small)
            Gap(6.dp)
            WeekPlanner.planOptions(c.role).forEach { point ->
                val on = point in c.prep.gamePlan
                val suggested = report.any { it.point == point }
                PcCard(Modifier.fillMaxWidth().padding(vertical = 3.dp), highlight = on, onClick = {
                    vm.haptics.tick()
                    vm.update { cc ->
                        if (on) cc.prep.gamePlan.remove(point)
                        else if (cc.prep.gamePlan.size < com.pocketcoach.engine.season.BowlSeason.maxPlanPoints(cc)) cc.prep.gamePlan.add(point)
                        cc.prep.planSet = true
                    }
                }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(point.label, style = FoType.bodyStrong, modifier = Modifier.weight(1f))
                        if (suggested) Text("SCOUTED", style = FoType.label.copy(color = Fo.Gold))
                    }
                }
            }
            MatchupSection(vm, c)
        }
        Box(Modifier.padding(14.dp)) {
            BigButton("Done", Modifier.fillMaxWidth(), gold = true) { vm.update { it.prep.planSet = true }; vm.go(Screen.Hub()) }
        }
    }
}

/** Key players on film and the matchup adjustments aimed at them (shadow, double, spy, chip, feed). */
@Composable
private fun MatchupSection(vm: AppViewModel, c: com.pocketcoach.engine.season.Career) {
    val teams = remember(c.week, c.season) { WeekPlanner.matchupTeams(c) } ?: return
    val (me, opp) = teams
    val keys = remember(teams) { WeekPlanner.keyPlayers(c, me, opp) }
    val staff = remember(teams) { WeekPlanner.staffMatchups(c, me, opp) }
    val chosen = if (c.prep.matchupsSet) c.prep.matchups else staff
    SectionLabel("Key players on film")
    PcCard(Modifier.fillMaxWidth()) {
        keys.forEach { k ->
            Text(k.title.uppercase(), style = FoType.label.copy(color = Fo.Muted), modifier = Modifier.padding(top = 4.dp))
            Text(k.text, style = FoType.body, modifier = Modifier.padding(bottom = 2.dp))
        }
    }
    WeekPlanner.matchupSides(c.role).forEach { side ->
        SectionLabel("Matchup adjustments: ${if (side == com.pocketcoach.engine.model.Side.OFFENSE) "offense" else "defense"} (up to ${com.pocketcoach.engine.sim.MatchupAdjustment.MAX_PER_SIDE})")
        com.pocketcoach.engine.sim.MatchupAdjustment.forSide(side).forEach { m ->
            val on = m in chosen
            val suggested = keys.any { it.suggests == m }
            val target = com.pocketcoach.engine.sim.MatchupAdjustment.target(m, me, opp)
            PcCard(Modifier.fillMaxWidth().padding(vertical = 3.dp), highlight = on, onClick = {
                vm.haptics.tick()
                vm.update { cc -> WeekPlanner.toggleMatchup(cc, m, staff) }
            }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(m.label, style = FoType.bodyStrong, modifier = Modifier.weight(1f))
                    if (suggested) Text("SCOUTED", style = FoType.label.copy(color = Fo.Gold))
                }
                if (target != null) Text(target, style = FoType.small)
                Text("Cost: ${m.cost}", style = FoType.small.copy(color = Fo.Muted))
            }
        }
    }
    Gap(4.dp)
    Text(if (c.prep.matchupsSet) "You set these. You can change them again at halftime."
        else "Your staff's picks are shown. Tap one to take over.", style = FoType.small.copy(color = Fo.Muted))
}

@Composable
fun DepthChartScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    DepthChartContent(c, vm.hubActions().let { HubActions(it.go, it.update, it.advanceWeek, it.tick, DragHandler { vm.haptics.tick() }, vm = vm) })
}

/** Position chips, the decision at the selected spot side by side, then the full order with drag handles. */
@Composable
fun DepthChartContent(c: Career, act: HubActions, initial: Position? = null) {
    val positions = Position.entries.filter { WeekPlanner.controlsPosition(c.role, it) }
    val warnings = WeekPlanner.warnings(c)
    var pos by rememberSaveable { mutableStateOf(initial ?: positions.first()) }
    var dragId by remember { mutableStateOf<Int?>(null) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Depth chart", onBack = { act.go(act.vm?.depthChartBack ?: Screen.Hub()) }, subtitle = when (c.role) { Role.OC -> "Offense"; Role.DC -> "Defense"; else -> "Offense, defense and kickers" }) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallButton("Film") { act.go(Screen.FilmRoom(Screen.DepthChart)) }
                SmallButton("Auto-fill") { act.update { WeekPlanner.bestLineup(it) } }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            positions.forEach { p -> MiniChip(p.label, pos == p, Modifier) { pos = p } }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState(), enabled = dragId == null)) {
            if (warnings.isNotEmpty()) {
                Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(PanelShape).background(Color(0xFF2A2418)).border(1.dp, Color(0xFF5A4A22), PanelShape).padding(horizontal = 12.dp, vertical = 8.dp)) {
                    warnings.take(3).forEach { w ->
                        Row(Modifier.padding(vertical = 2.dp)) {
                            Text("ISSUE", style = FoType.label.copy(color = Fo.Gold), modifier = Modifier.width(48.dp).padding(top = 2.dp))
                            Text(w, style = FoType.small.copy(color = Fo.Text))
                        }
                    }
                }
                Gap(12.dp)
            }
            val filmNotes = com.pocketcoach.engine.season.FilmGrades.depthNotes(c).filter { it.startsWith("${pos.label}:") }
            if (filmNotes.isNotEmpty()) {
                Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(PanelShape).background(Fo.Card).border(1.dp, Fo.Line, PanelShape).clickable { act.go(Screen.FilmRoom(Screen.DepthChart)) }.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    filmNotes.forEach { n ->
                        Row(Modifier.padding(vertical = 2.dp)) {
                            Text("FILM", style = FoType.label.copy(color = LocalAccent.current), modifier = Modifier.width(48.dp).padding(top = 2.dp))
                            Text(n.substringAfter(": "), style = FoType.small.copy(color = Fo.Text))
                        }
                    }
                }
                Gap(12.dp)
            }
            val starters = com.pocketcoach.engine.data.RosterGen.startersAt(pos)
            val list = WeekPlanner.ordered(c, pos)
            // The decision that matters: a hurt starter, or else the last starting spot, against the next men up.
            val hurt = list.take(starters).firstOrNull { it.injuryStatus == com.pocketcoach.engine.model.InjuryStatus.OUT }
            val cands = if (hurt != null) listOf(hurt) + list.drop(starters).filter { !it.injured }.take(2)
            else list.drop((starters - 1).coerceAtLeast(0)).take(3)
            val slot = if (hurt != null) list.indexOf(hurt) else starters - 1
            if (cands.size >= 2) {
                Panel(if (hurt != null) "Replace ${shortName(hurt.name)} (injured)" else if (starters == 1) "Starter vs backups" else "Last starting spot vs backups", Modifier.padding(horizontal = 16.dp)) {
                    val skills = positionSkills(cands.first().copy(position = pos)).map { it.first }
                    CompareGrid(
                        columns = cands.map { p -> Triple(shortName(p.name), "${p.classLabel} · ${if (p.injured) com.pocketcoach.engine.season.Injuries.tag(c, p) else "en ${WeekPlanner.projectedEnergy(c, p)}"}", p.overallAt(pos)) },
                        rows = skills.map { k -> k to cands.map { p -> positionSkills(p.copy(position = pos)).firstOrNull { it.first == k }?.second } } +
                            listOf("Energy" to cands.map { p -> if (p.injured) 0 else WeekPlanner.projectedEnergy(c, p) }) +
                            // Season film grade, when the staff have graded him.
                            (if (cands.any { com.pocketcoach.engine.season.FilmGrades.summary(c, it.id) != null })
                                listOf("Film grade" to cands.map { p -> com.pocketcoach.engine.season.FilmGrades.summary(c, p.id)?.season }) else emptyList()),
                        picked = 0,
                    )
                    val best = cands.drop(1).filter { !it.injured }.maxByOrNull { it.overallAt(pos) }
                    if (best != null && (cands[0].injured || best.overallAt(pos) > cands[0].overallAt(pos))) {
                        Box(Modifier.padding(12.dp)) {
                            BigButton("Start ${shortName(best.name)}", Modifier.fillMaxWidth(), gold = true) {
                                act.update {
                                    // Swap: the backup takes this spot and the player he replaces drops to first backup.
                                    WeekPlanner.moveTo(it, pos, best.id, slot)
                                    WeekPlanner.moveTo(it, pos, cands[0].id, starters)
                                }
                            }
                        }
                    }
                }
                Gap(14.dp)
            }
            TableHeader("" to 0.45f, "Pos" to 0.5f, "Player" to 3f, "Morale" to 1f, "Ovr" to 0.6f, "Film" to 0.6f, end = setOf(3, 4, 5))
            DragList(c, act, pos, list, starters, dragId) { dragId = it }
            Text(
                "Hold the handle and drag to reorder. Starting the same players week after week builds position-group chemistry.",
                style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(16.dp),
            )
        }
    }
}

/** "Hollywood Smothers" -> "H. Smothers". */
fun shortName(n: String): String {
    val parts = n.split(" ")
    return if (parts.size < 2) n else parts.first().take(1) + ". " + parts.drop(1).joinToString(" ")
}

@Composable
private fun DragList(c: Career, act: HubActions, pos: Position, list: List<com.pocketcoach.engine.model.Player>, starters: Int, dragId: Int?, setDrag: (Int?) -> Unit) {
    val rowH = 53.dp
    val rowPx = with(LocalDensity.current) { rowH.toPx() }
    var dragY by remember { mutableFloatStateOf(0f) }
    // The gesture outlives recompositions, so it reads the current order (not the row index it started with).
    val latestList by rememberUpdatedState(list)
    val from = list.indexOfFirst { it.id == dragId }
    val target = if (from >= 0) (from + (dragY / rowPx).roundToInt()).coerceIn(0, list.size - 1) else -1
    list.forEachIndexed { i, p ->
        if (i == starters) {
            Text("BACKUPS", style = FoType.label, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp))
            Hairline()
        }
        val dragging = p.id == dragId
        val shift = when {
            from < 0 || dragging -> 0f
            from < target && i in (from + 1)..target -> -rowPx
            from > target && i in target until from -> rowPx
            else -> 0f
        }
        Row(
            Modifier.fillMaxWidth().height(rowH).zIndex(if (dragging) 1f else 0f)
                .graphicsLayer { translationY = if (dragging) dragY else shift; shadowElevation = if (dragging) 16f else 0f }
                .background(if (dragging) Fo.CardHi else Fo.Navy),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.width(44.dp).fillMaxHeight()
                    .pointerInput(p.id, list.size, pos) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { setDrag(p.id); dragY = 0f; act.drag?.onPick?.invoke() },
                            onDrag = { change, amount -> change.consume(); dragY += amount.y },
                            onDragEnd = {
                                val now = latestList
                                val at = now.indexOfFirst { it.id == p.id }
                                val to = if (at < 0) -1 else (at + (dragY / rowPx).roundToInt()).coerceIn(0, now.size - 1)
                                setDrag(null); dragY = 0f
                                if (at >= 0 && to != at) act.update { WeekPlanner.moveTo(it, pos, p.id, to) }
                            },
                            onDragCancel = { setDrag(null); dragY = 0f },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    repeat(3) { Box(Modifier.width(14.dp).height(1.5.dp).background(if (dragging) LocalAccent.current else Fo.Faint)) }
                }
            }
            Box(Modifier.weight(1f)) {
                PlayerRow(p, c, at = pos, trailing = { GradeText(com.pocketcoach.engine.season.FilmGrades.summary(c, p.id)?.season, Modifier.weight(0.6f)) }) {
                    act.go(Screen.PlayerDetail(p.id, Screen.DepthChart))
                }
            }
        }
    }
}

@Composable
fun LockerRoomScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Locker room", onBack = { vm.go(Screen.Hub()) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            PcCard(Modifier.fillMaxWidth()) {
                Text("Team chemistry: ${WeekPlanner.chemistryLabel(c.chemistry)}", style = FoType.bodyStrong)
                Meter(c.chemistry)
                Gap(6.dp)
                Text("High chemistry helps in close games. Low chemistry means more mistakes.", style = FoType.small)
            }
            SectionLabel("Position groups")
            PcCard(Modifier.fillMaxWidth()) {
                PositionGroup.entries.filter { it != PositionGroup.ST }.forEach { g -> KeyValue(g.label, "${WeekPlanner.groupChemistry(c, g)}") }
            }
            CaptainsSection(vm, c)
            val e = c.event
            SectionLabel("This week")
            if (e == null) {
                PcCard(Modifier.fillMaxWidth()) { Text("All quiet in the locker room.", style = FoType.body) }
            } else {
                PcCard(Modifier.fillMaxWidth(), highlight = true) {
                    Text(e.title, style = FoType.title)
                    Text(e.body, style = FoType.body)
                    Gap(8.dp)
                    e.choices.forEachIndexed { i, ch ->
                        SmallButton(ch.label, Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            vm.update { WeekPlanner.answerEvent(it, i) }
                        }
                        Text(ch.effect, style = FoType.small, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp))
                    }
                }
            }
            DisciplineSection(vm, c)
            val mentors = com.pocketcoach.engine.season.Mentoring.pairs(c)
            if (mentors.isNotEmpty()) {
                Gap(12.dp)
                Panel("Freshman mentors", trailing = "${mentors.count { it.mentor != null }} of ${mentors.size} paired") {
                    mentors.sortedWith(compareBy({ it.mentee.position.ordinal }, { -it.mentee.potential })).forEachIndexed { i, pr ->
                        val m = pr.mentor
                        PanelRow(
                            "${pr.mentee.position.label} ${pr.mentee.name}",
                            detail = if (m == null) "No veteran at his position" else "with ${m.year.label} ${m.name}${if (pr.chosen) " (your pick)" else ""}",
                            status = if (m == null) "None" else com.pocketcoach.engine.season.Mentoring.label(pr.quality),
                            statusColor = if (m == null) Fo.Muted else fitColor(pr.quality), first = i == 0,
                        ) { vm.go(Screen.PlayerDetail(pr.mentee.id, Screen.LockerRoom)) }
                    }
                }
                Text("The staff pairs every freshman with a veteran. Open a freshman to change his mentor.", style = FoType.small, modifier = Modifier.padding(top = 4.dp))
            }
            SectionLabel("Unhappy players")
            val upset = c.roster.filter { it.morale == com.pocketcoach.engine.model.Morale.UPSET }
            if (upset.isEmpty()) Text("Nobody is upset right now.", style = FoType.small)
            upset.forEach { PlayerRow(it, c); Gap(4.dp) }
            AcademicsSection(vm, c)
        }
    }
}

@Composable
fun PreGameScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    val game = c.userGameThisWeek() ?: return
    val opp = c.info(game.opponentOf(c.userTeamId))
    var mode by rememberSaveable { mutableStateOf(c.settings.defaultMode) }
    var callOff by rememberSaveable { mutableStateOf(c.settings.hcCallsOffense) }
    var callDef by rememberSaveable { mutableStateOf(c.settings.hcCallsDefense) }
    val uniformOptions = remember(c.season, c.week) { com.pocketcoach.engine.season.UniformDay.options(c, game) }
    val homeLook = remember(c.season, c.week) { com.pocketcoach.engine.season.UniformDay.homeOpponentPick(c, game) }
    var uniform by rememberSaveable(c.season, c.week) {
        mutableStateOf(com.pocketcoach.engine.season.UniformDay.defaultPick(c, game).index)
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Game day", onBack = { vm.go(Screen.Hub()) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                TeamBadge(c.userTeam, 56.dp)
                Text(if (game.homeId == c.userTeamId) "vs" else "at", style = FoType.title, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                TeamBadge(opp, 56.dp)
            }
            Gap(6.dp)
            Text("${c.userTeam.school} ${if (game.homeId == c.userTeamId) "vs" else "at"} ${gameTeamName(c, game)}", style = FoType.bodyStrong, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            val wx = remember(c.season, c.week) { com.pocketcoach.engine.season.GameDay.conditions(c, game) }
            val crowd = remember(c.season, c.week) { com.pocketcoach.engine.season.GameDay.crowd(c, game, wx) }
            val gate = remember(c.season, c.week) { com.pocketcoach.engine.season.Tickets.forecast(c, game, wx) }
            Gap(6.dp)
            ConditionsCard(wx, crowd, userHome = game.homeId == c.userTeamId, neutral = game.neutral, gate = gate)
            BigGameBanner(c, game, vm.version, null)
            RivalryBanner(c, c.userTeamId, opp.id, game.rivalry)
            CoachMatchupLine(c, opp.id) { vm.go(Screen.RivalCoach(it, Screen.PreGame)) }
            FeudEdgeCard(c, opp.id)
            SectionLabel("Uniforms")
            if (homeLook != null) {
                UniformLine(gameTeamName(c, game), homeLook)
                Text("The home team picks first. Sets too close to their jerseys are off limits.", style = FoType.small)
            } else {
                Text("You're the home team, so you pick first. ${gameTeamName(c, game)} will wear whatever contrasts with you.", style = FoType.small)
                val colorOut = remember(c.season, c.week) { com.pocketcoach.engine.season.Atmosphere.forGame(c, game).colorOut }
                if (colorOut.isNotBlank()) Text("It's your $colorOut: the fans are all wearing one color today.", style = FoType.small.copy(color = Fo.Gold))
            }
            Gap(6.dp)
            UniformPicker(uniformOptions, uniform) { uniform = it; vm.haptics.tick() }
            uniformOptions.getOrNull(uniform)?.uniform?.let { u ->
                Gap(4.dp)
                UniformLine(c.userTeam.school, u)
                if (u.alternate && homeLook == null) Text("Recruits on campus love a fresh alternate.", style = FoType.small.copy(color = Fo.Gold))
            }
            InjuryLine(vm, c, opp.id)
            SectionLabel("How much do you want to play?")
            PlayMode.entries.forEach { m ->
                PcCard(Modifier.fillMaxWidth().padding(vertical = 3.dp), highlight = mode == m, onClick = { mode = m; vm.haptics.tick() }) {
                    Text(m.label.uppercase(), style = FoType.title)
                    Text(m.blurb, style = FoType.small)
                }
            }
            if (c.role == Role.HC) {
                SectionLabel("What do you call today?")
                Text("Whatever you hand off, you still make the big decisions: 4th downs, two-point tries and timeouts.", style = FoType.small)
                Gap(6.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallButton("Offense", Modifier.weight(1f), selected = callOff) { callOff = !callOff }
                    SmallButton("Defense", Modifier.weight(1f), selected = callDef) { callDef = !callDef }
                }
                Text(
                    when {
                        callOff && callDef -> "You call both sides."
                        callOff -> "You call offense. Your DC calls defense."
                        callDef -> "You call defense. Your OC calls offense."
                        else -> "Your coordinators call plays. You watch and make the big decisions."
                    },
                    style = FoType.small.copy(color = Fo.Gold), modifier = Modifier.padding(top = 6.dp),
                )
            } else {
                Gap(10.dp)
                Text(
                    if (c.role == Role.OC) "You call the offense. The AI defensive coordinator and head coach handle the rest."
                    else "You call the defense. The AI offensive coordinator and head coach handle the rest.",
                    style = FoType.small,
                )
            }
        }
        Box(Modifier.padding(14.dp)) {
            BigButton("Kick off", Modifier.fillMaxWidth(), gold = true) { vm.startGame(mode, callOff, callDef, uniform) }
        }
    }
}

/** Discipline: the decision waiting on you, and who is suspended or ineligible. */
@Composable
private fun DisciplineSection(vm: AppViewModel, c: Career) {
    val case = c.discipline.case
    SectionLabel("Discipline")
    if (case != null) {
        PcCard(Modifier.fillMaxWidth(), highlight = true) {
            Text(case.kind.label.uppercase(), style = FoType.label)
            Text(case.title, style = FoType.title)
            Text(case.body, style = FoType.body)
            Gap(8.dp)
            case.choices.forEachIndexed { i, ch ->
                SmallButton(ch.label, Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    vm.update { com.pocketcoach.engine.season.Discipline.answer(it, i) }
                }
                Text(ch.effect, style = FoType.small, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp))
            }
            Text("Not answered by kickoff, your staff handle it the usual way.", style = FoType.small.copy(color = Fo.Muted))
        }
        Gap(6.dp)
    }
    val out = com.pocketcoach.engine.season.Discipline.unavailable(c)
    if (out.isEmpty() && case == null) {
        PcCard(Modifier.fillMaxWidth()) {
            Text("Nobody is suspended or ineligible.", style = FoType.body)
            if (c.role != Role.HC) Text("As a coordinator, the head coach handles team discipline.", style = FoType.small)
        }
    }
    out.forEach { PlayerRow(it, c) { vm.go(Screen.PlayerDetail(it.id, Screen.LockerRoom)) } }
}

/** Academics: GPAs to watch and the season's log. */
@Composable
private fun AcademicsSection(vm: AppViewModel, c: Career) {
    val watch = c.roster.filter { it.academicHold || it.gpa in 1 until com.pocketcoach.engine.season.Discipline.STUDY_HALL_GPA || (c.discipline.missedClasses[it.id] ?: 0) >= 2 }
        .sortedBy { it.gpa }
    SectionLabel("Academics")
    PcCard(Modifier.fillMaxWidth()) {
        val avg = c.roster.filter { it.gpa > 0 }.map { it.gpa }.average().takeIf { !it.isNaN() }?.toInt() ?: 0
        KeyValue("Team GPA", com.pocketcoach.engine.season.Discipline.gpaText(avg))
        KeyValue("In study hall", "${c.roster.count { com.pocketcoach.engine.season.Discipline.inStudyHall(c, it) }}")
        KeyValue("In tutoring (skip Thursday)", "${c.discipline.tutoring.size}")
        Gap(4.dp)
        Text("Minimum GPA to play: 1.80 going into year two, 1.90 into year three, 2.00 after. Fall grades post after the title games.", style = FoType.small)
    }
    if (watch.isNotEmpty()) {
        Text("Academic watch", style = FoType.bodyStrong, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
        watch.take(12).forEach { p ->
            val missed = c.discipline.missedClasses[p.id] ?: 0
            Row(
                Modifier.fillMaxWidth().clickable { vm.go(Screen.PlayerDetail(p.id, Screen.LockerRoom)) }.heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("${p.position.label} ${p.name}", style = FoType.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${p.year.label}${if (missed > 0) " · missed $missed class${if (missed == 1) "" else "es"}" else ""}${if (p.academicHold) " · ineligible" else ""}", style = FoType.small)
                }
                Text(com.pocketcoach.engine.season.Discipline.gpaText(p.gpa), style = FoType.data.copy(color = if (p.academicHold) Fo.Gold else Fo.Text))
            }
        }
    }
    val log = c.discipline.log.filter { it.season == c.season }
    if (log.isNotEmpty()) {
        Text("This season", style = FoType.bodyStrong, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
        log.take(15).forEach { Text("Wk ${it.week}: ${it.text}", style = FoType.small, modifier = Modifier.padding(vertical = 3.dp)) }
    }
}

/** Pregame: who is out on both sides, and any game-time decision still open. Opens the full injury report. */
@Composable
private fun InjuryLine(vm: AppViewModel, c: Career, oppId: String) {
    val open = com.pocketcoach.engine.season.Injuries.undecided(c)
    val starters = com.pocketcoach.engine.season.WeekTodo.injuredStarters(c)
    val oppOut = remember(c.season, c.week, oppId) { SeasonEngine.opponentReport(c, oppId).count { !it.plays && it.player.overall >= 70 } }
    Gap(8.dp)
    PcCard(Modifier.fillMaxWidth(), highlight = open.isNotEmpty(), onClick = { vm.go(Screen.InjuryReport(Screen.PreGame)) }) {
        Text("INJURY REPORT", style = FoType.label)
        Text(
            when {
                open.isNotEmpty() -> "Game-time decision: ${open.joinToString { "${it.position.label} ${it.shortName}" }}. Tap to play or sit."
                starters.isEmpty() -> "Your starters are all available."
                else -> "${starters.size} of your starters ${if (starters.size == 1) "is" else "are"} hurt."
            },
            style = FoType.body,
        )
        if (oppOut > 0) Text("${c.info(oppId).school} is missing ${oppOut} key player${if (oppOut == 1) "" else "s"}.", style = FoType.small)
    }
}

/** Team captains: who the players voted for, how steady they keep the room, and the coach's one pick a season. */
@Composable
private fun CaptainsSection(vm: AppViewModel, c: Career) {
    val caps = com.pocketcoach.engine.season.Captains.captains(c)
    val st = c.captains
    val canPick = com.pocketcoach.engine.season.Captains.canPickCaptain(c.role)
    var replacing by rememberSaveable { mutableStateOf<Int?>(null) }
    SectionLabel("Team captains")
    PcCard(Modifier.fillMaxWidth()) {
        Text("Leadership: ${com.pocketcoach.engine.season.Captains.steadinessLabel(c)}", style = FoType.bodyStrong)
        Meter((com.pocketcoach.engine.season.Captains.steadiness(c) * 100).roundToInt())
        Gap(6.dp)
        Text(
            "Your players voted these captains before the season. Steady captains soften chemistry drops after losses, " +
                "lift low chemistry a little each week, and calm one unhappy teammate a week. A hurt captain still leads." +
                    if (!canPick) " Only the head coach can replace a captain." else "",
            style = FoType.small,
        )
    }
    Gap(4.dp)
    caps.forEach { p ->
        val pct = st.votes.firstOrNull { it.playerId == p.id }?.percent
        PlayerRow(p, c, trailing = {
            Text(
                "Lead ${com.pocketcoach.engine.season.Captains.leadership(p)}",
                style = FoType.small, modifier = Modifier.padding(start = 8.dp),
            )
        }) { vm.go(Screen.PlayerDetail(p.id, Screen.LockerRoom)) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                (if (pct != null) "$pct% of the team vote" else "Your pick") + if (p.injured) " · injured, still leading" else "",
                style = FoType.small, modifier = Modifier.weight(1f),
            )
            if (canPick && !st.coachPickUsed) SmallButton(if (replacing == p.id) "Cancel" else "Replace", selected = replacing == p.id) {
                replacing = if (replacing == p.id) null else p.id
            }
        }
        if (canPick && replacing == p.id) {
            PcCard(Modifier.fillMaxWidth().padding(vertical = 4.dp), highlight = true) {
                Text("Name your own captain instead of ${p.shortName}", style = FoType.bodyStrong)
                Text(
                    "Once a season. Team chemistry drops ${com.pocketcoach.engine.season.Captains.COACH_PICK_COST}: some players wanted their vote to stand.",
                    style = FoType.small,
                )
                Gap(6.dp)
                com.pocketcoach.engine.season.Captains.coachPickOptions(c, p.id).forEach { o ->
                    SmallButton(
                        "${o.position.label} ${o.name} (${o.year.label}, lead ${com.pocketcoach.engine.season.Captains.leadership(o)})",
                        Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    ) {
                        vm.update { com.pocketcoach.engine.season.Captains.coachPick(it, p.id, o.id) }
                        replacing = null
                    }
                }
            }
        }
        Gap(4.dp)
    }
    val others = com.pocketcoach.engine.season.Captains.otherLeaders(c)
    if (others.isNotEmpty()) {
        SectionLabel("Other leaders")
        others.forEach { p ->
            PlayerRow(p, c, trailing = {
                Text("Lead ${com.pocketcoach.engine.season.Captains.leadership(p)}", style = FoType.small, modifier = Modifier.padding(start = 8.dp))
            }) { vm.go(Screen.PlayerDetail(p.id, Screen.LockerRoom)) }
        }
    }
}
