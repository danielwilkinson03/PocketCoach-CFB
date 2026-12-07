package com.pocketcoach.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.HubTab
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.RulesCommittee
import com.pocketcoach.engine.season.SeasonPhase

/** Where the rulebook's back arrow goes: the offseason screen during the offseason, else the Career tab. */
fun rulebookBack(c: Career): Screen = if (c.phase == SeasonPhase.OFFSEASON) Screen.Offseason else Screen.Hub(HubTab.CAREER)

/** One line for the offseason and Career tab buttons. */
fun rulebookLine(c: Career): String {
    val p = RulesCommittee.pending(c)
    return when {
        p == null -> "No proposal this year. ${c.rulebook.history.count { it.adopted }} rule changes in your career."
        p.second.vetoed -> "Vetoed: ${p.first.title}"
        else -> "Proposal: ${p.first.title}"
    }
}

/** The rules committee's proposal (with the veto), the rules your games are played by, and every past proposal. */
@Composable
fun RulebookScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    RulebookContent(c, onBack = { vm.go(rulebookBack(c)) }, setVeto = { veto -> vm.update { RulesCommittee.setVeto(it, veto) } })
}

/** The screen itself, without the view model (so it can be rendered in screenshot tests). */
@Composable
fun RulebookContent(c: Career, onBack: () -> Unit, setVeto: (Boolean) -> Unit) {
    val book = c.rulebook
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Rulebook", onBack = onBack, subtitle = "NCAA rules committee")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            SectionLabel("This offseason")
            val pending = RulesCommittee.pending(c)
            if (pending == null) {
                PcCard(Modifier.fillMaxWidth()) {
                    Text("The committee proposed no changes this year.", style = FoType.bodyStrong)
                    Text(
                        "It meets every February. Big changes only pass before even-numbered seasons (rules-book years); in between, only player-safety changes can.",
                        style = FoType.small.copy(color = Fo.Muted),
                    )
                }
            } else {
                val (p, st) = pending
                PcCard(Modifier.fillMaxWidth(), highlight = !st.vetoed) {
                    Text(p.title, style = FoType.title)
                    Text("Takes effect in ${st.season}" + if (p.safety) " · player safety" else "", style = FoType.small.copy(color = Fo.Muted))
                    Gap(6.dp)
                    Text(p.summary, style = FoType.body)
                    Gap(6.dp)
                    Text("Why: ${p.why}", style = FoType.small)
                    Gap(10.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SmallButton("Let it pass", Modifier.weight(1f), selected = !st.vetoed) { setVeto(false) }
                        SmallButton("Veto it", Modifier.weight(1f), selected = st.vetoed) { setVeto(true) }
                    }
                    Gap(6.dp)
                    Text(
                        if (st.vetoed) "Vetoed: the old rule stays. You can change your mind until the season starts."
                        else "Unless you veto it, this becomes the rule for every game when the ${st.season} season starts.",
                        style = FoType.small.copy(color = if (st.vetoed) Fo.Bad else Fo.Muted),
                    )
                }
            }
            SectionLabel("The rules you play by")
            PcCard(Modifier.fillMaxWidth()) {
                book.rules.summary().forEachIndexed { i, (k, value) ->
                    if (i > 0) Gap(6.dp)
                    Text(k, style = FoType.bodyStrong)
                    Text(value, style = FoType.small)
                }
            }
            if (book.history.isNotEmpty()) {
                SectionLabel("Past proposals")
                PcCard(Modifier.fillMaxWidth()) {
                    book.history.asReversed().forEach { h ->
                        Text("${h.season}: ${h.title}", style = FoType.bodyStrong)
                        Text(if (h.adopted) "Adopted" else "Vetoed by you", style = FoType.small.copy(color = if (h.adopted) Fo.Good else Fo.Muted))
                        Gap(4.dp)
                    }
                }
            }
            Gap()
            Text("Exhibitions, scenarios and Historic Moments always use the real 2026 rules.", style = FoType.small.copy(color = Fo.Muted))
        }
    }
}
