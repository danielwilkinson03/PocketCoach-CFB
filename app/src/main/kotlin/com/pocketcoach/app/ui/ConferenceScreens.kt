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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.HubTab
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.MoveStatus
import com.pocketcoach.engine.season.RealignMode
import com.pocketcoach.engine.season.RealignMove
import com.pocketcoach.engine.season.Realignment

/** Conference realignment: coming moves (with a veto), past moves, every league's lineup and the setting. */
@Composable
fun ConferencesScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    ConferencesContent(c, onBack = { vm.go(Screen.Hub(HubTab.CAREER)) }, update = { vm.update(it) })
}

/** The Conferences screen's content (also drawn by the screenshot tests). */
@Composable
fun ConferencesContent(c: Career, onBack: () -> Unit, update: ((Career) -> Unit) -> Unit) {
    var league by rememberSaveable { mutableStateOf(c.userTeam.conference) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Conferences", onBack = onBack, subtitle = "Realignment over the years")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            Realignment.userInvite(c)?.let { m -> InviteCard(update, c, m) }
            val coming = Realignment.pending(c).filter { it.teamId != c.userTeamId || it.status == MoveStatus.VETOED }
            SectionLabel("Coming moves")
            PcCard(Modifier.fillMaxWidth()) {
                if (c.settings.realignment == RealignMode.OFF) Text("Realignment is off: every school stays where it is.", style = FoType.small)
                else if (coming.isEmpty()) Text("No moves announced. Leagues may make offers at the end of the season.", style = FoType.small)
                coming.forEachIndexed { i, m ->
                    if (i > 0) Hairline(Fo.LineSoft)
                    MoveRow(update, c, m)
                }
            }
            SectionLabel("Leagues")
            val leagues = c.teamInfo.map { it.conference }.distinct().sorted()
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                leagues.take(6).forEach { l -> MiniChip(short(l), league == l, Modifier.weight(1f)) { league = l } }
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                leagues.drop(6).forEach { l -> MiniChip(short(l), league == l, Modifier.weight(1f)) { league = l } }
            }
            LeagueCard(c, league)
            val done = Realignment.done(c)
            if (done.isNotEmpty()) {
                SectionLabel("Moves so far")
                PcCard(Modifier.fillMaxWidth()) {
                    done.forEach { m -> KeyValue("${m.season} ${c.info(m.teamId).school}", "${m.from} to ${m.to}") }
                }
            }
            SectionLabel("Setting")
            PcCard(Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                    RealignMode.entries.forEach { mode ->
                        MiniChip(mode.label, c.settings.realignment == mode, Modifier.weight(1f)) { update { it.settings.realignment = mode } }
                    }
                }
                Text(c.settings.realignment.blurb, style = FoType.small.copy(color = Fo.Muted))
            }
            Gap(20.dp)
        }
    }
}

private fun short(l: String) = when (l) {
    "Mountain West" -> "MWC"; "Conference USA" -> "CUSA"; "Independent" -> "Ind."; "American" -> "AAC"; else -> l
}

@Composable
private fun InviteCard(update: ((Career) -> Unit) -> Unit, c: Career, m: RealignMove) {
    SectionLabel("Your school")
    PcCard(Modifier.fillMaxWidth()) {
        Text(if (m.real) "${c.userTeam.school} is moving to the ${m.to}" else "The ${m.to} has invited ${c.userTeam.school}", style = FoType.bodyStrong)
        Text("Starts in ${m.season}. ${m.reason}", style = FoType.small)
        Text("A richer league means more NIL money and a bigger draw for recruits, but tougher league games.", style = FoType.small.copy(color = Fo.Muted))
        Gap(6.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton("Accept", Modifier.weight(1f), selected = m.status == MoveStatus.PENDING) { update { Realignment.setVeto(it, m, false) } }
            SmallButton(if (m.real) "Veto" else "Decline", Modifier.weight(1f), selected = m.status == MoveStatus.VETOED) { update { Realignment.setVeto(it, m, true) } }
        }
    }
}

@Composable
private fun MoveRow(update: ((Career) -> Unit) -> Unit, c: Career, m: RealignMove) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("${c.info(m.teamId).school}: ${m.from} to ${m.to}", style = FoType.bodyStrong)
            Text("${m.season}${if (m.real) " · real move" else ""}${if (m.status == MoveStatus.VETOED) " · vetoed" else ""}", style = FoType.small.copy(color = if (m.status == MoveStatus.VETOED) Fo.Bad else Fo.Muted))
            if (m.reason.isNotBlank()) Text(m.reason, style = FoType.small.copy(color = Fo.Muted))
        }
        HGap(8.dp)
        val vetoed = m.status == MoveStatus.VETOED
        SmallButton(if (vetoed) "Allow" else "Veto") { update { Realignment.setVeto(it, m, !vetoed) } }
    }
}

@Composable
private fun LeagueCard(c: Career, league: String) {
    val members = c.teamInfo.filter { it.conference == league && c.ts(it.id) != null }.sortedBy { it.school }
    val next = Realignment.futureMembers(c, league)
    PcCard(Modifier.fillMaxWidth()) {
        KeyValue("Schools now", "${members.size}")
        if (next.size != members.size) KeyValue("After announced moves", "${next.size}")
        if (league != "Independent") KeyValue("Yearly payout per school", "about $${fmt(Realignment.payout(league))} million")
        Gap(4.dp)
        Text(members.joinToString(", ") { it.school }, style = FoType.small)
    }
}

private fun fmt(d: Double) = if (d % 1.0 == 0.0) d.toInt().toString() else d.toString()
