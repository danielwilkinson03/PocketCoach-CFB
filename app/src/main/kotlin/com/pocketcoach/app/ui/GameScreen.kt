package com.pocketcoach.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.sim.Aim
import com.pocketcoach.engine.sim.DefCall
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.Formation
import com.pocketcoach.engine.sim.GameEvent
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.OffConcept
import com.pocketcoach.engine.sim.PatChoice
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayAnim
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.Pt
import com.pocketcoach.engine.sim.SnapOutcome
import com.pocketcoach.engine.sim.Tempo
import com.pocketcoach.engine.sim.TeamSide
import kotlinx.coroutines.delay
import kotlin.math.max

/** One thing to draw on the field: label, offense?, position (yards from the line of scrimmage). */
internal data class Dot(val label: String, val offense: Boolean, val p: Pt, val highlight: Boolean = false)

@Composable
fun GameScreen(vm: AppViewModel) {
    val sim = vm.game ?: return
    val c = vm.career ?: return
    val fast = c.settings.playSpeedFast

    var refresh by remember { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf<Pending?>(null) }
    var anim by remember { mutableStateOf<PlayAnim?>(null) }
    var animBallOn by remember { mutableIntStateOf(25) }
    var animOffense by remember { mutableStateOf(TeamSide.AWAY) }
    var frame by remember { mutableFloatStateOf(0f) }
    var skip by remember { mutableStateOf(false) }
    var lastText by remember { mutableStateOf("Kickoff! Good luck, coach.") }
    val log = remember { mutableStateListOf<String>() }
    var paused by remember { mutableStateOf(false) }
    var playClock by remember { mutableIntStateOf(40) }
    var shownClock by remember { mutableIntStateOf(sim.clock) }
    var aim by remember { mutableStateOf<Aim?>(null) }
    var tempo by remember { mutableStateOf(Tempo.NORMAL) }
    var showMore by remember { mutableStateOf(false) }
    var formation by remember { mutableStateOf<Formation?>(null) }
    var showRead by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var lastPicture by remember { mutableStateOf<List<Dot>>(emptyList()) }
    var pendingPlay by remember { mutableStateOf<SnapOutcome?>(null) }
    var pendingGood by remember { mutableStateOf(false) }

    BackHandler { paused = true }

    fun userGood(o: SnapOutcome, beforeUser: Int, beforeOpp: Int): Boolean {
        val us = sim.score(sim.userSide); val them = sim.score(sim.userSide.other())
        if (us > beforeUser) return true
        if (them > beforeOpp) return false
        return o.offenseBefore != sim.userSide // a turnover is good if the other team had the ball
    }

    fun refreshPending() {
        pending = sim.pending()
        val p = pending
        playClock = if (sim.clockRunning) 40 else 25
        shownClock = sim.clock
        when (p) {
            is Pending.OffenseCall -> lastPicture = p.picture.map { Dot(it.first, it.second, it.third) }
            is Pending.DefenseCall -> lastPicture = p.picture.map { Dot(it.first, it.second, it.third) }
            else -> {}
        }
        refresh++
    }

    /** Handle a finished snap: queue its animation, then show the result. */
    fun handle(o: SnapOutcome, bu: Int, bo: Int) {
        val good = userGood(o, bu, bo)
        if (o.anim != null) {
            animBallOn = o.ballOnBefore
            animOffense = o.offenseBefore
            frame = 0f
            skip = false
            pendingPlay = o
            pendingGood = good
            anim = o.anim
            vm.haptics.snap()
        } else {
            lastText = o.text
            log.add(0, o.text)
            vm.haptics.react(o.events, good)
            refreshPending()
        }
        if (GameEvent.GAME_OVER in o.events || sim.isOver) {
            if (o.anim == null) vm.go(Screen.PostGame)
        }
    }

    fun doSnap(block: () -> SnapOutcome) {
        if (busy) return
        val bu = sim.score(sim.userSide); val bo = sim.score(sim.userSide.other())
        val o = block()
        aim = null
        formation = null
        showMore = false
        handle(o, bu, bo)
    }

    LaunchedEffect(Unit) { refreshPending() }

    // Animation playback.
    LaunchedEffect(anim) {
        val a = anim ?: return@LaunchedEffect
        busy = true
        val speed = if (fast) 2f else 1f
        var start = -1L
        while (true) {
            val now = withFrameNanos { it }
            if (start < 0) start = now
            val t = (now - start) / 1e9f * speed
            frame = t / a.dt
            if (skip || frame >= a.frameCount - 1) break
        }
        frame = (a.frameCount - 1).toFloat()
        delay(350)
        val o = pendingPlay
        if (o != null) {
            lastText = o.text
            log.add(0, o.text)
            vm.haptics.react(o.events, pendingGood)
        }
        anim = null
        pendingPlay = null
        busy = false
        if (sim.isOver) vm.go(Screen.PostGame) else refreshPending()
    }

    // AI-controlled snaps run on their own, a beat apart. HC "watch mode" shows the dots.
    LaunchedEffect(pending, paused, anim, refresh) {
        if (paused || anim != null) return@LaunchedEffect
        if (pending !is Pending.Auto) return@LaunchedEffect
        delay(if (fast) 250 else 550)
        val watch = !sim.userCallsCurrentSide && sim.mode == PlayMode.FULL && c.role == com.pocketcoach.engine.model.Role.HC
        doSnap { sim.simNext(withAnimation = watch) }
    }

    // Real-time play clock and game clock while the user chooses.
    val calling = pending is Pending.OffenseCall || pending is Pending.DefenseCall
    LaunchedEffect(pending, paused, calling, anim, refresh) {
        if (!calling || paused || anim != null) return@LaunchedEffect
        while (true) {
            delay(1000)
            playClock--
            if (sim.clockRunning && shownClock > 0) shownClock--
            if (playClock in 1..5) vm.haptics.heartbeat(playClock <= 2)
            if (sim.clockRunning && shownClock <= 0) {
                doSnap { sim.expireClock() }
                break
            }
            if (playClock <= 0) {
                doSnap { sim.delayOfGame() }
                break
            }
        }
    }

    @Suppress("UNUSED_VARIABLE") val r = refresh

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            ScoreBar(sim, shownClock, if (calling) playClock else null, onPause = { paused = true })
            // Field
            val offInfo = if (anim != null) sim.team(animOffense).info else sim.offenseTeam.info
            val defInfo = if (anim != null) sim.team(animOffense.other()).info else sim.defenseTeam.info
            val dots: List<Dot>
            val ball: Pt?
            val ballOn: Int
            val firstDown: Float?
            val a = anim
            if (a != null) {
                val i = frame.toInt().coerceIn(0, a.frameCount - 1)
                val j = (i + 1).coerceAtMost(a.frameCount - 1)
                val f = frame - i
                dots = a.tracks.map { tr -> Dot(tr.label, tr.offense, lerpPt(tr.points[i], tr.points[j], f), tr.highlight) }
                ball = lerpPt(a.ball[i], a.ball[j], f)
                ballOn = animBallOn
                firstDown = a.firstDownY
            } else {
                dots = if (calling) lastPicture else emptyList()
                ball = Pt(0f, -0.7f)
                ballOn = sim.ballOn
                firstDown = if (sim.goalToGo) null else sim.distance.toFloat()
            }
            Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 8.dp, vertical = 6.dp).clip(RoundedCornerShape(10.dp))) {
                FieldView(dots, ball, ballOn, firstDown, teamColor(offInfo.primaryColor), teamColor(defInfo.primaryColor), offInfo.abbr, defInfo.abbr)
                Text(
                    lastText,
                    style = PcType.bodyStrong.copy(fontSize = 14.sp),
                    modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Pc.NavyDark.copy(alpha = 0.82f)).padding(8.dp),
                    maxLines = 3,
                )
                if (a != null) {
                    Text(
                        "SKIP",
                        style = PcType.label.copy(color = Pc.Gold),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(CardShape).background(Pc.NavyDark.copy(alpha = 0.8f))
                            .clickable { skip = true }.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
            // Bottom panel
            Column(Modifier.fillMaxWidth().heightIn(min = 200.dp).background(Pc.Navy).padding(horizontal = 10.dp, vertical = 6.dp)) {
                if (a != null) Text("…", style = PcType.body) else when (val p = pending) {
                    is Pending.OffenseCall -> {
                        p.advice?.let { AdviceLine(if (c.role == com.pocketcoach.engine.model.Role.HC) "OC" else "HC", it) }
                        if (showRead) ReadLine(p.look.describe().joinToString(" · ")) { showRead = false } else ReadToggle { showRead = true }
                        if (showMore) {
                            FormationPicker(formation) { formation = it }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                                Aim.entries.forEach { a2 -> MiniChip("Aim ${a2.label}", aim == a2, Modifier.weight(1f)) { aim = if (aim == a2) null else a2 } }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 4.dp)) {
                                Tempo.entries.forEach { t -> MiniChip(t.label, tempo == t, Modifier.weight(1f)) { tempo = t } }
                            }
                        }
                        CallGrid(OffConcept.entries.map { it.label }, extra = if (showMore) "Back" else "More") { idx ->
                            if (idx < 0) { showMore = !showMore; return@CallGrid }
                            val concept = OffConcept.entries[idx]
                            val elapsed = (if (sim.clockRunning) 40 else 25) - playClock
                            doSnap { sim.submitOffense(concept, aim, tempo, elapsed, formation) }
                        }
                    }
                    is Pending.DefenseCall -> {
                        p.advice?.let { AdviceLine(if (c.role == com.pocketcoach.engine.model.Role.HC) "DC" else "HC", it) }
                        ReadLine("Offense: ${p.formation.label}") {}
                        val calls = DefCall.entries.filter { it != DefCall.GOAL_LINE || sim.ballOn >= 90 }
                        CallGrid(calls.map { it.label }, extra = null) { idx ->
                            val elapsed = (if (sim.clockRunning) 40 else 25) - playClock
                            doSnap { sim.submitDefense(calls[idx], elapsed) }
                        }
                    }
                    is Pending.FourthDown -> {
                        Text("4TH DOWN DECISION", style = PcType.title.copy(color = Pc.Gold))
                        AdviceLine("Staff", p.advice)
                        Gap(6.dp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BigButton("Go for it", Modifier.weight(1f)) {
                                val o = sim.decideFourth(FourthDownChoice.GO)
                                if (o != null) doSnap { o } else refreshPending()
                            }
                            BigButton("Punt", Modifier.weight(1f)) { doSnap { sim.decideFourth(FourthDownChoice.PUNT)!! } }
                        }
                        Gap(8.dp)
                        BigButton("Field goal", Modifier.fillMaxWidth(), enabled = p.fieldGoalDistance <= 65, sub = "${p.fieldGoalDistance} yards") {
                            doSnap { sim.decideFourth(FourthDownChoice.FIELD_GOAL)!! }
                        }
                    }
                    is Pending.Pat -> {
                        Text("AFTER THE TOUCHDOWN", style = PcType.title.copy(color = Pc.Gold))
                        AdviceLine("Staff", p.advice)
                        Gap(6.dp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BigButton("Kick PAT", Modifier.weight(1f)) { doSnap { sim.decidePat(PatChoice.KICK) } }
                            BigButton("Go for two", Modifier.weight(1f)) { doSnap { sim.decidePat(PatChoice.TWO) } }
                        }
                    }
                    Pending.Auto, null -> {
                        val who = if (sim.userCallsCurrentSide) "Sim is playing a routine stretch…" else if (sim.userOnOffense) "Your offense is on the field (staff calling)…" else "Opponent has the ball…"
                        Text(who.uppercase(), style = PcType.label)
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            log.take(5).forEach { Text("• $it", style = PcType.small, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                    Pending.Over -> {
                        BigButton("Final: see box score", Modifier.fillMaxWidth(), gold = true) { vm.go(Screen.PostGame) }
                    }
                }
                if (c.role == com.pocketcoach.engine.model.Role.HC && !sim.isOver) {
                    val left = sim.timeouts(sim.userSide)
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                        MiniChip("Timeout ($left left)", false, Modifier) {
                            if (left > 0 && sim.clockRunning && sim.callTimeout(sim.userSide)) {
                                lastText = "Timeout, ${sim.team(sim.userSide).info.abbr}. Clock stopped."
                                vm.haptics.tick()
                                refreshPending()
                            }
                        }
                    }
                }
            }
        }
        if (paused) {
            PauseOverlay(
                sim = sim,
                onResume = { paused = false },
                onFullGame = { sim.mode = PlayMode.FULL; paused = false; refreshPending() },
                onSimRest = { paused = false; vm.simRestOfGame() },
            )
        }
    }
}

private fun lerpPt(a: Pt, b: Pt, f: Float) = Pt(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f)

@Composable
internal fun ScoreBar(sim: GameSim, clock: Int, playClock: Int?, onPause: () -> Unit) {
    val home = sim.setup.home.info
    val away = sim.setup.away.info
    Column(Modifier.fillMaxWidth().background(Pc.NavyDark)) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            TeamScore(away.abbr, sim.awayScore, teamColor(away.primaryColor), sim.possession == TeamSide.AWAY, sim.awayTimeouts, Modifier.weight(1f))
            Column(Modifier.padding(horizontal = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(sim.periodText(), style = PcType.label.copy(color = Pc.Text))
                Text(GameSim.fmtClock(clock), style = PcType.title)
            }
            TeamScore(home.abbr, sim.homeScore, teamColor(home.primaryColor), sim.possession == TeamSide.HOME, sim.homeTimeouts, Modifier.weight(1f))
            Box(Modifier.fillMaxHeight().clickable(onClick = onPause).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                Text("❚❚", style = PcType.title)
            }
        }
        Row(Modifier.fillMaxWidth().background(Pc.Gold).padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(sim.situationText(), style = PcType.title.copy(color = Pc.NavyDark, fontSize = 17.sp), modifier = Modifier.weight(1f))
            if (playClock != null) {
                Text(":%02d".format(max(0, playClock)), style = PcType.title.copy(color = if (playClock <= 5) Color(0xFFB0001A) else Pc.NavyDark, fontSize = 17.sp))
            }
        }
    }
}

@Composable
private fun TeamScore(abbr: String, score: Int, color: Color, hasBall: Boolean, timeouts: Int, modifier: Modifier) {
    Row(modifier.fillMaxHeight().background(color).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(abbr + if (hasBall) " ●" else "", style = PcType.title.copy(color = onColor(color), fontSize = 17.sp), maxLines = 1)
            Text("▮".repeat(timeouts), style = PcType.small.copy(color = onColor(color), fontSize = 9.sp))
        }
        Text("$score", style = PcType.score.copy(color = onColor(color)))
    }
}

@Composable
internal fun FieldView(
    dots: List<Dot>, ball: Pt?, ballOn: Int, firstDown: Float?, offColor: Color, defColor: Color, offAbbr: String, defAbbr: String,
) {
    val measurer = rememberTextMeasurer()
    Canvas(Modifier.fillMaxSize().background(Pc.Field)) {
        val scale = size.width / 53.3f
        val losY = size.height * 0.68f
        // Camera follows the ball downfield.
        val visibleUp = losY / scale
        val camY = ball?.let { max(0f, it.y - visibleUp * 0.55f) } ?: 0f
        fun sx(x: Float) = size.width / 2f + x * scale
        fun sy(y: Float) = losY - (y - camY) * scale

        // End zones (absolute 0 = offense's goal line, 100 = the goal they attack).
        val ownGoalY = sy(-ballOn.toFloat())
        val oppGoalY = sy((100 - ballOn).toFloat())
        drawRect(defColor.copy(alpha = 0.55f), Offset(0f, oppGoalY - 10 * scale), Size(size.width, 10 * scale))
        drawRect(offColor.copy(alpha = 0.55f), Offset(0f, ownGoalY), Size(size.width, 10 * scale))
        endZoneText(measurer, defAbbr, oppGoalY - 5 * scale)
        endZoneText(measurer, offAbbr, ownGoalY + 5 * scale)

        // Yard lines every 5, numbers every 10.
        for (abs in 0..100 step 5) {
            val y = sy((abs - ballOn).toFloat())
            if (y < -20 || y > size.height + 20) continue
            drawLine(Color.White.copy(alpha = if (abs % 10 == 0) 0.55f else 0.3f), Offset(0f, y), Offset(size.width, y), strokeWidth = if (abs == 0 || abs == 100) 4f else 2f)
            if (abs % 10 == 0 && abs in 10..90) {
                val n = if (abs <= 50) abs else 100 - abs
                val style = TextStyle(color = Color.White.copy(alpha = 0.5f), fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = Oswald)
                val m = measurer.measure("$n", style)
                drawText(m, topLeft = Offset(8f, y - m.size.height / 2f))
                drawText(m, topLeft = Offset(size.width - m.size.width - 8f, y - m.size.height / 2f))
            }
        }
        // Hash marks.
        for (yd in -ballOn..(100 - ballOn)) {
            val y = sy(yd.toFloat())
            if (y < 0 || y > size.height) continue
            listOf(-3.1f, 3.1f).forEach { hx -> drawLine(Color.White.copy(alpha = 0.25f), Offset(sx(hx) - 4, y), Offset(sx(hx) + 4, y), 2f) }
        }
        // Line of scrimmage and first-down line.
        drawLine(Pc.Los, Offset(0f, sy(0f)), Offset(size.width, sy(0f)), strokeWidth = 5f)
        firstDown?.let { fd -> drawLine(Pc.Gold, Offset(0f, sy(fd)), Offset(size.width, sy(fd)), strokeWidth = 5f) }

        val r = 0.95f * scale
        val labelStyle = TextStyle(fontSize = 8.sp, fontWeight = FontWeight.Bold, fontFamily = Inter)
        for (d in dots) {
            val c = Offset(sx(d.p.x), sy(d.p.y))
            if (d.offense) {
                drawCircle(offColor, radius = if (d.highlight) r * 1.25f else r, center = c)
                drawCircle(Color.White, radius = if (d.highlight) r * 1.25f else r, center = c, style = Stroke(width = if (d.highlight) 4f else 2f))
            } else {
                drawCircle(Color.White, radius = r, center = c)
                drawCircle(defColor, radius = r, center = c, style = Stroke(width = r * 0.55f))
            }
            if (d.label.length <= 2 && (d.offense || d.label != "DL")) {
                val m = measurer.measure(d.label, labelStyle.copy(color = if (d.offense) onColor(offColor) else Pc.NavyDark))
                drawText(m, topLeft = Offset(c.x - m.size.width / 2f, c.y - m.size.height / 2f))
            }
        }
        ball?.let {
            val c = Offset(sx(it.x), sy(it.y))
            drawOval(Color(0xFF8B4A1F), topLeft = Offset(c.x - r * 0.45f, c.y - r * 0.7f), size = Size(r * 0.9f, r * 1.4f))
            drawLine(Color.White, Offset(c.x, c.y - r * 0.35f), Offset(c.x, c.y + r * 0.35f), 2f)
        }
    }
}

private fun DrawScope.endZoneText(measurer: androidx.compose.ui.text.TextMeasurer, text: String, centerY: Float) {
    if (centerY < -40 || centerY > size.height + 40) return
    val m = measurer.measure(text, TextStyle(color = Color.White.copy(alpha = 0.8f), fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = Oswald, letterSpacing = 6.sp))
    drawText(m, topLeft = Offset(size.width / 2f - m.size.width / 2f, centerY - m.size.height / 2f))
}

@Composable
internal fun AdviceLine(who: String, text: String) {
    Text("$who: \"$text\"", style = PcType.small.copy(color = Pc.Gold), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 2.dp))
}

@Composable
internal fun ReadLine(text: String, onHide: () -> Unit) {
    Text(text, style = PcType.small, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable(onClick = onHide).padding(vertical = 2.dp))
}

@Composable
private fun ReadToggle(onShow: () -> Unit) {
    Text("Show pre-snap read", style = PcType.small.copy(color = Pc.Muted), modifier = Modifier.clickable(onClick = onShow).padding(vertical = 2.dp))
}

@Composable
internal fun MiniChip(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 40.dp).clip(CardShape).background(if (selected) Pc.Gold else Pc.Card).clickable(onClick = onClick).padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = PcType.small.copy(color = if (selected) Pc.NavyDark else Pc.Text2, fontWeight = FontWeight.SemiBold), maxLines = 1) }
}

/** Big 2-column grid of play-call buttons. Index -1 is the extra (More) button. */
@Composable
internal fun CallGrid(labels: List<String>, extra: String?, onPick: (Int) -> Unit) {
    val items = labels.mapIndexed { i, l -> i to l } + (if (extra != null) listOf(-1 to extra) else emptyList())
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { (i, l) ->
                    Box(
                        Modifier.weight(1f).height(50.dp).clip(CardShape).background(if (i < 0) Pc.Card else Pc.CardHi).clickable { onPick(i) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(l.uppercase(), style = PcType.title.copy(fontSize = 16.sp, color = if (i < 0) Pc.Gold else Pc.Text), textAlign = TextAlign.Center, maxLines = 1)
                    }
                }
                if (row.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun FormationPicker(selected: Formation?, onPick: (Formation?) -> Unit) {
    Text("Full playbook: pick a formation, then the play.", style = PcType.small, modifier = Modifier.padding(vertical = 2.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 4.dp)) {
        Formation.entries.forEach { f -> MiniChip(f.label.substringBefore(" "), selected == f, Modifier.weight(1f)) { onPick(if (selected == f) null else f) } }
    }
}

@Composable
private fun PauseOverlay(sim: GameSim, onResume: () -> Unit, onFullGame: () -> Unit, onSimRest: () -> Unit) {
    // Pausing hides the field and play menus so it can't be used to study the defense.
    Column(
        Modifier.fillMaxSize().background(Pc.NavyDark).clickable(enabled = false) {}.padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("PAUSED", style = PcType.headline.copy(color = Pc.Gold))
        Text("${sim.setup.away.info.abbr} ${sim.awayScore} · ${sim.setup.home.info.abbr} ${sim.homeScore} · ${sim.periodText()} ${GameSim.fmtClock(sim.clock)}", style = PcType.body)
        Gap(20.dp)
        BigButton("Resume", Modifier.fillMaxWidth(), gold = true, onClick = onResume)
        Gap()
        if (sim.mode == PlayMode.KEY_MOMENTS) {
            BigButton("Switch to full game", Modifier.fillMaxWidth(), onClick = onFullGame)
            Gap()
        }
        BigButton("Sim the rest of the game", Modifier.fillMaxWidth(), onClick = onSimRest)
    }
}
