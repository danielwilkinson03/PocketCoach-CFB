package com.pocketcoach.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.FanPost
import com.pocketcoach.engine.season.FanVoice
import com.pocketcoach.engine.season.Fans

private enum class FanFilter(val label: String, val voices: Set<FanVoice>?) {
    ALL("All", null),
    FANS("Fans", setOf(FanVoice.FAN, FanVoice.INSIDER)),
    RECRUITS("Recruits", setOf(FanVoice.RECRUIT)),
    RIVALS("Rivals", setOf(FanVoice.RIVAL)),
}

fun fanMoodColor(m: Int): Color = when {
    m >= 60 -> Fo.Good
    m >= 40 -> Fo.Gold
    else -> Fo.Bad
}

/** The fan reactions feed and the mood meter, full screen. */
@Composable
fun FanPulseScreen(vm: AppViewModel, back: Screen) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    LaunchedEffect(Unit) { if (c.fans.unread > 0) vm.update { it.fans.unread = 0 } }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Fan pulse", onBack = { vm.go(back) }, subtitle = c.userTeam.school)
        FanPulseContent(c)
    }
}

@Composable
fun FanPulseContent(c: Career) {
    val f = c.fans
    var filter by rememberSaveable { mutableStateOf(FanFilter.ALL) }
    val posts = f.posts.filter { filter.voices == null || it.voice in filter.voices!! }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Gap(4.dp) }
        item { MoodPanel(c) }
        if (f.drivers.isNotEmpty()) item {
            Panel("What moved them") {
                f.drivers.forEachIndexed { i, d ->
                    if (i > 0) Hairline(Fo.LineSoft)
                    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d.text, style = FoType.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(d.weekLabel + if (d.season != c.season) " · ${d.season}" else "", style = FoType.small.copy(color = Fo.Muted))
                        }
                        HGap(8.dp)
                        Text(if (d.delta > 0) "+${d.delta}" else if (d.delta < 0) "${d.delta}" else "·",
                            style = FoType.bodyStrong.copy(color = if (d.delta > 0) Fo.Good else if (d.delta < 0) Fo.Bad else Fo.Muted))
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FanFilter.entries.forEach { fl -> SmallButton(fl.label, selected = fl == filter) { filter = fl } }
            }
        }
        if (posts.isEmpty()) item {
            Text("Nothing here yet. Fans post after every game, big hire, quote and commitment.", style = FoType.body.copy(color = Fo.Muted), modifier = Modifier.padding(vertical = 12.dp))
        } else item {
            Panel("Feed") {
                posts.forEachIndexed { i, p -> if (i > 0) Hairline(Fo.LineSoft); FanPostRow(c, p) }
            }
        }
        item { Gap(16.dp) }
    }
}

@Composable
private fun MoodPanel(c: Career) {
    val f = c.fans
    val color = fanMoodColor(f.mood)
    val hs = Fans.weeklyHotSeat(f.mood)
    Panel("Fan mood", trailing = Fans.moodLabel(f.mood), trailingColor = color) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${f.mood}", style = FoType.title.copy(fontSize = 30.sp, color = color))
                Text(" / 100", style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(bottom = 5.dp))
            }
            Gap(6.dp)
            Meter(f.mood, color = color)
            if (f.trend.size >= 2) {
                Gap(10.dp)
                Text("This season, week by week", style = FoType.small.copy(color = Fo.Muted))
                Gap(4.dp)
                TrendChart(listOf(LocalAccent.current to f.trend))
            }
            Gap(8.dp)
            Text(
                when {
                    hs > 0 -> "Unhappy fans add +$hs to your hot seat each week."
                    hs < 0 -> "Happy fans take ${-hs} off your hot seat each week."
                    else -> "No effect on your hot seat right now (below 35 adds to it, 80 and up takes off)."
                },
                style = FoType.small.copy(color = if (hs > 0) Fo.Bad else if (hs < 0) Fo.Good else Fo.Text2),
            )
        }
    }
}

private fun likesText(n: Int) = if (n >= 1000) "%.1fK".format(n / 1000.0) else "$n"

@Composable
fun FanPostRow(c: Career, p: FanPost) {
    val stripe = when (p.tone) { 1 -> Fo.Good; -1 -> Fo.Bad; else -> Fo.Line }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(end = 12.dp)) {
        Box(Modifier.width(3.dp).heightIn(min = 64.dp).fillMaxHeight().background(stripe))
        Column(Modifier.weight(1f).padding(start = 10.dp, top = 8.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.author, style = FoType.bodyStrong.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                HGap(6.dp)
                Text(p.handle, style = FoType.small.copy(color = Fo.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (p.teamId.isNotEmpty() && p.teamId != c.userTeamId) { HGap(4.dp); TeamBadge(c.info(p.teamId), 18.dp) }
            }
            if (p.voice != FanVoice.FAN) {
                Text(p.voice.label.uppercase(), style = FoType.label.copy(fontSize = 10.sp, color = if (p.voice == FanVoice.RECRUIT) Fo.Gold else Fo.Text2))
            }
            Gap(2.dp)
            Text(p.text, style = FoType.body)
            Gap(3.dp)
            Text("${likesText(p.likes)} likes · ${p.weekLabel}${if (p.season != c.season) " · ${p.season}" else ""}", style = FoType.small.copy(color = Fo.Faint, fontWeight = FontWeight.Normal))
        }
    }
}

/** Week screen panel: the mood meter and the newest posts, opening the full feed. */
@Composable
fun FanPanel(c: Career, act: HubActions) {
    val f = c.fans
    val color = fanMoodColor(f.mood)
    Panel("Fan pulse", trailing = if (f.unread > 0) "${f.unread} new · Feed" else "Feed", onTrailing = { act.go(Screen.Fans()) }) {
        PanelRow(
            Fans.moodLabel(f.mood), detail = f.drivers.firstOrNull()?.let { "Latest: ${it.text}" } ?: "How your fans feel about the program",
            status = "${f.mood}", statusColor = color, first = true,
        ) { act.go(Screen.Fans()) }
        Box(Modifier.padding(horizontal = 12.dp).padding(bottom = 8.dp)) { Meter(f.mood, color = color) }
        f.posts.take(2).forEach { p -> Hairline(Fo.LineSoft); FanPostRow(c, p) }
    }
}
