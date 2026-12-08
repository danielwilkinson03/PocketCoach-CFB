package com.pocketcoach.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.HubTab
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.HeadCoach
import com.pocketcoach.engine.season.RivalCoaches

/** Feud meter color: calm green, cool gold, heated and bitter red. */
private fun heatColor(heat: Int): Color = when {
    heat >= RivalCoaches.HEATED -> Fo.Bad
    heat >= 20 -> Fo.Gold
    else -> Fo.Good
}

/** "Coach Ray Holt (Fiery) · Heated · you're 2-1 vs him" under the opponent on the week and pregame screens. Tap for his page. */
@Composable
fun CoachMatchupLine(c: Career, oppId: String, onOpen: (Int) -> Unit) {
    val h = RivalCoaches.coachAt(c, oppId) ?: return
    val line = RivalCoaches.matchupLine(c, oppId) ?: return
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable { onOpen(h.id) }.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(line, style = FoType.small.copy(color = if (h.heat >= RivalCoaches.HEATED) Fo.Bad else Fo.Text2), modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("›", style = FoType.title.copy(color = Fo.Muted))
    }
}

/** The feud's extra edge before kickoff, when there is one. */
@Composable
fun FeudEdgeCard(c: Career, oppId: String) {
    val e = RivalCoaches.edge(c, oppId) ?: return
    PcCard(Modifier.fillMaxWidth().padding(vertical = 4.dp), highlight = true) {
        Text("${RivalCoaches.heatLabel(e.coach.heat).uppercase()} WITH ${e.coach.name.uppercase()}", style = FoType.label.copy(color = Fo.Bad))
        Text(e.line, style = FoType.small)
    }
}

/** The handshake after your latest game, on the week tab until the next game is played. */
@Composable
fun HandshakeCard(c: Career) {
    val st = c.coaches
    if (st.handshake.isBlank() || st.handshakeGame / 100 != c.season || st.handshakeGame % 100 < c.week - 2) return
    PcCard(Modifier.fillMaxWidth()) {
        Text("POSTGAME HANDSHAKE", style = FoType.label)
        Text(st.handshake, style = FoType.small)
    }
}

private enum class CoachTab(val label: String) { FEUDS("Your rivals"), CONFERENCE("Conference"), CAROUSEL("Carousel") }

/** Every computer head coach: your feuds, your conference's coaches and the latest coaching carousel. */
@Composable
fun RivalCoachesScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    var tab by rememberSaveable { mutableStateOf(CoachTab.FEUDS) }
    val back = Screen.Hub(HubTab.CAREER)
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Rival coaches", onBack = { vm.go(back) })
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CoachTab.entries.forEach { t -> MiniChip(t.label, tab == t, Modifier.weight(1f)) { tab = t } }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            val open = { h: HeadCoach -> vm.go(Screen.RivalCoach(h.id, Screen.RivalCoaches)) }
            when (tab) {
                CoachTab.FEUDS -> {
                    val list = RivalCoaches.feuds(c)
                    if (list.isEmpty()) {
                        Gap(8.dp)
                        Text("No history with any head coach yet. Every game you play adds to your record against the man on the other sideline, and some games start feuds.", style = FoType.small)
                    }
                    list.forEach { h -> CoachRow(c, h) { open(h) } }
                }
                CoachTab.CONFERENCE -> {
                    val conf = c.userTeam.conference
                    val list = RivalCoaches.state(c).coaches.filter { it.active && it.teamId != c.userTeamId && c.info(it.teamId).conference == conf }
                        .sortedByDescending { c.ts(it.teamId)?.prestige ?: 0 }
                    SectionLabel("$conf head coaches")
                    list.forEach { h -> CoachRow(c, h) { open(h) } }
                }
                CoachTab.CAROUSEL -> {
                    val moves = RivalCoaches.state(c).carousel
                    SectionLabel("Latest coaching carousel")
                    PcCard(Modifier.fillMaxWidth()) {
                        if (moves.isEmpty()) Text("Firings, retirements and hires show up here at the end of each season.", style = FoType.small)
                        moves.forEach { Text(it, style = FoType.small, modifier = Modifier.padding(vertical = 3.dp)) }
                    }
                }
            }
            Gap(20.dp)
        }
    }
}

@Composable
private fun CoachRow(c: Career, h: HeadCoach, onClick: () -> Unit) {
    PcCard(Modifier.fillMaxWidth().padding(vertical = 3.dp), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (h.teamId.isNotEmpty()) { TeamBadge(c.info(h.teamId), 28.dp); HGap(8.dp) }
            Column(Modifier.weight(1f)) {
                Text(h.name, style = FoType.bodyStrong)
                Text("${if (h.teamId.isEmpty()) "Out of coaching" else c.info(h.teamId).school} · ${h.personality.label} · ${h.record}", style = FoType.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(RivalCoaches.heatLabel(h.heat), style = FoType.small.copy(color = heatColor(h.heat)))
                if (h.vsWins + h.vsLosses > 0) Text("You ${h.vsRecord}", style = FoType.small)
            }
        }
    }
}

/** One coach: personality and style, career, record against you and the feud meter. */
@Composable
fun RivalCoachScreen(vm: AppViewModel, id: Int, back: Screen) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val h = RivalCoaches.byId(c, id) ?: return
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(h.name, onBack = { vm.go(back) }, subtitle = if (h.retired) "Retired" else if (h.teamId.isEmpty()) "Out of coaching" else "Head coach, ${c.info(h.teamId).school}")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            SectionLabel("Personality")
            PcCard(Modifier.fillMaxWidth()) {
                Text(h.personality.label, style = FoType.bodyStrong)
                Text(h.personality.blurb, style = FoType.small)
                Gap(4.dp)
                Text(RivalCoaches.styleLine(h), style = FoType.small.copy(color = Fo.Text2))
            }
            SectionLabel("Feud meter")
            PcCard(Modifier.fillMaxWidth()) {
                KeyValue(RivalCoaches.heatLabel(h.heat), "${h.heat} / 100")
                Meter(h.heat, color = heatColor(h.heat))
                Gap(6.dp)
                KeyValue("Your record against him", h.vsRecord)
                if (h.notes.isNotEmpty()) {
                    Gap(4.dp)
                    Text("What he remembers", style = FoType.small.copy(color = Fo.Muted))
                    h.notes.forEach { Text("• $it", style = FoType.small) }
                }
                if (h.heat >= RivalCoaches.HEATED) {
                    Gap(4.dp)
                    Text("Next time you meet, his team plays fired up.", style = FoType.small.copy(color = Fo.Bad))
                }
            }
            SectionLabel("Career")
            PcCard(Modifier.fillMaxWidth()) {
                KeyValue("Age", "${h.age}")
                KeyValue("Head coaching record", h.record)
                if (h.confTitles > 0) KeyValue("Conference titles", "${h.confTitles}")
                if (h.playoffTrips > 0) KeyValue("Playoff trips", "${h.playoffTrips}")
                if (h.natTitles > 0) KeyValue("National titles", "${h.natTitles}")
                if (h.active && h.teamId != c.userTeamId) KeyValue("Job security", RivalCoaches.seatLabel(h))
                Gap(4.dp)
                h.stops.reversed().forEach { s ->
                    val years = if (s.to == 0) "${s.from}-now" else if (s.from == s.to) "${s.from}" else "${s.from}-${s.to % 100}"
                    KeyValue("${c.info(s.teamId).school} ($years)", "${s.wins}-${s.losses}" + if (s.exit.isNotEmpty()) " · ${s.exit}" else "")
                }
            }
            Gap(20.dp)
        }
    }
}
