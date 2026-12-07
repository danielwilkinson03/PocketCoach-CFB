package com.pocketcoach.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.engine.sim.ArtLine
import com.pocketcoach.engine.sim.BlitzAdjust
import com.pocketcoach.engine.sim.DefAdjust
import com.pocketcoach.engine.sim.DefPlay
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.HotRoute
import com.pocketcoach.engine.sim.LineUp
import com.pocketcoach.engine.sim.OffPlay
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.PlayArt
import com.pocketcoach.engine.sim.PreSnap

/**
 * At the line: after a play is called both teams stand in formation, and until the snap the user can change
 * things. On offense: audible, flip, hot routes, then SNAP. On defense: check the coverage or move the pressure,
 * then SET (the offense snaps). Changes stay on the phone until the snap, when they are sent to the game.
 */
internal class LineUpUi(val lineUp: LineUp, sim: GameSim) {
    var playId by mutableStateOf(lineUp.playId)
    var flipped by mutableStateOf(lineUp.flipped)
    var hot by mutableStateOf<Map<String, HotRoute>>(emptyMap())
    /** The receiver whose route menu is open. */
    var hotSlot by mutableStateOf<String?>(null)
    var audibleOpen by mutableStateOf(false)
    var adjust by mutableStateOf(DefAdjust())
    var checkOpen by mutableStateOf(false)
    private val custom = sim.customOffense

    fun offPlay(sim: GameSim): OffPlay = sim.offPlay(playId)
    fun defPlay(sim: GameSim): DefPlay = sim.defPlay(playId)
    /** The offense's play as it will run, hot routes and all. */
    fun finalOffense(sim: GameSim): OffPlay = PreSnap.withHotRoutes(offPlay(sim), hot)
    fun audibles(sim: GameSim): List<OffPlay> = PreSnap.audibles(sim.offPlay(lineUp.playId), custom)

    /** Dots for the field right now. */
    fun dots(sim: GameSim): List<Dot> = (if (lineUp.offense) sim.linePicture(offPlay(sim), flipped) else sim.linePicture(PreSnap.adjust(defPlay(sim), adjust)))
        .map { Dot(it.first, it.second, it.third) }

    /** The user's routes drawn on the field (offense only). */
    fun art(sim: GameSim): List<ArtLine> = if (lineUp.offense) PlayArt.offense(finalOffense(sim), flipped) else emptyList()

    /** What changed since lining up, in a few words. */
    fun changes(sim: GameSim): String? {
        val parts = buildList {
            if (lineUp.offense) {
                if (playId != lineUp.playId) add("Audible to ${offPlay(sim).name}")
                if (flipped != lineUp.flipped) add("Flipped")
                hot.forEach { (k, h) -> add("$k: ${h.label}") }
            } else {
                if (playId != lineUp.playId) add("Check to ${defPlay(sim).name}")
                if (adjust.blitz != BlitzAdjust.NONE) add(adjust.blitz.label)
                if (adjust.flip) add("Pressure flipped")
            }
        }
        return parts.joinToString(" · ").ifEmpty { null }
    }
}

@Composable
internal fun rememberLineUpUi(sim: GameSim): LineUpUi? {
    val lu = sim.lineUp ?: return null
    return remember(lu) { LineUpUi(lu, sim) }
}

@Composable
private fun LineHeader(title: String, play: String, note: String?, changes: String?) {
    Text("$title · ${play.uppercase()}", style = PcType.title.copy(fontSize = 17.sp, color = Pc.Gold), maxLines = 1, overflow = TextOverflow.Ellipsis)
    note?.let { Text(it, style = PcType.bodyStrong.copy(fontSize = 13.sp), maxLines = 2, modifier = Modifier.padding(top = 2.dp)) }
    Text(changes ?: "No changes yet. Snap it, or change something below.", style = PcType.small.copy(color = if (changes != null) Pc.Text else Pc.Muted),
        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
}

/** A 2-column grid of chips. */
@Composable
private fun ChipGrid(labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        labels.withIndex().chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { (i, l) -> MiniChip(l, i == selected, Modifier.weight(1f)) { onPick(i) } }
                if (row.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SnapButton(label: String, sub: String, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 60.dp).clip(CardShape).background(Pc.Gold).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, style = PcType.title.copy(color = Pc.NavyDark, fontWeight = FontWeight.Bold, fontSize = 22.sp), textAlign = TextAlign.Center)
        Text(sub, style = PcType.small.copy(color = Pc.NavyDark, fontSize = 12.sp), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The offense at the line: audible, flip, hot routes, SNAP. */
@Composable
internal fun OffenseLineUpPanel(sim: GameSim, ui: LineUpUi, lookRead: String, onChanged: () -> Unit, onSnap: () -> Unit) {
    val play = ui.offPlay(sim)
    LineHeader("AT THE LINE", play.name, ui.lineUp.note, ui.changes(sim))
    Text(lookRead, style = PcType.small.copy(fontSize = 12.sp), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    SnapButton("SNAP", "${play.name}${if (ui.flipped) " (flipped)" else ""} · ${play.formation.label}") { onSnap() }
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        MiniChip("🔁 Audible", ui.audibleOpen, Modifier.weight(1f)) { ui.audibleOpen = !ui.audibleOpen; ui.hotSlot = null }
        MiniChip(if (ui.flipped) "⇆ Flipped" else "⇆ Flip play", ui.flipped != ui.lineUp.flipped, Modifier.weight(1f)) { ui.flipped = !ui.flipped; onChanged() }
        if (ui.playId != ui.lineUp.playId || ui.flipped != ui.lineUp.flipped || ui.hot.isNotEmpty()) {
            MiniChip("↺ Undo all", false, Modifier.weight(1f)) {
                ui.playId = ui.lineUp.playId; ui.flipped = ui.lineUp.flipped; ui.hot = emptyMap(); ui.hotSlot = null; onChanged()
            }
        }
    }
    if (ui.audibleOpen) {
        Text("AUDIBLE: SAME FORMATION, NEW PLAY", style = PcType.label.copy(fontSize = 12.sp), modifier = Modifier.padding(top = 6.dp))
        val list = ui.audibles(sim)
        ChipGrid(list.map { (if (it.isCustom) "★ " else "") + it.name + " · " + it.concept.label }, list.indexOfFirst { it.id == ui.playId }) { i ->
            ui.playId = list[i].id; ui.hot = emptyMap(); ui.hotSlot = null; ui.audibleOpen = false; onChanged()
        }
    }
    val slots = PreSnap.hotSlots(play)
    if (slots.isNotEmpty()) {
        Text("HOT ROUTES: TAP A PLAYER, THEN A ROUTE", style = PcType.label.copy(fontSize = 12.sp), modifier = Modifier.padding(top = 6.dp))
        val names = remember(play.id, ui.flipped) { sim.lineNames(play, ui.flipped) }
        ChipGrid(slots.map { k -> (names[k] ?: k) + (ui.hot[k]?.let { " → ${it.label}" } ?: "") }, slots.indexOf(ui.hotSlot)) { i ->
            ui.hotSlot = if (ui.hotSlot == slots[i]) null else slots[i]
        }
        ui.hotSlot?.let { k ->
            val routes = PreSnap.routesFor(k)
            val now = ui.hot[k]
            ChipGrid(listOf("As drawn" + (play.routes[k]?.let { " (${it.name})" } ?: " (block)")) + routes.map { it.label }, if (now == null) 0 else routes.indexOf(now) + 1) { i ->
                ui.hot = if (i == 0) ui.hot - k else ui.hot + (k to routes[i - 1])
                ui.hotSlot = null
                onChanged()
            }
        }
    } else if (!play.isPass) {
        Text("Run play: flip it to run the other way, or audible to a pass.", style = PcType.small.copy(color = Pc.Muted), modifier = Modifier.padding(top = 6.dp))
    }
}

/** The defense at the line: check the coverage, move the pressure, then SET and let them snap. */
@Composable
internal fun DefenseLineUpPanel(sim: GameSim, ui: LineUpUi, formation: String, onChanged: () -> Unit, onSet: () -> Unit) {
    val base = ui.defPlay(sim)
    val now = PreSnap.adjust(base, ui.adjust)
    LineHeader("AT THE LINE", base.name, ui.lineUp.note, ui.changes(sim))
    Text("Offense shows: $formation · you rush ${now.rushers.size}, ${if (now.man) "man" else "zone"} behind it", style = PcType.small.copy(fontSize = 12.sp), maxLines = 2)
    SnapButton("SET", "Your defense is set: the offense snaps the ball") { onSet() }
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        MiniChip("🔁 Check coverage", ui.checkOpen, Modifier.weight(1f)) { ui.checkOpen = !ui.checkOpen }
        MiniChip(if (ui.adjust.flip) "⇆ Pressure flipped" else "⇆ Flip pressure", ui.adjust.flip, Modifier.weight(1f)) { ui.adjust = ui.adjust.copy(flip = !ui.adjust.flip); onChanged() }
    }
    if (ui.checkOpen) {
        val list = (sim.customDefense + Playbook.defense).filter { sim.ballOn >= 90 || it.category != com.pocketcoach.engine.sim.DefCall.GOAL_LINE }
        ChipGrid(list.map { (if (it.id.startsWith("cd_")) "★ " else "") + it.name }, list.indexOfFirst { it.id == ui.playId }) { i ->
            ui.playId = list[i].id; ui.checkOpen = false
            if (!PreSnap.canAdjust(list[i], ui.adjust.blitz)) ui.adjust = ui.adjust.copy(blitz = BlitzAdjust.NONE)
            onChanged()
        }
    }
    Text("PRESSURE", style = PcType.label.copy(fontSize = 12.sp), modifier = Modifier.padding(top = 6.dp))
    val options = BlitzAdjust.entries.filter { PreSnap.canAdjust(base, it) }
    ChipGrid(options.map { it.label }, options.indexOf(ui.adjust.blitz)) { i -> ui.adjust = ui.adjust.copy(blitz = options[i]); onChanged() }
    Text(ui.adjust.blitz.blurb, style = PcType.small.copy(fontSize = 12.sp, color = Pc.Muted), modifier = Modifier.padding(top = 2.dp))
    PlayArtCanvas(remember(now) { PlayArt.defense(now) }, false, Modifier.fillMaxWidth().padding(top = 6.dp).height(96.dp).clip(CardShape))
}
