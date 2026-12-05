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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.HubTab
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.Rivalries
import com.pocketcoach.engine.season.SeriesState

/** Rivalry banner for the opponent card and game-day screen: name, trophy, series record and streak. */
@Composable
fun RivalryBanner(c: Career, us: String, them: String, name: String) {
    val holder = Rivalries.trophyHolderLine(c, us, them)
    val line = Rivalries.matchupLine(c, us, them)
    if (name.isBlank() && holder == null && line == null) return
    Column(Modifier.padding(top = 2.dp)) {
        if (name.isNotBlank()) Text(name.uppercase(), style = PcType.label.copy(color = Pc.Gold))
        if (holder != null) Text("🏆 $holder", style = PcType.small.copy(color = Pc.Gold))
        if (line != null) Text(line, style = PcType.small, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private enum class LegacyTab(val label: String) { TROPHIES("Trophy case"), RIVALRIES("Rivalries"), PROGRAM("Program") }

/** Trophy case, rivalry series records and program history for your school. */
@Composable
fun LegacyScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    var tab by rememberSaveable { mutableStateOf(LegacyTab.TROPHIES) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Trophies & history", onBack = { vm.go(Screen.Hub(HubTab.CAREER)) })
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LegacyTab.entries.forEach { t -> MiniChip(t.label, tab == t, Modifier.weight(1f)) { tab = t } }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            when (tab) {
                LegacyTab.TROPHIES -> TrophyCase(c)
                LegacyTab.RIVALRIES -> RivalryList(c)
                LegacyTab.PROGRAM -> ProgramHistory(c)
            }
            Gap(20.dp)
        }
    }
}

@Composable
private fun TrophyCase(c: Career) {
    val st = Rivalries.state(c)
    val user = c.userTeamId
    val held = st.series.filter { it.trophy.isNotEmpty() && it.holder == user }
    val groups = st.groups.filter { it.holder == user }
    SectionLabel("In ${c.userTeam.school}'s case now")
    PcCard(Modifier.fillMaxWidth()) {
        if (held.isEmpty() && groups.isEmpty()) Text("No rivalry trophies right now. Win one back!", style = PcType.small)
        held.forEach { s -> KeyValue("🏆 ${s.trophy}", "vs ${c.info(s.other(user)).school}") }
        groups.forEach { g -> KeyValue("🏆 ${g.name}", "service academies") }
    }
    val chasing = st.series.filter { it.trophy.isNotEmpty() && it.involves(user) && it.holder != user }
    if (chasing.isNotEmpty()) {
        SectionLabel("Trophies to win back")
        PcCard(Modifier.fillMaxWidth()) {
            chasing.forEach { s -> KeyValue(s.trophy, if (s.holder.isNotEmpty()) "held by ${c.info(s.holder).school}" else "up for grabs") }
        }
    }
    SectionLabel("Your career trophy wins")
    PcCard(Modifier.fillMaxWidth()) {
        if (st.trophyCase.isEmpty()) Text("Every rivalry trophy you win or keep as a coach is added here.", style = PcType.small)
        st.trophyCase.sortedByDescending { it.season }.forEach { t ->
            val vs = if (t.opponentId.isNotEmpty()) " vs ${c.info(t.opponentId).abbr}" else ""
            KeyValue("${t.season} ${t.trophy}", "${c.info(t.teamId).abbr} (${t.role.label})$vs ${t.score}${if (t.won) " · won it back" else ""}")
        }
    }
    SectionLabel("Streaks")
    PcCard(Modifier.fillMaxWidth()) {
        val p = Rivalries.program(c, user)
        if (p != null) {
            KeyValue("${c.userTeam.school} right now", Rivalries.streakText(p.streak))
            KeyValue("Home win streak", "${p.homeStreak}")
            if (p.longestWinStreak > 0) KeyValue("Longest win streak in this career", "${p.longestWinStreak} (${p.longestWinYears})")
        }
        KeyValue("Your coaching streak", Rivalries.streakText(st.coachStreak))
        KeyValue("Your longest win streak", "${st.coachLongest}")
        val hot = st.programs.values.filter { it.streak >= 5 }.sortedByDescending { it.streak }.take(5)
        if (hot.isNotEmpty()) {
            Gap(6.dp)
            Text("Longest active win streaks in the country", style = PcType.small.copy(color = Pc.Muted))
            hot.forEach { KeyValue(c.info(it.id).school, "${it.streak} straight") }
        }
    }
}

@Composable
private fun RivalryList(c: Career) {
    val user = c.userTeamId
    val list = Rivalries.seriesFor(c, user)
    if (list.isEmpty()) {
        Gap(8.dp)
        Text("${c.userTeam.school} has no named rivalries in the data pack. Your record against every opponent is below.", style = PcType.small)
    }
    list.forEach { s -> SeriesCard(c, s, user) }
    val others = Rivalries.state(c).coachVs.filter { cv -> list.none { it.involves(cv.teamId) } }.sortedByDescending { it.wins + it.losses }
    if (others.isNotEmpty()) {
        SectionLabel("Your record as a coach")
        PcCard(Modifier.fillMaxWidth()) {
            others.forEach { KeyValue("vs ${c.info(it.teamId).school}", "${it.wins}-${it.losses}") }
        }
    }
}

@Composable
private fun SeriesCard(c: Career, s: SeriesState, user: String) {
    val opp = s.other(user)
    PcCard(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TeamBadge(c.info(opp), 36.dp)
            HGap()
            Column(Modifier.weight(1f)) {
                Text(s.name.uppercase(), style = PcType.label.copy(color = Pc.Gold))
                Text("vs ${c.info(opp).school}", style = PcType.bodyStrong)
            }
        }
        Gap(4.dp)
        if (s.trophy.isNotEmpty()) KeyValue("Trophy", "${s.trophy}${if (s.holder.isNotEmpty()) " (${c.info(s.holder).abbr} holds it)" else ""}")
        val rec = Rivalries.matchupLine(c, user, opp) ?: "-"
        KeyValue(if (s.allTime) "All-time series" else "Series", rec.substringBefore(", "))
        if (s.streak > 0 && s.streakTeam.isNotEmpty()) KeyValue("Current streak", "${c.info(s.streakTeam).abbr}, ${s.streak}")
        if (s.longest > 0 && s.longestTeam.isNotEmpty()) KeyValue("Longest streak", "${c.info(s.longestTeam).abbr}, ${s.longest}${if (s.longestYears.isNotBlank()) " (${s.longestYears})" else ""}")
        if (s.bigWinText.isNotBlank()) KeyValue("Biggest win", s.bigWinText)
        if (s.firstYear > 0) KeyValue("First meeting", "${s.firstYear}")
        if (s.lastScore.isNotBlank()) KeyValue("Last meeting", "${s.lastYear}: ${s.lastScore}")
        val recent = s.meetings.takeLast(5).reversed()
        if (recent.size > 1) {
            Gap(4.dp)
            Text("Recent: " + recent.joinToString(" · ") { "${it.season} ${c.info(it.winnerId).abbr} ${it.winnerScore}-${it.loserScore}" }, style = PcType.small.copy(color = Pc.Muted))
        }
    }
}

@Composable
private fun ProgramHistory(c: Career) {
    val p = Rivalries.program(c, c.userTeamId) ?: return
    SectionLabel("${c.userTeam.school} ${c.userTeam.nickname}")
    PcCard(Modifier.fillMaxWidth()) {
        KeyValue(if (p.allTime) "All-time record" else "Record since ${p.firstSeason}", p.record)
        if (p.allTime && p.firstSeason > 0) KeyValue("First season", "${p.firstSeason}")
        KeyValue("National titles", "${p.nationalTitles.size}")
        KeyValue("Conference titles", "${p.confTitles.size}")
        KeyValue("Bowl record", p.bowlRecord)
        if (p.cfpWins + p.cfpLosses > 0 || p.cfpYears.isNotEmpty()) KeyValue("Playoff", "${p.cfpYears.size} trips, ${p.cfpWins}-${p.cfpLosses}")
    }
    if (p.nationalTitles.isNotEmpty()) {
        SectionLabel("National championships")
        Text(p.nationalTitles.sorted().joinToString(", "), style = PcType.body)
    }
    if (p.confTitles.isNotEmpty()) {
        SectionLabel("Conference championships")
        Text(p.confTitles.sorted().joinToString(", "), style = PcType.body)
    }
    SectionLabel("Most national titles (FBS)")
    PcCard(Modifier.fillMaxWidth()) {
        Rivalries.state(c).programs.values.filter { it.nationalTitles.isNotEmpty() }
            .sortedWith(compareBy({ -it.nationalTitles.size }, { c.info(it.id).school })).take(10)
            .forEach { KeyValue(c.info(it.id).school, "${it.nationalTitles.size}") }
    }
    Gap(6.dp)
    Text("Real history through the 2025 season (Wikipedia); every season you play is added.", style = PcType.small.copy(color = Pc.Muted))
}
