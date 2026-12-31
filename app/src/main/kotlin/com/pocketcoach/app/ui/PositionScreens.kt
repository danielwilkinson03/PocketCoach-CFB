package com.pocketcoach.app.ui

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.MoveFit
import com.pocketcoach.engine.season.PositionChanges
import com.pocketcoach.engine.season.WeekPlanner

/** Offseason position changes: the roster by position, or one player's options ([playerId]). */
@Composable
fun PositionChangesScreen(vm: AppViewModel, playerId: Int?) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    if (playerId != null) {
        val p = c.roster.firstOrNull { it.id == playerId }
        if (p == null) GonePage("Position change", "This player is no longer on the roster.") { vm.go(Screen.Positions()) }
        else PlayerMoveScreen(vm, c, p)
        return
    }
    val mine = Position.entries.filter { WeekPlanner.controlsPosition(c.role, it) && PositionChanges.moves[it].orEmpty().keys.any { to -> PositionChanges.controls(c.role, it, to) } }
    var pos by rememberSaveable { mutableStateOf(mine.firstOrNull { it == Position.S } ?: mine.firstOrNull() ?: Position.S) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Position changes", onBack = { vm.go(Screen.Offseason) }, subtitle = "Open until spring practice ends")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "Move a player to a spot that fits his body and skills. He starts a bit below his best there and learns it in spring practice and the first weeks of the season." +
                    if (c.role == com.pocketcoach.engine.model.Role.HC) " As head coach you can also make one rare athlete a two-way player." else "",
                style = FoType.small,
            )
            val moves = c.positionMoves.filter { it.season == c.season }
            if (moves.isNotEmpty()) {
                SectionLabel("This offseason")
                moves.forEach { m ->
                    val p = c.roster.firstOrNull { it.id == m.playerId } ?: return@forEach
                    PcCard(Modifier.fillMaxWidth()) {
                        Text("${p.name}: ${m.from.label} to ${m.to.label}", style = FoType.bodyStrong)
                        Text("${p.overall} now, ${PositionChanges.learnedOverall(p)} once he learns it.", style = FoType.small)
                        Gap(4.dp)
                        SmallButton("Undo (back to ${m.from.label})", Modifier.fillMaxWidth()) { vm.update { PositionChanges.undo(it, p.id) } }
                    }
                }
            }
            c.roster.firstOrNull { it.twoWay != null }?.let { p ->
                SectionLabel("Two-way player")
                PcCard(Modifier.fillMaxWidth(), onClick = { vm.go(Screen.Positions(p.id)) }) {
                    Text("${p.name}: ${p.position.label} and ${p.twoWay?.label}", style = FoType.bodyStrong)
                    Text("${p.overall} at ${p.position.label}, ${p.twoWay?.let { p.overallAt(it) }} at ${p.twoWay?.label}. Tap to change.", style = FoType.small)
                }
            }
            SectionLabel("Your roster")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                mine.forEach { p -> MiniChip(p.label, pos == p, Modifier) { pos = p } }
            }
            val options = PositionChanges.moves[pos].orEmpty().keys.filter { PositionChanges.controls(c.role, pos, it) }
            Text("${pos.label} can move to: ${options.joinToString { "${it.label} (${PositionChanges.moves[pos]!![it]!!.label.lowercase()})" }}", style = FoType.small.copy(color = Fo.Muted))
            val list = c.roster.filter { it.position == pos }.sortedWith(compareBy<Player> { it.year == ClassYear.SR }.thenByDescending { it.overall })
            list.forEach { p ->
                val block = PositionChanges.blocker(c, p)
                PlayerRow(p, c, trailing = null, at = pos) { vm.go(Screen.Positions(p.id)) }
                if (block != null && PositionChanges.moveThisOffseason(c, p.id) == null) Text(block, style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(start = 16.dp, bottom = 4.dp))
            }
        }
    }
}

@Composable
private fun PlayerMoveScreen(vm: AppViewModel, c: Career, p: Player) {
    var msg by remember(p.id) { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(p.name, onBack = { vm.go(Screen.Positions()) }, subtitle = "${p.position.label} · ${p.year.label} · overall ${p.overall} · potential ${p.potential}")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            msg?.let { Text(it, style = FoType.bodyStrong.copy(color = Fo.Gold)) }
            val moved = PositionChanges.moveThisOffseason(c, p.id)
            if (moved != null) {
                PcCard(Modifier.fillMaxWidth()) {
                    Text("Moved from ${moved.from.label} to ${moved.to.label} this offseason", style = FoType.bodyStrong)
                    Text("${p.overall} now, ${PositionChanges.learnedOverall(p)} once he learns it.", style = FoType.small)
                    Gap(4.dp)
                    SmallButton("Undo the move", Modifier.fillMaxWidth()) { vm.update { PositionChanges.undo(it, p.id) }; msg = "${p.name} is back at ${moved.from.label}." }
                }
            }
            val block = PositionChanges.blocker(c, p)
            val options = PositionChanges.options(c, p)
            if (moved == null) {
                SectionLabel("Move to a new position")
                when {
                    block != null -> Text(block, style = FoType.small)
                    options.isEmpty() -> Text("Your staff can't move ${p.position.withArticle} anywhere you coach.", style = FoType.small)
                }
                if (block == null) options.forEach { (to, _) ->
                    val pv = PositionChanges.preview(c, p, to) ?: return@forEach
                    PcCard(Modifier.fillMaxWidth()) {
                        Text("${to.label} · ${pv.fit.label}", style = FoType.bodyStrong)
                        Text("Day one ${pv.nowOverall}, ${pv.learnedOverall} once learned (${learnTime(pv.fit)}). Potential ${pv.potential}.", style = FoType.small)
                        Text(
                            "Depth chart: No. ${pv.depthSpot} of ${pv.depthOf} " + if (pv.starts) "(starter)" else "(backup)",
                            style = FoType.small.copy(color = if (pv.starts) Fo.Good else Fo.Muted),
                        )
                        if (pv.wasStarter && !pv.starts) Text("He starts now. As a backup he'd be upset and could transfer.", style = FoType.small.copy(color = Fo.Bad))
                        if (!pv.wasStarter && pv.starts) Text("He'd win a starting job: happy, and less likely to transfer.", style = FoType.small.copy(color = Fo.Good))
                        Gap(4.dp)
                        SmallButton("Move to ${to.label}", Modifier.fillMaxWidth()) {
                            vm.update { msg = PositionChanges.move(it, p.id, to).fold({ s -> s }, { e -> e.message }) }
                        }
                    }
                }
            }
            val twoWay = PositionChanges.twoWayOptions(p)
            if (twoWay.isNotEmpty() && c.role == com.pocketcoach.engine.model.Role.HC) {
                SectionLabel("Play both ways (rare)")
                val current = p.twoWay
                if (current != null) {
                    PcCard(Modifier.fillMaxWidth()) {
                        Text("Also plays ${current.label} (${p.overallAt(current)})", style = FoType.bodyStrong)
                        Text("He's on both depth charts. Starting on both sides wears him down more and raises his injury risk.", style = FoType.small)
                        Gap(4.dp)
                        SmallButton("Back to ${p.position.label} only", Modifier.fillMaxWidth(), enabled = PositionChanges.windowOpen(c)) {
                            vm.update { msg = PositionChanges.setTwoWay(it, p.id, null) ?: "${p.name} goes back to ${p.position.label} only." }
                        }
                    }
                } else twoWay.forEach { second ->
                    val why = PositionChanges.twoWayBlocker(c, p, second)
                    PcCard(Modifier.fillMaxWidth()) {
                        Text("${p.position.label} and ${second.label}", style = FoType.bodyStrong)
                        if (why != null) Text(why, style = FoType.small.copy(color = Fo.Muted))
                        else {
                            Text("He'd be a ${PositionChanges.twoWayOverall(p, second)} at ${second.label}. Starting on both sides wears him down more and raises his injury risk.", style = FoType.small)
                            Gap(4.dp)
                            SmallButton("Make him a two-way player", Modifier.fillMaxWidth()) {
                                vm.update { msg = PositionChanges.setTwoWay(it, p.id, second) ?: "${p.name} will play ${p.position.label} and ${second.label}." }
                            }
                        }
                    }
                }
            }
            SmallButton("Player card", Modifier.fillMaxWidth()) { vm.go(Screen.PlayerDetail(p.id, Screen.Positions(p.id))) }
        }
    }
}

private fun learnTime(fit: MoveFit) = when (fit) {
    MoveFit.NATURAL -> "by the end of spring"
    MoveFit.GOOD -> "a couple of weeks into the season"
    MoveFit.STRETCH -> "about five weeks into the season"
}

/** Player card panel: a position change he made, what he still has to learn, or his two-way role. */
@Composable
fun PositionPanel(vm: AppViewModel, c: Career, p: Player) {
    val canMove = PositionChanges.windowOpen(c) && (PositionChanges.options(c, p).isNotEmpty() || (c.role == com.pocketcoach.engine.model.Role.HC && PositionChanges.twoWayOptions(p).isNotEmpty()))
    if (p.movedFrom == null && p.learning <= 0 && p.twoWay == null && !canMove) return
    Panel("Position") {
        val rows = listOfNotNull(
            p.movedFrom?.let { "Moved from" to it.label },
            if (p.learning > 0) "Learning ${p.position.label}" to "${p.overall} now, ${PositionChanges.learnedOverall(p)} learned" else null,
            p.twoWay?.let { "Two-way: also plays" to "${it.label} (${p.overallAt(it)})" },
        )
        rows.forEachIndexed { i, (k, v) ->
            if (i > 0) Hairline(Fo.LineSoft)
            KeyValueRow(k, v)
        }
        if (canMove) {
            SmallButton("Change position (offseason only)", Modifier.fillMaxWidth().padding(12.dp)) { vm.go(Screen.Positions(p.id)) }
        }
    }
}
