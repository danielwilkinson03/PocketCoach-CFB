package com.pocketcoach.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import com.pocketcoach.app.AppPrefs
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Side
import com.pocketcoach.engine.model.TeamInfo
import com.pocketcoach.engine.model.Uniform
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.GamePlanPoint
import com.pocketcoach.engine.sim.DefStyle
import com.pocketcoach.engine.sim.FixTarget
import com.pocketcoach.engine.sim.HalftimeChoices
import com.pocketcoach.engine.sim.HalftimeSpeech
import com.pocketcoach.engine.sim.OffStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.pocketcoach.engine.sim.GameEvent
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.HardCountThen
import com.pocketcoach.engine.sim.KickoffChoice
import com.pocketcoach.engine.sim.ReturnCall
import com.pocketcoach.engine.sim.PatChoice
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayAnim
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.Pt
import com.pocketcoach.engine.sim.CallSheets
import com.pocketcoach.engine.sim.SheetSituation
import com.pocketcoach.engine.sim.SnapOutcome
import com.pocketcoach.engine.sim.Tempo
import com.pocketcoach.engine.sim.Sideline
import com.pocketcoach.engine.sim.TeamSide
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max

/** One thing to draw on the field: label, offense?, position (yards from the line of scrimmage). */
internal data class Dot(val label: String, val offense: Boolean, val p: Pt, val highlight: Boolean = false)

@Composable
fun GameScreen(vm: AppViewModel) {
    val sim = vm.game ?: return
    val fast = vm.playFast
    val isHc = vm.userIsHc
    // The call sheet belongs to the career; standalone games don't use it.
    val sheetCareer = if (vm.exhibition == null) vm.career else null

    var refresh by remember { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf<Pending?>(null) }
    var anim by remember { mutableStateOf<PlayAnim?>(null) }
    var animBallOn by remember { mutableIntStateOf(25) }
    var animOffense by remember { mutableStateOf(TeamSide.AWAY) }
    var frame by remember { mutableFloatStateOf(0f) }
    var skip by remember { mutableStateOf(false) }
    var lastText by remember {
        mutableStateOf(
            when {
                sim.setup.start != null && sim.actions.isEmpty() -> "${sim.log.lastOrNull() ?: ""} Your call, coach."
                sim.actions.isNotEmpty() -> "Resuming the game. ${sim.log.lastOrNull() ?: ""}".trim()
                else -> "Kickoff! Good luck, coach."
            }
        )
    }
    val log = remember { mutableStateListOf<String>() }
    /** The stadium PA and radio lines for the last snap, and the first play-by-play record they haven't covered yet. */
    var booth by remember { mutableStateOf<com.pocketcoach.engine.sim.BoothCall?>(null) }
    var boothFrom by remember { mutableIntStateOf(sim.plays.size) }
    fun showBooth() {
        val prefs = vm.prefs
        if (!prefs.paAnnouncer && !prefs.radioCall && prefs.boothVoice == AppPrefs.VOICE_OFF) { boothFrom = sim.plays.size; booth = null; return }
        val c = com.pocketcoach.engine.sim.Broadcast.callFor(sim, boothFrom)
        boothFrom = sim.plays.size
        if (c.pa == null && c.radio == null) return
        booth = c
        when (prefs.boothVoice) {
            AppPrefs.VOICE_PA -> c.pa?.let { vm.announcer.say(it, pa = true) }
            AppPrefs.VOICE_RADIO -> c.radio?.let { vm.announcer.say(it, pa = false) }
        }
    }
    var paused by remember { mutableStateOf(false) }
    /** Which side of the ball the depth chart opens on (from the energy bars), or null for the first you run. */
    var depthStart by remember { mutableStateOf<com.pocketcoach.engine.model.Side?>(null) }
    /** The in-game depth chart, opened from the pause menu (the game stays paused under it). */
    var depthOpen by remember { mutableStateOf(false) }
    var playClock by remember { mutableIntStateOf(40) }
    /** Tempo sticks between snaps (hurry-up stays on until you turn it off). */
    var tempo by remember { mutableStateOf(Tempo.NORMAL) }
    /** Get out / stay in bounds: sticks for the drive, back to Auto when your offense next takes the field. */
    var sideline by remember { mutableStateOf(Sideline.AUTO) }
    var sidelineDrive by remember { mutableIntStateOf(-1) }
    var shownClock by remember { mutableIntStateOf(sim.clock) }
    var showRead by remember { mutableStateOf(true) }
    // Follows the game itself, so halftime also shows after a 4th-down kick ends the half or when a saved game resumes there.
    var halftime by remember { mutableStateOf(sim.atHalftime) }
    // The halftime form's picks live here, not in the overlay: pausing hides the overlay, and coming back must keep
    // the picks and never show the form again once the second half has been started.
    val halftimeForm = remember(sim, halftime) { if (halftime) HalftimeForm(sim) else null }
    var busy by remember { mutableStateOf(false) }
    /** When the last snap the user tapped finished; a queued second tap right after is dropped. */
    var lastUserSnapEnd by remember { mutableLongStateOf(0L) }
    var lastPicture by remember { mutableStateOf<List<Dot>>(emptyList()) }
    var pendingPlay by remember { mutableStateOf<SnapOutcome?>(null) }
    var pendingGood by remember { mutableStateOf(false) }
    // Call grade (Historic Moments and scenarios): worked out in the background while the play runs.
    var grade by remember { mutableStateOf<com.pocketcoach.engine.exhibition.CallGrader.Result?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun gradeCall(work: (com.pocketcoach.engine.sim.GameStart) -> com.pocketcoach.engine.exhibition.CallGrader.Result) {
        if (!vm.gradeCalls || !com.pocketcoach.engine.exhibition.CallGrader.canGrade(sim)) return
        val snap = com.pocketcoach.engine.exhibition.CallGrader.snapshot(sim)
        grade = null
        scope.launch {
            val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { work(snap) }.getOrNull() } ?: return@launch
            grade = r
            vm.addGrade(r)
        }
    }
    /** A play being watched again (instant replay). Clocks stop while it's open. */
    var replayRec by remember { mutableStateOf<com.pocketcoach.engine.sim.PlayRecord?>(null) }
    /** The referee is under the hood with your challenge: clocks stop and nothing can be tapped. */
    var reviewing by remember { mutableStateOf(false) }
    /** "OVERTURNED" / "UPHELD" over the field for a few seconds after a review. */
    var reviewBanner by remember { mutableStateOf<String?>(null) }
    /** The close call you let go without a challenge. */
    var waivedSnap by remember { mutableIntStateOf(-1) }
    /** Plays the user has called since this screen opened (the first-week tour's "read the result" tip waits for one). */
    var userSnaps by remember { mutableIntStateOf(0) }
    // The first-week tour's tip for the call waiting, if any. Clocks stop while it is open.
    val guideSpot: com.pocketcoach.engine.clinic.GuideSpot? = if (paused || replayRec != null || reviewing || anim != null) null
    else if (halftime) com.pocketcoach.engine.clinic.GuideSpot.HALFTIME.takeIf { halftimeForm != null && guideTipAt(vm, it) != null }
    else {
        val call = when (pending) {
            is Pending.OffenseCall -> com.pocketcoach.engine.clinic.GuideSpot.OFFENSE_CALL
            is Pending.DefenseCall -> com.pocketcoach.engine.clinic.GuideSpot.DEFENSE_CALL
            else -> null
        }
        if (call == null) null
        else listOfNotNull(com.pocketcoach.engine.clinic.GuideSpot.AFTER_FIRST_SNAP.takeIf { userSnaps > 0 }, call)
            .firstOrNull { guideTipAt(vm, it) != null }
    }
    val guideOpen = guideSpot != null && guideTipAt(vm, guideSpot) != null
    val frozen = paused || replayRec != null || reviewing || guideOpen

    BackHandler { if (replayRec != null) replayRec = null else if (depthOpen) depthOpen = false else paused = true }

    // Leaving the app (home button, phone locked, a call) pauses the game, so clocks and computer snaps stop.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) paused = true
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // A paused game is quiet: the read-aloud call stops too.
    // Pausing also saves any snaps still waiting for a save (see AppViewModel.recordGame).
    LaunchedEffect(paused) { if (paused) { vm.announcer.stop(); vm.saveGameNow() } }
    // The screen stays on while a game is open.
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false; vm.announcer.stop() }
    }

    fun userGood(o: SnapOutcome, beforeUser: Int, beforeOpp: Int): Boolean {
        val us = sim.score(sim.userSide); val them = sim.score(sim.userSide.other())
        if (us > beforeUser) return true
        if (them > beforeOpp) return false
        return o.offenseBefore != sim.userSide // a turnover is good if the other team had the ball
    }

    fun refreshPending() {
        pending = sim.pending()
        val close = kotlin.math.abs(sim.homeScore - sim.awayScore) <= 8
        vm.sound.situation((if (sim.down == 3) 0.45f else if (sim.down == 4) 0.6f else 0.1f) + (if (sim.quarter >= 4 && close) 0.35f else 0f) + (if (sim.isRedZone) 0.15f else 0f))
        vm.sound.crowdPulse(if (sim.setup.neutralSite) 0.35f else sim.pulse.percent / 100f, homeOffense = sim.possession == TeamSide.HOME)
        if (pending is Pending.OffenseCall && (pending as Pending.OffenseCall).noise >= 0.8f) vm.haptics.crowdRumble((pending as Pending.OffenseCall).noise)
        if (pending is Pending.OffenseCall || pending is Pending.DefenseCall) vm.sound.betweenPlays()
        val p = pending
        playClock = sim.playClockSeconds
        shownClock = sim.clock
        when (p) {
            is Pending.OffenseCall -> lastPicture = p.picture.map { Dot(it.first, it.second, it.third) }
            is Pending.DefenseCall -> lastPicture = p.picture.map { Dot(it.first, it.second, it.third) }
            else -> {}
        }
        halftime = sim.atHalftime
        refresh++
    }

    /** The latest change in the weather, shown over the field for a few plays. */
    var weatherBanner by remember { mutableStateOf<String?>(null) }
    var weatherBannerAt by remember { mutableIntStateOf(0) }
    fun weatherSound() {
        val wx = sim.conditions
        vm.sound.weather(
            if (wx.indoor) 0f else when (wx.sky) { com.pocketcoach.engine.sim.Sky.RAIN -> 0.5f; com.pocketcoach.engine.sim.Sky.DOWNPOUR -> 1f; com.pocketcoach.engine.sim.Sky.SNOW -> 0.12f; else -> 0f },
            if (wx.indoor) 0 else wx.windMph,
        )
    }
    /** Show any weather change since the last play (rain moving in, wind switching). */
    fun showWeatherNews() {
        val news = generateSequence { sim.takeWeatherNews() }.toList()
        if (news.isEmpty()) {
            if (weatherBanner != null && sim.plays.size - weatherBannerAt > 6) weatherBanner = null
            return
        }
        news.forEach { log.add(0, it) }
        weatherBanner = news.last().removePrefix("Weather: ")
        weatherBannerAt = sim.plays.size
        weatherSound()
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
            showWeatherNews()
            showBooth()
            o.review?.let { reviewBanner = if (it.overturned) "OVERTURNED" else "RULING UPHELD" }
            vm.haptics.react(o.events, good)
            vm.sound.react(o.events, good)
            refreshPending()
        }
        if (GameEvent.GAME_OVER in o.events || sim.isOver) {
            if (o.anim == null) vm.go(Screen.PostGame)
        }
    }

    /** True when a user tap should be ignored: a play is running, or it's a queued double tap. */
    fun tapBlocked(): Boolean =
        busy || reviewing || anim != null || android.os.SystemClock.elapsedRealtime() - lastUserSnapEnd < 500

    /** Run one snap. [user] taps are dropped while a play runs or right after the last one (double taps). */
    fun doSnap(user: Boolean = true, block: () -> SnapOutcome) {
        if (busy || (user && tapBlocked())) return
        busy = true
        val wasCall = pending is Pending.OffenseCall || pending is Pending.DefenseCall
        try {
            val bu = sim.score(sim.userSide); val bo = sim.score(sim.userSide.other())
            val o = block()
            // The game wasn't waiting for this input (a stray or repeated tap): nothing happened, just re-read what it wants.
            if (o.ignored) { refreshPending(); return }
            if (user && wasCall) userSnaps++
            vm.recordGame()
            if (sim.atHalftime) halftime = true
            handle(o, bu, bo)
        } finally {
            // With an animation queued, the playback effect clears busy when the play has been shown.
            if (anim == null) busy = false
            if (user) lastUserSnapEnd = android.os.SystemClock.elapsedRealtime()
        }
    }

    /** 4th-down kick choice. As OC it's only a suggestion and the head coach may still go for it. */
    fun fourth(choice: FourthDownChoice) {
        if (tapBlocked()) return
        busy = true
        try {
            val bu = sim.score(sim.userSide); val bo = sim.score(sim.userSide.other())
            val o = sim.decideFourth(choice)
            sim.lastSuggestion?.let { lastText = it }
            vm.recordGame()
            if (sim.atHalftime) halftime = true
            if (o != null && !o.ignored) handle(o, bu, bo) else refreshPending()
        } finally {
            if (anim == null) busy = false
            lastUserSnapEnd = android.os.SystemClock.elapsedRealtime()
        }
    }

    LaunchedEffect(reviewBanner) {
        if (reviewBanner != null) { delay(3500); reviewBanner = null }
    }

    /** Throw the challenge flag on the last play: the game is rebuilt with the review while the referee looks. */
    fun throwFlag() {
        if (tapBlocked() || sim.challengeOffer() == null) return
        reviewing = true
        vm.haptics.flag()
        val before = sim
        scope.launch {
            val t0 = android.os.SystemClock.elapsedRealtime()
            val next = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { before.challenge() }.getOrNull() }
            val wait = 2800 - (android.os.SystemClock.elapsedRealtime() - t0)
            if (wait > 0) delay(wait)
            if (next != null) {
                val rec = next.plays.lastOrNull { it.text.contains("CHALLENGE:") }
                val won = rec != null && GameEvent.OVERTURNED in rec.events
                vm.replaceGame(next)
                lastText = rec?.text ?: next.log.lastOrNull() ?: lastText
                log.add(0, lastText)
                reviewBanner = if (won) "OVERTURNED" else "RULING UPHELD"
                if (won) vm.haptics.kickGood() else vm.haptics.tick()
            }
            reviewing = false
        }
    }

    // Also runs again when a challenge swaps in the rebuilt game.
    LaunchedEffect(sim) {
        weatherSound()
        refreshPending()
    }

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
            showWeatherNews()
            showBooth()
            o.review?.let { reviewBanner = if (it.overturned) "OVERTURNED" else "RULING UPHELD" }
            vm.haptics.react(o.events, pendingGood)
            vm.sound.react(o.events, pendingGood)
        }
        anim = null
        pendingPlay = null
        busy = false
        if (sim.isOver) vm.go(Screen.PostGame) else refreshPending()
    }

    // AI-controlled snaps run on their own, a beat apart. HC "watch mode" shows the dots.
    LaunchedEffect(pending, frozen, anim, refresh, halftime, waivedSnap) {
        if (frozen || anim != null || halftime) return@LaunchedEffect
        if (pending !is Pending.Auto) return@LaunchedEffect
        // A close call you could challenge: give the head coach a few seconds before the next snap.
        sim.challengeOffer()?.takeIf { isHc && it.snapNo != waivedSnap }?.let { o ->
            delay(8000)
            waivedSnap = o.snapNo
            return@LaunchedEffect
        }
        delay(if (fast) 250 else 550)
        // Spring game "Watch it": the user calls neither side whatever his job, so every snap is watched.
        val springWatch = vm.springGame && !sim.callsOffense && !sim.callsDefense
        val watch = !sim.userCallsCurrentSide && sim.mode == PlayMode.FULL && (isHc || springWatch)
        doSnap(user = false) { sim.simNext(withAnimation = watch) }
    }

    // Real-time play clock and game clock while the user chooses.
    val calling = pending is Pending.OffenseCall || pending is Pending.DefenseCall
    LaunchedEffect(pending, frozen, calling, anim, refresh) {
        if (!calling || frozen || anim != null) return@LaunchedEffect
        while (true) {
            delay(1000)
            playClock--
            // The live clock stops on its own at the two-minute timeout.
            if (sim.clockRunning && shownClock > sim.clockFloor()) shownClock--
            if (playClock in 1..5) vm.haptics.heartbeat(playClock <= 2)
            if (sim.clockRunning && shownClock <= 0) {
                doSnap(user = false) { sim.expireClock() }
                break
            }
            if (playClock <= 0) {
                doSnap(user = false) { sim.delayOfGame() }
                break
            }
        }
    }

    @Suppress("UNUSED_VARIABLE") val r = refresh
    // Lined up at the line (a play is called, the snap hasn't happened): changes stay here until the snap.
    val lineUi = if (calling && anim == null) rememberLineUpUi(sim) else null
    // The package the user picked for the defense they lined up in (null = staff matches).
    var linePkg by remember { mutableStateOf<com.pocketcoach.engine.sim.DefPackage?>(null) }

    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val panelMax = callPanelMax(maxHeight)
        Column(Modifier.fillMaxSize()) {
            ScoreBar(sim, shownClock, if (calling) playClock else null, onPause = { paused = true })
            PulseStrip(sim)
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
                dots = if (calling) (lineUi?.dots(sim) ?: lastPicture) else emptyList()
                ball = Pt(0f, -0.7f)
                ballOn = sim.ballOn
                firstDown = if (sim.goalToGo) null else sim.distance.toFloat()
            }
            Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 8.dp, vertical = 6.dp).clip(RoundedCornerShape(10.dp))) {
                val offSide = if (anim != null) animOffense else sim.possession
                FieldView(
                    dots, ball, ballOn, firstDown, teamColor(offInfo.primaryColor), teamColor(defInfo.primaryColor), sim.setup.home.info, offSide == TeamSide.HOME,
                    offKit = sim.kit(offSide), defKit = sim.kit(offSide.other()),
                    art = if (a == null) lineUi?.art(sim) ?: emptyList() else emptyList(),
                )
                WeatherOverlay(sim.conditions)
                weatherBanner?.let { WeatherBanner(it, Modifier.align(Alignment.BottomCenter)) }
                Column(Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
                    Text(
                        lastText,
                        style = PcType.bodyStrong.copy(fontSize = 14.sp),
                        modifier = Modifier.fillMaxWidth().background(Pc.NavyDark.copy(alpha = 0.82f)).padding(8.dp),
                        maxLines = 4,
                    )
                    // The booth: hidden while a play runs, so it never gives the result away.
                    val b = booth
                    if (b != null && a == null) {
                        if (vm.prefs.paAnnouncer) b.pa?.let { BoothLine("PA", it) }
                        if (vm.prefs.radioCall) b.radio?.let { BoothLine("RADIO", it) }
                    }
                }
                if (reviewing || reviewBanner != null) {
                    Column(
                        Modifier.align(Alignment.Center).clip(CardShape).background(Pc.NavyDark.copy(alpha = 0.92f)).border(1.dp, Pc.Gold, CardShape)
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(if (reviewing) "UNDER REVIEW" else reviewBanner ?: "", style = PcType.title.copy(color = Pc.Gold))
                        if (reviewing) Text("The referee is at the replay monitor…", style = PcType.small)
                    }
                }
                grade?.let { gr ->
                    Text(
                        gr.text,
                        style = PcType.small.copy(color = gradeColor(gr.grade)),
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, end = 8.dp, bottom = 64.dp).fillMaxWidth(0.72f).clip(CardShape)
                            .background(Pc.NavyDark.copy(alpha = 0.85f)).padding(horizontal = 10.dp, vertical = 8.dp),
                        maxLines = 2,
                    )
                }
                val lastReplay = if (a == null) sim.plays.lastOrNull { it.kind == com.pocketcoach.engine.sim.PlayKind.SCRIMMAGE || it.kind == com.pocketcoach.engine.sim.PlayKind.PENALTY }?.takeIf { it.canReplay } else null
                if (lastReplay != null && !sim.isOver) {
                    Text(
                        if (lastReplay.highlightScore >= 40) "↺ SLOW-MO REPLAY" else "↺ REPLAY",
                        style = PcType.label.copy(color = Pc.Gold),
                        modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).clip(CardShape).background(Pc.NavyDark.copy(alpha = 0.8f))
                            .clickable { vm.haptics.tick(); replayRec = lastReplay }.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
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
            // Capped so the field always keeps the top of the screen (reading the defense is the point);
            // everything below scrolls inside the panel instead of pushing the field off.
            // Text in the panel stops growing at CALL_PANEL_TEXT_CAP (phone font x game text), so half-width buttons never split words.
            CapTextScale(CALL_PANEL_TEXT_CAP) {
            Column(Modifier.fillMaxWidth().heightIn(min = 200.dp, max = panelMax).background(Pc.Navy).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp)) {
                val offer = if (a == null && !busy && !reviewing && isHc) sim.challengeOffer()?.takeIf { it.snapNo != waivedSnap } else null
                if (offer != null) {
                    val lastPlay = sim.plays.lastOrNull { it.kind == com.pocketcoach.engine.sim.PlayKind.SCRIMMAGE }?.takeIf { it.canReplay }
                    ChallengeCard(offer, onChallenge = { throwFlag() }, onReplay = lastPlay?.let { pl -> { replayRec = pl } }, onLetGo = { waivedSnap = offer.snapNo })
                }
                if (a != null) Text("…", style = PcType.body) else when (val p = pending) {
                    is Pending.OffenseCall -> if (lineUi != null && lineUi.lineUp.offense) {
                        Box(Modifier.crowdShake(p.noise)) { Column {
                            OffenseLineUpPanel(sim, lineUi, p.look.describe().joinToString(" · "), onChanged = { vm.haptics.tick() }) {
                                val elapsed = sim.playClockSeconds - playClock
                                val id = lineUi.playId; val flipped = lineUi.flipped; val t = lineUi.lineUp.tempo
                                gradeCall { snap -> com.pocketcoach.engine.exhibition.CallGrader.gradeOffense(sim, snap, id, flipped, t) }
                                doSnap {
                                    sim.adjustOffense(lineUi.hot)
                                    sim.submitOffense(id, flipped, t, elapsed, sideline)
                                }
                            }
                            // The quarterback's cadence: a hard count on this snap can still be called at the line.
                            HardCountChip(sim.hardCountNext, sim.silentCount && sim.userSide == TeamSide.AWAY && !sim.setup.neutralSite) {
                                sim.setHardCount(!sim.hardCountNext)
                                vm.recordGame()
                                vm.haptics.tick()
                                refresh++
                            }
                        } }
                    } else {
                        p.advice?.let { AdviceLine(if (isHc) "OC" else "HC", it) }
                        BackupsChip(sim) {
                            sim.toggleBackups()
                            vm.recordGame()
                            vm.haptics.tick()
                            refresh++
                        }
                        EnergyStrip(sim, offense = true) { depthStart = com.pocketcoach.engine.model.Side.OFFENSE; paused = true; depthOpen = true }
                        if (sim.userSide == TeamSide.AWAY && !sim.setup.neutralSite) {
                            SilentCountChip(sim.silentCount, p.noise) {
                                sim.setSilentCount(!sim.silentCount)
                                vm.recordGame()
                                vm.haptics.tick()
                                refresh++
                            }
                        }
                        HardCountChip(sim.hardCountNext, sim.silentCount && sim.userSide == TeamSide.AWAY && !sim.setup.neutralSite) {
                            sim.setHardCount(!sim.hardCountNext)
                            vm.recordGame()
                            vm.haptics.tick()
                            refresh++
                        }
                        if (showRead) ReadLine(p.look.describe().joinToString(" · ")) { showRead = false } else ReadToggle { showRead = true }
                        val sit = CallSheets.situation(sim)
                        val elapsedNow = { sim.playClockSeconds - playClock }
                        // Head coach calling his own offense: kick on 1st-3rd down at the end of a half or in overtime.
                        if (sim.earlyFieldGoalOffered()) {
                            BigButton(
                                "Kick field goal", Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                sub = "${sim.fgDistance()} yards · about ${(sim.fgProbability() * 100).toInt()}%" +
                                    if (sim.clockRunning && sim.overtime == 0) " · clock running: the kick team has to hurry on" else "",
                            ) {
                                doSnap { sim.kickFieldGoalEarly(elapsedNow()) }
                            }
                        }
                        if (sidelineDrive != sim.drives.size) { sidelineDrive = sim.drives.size; sideline = Sideline.AUTO }
                        // Calling a play lines everyone up; the snap comes from the line (audibles, hot routes, SNAP).
                        val callOff = { id: String, flipped: Boolean, t: Tempo ->
                            tempo = t
                            if (!tapBlocked() && sim.lineUp(id, flipped, t)) {
                                vm.recordGame()
                                vm.haptics.tick()
                                sim.lineUp?.note?.let { lastText = it }
                                refreshPending()
                            }
                        }
                        if (sheetCareer != null) {
                            CallSheetStrip(sheetOffense(sheetCareer, sit, sim.ballOn >= 85), sit) { id ->
                                // Two-minute calls go at hurry-up tempo, like a real sheet's no-huddle section.
                                callOff(id, false, if (sit == SheetSituation.TWO_MINUTE) Tempo.HURRY else tempo)
                            }
                        }
                        /** A clock tool that stops the clock without a snap: show what happened and wait for the call. */
                        fun clockStop(done: Boolean) {
                            if (!done) return
                            lastText = sim.log.takeLast(2).joinToString(" ")
                            vm.haptics.tick()
                            vm.recordGame()
                            refreshPending()
                            lastUserSnapEnd = android.os.SystemClock.elapsedRealtime()
                        }
                        ClockTools(
                            sim = sim,
                            hc = isHc,
                            sideline = sideline,
                            onSideline = { sideline = it; vm.haptics.tick() },
                            onKneel = { doSnap { sim.submitKneel(elapsedNow()) } },
                            onSpike = { doSnap { sim.submitSpike(elapsedNow()) } },
                            onFakeSpike = { doSnap { sim.submitFakeSpike(elapsedNow()) } },
                            onTimeout = { if (!tapBlocked()) clockStop(sim.callTimeout(sim.userSide)) },
                            onTimeoutAtThree = { if (!tapBlocked()) clockStop(sim.timeoutAtThree()) },
                            onBleed = { if (!tapBlocked()) clockStop(sim.bleedAndTimeout()) },
                            onDelay = { doSnap { sim.takeDelay() } },
                            onHardCount = { then -> doSnap { sim.hardCountThen(then) } },
                        )
                        // The picker lays out its own rows in a Column; the crowd shake only moves it sideways.
                        OffensePicker(
                            modifier = Modifier.crowdShake(p.noise),
                            nearGoal = sim.ballOn >= 85,
                            custom = sim.customOffense,
                            isPinned = { id -> sheetCareer?.let { CallSheets.isPinned(it.callSheet, true, sit, id) } ?: false },
                            onPin = if (sheetCareer == null) null else { id -> pinToSheet(vm, true, sit, id) { lastText = it } },
                            tempo = tempo,
                            onTempo = { tempo = it },
                            byPersonnel = vm.prefs.pickByPersonnel,
                            onByPersonnel = { vm.prefs.savePickByPersonnel(it) },
                            answer = { pers, t -> sim.expectedPackage(pers, t) },
                        ) { play, flipped, t ->
                            callOff(play.id, flipped, t)
                        }
                    }
                    is Pending.DefenseCall -> if (lineUi != null && !lineUi.lineUp.offense) {
                        DefenseLineUpPanel(sim, lineUi, p.formation.label + if (p.flipped) " (strength left)" else "", onChanged = { vm.haptics.tick() }) {
                            val elapsed = sim.playClockSeconds - playClock
                            val id = lineUi.playId
                            gradeCall { snap -> com.pocketcoach.engine.exhibition.CallGrader.gradeDefense(sim, snap, id) }
                            doSnap {
                                sim.adjustDefense(lineUi.adjust)
                                val pkg = linePkg
                                linePkg = null
                                sim.submitDefense(id, elapsed, pkg)
                            }
                        }
                    } else {
                        p.advice?.let { AdviceLine(if (isHc) "DC" else "HC", it) }
                        BackupsChip(sim) {
                            sim.toggleBackups()
                            vm.recordGame()
                            vm.haptics.tick()
                            refresh++
                        }
                        EnergyStrip(sim, offense = false) { depthStart = com.pocketcoach.engine.model.Side.DEFENSE; paused = true; depthOpen = true }
                        ReadLine("Offense shows: ${p.formation.label}${if (p.flipped) " (strength left)" else ""} · ${p.personnel.code} personnel (${p.personnel.label})") {}
                        val sit = CallSheets.situation(sim)
                        val callDef = { id: String, pkg: com.pocketcoach.engine.sim.DefPackage? ->
                            if (!tapBlocked() && sim.lineUp(id)) {
                                linePkg = pkg
                                vm.recordGame()
                                vm.haptics.tick()
                                sim.lineUp?.note?.let { lastText = it }
                                refreshPending()
                            }
                        }
                        if (sheetCareer != null) {
                            CallSheetStrip(sheetDefense(sheetCareer, sit, sim.ballOn >= 90), sit) { id -> callDef(id, null) }
                        }
                        DefensePicker(
                            goalLine = sim.ballOn >= 90,
                            custom = sim.customDefense,
                            isPinned = { id -> sheetCareer?.let { CallSheets.isPinned(it.callSheet, false, sit, id) } ?: false },
                            onPin = if (sheetCareer == null) null else { id -> pinToSheet(vm, false, sit, id) { lastText = it } },
                            byPersonnel = vm.prefs.pickByPersonnel,
                            onByPersonnel = { vm.prefs.savePickByPersonnel(it) },
                            match = p.match,
                            locked = p.locked,
                        ) { def, pkg ->
                            callDef(def.id, pkg)
                        }
                    }
                    is Pending.FourthDown -> FourthDownPanel(
                        sim, p,
                        onChoice = { fourth(it) },
                        onDelay = { doSnap { sim.takeDelay() } },
                        onHardCount = { then -> doSnap { sim.hardCountThen(then) } },
                    )
                    is Pending.Pat -> {
                        Text("AFTER THE TOUCHDOWN", style = PcType.title.copy(color = Pc.Gold))
                        AdviceLine("Staff", p.advice)
                        Gap(6.dp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BigButton("Kick PAT", Modifier.weight(1f)) { doSnap { sim.decidePat(PatChoice.KICK) } }
                            BigButton("Go for two", Modifier.weight(1f)) { doSnap { sim.decidePat(PatChoice.TWO) } }
                        }
                    }
                    is Pending.Kickoff -> {
                        Text("KICKOFF", style = PcType.title.copy(color = Pc.Gold))
                        AdviceLine("Staff", p.advice)
                        Gap(6.dp)
                        KickoffChoice.entries.forEach { k ->
                            BigButton(k.label, Modifier.fillMaxWidth().padding(bottom = 6.dp), sub = k.blurb) { doSnap { sim.decideKickoff(k) } }
                        }
                    }
                    is Pending.PuntReturn -> {
                        Text("PUNT RETURN", style = PcType.title.copy(color = Pc.Gold))
                        AdviceLine("ST", p.advice)
                        Gap(6.dp)
                        ReturnButtons(ReturnCall.forPunt) { c -> doSnap { sim.decideReturn(c) } }
                    }
                    is Pending.KickReturn -> {
                        Text("KICKOFF RETURN", style = PcType.title.copy(color = Pc.Gold))
                        AdviceLine("ST", p.advice)
                        Gap(6.dp)
                        ReturnButtons(ReturnCall.forKickoff) { c -> doSnap { sim.decideReturn(c) } }
                    }
                    is Pending.IceKicker -> {
                        Text("ICE THE KICKER?", style = PcType.title.copy(color = Pc.Gold))
                        Text("${sim.offenseTeam.info.abbr} lines up a ${p.distance}-yard field goal · about ${(p.chance * 100).toInt()}%", style = PcType.small)
                        AdviceLine("Staff", p.advice)
                        Gap(6.dp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BigButton("Call timeout", Modifier.weight(1f), sub = "${sim.timeouts(sim.userSide)} left") { doSnap { sim.decideIce(true) } }
                            BigButton("Let him kick", Modifier.weight(1f), sub = "Keep the timeout") { doSnap { sim.decideIce(false) } }
                        }
                    }
                    Pending.Auto, null -> {
                        val who = if (sim.userCallsCurrentSide) "Sim is playing a routine stretch…" else if (sim.userOnOffense) "Your offense is on the field (staff calling)…" else "Opponent has the ball…"
                        Text(who.uppercase(), style = PcType.label)
                        Column {
                            log.take(5).forEach { Text("• $it", style = PcType.small, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                    Pending.Over -> {
                        BigButton("Final: see box score", Modifier.fillMaxWidth(), gold = true) { vm.go(Screen.PostGame) }
                    }
                }
                // On offense the timeout sits in the clock tools instead, except once lined up (the clock tools are hidden then).
                val linedUpOnOffense = pending is Pending.OffenseCall && lineUi != null && lineUi.lineUp.offense
                if (isHc && !sim.isOver && (pending !is Pending.OffenseCall || linedUpOnOffense)) {
                    val left = sim.timeouts(sim.userSide)
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                        MiniChip("Timeout ($left left)", false, Modifier) {
                            // Not while a play is running: the clock is only stopped between snaps.
                            if (!busy && anim == null && left > 0 && (sim.clockRunning || calling) && sim.callTimeout(sim.userSide)) {
                                lastText = "Timeout, ${sim.team(sim.userSide).info.abbr}. Clock stopped."
                                vm.haptics.tick()
                                vm.recordGame()
                                refreshPending()
                            }
                        }
                    }
                }
            }
            }
        }
        if (halftime && !paused && anim == null && halftimeForm != null) {
            HalftimeOverlay(
                sim, isHc, halftimeForm,
                onApply = { off, def, plan, matchups, choices ->
                    sim.halftimeChanges(off, def, plan, matchups, choices)
                    vm.recordGame()
                },
                onDone = {
                    halftime = false
                    refreshPending()
                },
            )
        }
        if (paused) {
            PauseOverlay(
                sim = sim,
                onReplay = { replayRec = it },
                onResume = { paused = false },
                onFullGame = { sim.changeMode(PlayMode.FULL); vm.recordGame(); paused = false; refreshPending() },
                onSimRest = { paused = false; vm.simRestOfGame() },
                onQuit = if (vm.exhibition != null) ({ paused = false; vm.quitExhibition() }) else if (vm.springGame) ({ paused = false; vm.quitSpringGame() }) else null,
                quitLabel = if (vm.springGame) "Leave the spring game" else "Quit to menu",
                onDepth = { depthStart = null; depthOpen = true },
            )
            if (depthOpen) {
                GameDepthOverlay(sim, depthStart, onChanged = { vm.recordGame() }, onClose = { depthOpen = false; refresh++ })
            }
        }
        GuideOverlay(vm, guideSpot)
        replayRec?.let { r ->
            val id = vm.clipIdOf(r)
            @Suppress("UNUSED_VARIABLE") val v = vm.version
            replayItemOf(r, sim, null, id)?.let { item ->
                ReplayViewer(item, starred = if (vm.noHighlights) null else vm.isSaved(id), onStar = { vm.clipOf(r)?.let { vm.saveHighlight(it) } }, onClose = { replayRec = null }, startSpeed = if (r.highlightScore >= 40) 0.5f else 1f)
            }
        }
    }
}

/**
 * The score bar and pulse strip are a fixed TV graphic: their text grows with the phone's font size only up to this
 * much, so the largest settings can't push the score and clock out of the bar or squeeze the field away.
 */
internal const val SCORE_BAR_TEXT_CAP = 1.15f

/** Largest text scale in the call panel: the game's Largest text (130%) always fits, beyond that it stops growing. */
internal const val CALL_PANEL_TEXT_CAP = 1.45f

/** Draws [content] with the text size (phone font size times the game's text size) capped at [max]. */
@Composable
internal fun CapTextScale(max: Float, content: @Composable () -> Unit) {
    val d = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, minOf(d.fontScale, max)),
        content = content,
    )
}

/** The call panel's share of the game screen: the field keeps the rest (at least about a third on any phone). */
internal const val CALL_PANEL_SHARE = 0.64f

/** Tallest the call panel may be on a screen [screenHeight] tall. */
internal fun callPanelMax(screenHeight: androidx.compose.ui.unit.Dp): androidx.compose.ui.unit.Dp =
    maxOf(200.dp, screenHeight * CALL_PANEL_SHARE)

/**
 * A close call went against you and the booth didn't stop the game: throw the challenge flag before the next snap.
 * Real 2026 college rules: it takes a timeout, which you keep if the call is overturned.
 */
@Composable
private fun ChallengeCard(o: com.pocketcoach.engine.sim.ChallengeOffer, onChallenge: () -> Unit, onReplay: (() -> Unit)?, onLetGo: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(CardShape).background(Pc.NavyDark).border(1.dp, Pc.Gold, CardShape).padding(10.dp),
    ) {
        Text("CLOSE CALL · ${o.kind.label.uppercase()}", style = PcType.label.copy(color = Pc.Gold))
        Text("Ruled ${o.ruled} on the field. You want ${o.wanted}.", style = PcType.small)
        Text(o.hint, style = PcType.small.copy(color = Pc.Text2), modifier = Modifier.padding(top = 2.dp))
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigButton("Challenge", Modifier.weight(1.3f), gold = true,
                sub = "${o.challengesLeft} left · a timeout if it stands") { onChallenge() }
            if (onReplay != null) BigButton("Watch replay", Modifier.weight(1f)) { onReplay() }
            BigButton("Let it go", Modifier.weight(0.9f)) { onLetGo() }
        }
    }
}

/**
 * The clock menu above the play picker, one row you can swipe sideways: only the tools that are legal and make
 * sense right now show. Below it, the ball carrier's sideline plan (sticks for the drive). Snap timing (no-huddle,
 * huddle, snap at :03) is the tempo row in the picker. The early field goal button sits just above.
 */
@Composable
internal fun ClockTools(
    sim: GameSim, hc: Boolean, sideline: Sideline, onSideline: (Sideline) -> Unit,
    onKneel: () -> Unit, onSpike: () -> Unit, onFakeSpike: () -> Unit, onTimeout: () -> Unit,
    onTimeoutAtThree: () -> Unit, onBleed: () -> Unit, onDelay: () -> Unit, onHardCount: (HardCountThen) -> Unit,
) {
    if (!sim.atScrimmage) return
    val victory = sim.kneelEndsIt && sim.score(sim.possession) > sim.score(sim.possession.other())
    if (victory) {
        Text("Victory formation: kneeling on every down runs out the clock.", style = PcType.small.copy(color = Pc.Gold), modifier = Modifier.padding(bottom = 2.dp))
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("CLOCK", style = PcType.label.copy(fontSize = 12.sp), modifier = Modifier.padding(end = 2.dp))
        if (sim.canSpike) MiniChip("Spike", false, Modifier) { onSpike() }
        if (sim.canBleed) MiniChip("Run to :03 + TO", false, Modifier) { onBleed() }
        if (hc && sim.timeouts(sim.userSide) > 0) MiniChip("Timeout (${sim.timeouts(sim.userSide)})", false, Modifier) { onTimeout() }
        if (sim.canTimeoutAtThree) MiniChip("Play clock :03 + TO", false, Modifier) { onTimeoutAtThree() }
        if (sim.canSpike) MiniChip("Fake spike", false, Modifier) { onFakeSpike() }
        MiniChip(if (victory) "🏁 Kneel" else "Kneel", victory, Modifier) { onKneel() }
        if (sim.canTakeDelay) MiniChip("Take delay (−5)", false, Modifier) { onDelay() }
        if (sim.canHardCountTimeout) MiniChip("Hard count + TO", false, Modifier) { onHardCount(HardCountThen.TIMEOUT) }
        if (sim.canHardCountDelay) MiniChip("Hard count + delay", false, Modifier) { onHardCount(HardCountThen.DELAY) }
    }
    // Scrolls sideways like the clock row, so big text never squeezes the chips into a letter per line.
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("BALL CARRIER", style = PcType.label.copy(fontSize = 12.sp), modifier = Modifier.padding(end = 2.dp))
        Sideline.entries.forEach { s -> MiniChip(s.label, sideline == s, Modifier.widthIn(min = 76.dp)) { onSideline(s) } }
    }
}

/**
 * The 4th-down decision: go, punt (pooch and coffin corner past midfield), field goal, a delay first, a hard count,
 * or a fake. Its own composable so the build server can draw it (see ScreenshotTest).
 */
@Composable
internal fun FourthDownPanel(
    sim: GameSim,
    p: Pending.FourthDown,
    onChoice: (FourthDownChoice) -> Unit,
    onDelay: () -> Unit,
    onHardCount: (HardCountThen) -> Unit,
) {
    Text(if (p.suggestOnly) "4TH DOWN: YOUR SUGGESTION" else "4TH DOWN DECISION", style = PcType.title.copy(color = Pc.Gold))
    AdviceLine(if (p.suggestOnly) "HC" else "Staff", p.advice)
    Gap(6.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // Same path as the kicks: the score is read before the play, so the crowd and buzz react to it.
        BigButton("Go for it", Modifier.weight(1f)) { onChoice(FourthDownChoice.GO) }
        BigButton("Punt", Modifier.weight(1f)) { onChoice(FourthDownChoice.PUNT) }
    }
    // Past midfield a full punt sails into the end zone: offer the pooch and the coffin corner.
    if (sim.ballOn >= 45) {
        Gap(8.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigButton("Pooch punt", Modifier.weight(1f), sub = "High and short, pin them deep") { onChoice(FourthDownChoice.POOCH_PUNT) }
            BigButton("Coffin corner", Modifier.weight(1f), sub = "Out of bounds inside the 10") { onChoice(FourthDownChoice.COFFIN_CORNER) }
        }
    }
    Gap(8.dp)
    BigButton("Field goal", Modifier.fillMaxWidth(), enabled = p.fieldGoalDistance <= GameSim.MAX_FIELD_GOAL, sub = "${p.fieldGoalDistance} yards · about ${(sim.fgProbability() * 100).toInt()}%") {
        onChoice(FourthDownChoice.FIELD_GOAL)
    }
    if (sim.canTakeDelay && !p.suggestOnly) {
        Gap(8.dp)
        BigButton("Take a delay first", Modifier.fillMaxWidth(), sub = "Burns the play clock and backs you up 5 yards: room for the punter. Then you decide again.") {
            onDelay()
        }
    }
    if (!p.suggestOnly && (sim.canHardCountTimeout || sim.canHardCountDelay)) {
        Gap(8.dp)
        Text("TRY TO DRAW THEM OFFSIDE (ABOUT ${(sim.hardCountOdds() * 100).roundToInt().coerceAtLeast(1)}% THEY JUMP)", style = PcType.label)
        Gap(4.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (sim.canHardCountTimeout) BigButton("Hard count, then timeout", Modifier.weight(1f), sub = "Keeps the yards if they don't bite") {
                onHardCount(HardCountThen.TIMEOUT)
            }
            if (sim.canHardCountDelay) BigButton("Hard count, then delay", Modifier.weight(1f), sub = "Back 5 yards if they don't bite") {
                onHardCount(HardCountThen.DELAY)
            }
        }
    }
    Gap(8.dp)
    Text("OR FAKE IT", style = PcType.label)
    Gap(4.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BigButton("Fake punt", Modifier.weight(1f), sub = "Run or pass") { onChoice(FourthDownChoice.FAKE_PUNT) }
        BigButton("Fake field goal", Modifier.weight(1f), enabled = p.fieldGoalDistance <= 55, sub = "Holder runs or throws") {
            onChoice(FourthDownChoice.FAKE_FIELD_GOAL)
        }
    }
}

/** Pin or unpin a play on the call sheet mid-game (the save keeps it). */
private fun pinToSheet(vm: AppViewModel, offense: Boolean, s: SheetSituation, id: String, say: (String) -> Unit) {
    var ok = true
    var nowPinned = false
    vm.update { ok = CallSheets.toggle(it.callSheet, offense, s, id); nowPinned = CallSheets.isPinned(it.callSheet, offense, s, id) }
    vm.haptics.tick()
    say(if (!ok) "Your ${s.short} box is full. Remove a play first." else if (nowPinned) "Pinned to your call sheet for ${s.short}." else "Removed from your call sheet.")
}

private fun lerpPt(a: Pt, b: Pt, f: Float) = Pt(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f)

@Composable
internal fun ScoreBar(sim: GameSim, clock: Int, playClock: Int?, onPause: () -> Unit) = CapTextScale(SCORE_BAR_TEXT_CAP) {
    val home = sim.setup.home.info
    val away = sim.setup.away.info
    Column(Modifier.fillMaxWidth().background(Pc.NavyDark)) {
        Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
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

/** Field turf: the home stadium's painted color from the data pack (a famous few), otherwise green. */
private fun turfFor(home: TeamInfo): Color =
    DataPackLoader.venue(home.stadium, home.city)?.turfColor?.let { hex ->
        runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrNull()
    } ?: Pc.Field

@Composable
internal fun FieldView(
    dots: List<Dot>, ball: Pt?, ballOn: Int, firstDown: Float?, offColor: Color, defColor: Color, home: TeamInfo, homeOnOffense: Boolean,
    /** What each side wears; null draws the plain team-color dots (clinic pictures, older saved highlights). */
    offKit: Uniform? = null,
    defKit: Uniform? = null,
    /** Play art drawn on the field under the dots (your routes while lined up at the line). */
    art: List<com.pocketcoach.engine.sim.ArtLine> = emptyList(),
) {
    val measurer = rememberTextMeasurer()
    val logo = remember(home.id) { Logos.forTeam(home, onDark = false) ?: Logos.forTeam(home) }
    val homeColor = teamColor(home.primaryColor)
    val homeAlt = teamColor(home.secondaryColor)
    Canvas(Modifier.fillMaxSize().background(turfFor(home))) {
        val scale = size.width / 53.3f
        val losY = size.height * 0.68f
        // Camera follows the ball downfield.
        val visibleUp = losY / scale
        val camY = ball?.let { max(0f, it.y - visibleUp * 0.55f) } ?: 0f
        fun sx(x: Float) = size.width / 2f + x * scale
        fun sy(y: Float) = losY - (y - camY) * scale
        // Absolute yard (0 = offense's own goal line) to screen y.
        fun ay(abs: Float) = sy(abs - ballOn)

        // The home team's field: both end zones in their colors, school name and nickname painted in.
        val ownGoalY = ay(0f)
        val oppGoalY = ay(100f)
        drawRect(homeColor, Offset(0f, oppGoalY - 10 * scale), Size(size.width, 10 * scale))
        drawRect(homeColor, Offset(0f, ownGoalY), Size(size.width, 10 * scale))
        val topText = if (homeOnOffense) home.nickname else home.school
        val bottomText = if (homeOnOffense) home.school else home.nickname
        endZoneText(measurer, topText.uppercase(), oppGoalY - 5 * scale, if (homeAlt == homeColor) Color.White else homeAlt)
        endZoneText(measurer, bottomText.uppercase(), ownGoalY + 5 * scale, if (homeAlt == homeColor) Color.White else homeAlt)

        // Midfield logo.
        val midY = ay(50f)
        if (logo != null && midY > -10 * scale && midY < size.height + 10 * scale) {
            val w = (13 * scale).toInt()
            val h = (w * logo.height / logo.width.toFloat()).toInt()
            drawImage(logo, dstOffset = IntOffset((size.width / 2 - w / 2).toInt(), (midY - h / 2).toInt()), dstSize = IntSize(w, h), alpha = 0.85f)
        }

        // Yard lines every 5, numbers every 10.
        for (abs in 0..100 step 5) {
            val y = ay(abs.toFloat())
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
        // Hash marks (college hashes are 40 feet apart: 6.7 yards from the middle).
        for (yd in 1..99) {
            val y = ay(yd.toFloat())
            if (y < 0 || y > size.height) continue
            listOf(-6.7f, 6.7f).forEach { hx -> drawLine(Color.White.copy(alpha = 0.25f), Offset(sx(hx) - 4, y), Offset(sx(hx) + 4, y), 2f) }
            drawLine(Color.White.copy(alpha = 0.2f), Offset(0f, y), Offset(6f, y), 2f)
            drawLine(Color.White.copy(alpha = 0.2f), Offset(size.width - 6f, y), Offset(size.width, y), 2f)
        }
        // Line of scrimmage and first-down line.
        drawLine(Pc.Los, Offset(0f, sy(0f)), Offset(size.width, sy(0f)), strokeWidth = 5f)
        firstDown?.let { fd -> drawLine(Pc.Gold, Offset(0f, sy(fd)), Offset(size.width, sy(fd)), strokeWidth = 5f) }

        val r = 0.95f * scale
        if (art.isNotEmpty()) drawPlayArt(art, emptyList(), { pt -> Offset(sx(pt.x), sy(pt.y)) }, r * 0.7f)
        val labelStyle = TextStyle(fontSize = 8.sp, fontWeight = FontWeight.Bold, fontFamily = Inter)
        for (d in dots) {
            val c = Offset(sx(d.p.x), sy(d.p.y))
            val kit = if (d.offense) offKit else defKit
            if (kit != null) {
                // The player in uniform: jersey fill, helmet-color ring, a thin edge so every look reads on the turf.
                val rad = if (d.highlight) r * 1.25f else r
                drawCircle(kitColor(kit.jersey), radius = rad, center = c)
                drawCircle(kitColor(kit.helmet), radius = rad - r * 0.14f, center = c, style = Stroke(width = r * 0.28f))
                kit.stripe?.let { st -> drawLine(kitColor(st), Offset(c.x, c.y - rad + 1f), Offset(c.x, c.y - rad + r * 0.3f), strokeWidth = r * 0.16f) }
                drawCircle(if (kit.light) Pc.NavyDark.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.8f), radius = rad + 1f, center = c, style = Stroke(width = 1.5f))
                if (d.highlight) drawCircle(Pc.Gold, radius = rad + 3f, center = c, style = Stroke(width = 3f))
                if (d.label.length <= 2 && (d.offense || d.label != "DL")) {
                    val m = measurer.measure(d.label, labelStyle.copy(color = kitNumbers(kit)))
                    drawText(m, topLeft = Offset(c.x - m.size.width / 2f, c.y - m.size.height / 2f))
                }
                continue
            }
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

private fun kitColor(rgb: Int) = Color(0xFF000000.toInt() or rgb)

/** The jersey's number color, or white/navy when the real one would be hard to read at dot size. */
internal fun kitNumbers(kit: Uniform): Color =
    if (com.pocketcoach.engine.model.TeamTheme.contrast(kit.numbers, kit.jersey) >= 2.4) kitColor(kit.numbers) else onColor(kitColor(kit.jersey))

/** What each team wears in this game (the usual sets for games set up without a pick). */
internal fun GameSim.kits(): com.pocketcoach.engine.model.UniformMatchup =
    setup.uniforms ?: com.pocketcoach.engine.model.Uniforms.matchup(setup.home.info, setup.away.info, setup.seed)

internal fun GameSim.kit(side: TeamSide): Uniform = kits().let { if (side == TeamSide.HOME) it.home else it.away }

private fun DrawScope.endZoneText(measurer: androidx.compose.ui.text.TextMeasurer, text: String, centerY: Float, color: Color = Color.White) {
    if (centerY < -40 || centerY > size.height + 40) return
    val m = measurer.measure(text, TextStyle(color = color.copy(alpha = 0.9f), fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = Oswald, letterSpacing = 6.sp))
    drawText(m, topLeft = Offset(size.width / 2f - m.size.width / 2f, centerY - m.size.height / 2f))
}

@Composable
internal fun AdviceLine(who: String, text: String) {
    Text("$who: \"$text\"", style = PcType.small.copy(color = Pc.Gold), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 2.dp))
}

@Composable
internal fun ReadLine(text: String, onHide: () -> Unit) {
    Text(text, style = PcType.small, maxLines = 2, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onHide).wrapContentHeight(Alignment.CenterVertically).padding(vertical = 2.dp))
}

@Composable
internal fun ReadToggle(onShow: () -> Unit) {
    Text("Show pre-snap read", style = PcType.small.copy(color = Pc.Muted),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onShow).wrapContentHeight(Alignment.CenterVertically).padding(vertical = 2.dp))
}

@Composable
internal fun MiniChip(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    if (LocalStudio.current) {
        // Front Office filter chip: outlined, selected one filled light.
        Box(
            // The touch area is 48 dp tall (style-guide minimum); the drawn chip stays 36 dp.
            modifier.clickable(onClick = onClick).padding(vertical = 6.dp).heightIn(min = 36.dp).clip(PanelShape).background(if (selected) Fo.Text else Fo.Navy)
                .border(1.dp, if (selected) Fo.Text else Fo.Line, PanelShape).padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) { Text(text, style = FoType.small.copy(color = if (selected) Fo.Navy else Fo.Text2, fontWeight = FontWeight.Medium), maxLines = 1) }
        return
    }
    Box(
        modifier.heightIn(min = 40.dp).clip(CardShape).background(if (selected) Pc.Gold else Pc.Card).clickable(onClick = onClick).padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = PcType.small.copy(color = if (selected) Pc.NavyDark else Pc.Text2, fontWeight = FontWeight.SemiBold),
        // Two lines so labels still fit at the Largest text size instead of being cut off.
        maxLines = 2, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 4.dp)) }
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
private fun PauseOverlay(sim: GameSim, onReplay: (com.pocketcoach.engine.sim.PlayRecord) -> Unit, onResume: () -> Unit, onFullGame: () -> Unit, onSimRest: () -> Unit, onQuit: (() -> Unit)? = null, onDepth: () -> Unit = {}, quitLabel: String = "Quit to menu") {
    // Pausing hides the field and play menus so it can't be used to study the defense.
    var tab by remember { mutableStateOf<StatsTab?>(null) }
    Column(Modifier.fillMaxSize().background(Pc.NavyDark).clickable(enabled = false) {}.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text("PAUSED", style = PcType.headline.copy(color = Pc.Gold))
        Text("${sim.setup.away.info.abbr} ${sim.awayScore} · ${sim.setup.home.info.abbr} ${sim.homeScore} · ${sim.periodText()} ${GameSim.fmtClock(sim.clock)}", style = PcType.body)
        Gap(8.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("Menu", Modifier.weight(0.8f), selected = tab == null) { tab = null }
            StatsTab.entries.forEach { t -> SmallButton(t.label, Modifier.weight(1f), selected = t == tab) { tab = t } }
        }
        Gap(8.dp)
        val t = tab
        if (t == null) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                BigButton("Resume", Modifier.fillMaxWidth(), gold = true, onClick = onResume)
                Gap()
                if (sim.mode == PlayMode.KEY_MOMENTS) {
                    BigButton("Switch to full game", Modifier.fillMaxWidth(), onClick = onFullGame)
                    Gap()
                }
                if (sim.userDepthSides.isNotEmpty() && !sim.isOver) {
                    val resting = sim.userRestingSides().isNotEmpty()
                    BigButton("Depth chart, rotation & subs", Modifier.fillMaxWidth(), sub = if (resting) "Your backups are in" else "Change who plays and how they rotate", onClick = onDepth)
                    Gap()
                }
                BigButton("Sim the rest of the game", Modifier.fillMaxWidth(), onClick = onSimRest)
                if (onQuit != null) {
                    Gap()
                    var sure by remember { mutableStateOf(false) }
                    BigButton(if (sure) "Tap again to quit" else quitLabel, Modifier.fillMaxWidth(), sub = if (sure) "This game won't be saved" else null) {
                        if (sure) onQuit() else sure = true
                    }
                }
                Gap()
                Text("Box score, play-by-play, the drive chart and your live win chance are in the tabs above. Tap any play with ▶ to watch it again.", style = PcType.small.copy(color = Pc.Muted))
            }
        } else {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                GameStats(sim, t, onReplay)
                Gap(12.dp)
            }
            Gap(8.dp)
            BigButton("Resume", Modifier.fillMaxWidth(), gold = true, onClick = onResume)
        }
    }
}

/**
 * The halftime form's picks and whether they were applied, held by the game screen for one halftime so a pause
 * (which hides the overlay) keeps them, and an applied halftime shows only its result when the game comes back.
 */
internal class HalftimeForm(sim: GameSim) {
    val matchups = mutableStateListOf<com.pocketcoach.engine.sim.MatchupAdjustment>().apply { addAll(sim.team(sim.userSide).liveMatchups) }
    var off by mutableStateOf(sim.callsOffense)
    var def by mutableStateOf(sim.callsDefense)
    val plan = mutableStateListOf<GamePlanPoint>().apply { addAll(sim.team(sim.userSide).gamePlan) }
    val scope = sim.halftimeScope()
    var speech by mutableStateOf(HalftimeSpeech.NONE)
    var fix by mutableStateOf<FixTarget?>(null)
    // The staff's halftime suggestions come preselected.
    var offStyle by mutableStateOf(sim.team(sim.userSide).offStyle)
    var defStyle by mutableStateOf(sim.team(sim.userSide).defStyle)
    /** "Start the second half" was tapped: the changes are in the game and must not be applied again. */
    var applied by mutableStateOf(false)
    var result by mutableStateOf<String?>(null)
}

@Composable
internal fun HalftimeOverlay(
    sim: GameSim,
    isHc: Boolean,
    form: HalftimeForm,
    onApply: (Boolean, Boolean, Set<GamePlanPoint>, Set<com.pocketcoach.engine.sim.MatchupAdjustment>, HalftimeChoices) -> Unit,
    onDone: () -> Unit,
) {
    val matchups = form.matchups
    // The sides you run: both as head coach, otherwise the side you call.
    val mySides = buildList {
        if (isHc || sim.callsOffense) add(com.pocketcoach.engine.model.Side.OFFENSE)
        if (isHc || sim.callsDefense) add(com.pocketcoach.engine.model.Side.DEFENSE)
    }
    val plan = form.plan
    val me = sim.team(sim.userSide)
    val scope = form.scope
    val result = form.result
    val us = me.info
    val them = sim.team(sim.userSide.other())
    val stUs = sim.stats(sim.userSide)
    val stThem = sim.stats(sim.userSide.other())
    Column(
        Modifier.fillMaxSize().background(Pc.NavyDark).clickable(enabled = false) {}.verticalScroll(rememberScrollState()).padding(20.dp),
    ) {
        Text("HALFTIME", style = PcType.headline.copy(color = Pc.Gold))
        Text("${us.abbr} ${sim.score(sim.userSide)} · ${them.info.abbr} ${sim.score(sim.userSide.other())}", style = PcType.title)
        Gap(6.dp)
        KeyValue("Total yards", "${stUs.totalYds} - ${stThem.totalYds}")
        KeyValue("Rushing / passing", "${stUs.rushYds} / ${stUs.passYds}  ·  ${stThem.rushYds} / ${stThem.passYds}")
        KeyValue("Turnovers", "${stUs.turnovers} - ${stThem.turnovers}")
        KeyValue("Locker room", when { me.chemistry > 0 -> "Close-knit"; me.chemistry < 0 -> "Fractured"; else -> "Steady" })
        val r = result
        if (form.applied && r == null) {
            // Applied with nothing to read: the game is moving on.
            BigButton("Take the field", Modifier.fillMaxWidth(), gold = true, onClick = onDone)
            return@Column
        }
        if (r != null) {
            SectionLabel("Locker room")
            Text(r, style = PcType.body)
            Gap(16.dp)
            BigButton("Take the field", Modifier.fillMaxWidth(), gold = true, onClick = onDone)
            return@Column
        }
        if (sim.setup.scouting) {
            Gap(10.dp)
            SelfScoutCard(remember { com.pocketcoach.engine.sim.SelfScout.report(sim) })
        }
        // Only when the head coach makes the game's calls: in a watched spring game nobody's chair can change.
        if (isHc && sim.setup.userBigDecisions) {
            SectionLabel("Who calls the plays in the second half")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton(if (form.off) "You call offense" else "OC calls offense", Modifier.weight(1f), selected = form.off) { form.off = !form.off }
                SmallButton(if (form.def) "You call defense" else "DC calls defense", Modifier.weight(1f), selected = form.def) { form.def = !form.def }
            }
        }
        SectionLabel(if (scope.size == 2) "Halftime speech" else if (Side.OFFENSE in scope) "Talk to the offense" else "Talk to the defense")
        HalftimeSpeech.entries.forEach { sp ->
            SmallButton(sp.label, Modifier.fillMaxWidth().padding(vertical = 3.dp), selected = form.speech == sp) {
                form.speech = sp
                if (sp == HalftimeSpeech.FIX && form.fix == null) form.fix = FixTarget.entries.first { it.side in scope }
            }
        }
        Text(form.speech.blurb, style = PcType.small)
        if (form.speech == HalftimeSpeech.FIX) {
            Gap(6.dp)
            FixTarget.entries.filter { it.side in scope }.forEach { t ->
                SmallButton(t.label, Modifier.fillMaxWidth().padding(vertical = 3.dp), selected = form.fix == t) { form.fix = t }
            }
        }
        if (Side.OFFENSE in scope) {
            SectionLabel("Second-half offense style")
            StyleChips(OffStyle.entries, form.offStyle, { it.label }) { form.offStyle = it }
            Text(form.offStyle.blurb, style = PcType.small)
        }
        if (Side.DEFENSE in scope) {
            SectionLabel("Second-half defense style")
            StyleChips(DefStyle.entries, form.defStyle, { it.label }) { form.defStyle = it }
            Text(form.defStyle.blurb, style = PcType.small)
        }
        Text("Styles steer your staff's calls whenever you aren't calling that side (and on quiet snaps in Key moments).", style = PcType.small)
        SectionLabel("Adjustments (up to 3)")
        Text("What did you see in the first half? Adjust the game plan.", style = PcType.small)
        Gap(6.dp)
        GamePlanPoint.entries.forEach { gp ->
            val on = gp in plan
            SmallButton(gp.label, Modifier.fillMaxWidth().padding(vertical = 3.dp), selected = on) {
                if (on) plan.remove(gp) else if (plan.size < 3) plan.add(gp)
            }
        }
        if (mySides.isNotEmpty()) {
            SectionLabel("Matchup adjustments (up to ${com.pocketcoach.engine.sim.MatchupAdjustment.MAX_PER_SIDE} a side)")
            val me = sim.team(sim.userSide)
            mySides.forEach { side ->
                com.pocketcoach.engine.sim.MatchupAdjustment.forSide(side).forEach { m ->
                    val on = m in matchups
                    val target = com.pocketcoach.engine.sim.MatchupAdjustment.target(m, me, them)
                    SmallButton(m.label + (target?.let { "\n$it" } ?: ""), Modifier.fillMaxWidth().padding(vertical = 3.dp), selected = on) {
                        if (on) matchups.remove(m) else if (matchups.count { it.side == side } < com.pocketcoach.engine.sim.MatchupAdjustment.MAX_PER_SIDE) matchups.add(m)
                    }
                }
            }
        }
        Gap(14.dp)
        BigButton("Start the second half", Modifier.fillMaxWidth(), gold = true) {
            // Once only: a second tap (or coming back from a pause) never applies the changes again.
            if (!form.applied) {
                form.applied = true
                onApply(form.off, form.def, plan.toSet(), matchups.toSet(), HalftimeChoices(form.speech, form.fix.takeIf { form.speech == HalftimeSpeech.FIX }, form.offStyle, form.defStyle))
                val said = sim.userSpeech
                if (said == null || form.speech == HalftimeSpeech.NONE) onDone() else form.result = said.text
            }
        }
    }
}

/** A wrapping two-per-row grid of choices, one selected. */
@Composable
private fun <T> StyleChips(options: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) {
    options.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { o -> SmallButton(label(o), Modifier.weight(1f), selected = o == selected) { onPick(o) } }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

/** Return calls: the three return sides in one row, then the other two choices. */
@Composable
internal fun ReturnButtons(calls: List<ReturnCall>, onCall: (ReturnCall) -> Unit) {
    val sides = calls.filter { it.direction != null }
    val rest = calls.filter { it.direction == null }
    Text("SET THE RETURN", style = PcType.label)
    Gap(4.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        sides.forEach { c -> BigButton(c.direction!!.label.replaceFirstChar { it.uppercase() }, Modifier.weight(1f), sub = "Return") { onCall(c) } }
    }
    Gap(8.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        rest.forEach { c -> BigButton(c.label, Modifier.weight(1f), sub = c.blurb.substringBefore(".")) { onCall(c) } }
    }
}

/** One line from the booth under the result banner: a small gold tag, then the call. */
@Composable
private fun BoothLine(tag: String, text: String) {
    Row(Modifier.fillMaxWidth().background(Pc.NavyDark.copy(alpha = 0.7f)).padding(horizontal = 8.dp, vertical = 4.dp)) {
        Text(tag, style = PcType.label.copy(color = Pc.Gold, fontSize = 10.sp), modifier = Modifier.widthIn(min = 44.dp).padding(top = 2.dp, end = 6.dp))
        Text(text, style = PcType.small.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic), maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}
