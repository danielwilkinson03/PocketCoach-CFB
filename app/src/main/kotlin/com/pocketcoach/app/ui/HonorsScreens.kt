package com.pocketcoach.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.HubTab
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.season.Award
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.Honoree
import com.pocketcoach.engine.season.Honors
import com.pocketcoach.engine.season.LeagueStats
import com.pocketcoach.engine.season.TeamColumn
import com.pocketcoach.engine.season.TeamStatLine
import com.pocketcoach.engine.season.NationalStats
import com.pocketcoach.engine.season.RecordMark
import com.pocketcoach.engine.season.RecordScope
import com.pocketcoach.engine.season.SeasonHonors
import com.pocketcoach.engine.season.Stat
import com.pocketcoach.engine.season.StatRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class HonorsTab(val label: String) { AWARDS("Awards"), LEADERS("Stats"), RECORDS("Records"), RING("Ring"), HALL("Hall") }

/** Awards, stat leaders, record books, Rings of Honor and the Hall of Fame. */
@Composable
fun HonorsScreen(vm: AppViewModel, tab: HonorsTab) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Awards & history", onBack = { vm.go(Screen.Hub(HubTab.CAREER)) })
        Row(Modifier.fillMaxWidth().background(Fo.NavyDark).padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            HonorsTab.entries.forEach { t -> MiniChip(t.label, t == tab, Modifier.weight(1f)) { vm.go(Screen.Honors(t)) } }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            when (tab) {
                HonorsTab.AWARDS -> AwardsTab(c)
                HonorsTab.LEADERS -> LeadersTab(vm, c)
                HonorsTab.RECORDS -> RecordsTab(c)
                HonorsTab.RING -> RingTab(c)
                HonorsTab.HALL -> HallTab(c)
            }
            Gap(24.dp)
        }
    }
}

// ---------- shared bits ----------

@Composable
private fun HonoreeRow(c: Career, h: Honoree, lead: String? = null, showLine: Boolean = true) {
    val ours = h.you || h.teamId == c.userTeamId
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (lead != null) { Text(lead, style = FoType.label, modifier = Modifier.width(36.dp)) }
        TeamBadge(c.info(h.teamId), size = 28.dp)
        HGap(8.dp)
        Column(Modifier.weight(1f)) {
            Text(h.name, style = FoType.bodyStrong.copy(color = if (ours) Fo.Gold else Fo.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = listOf(h.pos, h.year, c.info(h.teamId).school).filter { it.isNotBlank() }.joinToString(" · ")
            Text(sub, style = FoType.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (showLine && h.line.isNotBlank()) Text(h.line, style = FoType.small.copy(color = Fo.Muted), maxLines = 2)
        }
    }
}

/** ‹ value › stepper for seasons and schools, big enough for a thumb. */
@Composable
private fun Stepper(label: String, onPrev: (() -> Unit)?, onNext: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SmallButton("‹", enabled = onPrev != null) { onPrev?.invoke() }
        Text(label, style = FoType.title, modifier = Modifier.weight(1f).padding(horizontal = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        SmallButton("›", enabled = onNext != null) { onNext?.invoke() }
    }
}

/** Pick a school: your team, or step through every FBS school. */
@Composable
private fun SchoolPicker(c: Career, selected: String, allowFbs: Boolean, onPick: (String) -> Unit) {
    val schools = remember(c) { c.teams.map { it.id }.sortedBy { c.info(it).school } }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (allowFbs) MiniChip("All of FBS", selected == RecordMark.FBS, Modifier.weight(1f)) { onPick(RecordMark.FBS) }
        MiniChip("My school", selected == c.userTeamId, Modifier.weight(1f)) { onPick(c.userTeamId) }
    }
    Gap(6.dp)
    if (selected != RecordMark.FBS) {
        val i = schools.indexOf(selected).coerceAtLeast(0)
        Stepper(c.info(selected).school,
            onPrev = { onPick(schools[(i - 1 + schools.size) % schools.size]) },
            onNext = { onPick(schools[(i + 1) % schools.size]) })
    }
}

// ---------- awards ----------

@Composable
private fun AwardsTab(c: Career) {
    val st = Honors.state(c)
    val seasons = st.seasons.map { it.season }.sortedDescending()
    var pick by rememberSaveable { mutableIntStateOf(seasons.firstOrNull() ?: 0) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    if (seasons.isEmpty()) {
        PcCard(Modifier.fillMaxWidth()) {
            Text("Awards night is in December", style = FoType.title)
            Text("The ${Award.HEISMAN.short}, every position award, the coaching awards, All-Americans and all-conference teams are announced after the conference title games. Watch the race on the Stats tab.", style = FoType.small)
        }
    } else {
        if (pick !in seasons) pick = seasons.first()
        val i = seasons.indexOf(pick)
        Stepper("${pick} season",
            onPrev = if (i < seasons.size - 1) ({ pick = seasons[i + 1] }) else null,
            onNext = if (i > 0) ({ pick = seasons[i - 1] }) else null)
        Honors.season(c, pick)?.let { SeasonAwards(c, it) }
    }
    SectionLabel("Real ${Award.HEISMAN.short} history")
    PcCard(Modifier.fillMaxWidth(), onClick = { showHistory = !showHistory }) {
        val list = Honors.history.heisman.sortedByDescending { it.year }
        (if (showHistory) list else list.take(5)).forEach { h -> KeyValue("${h.year} ${h.name} (${h.pos})", h.school) }
        Text(if (showHistory) "Tap to collapse" else "Tap to see all ${list.size} winners since 1935", style = FoType.small.copy(color = Fo.Muted))
    }
}

@Composable
private fun SeasonAwards(c: Career, s: SeasonHonors) {
    if (s.champion.isNotBlank()) {
        Gap(6.dp)
        PcCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TeamBadge(c.info(s.champion), size = 36.dp); HGap(10.dp)
                Column { Text("National champion", style = FoType.label); Text(c.info(s.champion).school, style = FoType.title) }
            }
        }
    }
    val heisman = s.awards.firstOrNull { it.award == com.pocketcoach.engine.season.Award.HEISMAN }
    if (heisman != null) {
        SectionLabel(Award.HEISMAN.label)
        PcCard(Modifier.fillMaxWidth(), highlight = true) {
            HonoreeRow(c, heisman.winner)
            if (s.heisman.isNotEmpty()) {
                Gap(6.dp)
                Row { Text("Voting", style = FoType.label, modifier = Modifier.weight(1f)); Text("1st", style = FoType.label, modifier = Modifier.width(44.dp)); Text("Pts", style = FoType.label, modifier = Modifier.width(52.dp)) }
                s.heisman.forEachIndexed { n, vote ->
                    Row(Modifier.padding(vertical = 2.dp)) {
                        Text("${n + 1}. ${vote.who.name}, ${c.info(vote.who.teamId).abbr}", style = FoType.small.copy(color = if (vote.who.teamId == c.userTeamId) Fo.Gold else Fo.Text2),
                            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${vote.first}", style = FoType.small, modifier = Modifier.width(44.dp))
                        Text("${vote.points}", style = FoType.small, modifier = Modifier.width(52.dp))
                    }
                }
            }
        }
    }
    SectionLabel("National awards")
    s.awards.filter { it.award != com.pocketcoach.engine.season.Award.HEISMAN }.forEach { a ->
        PcCard(Modifier.fillMaxWidth().padding(vertical = 3.dp), highlight = a.winner.you || a.winner.teamId == c.userTeamId) {
            Text(a.award.label, style = FoType.bodyStrong)
            Text(a.award.blurb, style = FoType.small.copy(color = Fo.Muted))
            HonoreeRow(c, a.winner)
            if (a.finalists.size > 1) Text("Finalists: " + a.finalists.drop(1).joinToString(", ") { "${it.name} (${c.info(it.teamId).abbr})" }, style = FoType.small)
        }
    }
    var team by rememberSaveable { mutableIntStateOf(1) }
    SectionLabel("All-America")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (1..3).forEach { n -> MiniChip("${Honors.ordinal(n)} team", team == n, Modifier.weight(1f)) { team = n } }
    }
    PcCard(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        s.allAmerica.filter { it.team == team }.forEach { spot -> HonoreeRow(c, spot.who, lead = spot.slot, showLine = false) }
    }
    var conf by rememberSaveable { mutableStateOf(c.userTeam.conference) }
    SectionLabel("All-conference")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        s.conferences.forEach { ch -> MiniChip(ch.conference, ch.conference == conf, Modifier) { conf = ch.conference } }
    }
    val ch = s.conferences.firstOrNull { it.conference == conf } ?: s.conferences.firstOrNull()
    if (ch != null) {
        PcCard(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            ch.offensivePlayer?.let { Text("Offensive Player of the Year", style = FoType.label); HonoreeRow(c, it) }
            ch.defensivePlayer?.let { Text("Defensive Player of the Year", style = FoType.label); HonoreeRow(c, it) }
            ch.freshman?.let { Text("Freshman of the Year", style = FoType.label); HonoreeRow(c, it) }
            ch.coach?.let { Text("Coach of the Year", style = FoType.label); HonoreeRow(c, it) }
            if (ch.team.isNotEmpty()) {
                Text("First team", style = FoType.label, modifier = Modifier.padding(top = 8.dp))
                ch.team.forEach { spot -> HonoreeRow(c, spot.who, lead = spot.slot, showLine = false) }
            }
        }
    }
}

// ---------- league stats ----------

/** All of FBS (null) or one conference, as a row of chips: your conference first. */
@Composable
private fun ConferenceChips(c: Career, selected: String?, onPick: (String?) -> Unit) {
    val confs = remember(c, c.season) { LeagueStats.conferences(c) }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        MiniChip("All FBS", selected == null, Modifier) { onPick(null) }
        confs.forEach { conf -> MiniChip(conf, conf == selected, Modifier) { onPick(conf) } }
    }
}

@Composable
private fun LeadersTab(vm: AppViewModel, c: Career) {
    var conf by rememberSaveable { mutableStateOf<String?>(null) }
    var teamsView by rememberSaveable { mutableStateOf(false) }
    ConferenceChips(c, conf) { conf = it }
    Gap(8.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        MiniChip("Player leaders", !teamsView, Modifier.weight(1f)) { teamsView = false }
        MiniChip("Team stats", teamsView, Modifier.weight(1f)) { teamsView = true }
    }
    Gap(4.dp)
    if (teamsView) TeamStatsView(vm, c, conf) else PlayerLeadersView(vm, c, conf)
}

@Composable
private fun PlayerLeadersView(vm: AppViewModel, c: Career, conf: String?) {
    var stat by rememberSaveable { mutableStateOf(Stat.PASS_YDS) }
    // Building every team's stats takes a moment the first time, so it runs off the main thread.
    val data by produceState<Pair<List<Honoree>, List<StatRow>>?>(null, vm.version, stat, conf) {
        value = withContext(Dispatchers.Default) {
            (if (conf == null) Honors.heismanWatch(c, 5) else emptyList()) to LeagueStats.playerLeaders(c, stat, conf, 25)
        }
    }
    if (conf == null) {
        SectionLabel("${Award.HEISMAN.short} watch")
        PcCard(Modifier.fillMaxWidth()) {
            val watch = data?.first
            when {
                watch == null -> Text("Adding up every box score in the country…", style = FoType.small)
                watch.isEmpty() -> Text("The race starts with week 1.", style = FoType.small)
                else -> watch.forEachIndexed { i, h -> HonoreeRow(c, h, lead = "${i + 1}.") }
            }
        }
    }
    SectionLabel("${c.season} ${conf ?: "national"} leaders")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Stat.RECORDS.forEach { s -> MiniChip(s.short, s == stat, Modifier) { stat = s } }
    }
    PcCard(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row {
            Text(stat.label, style = FoType.label, modifier = Modifier.weight(1f))
            Text("G", style = FoType.label, modifier = Modifier.width(32.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
            Text("Total", style = FoType.label, modifier = Modifier.width(64.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
        if (data == null) Text("Adding up every box score…", style = FoType.small)
        data?.second?.forEachIndexed { i, r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}.", style = FoType.label, modifier = Modifier.width(32.dp))
                TeamBadge(c.info(r.teamId), size = 24.dp); HGap(8.dp)
                Column(Modifier.weight(1f)) {
                    Text(r.name, style = FoType.body.copy(color = if (r.teamId == c.userTeamId) Fo.Gold else Fo.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${r.pos.label} · ${r.year.label} · ${c.info(r.teamId).abbr}", style = FoType.small.copy(color = Fo.Muted), maxLines = 1)
                }
                Text("${r.games}", style = FoType.small, modifier = Modifier.width(32.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                Text("%,d".format(r[stat]), style = FoType.bodyStrong, modifier = Modifier.width(64.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
            }
        }
        if (data?.second?.isEmpty() == true) Text("No games played yet this season.", style = FoType.small)
    }
}

@Composable
private fun TeamStatsView(vm: AppViewModel, c: Career, conf: String?) {
    var col by rememberSaveable { mutableStateOf(TeamColumn.WIN_PCT) }
    val lines by produceState<List<TeamStatLine>?>(null, vm.version, col, conf) {
        value = withContext(Dispatchers.Default) { LeagueStats.teams(c, col, conf) }
    }
    SectionLabel("${c.season} ${conf ?: "FBS"} team stats")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TeamColumn.entries.forEach { t -> MiniChip(t.short, t == col, Modifier) { col = t } }
    }
    PcCard(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row {
            Text(col.label, style = FoType.label, modifier = Modifier.weight(1f))
            if (col != TeamColumn.WIN_PCT) Text("W-L", style = FoType.label, modifier = Modifier.width(48.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
            Text(col.short, style = FoType.label, modifier = Modifier.width(72.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
        val list = lines
        if (list == null) Text("Adding up every box score…", style = FoType.small)
        list?.forEachIndexed { i, t ->
            val info = c.info(t.teamId)
            val mine = t.teamId == c.userTeamId
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}.", style = FoType.label, modifier = Modifier.width(32.dp))
                TeamBadge(info, size = 24.dp); HGap(8.dp)
                Column(Modifier.weight(1f)) {
                    Text(info.school, style = FoType.body.copy(color = if (mine) Fo.Gold else Fo.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (conf == null) Text(t.conference, style = FoType.small.copy(color = Fo.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (col != TeamColumn.WIN_PCT) Text(t.ts.record, style = FoType.small, modifier = Modifier.width(48.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                Text(if (t.games == 0) "–" else t.shown(col), style = FoType.bodyStrong, modifier = Modifier.width(72.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
            }
        }
    }
    Gap(6.dp)
    Text("Your games use their real box scores; every other game's numbers are built from its final score and the two rosters.", style = FoType.small.copy(color = Fo.Muted))
}

// ---------- records ----------

private enum class BookLevel(val label: String) { LEAGUE("League"), CONFERENCE("Conference"), SCHOOL("School") }

@Composable
private fun RecordsTab(c: Career) {
    var level by rememberSaveable { mutableStateOf(BookLevel.SCHOOL) }
    var school by rememberSaveable { mutableStateOf(c.userTeamId) }
    val confBooks = remember(c, c.season) { Honors.conferenceBooks(c) }
    var conf by rememberSaveable { mutableStateOf(confBooks.firstOrNull() ?: "") }
    var scope by rememberSaveable { mutableStateOf(RecordScope.SEASON) }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        BookLevel.entries.forEach { l -> MiniChip(l.label, l == level, Modifier.weight(1f)) { level = l } }
    }
    Gap(6.dp)
    when (level) {
        BookLevel.SCHOOL -> SchoolPicker(c, school, allowFbs = false) { school = it }
        BookLevel.CONFERENCE -> if (confBooks.isNotEmpty()) {
            if (conf !in confBooks) conf = confBooks.first()
            val i = confBooks.indexOf(conf)
            Stepper(conf,
                onPrev = { conf = confBooks[(i - 1 + confBooks.size) % confBooks.size] },
                onNext = { conf = confBooks[(i + 1) % confBooks.size] })
        }
        BookLevel.LEAGUE -> Text("All of FBS", style = FoType.title)
    }
    val book = when (level) {
        BookLevel.LEAGUE -> RecordMark.FBS
        BookLevel.CONFERENCE -> RecordMark.conference(conf)
        BookLevel.SCHOOL -> school
    }
    Gap(8.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        RecordScope.entries.forEach { s -> MiniChip(s.label, s == scope, Modifier.weight(1f)) { scope = s } }
    }
    Gap(8.dp)
    val lines = Honors.book(c, book, scope)
    if (lines.isEmpty()) {
        PcCard(Modifier.fillMaxWidth()) { Text("No records here yet. They fill in as seasons are played.", style = FoType.small) }
    }
    lines.forEach { l ->
        PcCard(Modifier.fillMaxWidth().padding(vertical = 3.dp), highlight = l.inCareer && l.team == c.userTeam.school) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(l.label, style = FoType.label)
                    Text(l.holder, style = FoType.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOf(l.team, l.years, l.detail).filter { it.isNotBlank() }.joinToString(" · "), style = FoType.small, maxLines = 2)
                    Text(if (l.real) "Real record" else "Set in your career", style = FoType.small.copy(color = if (l.real) Fo.Muted else Fo.Gold))
                }
                Text("%,d".format(l.value), style = FoType.score)
            }
        }
    }
    Gap(8.dp)
    val since = Honors.state(c).seasons.minOfOrNull { it.season } ?: c.season
    Text(
        when (level) {
            BookLevel.LEAGUE -> "Official NCAA FBS records stand until someone in your career beats them."
            BookLevel.CONFERENCE -> "Conference books start with your career in $since. Marks count for the conference a school was in that season, and any real national record held by a player from a member school is shown."
            BookLevel.SCHOOL -> "School books start with your career in $since and include any real national record held by a player from this school."
        },
        style = FoType.small.copy(color = Fo.Muted),
    )
}

// ---------- Ring of Honor ----------

@Composable
private fun RingTab(c: Career) {
    var school by rememberSaveable { mutableStateOf(c.userTeamId) }
    SchoolPicker(c, school, allowFbs = false) { school = it }
    Gap(8.dp)
    val ring = Honors.ringFor(c, school)
    if (ring.isEmpty()) {
        PcCard(Modifier.fillMaxWidth()) {
            Text("No one in the Ring of Honor yet", style = FoType.bodyStrong)
            Text("Schools honor ${Award.HEISMAN.short} winners, two-time first-team All-Americans, national award winners and career record holders when their careers end, and head coaches after a title or a long winning run.", style = FoType.small)
        }
    }
    ring.forEach { e ->
        PcCard(Modifier.fillMaxWidth().padding(vertical = 3.dp), highlight = e.pos == "HC") {
            Text(e.name, style = FoType.title)
            Text("${e.pos} · ${e.years}", style = FoType.small)
            Text(e.reason, style = FoType.small.copy(color = Fo.Gold))
            Text(if (e.inducted == 0) "Real history" else "Inducted ${e.inducted}", style = FoType.small.copy(color = Fo.Muted))
        }
    }
}

// ---------- Hall of Fame ----------

@Composable
private fun HallTab(c: Career) {
    val st = Honors.state(c)
    val r = Honors.coachResume(c)
    SectionLabel("Your Hall of Fame résumé")
    PcCard(Modifier.fillMaxWidth(), highlight = r.meets) {
        Text("The real rule for coaches: 10 seasons as a head coach, 100 games, and a .600 winning percentage.", style = FoType.small)
        Gap(6.dp)
        KeyValue("Seasons as head coach", "${r.seasons} / 10")
        KeyValue("Games as head coach", "${r.games} / 100")
        KeyValue("Winning percentage", if (r.games == 0) "-" else ".%03d".format((r.pct * 1000).toInt()).replace(".1000", "1.000"))
        KeyValue("National titles", "${r.titles}")
        Text(if (r.meets) "You meet the Hall of Fame standard." else "Keep building your case.", style = FoType.bodyStrong.copy(color = if (r.meets) Fo.Gold else Fo.Text2))
    }
    SectionLabel("College Football Hall of Fame")
    if (st.hall.isEmpty()) {
        PcCard(Modifier.fillMaxWidth()) {
            Text("No classes yet", style = FoType.bodyStrong)
            Text("Like the real Hall, only first-team All-Americans can be chosen, ${st.hallWait} seasons after their college careers end. Up to six players make each class.", style = FoType.small)
        }
    }
    st.hall.groupBy { it.classOf }.toSortedMap(compareByDescending { it }).forEach { (year, entries) ->
        Text("Class of $year", style = FoType.label, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
        entries.forEach { e ->
            PcCard(Modifier.fillMaxWidth().padding(vertical = 3.dp), highlight = e.teamId == c.userTeamId) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TeamBadge(c.info(e.teamId), size = 32.dp); HGap(10.dp)
                    Column {
                        Text(e.name, style = FoType.title)
                        Text("${e.pos} · ${c.info(e.teamId).school} · ${e.years}", style = FoType.small)
                        Text(e.resume, style = FoType.small.copy(color = Fo.Gold))
                    }
                }
            }
        }
    }
}
