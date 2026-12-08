package com.pocketcoach.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.model.TeamInfo
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.sim.Clip
import com.pocketcoach.engine.sim.DriveRecord
import com.pocketcoach.engine.sim.GameEvent
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayAnim
import com.pocketcoach.engine.sim.PlayKind
import com.pocketcoach.engine.sim.PlayRecord
import com.pocketcoach.engine.sim.Pt
import com.pocketcoach.engine.sim.TeamSide

/** What the replay viewer shows: the dots plus who was on the field. */
class ReplayItem(
    val anim: PlayAnim,
    val ballOn: Int,
    val offense: TeamInfo,
    val defense: TeamInfo,
    val home: TeamInfo,
    val offenseIsHome: Boolean,
    val title: String,
    val detail: String,
    val text: String,
    /** Builds the clip to keep when the star is tapped (null = can't be starred here). */
    val clip: (() -> Clip)? = null,
    val clipId: Long = -1,
    /** Uniforms worn, when known (live games); saved highlights show plain team colors. */
    val offKit: com.pocketcoach.engine.model.Uniform? = null,
    val defKit: com.pocketcoach.engine.model.Uniform? = null,
)

fun replayItemOf(r: PlayRecord, sim: GameSim, clip: (() -> Clip)?, clipId: Long): ReplayItem? {
    val a = r.anim ?: return null
    val off = sim.team(r.offense).info
    val def = sim.team(r.offense.other()).info
    return ReplayItem(
        a, r.ballOn, off, def, sim.setup.home.info, r.offense == TeamSide.HOME,
        title = if (r.highlightScore >= 30) Clip.headline(r, off.school, def.school) else "${off.abbr} ball",
        detail = "${r.period} ${GameSim.fmtClock(r.clock)} · ${r.situation}",
        text = r.text, clip = clip, clipId = clipId,
        offKit = sim.kit(r.offense), defKit = sim.kit(r.offense.other()),
    )
}

fun replayItemOf(clip: Clip, c: Career): ReplayItem = ReplayItem(
    clip.toAnim(), clip.ballOn, c.info(clip.offenseId), c.info(clip.defenseId), c.info(clip.homeId), clip.offenseIsHome,
    title = clip.title, detail = "${clip.game} · ${clip.situation}", text = clip.text, clip = { clip }, clipId = clip.id,
)

private fun lerpP(a: Pt, b: Pt, f: Float) = Pt(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f)

/**
 * Instant replay: the play's dots exactly as they moved, with play/pause, slow motion and a scrubber.
 * [starred] null hides the star.
 */
@Composable
fun ReplayViewer(item: ReplayItem, starred: Boolean?, onStar: () -> Unit, onClose: () -> Unit, handleBack: Boolean = true, startSpeed: Float = 1f) {
    val a = item.anim
    val last = (a.frameCount - 1).toFloat()
    var frame by remember(a) { mutableFloatStateOf(0f) }
    var playing by remember(a) { mutableStateOf(true) }
    var speed by remember { mutableFloatStateOf(startSpeed) }
    if (handleBack) BackHandler(onBack = onClose)

    LaunchedEffect(a, playing, speed) {
        if (!playing) return@LaunchedEffect
        if (frame >= last) frame = 0f
        var prev = -1L
        while (true) {
            val now = withFrameNanos { it }
            if (prev >= 0) frame += (now - prev) / 1e9f * speed / a.dt
            prev = now
            if (frame >= last) { frame = last; playing = false; break }
        }
    }

    Column(Modifier.fillMaxSize().background(Pc.NavyDark).clickable(enabled = false) {}) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("INSTANT REPLAY", style = PcType.label.copy(color = Pc.Gold))
                Text(item.title, style = PcType.title.copy(fontSize = 18.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(item.detail, style = PcType.small, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            SmallButton("✕ Close", onClick = onClose)
        }
        Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 8.dp).clip(RoundedCornerShape(10.dp))) {
            val i = frame.toInt().coerceIn(0, a.frameCount - 1)
            val j = (i + 1).coerceAtMost(a.frameCount - 1)
            val f = frame - i
            FieldView(
                a.tracks.map { tr -> Dot(tr.label, tr.offense, lerpP(tr.points[i], tr.points[j], f), tr.highlight) },
                lerpP(a.ball[i], a.ball[j], f), item.ballOn, a.firstDownY,
                teamColor(item.offense.primaryColor), teamColor(item.defense.primaryColor), item.home, item.offenseIsHome,
                offKit = item.offKit, defKit = item.defKit,
            )
            if (speed < 1f) {
                Text(
                    "SLOW MO ${if (speed == 0.25f) "¼" else "½"}×", style = PcType.label.copy(color = Pc.Gold),
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).clip(CardShape).background(Pc.NavyDark.copy(alpha = 0.8f)).padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        Column(Modifier.fillMaxWidth().background(Pc.Navy).padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(item.text, style = PcType.bodyStrong.copy(fontSize = 14.sp), maxLines = 3, overflow = TextOverflow.Ellipsis)
            Slider(
                value = frame, onValueChange = { playing = false; frame = it }, valueRange = 0f..last.coerceAtLeast(1f),
                colors = SliderDefaults.colors(thumbColor = Pc.Gold, activeTrackColor = Pc.Gold, inactiveTrackColor = Pc.CardHi),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                BigButton(if (playing) "❚❚ Pause" else if (frame >= last) "↺ Again" else "▶ Play", Modifier.weight(1.4f), gold = true) {
                    if (!playing && frame >= last) frame = 0f
                    playing = !playing
                }
                for ((label, s) in listOf("¼×" to 0.25f, "½×" to 0.5f, "1×" to 1f)) {
                    SmallButton(label, Modifier.weight(0.7f), selected = speed == s) { speed = s }
                }
            }
            if (starred != null) {
                Gap(6.dp)
                BigButton(if (starred) "★ Saved to highlights" else "☆ Save to my highlights", Modifier.fillMaxWidth(), enabled = !starred, onClick = onStar)
            }
        }
    }
}

// ---------- box score, play-by-play, drive chart ----------

enum class StatsTab(val label: String) { BOX("Box score"), PLAYS("Plays"), DRIVES("Drives"), WIN("Win %") }

@Composable
fun StatsTabs(selected: StatsTab, onPick: (StatsTab) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StatsTab.entries.forEach { t -> SmallButton(t.label, Modifier.weight(1f), selected = t == selected) { onPick(t) } }
    }
}

/** The tab's content. Not scrollable itself: put it inside a scrolling column. */
@Composable
fun GameStats(sim: GameSim, tab: StatsTab, onReplay: (PlayRecord) -> Unit) {
    when (tab) {
        StatsTab.BOX -> BoxScore(sim)
        StatsTab.PLAYS -> PlayByPlay(sim, onReplay)
        StatsTab.DRIVES -> DriveChart(sim)
        StatsTab.WIN -> WinChart(sim, onReplay)
    }
}

// ---------- live win probability ----------

/** Your win chance before every play (a broadcast-style line chart) and the plays that swung it most. */
@Composable
private fun WinChart(sim: GameSim, onReplay: (PlayRecord) -> Unit) {
    val me = sim.userSide
    val mine = sim.team(me).info
    val theirs = sim.team(me.other()).info
    val chart = sim.winChart(me)
    val now = chart.last()
    val myColor = teamColor(mine.primaryColor)
    val theirColor = teamColor(theirs.primaryColor)
    PcCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${mine.school.uppercase()} WIN CHANCE", style = PcType.label)
                Text(if (sim.isOver) "Final" else "Pregame ${chart.first()}%", style = PcType.small.copy(color = Pc.Muted))
            }
            Text("$now%", style = PcType.headline.copy(color = Pc.Gold))
        }
        Gap(8.dp)
        Row {
            Column(Modifier.height(150.dp).width(40.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text(mine.abbr, style = PcType.small.copy(fontSize = 11.sp, color = Pc.Text), maxLines = 1)
                Text("50%", style = PcType.small.copy(fontSize = 11.sp, color = Pc.Muted))
                Text(theirs.abbr, style = PcType.small.copy(fontSize = 11.sp, color = Pc.Text), maxLines = 1)
            }
            Canvas(Modifier.weight(1f).height(150.dp)) {
                val w = size.width; val h = size.height
                val n = (chart.size - 1).coerceAtLeast(1)
                fun x(i: Int) = w * i / n
                fun y(p: Int) = h * (100 - p) / 100f
                drawRect(Pc.NavyDark, Offset.Zero, size)
                for (p in listOf(25, 75)) drawLine(Color.White.copy(alpha = 0.10f), Offset(0f, y(p)), Offset(w, y(p)), 1f)
                // Quarter breaks: a line where each new period starts.
                var lastPeriod = sim.plays.firstOrNull()?.period
                sim.plays.forEachIndexed { i, r ->
                    if (r.period != lastPeriod) {
                        lastPeriod = r.period
                        drawLine(Color.White.copy(alpha = 0.22f), Offset(x(i), 0f), Offset(x(i), h), 1f)
                    }
                }
                val mid = y(50)
                val area = Path().apply {
                    moveTo(0f, mid)
                    chart.forEachIndexed { i, p -> lineTo(x(i), y(p)) }
                    lineTo(x(chart.size - 1), mid)
                    close()
                }
                clipRect(0f, 0f, w, mid) { drawPath(area, myColor.copy(alpha = 0.45f)) }
                clipRect(0f, mid, w, h) { drawPath(area, theirColor.copy(alpha = 0.45f)) }
                drawLine(Color.White.copy(alpha = 0.45f), Offset(0f, mid), Offset(w, mid), 1.5f)
                val line = Path().apply {
                    chart.forEachIndexed { i, p -> if (i == 0) moveTo(x(i), y(p)) else lineTo(x(i), y(p)) }
                }
                drawPath(line, Pc.Gold, style = Stroke(width = 2.5.dp.toPx()))
                drawCircle(Pc.Gold, 4.dp.toPx(), Offset(x(chart.size - 1), y(now)))
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 40.dp, top = 2.dp)) {
            Text("Kickoff", style = PcType.small.copy(fontSize = 11.sp, color = Pc.Muted), modifier = Modifier.weight(1f))
            Text(if (sim.isOver) "Final" else "Now", style = PcType.small.copy(fontSize = 11.sp, color = Pc.Muted))
        }
    }
    SectionLabel("Biggest swings")
    val swings = sim.swingPlays(me)
    if (swings.isEmpty()) Text("No big swings yet.", style = PcType.small)
    for (s in swings) {
        val r = s.play
        Row(
            Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(CardShape).background(Pc.Card)
                .then(if (r.canReplay) Modifier.clickable { onReplay(r) } else Modifier).heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${r.period} ${GameSim.fmtClock(r.clock)}" + (if (r.situation.isNotEmpty()) " · ${r.situation}" else "") + " · ${s.before}% → ${s.after}%",
                    style = PcType.small.copy(fontSize = 11.sp, color = Pc.Muted),
                )
                Text(r.text, style = PcType.small.copy(color = Pc.Text), maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Text(
                (if (s.change > 0) "+" else "−") + "${s.size}%",
                style = PcType.bodyStrong.copy(color = if (s.change > 0) Pc.Good else Pc.Bad),
                modifier = Modifier.padding(start = 8.dp),
            )
            if (r.canReplay) Text("▶", style = PcType.title.copy(color = Pc.Gold, fontSize = 18.sp), modifier = Modifier.padding(start = 8.dp))
        }
    }
    Gap(6.dp)
    Text(
        "Win chance comes from the score, the time left, who has the ball and where, and how the teams matched up before kickoff. A swing is how much one play moved it.",
        style = PcType.small.copy(color = Pc.Muted),
    )
}

@Composable
private fun BoxScore(sim: GameSim) {
    val home = sim.setup.home.info
    val away = sim.setup.away.info
    // Line score.
    PcCard(Modifier.fillMaxWidth()) {
        val ot = sim.pointsByPeriod(TeamSide.HOME)[4] + sim.pointsByPeriod(TeamSide.AWAY)[4] > 0 || sim.overtime > 0
        val cols = listOf("1", "2", "3", "4") + (if (ot) listOf("OT") else emptyList()) + "T"
        Row {
            Text("", Modifier.weight(1f))
            cols.forEach { Text(it, style = PcType.label, modifier = Modifier.width(34.dp), textAlign = TextAlign.End) }
        }
        for (side in listOf(TeamSide.AWAY, TeamSide.HOME)) {
            val info = sim.team(side).info
            val pts = sim.pointsByPeriod(side)
            val shownQ = if (sim.isOver) 4 else sim.quarter.coerceAtMost(4)
            Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(teamColor(info.primaryColor)))
                Text(" ${info.abbr}", style = PcType.bodyStrong, modifier = Modifier.weight(1f))
                for (q in 0 until 4) Text(if (q < shownQ) "${pts[q]}" else "–", style = PcType.body, modifier = Modifier.width(34.dp), textAlign = TextAlign.End)
                if (ot) Text("${pts[4]}", style = PcType.body, modifier = Modifier.width(34.dp), textAlign = TextAlign.End)
                Text("${sim.score(side)}", style = PcType.bodyStrong.copy(color = Pc.Gold), modifier = Modifier.width(34.dp), textAlign = TextAlign.End)
            }
        }
    }
    SectionLabel("Team stats")
    PcCard(Modifier.fillMaxWidth()) {
        Row { Text("", Modifier.weight(1f)); Text(away.abbr, style = PcType.label, modifier = Modifier.width(76.dp), textAlign = TextAlign.End); Text(home.abbr, style = PcType.label, modifier = Modifier.width(76.dp), textAlign = TextAlign.End) }
        val a = sim.awayStats; val h = sim.homeStats
        fun pct(c: Int, t: Int) = "$c-$t"
        Stat2("Total yards", "${a.totalYds}", "${h.totalYds}")
        Stat2("Passing", "${a.passYds}", "${h.passYds}")
        Stat2("Comp-Att", pct(a.passComp, a.passAtt), pct(h.passComp, h.passAtt))
        Stat2("Rushing", "${a.rushYds}", "${h.rushYds}")
        Stat2("Rushes", "${a.rushAtt}", "${h.rushAtt}")
        Stat2("Yards per play", ypp(a.totalYds, a.plays), ypp(h.totalYds, h.plays))
        Stat2("First downs", "${a.firstDowns}", "${h.firstDowns}")
        Stat2("3rd down", pct(a.thirdConv, a.thirdAtt), pct(h.thirdConv, h.thirdAtt))
        Stat2("4th down", pct(a.fourthConv, a.fourthAtt), pct(h.fourthConv, h.fourthAtt))
        Stat2("Turnovers", "${a.turnovers}", "${h.turnovers}")
        Stat2("Sacks", "${a.sacks}", "${h.sacks}")
        Stat2("Penalties", "${a.penalties}-${a.penaltyYds}", "${h.penalties}-${h.penaltyYds}")
        Stat2("Possession", GameSim.fmtClock(sim.possessionSeconds(TeamSide.AWAY)), GameSim.fmtClock(sim.possessionSeconds(TeamSide.HOME)))
    }
    for (side in listOf(TeamSide.AWAY, TeamSide.HOME)) {
        val team = sim.team(side)
        val ids = team.players.map { it.id }.toSet()
        val lines = sim.playerStats.filterKeys { it in ids }
        SectionLabel("${team.info.school} players")
        PcCard(Modifier.fillMaxWidth()) {
            val passers = lines.filter { it.value.passAtt > 0 }.entries.sortedByDescending { it.value.passAtt }
            val rushers = lines.filter { it.value.rushAtt > 0 }.entries.sortedByDescending { it.value.rushYds }.take(4)
            val receivers = lines.filter { it.value.rec > 0 }.entries.sortedByDescending { it.value.recYds }.take(5)
            if (passers.isEmpty() && rushers.isEmpty()) Text("No stats yet.", style = PcType.small)
            if (passers.isNotEmpty()) {
                StatHeader("Passing", "C/ATT", "YDS", "TD", "INT")
                passers.forEach { (id, s) -> StatLineRow(sim.nameOf(id), "${s.passComp}/${s.passAtt}", "${s.passYds}", "${s.passTd}", "${s.ints}") }
            }
            if (rushers.isNotEmpty()) {
                StatHeader("Rushing", "CAR", "YDS", "AVG", "TD")
                rushers.forEach { (id, s) -> StatLineRow(sim.nameOf(id), "${s.rushAtt}", "${s.rushYds}", avg(s.rushYds, s.rushAtt), "${s.rushTd}") }
            }
            if (receivers.isNotEmpty()) {
                StatHeader("Receiving", "REC", "YDS", "AVG", "TD")
                receivers.forEach { (id, s) -> StatLineRow(sim.nameOf(id), "${s.rec}", "${s.recYds}", avg(s.recYds, s.rec), "${s.recTd}") }
            }
        }
    }
    SectionLabel("Scoring")
    PcCard(Modifier.fillMaxWidth()) {
        if (sim.scoringSummary.isEmpty()) Text("No scoring yet.", style = PcType.small)
        sim.scoringSummary.forEach { Text(it, style = PcType.small, modifier = Modifier.padding(vertical = 2.dp)) }
    }
}

private fun ypp(y: Int, p: Int) = if (p == 0) "0.0" else "%.1f".format(y / p.toFloat())
private fun avg(y: Int, n: Int) = if (n == 0) "0.0" else "%.1f".format(y / n.toFloat())

@Composable
private fun Stat2(label: String, a: String, h: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, style = PcType.small, modifier = Modifier.weight(1f))
        Text(a, style = PcType.bodyStrong, modifier = Modifier.width(76.dp), textAlign = TextAlign.End)
        Text(h, style = PcType.bodyStrong, modifier = Modifier.width(76.dp), textAlign = TextAlign.End)
    }
}

@Composable
private fun StatHeader(title: String, vararg cols: String) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp)) {
        Text(title.uppercase(), style = PcType.label.copy(color = Pc.Gold), modifier = Modifier.weight(1f))
        cols.forEach { Text(it, style = PcType.label.copy(fontSize = 12.sp), modifier = Modifier.width(48.dp), textAlign = TextAlign.End) }
    }
}

@Composable
private fun StatLineRow(name: String, vararg v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(name, style = PcType.small.copy(color = Pc.Text), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        v.forEach { Text(it, style = PcType.small.copy(color = Pc.Text), modifier = Modifier.width(48.dp), textAlign = TextAlign.End) }
    }
}

/** Every play, newest first, grouped under drive headers. Plays with dots have a ▶ to watch again. */
@Composable
private fun PlayByPlay(sim: GameSim, onReplay: (PlayRecord) -> Unit) {
    if (sim.plays.isEmpty()) { Text("No plays yet.", style = PcType.small); return }
    var lastDrive = Int.MIN_VALUE
    for (r in sim.plays.asReversed()) {
        if (r.kind == PlayKind.PERIOD) {
            Text(r.text.uppercase(), style = PcType.label.copy(color = Pc.Gold), modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
            lastDrive = Int.MIN_VALUE
            continue
        }
        if (r.drive != lastDrive && r.drive >= 0) {
            lastDrive = r.drive
            sim.drives.getOrNull(r.drive)?.let { DriveHeader(sim, it) }
        }
        val big = r.highlightScore >= 30
        Row(
            Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(CardShape).background(if (big) Pc.CardHi else Pc.Card)
                .then(if (r.canReplay) Modifier.clickable { onReplay(r) } else Modifier).heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${r.period} ${GameSim.fmtClock(r.clock)}" + (if (r.situation.isNotEmpty()) " · ${r.situation}" else ""),
                    style = PcType.small.copy(fontSize = 11.sp, color = Pc.Muted),
                )
                Text(r.text, style = PcType.small.copy(color = if (scoring(r)) Pc.Gold else Pc.Text), maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            if (r.canReplay) Text("▶", style = PcType.title.copy(color = Pc.Gold, fontSize = 18.sp), modifier = Modifier.padding(start = 8.dp))
        }
    }
}

private fun scoring(r: PlayRecord) = r.events.any { it == GameEvent.TOUCHDOWN || it == GameEvent.FIELD_GOAL || it == GameEvent.SAFETY || it == GameEvent.TWO_POINT_GOOD }

@Composable
private fun DriveHeader(sim: GameSim, d: DriveRecord) {
    val info = sim.team(d.team).info
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(teamColor(info.primaryColor)))
        Text(
            " ${info.abbr} DRIVE · ${d.plays} plays, ${d.yards} yds" + (if (d.open) " · in progress" else " · ${d.result}"),
            style = PcType.label.copy(fontSize = 12.sp),
        )
    }
}

/** One row per possession: where it started and ended on a 100-yard strip, and how it ended. */
@Composable
private fun DriveChart(sim: GameSim) {
    if (sim.drives.isEmpty()) { Text("No drives yet.", style = PcType.small); return }
    Text("Each bar runs from the team's own goal line (left) to the opponent's (right).", style = PcType.small.copy(color = Pc.Muted))
    Gap(6.dp)
    for (d in sim.drives) {
        val info = sim.team(d.team).info
        val color = teamColor(info.primaryColor)
        Column(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(CardShape).background(Pc.Card).padding(horizontal = 10.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(info.abbr, style = PcType.bodyStrong, modifier = Modifier.width(52.dp))
                Text("${d.startPeriod} ${GameSim.fmtClock(d.startClock)}", style = PcType.small.copy(fontSize = 11.sp), modifier = Modifier.width(70.dp))
                Text(
                    if (d.open) "In progress" else d.result,
                    style = PcType.small.copy(color = if (d.scored || d.result == "Defensive touchdown") Pc.Gold else if (d.result in listOf("Interception", "Fumble", "Downs", "Safety")) Pc.Bad else Pc.Text, fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f), textAlign = TextAlign.End,
                )
            }
            Canvas(Modifier.fillMaxWidth().height(14.dp).padding(vertical = 3.dp)) {
                val w = size.width
                drawRect(Pc.Field, Offset.Zero, size)
                for (yd in 10..90 step 10) drawLine(Color.White.copy(alpha = 0.25f), Offset(w * yd / 100f, 0f), Offset(w * yd / 100f, size.height), 1f)
                drawLine(Color.White.copy(alpha = 0.6f), Offset(w / 2, 0f), Offset(w / 2, size.height), 1.5f)
                val s = d.startBallOn / 100f
                val e = (if (d.open) sim.ballOn.takeIf { sim.possession == d.team } ?: d.startBallOn else d.endBallOn) / 100f
                val l = minOf(s, e); val r = maxOf(s, e)
                drawRect(color, Offset(w * l, 0f), Size((w * (r - l)).coerceAtLeast(3f), size.height))
                drawRect(Color.White, Offset(w * s - 1f, 0f), Size(2f, size.height))
            }
            Text(
                "${d.plays} plays · ${d.yards} yds · ${GameSim.fmtClock(d.seconds)}",
                style = PcType.small.copy(fontSize = 11.sp, color = Pc.Muted),
            )
        }
    }
}

// ---------- highlights reel ----------

@Composable
fun ClipRow(clip: Clip, rank: Int?, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(PanelShape).background(if (clip.userGame) Fo.CardHi else Fo.Card)
            .clickable(onClick = onOpen).heightIn(min = 56.dp).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (rank != null) Text("$rank", style = FoType.score.copy(color = Fo.Gold, fontSize = 26.sp), modifier = Modifier.width(30.dp))
        Column(Modifier.weight(1f)) {
            Text(clip.title, style = FoType.bodyStrong, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(clip.game + if (clip.userGame) " · your game" else "", style = FoType.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("▶", style = FoType.title.copy(color = Fo.Gold), modifier = Modifier.padding(start = 8.dp))
    }
}

/** Top 5 plays of the week and the user's starred plays. */
@Composable
fun HighlightsScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    var open by remember { mutableStateOf<Clip?>(null) }
    var mine by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader("Highlights", onBack = { vm.go(Screen.Hub()) })
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallButton("Top 5 plays", Modifier.weight(1f), selected = !mine) { mine = false }
                    SmallButton("My highlights (${c.savedHighlights.size})", Modifier.weight(1f), selected = mine) { mine = true }
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
                if (!mine) {
                    Text(("Top 5 plays · " + c.topPlaysLabel.ifEmpty { "this week" }).uppercase(), style = FoType.label)
                    Gap(4.dp)
                    if (c.topPlays.isEmpty()) Text("The first Top 5 arrives after week 1's games.", style = FoType.small)
                    c.topPlays.forEachIndexed { i, clip -> ClipRow(clip, i + 1) { open = clip } }
                } else {
                    Text("Tap ☆ in any replay to keep a play here (up to ${Career.MAX_SAVED_HIGHLIGHTS}; the oldest drop off).", style = FoType.small.copy(color = Fo.Muted))
                    Gap(4.dp)
                    if (c.savedHighlights.isEmpty()) Text("No saved plays yet.", style = FoType.small)
                    c.savedHighlights.forEach { clip ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { ClipRow(clip, null) { open = clip } }
                            Text(
                                "Remove", style = FoType.small.copy(color = Fo.Bad),
                                modifier = Modifier.clickable { vm.removeHighlight(clip.id) }.heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 16.dp),
                            )
                        }
                    }
                }
                Gap(20.dp)
            }
        }
        open?.let { clip ->
            ReplayViewer(replayItemOf(clip, c), starred = c.savedHighlights.any { it.id == clip.id }, onStar = { vm.saveHighlight(clip) }, onClose = { open = null })
        }
    }
}
