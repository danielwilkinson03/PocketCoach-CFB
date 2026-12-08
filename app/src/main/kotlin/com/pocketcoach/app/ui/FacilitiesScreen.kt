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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.HubTab
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.Facilities
import com.pocketcoach.engine.season.FacilityArea
import com.pocketcoach.engine.season.ProjectKind
import com.pocketcoach.engine.season.Recruiting
import com.pocketcoach.engine.season.SeasonPhase

/** One line for the Career tab and offseason cards. */
fun facilitiesLine(c: Career): String {
    val g = Facilities.grade(c)
    val building = Facilities.state(c).projects.size
    return "Grade ${Facilities.gradeLetter(g)} ($g) · fund ${Recruiting.money(Facilities.state(c).fundK)}" + if (building > 0) " · $building under construction" else ""
}

fun facilitiesBack(c: Career): Screen = if (c.phase == SeasonPhase.OFFSEASON) Screen.Offseason else Screen.Hub(HubTab.CAREER)

/** Facilities: your school's five facility areas, the fund, donor campaigns, and upgrades or renovations. */
@Composable
fun FacilitiesScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    FacilitiesContent(c, onBack = { vm.go(facilitiesBack(c)) }, update = { vm.update(it) })
}

/** The screen itself, without the view model (so it can be rendered in screenshot tests). */
@Composable
fun FacilitiesContent(c: Career, onBack: () -> Unit, update: ((Career) -> Unit) -> Unit) {
    val st = Facilities.state(c)
    var msg by remember { mutableStateOf<String?>(null) }
    val hc = c.role == Role.HC
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Facilities", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            PcCard(Modifier.fillMaxWidth()) {
                val g = Facilities.grade(c)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${c.userTeam.school} facilities", style = FoType.title)
                        Text("No. ${Facilities.nationalRank(c)} in the country. Recruits who care about facilities see this grade.", style = FoType.small)
                    }
                    Text(Facilities.gradeLetter(g), style = FoType.headline.copy(color = Fo.Gold))
                }
                Gap(8.dp)
                KeyValue("Facilities fund", Recruiting.money(st.fundK))
                KeyValue("Donations next year", "about " + Recruiting.money(Facilities.yearlyIncomeK(c)))
                Text("Donations come in each summer: more after winning seasons and with a bigger stadium.", style = FoType.small.copy(color = Fo.Muted))
            }
            Gap(8.dp)
            msg?.let { Text(it, style = FoType.bodyStrong.copy(color = Fo.Gold)); Gap(6.dp) }
            if (hc) {
                val why = Facilities.canCampaign(c)
                BigButton("Donor campaign", Modifier.fillMaxWidth(), enabled = why == null,
                    sub = why ?: "Once a year. Raises more when you're winning and well known.") { update { msg = Facilities.campaign(it) } }
                Gap(6.dp)
                ToggleRow("Let the athletic director decide upgrades", st.adHandles) { on -> update { Facilities.state(it).adHandles = on } }
            } else {
                PcCard(Modifier.fillMaxWidth()) {
                    Text("As ${c.role.longLabel} you don't control the facilities budget. The athletic director and head coach decide upgrades each summer.", style = FoType.small)
                }
            }
            TicketOffice(c, update)
            SectionLabel("Your facilities")
            FacilityArea.entries.forEach { a -> AreaCard(update, c, a, hc) { msg = it } }
            Gap(6.dp)
            Text("Projects open when the next season starts (stadium upgrades take two offseasons). Every facility wears down each year as other schools keep building, so plan renovations.", style = FoType.small.copy(color = Fo.Muted))
        }
    }
}

@Composable
private fun AreaCard(update: ((Career) -> Unit) -> Unit, c: Career, a: FacilityArea, hc: Boolean, onMsg: (String) -> Unit) {
    val f = Facilities.level(c, a)
    val project = Facilities.projectFor(c, a)
    PcCard(Modifier.fillMaxWidth().padding(vertical = 3.dp), highlight = project != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(a.label, style = FoType.bodyStrong)
                Text(a.blurb, style = FoType.small)
            }
            Text("★".repeat(f.level) + "☆".repeat(Facilities.MAX_LEVEL - f.level), style = FoType.bodyStrong.copy(color = Fo.Gold))
        }
        Gap(4.dp)
        Text("Condition ${f.condition}%" + if (f.condition < 40) " · worn out, works like one level lower" else "", style = FoType.small)
        Meter(f.condition, color = if (f.condition >= 70) Fo.Good else if (f.condition >= 40) Fo.Gold else Fo.Bad)
        Gap(4.dp)
        Text(a.effect, style = FoType.small.copy(color = Fo.Text2))
        if (project != null) {
            Gap(4.dp)
            Text("${project.kind.label} under construction (${Recruiting.money(project.costK)}), ready for the ${project.readySeason} season.", style = FoType.small.copy(color = Fo.Gold))
        } else if (hc) {
            Gap(6.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val upWhy = Facilities.canStart(c, a, ProjectKind.UPGRADE)
                val renWhy = Facilities.canStart(c, a, ProjectKind.RENOVATE)
                val upText = if (f.level >= Facilities.MAX_LEVEL) "Max level" else "Upgrade ${Recruiting.money(Facilities.upgradeCostK(c, a))}"
                SmallButton(upText, Modifier.weight(1f), enabled = upWhy == null) { update { onMsg(Facilities.start(it, a, ProjectKind.UPGRADE)) } }
                SmallButton("Renovate ${Recruiting.money(Facilities.renovateCostK(c, a))}", Modifier.weight(1f), enabled = renWhy == null) {
                    update { onMsg(Facilities.start(it, a, ProjectKind.RENOVATE)) }
                }
            }
        }
    }
}

/** Ticket office: stadium size, season tickets, price (head coach only) and every home crowd so far. */
@Composable
private fun TicketOffice(c: Career, update: ((Career) -> Unit) -> Unit) {
    val t = com.pocketcoach.engine.season.Tickets.state(c)
    val cap = com.pocketcoach.engine.season.Tickets.capacityFor(c, c.userTeamId)
    SectionLabel("Ticket office")
    PcCard(Modifier.fillMaxWidth()) {
        KeyValue("Stadium holds", "%,d".format(cap))
        KeyValue("Season tickets sold", "%,d".format(t.seasonTickets) + " (${t.seasonTickets * 100 / cap.coerceAtLeast(1)}%)")
        KeyValue("Average ticket", "$" + com.pocketcoach.engine.season.Tickets.ticketPrice(c, c.userTeamId, t.price).toInt())
        if (t.games.isNotEmpty()) {
            KeyValue("Average crowd", "%,d".format(com.pocketcoach.engine.season.Tickets.averageAttendance(c)))
            KeyValue("Ticket money this season", Recruiting.money(com.pocketcoach.engine.season.Tickets.seasonRevenueK(c)))
            KeyValue("Into the facilities fund", Recruiting.money(com.pocketcoach.engine.season.Tickets.seasonToFundK(c)))
        }
        if (t.lastSeasonRevenueK > 0) KeyValue("Last season", "${"%,d".format(t.lastSeasonAverage)} a game · ${Recruiting.money(t.lastSeasonRevenueK)}")
        Text("Winning, rivals, ranked visitors and night games fill seats. Rain, cold and weak opponents empty them. A full stadium is louder; empty seats quiet your crowd. ${(com.pocketcoach.engine.season.Tickets.FUND_SHARE * 100).toInt()}% of ticket money goes into the facilities fund.", style = FoType.small.copy(color = Fo.Muted))
        Gap(8.dp)
        Text("TICKET PRICES", style = FoType.label.copy(color = Fo.Gold))
        val why = com.pocketcoach.engine.season.Tickets.canSetPrice(c)
        if (why == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                com.pocketcoach.engine.season.TicketPrice.entries.forEach { p ->
                    SmallButton(p.label, Modifier.weight(1f), selected = t.price == p) { update { com.pocketcoach.engine.season.Tickets.setPrice(it, p) } }
                }
            }
            Text(t.price.blurb + if (t.games.isEmpty()) ". Changing it before the first home game also changes season-ticket sales." else ".", style = FoType.small)
        } else {
            Text("${t.price.label}. $why.", style = FoType.small)
        }
        if (t.games.isNotEmpty()) {
            Gap(8.dp)
            Text("HOME CROWDS", style = FoType.label.copy(color = Fo.Gold))
            t.games.forEach { g ->
                KeyValue("Wk ${g.week} vs ${g.opponentName}", if (g.sellout) "Sellout ${"%,d".format(g.attendance)}" else "%,d".format(g.attendance) + " (${(g.fill * 100).toInt()}%)")
            }
        }
    }
    Gap(6.dp)
}
