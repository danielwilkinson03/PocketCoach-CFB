package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.sim.DefCall
import com.pocketcoach.engine.sim.DefStyle
import com.pocketcoach.engine.sim.FixTarget
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.Halftime
import com.pocketcoach.engine.sim.HalftimeChoices
import com.pocketcoach.engine.sim.HalftimeSpeech
import com.pocketcoach.engine.sim.OffConcept
import com.pocketcoach.engine.sim.OffStyle
import com.pocketcoach.engine.sim.PatChoice
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.Tempo
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Halftime speeches and second-half styles. */
class HalftimeTest {
    private val pack = DataPackLoader.load()

    private fun career(role: Role): Career =
        SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", role, Difficulty.NORMAL, 99).also {
            while (it.userGameThisWeek() == null) SeasonEngine.endWeek(it)
            SeasonEngine.prepareForGame(it)
        }

    private var n = 0
    private fun playToHalftime(sim: GameSim) {
        while (!sim.atHalftime && sim.pending() != Pending.Over) step(sim)
    }

    private fun step(sim: GameSim) {
        run {
            when (sim.pending()) {
                is Pending.OffenseCall -> sim.submitOffense(listOf("inside_zone", "mesh", "four_verts", "smash")[n % 4], false, Tempo.NORMAL, 10)
                is Pending.DefenseCall -> sim.submitDefense(listOf("c3_sky", "c1_press", "c2_zone")[n % 3], 8)
                is Pending.FourthDown -> sim.decideFourth(FourthDownChoice.PUNT)
                is Pending.Pat -> sim.decidePat(PatChoice.KICK)
                else -> sim.simNext(false)
            }
            n++
        }
    }

    @Test
    fun speechesAreModestAndFollowTheirRules() {
        val rng = Random(1)
        repeat(200) {
            for (diff in listOf(-21, -3, 0, 14)) for (chem in -1..1) {
                val calm = Halftime.speak(HalftimeSpeech.CALM, null, diff, chem, rng)
                assertTrue(calm.lift > 0 && calm.lift <= Halftime.MAX_LIFT, "calm never backfires")
                val fiery = Halftime.speak(HalftimeSpeech.FIERY, null, diff, chem, rng)
                assertTrue(fiery.lift in -0.1..Halftime.MAX_LIFT)
                val fix = Halftime.speak(HalftimeSpeech.FIX, FixTarget.RUN_DEFENSE, diff, chem, rng)
                assertEquals(0.0, fix.lift); assertEquals(FixTarget.RUN_DEFENSE, fix.fix); assertTrue(fix.fixLift in 0.08..0.16)
                assertEquals(0.0, Halftime.speak(HalftimeSpeech.NONE, null, diff, chem, rng).lift)
            }
        }
        // A fiery speech lands more often with a close locker room than a fractured one.
        fun works(chem: Int) = (1..2000).count { Halftime.speak(HalftimeSpeech.FIERY, null, -10, chem, rng).lift > 0 }
        assertTrue(works(1) > works(-1) + 400, "close room ${works(1)} vs fractured ${works(-1)}")
    }

    @Test
    fun stylesShiftTheStaffsCalls() {
        fun base() = OffConcept.entries.associateWith { 1.0 }.toMutableMap()
        val run = base().also { Halftime.applyOffStyle(OffStyle.RUN_FIRST, it) }
        val pass = base().also { Halftime.applyOffStyle(OffStyle.PASS_FIRST, it) }
        assertTrue(run.getValue(OffConcept.INSIDE_RUN) > pass.getValue(OffConcept.INSIDE_RUN))
        assertTrue(run.getValue(OffConcept.MEDIUM_PASS) < pass.getValue(OffConcept.MEDIUM_PASS))
        val safe = base().also { Halftime.applyOffStyle(OffStyle.BALL_CONTROL, it) }
        val bold = base().also { Halftime.applyOffStyle(OffStyle.AGGRESSIVE, it) }
        assertTrue(safe.getValue(OffConcept.DEEP_SHOT) < bold.getValue(OffConcept.DEEP_SHOT))
        val d = DefCall.entries.associateWith { 1.0 }.toMutableMap().also { Halftime.applyDefStyle(DefStyle.PRESSURE, it) }
        assertEquals(2.0, d.getValue(DefCall.BLITZ))
    }

    @Test
    fun headCoachSpeechAndStylesSurviveASavedGame() {
        val c = career(Role.HC)
        val setup = SeasonEngine.gameSetup(c, PlayMode.FULL, true, true)
        val sim = GameSim(setup)
        playToHalftime(sim)
        assertTrue(sim.atHalftime)
        val us = sim.team(setup.userSide)
        val them = sim.team(setup.userSide.other())
        // The computer staff already made its adjustments as the half ended.
        assertTrue(sim.staffHalftime.containsKey(setup.userSide.other()))
        sim.halftimeChanges(true, true, us.gamePlan, choices = HalftimeChoices(HalftimeSpeech.FIX, FixTarget.PASS_DEFENSE, OffStyle.RUN_FIRST, DefStyle.PRESSURE))
        assertEquals(OffStyle.RUN_FIRST, us.offStyle); assertEquals(DefStyle.PRESSURE, us.defStyle)
        assertEquals(FixTarget.PASS_DEFENSE, us.fix); assertEquals(0.0, us.liftOff)
        val theirOff = them.offStyle
        repeat(40) { if (sim.pending() != Pending.Over) step(sim) }
        val again = GameSim.replay(SeasonEngine.gameSetup(c, PlayMode.FULL, true, true), sim.actions)
        assertEquals(sim.homeScore to sim.awayScore, again.homeScore to again.awayScore)
        assertEquals(sim.plays.size, again.plays.size)
        val us2 = again.team(setup.userSide)
        assertEquals(OffStyle.RUN_FIRST, us2.offStyle); assertEquals(FixTarget.PASS_DEFENSE, us2.fix)
        assertEquals(theirOff, again.team(setup.userSide.other()).offStyle)
    }

    @Test
    fun coordinatorTalksOnlyToHisOwnSide() {
        val c = career(Role.OC)
        val setup = SeasonEngine.gameSetup(c, PlayMode.FULL, true, false)
        val sim = GameSim(setup)
        playToHalftime(sim)
        val us = sim.team(setup.userSide)
        val staffDef = us.defStyle
        val staffLiftDef = us.liftDef
        assertEquals(setOf(com.pocketcoach.engine.model.Side.OFFENSE), sim.halftimeScope())
        sim.halftimeChanges(true, false, us.gamePlan, choices = HalftimeChoices(HalftimeSpeech.FIX, FixTarget.RUN_DEFENSE, OffStyle.AGGRESSIVE, DefStyle.PRESSURE))
        assertEquals(OffStyle.AGGRESSIVE, us.offStyle)
        assertEquals(staffDef, us.defStyle, "the DC's call stands")
        assertEquals(staffLiftDef, us.liftDef)
        assertTrue(us.fix != FixTarget.RUN_DEFENSE, "an OC can't fix the run defense")
    }

    @Test
    fun speechesFadeInTheFourthQuarter() {
        val c = career(Role.HC)
        val setup = SeasonEngine.gameSetup(c, PlayMode.FULL, true, true)
        val sim = GameSim(setup)
        playToHalftime(sim)
        val us = sim.team(setup.userSide)
        sim.halftimeChanges(true, true, us.gamePlan, choices = HalftimeChoices(HalftimeSpeech.CALM))
        val full = us.liftOff
        assertTrue(full > 0)
        while (sim.quarter < 4 && sim.pending() != Pending.Over) step(sim)
        assertEquals(full / 2, us.liftOff, 1e-9)
    }
}
