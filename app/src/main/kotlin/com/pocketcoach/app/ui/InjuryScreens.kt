package com.pocketcoach.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.model.InjuryCall
import com.pocketcoach.engine.model.InjuryStatus
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.injuryStatus
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.Injuries
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.WeekPlanner

/**
 * The week's availability report: your game-time decisions (play or sit questionable and doubtful players),
 * who is out and the head trainer's estimate, and the other team's report.
 */
@Composable
fun InjuryReportScreen(vm: AppViewModel, screen: Screen.InjuryReport = Screen.InjuryReport()) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val game = c.userGameThisWeek()
    val mine = c.roster.filter { it.injured || it.knock }.sortedWith(compareBy<Player> { it.injuryStatus.ordinal }.thenByDescending { it.overall })
    val decisions = mine.filter { Injuries.canPlayHurt(it) }
    val out = mine.filter { it.injuryStatus == InjuryStatus.OUT }
    val probable = mine.filter { it.injuryStatus == InjuryStatus.PROBABLE }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Injury report", onBack = { vm.go(screen.back) }, subtitle = "Week ${c.week}")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            Text(
                "Every team lists players as probable, questionable, doubtful or out before each game. Questionable and doubtful players can play hurt: " +
                    "slower, with a risk of making it worse. A concussion is out until the doctors clear him.",
                style = FoType.small,
            )
            SectionLabel("Game-time decisions")
            if (decisions.isEmpty()) Text("Nobody is questionable or doubtful this week.", style = FoType.small)
            decisions.forEach { p -> DecisionCard(vm, c, p); Gap(8.dp) }

            Gap(6.dp)
            if (out.isEmpty()) Text("Nobody is out.", style = FoType.small)
            if (out.isNotEmpty()) Panel("Out") {
                out.forEachIndexed { i, p ->
                    if (i > 0) Hairline(Fo.LineSoft)
                    ReportRow(p, Injuries.tag(c, p), Injuries.trainerLine(c, p)) { vm.go(Screen.PlayerDetail(p.id, screen)) }
                }
            }
            if (probable.isNotEmpty()) {
                Gap(12.dp)
                Panel("Probable") {
                    probable.forEachIndexed { i, p ->
                        if (i > 0) Hairline(Fo.LineSoft)
                        ReportRow(p, "Probable", Injuries.trainerLine(c, p)) { vm.go(Screen.PlayerDetail(p.id, screen)) }
                    }
                }
            }
            if (game != null) {
                val oppId = game.opponentOf(c.userTeamId)
                val report = SeasonEngine.opponentReport(c, oppId)
                Gap(12.dp)
                Panel("${gameTeamName(c, game, oppId)} report", trailing = if (report.isEmpty()) "Nobody listed" else null) {
                    report.take(12).forEachIndexed { i, line ->
                        if (i > 0) Hairline(Fo.LineSoft)
                        val p = line.player
                        ReportRow(p, line.status.label, "${Injuries.typeLabel(p)} · ${p.overall} overall", onClick = null)
                    }
                }
            }
        }
    }
}

@Composable
private fun DecisionCard(vm: AppViewModel, c: Career, p: Player) {
    val call = Injuries.call(c, p)
    val canDecide = WeekPlanner.controlsPosition(c.role, p.position)
    PcCard(Modifier.fillMaxWidth(), highlight = canDecide && p.id !in c.prep.injuryCalls) {
        Row {
            Text("${p.position.label}  ", style = FoType.label.copy(fontSize = 12.sp, color = Fo.Gold))
            Text(p.name, style = FoType.bodyStrong, modifier = Modifier.weight(1f))
            Text(p.injuryStatus.label, style = FoType.bodyStrong.copy(color = Fo.Gold))
        }
        Text("${p.overall} overall · ${Injuries.typeLabel(p)}", style = FoType.small)
        Gap(4.dp)
        Text(Injuries.trainerLine(c, p), style = FoType.body)
        Gap(8.dp)
        if (canDecide) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                InjuryCall.entries.forEach { opt ->
                    SmallButton(opt.label, Modifier.weight(1f), selected = call == opt) { vm.update { Injuries.setCall(it, p.id, opt) } }
                }
            }
            Gap(4.dp)
        }
        val lean = if (Injuries.trainersClear(c, p)) "The trainers lean toward letting him play." else "The trainers lean toward sitting him."
        Text(
            when {
                !canDecide -> "The head coach decides on this player. $lean"
                call == InjuryCall.TRAINERS -> lean
                call == InjuryCall.PLAY -> "He plays at about ${(Injuries.playingShape(p.injuryStatus) * 100).toInt()}%, with a ${(Injuries.aggravateChance(p.injuryStatus) * 100).toInt()}% or so chance of a setback."
                else -> "He rests. He should be back to full speed next week."
            },
            style = FoType.small.copy(color = Fo.Muted),
        )
    }
}

@Composable
private fun ReportRow(p: Player, tag: String, detail: String, onClick: (() -> Unit)?) {
    Column(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row {
            Text(p.position.label, style = FoType.label.copy(fontSize = 12.sp, color = Fo.Muted), modifier = Modifier.width(36.dp))
            Text(p.name, style = FoType.bodyStrong, modifier = Modifier.weight(1f))
            Text(tag, style = FoType.small.copy(color = if (tag == "Probable") Fo.Text2 else Fo.Gold))
        }
        Text(detail, style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(start = 36.dp))
    }
}

