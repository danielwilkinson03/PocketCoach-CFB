package com.pocketcoach.app.ui

import androidx.compose.foundation.background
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.Committee
import com.pocketcoach.engine.season.CommitteeEntry
import com.pocketcoach.engine.season.CommitteeRelease

/** Home-screen card when a new committee ranking is out and not opened yet. */
@Composable
fun CommitteeCard(vm: AppViewModel, c: Career) {
    val r = Committee.latest(c) ?: return
    if (!c.committee.unseen) return
    val mine = r.entries.firstOrNull { it.teamId == c.userTeamId }
    PcCard(Modifier.fillMaxWidth(), highlight = true, onClick = { vm.go(Screen.Committee(Screen.Hub())) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clip(PanelShape).background(Fo.Gold).padding(horizontal = 8.dp, vertical = 2.dp)) {
                Text(if (r.final) "SELECTION DAY" else "NEW", style = FoType.label.copy(color = Fo.NavyDark, fontSize = 12.sp, fontWeight = FontWeight.Bold))
            }
            HGap(8.dp)
            Text("PLAYOFF RANKINGS", style = FoType.title, modifier = Modifier.weight(1f))
        }
        Gap(4.dp)
        Text(
            "${r.label}: the selection committee's ${if (r.final) "final" else if (r.number == 1) "first" else "latest"} top 25" +
                (if (r.final) " and the playoff field." else ", with the reasons for every spot."),
            style = FoType.small,
        )
        Text(
            (mine?.let { "${c.userTeam.school} is No. ${it.rank}" } ?: "${c.userTeam.school} is not ranked") + " · tap to watch the reveal",
            style = FoType.small.copy(color = Fo.Gold),
        )
    }
}

/**
 * The committee's ranking, revealed like the TV show: from No. 25 up to No. 1, one tap at a time (or all at once),
 * then the chair's comments, the field "if the season ended today" and the first teams out.
 */
@Composable
fun CommitteeScreen(vm: AppViewModel, back: Screen) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val releases = Committee.releases(c)
    if (releases.isEmpty()) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader("Playoff rankings", onBack = { vm.go(back) })
            Text(
                "The selection committee's first ranking comes out the Tuesday after week ${Committee.firstReleaseWeek(c)}, " +
                    "then every week until Selection Sunday. Until then, the polls are the only rankings.",
                style = FoType.body, modifier = Modifier.padding(16.dp),
            )
        }
        return
    }
    // A new release starts hidden and is revealed from No. 25; older ones open fully shown.
    val fresh = c.committee.unseen
    var pick by rememberSaveable { mutableIntStateOf(releases.lastIndex) }
    val r = releases[pick.coerceIn(0, releases.lastIndex)]
    var shown by rememberSaveable(r.number) { mutableIntStateOf(if (fresh && r === releases.last()) 0 else r.entries.size) }
    LaunchedEffect(Unit) { if (fresh) vm.update { it.committee.unseen = false } }
    val done = shown >= r.entries.size
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Playoff rankings", onBack = { vm.go(back) }, subtitle = "${c.season} · ${r.label}")
        if (releases.size > 1) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                releases.forEachIndexed { i, rel -> MiniChip(rel.label.removePrefix("Tue, ").replace("Selection Sunday", "Final").substringBefore(","), i == pick, Modifier) { pick = i } }
            }
            Hairline()
        }
        val visible = r.entries.filter { it.rank > r.entries.size - shown }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            if (done) {
                item { ChairPanel(c, r) }
                item { FieldPanel(c, r) }
            }
            item {
                TableHeader("#" to 0.5f, "Team" to 3f, "Rec" to 0.8f, "" to 0.6f, end = setOf(2, 3), modifier = Modifier.padding(top = 6.dp))
            }
            items(visible, key = { it.teamId }) { e -> CommitteeRow(c, e, first = r.number == 1, highlight = !done && e.rank == r.entries.size - shown + 1) }
            if (!done) item {
                Text("${r.entries.size - shown} teams still to come", style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(16.dp))
            }
        }
        if (!done) {
            Row(Modifier.fillMaxWidth().background(Fo.NavyDark).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton("Show all", Modifier.weight(1f)) { shown = r.entries.size; vm.haptics.tick() }
                val next = r.entries.size - shown
                BigButton("Reveal No. $next", Modifier.weight(2f), gold = true, sub = if (next <= 4) "a top-four spot" else if (next <= r.field.size) "inside the playoff line" else null) {
                    shown++
                    val id = r.entries.first { it.rank == next }.teamId
                    if (id == c.userTeamId || next == 1) vm.haptics.touchdown() else vm.haptics.tick()
                }
            }
        }
    }
}

@Composable
private fun CommitteeRow(c: Career, e: CommitteeEntry, first: Boolean, highlight: Boolean) {
    val info = c.info(e.teamId)
    val mine = e.teamId == c.userTeamId
    Column(Modifier.fillMaxWidth().background(if (mine || highlight) Fo.CardHi else Color.Transparent)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(start = 16.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${e.rank}", style = FoType.bodyStrong.copy(color = Fo.Text2), modifier = Modifier.weight(0.5f))
            Row(Modifier.weight(3f), verticalAlignment = Alignment.CenterVertically) {
                TeamBadge(info, 22.dp); HGap(8.dp)
                Text(info.school, style = FoType.bodyStrong.copy(color = if (mine) LocalAccent.current else Fo.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(e.record, style = FoType.body, modifier = Modifier.weight(0.8f), textAlign = TextAlign.End)
            val mv = Committee.move(e, first)
            Text(mv, style = FoType.small.copy(color = if (mv.startsWith("▲") || mv == "NEW") Fo.Good else if (mv.startsWith("▼")) Fo.Bad else Fo.Text2, fontWeight = FontWeight.SemiBold),
                modifier = Modifier.weight(0.6f), textAlign = TextAlign.End)
        }
        if (e.reason.isNotEmpty()) Text(e.reason, style = FoType.small, modifier = Modifier.padding(start = 16.dp + 0.dp, end = 16.dp, bottom = 2.dp).padding(start = 30.dp))
        Text("vs ranked ${e.vsRanked} · schedule strength No. ${e.sos}", style = FoType.small.copy(color = Fo.Muted, fontSize = 12.sp),
            modifier = Modifier.padding(start = 46.dp, end = 16.dp, bottom = 8.dp))
        Hairline(Fo.LineSoft)
    }
}

@Composable
private fun ChairPanel(c: Career, r: CommitteeRelease) {
    if (r.chair.isEmpty()) return
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
        Panel("From the committee chair") {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                r.chair.forEach { Text(it, style = FoType.body.copy(lineHeight = 20.sp)) }
            }
        }
    }
}

@Composable
private fun FieldPanel(c: Career, r: CommitteeRelease) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp)) {
        Panel(if (r.final) "The playoff field" else "If the season ended today", trailing = "${r.field.size} teams") {
            val byes = com.pocketcoach.engine.season.Postseason.byeCount(r.field.size)
            r.field.forEachIndexed { i, id ->
                if (i > 0) Hairline(Fo.LineSoft)
                val mine = id == c.userTeamId
                Row(Modifier.fillMaxWidth().background(if (mine) Fo.CardHi else Color.Transparent).heightIn(min = 40.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", style = FoType.bodyStrong.copy(color = Fo.Text2), modifier = Modifier.width(28.dp))
                    TeamBadge(c.info(id), 20.dp); HGap(8.dp)
                    Text(c.info(id).school, style = FoType.bodyStrong.copy(color = if (mine) LocalAccent.current else Fo.Text), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    val tag = listOfNotNull(r.bids[i].takeIf { it.isNotEmpty() }, if (i < byes) "bye" else null).joinToString(" · ").ifEmpty { "at-large" }
                    Text(tag, style = FoType.small.copy(color = if (r.bids[i].isNotEmpty()) Fo.Gold else Fo.Text2), maxLines = 1)
                }
            }
            if (r.out.isNotEmpty()) {
                Hairline()
                Text(
                    (if (r.final) "Left out: " else "First four out: ") + r.out.joinToString(", ") { c.info(it).school },
                    style = FoType.small, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
            if (!r.final) {
                Text(
                    "The highest-ranked team in each conference stands in as its champion until the title games are played.",
                    style = FoType.small.copy(color = Fo.Muted, fontSize = 12.sp), modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                )
            }
        }
    }
}
