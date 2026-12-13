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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.HubTab
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.PracticePlans
import com.pocketcoach.engine.season.SimAhead
import com.pocketcoach.engine.season.SimTarget
import com.pocketcoach.engine.season.TodoTarget
import com.pocketcoach.engine.season.WeekTodo
import com.pocketcoach.engine.sim.CallSheets
import com.pocketcoach.engine.sim.DefCall
import com.pocketcoach.engine.sim.OffConcept
import com.pocketcoach.engine.sim.PlayArt
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.SheetSituation

/** A row of chips that scrolls sideways. */
@Composable
private fun <T> ChipRow(items: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { (k, label) ->
            val on = k == selected
            Box(
                Modifier.heightIn(min = 40.dp).clip(PanelShape).background(if (on) Fo.Gold else Fo.Card).clickable { onPick(k) }.padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label.uppercase(), style = FoType.label.copy(color = if (on) Fo.NavyDark else Fo.Text2, fontSize = 13.sp), maxLines = 1) }
        }
    }
}

// ---------------------------------------------------------------- call sheet

/**
 * In-game strip: the plays you pinned for this situation, one tap to call. Sits above the full play picker.
 */
@Composable
fun CallSheetStrip(labels: List<Pair<String, String>>, situation: SheetSituation, onCall: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text("CALL SHEET · ${situation.short.uppercase()}", style = PcType.label.copy(color = Pc.Gold, fontSize = 12.sp))
        if (labels.isEmpty()) {
            Text("Nothing pinned for ${situation.short}. Tap 📌 Pin on a play below to add it.", style = PcType.small.copy(fontSize = 12.sp, color = Pc.Muted))
        } else {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                labels.forEach { (id, name) ->
                    Box(
                        Modifier.heightIn(min = 46.dp).clip(CardShape).background(Pc.CardHi).clickable { onCall(id) }.padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(name, style = PcType.bodyStrong.copy(fontSize = 14.sp), maxLines = 1) }
                }
            }
        }
    }
}

/** Edit your call sheet: pick offense/defense and a situation, reorder or remove pinned plays, add from the book. */
@Composable
fun CallSheetScreen(vm: AppViewModel, back: Screen) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    var offense by rememberSaveable { mutableStateOf(c.role != Role.DC) }
    var situation by rememberSaveable { mutableStateOf(SheetSituation.BASE) }
    var concept by remember { mutableStateOf<OffConcept?>(null) }
    var category by remember { mutableStateOf<DefCall?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val sheet = c.callSheet
    val pinned = sheet.list(offense, situation).toList()

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Call sheet", onBack = { vm.go(back) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            Text("Pin your favorite calls for each situation. In games, the sheet shows the box that fits the snap so you can call a play in one tap.", style = FoType.small)
            Gap(8.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("Offense", Modifier.weight(1f), selected = offense) { offense = true }
                SmallButton("Defense", Modifier.weight(1f), selected = !offense) { offense = false }
            }
            ChipRow(SheetSituation.entries.map { it to "${it.short} (${sheet.list(offense, it).size})" }, situation) { situation = it; message = null }
            Text(situation.label, style = FoType.bodyStrong, modifier = Modifier.padding(top = 6.dp))
            SectionLabel("Pinned (${pinned.size} of ${CallSheets.MAX_PER_SITUATION})")
            if (pinned.isEmpty()) Text("Nothing pinned yet. Add plays from the list below.", style = FoType.small.copy(color = Fo.Muted))
            pinned.forEachIndexed { i, id ->
                val name: String
                val sub: String
                if (offense) {
                    val p = Playbook.offOrNull(id); name = p?.name ?: "Missing play"; sub = p?.let { "${it.concept.label} · ${it.formation.short}" } ?: ""
                } else {
                    val p = Playbook.defOrNull(id); name = p?.name ?: "Missing play"; sub = p?.category?.label ?: ""
                }
                PcCard(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(96.dp).height(58.dp).clip(PanelShape)) {
                            if (offense) Playbook.offOrNull(id)?.let { PlayArtCanvas(remember(id) { PlayArt.offense(it, false) }, true, Modifier.fillMaxSize()) }
                            else Playbook.defOrNull(id)?.let { PlayArtCanvas(remember(id) { PlayArt.defense(it) }, false, Modifier.fillMaxSize()) }
                        }
                        HGap(8.dp)
                        Column(Modifier.weight(1f)) {
                            Text("${i + 1}. $name", style = FoType.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(sub, style = FoType.small, maxLines = 1)
                        }
                        MiniChip("▲", false, Modifier.width(40.dp)) { vm.update { CallSheets.move(it.callSheet, offense, situation, id, up = true) } }
                        HGap(4.dp)
                        MiniChip("▼", false, Modifier.width(40.dp)) { vm.update { CallSheets.move(it.callSheet, offense, situation, id, up = false) } }
                        HGap(4.dp)
                        MiniChip("✕", false, Modifier.width(40.dp)) { vm.update { CallSheets.toggle(it.callSheet, offense, situation, id) } }
                    }
                }
            }
            message?.let { Text(it, style = FoType.small.copy(color = Fo.Gold)) }
            Gap(6.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("Staff suggestions", Modifier.weight(1f)) {
                    vm.update { cc ->
                        val staff = CallSheets.staffSheet()
                        for (s in SheetSituation.entries) {
                            val l = cc.callSheet.list(offense, s); l.clear(); l.addAll(staff.list(offense, s))
                        }
                    }
                    message = "Your staff filled every box of the ${if (offense) "offense" else "defense"} sheet. Change anything you like."
                }
                SmallButton("Clear this box", Modifier.weight(1f)) { vm.update { it.callSheet.list(offense, situation).clear() } }
            }

            SectionLabel("Add plays")
            if (offense) {
                ChipRow(listOf<Pair<OffConcept?, String>>(null to "All") + OffConcept.entries.map { it to it.label }, concept) { concept = it }
                val plays = Playbook.offense.filter { concept == null || it.concept == concept }
                plays.forEach { p -> AddRow(p.fullName, "${p.concept.label} · ${p.formation.short}", p.id in pinned) { toggle(vm, true, situation, p.id) { message = it } } }
            } else {
                ChipRow(listOf<Pair<DefCall?, String>>(null to "All") + DefCall.entries.map { it to it.label }, category) { category = it }
                val plays = Playbook.defense.filter { category == null || it.category == category }
                plays.forEach { p -> AddRow(p.name, "${p.category.label} · ${p.rushers.size} rush", p.id in pinned) { toggle(vm, false, situation, p.id) { message = it } } }
            }
        }
        Box(Modifier.padding(14.dp)) { BigButton("Done", Modifier.fillMaxWidth(), gold = true) { vm.go(back) } }
    }
}

private fun toggle(vm: AppViewModel, offense: Boolean, s: SheetSituation, id: String, say: (String?) -> Unit) {
    var ok = true
    vm.update { ok = CallSheets.toggle(it.callSheet, offense, s, id) }
    say(if (ok) null else "That box is full (${CallSheets.MAX_PER_SITUATION} plays). Remove one first.")
}

@Composable
private fun AddRow(name: String, sub: String, pinned: Boolean, onTap: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).heightIn(min = 48.dp).clip(PanelShape).background(if (pinned) Fo.CardHi else Fo.Card)
            .clickable(onClick = onTap).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = FoType.bodyStrong, maxLines = 1)
            Text(sub, style = FoType.small.copy(fontSize = 12.sp), maxLines = 1)
        }
        Text(if (pinned) "PINNED ✓" else "+ PIN", style = FoType.label.copy(color = if (pinned) Fo.Gold else Fo.Text2))
    }
}

/** Plays from the sheet for the live game (offense), as id to name. */
fun sheetOffense(c: Career, s: SheetSituation, nearGoal: Boolean): List<Pair<String, String>> =
    CallSheets.offensePlays(c.callSheet, s, nearGoal).map { it.id to it.fullName }

fun sheetDefense(c: Career, s: SheetSituation, goalLine: Boolean): List<Pair<String, String>> =
    CallSheets.defensePlays(c.callSheet, s, goalLine).map { it.id to it.name }

// ---------------------------------------------------------------- week to-do list

@Composable
fun WeekTodoCard(vm: AppViewModel, c: Career) {
    val items = WeekTodo.items(c)
    if (items.isEmpty()) return
    val needs = items.count { it.needsYou && !it.done }
    PcCard(Modifier.fillMaxWidth().padding(top = 6.dp), highlight = needs > 0) {
        Text(
            when (needs) { 0 -> "NOTHING URGENT THIS WEEK"; 1 -> "1 THING NEEDS YOU THIS WEEK"; else -> "$needs THINGS NEED YOU THIS WEEK" },
            style = FoType.label.copy(color = if (needs > 0) Fo.Gold else Fo.Good),
        )
        Gap(4.dp)
        items.forEach { t ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(PanelShape).clickable { vm.go(todoScreen(t.target)) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (t.done) "✓" else if (t.needsYou) "!" else "○",
                    style = FoType.title.copy(fontSize = 16.sp, color = if (t.done) Fo.Good else if (t.needsYou) Fo.Gold else Fo.Muted),
                    modifier = Modifier.width(24.dp), textAlign = TextAlign.Center,
                )
                HGap(6.dp)
                Text(
                    t.text + if (!t.needsYou && !t.done) " (staff will if you skip)" else "",
                    style = (if (t.needsYou && !t.done) FoType.bodyStrong else FoType.small).copy(fontSize = 14.sp, color = if (t.done) Fo.Muted else if (t.needsYou) Fo.Text else Fo.Text2),
                    modifier = Modifier.weight(1f),
                )
                Text("›", style = FoType.title.copy(color = Fo.Muted))
            }
        }
    }
}

private fun todoScreen(t: TodoTarget): Screen = when (t) {
    TodoTarget.PRACTICE -> Screen.Practice
    TodoTarget.GAME_PLAN -> Screen.GamePlan
    TodoTarget.DEPTH_CHART -> Screen.DepthChart
    TodoTarget.LOCKER_ROOM -> Screen.LockerRoom
    TodoTarget.RECRUITING -> Screen.Hub(HubTab.RECRUIT)
    TodoTarget.CALL_SHEET -> Screen.CallSheet(Screen.Hub())
    TodoTarget.PRESS -> Screen.Press
    TodoTarget.STORYLINES -> Screen.Storylines
    TodoTarget.ATHLETIC_DIRECTOR -> Screen.AthleticDirector
    TodoTarget.INJURY_REPORT -> Screen.InjuryReport()
    TodoTarget.RIVALRY -> Screen.RivalryWeek()
    TodoTarget.OPPONENT_FILM -> Screen.OpponentFilm
}

// ---------------------------------------------------------------- sim ahead

/** Report from the last sim-ahead, shown on top of the week hub until dismissed. */
@Composable
fun SimReportCard(vm: AppViewModel) {
    val r = vm.simReport ?: return
    PcCard(Modifier.fillMaxWidth().padding(bottom = 6.dp), highlight = r.stopReason.isNotBlank()) {
        Text("SIMMED ${r.weeks} WEEK${if (r.weeks == 1) "" else "S"}", style = FoType.label.copy(color = Fo.Gold))
        r.results.forEach { Text(it, style = FoType.bodyStrong.copy(color = if (it.startsWith("W")) Fo.Good else Fo.Bad)) }
        if (r.stopReason.isNotBlank()) { Gap(4.dp); Text("Stopped: ${r.stopReason}", style = FoType.body) }
        Gap(6.dp)
        SmallButton("OK", Modifier.fillMaxWidth()) { vm.simReport = null }
    }
}

/** The three sim-ahead buttons under Play game / Advance week. */
@Composable
fun SimAheadButtons(vm: AppViewModel, c: Career) {
    if (!SimAhead.canSim(c)) return
    SectionLabel("Sim ahead")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(SimTarget.NEXT_WEEK to "Next week", SimTarget.NEXT_DECISION to "Until I'm needed", SimTarget.END_OF_REGULAR_SEASON to "End of season")
            .filter { it.first != SimTarget.END_OF_REGULAR_SEASON || c.phase == com.pocketcoach.engine.season.SeasonPhase.REGULAR }
            .forEach { (t, label) -> SmallButton(label, Modifier.weight(1f)) { vm.simAhead(t) } }
    }
    val stops = listOfNotNull(
        "a starter gets hurt".takeIf { c.settings.simStopInjury },
        "a top recruit is about to commit".takeIf { c.settings.simStopRecruit },
        "a big game is next".takeIf { c.settings.simStopBigGame },
        "a locker room or player story decision".takeIf { c.settings.simStopLocker },
        "a discipline or academic decision".takeIf { c.settings.simStopDiscipline },
    )
    Text(
        "Staff run the week and games are quick-simmed. " +
            (if (stops.isEmpty()) "Nothing will stop it early (change this in Career > Settings)." else "Stops early if ${stops.joinToString(", ")}."),
        style = FoType.small.copy(color = Fo.Muted, fontSize = 12.sp), modifier = Modifier.padding(top = 4.dp),
    )
}

/** Settings rows for what stops sim-ahead. */
@Composable
fun SimStopSettings(vm: AppViewModel, c: Career) {
    Text("Sim ahead stops when…", style = FoType.small.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(top = 6.dp))
    ToggleRow("A starter gets hurt", c.settings.simStopInjury) { on -> vm.update { it.settings.simStopInjury = on } }
    ToggleRow("A top recruit is about to commit", c.settings.simStopRecruit) { on -> vm.update { it.settings.simStopRecruit = on } }
    ToggleRow("A big game is next (rivalry, ranked, postseason)", c.settings.simStopBigGame) { on -> vm.update { it.settings.simStopBigGame = on } }
    ToggleRow("A locker room or player story decision comes up", c.settings.simStopLocker) { on -> vm.update { it.settings.simStopLocker = on } }
    ToggleRow("A discipline or academic decision comes up", c.settings.simStopDiscipline) { on -> vm.update { it.settings.simStopDiscipline = on } }
}

// ---------------------------------------------------------------- practice plans

@Composable
fun PracticePlansSection(vm: AppViewModel, c: Career) {
    var saving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    SectionLabel("Practice plans")
    Text("Tap a plan to load it for this week. Your own plans are saved for next time.", style = FoType.small)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PracticePlans.available(c).forEach { plan ->
            val mine = c.practicePlans.any { it.name == plan.name }
            SmallButton(
                (if (deleting && mine) "✕ " else "") + plan.name,
                selected = PracticePlans.matches(c, plan),
            ) {
                if (deleting) {
                    if (mine) { vm.update { PracticePlans.delete(it, plan.name) }; note = "Deleted \"${plan.name}\"." }
                } else {
                    vm.update { PracticePlans.apply(it, plan) }
                    note = "Loaded \"${plan.name}\"." + if (!com.pocketcoach.engine.season.WeekPlanner.canSetIntensity(c.role)) " As ${c.role.label} only the focus and rest changed." else ""
                }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SmallButton(if (saving) "Cancel" else "Save this week as…", Modifier.weight(1f), selected = saving) { saving = !saving; deleting = false; note = null }
        if (c.practicePlans.isNotEmpty()) SmallButton(if (deleting) "Done deleting" else "Delete a plan", Modifier.weight(1f), selected = deleting) { deleting = !deleting; saving = false; note = null }
    }
    if (saving) {
        Text("Pick a name (saving over one replaces it):", style = FoType.small, modifier = Modifier.padding(top = 6.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PracticePlans.saveNames.forEach { name ->
                SmallButton(name + if (c.practicePlans.any { it.name == name }) " ↺" else "") {
                    var ok = true
                    vm.update { ok = PracticePlans.saveCurrent(it, name) }
                    note = if (ok) "Saved as \"$name\"." else "You already have ${PracticePlans.MAX_SAVED} plans. Delete one or save over it."
                    saving = false
                }
            }
        }
    }
    note?.let { Text(it, style = FoType.small.copy(color = Fo.Gold), modifier = Modifier.padding(top = 4.dp)) }
}
