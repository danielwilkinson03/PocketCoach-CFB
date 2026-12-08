package com.pocketcoach.app.ui

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.HubTab
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.FutureKind
import com.pocketcoach.engine.season.FutureSchedule
import com.pocketcoach.engine.season.FutureWeek
import com.pocketcoach.engine.season.Proposal
import com.pocketcoach.engine.season.Recruiting
import com.pocketcoach.engine.season.SeasonPhase

fun futureScheduleBack(c: Career): Screen = if (c.phase == SeasonPhase.OFFSEASON) Screen.Offseason else Screen.Hub(HubTab.SCHEDULE)

/** One line for the schedule tab and offseason cards: how many open dates are left in the next few seasons. */
fun futureScheduleLine(c: Career): String {
    val next = FutureSchedule.seasonsOpen(c).take(4)
    val open = next.sumOf { FutureSchedule.openSlots(c, c.userTeamId, it).coerceAtLeast(0) }
    return if (open == 0) "Non-conference games set through ${next.last()}" else "$open open dates in ${next.first()}-${next.last()}"
}

/** Future non-conference schedules: your school's next ten seasons, and signing new games as head coach. */
@Composable
fun FutureScheduleScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    FutureScheduleContent(c, v, onBack = { vm.go(futureScheduleBack(c)) }, update = { vm.update(it) })
}

/** The screen without the view model (so it can be rendered in screenshot tests). */
@Composable
fun FutureScheduleContent(c: Career, version: Int, onBack: () -> Unit, update: ((Career) -> Unit) -> Unit, startKind: FutureKind? = null) {
    val seasons = FutureSchedule.seasonsOpen(c).toList()
    var season by remember { mutableStateOf(seasons.first()) }
    var kind by remember { mutableStateOf(startKind) }
    var picked by remember { mutableStateOf<Proposal?>(null) }
    var hostFirst by remember { mutableStateOf(true) }
    var site by remember { mutableStateOf(0) }
    var fcs by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val hc = c.role == Role.HC
    val me = c.userTeamId
    val weeks = remember(version, season, msg) { FutureSchedule.weeks(c, me, season) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Future schedules", onBack = onBack, subtitle = c.userTeam.school)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            seasons.forEach { s ->
                val open = FutureSchedule.openSlots(c, me, s)
                MiniChip(if (open > 0) "$s · $open open" else "$s", season == s, Modifier) { season = s; picked = null }
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            msg?.let { Text(it, style = FoType.bodyStrong.copy(color = Fo.Gold)); Gap(6.dp) }
            val open = FutureSchedule.openSlots(c, me, season)
            PcCard(Modifier.fillMaxWidth()) {
                Text("$season season", style = FoType.title)
                Text("${FutureSchedule.slotCount(me)} non-conference games a year besides rivals you play every year. " +
                    if (open > 0) "$open still open: sign a game, or the athletic director fills it before the season." else "All signed.",
                    style = FoType.small)
            }
            Gap(6.dp)
            weeks.forEach { w -> WeekRow(c, w, hc, update) { msg = it } }
            if (!hc) {
                Gap(8.dp)
                PcCard(Modifier.fillMaxWidth()) {
                    Text("The head coach and athletic director sign non-conference games. As ${c.role.longLabel} you can see what's coming.", style = FoType.small)
                }
            } else {
                SectionLabel("Sign a game")
                val p = picked
                if (p != null) {
                    ConfirmCard(c, p, onSign = {
                        update { msg = FutureSchedule.book(it, p) }
                        picked = null; kind = null
                    }, onCancel = { picked = null })
                } else if (kind == null) {
                    if (open <= 0) Text("No open dates in $season. Pick another season above.", style = FoType.small.copy(color = Fo.Muted))
                    FutureKind.entries.filter { it != FutureKind.REAL }.forEach { k ->
                        BigButton(k.label, Modifier.fillMaxWidth().padding(vertical = 3.dp), enabled = open > 0, sub = k.blurb) { kind = k; showAll = false }
                    }
                } else {
                    val k = kind!!
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(k.label, style = FoType.title, modifier = Modifier.weight(1f))
                        SmallButton("Back") { kind = null }
                    }
                    Text(k.blurb, style = FoType.small)
                    Gap(6.dp)
                    when (k) {
                        FutureKind.HOME_AND_HOME -> ToggleRow("You host the first game ($season)", hostFirst) { hostFirst = it }
                        FutureKind.NEUTRAL -> {
                            Text("Stadium", style = FoType.small.copy(color = Fo.Muted))
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FutureSchedule.neutralSites.forEachIndexed { i, s -> MiniChip("${s.venue} (${s.city})", site == i, Modifier) { site = i } }
                            }
                        }
                        FutureKind.BUY_GAME -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SmallButton("FBS school", Modifier.weight(1f), selected = !fcs) { fcs = false }
                            SmallButton("FCS school", Modifier.weight(1f), selected = fcs) { fcs = true }
                        }
                        else -> {}
                    }
                    Gap(6.dp)
                    if (k == FutureKind.BUY_GAME && fcs) {
                        FutureSchedule.fcsNames.take(if (showAll) 200 else 12).forEach { name ->
                            val prop = Proposal(k, "fcs", season, fcsName = name)
                            OpponentRow(c, prop, FutureSchedule.check(c, prop), name) { picked = prop }
                        }
                    } else {
                        val list = FutureSchedule.candidates(c, k, season)
                        val yes = list.filter { it.second == null }
                        (if (showAll) list else yes.take(25)).forEach { (id, _) ->
                            val prop = Proposal(k, id, season, hostFirst = hostFirst, site = site)
                            OpponentRow(c, prop, FutureSchedule.check(c, prop), c.info(id).school) { picked = prop }
                        }
                        if (yes.isEmpty() && !showAll) Text("No school would sign this kind of game with you in $season.", style = FoType.small.copy(color = Fo.Muted))
                    }
                    Gap(4.dp)
                    SmallButton(if (showAll) "Show only schools that would sign" else "Show every school", Modifier.fillMaxWidth()) { showAll = !showAll }
                }
                Gap(8.dp)
                Text("Home games bring gate money into the facilities fund; buy games cost a guarantee. Games signed in real life are locked. " +
                    "You can back out of a game two or more seasons away for a buyout.", style = FoType.small.copy(color = Fo.Muted))
            }
            Gap(14.dp)
        }
    }
}

@Composable
private fun WeekRow(c: Career, w: FutureWeek, hc: Boolean, update: ((Career) -> Unit) -> Unit, onMsg: (String) -> Unit) {
    val oppName = when {
        w.opponentId == "fcs" -> w.fcsName.ifBlank { "FCS opponent" }
        w.opponentId.isNotBlank() -> c.info(w.opponentId).school
        else -> ""
    }
    val where = if (w.neutral) "vs" else if (w.home) "vs" else "at"
    val (title, note) = when (w.what) {
        FutureWeek.Line.BYE -> "Bye week" to ""
        FutureWeek.Line.OPEN -> "Open date" to "Non-conference game not signed yet"
        FutureWeek.Line.CONFERENCE -> "$where $oppName" to "Conference game"
        FutureWeek.Line.ANNUAL -> "$where $oppName" to listOf(w.label, "every year").filter { it.isNotBlank() }.joinToString(" · ")
        FutureWeek.Line.SIGNED -> "$where $oppName" to listOfNotNull(
            if (w.game?.kind == FutureKind.REAL) "🔒 Signed in real life" else w.game?.kind?.label,
            if (w.neutral) listOf(w.game?.venue, w.game?.city).filter { !it.isNullOrBlank() }.joinToString(", ") else null,
            w.label.takeIf { it.isNotBlank() },
            w.game?.let { g -> FutureSchedule.moneyK(c, g).takeIf { it != 0 && g.kind != FutureKind.REAL }?.let { m -> (if (m > 0) "+" else "-") + Recruiting.money(kotlin.math.abs(m)) } },
        ).joinToString(" · ")
    }
    val muted = w.what == FutureWeek.Line.BYE || w.what == FutureWeek.Line.OPEN
    PcCard(Modifier.fillMaxWidth().padding(vertical = 2.dp), highlight = w.what == FutureWeek.Line.SIGNED && w.game?.kind != FutureKind.REAL) {
        Row(Modifier.heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${w.week}", style = FoType.body.copy(color = Fo.Muted), modifier = Modifier.weight(0.12f))
            if (w.opponentId.isNotBlank() && w.opponentId != "fcs") { TeamBadge(c.info(w.opponentId), 22.dp); HGap(8.dp) }
            Column(Modifier.weight(1f)) {
                Text(title, style = if (muted) FoType.body.copy(color = Fo.Muted) else FoType.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = listOf(note, w.date.takeIf { it.isNotBlank() }?.let { prettyDate(it) } ?: "").filter { it.isNotBlank() }.joinToString(" · ")
                if (sub.isNotBlank()) Text(sub, style = FoType.small, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        val g = w.game
        if (hc && g != null && g.kind != FutureKind.REAL && g.bookedBy == c.userTeamId) {
            val why = FutureSchedule.canCancel(c, g)
            SmallButton(why ?: "Cancel (buyout ${Recruiting.money(FutureSchedule.buyoutK(c, g.dealId))})", Modifier.fillMaxWidth(), enabled = why == null) {
                update { onMsg(FutureSchedule.cancel(it, g)) }
            }
        }
    }
}

@Composable
private fun OpponentRow(c: Career, p: Proposal, why: String?, name: String, onPick: () -> Unit) {
    PcCard(Modifier.fillMaxWidth().padding(vertical = 2.dp), onClick = if (why == null) onPick else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (p.opponentId != "fcs") { TeamBadge(c.info(p.opponentId), 26.dp); HGap(8.dp) }
            Column(Modifier.weight(1f)) {
                Text(name, style = FoType.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val info = if (p.opponentId == "fcs") "FCS" else "${c.info(p.opponentId).conference} · prestige ${c.ts(p.opponentId)?.prestige ?: c.info(p.opponentId).prestige}"
                Text(if (why == null) info else "$info · $why", style = FoType.small.copy(color = if (why == null) Fo.Text2 else Fo.Muted), maxLines = 2)
            }
            if (why == null) {
                val m = FutureSchedule.dealMoneyK(c, p)
                Text((if (m >= 0) "+" else "-") + Recruiting.money(kotlin.math.abs(m)), style = FoType.bodyStrong.copy(color = if (m >= 0) Fo.Good else Fo.Bad))
            }
        }
    }
}

@Composable
private fun ConfirmCard(c: Career, p: Proposal, onSign: () -> Unit, onCancel: () -> Unit) {
    val games = FutureSchedule.gamesFor(c, p)
    val oppName = if (p.opponentId == "fcs") p.fcsName else c.info(p.opponentId).school
    PcCard(Modifier.fillMaxWidth(), highlight = true) {
        Text("${p.kind.label} with $oppName", style = FoType.title)
        games.forEach { g ->
            val at = when {
                g.neutral -> "at ${g.venue}, ${g.city}"
                g.homeId == c.userTeamId -> "at home"
                else -> "at $oppName"
            }
            KeyValue("${g.season}, week ${g.week}", at)
        }
        if (games.any { it.guaranteeK > 0 }) KeyValue("Guarantee", Recruiting.money(games.sumOf { it.guaranteeK }) + if (games[0].homeId == c.userTeamId) " (you pay)" else " (they pay you)")
        val m = FutureSchedule.dealMoneyK(c, p)
        KeyValue("Facilities fund", (if (m >= 0) "+" else "-") + Recruiting.money(kotlin.math.abs(m)))
        Gap(6.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("Never mind", Modifier.weight(1f)) { onCancel() }
            BigButton("Sign it", Modifier.weight(1f), gold = true) { onSign() }
        }
    }
}
