package com.pocketcoach.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.engine.model.Side
import com.pocketcoach.engine.sim.DefPackage
import com.pocketcoach.engine.sim.DefPlay
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.HardCountThen
import com.pocketcoach.engine.sim.KickoffChoice
import com.pocketcoach.engine.sim.ReturnCall
import com.pocketcoach.engine.sim.OffPlay
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.Personnel
import com.pocketcoach.engine.sim.Rotation
import com.pocketcoach.engine.sim.Sideline
import com.pocketcoach.engine.sim.Tempo
import com.pocketcoach.engine.sim.TeamSide
import kotlin.math.roundToInt

/*
 * The call panel under the field, built to fit a Pixel 9 Pro at its default settings without scrolling
 * (Daniel, Dec 9 2026: "I don't want to scroll to call the play").
 *
 * Layout, top to bottom: one line of staff advice, one row of tool buttons (clock & snap, hard count, energy, read),
 * the play picker, and the CALL button pinned last. Everything that used to sit in its own row (clock menu, ball
 * carrier, tempo, silent count, backups) lives in the clock tray, which opens in place of the play cards.
 * The play cards share whatever height is left and shrink to fit it.
 */

/**
 * Test hook: told how far each fitted part of the call panel would have to scroll (0 = everything fits).
 * The screenshot tests use it to prove nothing needs scrolling at the Pixel 9 Pro's default settings.
 */
internal val LocalFitReport = compositionLocalOf<((String, Int) -> Unit)?> { null }

/**
 * True when the call panel lays out to fit the screen (the play cards share the height left). False with very big
 * text on a short screen, where nothing useful would fit: then the whole panel scrolls, as it used to.
 */
internal val LocalPanelFits = compositionLocalOf { false }

/**
 * A part of the call panel that takes the height left over (never more than it needs). If even that isn't enough
 * (only at the largest display settings) it scrolls on its own, so the rows pinned below it stay on screen.
 * Without [fit] it is a plain column (used where the picker sits inside a scrolling page).
 */
@Composable
internal fun ColumnScope.FitBody(tag: String, fit: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    if (!fit || !LocalPanelFits.current) {
        Column(Modifier.fillMaxWidth(), content = content)
        return
    }
    val scroll = rememberScrollState()
    val report = LocalFitReport.current
    Column(
        Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(scroll)
            .then(if (report != null) Modifier.onGloballyPositioned { report(tag, scroll.maxValue) } else Modifier),
        content = content,
    )
}

/**
 * The capped call panel below the field. Its children may use [FitBody] or `Modifier.weight(1f, fill = false)` to
 * take the height left. With [LocalFitReport] set it also reports if the rows don't fit at all ("panel").
 */
@Composable
internal fun CallPanelColumn(maxHeight: Dp, content: @Composable ColumnScope.() -> Unit) {
    val report = LocalFitReport.current
    // About 330 dp of rows (advice, tools, read, header, CALL) at normal text, plus room for two rows of play cards.
    val fits = maxHeight >= 330.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale + 110.dp
    report?.invoke("panel fit mode", if (fits) 0 else 1)
    CompositionLocalProvider(LocalPanelFits provides fits) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = 160.dp, max = maxHeight).background(Pc.Navy)
                .then(if (fits) Modifier else Modifier.verticalScroll(rememberScrollState()))
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            content()
            // A probe after the last row: if it lands below the panel's bottom edge, something was cut off.
            if (report != null && fits) {
                Spacer(
                    Modifier.height(0.dp).onGloballyPositioned { c ->
                        val panelHeight = c.parentLayoutCoordinates?.size?.height ?: return@onGloballyPositioned
                        report("panel", (c.positionInParent().y - panelHeight).roundToInt().coerceAtLeast(0))
                    },
                )
            }
        }
    }
}

/** One staff line, cut to one row; tap it to read the rest. */
@Composable
internal fun AdviceLineShort(who: String, text: String) {
    var open by remember(text) { mutableStateOf(false) }
    Text(
        "$who: \"$text\"", style = PcType.small.copy(color = Pc.Gold, fontSize = 12.sp), maxLines = if (open) 4 else 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 2.dp),
    )
}

/** A tool button in the row above the plays: a short label over its current setting. Gold when it's on or open. */
@Composable
internal fun RowScope.ToolChip(top: String, bottom: String, on: Boolean = false, bottomColor: Color? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f).fillMaxHeight().heightIn(min = 46.dp).clip(CardShape).background(if (on) Pc.Gold else Pc.Card)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(top, style = PcType.label.copy(fontSize = 11.sp, color = if (on) Pc.NavyDark else Pc.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            bottom, style = PcType.small.copy(fontSize = 11.sp, color = bottomColor ?: if (on) Pc.NavyDark else Pc.Text2, fontWeight = FontWeight.SemiBold),
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ToolRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

/** Energy tool: the most tired position group of your unit, colored like the energy bars. Tap for the rotation. */
@Composable
private fun RowScope.EnergyTool(sim: GameSim, offense: Boolean, onOpen: () -> Unit) {
    val us = sim.team(sim.userSide)
    val low = Rotation.groups.filter { (it.side == Side.OFFENSE) == offense }.map { it to us.groupEnergy(it) }.minByOrNull { it.second }
    val text = if (low == null || low.second >= 90) "All fresh" else "${low.first.label} ${low.second}%"
    ToolChip("ENERGY", text, bottomColor = low?.let { gameEnergyColor(it.second) }, enabled = sim.userDepthSides.isNotEmpty(), onClick = onOpen)
}

/** What the clock tray's buttons do (the game screen wires them to the game). */
internal class ClockActions(
    val onKneel: () -> Unit = {},
    val onSpike: () -> Unit = {},
    val onFakeSpike: () -> Unit = {},
    val onTimeout: () -> Unit = {},
    /** A coordinator asks the computer head coach for a timeout. */
    val onAskTimeout: () -> Unit = {},
    val onTimeoutAtThree: () -> Unit = {},
    val onBleed: () -> Unit = {},
    val onDelay: () -> Unit = {},
    val onHardCount: (HardCountThen) -> Unit = {},
)

/**
 * The offense call panel: advice, tool row, optional read and early field goal, your call sheet, then the picker with
 * CALL pinned at the bottom. The clock tray takes the picker's place while it's open.
 */
@Composable
internal fun ColumnScope.OffenseCallPanel(
    sim: GameSim,
    p: Pending.OffenseCall,
    isHc: Boolean,
    tempo: Tempo,
    onTempo: (Tempo) -> Unit,
    sideline: Sideline,
    onSideline: (Sideline) -> Unit,
    showRead: Boolean,
    onShowRead: (Boolean) -> Unit,
    clock: ClockActions,
    onHardCountToggle: () -> Unit,
    onSilentCount: () -> Unit,
    onBackups: () -> Unit,
    onRotation: () -> Unit,
    onEarlyFieldGoal: () -> Unit,
    sheet: List<Pair<String, String>>?,
    onSheetCall: (String) -> Unit,
    custom: List<OffPlay>,
    isPinned: (String) -> Boolean,
    onPin: ((String) -> Unit)?,
    byPersonnel: Boolean,
    onByPersonnel: (Boolean) -> Unit,
    startConcept: String? = null,
    trayStartsOpen: Boolean = false,
    onCall: (OffPlay, Boolean, Tempo) -> Unit,
) {
    var tray by remember { mutableStateOf(trayStartsOpen) }
    val road = sim.userSide == TeamSide.AWAY && !sim.setup.neutralSite
    p.advice?.let { AdviceLineShort(if (isHc) "OC" else "HC", it) }
    ToolRow {
        val victory = sim.kneelEndsIt && sim.score(sim.possession) > sim.score(sim.possession.other())
        val clockSub = when {
            victory -> "🏁 Kneel"
            sim.blowoutSubsOffered() && sim.userRestingSides().isNotEmpty() -> "${tempo.label} · subs"
            road && sim.silentCount -> "${tempo.label} · silent"
            else -> tempo.label
        }
        ToolChip(if (tray) "✕ CLOSE" else "CLOCK", clockSub, on = tray) { tray = !tray }
        ToolChip("HARD COUNT", if (sim.hardCountNext) "ON this snap" else "Off", on = sim.hardCountNext, onClick = onHardCountToggle)
        EnergyTool(sim, offense = true, onOpen = onRotation)
        ToolChip("READ", if (showRead) "Showing" else "Hidden", on = false) { onShowRead(!showRead) }
    }
    if (showRead) {
        Text(p.look.describe().joinToString(" · "), style = PcType.small.copy(fontSize = 12.sp), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 1.dp))
    }
    if (tray) {
        FitBody("clock tray") {
            ClockTray(sim, isHc, tempo, onTempo, sideline, onSideline, clock, road, p.noise, onSilentCount, onBackups) { tray = false }
        }
        return
    }
    // Head coach calling his own offense: kick on 1st-3rd down at the end of a half or in overtime.
    if (sim.earlyFieldGoalOffered()) {
        MiniChip(
            "🥅 Kick field goal now · ${sim.fgDistance()} yds · about ${(sim.fgProbability() * 100).toInt()}%",
            false, Modifier.fillMaxWidth().padding(vertical = 2.dp),
        ) { onEarlyFieldGoal() }
    }
    if (!sheet.isNullOrEmpty()) SheetRow(sheet, onSheetCall)
    // The picker lays out its own rows in a Column; the crowd shake only moves it sideways.
    val fits = LocalPanelFits.current
    OffensePicker(
        modifier = (if (fits) Modifier.weight(1f, fill = false) else Modifier).crowdShake(p.noise),
        nearGoal = sim.ballOn >= 85,
        custom = custom,
        isPinned = isPinned,
        onPin = onPin,
        tempo = tempo,
        onTempo = onTempo,
        startConcept = startConcept,
        byPersonnel = byPersonnel,
        onByPersonnel = onByPersonnel,
        answer = { pers: Personnel, t: Tempo -> sim.expectedPackage(pers, t) },
        showTempo = false,
        fitHeight = fits,
        onCall = onCall,
    )
}

/** Your pinned plays for this situation, one row, one tap each (the full sheet is on the Team tab). */
@Composable
private fun SheetRow(labels: List<Pair<String, String>>, onCall: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("📋 SHEET", style = PcType.label.copy(color = Pc.Gold, fontSize = 11.sp))
        labels.forEach { (id, name) ->
            Box(
                Modifier.heightIn(min = 40.dp).clip(CardShape).background(Pc.CardHi).clickable { onCall(id) }.padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text(name, style = PcType.bodyStrong.copy(fontSize = 13.sp), maxLines = 1) }
        }
    }
}

/**
 * The clock tray: every clock tool that's legal right now, the snap tempo, the ball carrier's sideline plan,
 * the silent count on the road and blowout backups. Chips wrap into rows so nothing hides off the edge.
 */
@Composable
private fun ClockTray(
    sim: GameSim, hc: Boolean, tempo: Tempo, onTempo: (Tempo) -> Unit, sideline: Sideline, onSideline: (Sideline) -> Unit,
    clock: ClockActions, road: Boolean, noise: Float, onSilentCount: () -> Unit, onBackups: () -> Unit, onClose: () -> Unit,
) {
    fun act(f: () -> Unit): () -> Unit = { onClose(); f() }
    if (sim.atScrimmage) {
        val victory = sim.kneelEndsIt && sim.score(sim.possession) > sim.score(sim.possession.other())
        TrayLabel("CLOCK")
        if (victory) Text("Victory formation: kneeling on every down runs out the clock.", style = PcType.small.copy(color = Pc.Gold, fontSize = 12.sp))
        val left = sim.timeouts(sim.userSide)
        val tools = buildList<Pair<String, () -> Unit>> {
            // The timeout comes first: the head coach calls it, a coordinator asks the head coach for one.
            if (hc && left > 0) add("⏱ Timeout ($left)" to act(clock.onTimeout))
            if (!hc && sim.canAskForTimeout) add("⏱ Ask HC for TO ($left)" to act(clock.onAskTimeout))
            if (sim.canSpike) add("Spike" to act(clock.onSpike))
            if (sim.canBleed) add("Run to :03 + TO" to act(clock.onBleed))
            if (sim.canTimeoutAtThree) add("Play clock :03 + TO" to act(clock.onTimeoutAtThree))
            if (sim.canSpike) add("Fake spike" to act(clock.onFakeSpike))
            add((if (victory) "🏁 Kneel" else "Kneel") to act(clock.onKneel))
            if (sim.canTakeDelay) add("Take delay (−5)" to act(clock.onDelay))
            if (sim.canHardCountTimeout) add("Hard count + TO" to act { clock.onHardCount(HardCountThen.TIMEOUT) })
            if (sim.canHardCountDelay) add("Hard count + delay" to act { clock.onHardCount(HardCountThen.DELAY) })
        }
        if (left == 0) Text("No timeouts left this half.", style = PcType.small.copy(fontSize = 12.sp))
        TrayChips(tools.map { it.first }, -1) { i -> tools[i].second() }
    }
    TrayLabel("SNAP")
    TrayChips(Tempo.entries.map { it.label }, Tempo.entries.indexOf(tempo)) { onTempo(Tempo.entries[it]) }
    if (sim.atScrimmage) {
        TrayLabel("BALL CARRIER")
        TrayChips(Sideline.entries.map { it.label }, Sideline.entries.indexOf(sideline)) { onSideline(Sideline.entries[it]) }
    }
    if (road) SilentCountChip(sim.silentCount, noise) { onSilentCount() }
    BackupsChip(sim) { onBackups() }
}

@Composable
private fun TrayLabel(text: String) {
    Text(text, style = PcType.label.copy(fontSize = 12.sp), modifier = Modifier.padding(top = 4.dp, bottom = 2.dp))
}

/** Chips three to a row (two with big text), so every option shows without swiping. */
@Composable
private fun TrayChips(labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
    val per = if (A11y.textScale > 1.1f) 2 else 3
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        labels.withIndex().chunked(per).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { (i, l) -> MiniChip(l, i == selected, Modifier.weight(1f)) { onPick(i) } }
                repeat(per - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

/** The defense call panel: advice, tool row (energy, timeout, backups), what the offense shows, then the picker. */
@Composable
internal fun ColumnScope.DefenseCallPanel(
    sim: GameSim,
    p: Pending.DefenseCall,
    isHc: Boolean,
    onTimeout: (() -> Unit)?,
    onAskTimeout: (() -> Unit)? = null,
    onBackups: () -> Unit,
    onRotation: () -> Unit,
    sheet: List<Pair<String, String>>?,
    onSheetCall: (String) -> Unit,
    custom: List<DefPlay>,
    isPinned: (String) -> Boolean,
    onPin: ((String) -> Unit)?,
    byPersonnel: Boolean,
    onByPersonnel: (Boolean) -> Unit,
    startCategory: String? = null,
    onCall: (DefPlay, DefPackage?) -> Unit,
) {
    p.advice?.let { AdviceLineShort(if (isHc) "DC" else "HC", it) }
    ToolRow {
        EnergyTool(sim, offense = false, onOpen = onRotation)
        if (onTimeout != null) {
            val left = sim.timeouts(sim.userSide)
            ToolChip("TIMEOUT", "$left left", enabled = left > 0, onClick = onTimeout)
        } else if (onAskTimeout != null) {
            val left = sim.timeouts(sim.userSide)
            ToolChip("TIMEOUT", if (sim.canAskForTimeout) "Ask HC · $left" else "$left left", enabled = sim.canAskForTimeout, onClick = onAskTimeout)
        }
        if (sim.blowoutSubsOffered()) {
            val resting = sim.userRestingSides().isNotEmpty()
            ToolChip("BACKUPS", if (resting) "In · tap to undo" else "Rest starters", on = resting, onClick = onBackups)
        }
    }
    Text(
        "Offense shows: ${p.formation.label}${if (p.flipped) " (strength left)" else ""} · ${p.personnel.code} personnel (${p.personnel.label})",
        style = PcType.small.copy(fontSize = 12.sp), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 1.dp),
    )
    if (!sheet.isNullOrEmpty()) SheetRow(sheet, onSheetCall)
    val fits = LocalPanelFits.current
    DefensePicker(
        modifier = if (fits) Modifier.weight(1f, fill = false) else Modifier,
        goalLine = sim.ballOn >= 90,
        custom = custom,
        isPinned = isPinned,
        onPin = onPin,
        startCategory = startCategory,
        byPersonnel = byPersonnel,
        onByPersonnel = onByPersonnel,
        match = p.match,
        locked = p.locked,
        fitHeight = fits,
        onCall = onCall,
    )
}

/** A compact two-line decision button for the special-teams and 4th-down panels (two fit side by side). */
@Composable
internal fun DecisionButton(text: String, modifier: Modifier, sub: String? = null, enabled: Boolean = true, gold: Boolean = false, onClick: () -> Unit) {
    val bg = when { !enabled -> Pc.Card.copy(alpha = 0.5f); gold -> Pc.Gold; else -> Pc.CardHi }
    val fg = if (gold && enabled) Pc.NavyDark else if (enabled) Pc.Text else Pc.Muted
    Column(
        modifier.fillMaxHeight().heightIn(min = 48.dp).clip(CardShape).background(bg).clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text.uppercase(), style = PcType.title.copy(color = fg, fontSize = 16.sp), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (sub != null) {
            Text(sub, style = PcType.small.copy(color = if (gold && enabled) Pc.NavyDark else Pc.Text2, fontSize = 11.sp), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Two decision buttons side by side, the same height. */
@Composable
internal fun DecisionRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

/**
 * The 4th-down decision: go, punt (pooch and coffin corner past midfield), field goal, a delay first, a hard count,
 * or a fake. Compact two-across buttons, so every choice shows at once.
 */
@Composable
internal fun FourthDownPanel(
    sim: GameSim,
    p: Pending.FourthDown,
    onChoice: (FourthDownChoice) -> Unit,
    onDelay: () -> Unit,
    onHardCount: (HardCountThen) -> Unit,
) {
    Text(if (p.suggestOnly) "4TH DOWN: YOUR SUGGESTION" else "4TH DOWN DECISION", style = PcType.title.copy(color = Pc.Gold, fontSize = 18.sp))
    AdviceLineShort(if (p.suggestOnly) "HC" else "Staff", p.advice)
    DecisionRow {
        // Same path as the kicks: the score is read before the play, so the crowd and buzz react to it.
        DecisionButton("Go for it", Modifier.weight(1f)) { onChoice(FourthDownChoice.GO) }
        DecisionButton("Punt", Modifier.weight(1f)) { onChoice(FourthDownChoice.PUNT) }
    }
    // Past midfield a full punt sails into the end zone: offer the pooch and the coffin corner.
    if (sim.ballOn >= 45) {
        DecisionRow {
            DecisionButton("Pooch punt", Modifier.weight(1f), sub = "High and short, pin them deep") { onChoice(FourthDownChoice.POOCH_PUNT) }
            DecisionButton("Coffin corner", Modifier.weight(1f), sub = "Out of bounds inside the 10") { onChoice(FourthDownChoice.COFFIN_CORNER) }
        }
    }
    val delay = sim.canTakeDelay && !p.suggestOnly
    DecisionRow {
        DecisionButton(
            "Field goal", Modifier.weight(1f), enabled = p.fieldGoalDistance <= GameSim.MAX_FIELD_GOAL,
            sub = "${p.fieldGoalDistance} yds · about ${(sim.fgProbability() * 100).toInt()}%",
        ) { onChoice(FourthDownChoice.FIELD_GOAL) }
        if (delay) DecisionButton("Delay first", Modifier.weight(1f), sub = "Back 5 for the punter, then decide again") { onDelay() }
    }
    if (!p.suggestOnly && (sim.canHardCountTimeout || sim.canHardCountDelay)) {
        Text(
            "DRAW THEM OFFSIDE · ABOUT ${(sim.hardCountOdds() * 100).roundToInt().coerceAtLeast(1)}% THEY JUMP",
            style = PcType.label.copy(fontSize = 12.sp), modifier = Modifier.padding(top = 6.dp), maxLines = 2,
        )
        DecisionRow {
            if (sim.canHardCountTimeout) DecisionButton("Hard count, timeout", Modifier.weight(1f), sub = "Keep the yards if they don't bite") {
                onHardCount(HardCountThen.TIMEOUT)
            }
            if (sim.canHardCountDelay) DecisionButton("Hard count, delay", Modifier.weight(1f), sub = "Back 5 if they don't bite") {
                onHardCount(HardCountThen.DELAY)
            }
        }
    }
    Text("OR FAKE IT", style = PcType.label.copy(fontSize = 12.sp), modifier = Modifier.padding(top = 6.dp))
    DecisionRow {
        DecisionButton("Fake punt", Modifier.weight(1f), sub = "Run or pass") { onChoice(FourthDownChoice.FAKE_PUNT) }
        DecisionButton("Fake field goal", Modifier.weight(1f), enabled = p.fieldGoalDistance <= 55, sub = "Holder runs or throws") {
            onChoice(FourthDownChoice.FAKE_FIELD_GOAL)
        }
    }
}

/** Return calls: the three return sides in one row, then the other two choices. */
@Composable
internal fun ReturnButtons(calls: List<ReturnCall>, onCall: (ReturnCall) -> Unit) {
    val sides = calls.filter { it.direction != null }
    val rest = calls.filter { it.direction == null }
    Text("SET THE RETURN", style = PcType.label.copy(fontSize = 12.sp), modifier = Modifier.padding(top = 4.dp))
    DecisionRow {
        sides.forEach { c -> DecisionButton(c.direction!!.label.replaceFirstChar { it.uppercase() }, Modifier.weight(1f), sub = "Return") { onCall(c) } }
    }
    DecisionRow {
        rest.forEach { c -> DecisionButton(c.label, Modifier.weight(1f), sub = c.blurb.substringBefore(".")) { onCall(c) } }
    }
}

/** Your kickoff: deep, squib or onside, one full-width button each with what it does. */
@Composable
internal fun KickoffPanel(advice: String, onKick: (KickoffChoice) -> Unit) {
    Text("KICKOFF", style = PcType.title.copy(color = Pc.Gold))
    AdviceLine("Staff", advice)
    KickoffChoice.entries.forEach { k ->
        DecisionRow { DecisionButton(k.label, Modifier.weight(1f), sub = k.blurb) { onKick(k) } }
    }
}
