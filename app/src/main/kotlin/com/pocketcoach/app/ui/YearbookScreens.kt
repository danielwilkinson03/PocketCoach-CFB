package com.pocketcoach.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.Scrapbook
import com.pocketcoach.engine.season.YearbookPage
import com.pocketcoach.engine.sim.Clip

/** The career scrapbook: a cover with career totals, career firsts, and a page for every season. */
@Composable
fun ScrapbookScreen(vm: AppViewModel, back: Screen) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val pages = remember(c, vm.version) { Scrapbook.pages(c) }
    val here = Screen.Scrapbook(back)
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Career scrapbook", onBack = { vm.go(back) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            if (pages.isEmpty()) {
                PcCard(Modifier.fillMaxWidth(), highlight = true) {
                    Text("Your first yearbook page is coming", style = FoType.title)
                    Text(
                        "When the ${c.season} season ends, a page is written for it: your record and every result, the best wins, " +
                            "your stars and their awards, rivalry trophies, records, and the season's signature play to watch again.",
                        style = FoType.small,
                    )
                }
                Gap(24.dp)
                return@Column
            }
            val cover = remember(c, vm.version) { Scrapbook.cover(c) }
            PcCard(Modifier.fillMaxWidth(), highlight = true) {
                Text("COACHING CAREER", style = FoType.label)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${cover.wins}-${cover.losses}", style = FoType.bigData, modifier = Modifier.weight(1f))
                    Text("${cover.seasons} ${if (cover.seasons == 1) "season" else "seasons"}", style = FoType.title)
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    cover.schools.forEach { TeamBadge(c.info(it), size = 30.dp) }
                }
                Gap(6.dp)
                KeyValue("National titles", "${cover.nationalTitles}")
                KeyValue("Conference titles", "${cover.confTitles}")
                KeyValue("Playoff trips", "${cover.playoffs}")
                KeyValue("Bowl record", "${cover.bowlWins}-${cover.bowlLosses}")
                KeyValue("Rivalry trophies won or kept", "${cover.trophies}")
                KeyValue("Award winners coached", "${cover.awardWinners}")
            }
            val firsts = remember(c, vm.version) { Scrapbook.milestones(c) }
            if (firsts.isNotEmpty()) {
                Gap(12.dp)
                Panel("Career firsts", trailing = "${firsts.size}") {
                    firsts.forEachIndexed { i, m -> PanelRow(m.title, m.detail, status = "${m.season}", first = i == 0) }
                }
            }
            Gap(12.dp)
            Panel("Yearbook pages", trailing = "Newest first") {
                pages.forEachIndexed { i, p ->
                    PanelRow(
                        "${p.season} · ${p.headline}",
                        "${c.info(p.teamId).school} ${p.role.label} · ${p.record}" + (if (p.finalRank > 0) " · No. ${p.finalRank}" else "") + (if (p.signature != null) " · ▶ play" else ""),
                        first = i == 0,
                        leading = { TeamBadge(c.info(p.teamId), size = 32.dp) },
                    ) { vm.go(Screen.YearbookPage(p.season, here)) }
                }
            }
            Gap(24.dp)
        }
    }
}

/** One season's yearbook page. */
@Composable
fun YearbookPageScreen(vm: AppViewModel, season: Int, back: Screen) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val pages = remember(c, vm.version) { Scrapbook.pages(c) }
    val page = pages.firstOrNull { it.season == season } ?: pages.firstOrNull()
    var open by remember { mutableStateOf<Clip?>(null) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader("${page?.season ?: season} yearbook", onBack = { vm.go(back) }, subtitle = page?.let { c.info(it.teamId).school })
            if (page == null) {
                Text("No page for this season yet.", style = FoType.small, modifier = Modifier.padding(14.dp))
                return@Column
            }
            val i = pages.indexOf(page)
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallButton("‹ ${pages.getOrNull(i + 1)?.season ?: ""}", enabled = i < pages.size - 1) { vm.go(Screen.YearbookPage(pages[i + 1].season, back)) }
                Text("Page ${pages.size - i} of ${pages.size}", style = FoType.small, modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                SmallButton("${pages.getOrNull(i - 1)?.season ?: ""} ›", enabled = i > 0) { vm.go(Screen.YearbookPage(pages[i - 1].season, back)) }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
                YearbookPageBody(c, page) { open = it }
                Gap(24.dp)
            }
        }
        open?.let { clip ->
            ReplayViewer(replayItemOf(clip, c), starred = c.savedHighlights.any { it.id == clip.id }, onStar = { vm.saveHighlight(clip) }, onClose = { open = null })
        }
    }
}

/** A yearbook page's contents (also drawn by the screenshot tests). */
@Composable
fun YearbookPageBody(c: Career, p: YearbookPage, onWatch: (Clip) -> Unit) {
    val info = c.info(p.teamId)
    PcCard(Modifier.fillMaxWidth(), highlight = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TeamBadge(info, size = 56.dp)
            HGap(12.dp)
            Column(Modifier.weight(1f)) {
                Text("${p.season} ${info.school.uppercase()} · ${p.role.longLabel.uppercase()}", style = FoType.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(p.headline, style = FoType.headline)
            }
        }
        Gap(6.dp)
        if (p.story.isNotBlank()) Text(p.story, style = FoType.body)
        Gap(8.dp)
        Row {
            BigStat("Record", p.record, Modifier.weight(1f))
            BigStat("Final rank", if (p.finalRank > 0) "No. ${p.finalRank}" else "NR", Modifier.weight(1f))
            BigStat("Grade", if (p.grade >= 0) "${p.grade}" else "-", Modifier.weight(1f))
        }
        if (!p.partial) {
            if (p.confWins + p.confLosses > 0) KeyValue("${info.conference} record", "${p.confWins}-${p.confLosses}")
            val games = p.games.size.coerceAtLeast(1)
            KeyValue("Points per game", "%.1f scored, %.1f allowed".format(p.pointsFor.toDouble() / games, p.pointsAgainst.toDouble() / games))
        }
        if (p.finish.isNotBlank()) KeyValue("Finish", p.finish)
    }
    if (p.partial) {
        Gap(8.dp)
        Text("This season was played before the yearbook existed, so its page only has what the save kept: the record, finish, awards, trophies and records.",
            style = FoType.small.copy(color = Fo.Muted))
    }
    p.signature?.let { clip ->
        Gap(12.dp)
        Panel("Signature play", trailing = "Watch", onTrailing = { onWatch(clip) }) {
            PanelRow("▶ ${clip.title}", "${clip.game} · week ${clip.week}", first = true) { onWatch(clip) }
            Text(clip.text, style = FoType.small, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
        }
    }
    if (p.bestWins.isNotEmpty()) {
        Gap(12.dp)
        Panel("Best wins") {
            p.bestWins.forEachIndexed { i, w ->
                if (i > 0) Hairline(Fo.LineSoft)
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", style = FoType.title.copy(color = Fo.Gold), modifier = Modifier.width(24.dp))
                    Text(w, style = FoType.bodyStrong, modifier = Modifier.weight(1f))
                }
            }
        }
    }
    if (p.stars.isNotEmpty()) {
        Gap(12.dp)
        Panel("Team stars") {
            p.stars.forEachIndexed { i, s ->
                if (i > 0) Hairline(Fo.LineSoft)
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(s.name, style = FoType.bodyStrong)
                    Text(listOf(s.pos, s.year).filter { it.isNotBlank() }.joinToString(" · ") + if (s.line.isNotBlank()) " · ${s.line}" else "", style = FoType.small)
                    s.honors.forEach { Text("★ $it", style = FoType.small.copy(color = Fo.Gold)) }
                }
            }
        }
    }
    val honors = p.awards + p.trophies + p.records
    if (honors.isNotEmpty()) {
        SectionLabel("Awards, trophies and records")
        PcCard(Modifier.fillMaxWidth()) {
            p.awards.forEach { Line("★", it) }
            p.trophies.forEach { Line("🏆", it) }
            p.records.forEach { Line("📖", it) }
        }
    }
    if (p.games.isNotEmpty()) {
        Gap(12.dp)
        Panel("Results", trailing = p.record) {
            p.games.forEachIndexed { i, g ->
                if (i > 0) Hairline(Fo.LineSoft)
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (g.label.isNotEmpty()) "Post" else "Wk ${g.week}", style = FoType.small, modifier = Modifier.width(44.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${g.where} " + (if (g.oppRank > 0) "No. ${g.oppRank} " else "") + g.opponent, style = FoType.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val note = g.label.ifEmpty { g.rivalry }
                        if (note.isNotEmpty()) Text(note, style = FoType.small.copy(color = Fo.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(g.score, style = FoType.data.copy(color = if (g.won) Fo.Good else Fo.Bad))
                }
            }
        }
    }
}

@Composable
private fun BigStat(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(label.uppercase(), style = FoType.label)
        Text(value, style = FoType.score)
    }
}

@Composable
private fun Line(mark: String, text: String) {
    Row(Modifier.padding(vertical = 3.dp)) {
        Text(mark, style = FoType.body, modifier = Modifier.width(26.dp))
        Text(text, style = FoType.body, modifier = Modifier.weight(1f))
    }
}

/** "Record: 11-2 · Playoff bound" one-liner for a card that links to the scrapbook. */
fun yearbookTeaser(c: Career): String {
    val last = Scrapbook.pages(c).firstOrNull() ?: return "A page for every season: results, best wins, stars, awards and the signature play."
    return "${last.season}: ${last.headline} (${last.record})"
}
