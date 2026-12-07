package com.pocketcoach.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.DraftPick
import com.pocketcoach.engine.season.ProPlayer
import com.pocketcoach.engine.season.Pros

/** January in the offseason: the NFL season's end and your juniors deciding whether to turn pro. */
@Composable
fun NflJanuary(vm: AppViewModel, c: Career) {
    val last = c.pros.lastSeason
    val juniors = Pros.yourJuniors(c)
    if (last == null && juniors.isEmpty()) return
    SectionLabel("NFL")
    PcCard(Modifier.fillMaxWidth()) {
        if (last != null) Text("Super Bowl ${last.year}: ${Pros.teamName(last.champion)} ${last.score} over the ${Pros.teamName(last.runnerUp)}", style = FoType.bodyStrong)
        c.pros.recap.filter { !it.startsWith("Super Bowl:") }.take(6).forEach { Text("• $it", style = FoType.small) }
        Gap(4.dp)
        SmallButton("Your players in the NFL", Modifier.fillMaxWidth()) { vm.go(Screen.Pros(Screen.Offseason)) }
    }
    if (juniors.isNotEmpty()) {
        SectionLabel("Players weighing the NFL Draft")
        Text("Juniors and fourth-year seniors can still come back. The deadline to declare is January 15. Ask a player to come back, or let him decide on his own. First-round talents almost always go.", style = FoType.small)
        Gap(6.dp)
        juniors.sortedBy { it.projPick }.forEach { d ->
            PcCard(Modifier.fillMaxWidth().padding(vertical = 3.dp), highlight = d.declared == null) {
                Text("${d.position.label} ${d.name} (${d.overall})", style = FoType.bodyStrong)
                Text("Projected ${Pros.roundText(d.projPick)} · No. ${d.projPick} on the board", style = FoType.small.copy(color = Fo.Gold))
                if (d.honors.isNotBlank()) Text(d.honors, style = FoType.small)
                Gap(4.dp)
                when (d.declared) {
                    null -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SmallButton("Ask him to stay", Modifier.weight(1f)) {
                            vm.update { val msg = Pros.askToStay(it, d); it.news.add(0, msg) }
                        }
                        SmallButton("His decision", Modifier.weight(1f)) { vm.update { Pros.decideOnHisOwn(it, d) } }
                    }
                    true -> Text("Declared for the draft.", style = FoType.small.copy(color = Fo.Bad))
                    false -> Text(if (d.year == com.pocketcoach.engine.model.ClassYear.JR) "Coming back for his senior year." else "Coming back for a fifth season.", style = FoType.small.copy(color = Fo.Good))
                }
            }
        }
    }
}

/** Draft night (late April): picks are revealed one at a time. */
@Composable
fun ColumnScope.DraftStep(vm: AppViewModel, c: Career) {
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val draft = c.pros.drafts.lastOrNull { it.year == c.season + 1 }
    if (draft == null) {
        Box(Modifier.weight(1f).padding(14.dp)) { Text("The draft is being set up.", style = FoType.body) }
        Box(Modifier.padding(14.dp)) { BigButton("Start the ${c.season + 1} season", Modifier.fillMaxWidth(), gold = true) { vm.offseasonNext() } }
        return
    }
    val picks = draft.picks.sortedBy { it.pick }
    // Kept in the view model, so a look at the news mid-draft doesn't send the reveal back to pick 1.
    val shown = vm.draftReveal[draft.year] ?: 0
    val done = shown >= picks.size
    val revealed = picks.take(shown)
    val latest = revealed.lastOrNull()
    val yours = revealed.filter { it.coached }
    fun reveal(to: Int) {
        val now = vm.draftReveal[draft.year] ?: 0
        val target = to.coerceAtMost(picks.size)
        if (target <= now) return
        if (picks.subList(now, target).any { it.coached }) vm.haptics.touchdown() else vm.haptics.tick()
        vm.draftReveal[draft.year] = target
    }
    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
        PcCard(Modifier.fillMaxWidth()) {
            Text("${draft.year} NFL Draft", style = FoType.title)
            Text(if (done) "All ${picks.size} picks are in." else "Round ${Pros.roundOf(shown + 1)}, pick ${shown + 1} is on the clock: the ${Pros.teamName(picks[shown].team)}.", style = FoType.small)
            Text("Your players drafted so far: ${yours.size}", style = FoType.small.copy(color = Fo.Gold))
        }
        if (latest != null) {
            Gap(6.dp)
            PickHero(c, latest)
        }
        Gap(6.dp)
        if (!done) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallButton("Next pick", Modifier.weight(1f)) { reveal(shown + 1) }
                SmallButton("Next of yours", Modifier.weight(1f)) {
                    val next = picks.drop(shown).firstOrNull { it.coached }
                    reveal(next?.pick ?: picks.size)
                }
            }
            Gap(6.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallButton("End of round", Modifier.weight(1f)) {
                    val round = Pros.roundOf(shown + 1)
                    reveal(Pros.ROUND_SIZES.take(round).sum())
                }
                SmallButton("Skip to the end", Modifier.weight(1f)) { reveal(picks.size) }
            }
            Gap(6.dp)
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (done) {
                item {
                    PcCard(Modifier.fillMaxWidth(), highlight = true) {
                        Text("Your draft class: ${yours.size} drafted", style = FoType.bodyStrong)
                        yours.forEach { Text("Round ${it.round}, pick ${it.pick}: ${it.position.label} ${it.name} to the ${Pros.teamName(it.team)}", style = FoType.small) }
                        val udfa = draft.undrafted
                        if (udfa.isNotEmpty()) {
                            Gap(4.dp)
                            Text("Signed as undrafted free agents", style = FoType.bodyStrong)
                            udfa.forEach { Text("• $it", style = FoType.small) }
                        }
                        Gap(4.dp)
                        Text("${c.userTeam.school}: ${Pros.pipelineText(c, c.userTeamId)}. Recruits who care about the NFL notice.", style = FoType.small.copy(color = Fo.Muted))
                    }
                }
            }
            items(revealed.reversed(), key = { it.pick }) { p -> PickRow(c, p) }
        }
    }
    Box(Modifier.padding(14.dp)) {
        BigButton(if (done) "Start the ${c.season + 1} season" else "Finish the draft", Modifier.fillMaxWidth(), gold = done) {
            // Revealing the last picks turns this into "Start the season" under the same finger: a quick second tap is dropped.
            if (done) vm.offseasonNext() else { reveal(picks.size); vm.markAction() }
        }
    }
}

@Composable
internal fun PickHero(c: Career, p: DraftPick) {
    val team = Pros.team(p.team)
    val color = teamColor(team?.primaryColor ?: "#16244A")
    Column(Modifier.fillMaxWidth().background(color, PanelShape).padding(12.dp)) {
        Text("Round ${p.round}, pick ${p.pick}: the ${Pros.teamName(p.team)} select", style = FoType.small.copy(color = onColor(color)))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TeamBadge(c.info(p.school), 36.dp)
            HGap(8.dp)
            Column(Modifier.weight(1f)) {
                Text("${p.position.label} ${p.name}", style = FoType.title.copy(color = onColor(color)))
                Text(c.info(p.school).school + if (p.coached) " · YOUR PLAYER" else "", style = FoType.small.copy(color = onColor(color)))
                val honors = c.pros.board.firstOrNull { it.name == p.name && it.school == p.school }?.honors
                    ?: c.pros.players.firstOrNull { p.proId > 0 && it.id == p.proId }?.collegeHonors
                if (!honors.isNullOrBlank()) Text(honors, style = FoType.small.copy(color = onColor(color)))
            }
        }
    }
}

@Composable
internal fun PickRow(c: Career, p: DraftPick) {
    PcCard(Modifier.fillMaxWidth(), highlight = p.coached) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${p.pick}", style = FoType.bodyStrong.copy(color = Fo.Gold), modifier = Modifier.width(36.dp))
            TeamBadge(c.info(p.school), 26.dp)
            HGap(8.dp)
            Column(Modifier.weight(1f)) {
                Text("${p.position.label} ${p.name}", style = FoType.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${c.info(p.school).school} to ${Pros.teamName(p.team)}", style = FoType.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Your former players in the NFL, retired alumni, draft history and Super Bowls. */
@Composable
fun ProsScreen(vm: AppViewModel, back: Screen) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var onlyMine by rememberSaveable { mutableStateOf(false) }
    val all = remember(v) { Pros.alumni(c) }
    val list = remember(v, tab, onlyMine) {
        all.filter { !onlyMine || it.coached }.filter { if (tab == 0) it.active else !it.active }
            .sortedWith(compareByDescending<ProPlayer> { if (tab == 0) it.rating else it.proBowls * 5 + it.allPro * 8 + it.games / 10 })
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Your players in the NFL", onBack = { vm.go(back) })
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("Active", Modifier.weight(1f), selected = tab == 0) { tab = 0 }
            SmallButton("Retired", Modifier.weight(1f), selected = tab == 1) { tab = 1 }
            SmallButton("Drafts", Modifier.weight(1f), selected = tab == 2) { tab = 2 }
        }
        if (tab < 2) {
            Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MiniChip("All alumni", !onlyMine, Modifier.weight(1f)) { onlyMine = false }
                MiniChip("Coached by you", onlyMine, Modifier.weight(1f)) { onlyMine = true }
            }
            Gap(6.dp)
            LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (list.isEmpty()) item {
                    PcCard(Modifier.fillMaxWidth()) {
                        Text(if (tab == 0) "No one here yet. Your first draft night is after spring practice." else "No retired players yet.", style = FoType.small)
                    }
                }
                if (tab == 1) item {
                    Text("Retired players can come home: as coaches in your hiring pool (head coaches only) or as donors to your NIL collective.", style = FoType.small.copy(color = Fo.Muted))
                }
                items(list, key = { it.id }) { p -> ProRow(c, p) { vm.go(Screen.ProPlayer(p.id, Screen.Pros(back))) } }
            }
        } else {
            DraftHistory(c, Modifier.weight(1f))
        }
    }
}

@Composable
internal fun ProRow(c: Career, p: ProPlayer, onClick: () -> Unit) {
    PcCard(Modifier.fillMaxWidth(), highlight = p.coached && p.active && p.rating >= 85, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TeamBadge(c.info(p.school), 30.dp)
            HGap(8.dp)
            Column(Modifier.weight(1f)) {
                Text("${p.position.label} ${p.name}${if (p.coached) " ★" else ""}", style = FoType.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (p.active) "${Pros.teamName(p.team)} · age ${p.age} · ${p.yearsInLeague} seasons" else "Retired ${p.retiredYear} · ${p.games} games", style = FoType.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val honors = Pros.honorSummary(p)
                if (honors.isNotBlank()) Text(honors, style = FoType.small.copy(color = Fo.Gold), maxLines = 2)
                if (p.returned.isNotBlank()) Text(p.returned, style = FoType.small.copy(color = Fo.Good))
            }
            if (p.active) Text("${p.rating}", style = FoType.title.copy(color = Fo.Gold))
        }
    }
}

@Composable
private fun DraftHistory(c: Career, modifier: Modifier) {
    var round1 by rememberSaveable { mutableStateOf(false) }
    val tracked = Pros.trackedSchools(c)
    Column(modifier.padding(horizontal = 12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MiniChip("Your schools", !round1, Modifier.weight(1f)) { round1 = false }
            MiniChip("First round", round1, Modifier.weight(1f)) { round1 = true }
        }
        Gap(6.dp)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (c.pros.drafts.isEmpty()) item { PcCard(Modifier.fillMaxWidth()) { Text("Your first NFL Draft is after spring practice.", style = FoType.small) } }
            c.pros.drafts.reversed().forEach { d ->
                val picks = d.picks.filter { if (round1) it.round == 1 else it.school in tracked }.sortedBy { it.pick }
                item(key = "h${d.year}") { SectionLabel("${d.year} NFL Draft · ${picks.size} ${if (round1) "first-rounders" else "picks"}") }
                items(picks, key = { "${d.year}-${it.pick}" }) { p -> PickRow(c, p) }
            }
            if (c.pros.champions.isNotEmpty()) {
                item(key = "sb") { SectionLabel("Super Bowl champions") }
                items(c.pros.champions.reversed(), key = { "sb${it.year}" }) { ch ->
                    KeyValue("${ch.year} season", "${Pros.teamName(ch.champion)} ${ch.score} over ${Pros.team(ch.runnerUp)?.name ?: ch.runnerUp}")
                }
            }
        }
    }
}

/** One pro career: draft, teams, season-by-season stats and honors. */
@Composable
fun ProPlayerScreen(vm: AppViewModel, id: Int, back: Screen) {
    val c = vm.career ?: return
    val p = c.pros.players.firstOrNull { it.id == id } ?: run {
        GonePage("Pro player", "This player is no longer in the pro records.") { vm.go(back) }
        return
    }
    val labels = Pros.statLabels(p.position)
    val cols = labels.indices.filter { labels[it].isNotBlank() }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(p.name, onBack = { vm.go(back) })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(14.dp)) {
            PcCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TeamBadge(c.info(p.school), 44.dp)
                    HGap()
                    Column(Modifier.weight(1f)) {
                        Text("${p.position.label} · ${c.info(p.school).school}${if (p.coached) " · played for you" else ""}", style = FoType.bodyStrong)
                        Text("Draft: ${p.draftText}", style = FoType.small)
                        Text(if (p.active) "${Pros.teamName(p.team)} · age ${p.age}" else "Retired after the ${p.retiredYear} season", style = FoType.small)
                        if (p.hallOfFame > 0) Text("Pro Football Hall of Fame, class of ${p.hallOfFame}", style = FoType.small.copy(color = Fo.Gold))
                    }
                    if (p.active) Text("${p.rating}", style = FoType.headline.copy(color = Fo.Gold))
                }
                val honors = Pros.honorSummary(p)
                if (honors.isNotBlank()) { Gap(4.dp); Text(honors, style = FoType.small.copy(color = Fo.Gold)) }
                if (p.returned.isNotBlank()) Text(p.returned, style = FoType.small.copy(color = Fo.Good))
                if (p.collegeHonors.isNotBlank()) Text("In college: ${p.collegeHonors}", style = FoType.small)
                Gap(4.dp)
                KeyValue("Games (starts)", "${p.games} (${p.starts})")
                KeyValue("Career earnings", moneyText(p.earningsK))
            }
            SectionLabel("Career stats")
            PcCard(Modifier.fillMaxWidth()) {
                StatRow(listOf("Year", "Team", "G") + cols.map { labels[it] }, header = true)
                p.seasons.forEach { s ->
                    StatRow(listOf("${s.year}", s.team, "${s.games}") + cols.map { Pros.statText(p.position, it, s.stats.getOrElse(it) { 0 }) })
                    val h = Pros.HONOR_LABELS.filterIndexed { i, _ -> s.honors and (1 shl i) != 0 }
                    if (h.isNotEmpty()) Text(h.joinToString(" · "), style = FoType.small.copy(color = Fo.Gold), modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
                }
                if (p.seasons.isEmpty()) Text("Season-by-season lines start once you coach at his school. Career totals below.", style = FoType.small.copy(color = Fo.Muted))
                StatRow(listOf("Career", "", "${p.games}") + cols.map { Pros.statText(p.position, it, p.totals.getOrElse(it) { 0 }) }, header = true)
            }
        }
    }
}

private fun moneyText(k: Long): String = com.pocketcoach.engine.season.Recruiting.money(k.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())

@Composable
private fun StatRow(cells: List<String>, header: Boolean = false) {
    val widths: List<Dp> = listOf(48.dp, 44.dp, 28.dp)
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        cells.forEachIndexed { i, t ->
            val style = if (header) FoType.small.copy(color = Fo.Gold) else FoType.small.copy(color = Fo.Text)
            if (i < 3) Text(t, style = style, modifier = Modifier.width(widths[i]), maxLines = 1)
            else Text(t, style = style, modifier = Modifier.weight(1f), textAlign = TextAlign.End, maxLines = 1)
        }
    }
}
