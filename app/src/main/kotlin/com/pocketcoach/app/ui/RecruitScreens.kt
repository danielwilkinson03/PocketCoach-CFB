package com.pocketcoach.app.ui

import androidx.compose.foundation.background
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
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.Prospect
import com.pocketcoach.engine.season.RecruitAction
import com.pocketcoach.engine.season.Recruiting

private fun stars(n: Int) = "★".repeat(n) + "☆".repeat(5 - n)

/** One prospect line: stars, position, name, what you can see of his overall, and where he stands. */
@Composable
fun ProspectRow(c: Career, p: Prospect, onClick: () -> Unit) {
    val mine = p.interest[c.userTeamId] ?: 0
    val leader = p.leader()
    Row(
        Modifier.fillMaxWidth().clip(CardShape).background(if (p.committedTo == c.userTeamId) Pc.CardHi else Pc.Card).clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(54.dp)) {
            Text(p.position.label, style = PcType.title.copy(fontSize = 17.sp))
            Text(Recruiting.rangeText(p), style = PcType.small.copy(fontSize = 12.sp, color = Pc.Gold))
        }
        Column(Modifier.weight(1f)) {
            Text(p.name, style = PcType.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${stars(p.stars)}  ${if (p.transfer) "from ${c.info(p.fromTeam).abbr}" else "${p.state} · No. ${p.nationalRank}"}",
                style = PcType.small.copy(fontSize = 12.sp, color = Pc.Text2), maxLines = 1,
            )
            Meter(mine / 10, height = 5.dp, color = if (leader == c.userTeamId) Pc.Good else Pc.Gold)
        }
        HGap(8.dp)
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.width(74.dp)) {
            val status = when {
                p.committedTo == c.userTeamId -> if (p.signed) "SIGNED" else "COMMITTED"
                p.committedTo != null -> c.info(p.committedTo!!).abbr
                c.userTeamId in p.offers -> "OFFERED"
                else -> ""
            }
            Text(status, style = PcType.label.copy(fontSize = 12.sp, color = if (p.committedTo == c.userTeamId) Pc.Good else Pc.Text2), maxLines = 1)
            leader?.let { if (p.committedTo == null) TeamBadge(c.info(it), 24.dp) }
        }
    }
}

/** The Recruit tab: hours, your board, and the national prospect list. */
@Composable
fun RecruitTab(vm: AppViewModel, c: Career) {
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val st = Recruiting.state(c)
    var showBoard by rememberSaveable { mutableStateOf(true) }
    var pos by rememberSaveable { mutableStateOf<String?>(null) }
    var minStars by rememberSaveable { mutableIntStateOf(0) }
    val list = remember(v, showBoard, pos, minStars) {
        val base = if (showBoard) st.board.mapNotNull { id -> st.prospects.firstOrNull { it.id == id } }
        else st.prospects.filter { !it.transfer && it.committedTo == null }
        base.filter { (pos == null || it.position.name == pos) && it.stars >= minStars && (showBoard || Recruiting.ownsPosition(c.role, it.position)) }
            .sortedWith(compareByDescending<Prospect> { it.committedTo == c.userTeamId }.thenBy { it.nationalRank })
            .take(150)
    }
    val commits = st.prospects.filter { it.committedTo == c.userTeamId && !it.transfer }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        PcCard(Modifier.fillMaxWidth().padding(top = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${st.hoursLeft} of ${st.hoursPerWeek} hours left this week", style = PcType.bodyStrong)
                    Text("Class: ${commits.size} commits (${commits.count { it.stars >= 4 }} four- or five-star) · No. ${Recruiting.classRank(c)} nationally", style = PcType.small)
                    Text("NIL left to offer: ${Recruiting.money(Recruiting.nilLeftK(c))}", style = PcType.small)
                }
                SmallButton("NIL", onClick = { vm.go(Screen.Nil) })
            }
            ToggleRow("Staff use my leftover hours", st.staffHandlesRecruiting) { on -> vm.update { Recruiting.state(it).staffHandlesRecruiting = on } }
            if (c.role != Role.HC) Text("As ${c.role.label} you recruit your side of the ball; the head coach signs off on offers and NIL.", style = PcType.small.copy(color = Pc.Muted))
            st.weekLog.take(3).forEach { Text("• $it", style = PcType.small.copy(color = Pc.Gold)) }
        }
        Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("My board (${st.board.size})", Modifier.weight(1f), selected = showBoard) { showBoard = true }
            SmallButton("Find prospects", Modifier.weight(1f), selected = !showBoard) { showBoard = false }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MiniChip("All", pos == null, Modifier) { pos = null }
            Position.entries.forEach { p -> MiniChip(p.label, pos == p.name, Modifier) { pos = if (pos == p.name) null else p.name } }
            MiniChip("4★+", minStars == 4, Modifier) { minStars = if (minStars == 4) 0 else 4 }
        }
        Gap(6.dp)
        if (list.isEmpty()) {
            Text(if (showBoard) "Your board is empty. Tap Find prospects and add players." else "No prospects match.", style = PcType.small)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
            items(list, key = { it.id }) { p -> ProspectRow(c, p) { vm.go(Screen.Prospect(p.id, Screen.Hub(HubTab.RECRUIT))) } }
            item { Gap(20.dp) }
        }
    }
}

/** Prospect card: what he wants, how your school grades, who's after him, and the actions. */
@Composable
fun ProspectScreen(vm: AppViewModel, id: Int, back: Screen) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val st = Recruiting.state(c)
    val p = st.prospects.firstOrNull { it.id == id } ?: return
    var result by remember { mutableStateOf<String?>(null) }
    var nilK by remember(p.id) { mutableIntStateOf(if (p.userNil > 0) p.userNil else Recruiting.suggestedNil(p)) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(p.name, onBack = { vm.go(back) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            PcCard(Modifier.fillMaxWidth(), highlight = p.committedTo == c.userTeamId) {
                Text("${stars(p.stars)}  ${p.position.label}  ·  ${if (p.transfer) "Transfer from ${c.info(p.fromTeam).school} (${p.player.year.label})" else "${p.state} · No. ${p.nationalRank} nationally"}", style = PcType.bodyStrong)
                Text("${p.player.height / 12}'${p.player.height % 12}\", ${p.player.weight} lb", style = PcType.small)
                Gap(6.dp)
                KeyValue("Overall", Recruiting.rangeText(p) + if (p.scouted < 3 && !p.transfer) "  (scout to narrow)" else "")
                KeyValue("Potential", if (p.potentialKnown()) "${p.player.potential}" else "?")
                KeyValue("Development trait", "Hidden until he joins")
                if (p.scouted >= 2 || p.transfer) positionSkills(p.player).take(4).forEach { (k, s) -> KeyValue(k, "$s") }
                KeyValue("NIL asking price", "${Recruiting.money(p.nilAsk)} / yr")
                if (p.topRivalNil > 0) KeyValue("Best rival NIL offer", "~${Recruiting.money(p.topRivalNil)} / yr")
                if (p.userNil > 0) KeyValue("Your NIL offer", "${Recruiting.money(p.userNil)} / yr")
            }
            SectionLabel("What he wants")
            PcCard(Modifier.fillMaxWidth()) {
                p.motives.forEach { m ->
                    val g = Recruiting.grade(c, c.userTeamId, p, m)
                    Text("${m.label}: your grade ${letter(g)}", style = PcType.bodyStrong)
                    if (m == com.pocketcoach.engine.season.Motive.PRO_PIPELINE) Text("${c.userTeam.school}: ${com.pocketcoach.engine.season.Pros.pipelineText(c, c.userTeamId)}", style = PcType.small)
                    Meter(g, height = 6.dp, color = if (g >= 75) Pc.Good else if (g >= 50) Pc.Gold else Pc.Bad)
                    Gap(4.dp)
                }
            }
            SectionLabel("Who's after him")
            PcCard(Modifier.fillMaxWidth()) {
                p.topSchools(5).forEach { (sid, i) ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
                        TeamBadge(c.info(sid), 26.dp)
                        HGap(8.dp)
                        Column(Modifier.weight(1f)) {
                            Text(c.info(sid).school + (if (sid in p.offers) " · offered" else "") + (if (p.committedTo == sid) " · COMMITTED" else ""), style = PcType.small)
                            Meter(i / 10, height = 5.dp, color = if (sid == c.userTeamId) Pc.Good else Pc.Gold)
                        }
                    }
                }
            }
            SectionLabel("Recruit him (${st.hoursLeft} hours left)")
            result?.let { Text(it, style = PcType.bodyStrong.copy(color = Pc.Gold)); Gap(6.dp) }
            val inBoard = p.id in st.board
            if (!inBoard && !p.signed) SmallButton("Add to my board", Modifier.fillMaxWidth()) { vm.update { Recruiting.addToBoard(it, p) } }
            Gap(6.dp)
            RecruitAction.entries.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 3.dp)) {
                    row.forEach { a ->
                        val why = Recruiting.canAct(c, p, a)
                        SmallButton("${a.label} (${a.hours}h)", Modifier.weight(1f), enabled = why == null) {
                            vm.update { result = Recruiting.act(it, p, a, if (a == RecruitAction.OFFER || a == RecruitAction.RAISE_NIL) nilK else null) }
                            vm.haptics.tick()
                        }
                    }
                    if (row.size == 1) Box(Modifier.weight(1f))
                }
            }
            SectionLabel("NIL offer for an offer or raise")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallButton("−", Modifier.width(56.dp)) { nilK = (nilK - step(nilK)).coerceAtLeast(0) }
                Text("${Recruiting.money(nilK)} / yr", style = PcType.title, modifier = Modifier.weight(1f))
                SmallButton("+", Modifier.width(56.dp)) { nilK += step(nilK) }
            }
            Text("High school deals run 3 years, transfers 1 year. They count against your NIL pool.", style = PcType.small.copy(color = Pc.Muted))
            if (inBoard) { Gap(8.dp); SmallButton("Remove from board", Modifier.fillMaxWidth()) { vm.update { Recruiting.removeFromBoard(it, p) } } }
        }
    }
}

private fun step(k: Int) = when { k >= 1000 -> 100; k >= 200 -> 25; else -> 10 }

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
                    Text("Staff max per player", style = PcType.small, modifier = Modifier.weight(1f))
                    SmallButton("−") { vm.update { val s = Recruiting.state(it); s.staffNilLimitK = (s.staffNilLimitK - 50).coerceAtLeast(50) } }
                    Text(Recruiting.money(st.staffNilLimitK), style = PcType.bodyStrong)
                    SmallButton("+") { vm.update { Recruiting.state(it).staffNilLimitK += 50 } }
                }
            }
            SectionLabel("Boosters (pitch one: 5 hours)")
            msg?.let { Text(it, style = PcType.bodyStrong.copy(color = Pc.Gold)) }
            st.boosters.forEach { b ->
                PcCard(Modifier.fillMaxWidth().padding(vertical = 3.dp), highlight = b.pitched) {
                    Text("${b.name}, ${b.business}", style = PcType.bodyStrong)
                    Text("Could give ${Recruiting.money(b.yearlyK)} a year. Wants you to: ${b.wish.label.lowercase()}.", style = PcType.small)
                    if (!b.pitched) { Gap(4.dp); SmallButton("Make the pitch", Modifier.fillMaxWidth()) { vm.update { msg = Recruiting.pitchBooster(it, b) } } }
                }
            }
            SectionLabel("Deals on the books")
            PcCard(Modifier.fillMaxWidth()) {
                if (st.deals.isEmpty()) Text("None yet.", style = PcType.small)
                st.deals.sortedByDescending { it.perYearK }.forEach { d ->
                    KeyValue(d.playerName, "${Recruiting.money(d.perYearK)} × ${d.years} yr from ${d.startSeason}")
                }
            }
        }
    }
}
