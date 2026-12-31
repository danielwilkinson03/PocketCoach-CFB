package com.pocketcoach.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.PositionGroup
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.Ask
import com.pocketcoach.engine.season.Coach
import com.pocketcoach.engine.season.Conditioning
import com.pocketcoach.engine.season.Contracts
import com.pocketcoach.engine.season.Focus
import com.pocketcoach.engine.season.Interviews
import com.pocketcoach.engine.season.OfferStatus
import com.pocketcoach.engine.season.OffseasonStep
import com.pocketcoach.engine.season.PortalStage
import com.pocketcoach.engine.season.PositionCoach
import com.pocketcoach.engine.season.PositionCoaches
import com.pocketcoach.engine.season.Recruiting
import com.pocketcoach.engine.season.RecruitingTrail
import com.pocketcoach.engine.season.CampGroup
import com.pocketcoach.engine.season.CampKind
import com.pocketcoach.engine.season.CampPlan
import androidx.compose.foundation.horizontalScroll
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.Staff
import com.pocketcoach.engine.season.SpringBattle
import com.pocketcoach.engine.season.SpringGame
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.season.SummerFocus
import com.pocketcoach.engine.season.SummerLoad
import com.pocketcoach.engine.data.RosterGen

/** After the review: stay or take a job (with its contract), negotiate, or sign your school's extension. Then the offseason calendar begins. */
@Composable
fun CarouselScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    var pick by rememberSaveable { mutableIntStateOf(-1) }
    var signExt by rememberSaveable { mutableStateOf(true) }
    val mustLeave = c.fired
    val deal = Contracts.state(c)
    val mine = Contracts.contract(c)
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Coaching carousel", onBack = { vm.go(Screen.Review) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PcCard(Modifier.fillMaxWidth()) {
                Text("Your contract", style = FoType.small)
                Text(if (mustLeave) "Ended at ${c.userTeam.school}" else Contracts.line(mine), style = FoType.bodyStrong)
                if (!mustLeave && mine.yearsLeft > 0) Text("Buyout to leave: ${Recruiting.money(Contracts.leaveBuyoutK(mine))}", style = FoType.small.copy(color = Fo.Muted))
                if (deal.lastPayoutK > 0) Text("${c.userTeam.school} pays you ${Recruiting.money(deal.lastPayoutK)} in buyout money.", style = FoType.small.copy(color = Fo.Good))
            }
            if (c.offers.isEmpty()) PcCard(Modifier.fillMaxWidth()) {
                Text(if (c.farewellSeason > c.season) "No job offers: everyone knows ${c.farewellSeason} is your last season." else "No schools called this year.", style = FoType.body)
            }
            if (!mustLeave) {
                PcCard(Modifier.fillMaxWidth(), highlight = pick == -1, onClick = { pick = -1 }) {
                    Text("Stay at ${c.userTeam.school}", style = FoType.bodyStrong)
                    Text("Keep building your program. Your commits and NIL deals stay with you.", style = FoType.small)
                    val ext = deal.extension
                    if (ext != null) {
                        Gap(4.dp)
                        Text("Extension offered ${deal.extensionNote}:", style = FoType.small.copy(color = Fo.Gold))
                        Text(Contracts.termsLine(ext), style = FoType.bodyStrong)
                        if (mine.yearsLeft == 0) {
                            Text("Your deal has run out, so staying means signing it.", style = FoType.small.copy(color = Fo.Muted))
                        } else if (pick == -1) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                                MiniChip("Sign it", signExt, Modifier.weight(1f)) { signExt = true }
                                MiniChip("Keep my deal", !signExt, Modifier.weight(1f)) { signExt = false }
                            }
                        }
                    } else if (mine.yearsLeft == 0) {
                        Text("Your deal has run out. Staying means a one-year deal at the same pay.", style = FoType.small.copy(color = Fo.Muted))
                    }
                }
            } else {
                Text(
                    if (deal.notRenewed) "Your contract ran out and ${c.userTeam.school} chose not to renew it. Pick a new job to keep your career going."
                    else "You were fired. Pick a new job to keep your career going.",
                    style = FoType.bodyStrong.copy(color = Fo.Bad),
                )
                Text("Or walk away from coaching instead:", style = FoType.small)
                RetirementCard(vm, c)
            }
            c.offers.toList().forEachIndexed { i, o ->
                val t = c.info(o.teamId)
                val terms = Contracts.terms(c, o)
                PcCard(Modifier.fillMaxWidth(), highlight = pick == i, onClick = { pick = i; vm.haptics.tick() }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TeamBadge(t)
                        HGap()
                        Column(Modifier.weight(1f)) {
                            Text("${o.role.longLabel}, ${t.school}", style = FoType.bodyStrong)
                            Text(o.pitch, style = FoType.small)
                            val offerAd = com.pocketcoach.engine.season.AthleticDirectors.forSchool(c, o.teamId, c.season)
                            Text("AD: ${offerAd.name} (${offerAd.style.label.lowercase()})", style = FoType.small.copy(color = Fo.Text2))
                            Text("${t.conference} · team rating ${c.ts(o.teamId)?.rating ?: t.overall}", style = FoType.small.copy(color = Fo.Muted))
                        }
                    }
                    Gap(4.dp)
                    when (o.status) {
                        OfferStatus.INTERVIEW -> {
                            val style = Interviews.style(c, o)
                            Text("Interview first · ${Interviews.interviewer(o)}: ${style.label}", style = FoType.bodyStrong.copy(color = Fo.Gold))
                            Text(style.blurb, style = FoType.small)
                            Text("Your chances: ${Interviews.outlook(c, o)} · pays about ${Recruiting.money(terms.salaryK)} a year", style = FoType.small.copy(color = Fo.Muted))
                            Gap(4.dp)
                            SmallButton("Go to the interview", Modifier.fillMaxWidth()) { vm.go(Screen.Interview(o.teamId)) }
                        }
                        OfferStatus.PASSED -> {
                            Text("Not hired", style = FoType.bodyStrong.copy(color = Fo.Bad))
                            o.interview?.let { Text(it.feedback, style = FoType.small) }
                        }
                        OfferStatus.OFFERED -> {
                            o.interview?.let { Text("Interview: ${Interviews.grade(it.score - Interviews.resume(c, o))} · ${it.feedback}", style = FoType.small.copy(color = Fo.Good)) }
                            Text(Contracts.termsLine(terms), style = FoType.bodyStrong.copy(color = Fo.Gold))
                            if (!mustLeave && mine.yearsLeft > 0) {
                                val buyout = Recruiting.money(Contracts.leaveBuyoutK(mine))
                                Text(if (Contracts.newSchoolPaysBuyout(c, o)) "They'll pay your $buyout buyout." else "You'd pay your own $buyout buyout.", style = FoType.small)
                            }
                            if (o.talks.isNotEmpty()) {
                                Text(o.talks, style = FoType.small.copy(color = Fo.Text2))
                            } else if (pick == i) {
                                Gap(4.dp)
                                Text("Negotiate (one try). Leverage: ${leverageWord(Contracts.leverage(c, o))}", style = FoType.small)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                                    Ask.entries.forEach { ask ->
                                        SmallButton(ask.label, Modifier.weight(1f)) {
                                            vm.update { Contracts.negotiate(it, o, ask) }
                                            if (o !in c.offers) pick = -1
                                            vm.haptics.tick()
                                        }
                                    }
                                }
                                Text(Ask.entries.joinToString(" ") { it.blurb }, style = FoType.small.copy(color = Fo.Muted))
                            }
                        }
                    }
                }
            }
        }
        Box(Modifier.padding(14.dp)) {
            val picked = c.offers.getOrNull(pick)?.takeIf { it.status == OfferStatus.OFFERED }
            val canGo = !mustLeave || picked != null || Interviews.takeable(c).isEmpty()
            BigButton(if (picked != null) "Take the job" else "Start the offseason", Modifier.fillMaxWidth(), gold = true, enabled = canGo) {
                vm.beginOffseason(picked, signExt)
            }
        }
    }
}

private fun leverageWord(l: Double) = when {
    l >= 0.6 -> "strong"
    l >= 0.35 -> "fair"
    else -> "weak"
}

/** The offseason calendar: keep your players, the portal window, Signing Day, spring practice. */
@Composable
fun OffseasonScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val st = Recruiting.state(c)
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("${c.season + 1} offseason: ${c.offseasonStep.label}", onBack = null, right = { SmallButton("News") { vm.go(Screen.News(Screen.Offseason)) } })
        OffseasonSteps(c.offseasonStep)
        if (com.pocketcoach.engine.season.PositionChanges.windowOpen(c)) {
            val n = c.positionMoves.count { it.season == c.season }
            SmallButton("Position changes" + if (n > 0) " ($n this offseason)" else "", Modifier.fillMaxWidth().padding(horizontal = 10.dp)) { vm.go(Screen.Positions()) }
        }
        if (c.offseasonStep != OffseasonStep.PORTAL_KEEP && c.offseasonStep != OffseasonStep.NONE) {
            // The first step shows these as big buttons; later steps keep a short row of the same links.
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallButton("Coaching staff") { vm.go(Screen.Staff) }
                SmallButton("Facilities") { vm.go(Screen.Facilities) }
                SmallButton("Athletic director" + if (c.role == Role.HC && c.ad?.meeting != null) " (wants to meet)" else "", selected = c.role == Role.HC && c.ad?.meeting != null) { vm.go(Screen.AthleticDirector) }
                if (com.pocketcoach.engine.season.FutureSchedule.available()) SmallButton("Future schedules") { vm.go(Screen.FutureSchedule) }
            }
        }
        when (c.offseasonStep) {
            OffseasonStep.PORTAL_KEEP -> KeepStep(vm, c)
            OffseasonStep.PORTAL -> PortalStep(vm, c)
            OffseasonStep.SIGNING -> SigningStep(vm, c)
            OffseasonStep.SPRING -> SpringStep(vm, c)
            OffseasonStep.DRAFT -> DraftStep(vm, c)
            OffseasonStep.SUMMER -> SummerStep(vm, c)
            OffseasonStep.NONE -> Box(Modifier.weight(1f)) { BigButton("Back to the season", Modifier.fillMaxWidth().padding(14.dp)) { vm.go(Screen.Hub()) } }
        }
        @Suppress("UNUSED_VARIABLE") val unused = st
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.KeepStep(vm: AppViewModel, c: com.pocketcoach.engine.season.Career) {
    val st = Recruiting.state(c)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
        c.news.take(4).forEach { Text("• $it", style = FoType.small) }
        NflJanuary(vm, c)
        Gap()
        BigButton("Rules committee", Modifier.fillMaxWidth(), sub = rulebookLine(c)) { vm.go(Screen.Rulebook) }
        if (c.farewellSeason == 0) {
            SectionLabel("Retirement")
            RetirementCard(vm, c)
        }
        // The same front-office pages the Career tab opens in season (each page itself limits what a coordinator can change).
        Gap()
        BigButton("Coaching staff", Modifier.fillMaxWidth(), sub = staffLine(c)) { vm.go(Screen.Staff) }
        Gap(6.dp)
        BigButton("Facilities", Modifier.fillMaxWidth(), sub = facilitiesLine(c)) { vm.go(Screen.Facilities) }
        Gap(6.dp)
        BigButton("Athletic director", Modifier.fillMaxWidth(), sub = adLine(c) + if (c.role == Role.HC && c.ad?.meeting != null) " · wants to meet" else "") { vm.go(Screen.AthleticDirector) }
        if (com.pocketcoach.engine.season.FutureSchedule.available()) {
            Gap(6.dp)
            BigButton("Future schedules", Modifier.fillMaxWidth(), sub = futureScheduleLine(c)) { vm.go(Screen.FutureSchedule) }
        }
        SectionLabel("Players asking for a raise")
        Text("Before the portal opens (January 2), breakout players want raises. A raise comes from next season's school pay (revenue sharing) if there's room, otherwise from booster NIL. Say no and they may enter the portal.", style = FoType.small)
        Gap(6.dp)
        if (st.raises.isEmpty()) PcCard(Modifier.fillMaxWidth()) { Text("Nobody is asking this year.", style = FoType.small) }
        st.raises.forEach { r ->
            val p = c.roster.firstOrNull { it.id == r.playerId } ?: return@forEach
            PcCard(Modifier.fillMaxWidth().padding(vertical = 3.dp), highlight = r.answer == null) {
                Text("${p.position.label} ${p.name} (${p.overall}, ${p.classLabel})", style = FoType.bodyStrong)
                Text("Earns ${Recruiting.money(com.pocketcoach.engine.season.RevenueShare.payOf(c, p.id))}; wants ${Recruiting.money(r.askK)} more next season. Room: ${Recruiting.money(com.pocketcoach.engine.season.RevenueShare.nextRoomK(c).coerceAtLeast(0))} school pay, ${Recruiting.money(Recruiting.nilLeftK(c).coerceAtLeast(0))} NIL.", style = FoType.small)
                Gap(4.dp)
                when (r.answer) {
                    null -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SmallButton("Pay him", Modifier.weight(1f)) { vm.update { Recruiting.answerRaise(it, r, true) } }
                        SmallButton("Say no", Modifier.weight(1f)) { vm.update { Recruiting.answerRaise(it, r, false) } }
                    }
                    true -> Text("Paid. He's staying.", style = FoType.small.copy(color = Fo.Good))
                    false -> Text("Turned down. He might transfer.", style = FoType.small.copy(color = Fo.Bad))
                }
            }
        }
    }
    Column(Modifier.padding(14.dp)) {
        BigButton("Open the transfer portal", Modifier.fillMaxWidth(), gold = true) { vm.offseasonNext() }
        Gap(8.dp)
        SmallButton("Sim to Signing Day (staff handle raises and the portal)", Modifier.fillMaxWidth()) { vm.simToSigningDay() }
    }
}

private fun staffLine(c: com.pocketcoach.engine.season.Career): String {
    val open = listOf(Role.OC, Role.DC).filter { it != c.role && Staff.coach(c, it) == null }
    return if (open.isNotEmpty()) "Open job: ${open.joinToString { it.longLabel }}" else "Payroll ${Recruiting.money(Staff.payrollK(c))} of ${Recruiting.money(Staff.budgetK(c))}"
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.PortalStep(vm: AppViewModel, c: com.pocketcoach.engine.season.Career) {
    val st = Recruiting.state(c)
    var showMine by rememberSaveable { mutableStateOf(false) }
    var pos by rememberSaveable { mutableStateOf<String?>(null) }
    val v = vm.version
    val list = remember(v, showMine, pos) {
        Recruiting.portalPlayers(c).filter { if (showMine) it.fromTeam == c.userTeamId else it.fromTeam != c.userTeamId }
            .filter { pos == null || it.position.name == pos }
            .sortedWith(compareByDescending<com.pocketcoach.engine.season.Prospect> { it.committedTo == c.userTeamId }.thenByDescending { it.trueOverall })
    }
    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
        PcCard(Modifier.fillMaxWidth()) {
            Text("Portal window, day ${st.portalRound.coerceAtMost(3)} of 3 · ${st.hoursLeft} hours", style = FoType.bodyStrong)
            Text("Transfers show their real ratings. ${st.departing.size} of your players entered. Open roster spots: ${Recruiting.openSpots(c)}.", style = FoType.small)
            val needs = Position.entries.filter { SeasonEngine.needAt(c, it) > 0 }
            if (needs.isNotEmpty()) Text("Needs: ${needs.joinToString { it.label }}", style = FoType.small.copy(color = Fo.Gold))
        }
        Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("Available", Modifier.weight(1f), selected = !showMine) { showMine = false }
            SmallButton("Your departures", Modifier.weight(1f), selected = showMine) { showMine = true }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            MiniChip("All", pos == null, Modifier.weight(1f)) { pos = null }
            listOf(Position.QB, Position.RB, Position.WR, Position.OL, Position.DL, Position.LB, Position.CB, Position.S).forEach { p ->
                MiniChip(p.label, pos == p.name, Modifier.weight(1f)) { pos = if (pos == p.name) null else p.name }
            }
        }
        Gap(6.dp)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
            items(list, key = { it.id }) { p -> ProspectRow(c, p) { vm.go(Screen.Prospect(p.id, Screen.Offseason)) } }
        }
    }
    Box(Modifier.padding(14.dp)) {
        BigButton(if (st.portalStage == PortalStage.OPEN && st.portalRound < 3) "Next portal day" else "Close the portal", Modifier.fillMaxWidth(), gold = true) {
            if (st.portalStage == PortalStage.OPEN && st.portalRound < 3) vm.portalNextDay()
            else vm.offseasonNext()
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.SigningStep(vm: AppViewModel, c: com.pocketcoach.engine.season.Career) {
    val st = Recruiting.state(c)
    // Once the show has started, the step is the show; moving on goes to spring practice.
    val show = com.pocketcoach.engine.season.SigningDay.show(c, national = true)
    if (show != null) {
        Text(show.dateLabel, style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(horizontal = 14.dp))
        SigningShowBody(vm, c, show, doneLabel = "On to spring practice") { vm.offseasonNext() }
        return
    }
    val mine = st.prospects.filter { it.committedTo == c.userTeamId }.sortedByDescending { it.stars * 100 + it.trueOverall }
    val battles = st.board.mapNotNull { id -> st.prospects.firstOrNull { it.id == id } }.filter { it.committedTo == null && !it.signed }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
        c.news.take(3).forEach { Text("• $it", style = FoType.small) }
        SectionLabel("National Signing Day: ${com.pocketcoach.engine.season.SigningDay.dateLabel(com.pocketcoach.engine.season.SigningDay.nationalDate(c.season))}")
        Text("Every uncommitted prospect picks a school today, most of them live on TV with a table of hats. Commits can still flip. It's a dead period (no visits), but you have ${st.hoursLeft} hours for last calls: open a prospect.", style = FoType.small)
        Gap(6.dp)
        battles.forEach { p -> ProspectRow(c, p) { vm.go(Screen.Prospect(p.id, Screen.Offseason)) }; Gap(4.dp) }
        SectionLabel("Your class so far (${mine.count { !it.transfer }} recruits, ${mine.count { it.transfer }} transfers)")
        val early = Recruiting.earlyEnrollees(c).size
        if (early > 0) Text("$early already enrolled in January and will go through spring practice.", style = FoType.small)
        mine.forEach { p -> ProspectRow(c, p) { vm.go(Screen.Prospect(p.id, Screen.Offseason)) }; Gap(4.dp) }
    }
    Box(Modifier.padding(14.dp)) {
        BigButton("Watch the Signing Day show", Modifier.fillMaxWidth(), gold = true) { vm.watchSigningDay() }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.SpringStep(vm: AppViewModel, c: com.pocketcoach.engine.season.Career) {
    var focus by rememberSaveable { mutableStateOf(Focus.FUNDAMENTALS) }
    val spring = SpringGame.state(c)
    var squad by rememberSaveable { mutableIntStateOf(spring.userSquad) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
        c.news.take(2).forEach { Text("• $it", style = FoType.small.copy(color = Fo.Gold)) }
        SectionLabel("Spring practice focus")
        Text("Players in the focus groups grow extra this offseason (Fundamentals: a little for everyone).", style = FoType.small)
        Gap(6.dp)
        Focus.entries.forEach { f -> SmallButton(f.label, Modifier.fillMaxWidth().padding(vertical = 3.dp), selected = focus == f) { focus = f } }
        SectionLabel("Spring game: Team ${spring.nameA} vs Team ${spring.nameB}")
        if (spring.played) {
            PcCard(Modifier.fillMaxWidth()) {
                val a = "Team ${spring.nameA}"; val b = "Team ${spring.nameB}"
                Text(if (spring.scoreA >= spring.scoreB) "$a ${spring.scoreA}, $b ${spring.scoreB}" else "$b ${spring.scoreB}, $a ${spring.scoreA}", style = FoType.bodyStrong)
                if (spring.staffRan) Text("Your staff ran it.", style = FoType.small.copy(color = Fo.Muted))
                spring.standouts.forEach { Text(it, style = FoType.small) }
            }
            Gap(6.dp)
            SpringBattlesCard(c, spring.battles, decided = true)
        } else {
            Text("The returning players and early enrollees split into two squads. The players in each position battle start for opposite squads, and the job goes to whoever plays better.", style = FoType.small)
            Gap(6.dp)
            SpringBattlesCard(c, spring.battles, decided = false)
            Gap(6.dp)
            Text("Coach which squad?", style = FoType.small)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallButton("Team ${spring.nameA}", Modifier.weight(1f), selected = squad == 0) { squad = 0 }
                SmallButton("Team ${spring.nameB}", Modifier.weight(1f), selected = squad == 1) { squad = 1 }
            }
            Gap(6.dp)
            val chair = when (c.role) { Role.OC -> "the offense"; Role.DC -> "the defense"; Role.HC -> "your usual side" }
            BigButton("Call the plays", Modifier.fillMaxWidth(), sub = "Full game. You call $chair for your squad.") { vm.startSpringGame(PlayMode.FULL, watch = false, squad = squad) }
            Gap(6.dp)
            BigButton("Key moments", Modifier.fillMaxWidth(), sub = "The sim plays routine drives; you take over when it matters.") { vm.startSpringGame(PlayMode.KEY_MOMENTS, watch = false, squad = squad) }
            Gap(6.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BigButton("Watch it", Modifier.weight(1f), sub = "Staff call both sides") { vm.startSpringGame(PlayMode.FULL, watch = true, squad = squad) }
                BigButton("Quick sim", Modifier.weight(1f), sub = "Final and box score") { vm.startSpringGame(PlayMode.QUICK_SIM, watch = true, squad = squad) }
            }
        }
        val early = Recruiting.earlyEnrollees(c).sortedByDescending { it.stars * 100 + it.trueOverall }
        SectionLabel("Early enrollees on campus (${early.size})")
        if (early.isEmpty()) Text("None of your signees enrolled in January. The whole class arrives in the summer.", style = FoType.small)
        else {
            Text("They finished high school in December and practice this spring: they grow extra and play in the spring game.", style = FoType.small)
            Gap(6.dp)
            early.forEach { p -> ProspectRow(c, p) { vm.go(Screen.Prospect(p.id, Screen.Offseason)) }; Gap(4.dp) }
        }
        NationalClasses(c)
        if (com.pocketcoach.engine.season.RulesCommittee.pending(c) != null) {
            SectionLabel("Last call on the rules")
            BigButton("Rules committee", Modifier.fillMaxWidth(), sub = rulebookLine(c)) { vm.go(Screen.Rulebook) }
        }
        SummerCampPicker(vm, c)
        SectionLabel("Retirement")
        RetirementCard(vm, c)
        SectionLabel("Next")
        Text("Summer signees join after spring; set the depth chart in week 1. Battle winners start ahead of the player they beat.", style = FoType.small.copy(color = Fo.Muted))
    }
    Box(Modifier.padding(14.dp)) {
        BigButton(if (spring.played) "End spring, then NFL Draft night" else "Let the staff run the spring game, then NFL Draft night", Modifier.fillMaxWidth(), gold = true) { vm.offseasonNext(focus) }
    }
}

/** The spring position battles: who is in each, and (once played) who won and why. */
@Composable
fun SpringBattlesCard(c: com.pocketcoach.engine.season.Career, battles: List<SpringBattle>, decided: Boolean) {
    val byId = c.roster.associateBy { it.id }
    val s = c.spring
    PcCard(Modifier.fillMaxWidth()) {
        Text("Position battles", style = FoType.bodyStrong)
        if (battles.isEmpty()) Text("No close battles this spring: every starting job is clear.", style = FoType.small)
        battles.forEach { b ->
            val inc = byId[b.incumbentId] ?: return@forEach
            val ch = byId[b.challengerId] ?: return@forEach
            Gap(4.dp)
            if (decided && b.winnerId != null) {
                val w = if (b.winnerId == inc.id) inc else ch
                val l = if (w == inc) ch else inc
                val verb = if (w == ch) "wins the job over" else "holds off"
                Text("${b.position.label}: ${w.name} $verb ${l.lastName}", style = FoType.small.copy(color = Fo.Good))
                if (b.note.isNotEmpty()) Text(b.note, style = FoType.small.copy(color = Fo.Muted))
            } else {
                Text("${b.position.label}: ${inc.lastName} (${inc.overall}, ${s?.nameA ?: "A"}) vs ${ch.lastName} (${ch.overall}, ${s?.nameB ?: "B"})", style = FoType.small)
            }
        }
    }
}

/** Signing Day results across the country: the top classes and where the recruits you chased signed. */
@Composable
private fun NationalClasses(c: com.pocketcoach.engine.season.Career) {
    val top = com.pocketcoach.engine.season.League.topClasses(c, 10)
    if (top.isEmpty()) return
    val st = Recruiting.state(c)
    val lost = st.board.mapNotNull { id -> st.prospects.firstOrNull { it.id == id } }
        .filter { !it.transfer && it.committedTo != null && it.committedTo != c.userTeamId }.sortedByDescending { it.stars * 100 + it.trueOverall }.take(6)
    SectionLabel("National top classes")
    PcCard(Modifier.fillMaxWidth()) {
        val yours = Recruiting.classRank(c)
        top.forEach { (id, prog) ->
            val shown = prog.classRank + if (yours <= prog.classRank) 1 else 0
            KeyValue("No. $shown ${c.info(id).school}", "${prog.signeeStars.count { it == 5 }}× 5★ · ${prog.signeeStars.count { it == 4 }}× 4★ · ${prog.signees.size} signed")
        }
        Text("Yours: No. $yours. Every school's signees join its roster next season.", style = FoType.small.copy(color = Fo.Muted))
    }
    if (lost.isNotEmpty()) {
        SectionLabel("Recruits you chased who signed elsewhere")
        PcCard(Modifier.fillMaxWidth()) {
            lost.forEach { p -> KeyValue("${p.stars}★ ${p.position.label} ${p.name}", c.info(p.committedTo!!).school) }
            Text("You'll see them on those rosters, and across the field, from next season.", style = FoType.small.copy(color = Fo.Muted))
        }
    }
}

/** Coaching staff: your coordinators (or head coach), the budget, and the hiring pool. */
@Composable
fun StaffScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    var msg by remember { mutableStateOf<String?>(null) }
    var confirmFire by remember { mutableStateOf<Coach?>(null) }
    confirmFire?.let { co ->
        AlertDialog(
            onDismissRequest = { confirmFire = null },
            title = { Text("Fire ${co.name}?", style = FoType.title) },
            text = { Text("${co.name} (${co.role.longLabel}) will be let go. This can't be undone.", style = FoType.body) },
            confirmButton = { TextButton(onClick = { confirmFire = null; vm.update { Staff.fire(it, co) } }) { Text("YES, FIRE", style = FoType.label.copy(color = Fo.Bad)) } },
            dismissButton = { TextButton(onClick = { confirmFire = null }) { Text("CANCEL", style = FoType.label) } },
            containerColor = Fo.Card,
        )
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Coaching staff", onBack = { vm.go(if (c.phase == com.pocketcoach.engine.season.SeasonPhase.OFFSEASON) Screen.Offseason else Screen.Hub(com.pocketcoach.app.HubTab.CAREER)) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            PcCard(Modifier.fillMaxWidth()) {
                KeyValue("Coordinator budget", Recruiting.money(Staff.budgetK(c)))
                KeyValue("Payroll", Recruiting.money(Staff.payrollK(c)))
                KeyValue("Extra recruiting hours from staff", "+${Staff.recruitingHours(c)} / week")
            }
            SectionLabel("Your staff")
            c.staff.sortedBy { it.role.ordinal }.forEach { co ->
                CoachCard(co) {
                    if (c.role == Role.HC && co.role != Role.HC) SmallButton("Fire", Modifier.fillMaxWidth()) { confirmFire = co }
                }
            }
            if (c.role != Role.HC) Text("The head coach hires and fires coordinators.", style = FoType.small.copy(color = Fo.Muted))
            SectionLabel("Coaching tree")
            PcCard(Modifier.fillMaxWidth(), onClick = { vm.go(Screen.CoachingTree(Screen.Staff)) }) {
                Text(coachingTreeLine(c), style = FoType.bodyStrong)
                Text("Coaches marked \"Your coaching tree\" in the hiring pool worked under you before. They know your system and cost about 10% less.", style = FoType.small.copy(color = Fo.Muted))
            }
            if (c.role == Role.HC && c.coachPool.isNotEmpty()) {
                SectionLabel("Available coaches")
                msg?.let { Text(it, style = FoType.bodyStrong.copy(color = Fo.Bad)) }
                c.coachPool.sortedWith(compareBy<Coach> { it.role.ordinal }.thenByDescending { it.overall }).forEach { co ->
                    CoachCard(co) { SmallButton("Hire as ${co.role.label}", Modifier.fillMaxWidth()) { vm.update { msg = Staff.hire(it, co) } } }
                }
            } else if (c.role == Role.HC) {
                Text("New coaches become available after the season.", style = FoType.small.copy(color = Fo.Muted))
            }
            PositionStaffSection(vm, c)
        }
    }
}

/** Position coaches: one per group, with each one's edge in growth and recruiting, plus candidates to replace him. */
@Composable
private fun PositionStaffSection(vm: AppViewModel, c: com.pocketcoach.engine.season.Career) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    var confirmFire by remember { mutableStateOf<PositionCoach?>(null) }
    confirmFire?.let { co ->
        AlertDialog(
            onDismissRequest = { confirmFire = null },
            title = { Text("Fire ${co.name}?", style = FoType.title) },
            text = { Text("A graduate assistant will coach the ${co.group.label} group until you hire someone or the next season starts.", style = FoType.body) },
            confirmButton = { TextButton(onClick = { confirmFire = null; vm.update { PositionCoaches.fire(it, co) } }) { Text("YES, FIRE", style = FoType.label.copy(color = Fo.Bad)) } },
            dismissButton = { TextButton(onClick = { confirmFire = null }) { Text("CANCEL", style = FoType.label) } },
            containerColor = Fo.Card,
        )
    }
    SectionLabel("Position coaches")
    PcCard(Modifier.fillMaxWidth()) {
        KeyValue("Position coach budget", Recruiting.money(PositionCoaches.budgetK(c)))
        KeyValue("Payroll", Recruiting.money(PositionCoaches.payrollK(c)))
        Text("Each one helps his own players grow and helps recruit his position, compared with the staff a school like yours usually has.", style = FoType.small.copy(color = Fo.Muted))
        Text(when (c.role) {
            Role.HC -> "You hire all of them."
            Role.OC -> "You run the offensive position coaches. The head coach picks the rest."
            Role.DC -> "You run the defensive position coaches. The head coach picks the rest."
        }, style = FoType.small.copy(color = Fo.Muted))
    }
    msg?.let { Text(it, style = FoType.bodyStrong.copy(color = Fo.Bad)) }
    PositionGroup.entries.forEach { g ->
        val co = PositionCoaches.coach(c, g)
        val manage = PositionCoaches.canManage(c, g)
        val pool = PositionCoaches.candidates(c, g)
        PcCard(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
            Text("${PositionCoaches.title(g)}: ${co?.name ?: "Open (graduate assistant)"}", style = FoType.bodyStrong)
            if (co != null) {
                Text("Age ${co.age} · ${Recruiting.money(co.salaryK)}/yr" + (if (co.years > 0) " · ${co.years} yr on staff" else ""), style = FoType.small)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Recruiting ${co.recruiting}", style = FoType.small)
                    Text("Development ${co.development}", style = FoType.small)
                }
            }
            val rec = PositionCoaches.recruitingFactor(c, g.samplePosition())
            Text("Growth ${PositionCoaches.edgeText(PositionCoaches.developmentFactor(c, g))} · recruiting ${PositionCoaches.edgeText(rec)}" +
                (if (PositionCoaches.offseasonBonus(c, g) > 0) " · +1 offseason growth" else ""), style = FoType.small.copy(color = Fo.Gold))
            if (manage) {
                Gap(4.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (pool.isNotEmpty()) SmallButton(if (open == g.name) "Hide candidates" else "Candidates (${pool.size})", Modifier.weight(1f)) { open = if (open == g.name) null else g.name }
                    if (co != null) SmallButton("Fire", Modifier.weight(1f)) { confirmFire = co }
                }
            }
            if (open == g.name) pool.forEach { cand ->
                Gap(6.dp)
                Text(cand.name, style = FoType.bodyStrong)
                Text("Recruiting ${cand.recruiting} · Development ${cand.development} · age ${cand.age} · ${Recruiting.money(cand.salaryK)}/yr", style = FoType.small)
                SmallButton("Hire ${cand.name.substringAfterLast(' ')}", Modifier.fillMaxWidth()) { vm.update { msg = PositionCoaches.hire(it, cand) } }
            }
        }
    }
}

/** A position in the group, for the recruiting edge (every position in a group shares its coach). */
private fun PositionGroup.samplePosition(): Position = Position.entries.first { it.group == this }

@Composable
private fun CoachCard(co: Coach, actions: @Composable () -> Unit) {
    PcCard(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text("${co.role.longLabel}: ${co.name}", style = FoType.bodyStrong)
        if (co.alumNote.isNotBlank()) Text(co.alumNote, style = FoType.small.copy(color = Fo.Gold))
        Text("${co.scheme.label} · age ${co.age} · ${if (co.salaryK > 0) Recruiting.money(co.salaryK) + "/yr" else ""}", style = FoType.small)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Play calling ${co.calling}", style = FoType.small.copy(color = Fo.Gold))
            Text("Recruiting ${co.recruiting}", style = FoType.small)
            Text("Development ${co.development}", style = FoType.small)
        }
        Gap(4.dp)
        actions()
    }
}

/** Pick next June's summer camp. It runs when the next recruiting class is set up, before the season. */
@Composable
private fun SummerCampPicker(vm: AppViewModel, c: com.pocketcoach.engine.season.Career) {
    val plan = c.trail.campPlan ?: CampPlan()
    SectionLabel("Summer camp (June)")
    Text("Prospects who work out for your staff get scouted and warm up to you before the season starts.", style = FoType.small)
    Gap(6.dp)
    CampKind.entries.forEach { k ->
        SmallButton(k.label, Modifier.fillMaxWidth().padding(vertical = 3.dp), selected = plan.kind == k) {
            vm.update { cc ->
                val state = plan.state.ifEmpty { RecruitingTrail.campStates(cc).firstOrNull { it != cc.userTeam.state } ?: "TX" }
                cc.trail.campPlan = CampPlan(k, state, plan.group)
            }
        }
    }
    Text(plan.kind.blurb, style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(top = 4.dp))
    when (plan.kind) {
        CampKind.POSITION -> Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CampGroup.entries.filter { g -> g.positions.any { Recruiting.ownsPosition(c.role, it) } }.forEach { g ->
                MiniChip(g.label, plan.group == g, Modifier) { vm.update { it.trail.campPlan = CampPlan(CampKind.POSITION, plan.state, g) } }
            }
        }
        CampKind.SATELLITE -> Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RecruitingTrail.campStates(c).forEach { s ->
                val pipe = RecruitingTrail.pipeline(c, s)
                MiniChip(if (pipe >= 15) "$s · ${RecruitingTrail.pipelineLabel(pipe)}" else s, plan.state == s, Modifier) {
                    vm.update { it.trail.campPlan = CampPlan(CampKind.SATELLITE, s, plan.group) }
                }
            }
        }
        CampKind.MEGA -> {}
    }
}

/** Summer strength and conditioning: a focus and a load per position group, then the new season. */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.SummerStep(vm: AppViewModel, c: com.pocketcoach.engine.season.Career) {
    SummerContent(c, vm.version, { block -> vm.update(block) }) { vm.offseasonNext() }
}

/** The summer screen's content, split from the view model so screenshot tests can draw it. */
@Composable
internal fun androidx.compose.foundation.layout.ColumnScope.SummerContent(
    c: com.pocketcoach.engine.season.Career,
    version: Int,
    update: ((com.pocketcoach.engine.season.Career) -> Unit) -> Unit,
    next: () -> Unit,
) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
        c.news.take(2).forEach { Text("• $it", style = FoType.small.copy(color = Fo.Gold)) }
        SectionLabel("Summer strength and conditioning")
        Text("Pick what each position group works on in June and July. Most choices trade one thing for another. Freshmen change the most.", style = FoType.small)
        Text("Weight room: ${com.pocketcoach.engine.season.Facilities.level(c, com.pocketcoach.engine.season.FacilityArea.WEIGHT_ROOM).level} of 5 stars (better rooms mean bigger changes).", style = FoType.small.copy(color = Fo.Muted))
        Gap(6.dp)
        Conditioning.groupsInOrder.forEach { g ->
            if (c.roster.none { it.position.group == g }) return@forEach
            val mine = Conditioning.userSets(c.role, g)
            val choice = Conditioning.choiceFor(c, g)
            val preview = remember(version, choice) { Conditioning.preview(c, g, choice) }
            PcCard(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(g.label, style = FoType.bodyStrong, modifier = Modifier.weight(1f))
                    Text(if (mine) preview else "Strength staff: ${choice.focus.label}", style = FoType.small.copy(color = Fo.Muted))
                }
                if (mine) {
                    Gap(4.dp)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        SummerFocus.entries.forEach { f ->
                            MiniChip(f.label, choice.focus == f, Modifier) { update { Conditioning.setChoice(it, g, choice.copy(focus = f)) } }
                        }
                    }
                    Gap(4.dp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        SummerLoad.entries.forEach { l ->
                            MiniChip(l.label, choice.load == l, Modifier.weight(1f)) { update { Conditioning.setChoice(it, g, choice.copy(load = l)) } }
                        }
                    }
                    Gap(4.dp)
                    Text(choice.focus.blurb + if (choice.load == SummerLoad.PUSH) " " + choice.load.blurb else "", style = FoType.small)
                }
            }
        }
        if (c.summer.plan.isNotEmpty()) SmallButton("Let the strength staff pick", Modifier.fillMaxWidth().padding(vertical = 4.dp)) { update { it.summer.plan.clear() } }
        if (c.summer.report.isNotEmpty()) {
            SectionLabel("Last summer (${c.summer.reportSeason})")
            PcCard(Modifier.fillMaxWidth()) { c.summer.report.forEach { Text("• $it", style = FoType.small) } }
        }
    }
    Box(Modifier.padding(14.dp)) { BigButton("Finish summer, start the ${c.season + 1} season", Modifier.fillMaxWidth(), gold = true) { next() } }
}

/** The offseason calendar strip: six steps in one row, small enough that "✓ Summer" fits whole. */
@Composable
internal fun OffseasonSteps(step: OffseasonStep) {
    val names = listOf(
        OffseasonStep.PORTAL_KEEP to "Keep", OffseasonStep.PORTAL to "Portal", OffseasonStep.SIGNING to "Sign",
        OffseasonStep.SPRING to "Spring", OffseasonStep.DRAFT to "Draft", OffseasonStep.SUMMER to "Summer",
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        names.forEach { (s, name) ->
            val now = s == step
            Box(
                Modifier.weight(1f).heightIn(min = 34.dp).clip(PanelShape).background(if (now) Fo.Text else Fo.Navy)
                    .border(1.dp, if (now) Fo.Text else Fo.Line, PanelShape).padding(horizontal = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text((if (s.ordinal < step.ordinal) "✓ " else "") + name, maxLines = 1,
                    style = FoType.small.copy(fontSize = 12.sp, color = if (now) Fo.Navy else Fo.Text2, fontWeight = FontWeight.Medium))
            }
        }
    }
}
