package com.pocketcoach.app

import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.pocketcoach.app.ui.AdviceLine
import com.pocketcoach.app.ui.ArtLegend
import com.pocketcoach.app.ui.DefensePicker
import com.pocketcoach.app.ui.OffensePicker
import com.pocketcoach.app.ui.PlayArtCanvas
import com.pocketcoach.app.ui.TeamBadge
import com.pocketcoach.app.ui.Dot
import com.pocketcoach.app.ui.FieldView
import com.pocketcoach.app.ui.Pc
import com.pocketcoach.app.ui.PocketCoachTheme
import com.pocketcoach.app.ui.ReadLine
import com.pocketcoach.app.ui.ScoreBar
import com.pocketcoach.app.ui.teamColor
import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayArt
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.Pt
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import com.pocketcoach.engine.sim.Tempo
import org.junit.Rule
import org.junit.Test

/**
 * Renders the game-day screen pieces on the build server so their look can be checked without a phone.
 * Images land in app/src/test/snapshots/images/ (CI pushes them to the ci-screenshots branch).
 */
class ScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6_PRO.copy(softButtons = false))

    private fun newGame(): GameSim {
        val pack = DataPackLoader.load()
        val home = TeamFactory.aiTeam(pack.teams.first { it.id == "alabama" }, 1L, 2026, idBase = 100_000)
        val away = TeamFactory.aiTeam(pack.teams.first { it.id == "tennessee" }, 1L, 2026, idBase = 200_000)
        val g = GameSim(GameSetup(home, away, TeamSide.AWAY, true, false, false, PlayMode.FULL, 11L))
        // Get to the first offensive snap for the away team.
        var guard = 0
        while (g.pending() !is Pending.OffenseCall && guard++ < 50) g.simNext()
        return g
    }

    @Test
    fun playCallScreen() {
        val g = newGame()
        val p = g.pending() as Pending.OffenseCall
        paparazzi.snapshot {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy)) {
                    ScoreBar(g, g.clock, 32, onPause = {})
                    Box(Modifier.fillMaxWidth().weight(1f).padding(8.dp).clip(RoundedCornerShape(10.dp))) {
                        FieldView(
                            p.picture.map { Dot(it.first, it.second, it.third) }, Pt(0f, -0.7f), g.ballOn, g.distance.toFloat(),
                            teamColor(g.offenseTeam.info.primaryColor), teamColor(g.defenseTeam.info.primaryColor), g.setup.home.info, false,
                        )
                    }
                    Column(Modifier.padding(10.dp)) {
                        p.advice?.let { AdviceLine("HC", it) }
                        ReadLine(p.look.describe().joinToString(" · ")) {}
                        OffensePicker(nearGoal = false) { _, _, _ -> }
                    }
                }
            }
        }
    }

    /** At the line on offense: lined up in Four Verticals with a hot slant set and the route menu open. */
    @Test
    fun atTheLineOffense() {
        val g = newGame()
        g.lineUp("four_verts", false, com.pocketcoach.engine.sim.Tempo.NORMAL)
        val p = g.pending() as Pending.OffenseCall
        val ui = com.pocketcoach.app.ui.LineUpUi(g.lineUp!!, g)
        ui.hot = mapOf(com.pocketcoach.engine.sim.Slots.SL to com.pocketcoach.engine.sim.HotRoute.SLANT)
        ui.hotSlot = com.pocketcoach.engine.sim.Slots.TE
        paparazzi.snapshot {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy)) {
                    ScoreBar(g, g.clock, 21, onPause = {})
                    Box(Modifier.fillMaxWidth().weight(1f).padding(8.dp).clip(RoundedCornerShape(10.dp))) {
                        FieldView(
                            ui.dots(g), Pt(0f, -0.7f), g.ballOn, g.distance.toFloat(),
                            teamColor(g.offenseTeam.info.primaryColor), teamColor(g.defenseTeam.info.primaryColor), g.setup.home.info, false,
                            art = ui.art(g),
                        )
                    }
                    Column(Modifier.padding(10.dp)) {
                        com.pocketcoach.app.ui.OffenseLineUpPanel(g, ui, p.look.describe().joinToString(" · "), {}) {}
                    }
                }
            }
        }
    }

    /** At the line on defense: lined up in Cover 3 with a linebacker blitz added and the coverage list open. */
    @Test
    fun atTheLineDefense() {
        val pack = DataPackLoader.load()
        val home = TeamFactory.aiTeam(pack.teams.first { it.id == "alabama" }, 1L, 2026, idBase = 100_000)
        val away = TeamFactory.aiTeam(pack.teams.first { it.id == "tennessee" }, 1L, 2026, idBase = 200_000)
        val g = GameSim(GameSetup(home, away, TeamSide.HOME, true, true, false, PlayMode.FULL, 11L))
        var guard = 0
        while (g.pending() !is Pending.DefenseCall && guard++ < 50) g.simNext()
        val p = g.pending() as Pending.DefenseCall
        g.lineUp("c3_sky")
        g.pending()
        val ui = com.pocketcoach.app.ui.LineUpUi(g.lineUp!!, g)
        ui.adjust = com.pocketcoach.engine.sim.DefAdjust(com.pocketcoach.engine.sim.BlitzAdjust.SEND_LB)
        paparazzi.snapshot {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy)) {
                    ScoreBar(g, g.clock, 18, onPause = {})
                    Box(Modifier.fillMaxWidth().weight(1f).padding(8.dp).clip(RoundedCornerShape(10.dp))) {
                        FieldView(
                            ui.dots(g), Pt(0f, -0.7f), g.ballOn, g.distance.toFloat(),
                            teamColor(g.offenseTeam.info.primaryColor), teamColor(g.defenseTeam.info.primaryColor), g.setup.home.info, true,
                        )
                    }
                    Column(Modifier.padding(10.dp)) {
                        com.pocketcoach.app.ui.DefenseLineUpPanel(g, ui, p.formation.label, {}) {}
                    }
                }
            }
        }
    }

    @Test
    fun specialTeamsCalls() {
        paparazzi.snapshot {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy).padding(10.dp)) {
                    androidx.compose.material3.Text("PUNT RETURN", style = com.pocketcoach.app.ui.PcType.title.copy(color = Pc.Gold))
                    AdviceLine("ST", "Their punter kicks to our left most of the time on film. Set the wall left.")
                    com.pocketcoach.app.ui.ReturnButtons(com.pocketcoach.engine.sim.ReturnCall.forPunt) {}
                    androidx.compose.foundation.layout.Spacer(Modifier.padding(12.dp))
                    androidx.compose.material3.Text("KICKOFF RETURN", style = com.pocketcoach.app.ui.PcType.title.copy(color = Pc.Gold))
                    AdviceLine("ST", "They have to try an onside kick here. Get the hands team out there.")
                    com.pocketcoach.app.ui.ReturnButtons(com.pocketcoach.engine.sim.ReturnCall.forKickoff) {}
                }
            }
        }
    }

    @Test
    fun callSheetPanel() {
        val sheet = com.pocketcoach.engine.sim.CallSheets.staffSheet()
        val sit = com.pocketcoach.engine.sim.SheetSituation.THIRD_SHORT
        val pinned = com.pocketcoach.engine.sim.CallSheets.offensePlays(sheet, sit, false).map { it.id to it.name }
        paparazzi.snapshot {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy).padding(10.dp)) {
                    com.pocketcoach.app.ui.CallSheetStrip(pinned, sit) {}
                    OffensePicker(nearGoal = false, isPinned = { it == pinned.first().first }, onPin = {}, startConcept = "INSIDE_RUN") { _, _, _ -> }
                    com.pocketcoach.app.ui.CallSheetStrip(emptyList(), com.pocketcoach.engine.sim.SheetSituation.TWO_MINUTE) {}
                }
            }
        }
    }

    @Test
    fun offensePlayGrid() {
        paparazzi.snapshot {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy).padding(10.dp)) {
                    OffensePicker(nearGoal = false, startConcept = "MEDIUM_PASS") { _, _, _ -> }
                }
            }
        }
    }

    @Test
    fun personnelPicker() {
        paparazzi.snapshot {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy).padding(10.dp)) {
                    OffensePicker(nearGoal = false, byPersonnel = true) { _, _, _ -> }
                    OffensePicker(nearGoal = false, startConcept = "P:TEN", answer = { _, _ -> com.pocketcoach.engine.sim.DefPackage.DIME }) { _, _, _ -> }
                }
            }
        }
    }

    @Test
    fun defensePackagePicker() {
        paparazzi.snapshot {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy).padding(10.dp)) {
                    DefensePicker(goalLine = false, byPersonnel = true, match = com.pocketcoach.engine.sim.DefPackage.NICKEL) { _, _ -> }
                    DefensePicker(goalLine = false, startCategory = "P:DIME", match = com.pocketcoach.engine.sim.DefPackage.NICKEL) { _, _ -> }
                }
            }
        }
    }

    @Test
    fun defenseCallPanel() {
        paparazzi.snapshot {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy).padding(10.dp)) {
                    DefensePicker(goalLine = false) { _, _ -> }
                    DefensePicker(goalLine = false, startCategory = "BLITZ") { _, _ -> }
                    ArtLegend(false)
                }
            }
        }
    }

    @Test
    fun playArtGallery() {
        val ids = listOf("inside_zone", "power_o", "mesh", "smash", "four_verts", "pa_post", "rb_screen", "zone_read")
        paparazzi.snapshot {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy).padding(6.dp)) {
                    ids.chunked(2).forEach { row ->
                        Row(Modifier.weight(1f)) {
                            row.forEach { id ->
                                val play = Playbook.off(id)
                                Column(Modifier.weight(1f).padding(3.dp)) {
                                    androidx.compose.material3.Text(play.name, style = com.pocketcoach.app.ui.PcType.small)
                                    PlayArtCanvas(PlayArt.offense(play, false), true, Modifier.fillMaxSize())
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun logosAndField() {
        val pack = DataPackLoader.load()
        paparazzi.snapshot {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy).padding(8.dp)) {
                    pack.teams.filter { it.conference == "SEC" }.chunked(4).forEach { row ->
                        Row { row.forEach { t -> Box(Modifier.weight(1f).padding(4.dp)) { TeamBadge(t, 56.dp) } } }
                    }
                    Box(Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp).clip(RoundedCornerShape(10.dp))) {
                        val home = pack.teams.first { it.id == "boise-state" }
                        FieldView(emptyList(), Pt(0f, 20f), 35, null, teamColor(home.primaryColor), teamColor("#000000"), home, true)
                    }
                }
            }
        }
    }

    @Test
    fun playInMotion() {
        val g = newGame()
        val o = g.submitOffense("smash", false, Tempo.NORMAL, 10)
        val a = o.anim ?: return
        for (frac in listOf(0.0f, 0.4f, 0.75f, 1.0f)) {
            val i = ((a.frameCount - 1) * frac).toInt()
            paparazzi.snapshot(name = "frame_${(frac * 100).toInt()}") {
                PocketCoachTheme {
                    Box(Modifier.fillMaxSize().background(Pc.Navy).padding(8.dp)) {
                        FieldView(
                            a.tracks.map { Dot(it.label, it.offense, it.points[i], it.highlight) }, a.ball[i], o.ballOnBefore, a.firstDownY,
                            teamColor(g.setup.away.info.primaryColor), teamColor(g.setup.home.info.primaryColor), g.setup.home.info, false,
                        )
                    }
                }
            }
        }
    }

    /** Scenario list, briefing and the first snap of the two-minute drill as it opens on the field. */
    @Test
    fun scenarios() {
        val pack = DataPackLoader.load()
        val sc = com.pocketcoach.engine.exhibition.Exhibition.scenario("two_minute")!!
        val g = com.pocketcoach.engine.exhibition.Exhibition.start(
            pack, com.pocketcoach.engine.exhibition.ExhibitionConfig("usc", "oregon", sc.venue, seed = 3, scenarioId = sc.id),
        )
        val p = g.pending() as Pending.OffenseCall
        paparazzi.snapshot(name = "scenario_list") {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy).padding(14.dp)) {
                    com.pocketcoach.engine.exhibition.Exhibition.scenarios.take(6).forEachIndexed { i, s ->
                        com.pocketcoach.app.ui.ScenarioRow(s, wins = if (i == 0) 2 else 0, tries = if (i < 3) 3 else 0) {}
                        com.pocketcoach.app.ui.Gap(8.dp)
                    }
                }
            }
        }
        paparazzi.snapshot(name = "scenario_start") {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy)) {
                    ScoreBar(g, g.clock, 25, onPause = {})
                    Box(Modifier.padding(10.dp)) { com.pocketcoach.app.ui.ScenarioBriefCard(sc) }
                    Box(Modifier.fillMaxWidth().weight(1f).padding(8.dp).clip(RoundedCornerShape(10.dp))) {
                        FieldView(
                            p.picture.map { Dot(it.first, it.second, it.third) }, Pt(0f, -0.7f), g.ballOn, g.distance.toFloat(),
                            teamColor(g.offenseTeam.info.primaryColor), teamColor(g.defenseTeam.info.primaryColor), g.setup.home.info, g.possession == TeamSide.HOME,
                        )
                    }
                }
            }
        }
    }

    /** A career five weeks in, for the news section and preview show. */
    private fun careerWithNews(): com.pocketcoach.engine.season.Career {
        val pack = DataPackLoader.load()
        val c = com.pocketcoach.engine.season.SeasonEngine.newCareer(pack, com.pocketcoach.engine.season.CareerMode.PICK_ANY, "alabama",
            com.pocketcoach.engine.model.Role.HC, com.pocketcoach.engine.season.Difficulty.NORMAL, 7)
        repeat(5) {
            if (c.userGameThisWeek() == null) com.pocketcoach.engine.season.SeasonEngine.endWeek(c) else {
                com.pocketcoach.engine.season.SeasonEngine.prepareForGame(c)
                val sim = GameSim(com.pocketcoach.engine.season.SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false))
                sim.simToEnd()
                com.pocketcoach.engine.season.SeasonEngine.finishUserGame(c, sim)
            }
        }
        return c
    }

    @Test
    fun newsSection() {
        val c = careerWithNews()
        paparazzi.snapshot {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy).padding(14.dp)) {
                    c.desk.stories.take(5).forEach { com.pocketcoach.app.ui.NewsStoryCard(c, it); androidx.compose.foundation.layout.Spacer(Modifier.padding(4.dp)) }
                }
            }
        }
    }

    @Test
    fun previewShow() {
        val c = careerWithNews()
        val show = com.pocketcoach.engine.season.News.previewShow(c) ?: return
        show.segments.forEachIndexed { i, seg ->
            paparazzi.snapshot(name = "segment_${i}") {
                PocketCoachTheme {
                    Column(Modifier.fillMaxSize().background(Pc.Navy).padding(14.dp)) { com.pocketcoach.app.ui.ShowSegmentView(seg) }
                }
            }
        }
    }

    @Test
    fun facilitiesScreen() {
        val pack = DataPackLoader.load()
        val c = com.pocketcoach.engine.season.SeasonEngine.newCareer(pack, com.pocketcoach.engine.season.CareerMode.PICK_ANY, "mississippi-state",
            com.pocketcoach.engine.model.Role.HC, com.pocketcoach.engine.season.Difficulty.NORMAL, 3L)
        com.pocketcoach.engine.season.Facilities.state(c).fundK = 30_000
        com.pocketcoach.engine.season.Facilities.start(c, com.pocketcoach.engine.season.FacilityArea.WEIGHT_ROOM, com.pocketcoach.engine.season.ProjectKind.UPGRADE)
        paparazzi.snapshot {
            PocketCoachTheme {
                Box(Modifier.fillMaxSize().background(Pc.Navy)) {
                    com.pocketcoach.app.ui.FacilitiesContent(c, onBack = {}, update = {})
                }
            }
        }
    }

    @Test
    fun athleticDirectorScreen() {
        val pack = DataPackLoader.load()
        val c = com.pocketcoach.engine.season.SeasonEngine.newCareer(pack, com.pocketcoach.engine.season.CareerMode.PICK_ANY, "kansas-state",
            com.pocketcoach.engine.model.Role.HC, com.pocketcoach.engine.season.Difficulty.NORMAL, 3L)
        paparazzi.snapshot {
            PocketCoachTheme {
                Box(Modifier.fillMaxSize().background(Pc.Navy)) {
                    com.pocketcoach.app.ui.AthleticDirectorContent(c, onBack = {}, update = {})
                }
            }
        }
    }

    /** Future non-conference schedules: a season with real locked games, a signed home-and-home and the deal list. */
    @Test
    fun futureScheduleScreen() {
        val pack = DataPackLoader.load()
        val c = com.pocketcoach.engine.season.SeasonEngine.newCareer(pack, com.pocketcoach.engine.season.CareerMode.PICK_ANY, "mississippi-state",
            com.pocketcoach.engine.model.Role.HC, com.pocketcoach.engine.season.Difficulty.NORMAL, 3L)
        val season = c.season + 1
        val kind = com.pocketcoach.engine.season.FutureKind.HOME_AND_HOME
        com.pocketcoach.engine.season.FutureSchedule.candidates(c, kind, season).firstOrNull { it.second == null }?.let {
            com.pocketcoach.engine.season.FutureSchedule.book(c, com.pocketcoach.engine.season.Proposal(kind, it.first, season))
        }
        paparazzi.snapshot {
            PocketCoachTheme {
                Box(Modifier.fillMaxSize().background(Pc.Navy)) {
                    com.pocketcoach.app.ui.FutureScheduleContent(c, 0, onBack = {}, update = {}, startKind = com.pocketcoach.engine.season.FutureKind.BUY_GAME)
                }
            }
        }
    }

    /** Draft night pieces and the NFL alumni list, from a real career and a real draft. */
    @Test
    fun draftNight() {
        val pack = DataPackLoader.load()
        val c = com.pocketcoach.engine.season.SeasonEngine.newCareer(pack, com.pocketcoach.engine.season.CareerMode.PICK_ANY, "ohio-state",
            com.pocketcoach.engine.model.Role.HC, com.pocketcoach.engine.season.Difficulty.NORMAL, 9L)
        com.pocketcoach.engine.season.Pros.runDraft(c)
        val picks = c.pros.drafts.last().picks.sortedBy { it.pick }
        val hero = picks.firstOrNull { it.coached } ?: picks.first()
        val pros = com.pocketcoach.engine.season.Pros.alumni(c).sortedByDescending { it.rating }.take(3)
        paparazzi.snapshot {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy).padding(12.dp)) {
                    com.pocketcoach.app.ui.PickHero(c, hero)
                    picks.take(5).forEach { Box(Modifier.padding(vertical = 2.dp)) { com.pocketcoach.app.ui.PickRow(c, it) } }
                    pros.forEach { Box(Modifier.padding(vertical = 2.dp)) { com.pocketcoach.app.ui.ProRow(c, it) {} } }
                }
            }
        }
    }

    @Test
    fun clinicPages() {
        val lessons = com.pocketcoach.engine.clinic.ClinicLessons.all
        val shots = listOf("read_safeties" to 2, "beat_looks" to 0, "read_disguise" to 1, "recruiting" to 0)
        for ((id, page) in shots) {
            val p = lessons.first { it.id == id }.pages[page]
            paparazzi.snapshot(name = "clinic_${id}_$page") {
                PocketCoachTheme {
                    Column(Modifier.fillMaxSize().background(Pc.Navy).padding(14.dp)) {
                        androidx.compose.material3.Text(p.heading.uppercase(), style = com.pocketcoach.app.ui.PcType.headline)
                        com.pocketcoach.app.ui.ClinicVisualView(p.visual)
                        p.body.forEach { androidx.compose.material3.Text(it, style = com.pocketcoach.app.ui.PcType.body, modifier = Modifier.padding(vertical = 4.dp)) }
                    }
                }
            }
        }
    }

    /** Gives the editors a back-button owner (Paparazzi has no activity). */
    @androidx.compose.runtime.Composable
    private fun WithBack(content: @androidx.compose.runtime.Composable () -> Unit) {
        val owner = object : androidx.activity.OnBackPressedDispatcherOwner {
            override val onBackPressedDispatcher = androidx.activity.OnBackPressedDispatcher()
            override val lifecycle: androidx.lifecycle.Lifecycle get() = androidx.lifecycle.LifecycleRegistry.createUnsafe(this).apply { currentState = androidx.lifecycle.Lifecycle.State.RESUMED }
        }
        androidx.compose.runtime.CompositionLocalProvider(androidx.activity.compose.LocalOnBackPressedDispatcherOwner provides owner) { content() }
    }

    private fun sampleOffense(): com.pocketcoach.engine.sim.CustomOffense {
        val slant = Playbook.off("slants")
        val base = com.pocketcoach.engine.sim.CustomPlays.fromPlaybook("cp_1", "Trips Flood Jet", Playbook.off("curl_flat"))
        val sl = base.spots.getValue(com.pocketcoach.engine.sim.Slots.SL)
        return base.copy(
            spots = base.spots + (com.pocketcoach.engine.sim.Slots.SL to Pt(8f, -1.2f)),
            motion = com.pocketcoach.engine.sim.CustomMotion(com.pocketcoach.engine.sim.Slots.SL, sl),
            routes = base.routes + (com.pocketcoach.engine.sim.Slots.SL to listOf(Pt(0f, 0f), Pt(0f, 10f), Pt(6f, 16f))),
        ).also { slant.hashCode() }
    }

    @Test
    fun playEditorOffense() {
        paparazzi.snapshot {
            PocketCoachTheme {
                Box(Modifier.fillMaxSize().background(Pc.Navy)) {
                    WithBack { com.pocketcoach.app.ui.OffenseEditor(sampleOffense(), onSave = {}, onCancel = {}) }
                }
            }
        }
    }

    @Test
    fun playEditorDefense() {
        val d = com.pocketcoach.engine.sim.CustomPlays.fromPlaybook("cd_2", "Sky Fire", Playbook.def("fire_zone"))
        paparazzi.snapshot {
            PocketCoachTheme {
                Box(Modifier.fillMaxSize().background(Pc.Navy)) {
                    WithBack { com.pocketcoach.app.ui.DefenseEditor(d, onSave = {}, onCancel = {}) }
                }
            }
        }
    }

    @Test
    fun myPlaysInPlayCall() {
        val custom = listOf(com.pocketcoach.engine.sim.CustomPlays.toOffPlay(sampleOffense()))
        paparazzi.snapshot {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy).padding(10.dp)) {
                    OffensePicker(nearGoal = false, custom = custom) { _, _, _ -> }
                    OffensePicker(nearGoal = false, custom = custom, startConcept = "mine") { _, _, _ -> }
                }
            }
        }
    }

    /** A game where the user is head coach of the away team: calls both sides and every big decision. */
    private fun headCoachGame(): GameSim {
        val pack = DataPackLoader.load()
        val home = TeamFactory.aiTeam(pack.teams.first { it.id == "alabama" }, 1L, 2026, idBase = 100_000)
        val away = TeamFactory.aiTeam(pack.teams.first { it.id == "tennessee" }, 1L, 2026, idBase = 200_000)
        return GameSim(GameSetup(home, away, TeamSide.AWAY, true, true, true, PlayMode.FULL, 11L))
    }

    /** Sim until [stop] holds (the computer plays every snap meanwhile). */
    private fun GameSim.simUntil(stop: GameSim.() -> Boolean): GameSim {
        var guard = 0
        while (!stop() && !isOver && guard++ < 3000) simNext(false)
        check(stop()) { "the game never reached the situation to draw" }
        return this
    }

    /** The head coach's 4th-down panel past midfield: punt kinds, field goal, delay, hard count and fakes. */
    @Test
    fun fourthDownPanel() {
        val g = headCoachGame().simUntil { pending() is Pending.FourthDown && possession == userSide && ballOn >= 45 }
        val p = g.pending() as Pending.FourthDown
        paparazzi.snapshot {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy)) {
                    ScoreBar(g, g.clock, 25, onPause = {})
                    Column(Modifier.padding(10.dp)) {
                        com.pocketcoach.app.ui.FourthDownPanel(g, p, onChoice = {}, onDelay = {}, onHardCount = {})
                    }
                }
            }
        }
    }

    /** The clock row (spike, timeout, kneel...) and the ball carrier's sideline plan, late in the 2nd quarter. */
    @Test
    fun clockTools() {
        val g = headCoachGame().simUntil { pending() is Pending.OffenseCall && quarter == 2 && clock <= 120 }
        paparazzi.snapshot {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy)) {
                    ScoreBar(g, g.clock, 30, onPause = {})
                    Column(Modifier.padding(10.dp)) {
                        com.pocketcoach.app.ui.ClockTools(
                            g, hc = true, sideline = com.pocketcoach.engine.sim.Sideline.GET_OUT, onSideline = {},
                            onKneel = {}, onSpike = {}, onFakeSpike = {}, onTimeout = {},
                            onTimeoutAtThree = {}, onBleed = {}, onDelay = {}, onHardCount = {},
                        )
                    }
                }
            }
        }
    }

    /** The halftime locker room for a head coach: first-half numbers, speech, second-half styles. */
    @Test
    fun halftimePanel() {
        val g = headCoachGame().simUntil { atHalftime }
        val form = com.pocketcoach.app.ui.HalftimeForm(g)
        paparazzi.snapshot {
            PocketCoachTheme {
                com.pocketcoach.app.ui.HalftimeOverlay(g, isHc = true, form = form, onApply = { _, _, _, _, _ -> }, onDone = {})
            }
        }
    }

    /** A game well into the 2nd quarter, every snap recorded. */
    private fun midGame(): GameSim {
        val g = newGame()
        var guard = 0
        while ((g.quarter < 2 || g.clock > 300) && !g.isOver && guard++ < 600) {
            when (g.pending()) {
                is Pending.OffenseCall -> g.submitOffense(listOf("mesh", "inside_zone", "four_verts", "smash")[guard % 4], false, Tempo.NORMAL, 10)
                is Pending.FourthDown -> g.decideFourth(com.pocketcoach.engine.sim.FourthDownChoice.PUNT)
                is Pending.Pat -> g.decidePat(com.pocketcoach.engine.sim.PatChoice.KICK)
                else -> g.simNext(false)
            }
        }
        return g
    }

    private fun statsShot(tab: com.pocketcoach.app.ui.StatsTab) {
        val g = midGame()
        paparazzi.snapshot {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.NavyDark).padding(16.dp)) {
                    com.pocketcoach.app.ui.StatsTabs(tab) {}
                    Column(Modifier.padding(top = 8.dp)) { com.pocketcoach.app.ui.GameStats(g, tab) {} }
                }
            }
        }
    }

    @Test fun pauseBoxScore() = statsShot(com.pocketcoach.app.ui.StatsTab.BOX)
    @Test fun pausePlayByPlay() = statsShot(com.pocketcoach.app.ui.StatsTab.PLAYS)
    @Test fun pauseDriveChart() = statsShot(com.pocketcoach.app.ui.StatsTab.DRIVES)
    @Test fun pauseWinChart() = statsShot(com.pocketcoach.app.ui.StatsTab.WIN)

    @Test
    fun instantReplay() {
        val g = midGame()
        val r = g.highlights(1).firstOrNull() ?: g.plays.last { it.canReplay }
        val item = com.pocketcoach.app.ui.replayItemOf(r, g, null, 1L)!!
        paparazzi.snapshot {
            PocketCoachTheme { com.pocketcoach.app.ui.ReplayViewer(item, starred = false, onStar = {}, onClose = {}, handleBack = false) }
        }
    }

    /** The post-game report card: coach grades and graded key calls, from a real game. */
    @Test
    fun reportCard() {
        val pack = DataPackLoader.load()
        val c = com.pocketcoach.engine.season.SeasonEngine.newCareer(pack, com.pocketcoach.engine.season.CareerMode.PICK_ANY, "kansas",
            com.pocketcoach.engine.model.Role.HC, com.pocketcoach.engine.season.Difficulty.NORMAL, 21L)
        while (c.userGameThisWeek() == null) com.pocketcoach.engine.season.SeasonEngine.endWeek(c)
        com.pocketcoach.engine.season.SeasonEngine.prepareForGame(c)
        val sim = GameSim(com.pocketcoach.engine.season.SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true).copy(seed = 502L))
        sim.simToEnd()
        val calls = com.pocketcoach.engine.season.GameGrades.gradeKeyCalls(sim, sims = 12)
        val report = com.pocketcoach.engine.season.GameGrades.preview(c, sim, calls)!!
        paparazzi.snapshot {
            PocketCoachTheme {
                androidx.compose.runtime.CompositionLocalProvider(com.pocketcoach.app.ui.LocalStudio provides true) {
                    Column(Modifier.fillMaxSize().background(com.pocketcoach.app.ui.Fo.Navy).verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(14.dp)) {
                        com.pocketcoach.app.ui.ReportCard(c, report, canReplay = { true })
                    }
                }
            }
        }
        paparazzi.snapshot(name = "grading") {
            PocketCoachTheme {
                androidx.compose.runtime.CompositionLocalProvider(com.pocketcoach.app.ui.LocalStudio provides true) {
                    Column(Modifier.fillMaxSize().background(com.pocketcoach.app.ui.Fo.Navy).padding(14.dp)) {
                        com.pocketcoach.app.ui.ReportCard(c, report, progress = 3 to 8)
                    }
                }
            }
        }
    }
}
