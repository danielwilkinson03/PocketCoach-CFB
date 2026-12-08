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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.BowlPlan
import com.pocketcoach.engine.season.BowlSeason
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.OptOutPitch
import com.pocketcoach.engine.season.OptOutStatus
import com.pocketcoach.engine.season.Recruiting

/** Week tab row for bowl week: opt-outs, bowl practices and the trip, when your first postseason game is this week. */
@Composable
fun BowlPrepPanel(c: Career, act: HubActions) {
    val st = BowlSeason.state(c) ?: return
    if (!BowlSeason.inBowlWeek(c)) return
    val open = st.cases.count { it.status == OptOutStatus.CONSIDERING }
    val out = st.cases.count { it.status == OptOutStatus.OPTED_OUT }
    val needs = open > 0 || st.plan == null
    Panel("Bowl prep · ${st.gameLabel}", highlight = needs, trailing = "Open", onTrailing = { act.go(Screen.BowlPrep) }) {
        PanelRow(
            "NFL opt-outs",
            when {
                st.cases.isEmpty() -> "Nobody is thinking about sitting out"
                open > 0 -> "$open deciding" + if (out > 0) ", $out sitting out" else ""
                else -> if (out > 0) "$out sitting out" else "Everyone is playing"
            },
            status = if (open > 0) "Needs you" else "Done", statusColor = if (open > 0) Fo.Gold else Fo.Good, first = true,
        ) { act.go(Screen.BowlPrep) }
        PanelRow(
            "Bowl practices", st.plan?.label ?: "Pick how to use the extra practices",
            status = if (st.plan == null) "Open" else "Done", statusColor = if (st.plan == null) Fo.Text2 else Fo.Good,
        ) { act.go(Screen.BowlPrep) }
    }
}

@Composable
fun BowlPrepScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Bowl prep", onBack = { vm.go(Screen.Hub()) }, subtitle = BowlSeason.state(c)?.gameLabel)
        BowlPrepContent(c, HubActions(go = vm::go, update = vm::update, advanceWeek = {}, tick = { vm.haptics.tick() }, vm = vm), Modifier.weight(1f))
    }
}

/** The bowl prep page body (also drawn by screenshot tests). */
@Composable
fun BowlPrepContent(c: Career, act: HubActions, modifier: Modifier = Modifier) {
    val st = BowlSeason.state(c) ?: return
    val started = c.liveGame != null
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // ---- opt-outs ----
        SectionLabel("NFL opt-outs")
        Text(
            if (st.playoff) "Almost nobody sits out the playoff, but a few of your draft prospects are thinking about it."
            else "Players with NFL grades are deciding whether to play. You get one pitch each. Anyone you don't talk to decides at kickoff.",
            style = FoType.small,
        )
        if (st.cases.isEmpty()) PcCard(Modifier.fillMaxWidth()) { Text("Nobody on your team is thinking about sitting out.", style = FoType.body) }
        st.cases.forEach { case ->
            PcCard(Modifier.fillMaxWidth(), highlight = case.status == OptOutStatus.CONSIDERING && !st.decided) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${case.position.label} ${case.name}", style = FoType.bodyStrong)
                        Text("${case.year.label} · ${BowlSeason.roundWords(case.round)}", style = FoType.small)
                    }
                    val (txt, col) = when (case.status) {
                        OptOutStatus.CONSIDERING -> BowlSeason.leanText(case) to Fo.Gold
                        OptOutStatus.OPTED_OUT -> "Sitting out" to Fo.Bad
                        OptOutStatus.PLAYING -> "Playing" to Fo.Good
                    }
                    Text(txt, style = FoType.small.copy(color = col))
                }
                if (case.note.isNotEmpty()) Text(case.note, style = FoType.small)
                if (case.status == OptOutStatus.CONSIDERING && !started) {
                    Gap(6.dp)
                    val pitches = if (c.role == Role.HC) OptOutPitch.entries else listOf(OptOutPitch.TEAM)
                    pitches.forEach { pitch ->
                        val problem = BowlSeason.pitchProblem(c, case, pitch)
                        val odds = BowlSeason.chanceWords(BowlSeason.pitchChance(c, case, pitch))
                        val cost = if (pitch == OptOutPitch.INSURANCE) " (${Recruiting.money(BowlSeason.insuranceCostK(case))})" else ""
                        SmallButton("${pitch.label}$cost · $odds", Modifier.fillMaxWidth().padding(vertical = 3.dp), enabled = problem == null) {
                            act.tick()
                            act.update { cc -> BowlSeason.state(cc)?.cases?.firstOrNull { it.playerId == case.playerId }?.let { BowlSeason.pitch(cc, it, pitch) } }
                        }
                        Text(problem ?: pitch.blurb, style = FoType.small, modifier = Modifier.padding(start = 6.dp, bottom = 2.dp))
                    }
                }
            }
        }

        // ---- the opponent ----
        val game = c.userGameThisWeek()
        if (game != null) {
            val oppId = game.opponentOf(c.userTeamId)
            SectionLabel("${c.info(oppId).school} opt-outs")
            val notes = st.cpuNotes[oppId].orEmpty()
            PcCard(Modifier.fillMaxWidth()) {
                if (notes.isEmpty()) Text("Their whole team is playing.", style = FoType.body)
                notes.forEach { Text("• $it", style = FoType.body, modifier = Modifier.padding(vertical = 2.dp)) }
            }
        }

        // ---- bowl practices ----
        SectionLabel("Bowl practices")
        if (st.practiceNotes.isNotEmpty()) {
            PcCard(Modifier.fillMaxWidth()) { st.practiceNotes.forEach { Text(it, style = FoType.body) } }
        } else {
            Text("Postseason teams get extra December practices. Choose how to use them. They run when you kick off.", style = FoType.small)
            BowlPlan.entries.forEach { plan ->
                PcCard(Modifier.fillMaxWidth(), highlight = st.plan == plan, onClick = if (started) null else ({
                    act.tick()
                    act.update { BowlSeason.choosePlan(it, plan) }
                })) {
                    Text(plan.label, style = FoType.bodyStrong)
                    Text(plan.blurb, style = FoType.small)
                }
            }
        }

        // ---- the trip ----
        if (c.event?.bowlTrip == true) {
            SectionLabel("The bowl trip")
            PcCard(Modifier.fillMaxWidth(), highlight = true, onClick = { act.go(Screen.LockerRoom) }) {
                Text(c.event!!.title, style = FoType.bodyStrong)
                Text("Decide in the locker room.", style = FoType.small)
            }
        }
        if (st.suspended.isNotEmpty()) {
            SectionLabel("Sent home")
            st.suspended.mapNotNull { id -> c.roster.firstOrNull { it.id == id } }.forEach { Text("${it.position.label} ${it.name} misses the game.", style = FoType.body) }
        }
    }
}
