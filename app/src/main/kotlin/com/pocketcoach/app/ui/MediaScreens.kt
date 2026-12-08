package com.pocketcoach.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.season.Award
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.Media

/** Post-game (or media days) press conference: one or two one-tap questions. */
@Composable
fun PressScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Press conference", onBack = { vm.go(Screen.Hub()) })
        val press = c.media.press
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            if (press == null) {
                PcCard(Modifier.fillMaxWidth()) { Text("No reporters waiting.", style = FoType.body) }
                return@Column
            }
            Text(press.title.uppercase(), style = FoType.label)
            Text("Your answers are quoted in the news and change team chemistry, player morale, recruiting and the hot seat.", style = FoType.small)
            press.questions.forEachIndexed { qi, q ->
                SectionLabel(q.reporter)
                PcCard(Modifier.fillMaxWidth(), highlight = q.answered == null) {
                    Text("\"${q.text}\"", style = FoType.title)
                    Gap(8.dp)
                    val picked = q.answered
                    if (picked != null) {
                        Text("You said: ${q.answers[picked].label}", style = FoType.bodyStrong.copy(color = Fo.Gold))
                        Text(q.answers[picked].effect, style = FoType.small)
                    } else {
                        q.answers.forEachIndexed { ai, a ->
                            SmallButton(a.label, Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                vm.update { Media.answer(it, qi, ai) }
                                if (vm.career?.media?.press == null) vm.go(Screen.Hub())
                            }
                            Text(a.effect, style = FoType.small, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp))
                        }
                    }
                }
            }
            Gap(14.dp)
            SmallButton("Walk off: \"No more questions\"", Modifier.fillMaxWidth()) {
                vm.update { Media.skipPress(it) }
                vm.go(Screen.Hub())
            }
            Text("Skipping has no effect on anything.", style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** Every storyline this season, newest first, with any decision waiting. */
@Composable
fun StorylinesScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Storylines", onBack = { vm.go(Screen.Hub()) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            val stories = c.media.storylines.filter { it.season == c.season }.sortedWith(compareByDescending<com.pocketcoach.engine.season.Storyline> { it.active }.thenByDescending { it.id })
            if (stories.isEmpty()) {
                PcCard(Modifier.fillMaxWidth()) {
                    Text("No storylines yet.", style = FoType.body)
                    Text("Breakouts, ${Award.HEISMAN.short} runs, comebacks, homecomings, transfer rumors and Senior Day stories show up as the season unfolds.", style = FoType.small)
                }
            }
            stories.forEach { s ->
                SectionLabel(s.kind.label + if (s.active) "" else " · finished")
                PcCard(Modifier.fillMaxWidth(), highlight = s.choices.isNotEmpty(), onClick = { vm.go(Screen.PlayerDetail(s.playerId, Screen.Storylines)) }) {
                    Text(s.playerName, style = FoType.title)
                    s.chapters.forEach { Text("• $it", style = FoType.small, modifier = Modifier.padding(vertical = 2.dp)) }
                    if (s.choices.isNotEmpty()) {
                        Gap(8.dp)
                        Text("Your call:", style = FoType.bodyStrong.copy(color = Fo.Gold))
                        s.choices.forEachIndexed { i, ch ->
                            SmallButton(ch.label, Modifier.fillMaxWidth().padding(vertical = 3.dp)) { vm.update { Media.choose(it, s.id, i) } }
                            Text(ch.effect, style = FoType.small, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp))
                        }
                    }
                }
            }
        }
    }
}

/** Hub cards: the waiting press conference and live storylines. Kept small so football stays front and center. */
@Composable
fun PressCard(vm: AppViewModel, c: Career) {
    val press = c.media.press ?: return
    val left = press.questions.count { it.answered == null }
    PcCard(Modifier.fillMaxWidth().padding(top = 6.dp), highlight = true, onClick = { vm.go(Screen.Press) }) {
        Text("PRESS CONFERENCE", style = FoType.title)
        Text(press.title, style = FoType.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("$left question${if (left == 1) "" else "s"} waiting · tap to step up to the podium", style = FoType.small.copy(color = Fo.Gold))
    }
}

@Composable
fun StorylinesCard(vm: AppViewModel, c: Career) {
    val live = c.media.storylines.filter { it.active && it.season == c.season }
    if (live.isEmpty()) return
    SectionLabel("Storylines")
    PcCard(Modifier.fillMaxWidth(), highlight = live.any { it.choices.isNotEmpty() }, onClick = { vm.go(Screen.Storylines) }) {
        live.forEach { s ->
            Text(s.headline, style = FoType.bodyStrong)
            Text(s.latest, style = FoType.small, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 4.dp))
            if (s.choices.isNotEmpty()) Text("Decision needed", style = FoType.small.copy(color = Fo.Gold), modifier = Modifier.padding(bottom = 4.dp))
        }
        Text("Tap to follow every story.", style = FoType.small.copy(color = Fo.Muted))
    }
}
