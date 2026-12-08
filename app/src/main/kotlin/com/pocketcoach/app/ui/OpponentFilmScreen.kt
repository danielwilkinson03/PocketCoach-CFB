package com.pocketcoach.app.ui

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.season.FilmClip
import com.pocketcoach.engine.season.OpponentFilm
import com.pocketcoach.engine.sim.PlayArt
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.Pt

/**
 * The opponent film room: six clips of this week's opponent, one easy question each. Right answers give the
 * team a small edge on game day against those calls (see OpponentFilm in the engine).
 */
@Composable
fun OpponentFilmScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val clips = remember(c.season, c.week, c.userTeamId) { OpponentFilm.clips(c) }
    val game = c.userGameThisWeek()
    val opp = game?.let { c.info(it.opponentOf(c.userTeamId)) }
    if (clips.isEmpty() || opp == null) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader("Film room", onBack = { vm.go(Screen.Hub()) })
            Text("No opponent this week, so there's no film to watch.", style = FoType.body, modifier = Modifier.padding(16.dp))
        }
        return
    }
    val open = OpponentFilm.available(c)
    var index by rememberSaveable(c.season, c.week) {
        mutableIntStateOf(if (!open) clips.size else clips.indices.firstOrNull { OpponentFilm.answerOf(c, it) < 0 } ?: clips.size)
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Film room", onBack = { vm.go(Screen.Hub()) }, subtitle = "${opp.school} · ${OpponentFilm.summary(c)}")
        if (index >= clips.size) {
            FilmResults(vm, clips, open) { index = it }
        } else {
            FilmClipView(vm, clips, index, open, onNext = { index++ }, onResults = { index = clips.size })
        }
    }
}

@Composable
private fun FilmClipView(vm: AppViewModel, clips: List<FilmClip>, index: Int, open: Boolean, onNext: () -> Unit, onResults: () -> Unit) {
    val c = vm.career ?: return
    val clip = clips[index]
    val picked = OpponentFilm.answerOf(c, index)
    val answered = picked >= 0
    var showPlay by remember(index) { mutableStateOf(clip.showRoutes) }
    Column(Modifier.fillMaxSize()) {
        // Clip counter dots: green right, red missed, outline not yet.
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("CLIP ${index + 1} OF ${clips.size} · ${clip.situation.uppercase()}", style = FoType.label.copy(color = Fo.Gold), modifier = Modifier.weight(1f))
            clips.indices.forEach { i ->
                val a = OpponentFilm.answerOf(c, i)
                val col = when { a < 0 -> Fo.CardHi; a == clips[i].correct -> Fo.Good; else -> Fo.Bad }
                Box(Modifier.padding(start = 4.dp).size(if (i == index) 12.dp else 9.dp).clip(CircleShape).background(col))
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 8.dp)) {
            if (showPlay) FilmArt(clip)
            else FilmField(clip)
        }
        if (answered || clip.showRoutes) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!clip.showRoutes || answered) {
                    MiniChip("Pre-snap", !showPlay, Modifier) { showPlay = false }
                    MiniChip(if (clip.theirOffense) "Their play" else "Their coverage", showPlay, Modifier) { showPlay = true }
                }
            }
        }
        Column(Modifier.fillMaxWidth().heightIn(min = 230.dp).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp)) {
            Text(clip.prompt, style = FoType.title.copy(fontSize = 17.sp))
            if (!answered) {
                if (!open) {
                    Text("Kickoff has come. The film room is closed for this game.", style = FoType.small, modifier = Modifier.padding(vertical = 6.dp))
                } else clip.options.chunked(2).forEachIndexed { row, pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                        pair.forEachIndexed { j, opt ->
                            val i = row * 2 + j
                            Box(
                                Modifier.weight(1f).heightIn(min = 52.dp).clip(PanelShape).background(Fo.CardHi).clickable {
                                    var right = false
                                    vm.update { cc -> right = OpponentFilm.answer(cc, index, i) }
                                    if (right) vm.haptics.tick() else vm.haptics.hit(0.4f)
                                    // After answering, show what they really ran.
                                    showPlay = true
                                }.padding(6.dp),
                                contentAlignment = Alignment.Center,
                            ) { Text(opt, style = FoType.bodyStrong.copy(fontSize = 14.sp), textAlign = TextAlign.Center) }
                        }
                        if (pair.size == 1) Box(Modifier.weight(1f))
                    }
                }
            } else {
                val good = picked == clip.correct
                Text(
                    if (good) "RIGHT: your players will spot this on Saturday" else "MISSED: it was ${clip.options[clip.correct]}",
                    style = FoType.bodyStrong.copy(color = if (good) Fo.Good else Fo.Bad),
                    modifier = Modifier.padding(top = 6.dp),
                )
                clip.reveal.forEach { Text(it, style = FoType.body.copy(fontSize = 14.sp), modifier = Modifier.padding(vertical = 2.dp)) }
                Text(clip.habit, style = FoType.small.copy(color = Fo.Gold), modifier = Modifier.padding(vertical = 2.dp))
                Gap(6.dp)
                BigButton(if (index + 1 < clips.size) "Next clip" else "See your film grade", Modifier.fillMaxWidth(), gold = true) { onNext() }
            }
            // A closed film room is opened from the results list: always a way back to it.
            if (!open) {
                Gap(6.dp)
                BigButton("Back to results", Modifier.fillMaxWidth()) { onResults() }
            }
            Gap(8.dp)
        }
    }
}

/** The pre-snap picture, drawn like the game screen, on the opponent's home-field look. */
@Composable
private fun FilmField(clip: FilmClip) {
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp))) {
        FieldView(
            clip.dots.map { Dot(it.label, it.offense, it.at) }, Pt(0f, -0.7f), 35, 10f,
            teamColor(clip.offenseInfo.primaryColor), teamColor(clip.defenseInfo.primaryColor),
            if (clip.theirOffense) clip.offenseInfo else clip.defenseInfo, clip.theirOffense,
        )
    }
}

/** The play art: their routes and runs, or their coverage. */
@Composable
private fun FilmArt(clip: FilmClip) {
    Column(Modifier.fillMaxSize()) {
        if (clip.theirOffense) {
            val lines = remember(clip) { PlayArt.offense(clip.play, false) }
            val ghost = remember { PlayArt.defense(Playbook.def("c3_sky")) }
            PlayArtCanvas(lines, true, Modifier.fillMaxWidth().weight(1f).clip(PanelShape), ghost)
            ArtLegend(true)
        } else {
            val def = Playbook.def(clip.defPlayId ?: "c3_sky")
            val lines = remember(clip) { PlayArt.defense(def) }
            val ghost = remember(clip) { PlayArt.offense(clip.play, false) }
            Text(def.name.uppercase(), style = FoType.label)
            PlayArtCanvas(lines, false, Modifier.fillMaxWidth().weight(1f).clip(PanelShape), ghost)
            ArtLegend(false)
        }
    }
}

@Composable
private fun FilmResults(vm: AppViewModel, clips: List<FilmClip>, open: Boolean, onOpen: (Int) -> Unit) {
    val c = vm.career ?: return
    val g = OpponentFilm.grade(c)
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            PcCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("FILM GRADE", style = FoType.label.copy(color = Fo.Gold))
                        Text("${g.right} of ${g.total} right", style = FoType.title)
                    }
                    Text(g.letter, style = FoType.title.copy(fontSize = 36.sp, color = Fo.Gold, fontWeight = FontWeight.Bold))
                }
                Gap(6.dp)
                val lines = OpponentFilm.readsText(g.reads)
                if (lines.isEmpty()) Text("No calls recognized yet, so no edge on game day.", style = FoType.small)
                lines.forEach { Text("• $it", style = FoType.body.copy(fontSize = 14.sp), modifier = Modifier.padding(vertical = 2.dp)) }
                Gap(4.dp)
                Text("When they run a call you recognized, your players react a beat sooner: a small edge, smaller than a game plan point.", style = FoType.small.copy(color = Fo.Muted))
            }
            SectionLabel("Clips")
            clips.forEachIndexed { i, clip ->
                val a = OpponentFilm.answerOf(c, i)
                PanelRow(
                    "${clip.situation}: ${if (clip.theirOffense) "their offense" else "their defense"}",
                    if (a < 0) "Not watched yet" else clip.options[clip.correct],
                    status = when { a < 0 -> if (open) "Watch" else "Skipped"; a == clip.correct -> "Right"; else -> "Missed" },
                    statusColor = when { a < 0 -> Fo.Text2; a == clip.correct -> Fo.Good; else -> Fo.Bad },
                    first = i == 0,
                ) { onOpen(i) }
            }
        }
        Box(Modifier.padding(14.dp)) {
            BigButton("Done", Modifier.fillMaxWidth(), gold = true) { vm.go(Screen.Hub()) }
        }
    }
}
