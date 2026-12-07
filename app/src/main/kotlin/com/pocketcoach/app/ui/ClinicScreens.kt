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
import androidx.compose.foundation.layout.width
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
import com.pocketcoach.engine.clinic.ClinicChapter
import com.pocketcoach.engine.clinic.ClinicDot
import com.pocketcoach.engine.clinic.ClinicDrills
import com.pocketcoach.engine.clinic.ClinicField
import com.pocketcoach.engine.clinic.ClinicLessons
import com.pocketcoach.engine.clinic.ClinicMatchups
import com.pocketcoach.engine.clinic.ClinicVisual
import com.pocketcoach.engine.clinic.DrillKind
import com.pocketcoach.engine.clinic.DrillRep
import com.pocketcoach.engine.sim.Matchups
import com.pocketcoach.engine.sim.OffConcept
import com.pocketcoach.engine.sim.PlayArt
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.Pt
import kotlin.random.Random

// ---------------------------------------------------------------- home

/** The clinic's front page: lessons by chapter, progress and the film-room drills. */
@Composable
fun ClinicHomeScreen(vm: AppViewModel, back: Screen) {
    val prog = vm.clinic
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Coach's clinic", onBack = { vm.go(back) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            Gap(8.dp)
            PcCard(Modifier.fillMaxWidth()) {
                Text("LEARN THE GAME", style = FoType.label.copy(color = Fo.Gold))
                Text("Short lessons on every system, then film-room reps to sharpen your pre-snap reads.", style = FoType.body)
                Gap(8.dp)
                Text("${prog.doneCount} of ${prog.total} lessons finished", style = FoType.small)
                Meter(prog.doneCount * 100 / prog.total.coerceAtLeast(1))
                prog.nextLesson?.let { l ->
                    Gap(10.dp)
                    BigButton(if (prog.doneCount == 0) "Start the clinic" else "Continue", Modifier.fillMaxWidth(), gold = true, sub = l.title) {
                        vm.go(Screen.ClinicLesson(l.id, Screen.Clinic(back)))
                    }
                }
            }
            Gap(6.dp)
            SmallButton(if (vm.guide.active) "First-week tour is on" else "Replay the first-week tour", Modifier.fillMaxWidth(), selected = vm.guide.active) {
                vm.guide.restart()
            }
            Text("Short tips on the week screen, practice, depth chart and your first drive. They show as you reach each screen.", style = FoType.small, modifier = Modifier.padding(top = 4.dp))
            SectionLabel("Film room")
            DrillKind.entries.forEach { k ->
                PcCard(Modifier.fillMaxWidth().padding(bottom = 6.dp), onClick = { vm.go(Screen.ClinicDrill(k, Screen.Clinic(back))) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(k.title, style = FoType.bodyStrong)
                            Text(k.blurb, style = FoType.small)
                        }
                        val best = prog.bestStreaks[k] ?: 0
                        if (best > 0) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("$best", style = FoType.title.copy(color = Fo.Gold))
                            Text("BEST", style = FoType.label.copy(fontSize = 10.sp))
                        }
                    }
                }
            }
            ClinicChapter.entries.forEach { ch ->
                val lessons = ClinicLessons.all.filter { it.chapter == ch }
                if (lessons.isEmpty()) return@forEach
                SectionLabel(ch.label)
                lessons.forEach { l ->
                    val done = l.id in prog.done
                    PcCard(Modifier.fillMaxWidth().padding(bottom = 6.dp), onClick = { vm.go(Screen.ClinicLesson(l.id, Screen.Clinic(back))) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(28.dp).clip(CircleShape).background(if (done) Fo.Good else Fo.CardHi),
                                contentAlignment = Alignment.Center,
                            ) { Text(if (done) "✓" else "${ClinicLessons.all.indexOf(l) + 1}", style = FoType.small.copy(color = if (done) Fo.NavyDark else Fo.Text, fontWeight = FontWeight.Bold)) }
                            HGap()
                            Column(Modifier.weight(1f)) {
                                Text(l.title, style = FoType.bodyStrong)
                                Text(l.summary, style = FoType.small)
                            }
                            if (l.forRole.isNotBlank()) Text(l.forRole, style = FoType.label.copy(fontSize = 11.sp, color = Fo.Muted))
                            if (!done && prog.doneCount > 0) Text(" NEW", style = FoType.label.copy(fontSize = 11.sp, color = Fo.Gold))
                        }
                    }
                }
            }
            Gap(20.dp)
        }
    }
}

/** Small card that points new coaches at the clinic (Week screen, until closed or a lesson is done). */
@Composable
fun ClinicTipCard(vm: AppViewModel, from: Screen) {
    val prog = vm.clinic
    if (prog.tipDismissed || prog.doneCount > 0) return
    PcCard(Modifier.fillMaxWidth().padding(top = 10.dp), highlight = true, onClick = { vm.go(Screen.Clinic(from)) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("NEW HERE? TAKE THE COACH'S CLINIC", style = FoType.label.copy(color = Fo.Gold))
                Text("Five-minute lessons on reading defenses, calling plays and running your week.", style = FoType.small)
            }
            Text("✕", style = FoType.title.copy(color = Fo.Muted), modifier = Modifier.clickable { prog.dismissTip() }.padding(12.dp))
        }
    }
}

// ---------------------------------------------------------------- lesson

@Composable
fun ClinicLessonScreen(vm: AppViewModel, id: String, back: Screen) {
    val lesson = ClinicLessons.byId(id) ?: run { vm.go(back); return }
    // Steps: every page, then every quiz question, then the wrap-up.
    val steps = lesson.pages.size + lesson.quiz.size + 1
    var step by rememberSaveable(id) { mutableIntStateOf(0) }
    var picked by rememberSaveable(id, step) { mutableIntStateOf(-1) }
    var right by rememberSaveable(id) { mutableIntStateOf(0) }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(lesson.title, onBack = { vm.go(back) })
        // Progress dots
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(steps) { i ->
                Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(if (i <= step) Fo.Gold else Fo.Card))
            }
        }
        // A new scroll position for every page, so each one starts at the top.
        val pageScroll = androidx.compose.runtime.remember(id, step) { androidx.compose.foundation.ScrollState(0) }
        Column(Modifier.weight(1f).verticalScroll(pageScroll).padding(horizontal = 14.dp)) {
            when {
                step < lesson.pages.size -> {
                    val page = lesson.pages[step]
                    Text(page.heading.uppercase(), style = FoType.headline.copy(fontSize = 24.sp))
                    Gap(8.dp)
                    ClinicVisualView(page.visual)
                    page.body.forEach { Text(it, style = FoType.body, modifier = Modifier.padding(vertical = 5.dp)) }
                }
                step < lesson.pages.size + lesson.quiz.size -> {
                    val qi = step - lesson.pages.size
                    val q = lesson.quiz[qi]
                    Text("QUICK CHECK ${qi + 1} OF ${lesson.quiz.size}", style = FoType.label.copy(color = Fo.Gold))
                    Gap(4.dp)
                    Text(q.prompt, style = FoType.title)
                    Gap(8.dp)
                    ClinicVisualView(q.visual)
                    q.options.forEachIndexed { i, opt ->
                        AnswerButton(opt, state = answerState(i, picked, q.correct)) {
                            if (picked < 0) {
                                picked = i
                                if (i == q.correct) { right++; vm.haptics.tick() } else vm.haptics.hit(0.4f)
                            }
                        }
                    }
                    if (picked >= 0) {
                        Gap(6.dp)
                        Text(if (picked == q.correct) "Right." else "Not quite.", style = FoType.bodyStrong.copy(color = if (picked == q.correct) Fo.Good else Fo.Bad))
                        Text(q.explain, style = FoType.body)
                    }
                }
                else -> {
                    Gap(20.dp)
                    Text("LESSON COMPLETE", style = FoType.headline.copy(color = Fo.Gold))
                    if (lesson.quiz.isNotEmpty()) Text("$right of ${lesson.quiz.size} quick checks right.", style = FoType.body)
                    Gap(10.dp)
                    val next = ClinicLessons.next(id)
                    if (next != null) Text("Up next: ${next.title}. ${next.summary}", style = FoType.small)
                    else Text("That's the whole clinic. Keep your reads sharp in the film room.", style = FoType.small)
                }
            }
            Gap(16.dp)
        }
        // Thumb-zone buttons
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val inQuiz = step >= lesson.pages.size && step < steps - 1
            if (step in 1 until steps - 1 && !inQuiz) SmallButton("‹ Back", Modifier.width(96.dp)) { step-- }
            when {
                step == steps - 1 -> {
                    val next = ClinicLessons.next(id)
                    if (next != null) {
                        SmallButton("Clinic home", Modifier.weight(1f)) { vm.go(back) }
                        BigButton("Next lesson", Modifier.weight(1.4f), gold = true) { vm.go(Screen.ClinicLesson(next.id, back)) }
                    } else BigButton("Back to the clinic", Modifier.weight(1f), gold = true) { vm.go(back) }
                }
                else -> BigButton("Next", Modifier.weight(1f), gold = true, enabled = !inQuiz || picked >= 0) {
                    step++
                    if (step == steps - 1) vm.clinic.complete(id)
                }
            }
        }
    }
}

private enum class AnswerState { OPEN, RIGHT, WRONG, DIM }

private fun answerState(i: Int, picked: Int, correct: Int) = when {
    picked < 0 -> AnswerState.OPEN
    i == correct -> AnswerState.RIGHT
    i == picked -> AnswerState.WRONG
    else -> AnswerState.DIM
}

@Composable
private fun AnswerButton(text: String, state: AnswerState, onClick: () -> Unit) {
    val bg = when (state) {
        AnswerState.RIGHT -> Fo.Good
        AnswerState.WRONG -> Fo.Bad
        else -> Fo.CardHi
    }
    val fg = when (state) {
        AnswerState.RIGHT, AnswerState.WRONG -> Fo.NavyDark
        AnswerState.DIM -> Fo.Muted
        AnswerState.OPEN -> Fo.Text
    }
    Box(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).heightIn(min = 52.dp).clip(PanelShape).background(bg)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) { Text(text, style = FoType.bodyStrong.copy(color = fg)) }
}

// ---------------------------------------------------------------- visuals

@Composable
fun ClinicVisualView(v: ClinicVisual) {
    when (v) {
        ClinicVisual.None -> {}
        is ClinicVisual.Field -> {
            val dots = remember(v) { ClinicField.picture(v) }
            ClinicFieldPicture(dots, Modifier.fillMaxWidth().height(230.dp))
            Gap(6.dp)
        }
        is ClinicVisual.OffArt -> {
            val lines = remember(v) { PlayArt.offense(Playbook.off(v.playId), v.flipped) }
            val ghost = remember { PlayArt.defense(Playbook.def("c3_sky")) }
            Text(Playbook.off(v.playId).name.uppercase() + if (v.flipped) " (FLIPPED)" else "", style = FoType.label)
            PlayArtCanvas(lines, true, Modifier.fillMaxWidth().height(170.dp).clip(PanelShape), ghost)
            ArtLegend(true)
            Gap(6.dp)
        }
        is ClinicVisual.DefArt -> {
            val lines = remember(v) { PlayArt.defense(Playbook.def(v.defId)) }
            val ghost = remember { PlayArt.offense(Playbook.off("inside_zone"), false) }
            Text(Playbook.def(v.defId).name.uppercase(), style = FoType.label)
            PlayArtCanvas(lines, false, Modifier.fillMaxWidth().height(170.dp).clip(PanelShape), ghost)
            ArtLegend(false)
            Gap(6.dp)
        }
        ClinicVisual.MatchupChart -> { MatchupChart(); Gap(6.dp) }
        is ClinicVisual.Table -> {
            PcCard(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                v.rows.forEach { (k, value) ->
                    Row(Modifier.padding(vertical = 3.dp)) {
                        Text(k, style = FoType.bodyStrong.copy(fontSize = 14.sp), modifier = Modifier.width(120.dp))
                        Text(value, style = FoType.small, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** The pre-snap field, drawn exactly like the game screen does. */
@Composable
private fun ClinicFieldPicture(dots: List<ClinicDot>, modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(10.dp))) {
        FieldView(
            dots.map { Dot(it.label, it.offense, it.at) }, Pt(0f, -0.7f), 35, 10f,
            teamColor(ClinicField.offenseInfo.primaryColor), teamColor(ClinicField.defenseInfo.primaryColor), ClinicField.defenseInfo, false,
        )
    }
}

/** Offense concepts (rows) against defensive calls (columns), graded from the game's real matchup table. */
@Composable
fun MatchupChart() {
    val calls = ClinicMatchups.calls
    val short = mapOf(
        com.pocketcoach.engine.sim.DefCall.BASE_ZONE to "Zone", com.pocketcoach.engine.sim.DefCall.TWO_DEEP to "2-Deep",
        com.pocketcoach.engine.sim.DefCall.MAN_PRESS to "Man", com.pocketcoach.engine.sim.DefCall.BLITZ to "Blitz",
        com.pocketcoach.engine.sim.DefCall.RUN_STUFF to "Stuff", com.pocketcoach.engine.sim.DefCall.PREVENT to "Prev",
    )
    Column(Modifier.fillMaxWidth().clip(PanelShape).background(Fo.Card).padding(6.dp)) {
        Row {
            Box(Modifier.width(92.dp))
            calls.forEach { Text(short.getValue(it).uppercase(), style = FoType.label.copy(fontSize = 10.sp), textAlign = TextAlign.Center, modifier = Modifier.weight(1f)) }
        }
        OffConcept.entries.filter { it != OffConcept.TRICK }.forEach { o ->
            Row(Modifier.padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(o.label, style = FoType.small.copy(fontSize = 11.sp), maxLines = 1, modifier = Modifier.width(92.dp))
                calls.forEach { d ->
                    val e = Matchups.edge(o, d)
                    val col = when {
                        e >= 1.5 -> Fo.Good
                        e >= 0.5 -> Fo.Good.copy(alpha = 0.55f)
                        e > -0.5 -> Fo.CardHi
                        e > -1.5 -> Fo.Bad.copy(alpha = 0.55f)
                        else -> Fo.Bad
                    }
                    Box(Modifier.weight(1f).padding(1.dp).height(24.dp).clip(RoundedCornerShape(3.dp)).background(col), contentAlignment = Alignment.Center) {
                        Text(ClinicMatchups.grade(e), style = FoType.small.copy(fontSize = 9.sp, color = if (col == Fo.CardHi) Fo.Text2 else Fo.NavyDark, fontWeight = FontWeight.SemiBold), maxLines = 1)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- film room

@Composable
fun ClinicDrillScreen(vm: AppViewModel, kind: DrillKind, back: Screen) {
    val rng = remember(kind) { Random(System.nanoTime()) }
    var rep by remember(kind) { mutableStateOf<DrillRep>(ClinicDrills.next(kind, rng)) }
    var picked by remember(kind) { mutableIntStateOf(-1) }
    var showRead by remember(kind) { mutableStateOf(false) }
    var streak by remember(kind) { mutableIntStateOf(0) }
    var reps by remember(kind) { mutableIntStateOf(0) }
    var right by remember(kind) { mutableIntStateOf(0) }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(kind.title, onBack = { vm.go(back) }) {
            Text("STREAK $streak", style = FoType.label.copy(color = Fo.Gold), modifier = Modifier.padding(end = 8.dp))
        }
        ClinicFieldPicture(rep.dots, Modifier.fillMaxWidth().weight(1f).padding(horizontal = 8.dp, vertical = 6.dp))
        Column(Modifier.fillMaxWidth().heightIn(min = 240.dp).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp)) {
            Text(rep.prompt, style = FoType.title.copy(fontSize = 18.sp))
            if (showRead || picked >= 0) Text(rep.coachRead, style = FoType.small.copy(color = Fo.Text2), modifier = Modifier.padding(vertical = 2.dp))
            else Text("Show pre-snap read", style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.clickable { showRead = true }.padding(vertical = 6.dp))
            if (picked < 0) {
                rep.options.chunked(2).forEachIndexed { row, pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                        pair.forEachIndexed { j, opt ->
                            val i = row * 2 + j
                            Box(
                                Modifier.weight(1f).height(52.dp).clip(PanelShape).background(Fo.CardHi).clickable {
                                    picked = i
                                    reps++
                                    if (i == rep.correct) {
                                        right++; streak++
                                        vm.clinic.recordStreak(kind, streak)
                                        vm.haptics.tick()
                                    } else { streak = 0; vm.haptics.hit(0.4f) }
                                },
                                contentAlignment = Alignment.Center,
                            ) { Text(opt, style = FoType.bodyStrong.copy(fontSize = 14.sp), textAlign = TextAlign.Center) }
                        }
                        if (pair.size == 1) Box(Modifier.weight(1f))
                    }
                }
            } else {
                val good = picked == rep.correct
                Text(
                    if (good) "RIGHT" else "FOOLED: you said ${rep.options[picked].lowercase()}",
                    style = FoType.title.copy(color = if (good) Fo.Good else Fo.Bad, fontSize = 18.sp),
                    modifier = Modifier.padding(top = 6.dp),
                )
                rep.reveal.forEach { Text(it, style = FoType.body.copy(fontSize = 14.sp), modifier = Modifier.padding(vertical = 2.dp)) }
                Gap(6.dp)
                BigButton("Next snap", Modifier.fillMaxWidth(), gold = true, sub = "$right of $reps right this session") {
                    rep = ClinicDrills.next(kind, rng)
                    picked = -1
                    showRead = false
                }
            }
            Gap(8.dp)
        }
    }
}

