package com.pocketcoach.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.HateWeekApproach
import com.pocketcoach.engine.season.RivalryWeek

/**
 * Week hub card: a countdown to your next rivalry game all season; in rivalry week, the hate-week card
 * with the talk around the game and your approach.
 */
@Composable
fun RivalryCountdownCard(c: Career, version: Int, act: HubActions) {
    val cd = remember(version, c.season, c.week) { RivalryWeek.next(c) } ?: return
    val opp = c.info(cd.opponentId)
    if (!cd.thisWeek) {
        Panel("Rivalry countdown", trailing = "Series", onTrailing = { act.go(Screen.RivalryWeek()) }) {
            PanelRow(
                "${RivalryWeek.countdownText(cd)} to the ${cd.game.rivalry}",
                "${if (cd.game.homeId == c.userTeamId) "vs" else "at"} ${opp.school} · ${if (cd.weeks == 1) "next week" else "in ${cd.weeks} weeks"}",
                first = true,
            ) { act.go(Screen.RivalryWeek()) }
        }
        return
    }
    val b = remember(version, c.season, c.week) { RivalryWeek.buildup(c, cd) } ?: return
    val pick = RivalryWeek.approach(c)
    Panel("Hate week · ${RivalryWeek.countdownText(cd)} to kickoff", highlight = true, trailing = "History", onTrailing = { act.go(Screen.RivalryWeek()) }) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(b.name.uppercase(), style = FoType.title.copy(fontSize = 16.sp, color = Fo.Gold))
            b.holderLine?.let { Text(it, style = FoType.small.copy(color = Fo.Gold)) }
            b.seriesLine?.let { Text(it, style = FoType.small) }
            b.storylines.take(2).forEach { Text("• $it", style = FoType.small.copy(fontSize = 13.sp)) }
        }
        ApproachRows(c, pick) { a -> act.update { RivalryWeek.choose(it, a) } }
    }
}

@Composable
private fun ApproachRows(c: Career, pick: HateWeekApproach?, onPick: (HateWeekApproach) -> Unit) {
    val open = RivalryWeek.canChoose(c) && pick == null
    HateWeekApproach.entries.forEach { a ->
        PanelRow(
            a.label, a.blurb,
            status = when { pick == a -> "Chosen"; open -> "Pick"; else -> null },
            statusColor = if (pick == a) Fo.Good else Fo.Text2,
            onClick = if (open) ({ onPick(a) }) else null,
        )
    }
    if (pick == null && !open) PanelRow("Kickoff has passed", "Your staff kept it business as usual.")
}

/** The full rivalry-week page: countdown, series history, past meetings, the week's storylines and your approach. */
@Composable
fun RivalryWeekScreen(vm: AppViewModel, back: Screen) {
    val c = vm.career ?: return
    val v = vm.version
    val cd = remember(v, c.season, c.week) { RivalryWeek.next(c) }
    val b = remember(v, c.season, c.week) { cd?.let { RivalryWeek.buildup(c, it) } }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(b?.name ?: "Rivalry week", onBack = { vm.go(back) }, subtitle = cd?.let { "${RivalryWeek.countdownText(it)} to kickoff" })
        if (cd == null || b == null) {
            Column(Modifier.padding(16.dp)) { Text("No rivalry game left on this season's schedule.", style = FoType.body) }
            return@Column
        }
        val us = c.userTeamId
        val them = cd.opponentId
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Panel("The game") {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TeamBadge(c.userTeam, 24.dp); HGap(8.dp)
                        Text("${if (cd.game.homeId == us) "vs" else if (cd.game.neutral) "vs" else "at"} ${c.info(them).school}", style = FoType.title.copy(fontSize = 15.sp), modifier = Modifier.weight(1f))
                        TeamBadge(c.info(them), 24.dp)
                    }
                    Gap(4.dp)
                    Text(if (cd.thisWeek) "This Saturday" else "${RivalryWeek.countdownText(cd)} away · week ${cd.game.week}", style = FoType.small)
                    RivalryBanner(c, us, them, "")
                }
            }
            if (b.facts.isNotEmpty()) Panel("The series") {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) { b.facts.forEach { (k, value) -> KeyValue(k, value) } }
            }
            Panel("Past meetings", trailing = if (b.meetings.isEmpty()) null else "${minOf(10, b.meetings.size)} most recent") {
                if (b.meetings.isEmpty()) PanelRow("No meetings on record yet", "This series starts counting with your games.", first = true)
                b.meetings.take(10).forEachIndexed { i, m ->
                    val won = m.winnerId == us
                    PanelRow(
                        "${m.season}", RivalryWeek.meetingText(c, m, us, them),
                        status = if (won) "W" else "L", statusColor = if (won) Fo.Good else Fo.Bad, first = i == 0,
                    )
                }
            }
            if (cd.thisWeek) {
                Panel("Hate week talk") {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        b.storylines.forEach { Text("• $it", style = FoType.body.copy(fontSize = 14.sp), maxLines = 4, overflow = TextOverflow.Ellipsis) }
                    }
                }
                Panel("How you handle the week") {
                    ApproachRows(c, RivalryWeek.approach(c)) { a -> vm.update { RivalryWeek.choose(it, a) } }
                }
            } else {
                Panel("Hate week") {
                    PanelRow("Coming in week ${cd.game.week}", "The week of the game: storylines in the news, a segment on the preview show, the rivalry question at the podium, and how you handle the week.", first = true)
                }
            }
            Gap(12.dp)
        }
    }
}
