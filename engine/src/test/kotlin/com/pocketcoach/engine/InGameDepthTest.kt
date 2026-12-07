package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.model.Side
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.WeekPlanner
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PatChoice
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.SubMode
import com.pocketcoach.engine.sim.Tempo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Changing the depth chart during a game, and subbing in the backups in a blowout. */
class InGameDepthTest {
    private val pack = DataPackLoader.load()

    private fun career(role: Role, team: String = "texas"): Career =
        SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NORMAL, 99).also {
            while (it.userGameThisWeek() == null) SeasonEngine.endWeek(it)
            SeasonEngine.prepareForGame(it)
        }

    private fun step(sim: GameSim, n: Int) {
        when (sim.pending()) {
            is Pending.OffenseCall -> sim.submitOffense(listOf("inside_zone", "mesh", "four_verts", "smash")[n % 4], false, Tempo.NORMAL, 10)
            is Pending.DefenseCall -> sim.submitDefense(listOf("c3_sky", "c1_press", "c2_zone")[n % 3], 8)
            is Pending.FourthDown -> sim.decideFourth(FourthDownChoice.PUNT)
            is Pending.Pat -> sim.decidePat(PatChoice.KICK)
            else -> sim.simNext(false)
        }
    }

    @Test
    fun benchingTheStarterLastsTheGameAndSurvivesASavedGame() {
        val c = career(Role.HC)
        val weeklyQbs = WeekPlanner.ordered(c, Position.QB).map { it.id }
        val setup = SeasonEngine.gameSetup(c, PlayMode.FULL, true, true)
        val sim = GameSim(setup)
        repeat(20) { step(sim, it) }
        val us = sim.team(setup.userSide)
        val starter = us.qb
        val backup = us.depthOrder(Position.QB).first { it.id != starter.id && !it.injured }
        sim.moveInDepth(Position.QB, backup.id, 0)
        assertEquals(backup.id, us.qb.id, "the backup QB takes the next snap")
        repeat(30) { step(sim, 100 + it) }
        // The weekly depth chart is untouched.
        assertEquals(weeklyQbs, WeekPlanner.ordered(c, Position.QB).map { it.id })
        // A saved game in progress replays with the change.
        val again = GameSim.replay(SeasonEngine.gameSetup(c, PlayMode.FULL, true, true), sim.actions)
        assertEquals(sim.homeScore to sim.awayScore, again.homeScore to again.awayScore)
        assertEquals(sim.plays.size, again.plays.size)
        assertEquals(backup.id, again.team(setup.userSide).qb.id)
        // A new game starts from the weekly chart again.
        val fresh = GameSim(setup)
        assertEquals(starter.id, fresh.team(setup.userSide).qb.id)
    }

    @Test
    fun backupsInAndStartersBackOnOneTap() {
        val c = career(Role.HC)
        val setup = SeasonEngine.gameSetup(c, PlayMode.FULL, true, true)
        val sim = GameSim(setup)
        val us = sim.team(setup.userSide)
        val qb1 = us.qb.id
        val lb1 = us.lbs.map { it.id }
        val k = us.kicker.id
        sim.setSubs(Side.OFFENSE, SubMode.BACKUPS)
        sim.setSubs(Side.DEFENSE, SubMode.BACKUPS)
        assertTrue(us.qb.id != qb1 && us.lbs.none { it.id in lb1 }, "backups play")
        assertEquals(k, us.kicker.id, "the kicker stays")
        assertEquals(setOf(Side.OFFENSE, Side.DEFENSE), sim.userRestingSides())
        sim.toggleBackups()
        assertEquals(qb1, us.qb.id)
        assertEquals(SubMode.STARTERS, us.subs(Side.OFFENSE))
        assertTrue(sim.userRestingSides().isEmpty())
    }

    @Test
    fun yourCallBeatsTheStaffsBlowoutRule() {
        val c = career(Role.HC)
        val setup = SeasonEngine.gameSetup(c, PlayMode.FULL, true, true)
        val sim = GameSim(setup)
        val us = sim.team(setup.userSide)
        val qb1 = us.qb.id
        us.resting = true // the staff's rule pulled the starters
        assertTrue(us.qb.id != qb1)
        sim.setSubs(Side.OFFENSE, SubMode.STARTERS)
        assertEquals(qb1, us.qb.id, "starters stay in when you say so")
        assertTrue(us.restingNow(Side.DEFENSE), "the defense still follows the staff")
        sim.setSubs(Side.OFFENSE, SubMode.AUTO)
        assertTrue(us.qb.id != qb1)
    }

    @Test
    fun coordinatorsOnlyRunTheirOwnSide() {
        val c = career(Role.OC)
        val setup = SeasonEngine.gameSetup(c, PlayMode.FULL, false, false)
        val sim = GameSim(setup)
        assertEquals(setOf(Side.OFFENSE), sim.userDepthSides)
        val us = sim.team(setup.userSide)
        val lb1 = us.lbs.first()
        val other = us.depthOrder(Position.LB).last()
        sim.moveInDepth(Position.LB, other.id, 0)
        assertEquals(lb1.id, us.lbs.first().id, "an OC can't reorder the linebackers")
        sim.setSubs(Side.DEFENSE, SubMode.BACKUPS)
        assertFalse(us.restingNow(Side.DEFENSE))
        val k1 = us.kicker.id
        us.depthOrder(Position.K).lastOrNull()?.let { sim.moveInDepth(Position.K, it.id, 0) }
        assertEquals(k1, us.kicker.id, "kickers belong to the head coach")
        assertTrue(sim.actions.isEmpty(), "nothing recorded")
    }
}
