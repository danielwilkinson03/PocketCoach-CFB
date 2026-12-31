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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.season.Award
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.News
import com.pocketcoach.engine.season.NewsCategory
import com.pocketcoach.engine.season.NewsStory
import com.pocketcoach.engine.season.ShowSegment

/** Filters across the top of the news section. */
private enum class NewsFilter(val label: String, val cats: Set<NewsCategory>?) {
    ALL("All", null),
    TOP("Top", emptySet()),
    MINE("Your team", setOf(NewsCategory.YOUR_TEAM)),
    SCORES("Scores", setOf(NewsCategory.RECAP, NewsCategory.UPSET, NewsCategory.TOP, NewsCategory.RIVALRY)),
    RANKINGS("Rankings", setOf(NewsCategory.RANKINGS, NewsCategory.PLAYOFF, NewsCategory.CONFERENCE, NewsCategory.STREAK)),
    COACHING("Coaching", setOf(NewsCategory.COACHING)),
    RECRUITING("Recruiting", setOf(NewsCategory.RECRUITING)),
    LOG("Program log", setOf()),
}

/** The full news section: every story of the career, newest first, with filters. */
@Composable
fun NewsScreen(vm: AppViewModel, back: Screen) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    LaunchedEffect(Unit) { if (c.desk.unread > 0) vm.update { it.desk.unread = 0 } }
    var filter by rememberSaveable { mutableStateOf(NewsFilter.ALL) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("News", onBack = { vm.go(back) }, right = {
            if (News.hasShow(c)) SmallButton("Preview show") { vm.go(Screen.PreviewShow(Screen.News(back))) }
        })
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NewsFilter.entries.forEach { f -> SmallButton(f.label, selected = f == filter) { filter = f } }
        }
        if (filter == NewsFilter.LOG) {
            LazyColumn(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                item { Text("Everything that has happened to your program, newest first.", style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(vertical = 6.dp)) }
                items(c.news) { line -> Text("• $line", style = FoType.body, modifier = Modifier.padding(vertical = 4.dp)) }
            }
        } else {
            val stories = c.desk.stories.filter { s ->
                when (filter) {
                    NewsFilter.ALL -> true
                    NewsFilter.TOP -> s.big
                    else -> s.category in filter.cats!!
                }
            }
            if (stories.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.TopCenter) {
                    Text("No stories here yet. Check back after this week's games.", style = FoType.body.copy(color = Fo.Muted))
                }
            } else {
                LazyColumn(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Gap(2.dp) }
                    items(stories) { s -> NewsStoryCard(c, s) }
                    item { Gap(14.dp) }
                }
            }
        }
    }
}

@Composable
fun NewsStoryCard(c: Career, s: NewsStory) {
    var open by remember(s) { mutableStateOf(s.big) }
    PcCard(Modifier.fillMaxWidth(), highlight = s.big, onClick = { open = !open }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${s.category.label.uppercase()} · ${s.weekLabel.uppercase()}${if (s.season != c.season) " · ${s.season}" else ""}",
                style = FoType.label.copy(color = if (s.category == NewsCategory.UPSET || s.big) Fo.Gold else Fo.Text2, fontSize = 12.sp),
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            s.teams.take(2).forEach { id -> HGap(4.dp); TeamBadge(c.info(id), 24.dp) }
        }
        Gap(4.dp)
        Text(s.headline, style = FoType.title.copy(fontSize = 18.sp, lineHeight = 22.sp))
        Gap(4.dp)
        Text(s.body, style = FoType.body.copy(color = Fo.Text2), maxLines = if (open) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Small news card for the week hub: newest headlines and a link to the full section. */
@Composable
fun NewsTeaser(vm: AppViewModel, c: Career) {
    val unread = c.desk.unread
    PcCard(Modifier.fillMaxWidth(), onClick = { vm.go(Screen.News()) }) {
        val top = c.desk.stories.take(4)
        if (top.isEmpty()) c.news.take(3).forEach { Text("• $it", style = FoType.small, modifier = Modifier.padding(vertical = 2.dp)) }
        top.forEach { s ->
            Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(s.category.label.uppercase(), style = FoType.label.copy(fontSize = 11.sp, color = if (s.big) Fo.Gold else Fo.Muted), modifier = Modifier.width(78.dp), maxLines = 1)
                Text(s.headline, style = FoType.small.copy(color = Fo.Text), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Gap(4.dp)
        Text(if (unread > 0) "$unread new ${if (unread == 1) "story" else "stories"} · tap for all news" else "Tap for all news", style = FoType.small.copy(color = Fo.Gold))
    }
}

/** Big card that opens this week's preview show. */
@Composable
fun PreviewShowTeaser(vm: AppViewModel, c: Career) {
    if (!News.hasShow(c)) return
    Column(
        Modifier.fillMaxWidth().clip(PanelShape).background(Fo.CardHi).clickable { vm.go(Screen.PreviewShow(Screen.Hub())) }.padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clip(PanelShape).background(Fo.Gold).padding(horizontal = 8.dp, vertical = 2.dp)) {
                Text("ON AIR", style = FoType.label.copy(color = Fo.NavyDark, fontSize = 12.sp, fontWeight = FontWeight.Bold))
            }
            HGap(8.dp)
            Text("SATURDAY COUNTDOWN", style = FoType.title, modifier = Modifier.weight(1f))
        }
        Gap(4.dp)
        Text("${News.weekLabel(c, c.week)} preview show: game of the week, your matchup, upset alert, ${Award.HEISMAN.short} watch, playoff picture and the panel's picks.", style = FoType.small)
        Text("Tap to read", style = FoType.small.copy(color = Fo.Gold))
    }
}

/** The preview show, read one segment at a time with big Next / Back buttons at the bottom. */
@Composable
fun PreviewShowScreen(vm: AppViewModel, back: Screen) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val show = remember(vm.version) { News.previewShow(c) }
    if (show == null) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader("Preview show", onBack = { vm.go(back) })
            Text("No show this week: there are no games left to preview.", style = FoType.body, modifier = Modifier.padding(14.dp))
        }
        return
    }
    var page by rememberSaveable { mutableIntStateOf(0) }
    val idx = page.coerceIn(0, show.segments.lastIndex)
    val seg = show.segments[idx]
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(show.title, onBack = { vm.go(back) }, right = { Text(show.subtitle.uppercase(), style = FoType.label.copy(fontSize = 12.sp, color = OnBarSoft), modifier = Modifier.padding(end = 8.dp)) })
        // Progress through the show.
        // Each segment is a thin bar with a 48 dp tall touch area around it.
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            show.segments.indices.forEach { i ->
                Box(Modifier.weight(1f).height(48.dp).clickable { page = i }, contentAlignment = Alignment.Center) {
                    Box(Modifier.fillMaxWidth().height(4.dp).clip(PanelShape).background(if (i <= idx) Fo.Gold else Fo.Card))
                }
            }
        }
        androidx.compose.runtime.key(idx) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
                ShowSegmentView(seg)
                Gap(14.dp)
            }
        }
        Row(Modifier.fillMaxWidth().background(Fo.NavyDark).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigButton("‹ Back", Modifier.weight(1f), enabled = idx > 0) { vm.haptics.tick(); page = idx - 1 }
            if (idx < show.segments.lastIndex) BigButton("Next ›", Modifier.weight(2f), gold = true, sub = show.segments[idx + 1].title) { vm.haptics.tick(); page = idx + 1 }
            else BigButton("Done", Modifier.weight(2f), gold = true) { vm.go(back) }
        }
    }
}

@Composable
fun ShowSegmentView(seg: ShowSegment) {
    // Lower-third style title bar.
    Row(Modifier.fillMaxWidth().clip(PanelShape).background(Fo.NavyDark), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.background(Fo.Gold).padding(horizontal = 10.dp, vertical = 10.dp)) {
            Text(seg.kicker, style = FoType.label.copy(color = Fo.NavyDark, fontSize = 12.sp, fontWeight = FontWeight.Bold))
        }
        Text(seg.title.uppercase(), style = FoType.title.copy(fontSize = 18.sp), modifier = Modifier.padding(horizontal = 10.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    Gap(10.dp)
    seg.lines.forEach { line ->
        val sp = line.speaker
        if (sp == null) {
            PcCard(Modifier.fillMaxWidth().padding(vertical = 4.dp)) { Text(line.text, style = FoType.bodyStrong) }
        } else {
            Column(Modifier.padding(vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(sp.display.uppercase(), style = FoType.label.copy(color = Fo.Gold))
                    HGap(6.dp)
                    Text(sp.tag, style = FoType.small.copy(color = Fo.Muted, fontSize = 12.sp))
                }
                Text(line.text, style = FoType.body.copy(lineHeight = 21.sp))
            }
        }
    }
    if (seg.table.isNotEmpty()) {
        Gap(8.dp)
        Column(Modifier.fillMaxWidth().clip(PanelShape).background(Fo.Card).padding(vertical = 4.dp)) {
            // Ranks fit a narrow first column; matchups and words ("Finalist") need a full one.
            val wideFirst = seg.table.any { it.first().length > 3 }
            // The panel's picks: one matchup, then three equal columns.
            val picks = seg.table.first().first() == "Game"
            seg.table.forEachIndexed { r, row ->
                Row(Modifier.fillMaxWidth().heightIn(min = 32.dp).background(if (r % 2 == 1) Fo.CardHi.copy(alpha = 0.4f) else Fo.Card).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    row.forEachIndexed { i, cell ->
                        val w = when {
                            row.size == 4 && picks -> if (i == 0) 1.5f else 1f
                            row.size == 4 && i == 0 -> if (wideFirst) 0.9f else 0.4f
                            row.size == 4 && i == 1 -> 1.6f
                            row.size == 4 && i == 3 -> 1.6f
                            else -> 1f
                        }
                        val moveColor = when {
                            cell.startsWith("▲") || cell == "NEW" -> Fo.Good
                            cell.startsWith("▼") -> Fo.Bad
                            else -> if (i == 0) Fo.Text2 else Fo.Text
                        }
                        Text(cell, style = FoType.small.copy(color = moveColor, fontWeight = if (i == 1 || r == 0 && row.size == 3) FontWeight.SemiBold else FontWeight.Normal), modifier = Modifier.weight(w).padding(end = 4.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
