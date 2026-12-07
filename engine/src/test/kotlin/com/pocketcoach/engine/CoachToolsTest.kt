package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.PositionGroup
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Focus
import com.pocketcoach.engine.season.Intensity
import com.pocketcoach.engine.season.OffseasonStep
import com.pocketcoach.engine.season.PracticePlans
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.SimAhead
import com.pocketcoach.engine.season.SimTarget
import com.pocketcoach.engine.season.TodoTarget
import com.pocketcoach.engine.season.WeekTodo
import com.pocketcoach.engine.sim.CallSheets
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.SheetSituation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Call sheet, sim ahead, week to-do list and saved practice plans. */
class CoachToolsTest {
    private val pack = DataPackLoader.load()
    private fun career(role: Role = Role.HC, team: String = "tulane", seed: Long = 7) =
        SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NORMAL, seed)

    // ---------- call sheet ----------

    @Test
    fun situationPicksTheRightBox() {
        assertEquals(SheetSituation.BASE, CallSheets.situation(1, 800, 35, 1, 10))
        assertEquals(SheetSituation.BASE, CallSheets.situation(1, 800, 35, 2, 7))
        assertEquals(SheetSituation.THIRD_SHORT, CallSheets.situation(1, 800, 35, 3, 2))
        assertEquals(SheetSituation.THIRD_SHORT, CallSheets.situation(1, 800, 35, 4, 1))
        assertEquals(SheetSituation.THIRD_MEDIUM, CallSheets.situation(3, 800, 50, 3, 5))
        assertEquals(SheetSituation.THIRD_LONG, CallSheets.situation(3, 800, 50, 3, 12))
        assertEquals(SheetSituation.BACKED_UP, CallSheets.situation(1, 800, 4, 1, 10))
        assertEquals(SheetSituation.RED_ZONE, CallSheets.situation(1, 800, 82, 3, 8))
        assertEquals(SheetSituation.GOAL_LINE, CallSheets.situation(4, 60, 97, 1, 3))
        assertEquals(SheetSituation.TWO_MINUTE, CallSheets.situation(2, 110, 40, 3, 8))
        assertEquals(SheetSituation.TWO_MINUTE, CallSheets.situation(4, 90, 85, 1, 10))
        // Late in the 1st or 3rd quarter is not a two-minute drill, nor is overtime.
        assertEquals(SheetSituation.BASE, CallSheets.situation(3, 60, 40, 1, 10))
        assertEquals(SheetSituation.RED_ZONE, CallSheets.situation(5, 0, 75 + 10, 1, 10, overtime = 1))
    }

    @Test
    fun staffSheetUsesRealPlaysAndFillsEveryBox() {
        val sheet = CallSheets.staffSheet()
        for (s in SheetSituation.entries) {
            assertTrue(sheet.list(true, s).isNotEmpty(), "offense $s")
            assertTrue(sheet.list(false, s).isNotEmpty(), "defense $s")
            sheet.list(true, s).forEach { assertNotNull(Playbook.offOrNull(it), it) }
            sheet.list(false, s).forEach { assertNotNull(Playbook.defOrNull(it), it) }
            assertTrue(sheet.list(true, s).size <= CallSheets.MAX_PER_SITUATION)
        }
        // Goal-line formation plays are hidden away from the goal line.
        val gl = CallSheets.offensePlays(sheet, SheetSituation.GOAL_LINE, nearGoal = false)
        assertTrue(gl.none { it.formation == com.pocketcoach.engine.sim.Formation.GOAL_LINE })
    }

    @Test
    fun pinUnpinAndLimit() {
        val c = career()
        val ids = Playbook.offense.map { it.id }
        ids.take(CallSheets.MAX_PER_SITUATION).forEach { assertTrue(CallSheets.toggle(c.callSheet, true, SheetSituation.THIRD_SHORT, it)) }
        assertFalse(CallSheets.toggle(c.callSheet, true, SheetSituation.THIRD_SHORT, ids.last()), "box is full")
        assertTrue(CallSheets.toggle(c.callSheet, true, SheetSituation.THIRD_SHORT, ids[0]), "unpin")
        assertFalse(CallSheets.isPinned(c.callSheet, true, SheetSituation.THIRD_SHORT, ids[0]))
        CallSheets.move(c.callSheet, true, SheetSituation.THIRD_SHORT, ids[2], up = true)
        assertEquals(ids[2], c.callSheet.list(true, SheetSituation.THIRD_SHORT)[0])
        // Unknown ids (a deleted custom play) are skipped instead of crashing.
        c.callSheet.list(true, SheetSituation.BASE) += "cp_gone"
        assertTrue(CallSheets.offensePlays(c.callSheet, SheetSituation.BASE, false).isEmpty())
        // The sheet survives a save.
        val back = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(c.callSheet.list(true, SheetSituation.THIRD_SHORT), back.callSheet.list(true, SheetSituation.THIRD_SHORT))
    }

    @Test
    fun calledFromTheSheetInAGame() {
        val c = career()
        c.callSheet = CallSheets.staffSheet()
        while (c.userGameThisWeek() == null) SeasonEngine.endWeek(c)
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.FULL, true, true))
        var snaps = 0
        var guard = 0
        while (!sim.isOver && guard++ < 3000) {
            when (sim.pending()) {
                is Pending.OffenseCall -> {
                    val s = CallSheets.situation(sim)
                    val play = CallSheets.offensePlays(c.callSheet, s, sim.ballOn >= 85).first()
                    sim.submitOffense(play.id, false, com.pocketcoach.engine.sim.Tempo.NORMAL, 5); snaps++
                }
                is Pending.DefenseCall -> {
                    val s = CallSheets.situation(sim)
                    val d = CallSheets.defensePlays(c.callSheet, s, sim.ballOn >= 90).firstOrNull() ?: Playbook.defense.first()
                    sim.submitDefense(d.id, 5); snaps++
                }
                else -> sim.simNext(withAnimation = false)
            }
        }
        assertTrue(sim.isOver)
        assertTrue(snaps > 40, "called $snaps snaps from the sheet")
    }

    // ---------- sim ahead ----------

    @Test
    fun simNextWeekPlaysExactlyOneWeek() {
        val c = career()
        val week = c.week
        val report = SimAhead.run(c, SimTarget.NEXT_WEEK)
        assertEquals(1, report.weeks)
        assertEquals(week + 1, c.week)
        assertTrue(c.liveGame == null)
    }

    @Test
    fun simUntilNeededStopsForBigGamesAndCanFinishTheSeason() {
        val c = career(team = "michigan", seed = 11)
        val r = SimAhead.run(c, SimTarget.NEXT_DECISION)
        assertTrue(r.weeks >= 1)
        assertTrue(r.stopReason.isNotBlank())
        // With every stop off, it runs to the end of the season.
        c.settings.simStopBigGame = false; c.settings.simStopInjury = false
        c.settings.simStopRecruit = false; c.settings.simStopLocker = false; c.settings.simStopDiscipline = false
        var guard = 0
        while (SimAhead.canSim(c) && guard++ < 10) SimAhead.run(c, SimTarget.NEXT_DECISION)
        assertEquals(SeasonPhase.REVIEW, c.phase)
        assertEquals(c.gamesFor(c.userTeamId).count { it.played }, c.userSeason.wins + c.userSeason.losses)
    }

    @Test
    fun endOfRegularSeasonStopsAtTitleWeek() {
        val c = career(team = "ohio-state", seed = 3)
        c.settings.simStopBigGame = false; c.settings.simStopInjury = false
        c.settings.simStopRecruit = false; c.settings.simStopLocker = false; c.settings.simStopDiscipline = false
        SimAhead.run(c, SimTarget.END_OF_REGULAR_SEASON)
        assertTrue(c.phase != SeasonPhase.REGULAR)
        assertTrue(c.week > c.regularWeeks)
    }

    @Test
    fun bigGameStopWhenRivalryIsNext() {
        val c = career(team = "michigan", seed = 5)
        c.settings.simStopInjury = false; c.settings.simStopRecruit = false; c.settings.simStopLocker = false; c.settings.simStopDiscipline = false
        var guard = 0
        var sawBig = false
        while (SimAhead.canSim(c) && c.phase == SeasonPhase.REGULAR && guard++ < 20) {
            val r = SimAhead.run(c, SimTarget.NEXT_DECISION)
            if (r.stopReason.contains("Play it yourself")) {
                sawBig = true
                assertNotNull(SimAhead.bigGameReason(c))
            }
        }
        assertTrue(sawBig, "Michigan's schedule has a rivalry or ranked game")
    }

    @Test
    fun simToSigningDayRunsThePortal() {
        val c = career(seed = 21)
        c.settings.simStopBigGame = false; c.settings.simStopInjury = false
        c.settings.simStopRecruit = false; c.settings.simStopLocker = false; c.settings.simStopDiscipline = false
        var guard = 0
        while (SimAhead.canSim(c) && guard++ < 10) SimAhead.run(c, SimTarget.NEXT_DECISION)
        SeasonEngine.reviewSeason(c)
        SeasonEngine.beginOffseason(c, null)
        assertEquals(OffseasonStep.PORTAL_KEEP, c.offseasonStep)
        SimAhead.toSigningDay(c)
        assertEquals(OffseasonStep.SIGNING, c.offseasonStep)
    }

    // ---------- to-do list ----------

    @Test
    fun todoFlagsInjuredStartersAndTicksOffDoneTiles() {
        val c = career()
        while (c.userGameThisWeek() == null) SeasonEngine.endWeek(c)
        val qbId = WeekTodo.starterIds(c).first { id -> c.roster.first { it.id == id }.position == com.pocketcoach.engine.model.Position.QB }
        c.roster = c.roster.map { if (it.id == qbId) it.copy(injuryWeeks = 2) else it }.toMutableList()
        val items = WeekTodo.items(c)
        val hurt = items.first { it.target == TodoTarget.DEPTH_CHART }
        assertTrue(hurt.needsYou && !hurt.done)
        assertTrue(items.first() == hurt || items.first().needsYou, "problems come first")
        assertTrue(WeekTodo.needsYouCount(c) >= 1)
        assertTrue(items.any { it.target == TodoTarget.CALL_SHEET })
        c.prep.depthSet = true
        c.prep.practiceSet = true
        c.callSheet = CallSheets.staffSheet()
        val after = WeekTodo.items(c)
        assertTrue(after.first { it.target == TodoTarget.DEPTH_CHART }.done)
        assertTrue(after.none { it.target == TodoTarget.CALL_SHEET })
        assertTrue(after.first { it.target == TodoTarget.PRACTICE && !it.needsYou }.done)
    }

    // ---------- practice plans ----------

    @Test
    fun saveLoadAndRoleLimitsForPracticePlans() {
        val c = career()
        PracticePlans.apply(c, PracticePlans.builtIns.first { it.name == "Physical" })
        assertEquals(Focus.RUNNING, c.prep.focus)
        assertEquals(Intensity.HARD, c.prep.practice[PositionGroup.OL]!![0])
        assertTrue(PracticePlans.saveCurrent(c, "Rivalry week"))
        PracticePlans.apply(c, PracticePlans.builtIns.first { it.name == "Recovery" })
        assertEquals(Intensity.LIGHT, c.prep.practice[PositionGroup.OL]!![0])
        val mine = PracticePlans.available(c).first { it.name == "Rivalry week" }
        PracticePlans.apply(c, mine)
        assertTrue(PracticePlans.matches(c, mine))
        // Saving under the same name replaces it; the list is capped.
        assertTrue(PracticePlans.saveCurrent(c, "Rivalry week"))
        assertEquals(1, c.practicePlans.size)
        PracticePlans.saveNames.forEach { PracticePlans.saveCurrent(c, it) }
        assertEquals(PracticePlans.MAX_SAVED, c.practicePlans.size)
        PracticePlans.delete(c, "Rivalry week")
        assertEquals(PracticePlans.MAX_SAVED - 1, c.practicePlans.size)
        // Plans survive a save.
        assertEquals(c.practicePlans.map { it.name }, SaveCodec.decode(SaveCodec.encode(c)).practicePlans.map { it.name })

        // As OC the head coach sets intensity: a plan only changes the focus.
        val oc = career(Role.OC)
        val before = oc.prep.practice.mapValues { it.value.toList() }
        PracticePlans.apply(oc, PracticePlans.builtIns.first { it.name == "Physical" })
        assertEquals(before, oc.prep.practice.mapValues { it.value.toList() })
        assertEquals(Focus.RUNNING, oc.prep.focus)
    }

    // ---------- saves ----------

    /** Saves must survive app updates: this file was written by save version 8 and must always load. */
    @Test
    fun oldVersionEightSaveStillLoads() {
        val text = javaClass.classLoader!!.getResource("saves/v8.json")!!.readText()
        assertTrue(text.contains("\"saveVersion\":8"))
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertTrue(c.callSheet.isEmpty)
        assertTrue(c.practicePlans.isEmpty())
        assertTrue(c.settings.simStopInjury && c.settings.simStopBigGame)
        val week = c.week
        SimAhead.run(c, SimTarget.NEXT_WEEK)
        assertEquals(week + 1, c.week)
    }
}
