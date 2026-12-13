package com.pocketcoach.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.HubTab
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.sim.CustomDefense
import com.pocketcoach.engine.sim.CustomMotion
import com.pocketcoach.engine.sim.CustomOffense
import com.pocketcoach.engine.sim.CustomPlays
import com.pocketcoach.engine.sim.CustomRun
import com.pocketcoach.engine.sim.DefCall
import com.pocketcoach.engine.sim.DefJob
import com.pocketcoach.engine.sim.Formation
import com.pocketcoach.engine.sim.OffConcept
import com.pocketcoach.engine.sim.PlayArt
import com.pocketcoach.engine.sim.PlayNames
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.Pt
import com.pocketcoach.engine.sim.RouteDef
import com.pocketcoach.engine.sim.Routes
import com.pocketcoach.engine.sim.RunScheme
import com.pocketcoach.engine.sim.Slots
import com.pocketcoach.engine.sim.TrickPlay
import com.pocketcoach.engine.sim.routePoints
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

// ====================================================================================
// My Playbook: the list of plays you drew, and where new ones start.
// ====================================================================================

@Composable
fun PlaybookScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    var offense by remember { mutableStateOf(vm.playbookOffenseTab) }
    var choosing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<String?>(null) }
    val book = c.customPlays

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("‹ Back", style = FoType.bodyStrong.copy(color = Fo.Gold),
                modifier = Modifier.clip(PanelShape).clickable { vm.go(Screen.Hub(HubTab.TEAM)) }.padding(10.dp))
            Text("MY PLAYBOOK", style = FoType.headline, modifier = Modifier.weight(1f).padding(start = 6.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton("Offense (${book.offense.size})", Modifier.weight(1f), selected = offense) { offense = true; vm.playbookOffenseTab = true; choosing = false }
            SmallButton("Defense (${book.defense.size})", Modifier.weight(1f), selected = !offense) { offense = false; vm.playbookOffenseTab = false; choosing = false }
        }
        Gap(8.dp)
        val count = if (offense) book.offense.size else book.defense.size
        BigButton(if (choosing) "Close" else "+ New play", Modifier.fillMaxWidth(), gold = !choosing, enabled = count < CustomPlays.MAX_PLAYS,
            sub = if (choosing) null else "Draw your own ${if (offense) "offensive play" else "defense"} with playbook symbols") { choosing = !choosing }

        LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (choosing) {
                item {
                    if (offense) NewOffenseChooser(onPick = { draft -> choosing = false; vm.editOffense(draft) }, book.newOffenseId(), PlayNames.unique("My play ${book.offense.size + 1}", book.offense.map { it.name }))
                    else NewDefenseChooser(onPick = { draft -> choosing = false; vm.editDefense(draft) }, book.newDefenseId(), PlayNames.unique("My defense ${book.defense.size + 1}", book.defense.map { it.name }))
                }
            }
            if (count == 0 && !choosing) item {
                Text(
                    if (offense) "No plays yet. Tap NEW PLAY, pick a formation or copy a play, then drag players, draw routes with your thumb and save. Your plays show up under ★ My plays when you call plays in a game."
                    else "No defenses yet. Tap NEW PLAY, start from any defense, then choose who rushes, who drops into which zone and who plays man. They show up under ★ My plays on game day.",
                    style = FoType.small, modifier = Modifier.padding(8.dp),
                )
            }
            if (offense) {
                items(book.offense, key = { it.id }) { p ->
                    val play = remember(p) { CustomPlays.toOffPlay(p) }
                    SavedPlayCard(
                        p.name, "${play.concept.label} · ${play.formation.label}", play.blurb, confirmDelete == p.id,
                        art = { m -> PlayArtCanvas(remember(play) { PlayArt.offense(play, false) }, true, m) },
                        onEdit = { vm.editOffense(p) },
                        onCopy = { vm.update { it.customPlays = it.customPlays.save(p.copy(id = it.customPlays.newOffenseId(), name = PlayNames.unique(p.name + " copy", it.customPlays.offense.map { o -> o.name }))) } },
                        onDelete = {
                            if (confirmDelete == p.id) { vm.update { it.customPlays = it.customPlays.deleteOffense(p.id) }; confirmDelete = null } else confirmDelete = p.id
                        },
                    )
                }
            } else {
                items(book.defense, key = { it.id }) { p ->
                    val play = remember(p) { CustomPlays.toDefPlay(p) }
                    SavedPlayCard(
                        p.name, "${play.category.label} · ${play.rushers.size} rush", play.blurb, confirmDelete == p.id,
                        art = { m -> PlayArtCanvas(remember(play) { PlayArt.defense(play) }, false, m) },
                        onEdit = { vm.editDefense(p) },
                        onCopy = { vm.update { it.customPlays = it.customPlays.save(p.copy(id = it.customPlays.newDefenseId(), name = PlayNames.unique(p.name + " copy", it.customPlays.defense.map { o -> o.name }))) } },
                        onDelete = {
                            if (confirmDelete == p.id) { vm.update { it.customPlays = it.customPlays.deleteDefense(p.id) }; confirmDelete = null } else confirmDelete = p.id
                        },
                    )
                }
            }
            item { Gap(24.dp) }
        }
    }
}

@Composable
private fun SavedPlayCard(
    name: String, sub: String, blurb: String, deleteArmed: Boolean,
    art: @Composable (Modifier) -> Unit, onEdit: () -> Unit, onCopy: () -> Unit, onDelete: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().clip(PanelShape).background(Fo.Card)) {
        Column(Modifier.clickable(onClick = onEdit).padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(name.uppercase(), style = FoType.title.copy(fontSize = 18.sp))
            Text(sub, style = FoType.small)
        }
        art(Modifier.fillMaxWidth().height(130.dp))
        Text(blurb, style = FoType.small.copy(fontSize = 12.sp), modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MiniChip("✎ Edit", false, Modifier.weight(1f), onEdit)
            MiniChip("⧉ Copy", false, Modifier.weight(1f), onCopy)
            MiniChip(if (deleteArmed) "Tap again to delete" else "🗑 Delete", deleteArmed, Modifier.weight(1.4f), onDelete)
        }
    }
}

@Composable
private fun NewOffenseChooser(onPick: (CustomOffense) -> Unit, id: String, name: String) {
    PcCard {
        Text("START FROM A FORMATION", style = FoType.label)
        Text("Everyone blocks until you give them a job.", style = FoType.small)
        Gap(6.dp)
        Formation.entries.chunked(2).forEach { row ->
            Row(Modifier.padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { f -> MiniChip(f.label, false, Modifier.weight(1f)) { onPick(CustomPlays.blankOffense(id, name, f)) } }
                if (row.size == 1) Box(Modifier.weight(1f))
            }
        }
        Gap(10.dp)
        Text("OR COPY A PLAY AND CHANGE IT", style = FoType.label)
        Gap(6.dp)
        OffConcept.entries.forEach { concept ->
            Text(concept.label, style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(top = 4.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Playbook.offense.filter { it.concept == concept }.forEach { p ->
                    MiniChip(p.fullName, false, Modifier) { onPick(CustomPlays.fromPlaybook(id, "${p.name} (mine)", p)) }
                }
            }
        }
    }
}

@Composable
private fun NewDefenseChooser(onPick: (CustomDefense) -> Unit, id: String, name: String) {
    PcCard {
        Text("START FROM A DEFENSE", style = FoType.label)
        Text("Then change who rushes, where the zones sit and who plays man.", style = FoType.small)
        Gap(6.dp)
        DefCall.entries.forEach { cat ->
            Text(cat.label, style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(top = 4.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Playbook.defense.filter { it.category == cat }.forEach { d ->
                    MiniChip(d.name, false, Modifier) { onPick(CustomPlays.fromPlaybook(id, if (d.id == "c3_sky") name else "${d.name} (mine)", d)) }
                }
            }
        }
    }
}

// ====================================================================================
// The editor: a chalkboard field you draw on with one thumb.
// ====================================================================================

/** Visible editor window in yards. Same scale across and downfield so what you draw is what runs. */
private const val ED_MIN_Y = -10f
private const val ED_MAX_Y = 32f
private const val ED_HALF_W = 27f

private class FieldMap(val w: Float, val h: Float) {
    val s = w / (ED_HALF_W * 2)
    fun px(p: Pt) = Offset(w / 2f + p.x * s, h - (p.y - ED_MIN_Y) * s)
    fun yd(o: Offset) = Pt((o.x - w / 2f) / s, (h - o.y) / s + ED_MIN_Y)
}

private enum class OffTool(val label: String) { MOVE("✋ Move"), ROUTE("✎ Draw route"), MOTION("〰 Motion"), HOLE("➜ Run lane") }

/** Standard route tree for one-tap routes. */
private val routeTree: List<RouteDef> = listOf(
    Routes.hitch, Routes.slant, Routes.quickOut, Routes.out, Routes.flat, Routes.arrow, Routes.stick, Routes.sit, Routes.curl, Routes.comeback,
    Routes.dig, Routes.drag, Routes.shallow, Routes.cross, Routes.post, Routes.corner, Routes.go, Routes.seam, Routes.wheel, Routes.swing,
    Routes.bubble, Routes.tunnel, Routes.rbScreen,
)

private fun snap(v: Float) = (v * 2f).roundToInt() / 2f

/** Keep the shape of a finger-drawn line with few points (Ramer-Douglas-Peucker). */
private fun simplify(pts: List<Pt>, eps: Float): List<Pt> {
    if (pts.size < 3) return pts
    val a = pts.first(); val b = pts.last()
    var maxD = 0f; var idx = 0
    for (i in 1 until pts.size - 1) {
        val p = pts[i]
        val len = a.dist(b)
        val d = if (len < 1e-3f) p.dist(a) else abs((b.x - a.x) * (a.y - p.y) - (a.x - p.x) * (b.y - a.y)) / len
        if (d > maxD) { maxD = d; idx = i }
    }
    return if (maxD > eps) simplify(pts.subList(0, idx + 1), eps).dropLast(1) + simplify(pts.subList(idx, pts.size), eps) else listOf(a, b)
}

private val eligible = setOf(Slots.X, Slots.Z, Slots.SL, Slots.TE, Slots.RB)

private fun slotName(k: String, label: String) = when (k) {
    Slots.X -> "X receiver"; Slots.Z -> "Z receiver"; Slots.SL -> if (label == "WR") "Slot receiver" else label
    Slots.TE -> if (label == "WR") "Fourth receiver" else "Tight end"; Slots.RB -> "Running back"; Slots.QB -> "Quarterback"; else -> "Lineman"
}.let { if (k == Slots.SL && label == "FB") "Fullback" else if (k == Slots.SL && label == "TE") "Second tight end" else if (k == Slots.X && label == "TE") "Tight end (X)" else it }

/** The whole offensive editor. Holds its own draft and undo history; [onSave] gets the finished play. */
@Composable
fun OffenseEditor(initial: CustomOffense, onSave: (CustomOffense) -> Unit, onCancel: () -> Unit, takenNames: List<String> = emptyList()) {
    var play by remember { mutableStateOf(initial) }
    val undo = remember { mutableStateListOf<CustomOffense>() }
    var sel by remember { mutableStateOf<String?>(null) }
    var tool by remember { mutableStateOf(OffTool.MOVE) }
    var renaming by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val live = remember { mutableStateListOf<Pt>() } // route being drawn right now

    fun change(n: CustomOffense) { undo.add(play); if (undo.size > 60) undo.removeAt(0); play = n }
    val offPlay = CustomPlays.toOffPlay(play)
    val labels = offPlay.lineup().mapValues { it.value.label }

    BackHandler { if (play != initial) leaving = true else onCancel() }

    Column(Modifier.fillMaxSize()) {
        EditorTopBar(play.name, offPlay.concept.label + " · " + play.base.label + " · " + offPlay.personnel.code, onBack = { if (play != initial) leaving = true else onCancel() }, onRename = { renaming = true })

        // ---- the field ----
        val curPlay by rememberUpdatedState(play)
        val curSel by rememberUpdatedState(sel)
        val curTool by rememberUpdatedState(tool)
        val ghost = remember { PlayArt.defense(Playbook.def("c3_sky")) }
        val measurer = rememberTextMeasurer()
        Box(Modifier.fillMaxWidth().aspectRatio(ED_HALF_W * 2 / (ED_MAX_Y - ED_MIN_Y)).background(Color(0xFF13284A))) {
            var dragKey by remember { mutableStateOf<String?>(null) }
            var motionFrom by remember { mutableStateOf<Pt?>(null) }
            Canvas(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures { o ->
                            val fm = FieldMap(size.width.toFloat(), size.height.toFloat())
                            val at = fm.yd(o)
                            val p = curPlay
                            val hit = p.spots.minByOrNull { it.value.dist(at) }?.takeIf { it.value.dist(at) < 2.6f }?.key
                            val run = p.run
                            if (curTool == OffTool.HOLE && run != null && (hit == null || hit in Slots.line)) {
                                change(p.copy(run = run.copy(holeX = snap(at.x.coerceIn(-14f, 14f)))))
                            } else {
                                sel = hit
                                if (hit == null || hit in Slots.line || hit == Slots.QB) { if (curTool != OffTool.HOLE) tool = OffTool.MOVE }
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { o ->
                                val fm = FieldMap(size.width.toFloat(), size.height.toFloat())
                                val at = fm.yd(o)
                                val p = curPlay
                                val s = curSel
                                when (curTool) {
                                    OffTool.ROUTE -> if (s != null && (s in eligible || (s == Slots.QB && p.trick == TrickPlay.PHILLY_SPECIAL))) {
                                        live.clear(); live.add(Pt(0f, 0f))
                                    }
                                    OffTool.MOTION -> if (s != null && s in eligible) {
                                        undo.add(play)
                                        motionFrom = p.motion?.takeIf { it.slot == s }?.from ?: p.spots.getValue(s)
                                        dragKey = s
                                    }
                                    OffTool.HOLE -> p.run?.let { r -> undo.add(play); play = p.copy(run = r.copy(holeX = snap(at.x.coerceIn(-14f, 14f)))) }
                                    OffTool.MOVE -> {
                                        val hit = p.spots.filterKeys { it !in Slots.line }.minByOrNull { it.value.dist(at) }?.takeIf { it.value.dist(at) < 3f }?.key
                                        if (hit != null) { undo.add(play); dragKey = hit; sel = hit }
                                    }
                                }
                            },
                            onDragEnd = {
                                val p = curPlay
                                val s = curSel
                                if (curTool == OffTool.ROUTE && s != null && live.size >= 2) {
                                    val pts = simplify(live.toList(), 0.9f).map { Pt(snap(it.x), snap(it.y)) }.distinct()
                                    if (pts.size >= 2 && pts.last().dist(Pt(0f, 0f)) >= 1.5f) {
                                        val run = p.run?.takeIf { it.carrier != s }
                                        val reads = if (s in p.reads) p.reads else p.reads + s
                                        change(p.copy(routes = p.routes + (s to pts), run = run, reads = reads))
                                    }
                                }
                                if (curTool == OffTool.MOTION && dragKey != null) {
                                    val from = motionFrom
                                    val k = dragKey!!
                                    play = if (from != null && from.dist(p.spots.getValue(k)) >= 1.5f) p.copy(motion = CustomMotion(k, from))
                                    else p.copy(motion = p.motion?.takeIf { it.slot != k }, spots = p.spots + (k to (from ?: p.spots.getValue(k))))
                                }
                                live.clear(); dragKey = null; motionFrom = null
                            },
                            onDragCancel = { live.clear(); dragKey = null; motionFrom = null },
                            onDrag = { change, _ ->
                                val fm = FieldMap(size.width.toFloat(), size.height.toFloat())
                                val at = fm.yd(change.position)
                                val p = curPlay
                                val s = curSel
                                when (curTool) {
                                    OffTool.ROUTE -> if (s != null && live.isNotEmpty()) {
                                        val start = p.spots.getValue(s)
                                        val rel = Pt(
                                            (at.x.coerceIn(-CustomPlays.SIDELINE, CustomPlays.SIDELINE)) - start.x,
                                            at.y.coerceIn(ED_MIN_Y, ED_MAX_Y + 8f) - start.y,
                                        )
                                        if (rel.dist(live.last()) >= 0.6f) live.add(rel)
                                    }
                                    OffTool.HOLE -> p.run?.let { r -> play = p.copy(run = r.copy(holeX = snap(at.x.coerceIn(-14f, 14f)))) }
                                    else -> dragKey?.let { k ->
                                        val maxY = if (k == Slots.QB) -1.3f else -0.6f
                                        val np = Pt(snap(at.x.coerceIn(-CustomPlays.SIDELINE, CustomPlays.SIDELINE)), snap(at.y.coerceIn(CustomPlays.MAX_BACKFIELD, maxY)))
                                        play = p.copy(spots = p.spots + (k to np))
                                    }
                                }
                            },
                        )
                    },
            ) {
                val fm = FieldMap(size.width, size.height)
                val r = 0.9f * fm.s
                // Chalk lines every 5 yards, numbers every 10, line of scrimmage.
                var y = -5f
                while (y <= ED_MAX_Y) {
                    drawLine(Color.White.copy(alpha = 0.08f), fm.px(Pt(-26.6f, y)), fm.px(Pt(26.6f, y)), 1.5f)
                    y += 5f
                }
                drawLine(Pc.Los.copy(alpha = 0.7f), fm.px(Pt(-26.6f, 0f)), fm.px(Pt(26.6f, 0f)), 3f)
                for (hx in listOf(-3.1f, 3.1f)) {
                    var hy = -9f
                    while (hy < ED_MAX_Y) { drawLine(Color.White.copy(alpha = 0.18f), fm.px(Pt(hx - 0.5f, hy)), fm.px(Pt(hx + 0.5f, hy)), 1.5f); hy += 1f }
                }
                val art = PlayArt.offense(offPlay, false)
                drawPlayArt(art, ghost, fm::px, r)
                // Route being drawn.
                val s = sel
                if (s != null && live.size >= 2) {
                    val start = play.spots.getValue(s)
                    drawPolyline(live.map { fm.px(Pt(start.x + it.x, start.y + it.y)) }, ReadGold, 5f)
                }
                // Run lane marker.
                play.run?.let { rr ->
                    if (tool == OffTool.HOLE) drawCircle(RunRed, r * 0.8f, fm.px(Pt(rr.holeX, 0.6f)), style = Stroke(4f))
                }
                // Progression numbers.
                offPlay.reads.forEachIndexed { i, k ->
                    val at = play.spots[k] ?: return@forEachIndexed
                    val o = fm.px(at)
                    drawCircle(Fo.NavyDark, r * 0.75f, Offset(o.x + r * 1.3f, o.y + r * 1.2f))
                    val t = measurer.measure("${i + 1}", TextStyle(color = ReadGold, fontSize = 11.sp, fontWeight = FontWeight.Bold))
                    drawText(t, topLeft = Offset(o.x + r * 1.3f - t.size.width / 2f, o.y + r * 1.2f - t.size.height / 2f))
                }
                // Selection ring.
                s?.let { k -> play.spots[k]?.let { drawCircle(Fo.Gold, r * 1.7f, fm.px(it), style = Stroke(4f)) } }
            }
        }

        // ---- tools and the selected player's job ----
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OffTool.entries.filter { it != OffTool.HOLE || play.run != null }.forEach { t ->
                    MiniChip(t.label, tool == t, Modifier) { tool = t }
                }
                MiniChip("↶ Undo", false, Modifier) { if (undo.isNotEmpty()) play = undo.removeAt(undo.size - 1) }
            }
            Gap(6.dp)
            val s = sel
            when {
                s == null -> Text(
                    when (tool) {
                        OffTool.MOVE -> "Tap a player to give him a job, or drag a player to move him."
                        OffTool.ROUTE -> "Tap a receiver or back, then draw his route with your thumb."
                        OffTool.MOTION -> "Tap a receiver or back, then drag him to where he should be at the snap. The zigzag shows his motion."
                        OffTool.HOLE -> "Tap or drag along the line to aim the run."
                    }, style = FoType.small,
                )
                s in Slots.line -> Text("Linemen block. On passes they protect the quarterback, on runs they block toward the run lane.", style = FoType.small)
                s == Slots.QB -> {
                    Text("QUARTERBACK", style = FoType.label)
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val qy = play.spots.getValue(Slots.QB).y
                        MiniChip("Under center", qy > -2f, Modifier.weight(1f)) { change(moveQb(play, -1.3f)) }
                        MiniChip("Pistol", qy <= -2f && qy > -4.5f, Modifier.weight(1f)) { change(moveQb(play, -4f)) }
                        MiniChip("Shotgun", qy <= -4.5f, Modifier.weight(1f)) { change(moveQb(play, -5f)) }
                    }
                    if (play.trick == TrickPlay.PHILLY_SPECIAL) {
                        Text("Philly Special: the quarterback slips out as a receiver. Draw his route or pick one.", style = FoType.small, modifier = Modifier.padding(top = 6.dp))
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MiniChip("✎ Draw", tool == OffTool.ROUTE, Modifier) { tool = OffTool.ROUTE }
                            listOf(Routes.flat, Routes.arrow, Routes.swing, Routes.wheel, Routes.seam).forEach { r ->
                                MiniChip(r.name, false, Modifier) {
                                    val start = play.spots.getValue(Slots.QB)
                                    change(play.copy(routes = play.routes + (Slots.QB to routePoints(r, start, false).map { Pt(it.x - start.x, it.y - start.y) })))
                                }
                            }
                        }
                    }
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MiniChip("QB keeps it (run)", play.run?.carrier == Slots.QB, Modifier.weight(1f)) {
                            change(play.copy(run = CustomRun(Slots.QB, play.run?.holeX ?: 2f, play.run?.scheme ?: RunScheme.GAP), reads = emptyList()))
                            tool = OffTool.HOLE
                        }
                    }
                }
                else -> PlayerJobPanel(
                    s, labels[s] ?: "WR", play,
                    onRoute = { def ->
                        val start = play.spots.getValue(s)
                        val pts = routePoints(def, start, false).map { Pt(it.x - start.x, it.y - start.y) }
                        change(play.copy(routes = play.routes + (s to pts), run = play.run?.takeIf { it.carrier != s }, reads = if (s in play.reads) play.reads else play.reads + s))
                    },
                    onBlock = { change(play.copy(routes = play.routes - s, reads = play.reads - s, run = play.run?.takeIf { it.carrier != s })) },
                    onCarry = {
                        val wide = abs(play.spots.getValue(s).x) > 6f
                        change(play.copy(run = CustomRun(s, play.run?.holeX ?: if (wide) -play.spots.getValue(s).x.sign * 8f else 1.5f, play.run?.scheme ?: if (wide) RunScheme.OUTSIDE else RunScheme.ZONE), routes = play.routes - s, reads = emptyList()))
                        tool = OffTool.HOLE
                    },
                    onRead = {
                        change(play.copy(reads = if (play.reads.firstOrNull() == s) play.reads - s else listOf(s) + (play.reads - s)))
                    },
                    onDrawTool = { tool = OffTool.ROUTE },
                    onMotionOff = { play.motion?.let { m -> change(play.copy(spots = play.spots + (m.slot to m.from), motion = null)) } },
                )
            }
            Gap(10.dp)
            // ---- the whole play ----
            Text("THE PLAY", style = FoType.label)
            // Personnel: who stands in the flexible spots (4 receivers, 2 tight ends...). The spots don't move.
            val persOptions = com.pocketcoach.engine.sim.Personnel.optionsFor(play.base)
            if (persOptions.size > 1) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    persOptions.forEach { pe ->
                        MiniChip("${pe.code} · ${pe.label}", offPlay.personnel == pe, Modifier) {
                            change(play.copy(personnel = if (pe == persOptions.first()) null else pe))
                        }
                    }
                }
                Text("Personnel: ${offPlay.personnel.blurb}", style = FoType.small.copy(fontSize = 12.sp, color = Fo.Muted), modifier = Modifier.padding(top = 2.dp))
            }
            val run = play.run
            if (run != null) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RunScheme.entries.forEach { sc -> MiniChip(sc.label, run.scheme == sc, Modifier) { change(play.copy(run = run.copy(scheme = sc))) } }
                    MiniChip("Make it a pass", false, Modifier) { change(play.copy(run = null)) }
                }
                Text(schemeHelp(run.scheme), style = FoType.small.copy(fontSize = 12.sp, color = Fo.Muted), modifier = Modifier.padding(top = 2.dp))
            } else {
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MiniChip(if (play.playAction) "✓ Play action fake" else "Play action fake", play.playAction, Modifier.weight(1f)) { change(play.copy(playAction = !play.playAction)) }
                }
            }
            // Trick plays: only the ones that fit a pass (or a run) are offered.
            Text("Trick play", style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(top = 6.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val trick = play.trick?.takeIf { it.isPass == (run == null) }
                MiniChip("None", trick == null, Modifier) { change(play.copy(trick = null)) }
                TrickPlay.entries.filter { it.isPass == (run == null) }.forEach { t ->
                    MiniChip(t.label, trick == t, Modifier) { change(play.copy(trick = t)) }
                }
            }
            play.trick?.takeIf { it.isPass == (run == null) }?.let { t ->
                Text(t.blurb + trickNote(t), style = FoType.small.copy(fontSize = 12.sp, color = Fo.Muted))
            }
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val options = listOf<OffConcept?>(null) + OffConcept.entries.filter { it.isPass == (run == null) && it != OffConcept.TRICK }
                val cur = play.conceptOverride?.takeIf { it.isPass == (run == null) && it != OffConcept.TRICK }
                val isTrick = offPlay.concept == OffConcept.TRICK
                MiniChip(if (isTrick) "Call type: Trick play" else "Call type: ${cur?.label ?: "${CustomPlays.autoConcept(offPlay.copy()).label} (auto)"}", cur != null && !isTrick, Modifier.weight(1.6f)) {
                    if (!isTrick) change(play.copy(conceptOverride = options[(options.indexOf(cur) + 1) % options.size]))
                }
                MiniChip("⇆ Mirror", false, Modifier.weight(1f)) { change(mirror(play)) }
            }
            Text("Call type sets the quarterback's drop and timing, and which tab the play shows under on game day.",
                style = FoType.small.copy(fontSize = 12.sp, color = Fo.Muted), modifier = Modifier.padding(top = 2.dp))
            Gap(10.dp)
            val problems = CustomPlays.problems(play)
            problems.forEach { Text("• $it", style = FoType.small.copy(color = Fo.Bad)) }
            BigButton("Save play", Modifier.fillMaxWidth().padding(top = 6.dp), gold = true, enabled = problems.isEmpty()) { onSave(play) }
            Gap(20.dp)
        }
    }

    if (renaming) NameBuilderDialog(play.name, offense = true, taken = takenNames, onDone = { n -> if (n != null) change(play.copy(name = n)); renaming = false })
    if (leaving) LeaveDialog(onLeave = { leaving = false; onCancel() }, onStay = { leaving = false })
}

private fun moveQb(p: CustomOffense, y: Float): CustomOffense {
    val rb = p.spots.getValue(Slots.RB)
    var spots = p.spots + (Slots.QB to Pt(0f, y))
    // Keep the back out of the quarterback's way.
    if (rb.dist(Pt(0f, y)) < 1.5f) spots = spots + (Slots.RB to Pt(rb.x, (y - 2.5f).coerceAtLeast(CustomPlays.MAX_BACKFIELD)))
    if (y < -3f && rb.x == 0f && rb.y > y - 1.5f) spots = spots + (Slots.RB to Pt(-1.8f, y))
    return p.copy(spots = spots)
}

private fun mirror(p: CustomOffense): CustomOffense {
    fun m(pt: Pt) = Pt(-pt.x, pt.y)
    // Linemen keep their names (LT stays on the left) so only skill players and routes mirror.
    val spots = p.spots.mapValues { (k, v) -> if (k in Slots.line) v else m(v) }
    return p.copy(
        spots = spots,
        routes = p.routes.mapValues { (_, r) -> r.map(::m) },
        run = p.run?.let { it.copy(holeX = -it.holeX) },
        motion = p.motion?.let { it.copy(from = m(it.from)) },
    )
}

private fun trickNote(t: TrickPlay) = when (t) {
    TrickPlay.HB_PASS -> " The running back throws to your routes."
    TrickPlay.WR_PASS, TrickPlay.DOUBLE_PASS -> " The X receiver throws to your routes."
    TrickPlay.PHILLY_SPECIAL -> " The tight end throws; tap the QB to give him a route."
    TrickPlay.HOOK_AND_LADDER -> " Your first read pitches to the nearest teammate running past."
    TrickPlay.REVERSE, TrickPlay.DOUBLE_REVERSE -> " The Z receiver ends up with the ball."
    else -> ""
}

private fun schemeHelp(s: RunScheme) = when (s) {
    RunScheme.ZONE -> "Zone: the line steps together and the back takes the first crease."
    RunScheme.GAP -> "Gap: down blocks with a puller leading through the hole."
    RunScheme.OUTSIDE -> "Outside: everyone reaches to the edge; speed matters most."
    RunScheme.OPTION -> "Option: the quarterback reads the end and gives or keeps."
    RunScheme.DRAW -> "Draw: looks like a pass, then a delayed handoff. Beats the blitz."
}

@Composable
private fun PlayerJobPanel(
    s: String, label: String, play: CustomOffense,
    onRoute: (RouteDef) -> Unit, onBlock: () -> Unit, onCarry: () -> Unit, onRead: () -> Unit, onDrawTool: () -> Unit, onMotionOff: () -> Unit,
) {
    val route = play.routes[s]
    val start = play.spots.getValue(s)
    val job = when {
        play.run?.carrier == s -> "carries the ball"
        route != null -> "runs a ${CustomPlays.routeName(route, start.x, start.y).lowercase()}" + play.reads.indexOf(s).let { if (it >= 0) ", read #${it + 1}" else "" }
        else -> "blocks"
    }
    Text("${slotName(s, label).uppercase()} · $job", style = FoType.label.copy(color = Fo.Gold))
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        MiniChip("✎ Draw", false, Modifier.weight(1f), onDrawTool)
        MiniChip("Block", route == null && play.run?.carrier != s, Modifier.weight(1f), onBlock)
        MiniChip("Carry ball", play.run?.carrier == s, Modifier.weight(1.2f), onCarry)
        if (route != null && play.run == null) MiniChip(if (play.reads.firstOrNull() == s) "★ 1st read" else "Make 1st read", play.reads.firstOrNull() == s, Modifier.weight(1.3f), onRead)
    }
    if (play.motion?.slot == s) {
        Row(Modifier.padding(top = 4.dp)) { MiniChip("Remove motion", false, Modifier.weight(1f), onMotionOff) }
    }
    Text("Route tree", style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(top = 6.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        routeTree.forEach { r -> MiniChip(r.name, route != null && CustomPlays.routeName(route, start.x, start.y) == r.name, Modifier) { onRoute(r) } }
    }
}

// ---------- defense ----------

/** Zone spots a coach would name, for one-tap placement. x is mirrored to the defender's side. */
private val zonePresets: List<Pair<String, Pt>> = listOf(
    "Deep middle" to Pt(0f, 18f), "Deep half" to Pt(12f, 19f), "Deep third" to Pt(17f, 16f), "Deep quarter" to Pt(7f, 17f),
    "Hook" to Pt(4f, 8f), "Curl" to Pt(9f, 8f), "Flat" to Pt(15f, 4f), "Robber" to Pt(0f, 11f), "Spy / hole" to Pt(0f, 5f),
)

@Composable
fun DefenseEditor(initial: CustomDefense, onSave: (CustomDefense) -> Unit, onCancel: () -> Unit, takenNames: List<String> = emptyList()) {
    var play by remember { mutableStateOf(initial) }
    val undo = remember { mutableStateListOf<CustomDefense>() }
    var sel by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    fun change(n: CustomDefense) { undo.add(play); if (undo.size > 60) undo.removeAt(0); play = n }
    val defPlay = CustomPlays.toDefPlay(play)

    BackHandler { if (play != initial) leaving = true else onCancel() }

    Column(Modifier.fillMaxSize()) {
        EditorTopBar(play.name, defPlay.category.label + " · ${defPlay.rushers.size} rush", onBack = { if (play != initial) leaving = true else onCancel() }, onRename = { renaming = true })
        val curPlay by rememberUpdatedState(play)
        val ghost = remember { PlayArt.offense(Playbook.off("slants"), false) }
        Box(Modifier.fillMaxWidth().aspectRatio(ED_HALF_W * 2 / (ED_MAX_Y - ED_MIN_Y)).background(Color(0xFF13284A))) {
            var dragKey by remember { mutableStateOf<String?>(null) }
            Canvas(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures { o ->
                            val fm = FieldMap(size.width.toFloat(), size.height.toFloat())
                            val at = fm.yd(o)
                            val p = curPlay
                            val byBody = CustomPlays.defenseKeys.minByOrNull { PlayArt.defenseSpot(it).dist(at) }?.takeIf { PlayArt.defenseSpot(it).dist(at) < 2.6f }
                            val byZone = p.zones.entries.filter { p.jobs[it.key] == DefJob.ZONE }.minByOrNull { it.value.dist(at) }?.takeIf { it.value.dist(at) < 3f }?.key
                            sel = byBody ?: byZone
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { o ->
                                val fm = FieldMap(size.width.toFloat(), size.height.toFloat())
                                val at = fm.yd(o)
                                val p = curPlay
                                val byZone = p.zones.entries.filter { p.jobs[it.key] == DefJob.ZONE }.minByOrNull { it.value.dist(at) }?.takeIf { it.value.dist(at) < 3.5f }?.key
                                val byBody = CustomPlays.defenseKeys.filter { p.jobs[it] == DefJob.ZONE }
                                    .minByOrNull { PlayArt.defenseSpot(it).dist(at) }?.takeIf { PlayArt.defenseSpot(it).dist(at) < 2.6f }
                                val k = byZone ?: byBody
                                if (k != null) { undo.add(play); dragKey = k; sel = k }
                            },
                            onDragEnd = { dragKey = null },
                            onDragCancel = { dragKey = null },
                            onDrag = { change, _ ->
                                val k = dragKey ?: return@detectDragGestures
                                val fm = FieldMap(size.width.toFloat(), size.height.toFloat())
                                val at = fm.yd(change.position)
                                val p = curPlay
                                play = p.copy(zones = p.zones + (k to Pt(snap(at.x.coerceIn(-24f, 24f)), snap(at.y.coerceIn(0f, 30f)))))
                            },
                        )
                    },
            ) {
                val fm = FieldMap(size.width, size.height)
                val r = 0.9f * fm.s
                var y = -5f
                while (y <= ED_MAX_Y) { drawLine(Color.White.copy(alpha = 0.08f), fm.px(Pt(-26.6f, y)), fm.px(Pt(26.6f, y)), 1.5f); y += 5f }
                drawLine(Pc.Los.copy(alpha = 0.7f), fm.px(Pt(-26.6f, 0f)), fm.px(Pt(26.6f, 0f)), 3f)
                drawPlayArt(PlayArt.defense(defPlay), ghost, fm::px, r)
                sel?.let { k ->
                    drawCircle(Fo.Gold, r * 1.7f, fm.px(PlayArt.defenseSpot(k)), style = Stroke(4f))
                    play.zones[k]?.takeIf { play.jobs[k] == DefJob.ZONE }?.let { drawCircle(Fo.Gold, r * 1.2f, fm.px(it), style = Stroke(3f)) }
                }
            }
        }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MiniChip("↶ Undo", false, Modifier.weight(1f)) { if (undo.isNotEmpty()) play = undo.removeAt(undo.size - 1) }
                MiniChip("All zone", false, Modifier.weight(1f)) {
                    change(play.copy(jobs = play.jobs.mapValues { (k, j) -> if (j == DefJob.MAN) DefJob.ZONE else j }, zones = CustomPlays.defenseKeys.associateWith { k -> play.zones[k] ?: PlayArt.defenseSpot(k).let { Pt(it.x, it.y + 3f) } }))
                }
                MiniChip("All man", false, Modifier.weight(1f)) {
                    change(play.copy(jobs = play.jobs.mapValues { (k, j) -> if (j == DefJob.ZONE && play.zones[k]?.let { it.y >= 13f } != true) DefJob.MAN else j }))
                }
            }
            Gap(6.dp)
            val s = sel
            if (s == null) {
                Text("Tap a defender to give him a job: rush the passer, drop into a zone, or play man. Drag a zone bubble to move it.", style = FoType.small)
            } else {
                val job = play.jobs[s] ?: DefJob.ZONE
                Text("${defName(s).uppercase()} · ${job.label.lowercase()}", style = FoType.label.copy(color = Fo.Gold))
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DefJob.entries.forEach { j ->
                        MiniChip(if (j == DefJob.RUSH && PlayArt.defenseSpot(s).y > 2f) "Blitz" else j.label, job == j, Modifier.weight(1f)) {
                            val zones = if (j == DefJob.ZONE && play.zones[s] == null) play.zones + (s to PlayArt.defenseSpot(s).let { Pt(it.x, it.y + 3f) }) else play.zones
                            change(play.copy(jobs = play.jobs + (s to j), zones = zones))
                        }
                    }
                }
                when (job) {
                    DefJob.ZONE -> {
                        Text("Zone spot (or drag the bubble)", style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(top = 6.dp))
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val side = PlayArt.defenseSpot(s).x.let { if (it < 0f) -1f else 1f }
                            zonePresets.forEach { (n, pt) -> MiniChip(n, false, Modifier) { change(play.copy(zones = play.zones + (s to Pt(pt.x * side, pt.y)))) } }
                        }
                    }
                    DefJob.MAN -> Text("He locks onto the nearest receiver and follows him wherever he goes.", style = FoType.small, modifier = Modifier.padding(top = 4.dp))
                    DefJob.RUSH -> Text("He attacks the quarterback (or the ball carrier on a run).", style = FoType.small, modifier = Modifier.padding(top = 4.dp))
                }
            }
            Gap(10.dp)
            Text("THE DEFENSE", style = FoType.label)
            val deep = defPlay.zones.values.count { it.deep }
            Text("${defPlay.rushers.size} rush · $deep deep · ${if (defPlay.man) "man coverage" else "zone coverage"}", style = FoType.small)
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val options = listOf<DefCall?>(null) + DefCall.entries
                MiniChip("Call type: ${play.callOverride?.label ?: "${CustomPlays.autoCall(defPlay).label} (auto)"}", play.callOverride != null, Modifier.weight(1f)) {
                    change(play.copy(callOverride = options[(options.indexOf(play.callOverride) + 1) % options.size]))
                }
            }
            Text("Call type decides the look you show before the snap and which tab it sits under on game day.",
                style = FoType.small.copy(fontSize = 12.sp, color = Fo.Muted), modifier = Modifier.padding(top = 2.dp))
            Text("Personnel", style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(top = 6.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MiniChip("Match the offense", play.pkg == null, Modifier) { change(play.copy(pkg = null)) }
                com.pocketcoach.engine.sim.DefPackage.entries.forEach { pk ->
                    MiniChip(pk.short, play.pkg == pk, Modifier) { change(play.copy(pkg = pk)) }
                }
            }
            Text(play.pkg?.blurb ?: "Your staff sends out base, nickel or dime to match the players the offense has on the field.",
                style = FoType.small.copy(fontSize = 12.sp, color = Fo.Muted), modifier = Modifier.padding(top = 2.dp))
            val warn = when {
                defPlay.rushers.size < 3 -> "Fewer than 3 rushers: the quarterback will have all day."
                defPlay.rushers.size > 7 -> "More than 7 rushers leaves almost nobody in coverage."
                else -> null
            }
            warn?.let { Text("• $it", style = FoType.small.copy(color = Fo.Gold), modifier = Modifier.padding(top = 6.dp)) }
            val defProblems = CustomPlays.problems(play)
            defProblems.forEach { Text("• $it", style = FoType.small.copy(color = Fo.Bad), modifier = Modifier.padding(top = 6.dp)) }
            BigButton("Save defense", Modifier.fillMaxWidth().padding(top = 8.dp), gold = true, enabled = defProblems.isEmpty()) { onSave(play) }
            Gap(20.dp)
        }
    }
    if (renaming) NameBuilderDialog(play.name, offense = false, taken = takenNames, onDone = { n -> if (n != null) change(play.copy(name = n)); renaming = false })
    if (leaving) LeaveDialog(onLeave = { leaving = false; onCancel() }, onStay = { leaving = false })
}

private fun defName(k: String) = when (k) {
    "DE_L" -> "Left end"; "DT_L" -> "Left tackle"; "DT_R" -> "Right tackle"; "DE_R" -> "Right end"
    "LB_W" -> "Weak linebacker"; "LB_M" -> "Middle linebacker"; "NB" -> "Nickel"; "CB_L" -> "Left corner"; "CB_R" -> "Right corner"
    "FS" -> "Free safety"; "SS" -> "Strong safety"; else -> k
}

// ---------- shared bits ----------

@Composable
private fun EditorTopBar(name: String, sub: String, onBack: () -> Unit, onRename: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("‹", style = FoType.headline.copy(color = Fo.Gold), modifier = Modifier.width(44.dp).clip(PanelShape).clickable(onClick = onBack).padding(horizontal = 12.dp, vertical = 2.dp))
        Column(Modifier.weight(1f).clip(PanelShape).clickable(onClick = onRename).padding(horizontal = 6.dp, vertical = 2.dp)) {
            Text(name.uppercase() + "  ✎", style = FoType.title.copy(fontSize = 18.sp), maxLines = 1)
            Text(sub, style = FoType.small.copy(fontSize = 12.sp), maxLines = 1)
        }
    }
}

/**
 * Name a play by tapping words (the app never opens the keyboard): a first word, an optional second word and an
 * optional number, with a live preview. A name another play on this side already has gets "(2)" added.
 */
@Composable
private fun NameBuilderDialog(current: String, offense: Boolean, taken: List<String>, onDone: (String?) -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    var second by remember { mutableStateOf<String?>(null) }
    var number by remember { mutableStateOf<Int?>(null) }
    val built = first?.let { PlayNames.unique(PlayNames.build(it, second, number), taken) }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text("Name this play", style = FoType.title) },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                Text((built ?: current).uppercase(), style = FoType.title.copy(fontSize = 18.sp, color = if (built != null) Fo.Text else Fo.Muted), maxLines = 1)
                Text(if (built == null) "Current name. Tap a first word to build a new one." else "New name", style = FoType.small.copy(color = Fo.Muted))
                Gap(8.dp)
                NameWordGrid("FIRST WORD", PlayNames.firstWords(offense), first) { w -> first = if (first == w) null else w }
                Gap(6.dp)
                NameWordGrid("SECOND WORD (OPTIONAL)", PlayNames.secondWords(offense), second) { w -> second = if (second == w) null else w }
                Gap(6.dp)
                Text("NUMBER (OPTIONAL)", style = FoType.label)
                (1..9).chunked(5).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEach { n -> MiniChip("$n", number == n, Modifier.weight(1f)) { number = if (number == n) null else n } }
                        repeat(5 - row.size) { Box(Modifier.weight(1f)) }
                    }
                }
                Gap(8.dp)
                SmallButton("Random name", Modifier.fillMaxWidth()) {
                    val (a, b, n) = PlayNames.randomParts(offense, taken)
                    first = a; second = b; number = n
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onDone(built) }, enabled = built != null) {
                Text("SAVE NAME", style = FoType.label.copy(color = if (built != null) Fo.Gold else Fo.Muted))
            }
        },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text("CANCEL", style = FoType.label) } },
        containerColor = Fo.Card,
    )
}

/** One word list of the name builder: three chips to a row, tap again to clear. */
@Composable
private fun NameWordGrid(label: String, words: List<String>, selected: String?, onPick: (String) -> Unit) {
    Text(label, style = FoType.label)
    words.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            row.forEach { w -> MiniChip(w, selected == w, Modifier.weight(1f)) { onPick(w) } }
            repeat(3 - row.size) { Box(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun LeaveDialog(onLeave: () -> Unit, onStay: () -> Unit) {
    AlertDialog(
        onDismissRequest = onStay,
        title = { Text("Leave without saving?", style = FoType.title) },
        text = { Text("Your changes to this play will be lost.", style = FoType.body) },
        confirmButton = { TextButton(onClick = onStay) { Text("KEEP EDITING", style = FoType.label.copy(color = Fo.Gold)) } },
        dismissButton = { TextButton(onClick = onLeave) { Text("LEAVE", style = FoType.label) } },
        containerColor = Fo.Card,
    )
}

/** Screen wrapper: opens the draft the view model holds and saves it back into the career. */
@Composable
fun PlayEditorScreen(vm: AppViewModel, offense: Boolean) {
    if (offense) {
        val d = vm.draftOffense ?: run { androidx.compose.runtime.LaunchedEffect(Unit) { vm.go(Screen.Playbook) }; return }
        val taken = vm.career?.let { PlayNames.takenOffense(it.customPlays, d.id) } ?: emptyList()
        OffenseEditor(d, onSave = { p -> vm.update { it.customPlays = it.customPlays.save(p) }; vm.draftOffense = null; vm.go(Screen.Playbook) },
            onCancel = { vm.draftOffense = null; vm.go(Screen.Playbook) }, takenNames = taken)
    } else {
        val d = vm.draftDefense ?: run { androidx.compose.runtime.LaunchedEffect(Unit) { vm.go(Screen.Playbook) }; return }
        val taken = vm.career?.let { PlayNames.takenDefense(it.customPlays, d.id) } ?: emptyList()
        DefenseEditor(d, onSave = { p -> vm.update { it.customPlays = it.customPlays.save(p) }; vm.draftDefense = null; vm.go(Screen.Playbook) },
            onCancel = { vm.draftDefense = null; vm.go(Screen.Playbook) }, takenNames = taken)
    }
}

@Suppress("unused")
private fun unusedHeight(m: Modifier) = m.heightIn(min = 1.dp)
