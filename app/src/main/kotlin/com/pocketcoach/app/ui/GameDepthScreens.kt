package com.pocketcoach.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketcoach.engine.data.RosterGen
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Side
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.SubMode

/**
 * One-tap blowout subs above the play picker: shown once the game is out of hand (or your backups are in).
 * Game-day (Saturday Broadcast) look.
 */
@Composable
internal fun BackupsChip(sim: GameSim, onToggle: () -> Unit) {
    if (!sim.blowoutSubsOffered()) return
    val resting = sim.userRestingSides().isNotEmpty()
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        MiniChip(if (resting) "⇄ Starters back in" else "⇄ Sub in backups", resting, Modifier) { onToggle() }
        Text(
            if (resting) "Your backups are playing." else "Game's out of hand. Rest your starters?",
            style = PcType.small.copy(color = Pc.Muted),
            maxLines = 2,
        )
    }
}

/**
 * The depth chart during a game, from the pause menu: who plays in a blowout, and the order at every position you run.
 * Changes last for this game only; the weekly depth chart stays as it was.
 */
@Composable
internal fun GameDepthOverlay(sim: GameSim, onChanged: () -> Unit, onClose: () -> Unit) {
    val sides = sim.userDepthSides
    val positions = Position.entries.filter { it.side in sides }
    var pos by remember { mutableStateOf(positions.firstOrNull() ?: Position.QB) }
    var picked by remember { mutableStateOf<Int?>(null) }
    var v by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_VARIABLE") val redraw = v
    val us = sim.team(sim.userSide)
    // Hurt in this game and not back yet: what the sideline says about him.
    val hurtToday = sim.injuries.filter { it.side == sim.userSide && it.playerId in us.sidelined }.associate { it.playerId to it.statusText.lowercase() }
    Column(Modifier.fillMaxSize().background(Pc.NavyDark).clickable(enabled = false) {}.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text("DEPTH CHART", style = PcType.headline.copy(color = Pc.Gold))
        Text("For this game only. Your weekly depth chart doesn't change.", style = PcType.small.copy(color = Pc.Muted))
        Gap(8.dp)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (positions.isEmpty()) {
                Text("The head coach and coordinators set the lineup for this game.", style = PcType.body)
            }
            val subSides = sides.filter { it != Side.SPECIAL }
            if (subSides.isNotEmpty()) {
                SectionLabel("Who plays")
                subSides.forEach { side ->
                    Text(if (side == Side.OFFENSE) "Offense" else "Defense", style = PcType.bodyStrong, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp))
                    // Stacked full-width buttons so they fit at the largest text size.
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SubMode.entries.forEach { m ->
                            SmallButton(m.label, Modifier.fillMaxWidth(), selected = us.subs(side) == m) {
                                sim.setSubs(side, m); v++; onChanged()
                            }
                        }
                    }
                    Gap(4.dp)
                }
                Text(
                    "Coaches decide: starters rest once a game is out of reach (35+ in the 3rd, 24+ in the 4th) and come back if it gets close. Kickers always stay in.",
                    style = PcType.small.copy(color = Pc.Muted),
                )
                Gap(10.dp)
            }
            if (positions.isNotEmpty()) {
                SectionLabel("Order")
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    positions.forEach { p -> MiniChip(p.label, pos == p, Modifier) { pos = p; picked = null } }
                }
                Text(
                    if (picked == null) "Tap a player, then tap another to swap them." else "Now tap who swaps with him.",
                    style = PcType.small.copy(color = if (picked == null) Pc.Muted else Pc.Gold),
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                val n = RosterGen.startersAt(pos)
                val list = us.depthOrder(pos)
                val onField = us.starters(pos, n).map { it.id }.toSet()
                list.forEachIndexed { i, p ->
                    if (i == n) Text("BACKUPS", style = PcType.label, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
                    val sel = picked == p.id
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 2.dp).clip(RoundedCornerShape(8.dp))
                            .background(if (sel) Pc.CardHi else Pc.Card)
                            .then(if (sel) Modifier.border(2.dp, Pc.Gold, RoundedCornerShape(8.dp)) else Modifier)
                            .clickable {
                                val first = picked
                                if (first == null) picked = p.id
                                else {
                                    if (first != p.id) {
                                        val ids = list.map { it.id }.toMutableList()
                                        val a = ids.indexOf(first); val b = ids.indexOf(p.id)
                                        if (a >= 0 && b >= 0) { ids[a] = p.id; ids[b] = first }
                                        sim.setDepthOrder(pos, ids)
                                        onChanged()
                                    }
                                    picked = null
                                    v++
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${i + 1}", style = PcType.label, modifier = Modifier.width(28.dp))
                        Column(Modifier.weight(1f)) {
                            Text(shortName(p.name), style = PcType.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(
                                    p.classLabel,
                                    if (p.injured) "injured" else null,
                                    hurtToday[p.id],
                                    if (p.id in onField) "on the field" else null,
                                ).joinToString(" · "),
                                style = PcType.small.copy(color = if (p.injured || p.id in hurtToday) Pc.Bad else if (p.id in onField) Pc.Good else Pc.Muted),
                                maxLines = 2,
                            )
                        }
                        Text("${p.overallAt(pos)}", style = PcType.title, textAlign = TextAlign.End, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
            Gap(12.dp)
        }
        Gap(8.dp)
        BigButton("Done", Modifier.fillMaxWidth(), gold = true, onClick = onClose)
    }
}
