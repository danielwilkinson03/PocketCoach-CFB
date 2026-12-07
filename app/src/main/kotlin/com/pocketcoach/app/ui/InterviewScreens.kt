package com.pocketcoach.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.season.Interviews
import com.pocketcoach.engine.season.OfferStatus
import com.pocketcoach.engine.season.Pitch

/** A job interview: read the boss, answer four questions, then learn whether the school offers you the job. */
@Composable
fun InterviewScreen(vm: AppViewModel, teamId: String) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val offer = c.offers.firstOrNull { it.teamId == teamId }
    if (offer == null) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader("Interview", onBack = { vm.go(Screen.Carousel) })
            Text("This job is no longer open.", style = FoType.body, modifier = Modifier.padding(14.dp))
        }
        return
    }
    val t = c.info(teamId)
    val style = Interviews.style(c, offer)
    val questions = remember(teamId, c.season) { Interviews.questions(c, offer) }
    // Answers picked so far, as pitch names ("" = not answered), so they survive rotation.
    var picks by rememberSaveable(teamId) { mutableStateOf(List(questions.size) { "" }) }
    val result = offer.interview
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Interview: ${t.school}", onBack = { vm.go(Screen.Carousel) }, subtitle = offer.role.longLabel)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PcCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TeamBadge(t)
                    HGap()
                    Column(Modifier.weight(1f)) {
                        Text("${Interviews.interviewer(offer)}: ${style.label}", style = FoType.bodyStrong.copy(color = Fo.Gold))
                        Text(style.blurb, style = FoType.small)
                    }
                }
                Gap(4.dp)
                Text("Your resume: ${Interviews.outlook(c, offer)}. Your reputation, last season and how you left your job count before you say a word. Answer to what this boss cares about.", style = FoType.small.copy(color = Fo.Muted))
            }
            if (result != null) {
                PcCard(Modifier.fillMaxWidth(), highlight = true) {
                    Text(if (result.hired) "You got the offer" else "Not hired", style = FoType.bodyStrong.copy(color = if (result.hired) Fo.Good else Fo.Bad))
                    Text(result.feedback, style = FoType.small)
                    Gap(4.dp)
                    val answerPts = result.score - Interviews.resume(c, offer)
                    Text("Your answers: ${Interviews.grade(answerPts)} · you ${result.score}, other finalist ${result.rival}", style = FoType.small.copy(color = Fo.Text2))
                    if (result.hired && result.promise != 0) {
                        Text(
                            if (result.promise > 0) "You promised quick results. Take this job and the boss expects them (a warmer seat to start)."
                            else "You asked for patience. Take this job and the boss gives you a little more of it.",
                            style = FoType.small.copy(color = Fo.Muted),
                        )
                    }
                }
            }
            questions.forEachIndexed { qi, q ->
                SectionLabel("${qi + 1}. ${q.text}")
                q.answers.forEach { (pitch, text) ->
                    val chosen = if (result != null) result.answers.getOrNull(qi) == pitch else picks[qi] == pitch.name
                    PcCard(
                        Modifier.fillMaxWidth(),
                        highlight = chosen,
                        onClick = if (result == null) ({ picks = picks.toMutableList().also { it[qi] = pitch.name }; vm.haptics.tick() }) else null,
                    ) {
                        Text("“$text”", style = if (chosen) FoType.bodyStrong else FoType.body)
                        if (result != null && chosen) {
                            val pts = Interviews.points(style, pitch)
                            Text(
                                when {
                                    pts >= Interviews.WANTS -> "Exactly what they wanted to hear."
                                    pts > 0 -> "That went over well."
                                    pts < 0 -> "That one hurt you."
                                    else -> "No strong reaction."
                                },
                                style = FoType.small.copy(color = if (pts > 0) Fo.Good else if (pts < 0) Fo.Bad else Fo.Muted),
                            )
                        }
                    }
                }
            }
        }
        Box(Modifier.padding(14.dp)) {
            if (result == null && offer.status == OfferStatus.INTERVIEW) {
                val ready = picks.none { it.isEmpty() }
                BigButton(if (ready) "Finish the interview" else "Answer all ${questions.size} questions", Modifier.fillMaxWidth(), gold = true, enabled = ready) {
                    vm.update { Interviews.interview(it, offer, picks.map { p -> Pitch.valueOf(p) }) }
                    vm.haptics.tick()
                }
            } else {
                BigButton("Back to the carousel", Modifier.fillMaxWidth(), gold = true) { vm.go(Screen.Carousel) }
            }
        }
    }
}
