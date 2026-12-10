package com.pocketcoach.app.ui

import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.HubTab
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.Boosters
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.Prospect
import com.pocketcoach.engine.season.RecruitAction
import com.pocketcoach.engine.season.RecruitOrigin
import com.pocketcoach.engine.season.Recruiting
import com.pocketcoach.engine.season.PayStatus
import com.pocketcoach.engine.season.RevenueShare
import com.pocketcoach.engine.season.RecruitingTrail
import com.pocketcoach.engine.season.LandingChance
import com.pocketcoach.engine.season.RecruitTarget
import com.pocketcoach.engine.season.RecruitTargets

/** One prospect as a table row: position, name, stars and hometown, your interest, the leader, status. */
@Composable
fun ProspectRow(c: Career, p: Prospect, onClick: () -> Unit) {
    val mine = p.interest[c.userTeamId] ?: 0
    val leader = p.leader()
    val accent = LocalAccent.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 58.dp).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(3f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.position.label, style = FoType.label.copy(fontSize = 11.sp, color = Fo.Text2), modifier = Modifier.width(30.dp))
                Text(p.name, style = FoType.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 3.dp)) {
                StarDots(p.stars)
                HGap(8.dp)
                Text(
                    when {
                        p.transfer -> "Transfer from ${c.info(p.fromTeam).abbr}"
                        p.juco -> "JUCO · ${p.state} · No. ${p.originRank} JUCO · ovr ${Recruiting.rangeText(p)}"
                        p.international -> "${p.originTag()} · age ${p.age} · ovr ${Recruiting.rangeText(p)}"
                        else -> "${p.state} · No. ${p.nationalRank} · ovr ${Recruiting.rangeText(p)}"
                    },
                    style = FoType.small, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
            Text("${mine / 10}%", style = FoType.data)
            Box(Modifier.padding(top = 4.dp).width(44.dp).height(3.dp).background(Fo.Line)) {
                Box(Modifier.fillMaxWidth((mine / 1000f).coerceIn(0f, 1f)).fillMaxHeight().background(accent))
            }
        }
        Box(Modifier.weight(0.7f), contentAlignment = Alignment.Center) {
            leader?.let { TeamBadge(c.info(it), 22.dp) }
        }
        val (status, col) = when {
            p.committedTo == c.userTeamId -> (if (Recruiting.plansEarly(c, p)) (if (p.signed) "Signed · EE" else "Commit · EE") else if (p.signed) "Signed" else "Committed") to Fo.Good
            p.committedTo != null -> "To ${c.info(p.committedTo!!).abbr}" to Fo.Muted
            p.visitWeek > 0 && !p.visited -> "Visit wk ${p.visitWeek}" to Fo.Text
            p.visited -> "Visited" to Fo.Text
            c.userTeamId in p.offers -> "Offered" to Fo.Text2
            leader != null && leader != c.userTeamId && (p.interest[leader] ?: 0) - mine > 150 -> "Behind" to Fo.Gold
            else -> "Tracking" to Fo.Muted
        }
        Text(status, style = FoType.small.copy(color = col, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1.1f), textAlign = TextAlign.End, maxLines = 1)
    }
    Hairline(Fo.LineSoft)
}

/** The Recruiting section: class summary, your board or the national search, and staff help. */
@Composable
fun RecruitTab(vm: AppViewModel, c: Career) {
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val st = Recruiting.state(c)
    // 0 = my board, 1 = find prospects, 5 = recommended for you.
    var mode by rememberSaveable { mutableIntStateOf(0) }
    val showBoard = mode == 0
    var pos by rememberSaveable { mutableStateOf<String?>(null) }
    var minStars by rememberSaveable { mutableIntStateOf(0) }
    var origin by rememberSaveable { mutableStateOf<String?>(null) }
    fun keep(p: Prospect) = (pos == null || p.position.name == pos) && p.stars >= minStars && (origin == null || p.origin.name == origin)
    val targets = remember(v, mode, pos, minStars, origin) {
        if (mode == 5) RecruitTargets.recommend(c).filter { keep(it.prospect) } else emptyList()
    }
    val list = remember(v, showBoard, pos, minStars, origin) {
        val base = if (showBoard) st.board.mapNotNull { id -> st.prospects.firstOrNull { it.id == id } }
        else st.prospects.filter { !it.transfer && it.committedTo == null }
        base.filter { (pos == null || it.position.name == pos) && it.stars >= minStars && (origin == null || it.origin.name == origin) && (showBoard || Recruiting.ownsPosition(c.role, it.position)) }
            .sortedWith(compareByDescending<Prospect> { it.committedTo == c.userTeamId }.thenBy { it.listRank() })
            .take(150)
    }
    val commits = st.prospects.filter { it.committedTo == c.userTeamId && !it.transfer }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth()) {
            listOf(
                "Class rank" to "No. ${Recruiting.classRank(c)}",
                "Commits" to "${commits.size}",
                "Hours left" to "${st.hoursLeft}/${st.hoursPerWeek}",
                "Money left" to Recruiting.money((Recruiting.nilLeftK(c) + RevenueShare.nextRoomK(c)).coerceAtLeast(0)),
            ).forEachIndexed { i, (k, value) ->
                if (i > 0) Box(Modifier.width(1.dp).height(52.dp).background(Fo.Line))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(k.uppercase(), style = FoType.label.copy(fontSize = 10.sp), maxLines = 1)
                    Text(value, style = FoType.data.copy(fontSize = 15.sp), maxLines = 1)
                }
            }
        }
        Hairline()
        val period = RecruitingTrail.period(c)
        Column(Modifier.fillMaxWidth().clickable { vm.go(Screen.Pipelines(Screen.Hub(HubTab.RECRUIT))) }.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(period.label.uppercase() + "  ›", style = FoType.label.copy(color = LocalAccent.current))
            Text(period.rules, style = FoType.small)
        }
        Hairline()
        com.pocketcoach.engine.season.SigningDay.show(c, national = false)?.let { sd ->
            PanelRow(
                "Early Signing Day show", "${sd.yourSignees} signed with you · ${sd.dateLabel}",
                status = if (sd.watched) "Replay" else "Watch", statusColor = if (sd.watched) Fo.Text2 else Fo.Gold, first = true,
            ) { vm.go(Screen.SigningShow(national = false, back = Screen.Hub(com.pocketcoach.app.HubTab.RECRUIT))) }
            Hairline()
        }
        SubTabs(listOf(0 to "My board (${st.board.size})", 5 to "Recommended", 1 to "Find prospects", 3 to "Pipelines", 4 to "Pay", 2 to "NIL"), mode) {
            when (it) { 0, 1, 5 -> mode = it; 3 -> vm.go(Screen.Pipelines(Screen.Hub(HubTab.RECRUIT))); 4 -> vm.go(Screen.Payroll); else -> vm.go(Screen.Nil) }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MiniChip("All", pos == null, Modifier) { pos = null }
            Position.entries.forEach { p -> MiniChip(p.label, pos == p.name, Modifier) { pos = if (pos == p.name) null else p.name } }
            MiniChip("4-star and up", minStars == 4, Modifier) { minStars = if (minStars == 4) 0 else 4 }
            MiniChip("JUCO", origin == RecruitOrigin.JUCO.name, Modifier) { origin = if (origin == RecruitOrigin.JUCO.name) null else RecruitOrigin.JUCO.name }
            MiniChip("International", origin == RecruitOrigin.INTERNATIONAL.name, Modifier) { origin = if (origin == RecruitOrigin.INTERNATIONAL.name) null else RecruitOrigin.INTERNATIONAL.name }
        }
        LazyColumn(Modifier.weight(1f)) {
            if (st.weekLog.isNotEmpty() || c.role != Role.HC) item {
                Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp)) {
                    st.weekLog.take(3).forEach { Text(it, style = FoType.small.copy(color = Fo.Text), modifier = Modifier.padding(vertical = 2.dp)) }
                    if (c.role != Role.HC) Text("As ${c.role.label} you recruit your side of the ball; the head coach signs off on offers and NIL.", style = FoType.small.copy(color = Fo.Muted))
                }
            }
            if (mode == 5) {
                item {
                    Text(
                        "Recruits you can realistically land, best first: your pipelines, distance from campus, your program's level, " +
                            "what each one wants, who else is after him, your money and your needs next season. The chance assumes you work him every week.",
                        style = FoType.small, modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp),
                    )
                }
                if (Recruiting.classRoom(c) <= 0) item {
                    Text("Your class is full: no scholarships left for new commits.", style = FoType.small.copy(color = Fo.Gold), modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                }
                item { TableHeader("Prospect" to 3f, "Chance" to 1.4f, end = setOf(1)) }
                if (targets.isEmpty()) item { Text("No realistic targets match right now.", style = FoType.small, modifier = Modifier.padding(16.dp)) }
                items(targets, key = { it.prospect.id }) { t ->
                    TargetRow(c, t, onBoard = t.prospect.id in st.board, boardFull = st.board.size >= Recruiting.BOARD_LIMIT, onAdd = { vm.update { Recruiting.addToBoard(it, t.prospect) } }) {
                        vm.go(Screen.Prospect(t.prospect.id, Screen.Hub(HubTab.RECRUIT)))
                    }
                }
            } else item { TableHeader("Prospect" to 3f, "Interest" to 1f, "Lead" to 0.7f, "Status" to 1.1f, end = setOf(1, 3)) }
            if (mode != 5 && list.isEmpty()) item {
                Text(if (showBoard) "Your board is empty. Open Find prospects and add players." else "No prospects match.", style = FoType.small, modifier = Modifier.padding(16.dp))
            }
            if (mode != 5) items(list, key = { it.id }) { p -> ProspectRow(c, p) { vm.go(Screen.Prospect(p.id, Screen.Hub(HubTab.RECRUIT))) } }
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    ToggleRow("Staff use my leftover hours", st.staffHandlesRecruiting) { on -> vm.update { Recruiting.state(it).staffHandlesRecruiting = on } }
                }
            }
        }
    }
}

/** One recommended recruit: who he is, your chance and need at his spot, the main reasons, and a quick add to the board. */
@Composable
fun TargetRow(c: Career, t: RecruitTarget, onBoard: Boolean, boardFull: Boolean, onAdd: () -> Unit, onClick: () -> Unit) {
    val p = t.prospect
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 64.dp).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(3f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.position.label, style = FoType.label.copy(fontSize = 11.sp, color = Fo.Text2), modifier = Modifier.width(30.dp))
                Text(p.name, style = FoType.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 3.dp)) {
                StarDots(p.stars)
                HGap(8.dp)
                Text(
                    (if (p.transfer) "Transfer · " else if (p.juco) "JUCO · " else "") + "${p.state} · ovr ${Recruiting.rangeText(p)} · ${t.need.label}",
                    style = FoType.small, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            t.reasons.take(3).forEach { r ->
                Text(
                    (if (r.good == true) "+ " else if (r.good == false) "– " else "· ") + r.text,
                    style = FoType.small.copy(color = when (r.good) { true -> Fo.Good; false -> Fo.Gold; null -> Fo.Text2 }),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Column(Modifier.weight(1.4f), horizontalAlignment = Alignment.End) {
            Text(
                t.chance.label, textAlign = TextAlign.End, maxLines = 2,
                style = FoType.small.copy(fontWeight = FontWeight.Medium, color = when (t.chance) {
                    LandingChance.STRONG -> Fo.Good; LandingChance.GOOD -> Fo.Text; LandingChance.FAIR -> Fo.Text2; LandingChance.LONG_SHOT -> Fo.Muted
                }),
            )
            Box(
                Modifier.padding(top = 4.dp).heightIn(min = 44.dp).clickable(enabled = !onBoard && !boardFull, onClick = onAdd).padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (onBoard) "On board" else if (boardFull) "Board full" else "+ Board", style = FoType.small.copy(color = if (onBoard || boardFull) Fo.Muted else LocalAccent.current, fontWeight = FontWeight.SemiBold))
            }
        }
    }
    Hairline(Fo.LineSoft)
}

/** Prospect page: the race over time, what you know of his game, what he wants, and the actions. */
@Composable
fun ProspectScreen(vm: AppViewModel, id: Int, back: Screen) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val st = Recruiting.state(c)
    val p = st.prospects.firstOrNull { it.id == id } ?: run {
        GonePage("Prospect", "This prospect is no longer on the board.") { vm.go(back) }
        return
    }
    var result by remember { mutableStateOf<String?>(null) }
    var pickVisit by remember(p.id) { mutableStateOf(false) }
    val start = remember(p.id) { if (p.userTotal > 0) p.userRev to p.userNil else Recruiting.suggestedSplit(c, p, Recruiting.suggestedNil(p)) }
    var nilK by remember(p.id) { mutableIntStateOf(start.second) }
    var revK by remember(p.id) { mutableIntStateOf(start.first) }
    val accent = LocalAccent.current
    val sub = if (p.transfer) "${p.position.label} · transfer from ${c.info(p.fromTeam).school} · ${p.player.classLabel}"
    else "${p.position.label} · ${p.player.height / 12}'${p.player.height % 12}\" ${p.player.weight} · " + when {
        p.juco -> "JUCO ${p.player.year.label} · No. ${p.originRank} JUCO"
        p.international -> "${p.country} · age ${p.age}"
        else -> "${p.state} · No. ${p.nationalRank} nationally"
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(p.name, onBack = { vm.go(back) }, subtitle = sub)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                listOf(
                    "Stars" to "${p.stars}", "Overall" to Recruiting.rangeText(p),
                    "Potential" to (if (p.potentialKnown()) "${p.player.potential}" else "?"), "Asks / yr" to Recruiting.money(p.nilAsk),
                ).forEachIndexed { i, (k, value) ->
                    Column(Modifier.weight(1f).background(Fo.Card).padding(horizontal = 10.dp, vertical = 8.dp)) {
                        Text(k.uppercase(), style = FoType.label.copy(fontSize = 10.sp))
                        Text(value, style = FoType.data.copy(fontSize = 16.sp, color = if (i == 1) accent else Fo.Text), maxLines = 1)
                    }
                }
            }
            p.background()?.let { Text(it, style = FoType.small.copy(color = Fo.Text2)) }
            if (!p.transfer) {
                val hs = RecruitingTrail.highSchool(c, p)
                val pipe = RecruitingTrail.pipeline(c, p.state)
                val tags = listOfNotNull(
                    if (p.origin == RecruitOrigin.HIGH_SCHOOL) "$hs, ${p.state}" else null,
                    if (RecruitingTrail.isFeeder(c, p)) "feeder school" else null,
                    if (pipe >= 15) "${RecruitingTrail.pipelineLabel(pipe).lowercase()} ${p.state} pipeline" else null,
                    if (p.campAttended) "came to your camp" else null,
                    if (p.inHome) "home visit done" else null,
                    if (p.visitWeek > 0 && !p.visited) "official visit week ${p.visitWeek}" else null,
                )
                Text(tags.joinToString(" · "), style = FoType.small.copy(color = if (pipe >= 15 || RecruitingTrail.isFeeder(c, p)) accent else Fo.Text2))
            }
            val schools = p.topSchools(3)
            Panel(
                "Interest" + if (p.trendYou.size >= 2) " · last ${p.trendYou.size} weeks" else "",
                trailing = when {
                    p.committedTo == c.userTeamId -> "Committed to you"
                    p.committedTo != null -> "Committed to ${c.info(p.committedTo!!).abbr}"
                    else -> null
                },
                trailingColor = if (p.committedTo == c.userTeamId) Fo.Good else Fo.Text2,
            ) {
                Column(Modifier.padding(12.dp)) {
                    if (p.trendYou.size >= 2) {
                        TrendChart(listOf(Fo.Them to p.trendTop, accent to p.trendYou))
                        Gap(10.dp)
                    }
                    schools.forEach { (sid, i) ->
                        Row(Modifier.fillMaxWidth().height(30.dp), verticalAlignment = Alignment.CenterVertically) {
                            TeamBadge(c.info(sid), 18.dp)
                            HGap(8.dp)
                            Text(c.info(sid).school + if (sid in p.offers) " · offered" else "", style = FoType.small.copy(color = if (sid == c.userTeamId) Fo.Text else Fo.Text2), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Box(Modifier.width(90.dp).height(4.dp).background(Fo.Line)) {
                                Box(Modifier.fillMaxWidth((i / 1000f).coerceIn(0f, 1f)).fillMaxHeight().background(if (sid == c.userTeamId) accent else Fo.Them))
                            }
                            Text("${i / 10}%", style = FoType.data.copy(fontSize = 12.sp), modifier = Modifier.width(44.dp), textAlign = TextAlign.End)
                        }
                    }
                    if (c.userTeamId !in schools.map { it.first }) {
                        Text("You: ${(p.interest[c.userTeamId] ?: 0) / 10}%", style = FoType.small.copy(color = accent), modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            Panel("Scouted skills", trailing = if (p.scouted < 3 && !p.transfer) "Scout to reveal more" else null) {
                val known = p.scouted >= 2 || p.transfer
                positionSkills(p.player).take(4).forEachIndexed { i, (k, s) -> RatingRow(k, if (known) s else null, first = i == 0) }
                RatingRow("Speed", if (p.scouted >= 1 || p.transfer) p.player.ratings.speed else null)
                Hairline(Fo.LineSoft)
                KeyValueRow("Personality", if (known) com.pocketcoach.engine.model.Personality.of(p.player).label else "Scout to learn")
            }
            val leaderId = p.leader()?.takeIf { it != c.userTeamId }
            Panel("What he wants") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Text("", modifier = Modifier.weight(1f))
                    Text("YOU", style = FoType.label.copy(fontSize = 10.sp), modifier = Modifier.width(48.dp), textAlign = TextAlign.Center)
                    if (leaderId != null) Text(c.info(leaderId).abbr, style = FoType.label.copy(fontSize = 10.sp), modifier = Modifier.width(48.dp), textAlign = TextAlign.Center)
                }
                p.motives.forEach { m ->
                    val g = Recruiting.grade(c, c.userTeamId, p, m)
                    Hairline(Fo.LineSoft)
                    Row(Modifier.fillMaxWidth().height(38.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(m.label, style = FoType.small.copy(fontSize = 13.sp, color = Fo.Text), modifier = Modifier.weight(1f))
                        Text(letter(g), style = FoType.data.copy(fontWeight = FontWeight.Bold, color = if (g >= 75) accent else if (g >= 50) Fo.Text else Fo.Bad), modifier = Modifier.width(48.dp), textAlign = TextAlign.Center)
                        if (leaderId != null) Text(letter(Recruiting.grade(c, leaderId, p, m)), style = FoType.data.copy(color = Fo.Them), modifier = Modifier.width(48.dp), textAlign = TextAlign.Center)
                    }
                    if (m == com.pocketcoach.engine.season.Motive.PRO_PIPELINE) Text("${c.userTeam.school}: ${com.pocketcoach.engine.season.Pros.pipelineText(c, c.userTeamId)}", style = FoType.small, modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp))
                }
            }
            if (p.committedTo == c.userTeamId && !p.transfer) Panel(
                "Enrollment",
                trailing = if (Recruiting.plansEarly(c, p)) "January" else "Summer",
                trailingColor = if (Recruiting.plansEarly(c, p)) Fo.Good else Fo.Text2,
            ) {
                Column(Modifier.padding(12.dp)) {
                    val planned = Recruiting.plansEarly(c, p)
                    Text(
                        when {
                            p.signed && Recruiting.isEarlyEnrollee(c, p) -> "Early enrollee: he joins in January for winter workouts and spring practice, and arrives more ready."
                            p.signed -> "He reports in the summer, after spring practice."
                            planned -> "He plans to sign in December and enroll in January, in time for spring practice."
                            p.earlyAsk == 2 -> "You asked him to enroll early. He's finishing his senior year at home and will arrive in the summer."
                            else -> "He plans to arrive in the summer. Early enrollees must sign in December."
                        },
                        style = FoType.small.copy(color = Fo.Text),
                    )
                    val why = Recruiting.askEarlyProblem(c, p)
                    if (!p.signed && !planned && p.earlyAsk == 0) {
                        Gap(8.dp)
                        SmallButton("Ask him to enroll early · ${Recruiting.ASK_EARLY_HOURS}h", Modifier.fillMaxWidth(), enabled = why == null) {
                            vm.update { result = Recruiting.askEarly(it, p) }
                            vm.haptics.tick()
                        }
                        if (why != null) Text(why, style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            Panel("Recruit him · ${st.hoursLeft} hours left") {
                Column(Modifier.padding(12.dp)) {
                    result?.let { Text(it, style = FoType.bodyStrong.copy(color = Fo.Gold)); Gap(8.dp) }
                    val inBoard = p.id in st.board
                    if (!inBoard && !p.signed) { BigButton("Add to my board", Modifier.fillMaxWidth(), gold = true) { vm.update { Recruiting.addToBoard(it, p) } }; Gap(8.dp) }
                    RecruitAction.entries.chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                            row.forEach { a ->
                                val why = Recruiting.canAct(c, p, a)
                                SmallButton("${a.label} · ${RecruitingTrail.hoursFor(c, a)}h", Modifier.weight(1f), enabled = why == null) {
                                    if (a == RecruitAction.VISIT && RecruitingTrail.visitGames(c).isNotEmpty()) pickVisit = true
                                    else {
                                        val money = a == RecruitAction.OFFER || a == RecruitAction.RAISE_NIL
                                        vm.update { result = Recruiting.act(it, p, a, if (money) nilK else null, revOfferK = if (money) revK else null) }
                                    }
                                    vm.haptics.tick()
                                }
                            }
                            if (row.size == 1) Box(Modifier.weight(1f))
                        }
                    }
                    listOf(RecruitAction.VISIT, RecruitAction.IN_HOME).forEach { a ->
                        val why = Recruiting.canAct(c, p, a)
                        if (why != null && why != "Not enough hours" && !p.signed) Text("${a.label}: $why", style = FoType.small.copy(color = Fo.Muted))
                    }
                    if (pickVisit && Recruiting.canAct(c, p, RecruitAction.VISIT) == null) {
                        Gap(8.dp)
                        Text("PICK THE GAME FOR HIS OFFICIAL VISIT", style = FoType.label)
                        Text("A big game sells the program. Win and he leaves sold; lose and it can backfire.", style = FoType.small)
                        RecruitingTrail.visitGames(c).forEach { g ->
                            val opp = g.opponentOf(c.userTeamId)
                            val rank = c.ts(opp)?.rank ?: 0
                            val appeal = RecruitingTrail.gameAppeal(c, g)
                            PanelRow(
                                "Week ${g.week} vs ${if (rank in 1..25) "No. $rank " else ""}${if (g.fcsName.isNotEmpty()) g.fcsName else c.info(opp).school}",
                                detail = listOfNotNull(RecruitingTrail.appealLabel(appeal), g.rivalry.ifEmpty { null }).joinToString(" · "),
                                status = "Pick", statusColor = accent,
                            ) {
                                vm.update { result = Recruiting.act(it, p, RecruitAction.VISIT, visitWeek = g.week) }
                                pickVisit = false
                            }
                        }
                        PanelRow("Campus visit now", detail = "No game. A smaller boost, right away.", status = "Pick", statusColor = accent) {
                            vm.update { result = Recruiting.act(it, p, RecruitAction.VISIT) }
                            pickVisit = false
                        }
                    }
                    Gap(10.dp)
                    Text("MONEY FOR AN OFFER OR RAISE", style = FoType.label)
                    if (RevenueShare.pays(c.userTeam)) MoneyStepper("School pay", revK) { revK = it }
                    MoneyStepper("Booster NIL", nilK) { nilK = it }
                    val total = revK + nilK
                    Text("Total ${Recruiting.money(total)} / yr. He asks about ${Recruiting.money(p.nilAsk)}" +
                        (if (p.topRivalNil > 0) "; best rival offer about ${Recruiting.money(p.topRivalNil)}." else "."),
                        style = FoType.small.copy(color = if (total >= maxOf(p.nilAsk, p.topRivalNil)) Fo.Good else Fo.Text), modifier = Modifier.padding(top = 6.dp))
                    val nilGo = RevenueShare.nilGoLimitK(c, p)
                    Text("NIL Go clears booster deals for him up to ${Recruiting.money(nilGo)} / yr." +
                        (if (RevenueShare.pays(c.userTeam)) " School pay room next season: ${Recruiting.money(RevenueShare.nextRoomK(c).coerceAtLeast(0))}." else " ${RevenueShare.rules.notPayingReason}"),
                        style = FoType.small.copy(color = if (nilK > nilGo) Fo.Bad else Fo.Text2), modifier = Modifier.padding(top = 2.dp))
                    Text("School pay stays with him every year he's here. Booster deals run 3 years for high schoolers, until his eligibility ends for JUCO players, 1 year for transfers.", style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(top = 4.dp))
                    if (inBoard) { Gap(10.dp); SmallButton("Remove from board", Modifier.fillMaxWidth()) { vm.update { Recruiting.removeFromBoard(it, p) } } }
                }
            }
        }
    }
}

private fun step(k: Int) = when { k >= 1000 -> 100; k >= 200 -> 25; else -> 10 }

@Composable
private fun MoneyStepper(label: String, value: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
        Text(label, style = FoType.small.copy(color = Fo.Text), modifier = Modifier.width(92.dp))
        SmallButton("−", Modifier.width(52.dp)) { onChange((value - step(value)).coerceAtLeast(0)) }
        Text("${Recruiting.money(value)} / yr", style = FoType.data.copy(fontSize = 17.sp), modifier = Modifier.weight(1f), textAlign = TextAlign.Center, maxLines = 1)
        SmallButton("+", Modifier.width(52.dp)) { onChange(value + step(value)) }
    }
}

fun letter(g: Int) = when {
    g >= 93 -> "A+"; g >= 85 -> "A"; g >= 78 -> "B+"; g >= 70 -> "B"; g >= 62 -> "C+"; g >= 54 -> "C"; g >= 45 -> "D"; else -> "F"
}

/** NIL cap sheet: pool, boosters, deals on the books. */
@Composable
fun NilScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val st = Recruiting.state(c)
    var msg by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("NIL", onBack = { vm.go(Screen.Hub(HubTab.RECRUIT)) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            Text("Booster NIL comes on top of the school's own pay (revenue sharing). Every deal goes through the NIL Go clearinghouse, which only clears pay in a fair range for the player.", style = FoType.small)
            Gap(6.dp)
            PcCard(Modifier.fillMaxWidth()) {
                KeyValue("This year's pool for new deals", Recruiting.money(st.nilPoolK))
                KeyValue("Boosters on board", Recruiting.money(st.boosters.filter { it.pitched }.sumOf { it.yearlyK }))
                KeyValue("Left to offer", Recruiting.money(Recruiting.nilLeftK(c)))
                KeyValue("Paid out next season", Recruiting.money(Recruiting.committedK(st, c.season + 1)))
            }
            SectionLabel("Staff and NIL")
            PcCard(Modifier.fillMaxWidth()) {
                ToggleRow("Let staff set NIL offers", st.staffHandlesNil) { on -> vm.update { Recruiting.state(it).staffHandlesNil = on } }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Staff max per player", style = FoType.small, modifier = Modifier.weight(1f))
                    SmallButton("−") { vm.update { val s = Recruiting.state(it); s.staffNilLimitK = (s.staffNilLimitK - 50).coerceAtLeast(50) } }
                    Text(Recruiting.money(st.staffNilLimitK), style = FoType.bodyStrong)
                    SmallButton("+") { vm.update { Recruiting.state(it).staffNilLimitK += 50 } }
                }
            }
            SectionLabel("Boosters (pitch one: 5 hours)")
            Text("Each booster on board names one wish a season. Meet it for a bonus and a bigger gift; miss it and he gives less, calls the athletic director, and may pull his money.", style = FoType.small)
            Gap(4.dp)
            msg?.let { Text(it, style = FoType.bodyStrong.copy(color = Fo.Gold)) }
            st.boosters.forEach { b ->
                PcCard(Modifier.fillMaxWidth().padding(vertical = 3.dp), highlight = b.pitched) {
                    Text("${b.name}, ${b.business}", style = FoType.bodyStrong)
                    val wish = Boosters.wishText(c, b)
                    val status = when (b.wishResult) { true -> "Done"; false -> "Missed"; null -> "Open" }
                    Text("This year's wish: $wish. $status.", style = FoType.small)
                    KeyValue("Mood", Boosters.moodText(b.mood))
                    when {
                        b.pitched -> {
                            KeyValue("Gives", "${Recruiting.money(b.yearlyK)} a year" + if (b.yearsGiving > 0) " (${b.yearsGiving + 1} seasons)" else "")
                            if (b.wishResult == null) Text("Meet it: ${Recruiting.money(Boosters.bonusK(b))} bonus and he gives more. Miss it: he gives less and your seat gets warmer.", style = FoType.small)
                        }
                        b.walkedAway -> {
                            Text("Pulled his money after a missed wish. Win him back for ${Recruiting.pitchHours(b)} hours (${Recruiting.money(b.yearlyK)} a year).", style = FoType.small)
                            Gap(4.dp); SmallButton("Win him back", Modifier.fillMaxWidth()) { vm.update { msg = Recruiting.pitchBooster(it, b) } }
                        }
                        else -> {
                            Text("Could give ${Recruiting.money(b.yearlyK)} a year.", style = FoType.small)
                            Gap(4.dp); SmallButton("Make the pitch", Modifier.fillMaxWidth()) { vm.update { msg = Recruiting.pitchBooster(it, b) } }
                        }
                    }
                }
            }
            SectionLabel("Deals on the books")
            PcCard(Modifier.fillMaxWidth()) {
                if (st.deals.isEmpty()) Text("None yet.", style = FoType.small)
                st.deals.sortedByDescending { it.perYearK }.forEach { d ->
                    KeyValue(d.playerName, "${Recruiting.money(d.perYearK)} × ${d.years} yr from ${d.startSeason}")
                }
            }
        }
    }
}

/** Revenue sharing: the school's player budget this season and how it's split across the roster. */
@Composable
fun PayrollScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val ps = RevenueShare.state(c)
    var msg by remember { mutableStateOf<String?>(null) }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val canEdit = c.role == Role.HC
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Player pay", onBack = { vm.go(Screen.Hub(HubTab.RECRUIT)) }, subtitle = "Revenue sharing · ${c.season}-${(c.season + 1) % 100}")
        if (!RevenueShare.pays(c.userTeam)) {
            Text(RevenueShare.rules.notPayingReason + " Recruits here weigh booster NIL, playing time and the academy experience.", style = FoType.small, modifier = Modifier.padding(16.dp))
            return@Column
        }
        val budget = RevenueShare.budgetK(c)
        val spent = RevenueShare.spentK(c)
        Row(Modifier.fillMaxWidth()) {
            listOf(
                "Budget" to Recruiting.money(budget),
                "Paid out" to Recruiting.money(spent),
                "Room" to Recruiting.money((budget - spent).coerceAtLeast(0)),
                "Next year" to Recruiting.money(RevenueShare.nextRoomK(c).coerceAtLeast(0)),
            ).forEachIndexed { i, (k, value) ->
                if (i > 0) Box(Modifier.width(1.dp).height(52.dp).background(Fo.Line))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(k.uppercase(), style = FoType.label.copy(fontSize = 10.sp), maxLines = 1)
                    Text(value, style = FoType.data.copy(fontSize = 15.sp), maxLines = 1)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(4.dp).background(Fo.Line)) {
            Box(Modifier.fillMaxWidth((spent.toFloat() / budget.coerceAtLeast(1)).coerceIn(0f, 1f)).fillMaxHeight().background(LocalAccent.current))
        }
        val rows = remember(v, filter) {
            c.roster.filter { p ->
                when (filter) {
                    1 -> RevenueShare.status(c, p) == PayStatus.UNDERPAID
                    2 -> p.year != com.pocketcoach.engine.model.ClassYear.SR
                    else -> true
                }
            }.sortedByDescending { RevenueShare.payOf(c, it.id) * 10 + it.overall }
        }
        LazyColumn(Modifier.weight(1f)) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text("The national cap is ${Recruiting.money(RevenueShare.capK(c.season))} this year (up 4% a year); ${c.userTeam.school} gives football ${Recruiting.money(budget)}. " +
                        "Underpaid stars are more likely to transfer. Pay carries into next season, and what's left next year is what you can offer recruits.", style = FoType.small)
                    if (!canEdit) Text("As ${c.role.label} you can see the pay, but the head coach sets it.", style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(top = 4.dp))
                    msg?.let { Text(it, style = FoType.bodyStrong.copy(color = Fo.Gold), modifier = Modifier.padding(top = 6.dp)) }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
                        MiniChip("Everyone", filter == 0, Modifier) { filter = 0 }
                        MiniChip("Underpaid", filter == 1, Modifier) { filter = 1 }
                        MiniChip("Returning", filter == 2, Modifier) { filter = 2 }
                    }
                    if (canEdit) {
                        Gap(8.dp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SmallButton("Staff split", Modifier.weight(1f)) { vm.update { RevenueShare.staffSplit(it); msg = "Staff split the budget by value." } }
                            SmallButton("Pay the underpaid", Modifier.weight(1f)) { vm.update { val g = RevenueShare.topUp(it); msg = if (g > 0) "Gave ${Recruiting.money(g)} to underpaid players." else "No room left to give." } }
                        }
                        ToggleRow("Staff give out leftover money each season", ps.staffTopUp) { on -> vm.update { RevenueShare.state(it).staffTopUp = on } }
                    }
                }
            }
            item { TableHeader("Player" to 3f, "Fair" to 1f, "Pay" to 1.2f, end = setOf(1, 2)) }
            items(rows, key = { it.id }) { p ->
                val pay = RevenueShare.payOf(c, p.id)
                val status = RevenueShare.status(c, p)
                Hairline(Fo.LineSoft)
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(3f)) {
                            Text("${p.position.label} ${p.name}", style = FoType.small.copy(color = Fo.Text, fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${p.overall} OVR · ${p.year.label} · ${status.label}", style = FoType.small.copy(fontSize = 11.sp, color = when (status) {
                                PayStatus.UNDERPAID -> Fo.Bad; PayStatus.OVERPAID -> Fo.Gold; else -> Fo.Muted
                            }))
                        }
                        Text(Recruiting.money(RevenueShare.fairK(c, p)), style = FoType.data.copy(fontSize = 13.sp, color = Fo.Text2), modifier = Modifier.weight(1f), textAlign = TextAlign.End)
                        Text(Recruiting.money(pay), style = FoType.data.copy(fontSize = 15.sp), modifier = Modifier.weight(1.2f), textAlign = TextAlign.End)
                    }
                    if (canEdit) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                        SmallButton("−", Modifier.weight(1f), enabled = pay > 0) { vm.update { msg = RevenueShare.setPay(it, p.id, (pay - step(pay)).coerceAtLeast(0)) } }
                        SmallButton("Fair", Modifier.weight(1f)) { vm.update { msg = RevenueShare.setPay(it, p.id, RevenueShare.fairK(it, p)) } }
                        SmallButton("+", Modifier.weight(1f)) { vm.update { msg = RevenueShare.setPay(it, p.id, pay + step(pay)) } }
                    }
                }
            }
        }
    }
}

/** The recruiting trail: where you are on the calendar, your state pipelines, feeder high schools and summer camp. */
@Composable
fun PipelinesScreen(vm: AppViewModel, back: Screen) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val trail = RecruitingTrail.ensure(c)
    val accent = LocalAccent.current
    val period = RecruitingTrail.period(c)
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Recruiting trail", onBack = { vm.go(back) }, subtitle = "Calendar, pipelines and camps")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Panel("Now: ${period.label}") {
                Column(Modifier.padding(12.dp)) {
                    Text(period.rules, style = FoType.small.copy(color = Fo.Text))
                    RecruitingTrail.nextChange(c)?.let { Text(it, style = FoType.small, modifier = Modifier.padding(top = 4.dp)) }
                }
            }
            Panel("The calendar") {
                val r = c.regularWeeks
                listOf(
                    "Summer (June)" to "Quiet · your summer camp",
                    "Weeks 1 to ${r - 2}" to "Evaluation · official visits on home weekends",
                    "Week ${r - 1} to title week" to "Contact · in-home visits",
                    "Early signing period" to "End of title week",
                    "Bowls" to "Dead · no visits",
                    "January (portal)" to "Contact · in-home visits",
                    "Signing Day" to "Dead · calls only",
                    "Spring" to "Quiet · pick next summer's camp",
                ).forEachIndexed { i, (k, value) -> PanelRow(k, detail = value, first = i == 0) }
            }
            Panel("State pipelines", trailing = "Signees make them stronger") {
                val pipes = trail.pipelines.entries.sortedByDescending { it.value }
                if (pipes.isEmpty()) Text("None yet.", style = FoType.small, modifier = Modifier.padding(12.dp))
                pipes.take(12).forEach { (state, s) ->
                    Row(Modifier.fillMaxWidth().height(32.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(state, style = FoType.bodyStrong, modifier = Modifier.width(36.dp))
                        Box(Modifier.weight(1f).height(4.dp).background(Fo.Line)) {
                            Box(Modifier.fillMaxWidth((s / 100f).coerceIn(0f, 1f)).fillMaxHeight().background(accent))
                        }
                        Text(RecruitingTrail.pipelineLabel(s), style = FoType.small, modifier = Modifier.width(70.dp), textAlign = TextAlign.End)
                    }
                }
                Text("Effort on a prospect from a pipeline state goes further, and he starts out warmer toward you.", style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(12.dp))
            }
            Panel("Feeder high schools") {
                val feeders = trail.feeders.entries.filter { it.value >= RecruitingTrail.FEEDER_MIN }.sortedByDescending { it.value }
                if (feeders.isEmpty()) Text("Sign two players from the same high school to make it a feeder.", style = FoType.small, modifier = Modifier.padding(12.dp))
                feeders.take(10).forEachIndexed { i, (key, n) ->
                    PanelRow(key.substringBefore("|"), detail = key.substringAfter("|"), status = "$n players", first = i == 0)
                }
            }
            Panel("Last summer camp") {
                Column(Modifier.padding(12.dp)) {
                    if (trail.campReport.isEmpty()) Text("No camp report yet.", style = FoType.small)
                    trail.campReport.forEach { Text(it, style = FoType.small.copy(color = Fo.Text), modifier = Modifier.padding(vertical = 2.dp)) }
                    val plan = trail.campPlan
                    Text(
                        if (plan == null) "Next summer: pick a camp during spring practice (staff run a mega camp if you don't)."
                        else "Next summer: ${plan.kind.label}" + when (plan.kind) {
                            com.pocketcoach.engine.season.CampKind.POSITION -> " (${plan.group.label.lowercase()})"
                            com.pocketcoach.engine.season.CampKind.SATELLITE -> " in ${plan.state}"
                            else -> ""
                        } + ".",
                        style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
}
