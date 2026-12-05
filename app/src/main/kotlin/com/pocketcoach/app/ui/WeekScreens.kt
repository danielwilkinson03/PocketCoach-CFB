package com.pocketcoach.app.ui

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import com.pocketcoach.engine.model.PositionGroup
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.Focus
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
                Text("Team energy on game day: ${WeekPlanner.teamEnergy(c)}", style = PcType.bodyStrong)
                Meter(WeekPlanner.teamEnergy(c), color = energyColor(WeekPlanner.teamEnergy(c)))
                Gap(6.dp)
                Text("Hard days grow players faster but tire them and risk injuries. Rest fully recovers.", style = PcType.small)
                if (!canSet) Text("As ${c.role.label}, the head coach sets practice intensity. You pick the focus and who rests.", style = PcType.small.copy(color = Pc.Gold))
            }
            SectionLabel("Plan (tap a day to change it)")
            Row(Modifier.padding(start = 64.dp)) {
                Days.forEach { Text(it, style = PcType.label, modifier = Modifier.weight(1f), textAlign = TextAlign.Center) }
                Text("Energy", style = PcType.label, modifier = Modifier.width(56.dp), textAlign = TextAlign.Center)
            }
            PositionGroup.entries.forEach { g ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (g == PositionGroup.ST) "ST" else g.label, style = PcType.bodyStrong, modifier = Modifier.width(64.dp))
                    val days = c.prep.practice[g] ?: mutableListOf()
                    days.forEachIndexed { d, inten ->
                        Box(
                            Modifier.weight(1f).height(48.dp).padding(2.dp).clip(CardShape).background(intensityColor(inten))
                                .clickable(enabled = canSet) {
                                    vm.haptics.tick()
                                    vm.update { cc -> cc.prep.practice[g]?.set(d, inten.next()); cc.prep.practiceSet = true }
                                },
                            contentAlignment = Alignment.Center,
                        ) { Text(inten.label, style = PcType.small.copy(color = Color.White)) }
                    }
                    val e = WeekPlanner.projectedEnergy(c, g)
                    Text("$e", style = PcType.bodyStrong.copy(color = energyColor(e)), modifier = Modifier.width(56.dp), textAlign = TextAlign.Center)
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
            Text("Players grow a little during the season (most growth comes in the offseason). A focus speeds up its groups a bit; Fundamentals spreads reps evenly.", style = PcType.small)
            Gap(4.dp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Focus.entries.forEach { f ->
                    SmallButton(f.label, selected = c.prep.focus == f) { vm.update { it.prep.focus = f; it.prep.practiceSet = true } }
                }
            }
            PracticePlansSection(vm, c)
            SectionLabel("Rest individual players")
            Text("Tap a player to rest him this week (his group still practices).", style = PcType.small)
            Gap(4.dp)
            val tired = c.roster.filter { !it.injured && WeekPlanner.controlsPosition(c.role, it.position) }
                .sortedBy { it.energy }.take(12)
            tired.forEach { p ->
                val rested = p.id in c.prep.rested
                PlayerRow(p, c, trailing = { HGap(6.dp); Text(if (rested) "RESTING" else "", style = PcType.label.copy(color = Pc.Gold)) }) {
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
                if (report.isEmpty()) Text("Not much film on this opponent.", style = PcType.small)
                report.forEach { Text("• ${it.text}", style = PcType.body, modifier = Modifier.padding(vertical = 3.dp)) }
                Gap(4.dp)
                Text("Other habits only show up during the game. Watch the field.", style = PcType.small.copy(color = Pc.Muted))
            }
            SectionLabel("Prepare for up to ${WeekPlanner.MAX_PLAN_POINTS}")
            Text("Each point gives a small boost when your call matches what you prepared.", style = PcType.small)
            Gap(6.dp)
            WeekPlanner.planOptions(c.role).forEach { point ->
                val on = point in c.prep.gamePlan
                val suggested = report.any { it.point == point }
                PcCard(Modifier.fillMaxWidth().padding(vertical = 3.dp), highlight = on, onClick = {
                    vm.haptics.tick()
                    vm.update { cc ->
                        if (on) cc.prep.gamePlan.remove(point)
                        else if (cc.prep.gamePlan.size < WeekPlanner.MAX_PLAN_POINTS) cc.prep.gamePlan.add(point)
                        cc.prep.planSet = true
                    }
                }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(point.label, style = PcType.bodyStrong, modifier = Modifier.weight(1f))
                        if (suggested) Text("SCOUTED", style = PcType.label.copy(color = Pc.Gold))
                    }
                }
            }
        }
        Box(Modifier.padding(14.dp)) {
            BigButton("Done", Modifier.fillMaxWidth(), gold = true) { vm.update { it.prep.planSet = true }; vm.go(Screen.Hub()) }
        }
    }
}

@Composable
fun DepthChartScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val positions = Position.entries.filter { WeekPlanner.controlsPosition(c.role, it) }
    var pos by rememberSaveable { mutableStateOf(positions.first()) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Depth chart", onBack = { vm.go(Screen.Hub()) }) {
            SmallButton("Best lineup") { vm.update { WeekPlanner.bestLineup(it) } }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            positions.forEach { p -> SmallButton(p.label, selected = pos == p) { pos = p } }
        }
        WeekPlanner.warnings(c).take(3).forEach { Text("⚠ $it", style = PcType.small.copy(color = Pc.Gold), modifier = Modifier.padding(horizontal = 14.dp)) }
        val starters = com.pocketcoach.engine.data.RosterGen.startersAt(pos)
        val list = WeekPlanner.ordered(c, pos)
        val rowH = 68.dp
        val rowPx = with(LocalDensity.current) { rowH.toPx() }
        var dragId by remember { mutableStateOf<Int?>(null) }
        var dragY by remember { mutableFloatStateOf(0f) }
        Text("Hold ≡ and drag to reorder. Top ${starters} start.", style = PcType.small.copy(color = Pc.Muted), modifier = Modifier.padding(horizontal = 14.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState(), enabled = dragId == null).padding(horizontal = 14.dp, vertical = 6.dp)) {
            val from = list.indexOfFirst { it.id == dragId }
            val target = if (from >= 0) (from + (dragY / rowPx).roundToInt()).coerceIn(0, list.size - 1) else -1
            list.forEachIndexed { i, p ->
                if (i == starters) Text("BACKUPS", style = PcType.label, modifier = Modifier.padding(vertical = 4.dp))
                val dragging = p.id == dragId
                // Rows between the dragged row and its target slide over to make room.
                val shift = when {
                    from < 0 || dragging -> 0f
                    from < target && i in (from + 1)..target -> -rowPx
                    from > target && i in target until from -> rowPx
                    else -> 0f
                }
                Box(
                    Modifier.fillMaxWidth().height(rowH).zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer { translationY = if (dragging) dragY else shift; shadowElevation = if (dragging) 16f else 0f }
                        .padding(vertical = 2.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(width = 40.dp, height = 60.dp).clip(CardShape).background(if (dragging) Pc.Gold else Pc.CardHi)
                                .pointerInput(p.id, list.size) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { dragId = p.id; dragY = 0f; vm.haptics.tick() },
                                        onDrag = { change, amount -> change.consume(); dragY += amount.y },
                                        onDragEnd = {
                                            val to = (i + (dragY / rowPx).roundToInt()).coerceIn(0, list.size - 1)
                                            dragId = null; dragY = 0f
                                            if (to != i) vm.update { WeekPlanner.moveTo(it, pos, p.id, to) }
                                        },
                                        onDragCancel = { dragId = null; dragY = 0f },
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) { Text("≡", style = PcType.title.copy(color = if (dragging) Pc.NavyDark else Pc.Text2)) }
                        HGap(6.dp)
                        Box(Modifier.weight(1f)) {
                            PlayerRow(p, c) { vm.go(Screen.PlayerDetail(p.id, Screen.DepthChart)) }
                        }
                    }
                }
            }
        }
        Text("Starting the same players week after week builds position-group chemistry.", style = PcType.small, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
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
                Text("Team chemistry: ${WeekPlanner.chemistryLabel(c.chemistry)}", style = PcType.bodyStrong)
                Meter(c.chemistry)
                Gap(6.dp)
                Text("High chemistry helps in close games. Low chemistry means more mistakes.", style = PcType.small)
            }
            SectionLabel("Position groups")
            PcCard(Modifier.fillMaxWidth()) {
                PositionGroup.entries.filter { it != PositionGroup.ST }.forEach { g -> KeyValue(g.label, "${WeekPlanner.groupChemistry(c, g)}") }
            }
            val e = c.event
            SectionLabel("This week")
            if (e == null) {
                PcCard(Modifier.fillMaxWidth()) { Text("All quiet in the locker room.", style = PcType.body) }
            } else {
                PcCard(Modifier.fillMaxWidth(), highlight = true) {
                    Text(e.title, style = PcType.title)
                    Text(e.body, style = PcType.body)
                    Gap(8.dp)
                    e.choices.forEachIndexed { i, ch ->
                        SmallButton(ch.label, Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            vm.update { WeekPlanner.answerEvent(it, i) }
                        }
                        Text(ch.effect, style = PcType.small, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp))
                    }
                }
            }
            SectionLabel("Unhappy players")
            val upset = c.roster.filter { it.morale == com.pocketcoach.engine.model.Morale.UPSET }
            if (upset.isEmpty()) Text("Nobody is upset right now.", style = PcType.small)
            upset.forEach { PlayerRow(it, c); Gap(4.dp) }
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
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Game day", onBack = { vm.go(Screen.Hub()) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                TeamBadge(c.userTeam, 56.dp)
                Text(if (game.homeId == c.userTeamId) "vs" else "at", style = PcType.title, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                TeamBadge(opp, 56.dp)
            }
            Gap(6.dp)
            Text("${c.userTeam.school} ${if (game.homeId == c.userTeamId) "vs" else "at"} ${opp.school}", style = PcType.bodyStrong, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            val wx = remember(c.season, c.week) { com.pocketcoach.engine.season.GameDay.conditions(c, game) }
            val crowd = remember(c.season, c.week) { com.pocketcoach.engine.season.GameDay.crowd(c, game, wx) }
            Gap(6.dp)
            ConditionsCard(wx, crowd, userHome = game.homeId == c.userTeamId, neutral = game.neutral)
            RivalryBanner(c, c.userTeamId, opp.id, game.rivalry)
            SectionLabel("How much do you want to play?")
            PlayMode.entries.forEach { m ->
                PcCard(Modifier.fillMaxWidth().padding(vertical = 3.dp), highlight = mode == m, onClick = { mode = m; vm.haptics.tick() }) {
                    Text(m.label.uppercase(), style = PcType.title)
                    Text(m.blurb, style = PcType.small)
                }
            }
            if (c.role == Role.HC) {
                SectionLabel("What do you call today?")
                Text("Whatever you hand off, you still make the big decisions: 4th downs, two-point tries and timeouts.", style = PcType.small)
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
                    style = PcType.small.copy(color = Pc.Gold), modifier = Modifier.padding(top = 6.dp),
                )
            } else {
                Gap(10.dp)
                Text(
                    if (c.role == Role.OC) "You call the offense. The AI defensive coordinator and head coach handle the rest."
                    else "You call the defense. The AI offensive coordinator and head coach handle the rest.",
                    style = PcType.small,
                )
            }
        }
        Box(Modifier.padding(14.dp)) {
            BigButton("Kick off", Modifier.fillMaxWidth(), gold = true) { vm.startGame(mode, callOff, callDef) }
        }
    }
}
