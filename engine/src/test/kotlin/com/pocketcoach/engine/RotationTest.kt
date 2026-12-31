package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.model.Side
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PatChoice
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.Rotation
import com.pocketcoach.engine.sim.RotationPlan
import com.pocketcoach.engine.sim.SubMode
import com.pocketcoach.engine.sim.Tempo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** In-game energy, position-group rotation, and hurry-up tempo wearing out a defense. */
class RotationTest {
    private val pack = DataPackLoader.load()

    private fun career(role: Role = Role.HC, team: String = "texas", seed: Long = 99): Career =
        SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NORMAL, seed).also {
            while (it.userGameThisWeek() == null) SeasonEngine.endWeek(it)
            SeasonEngine.prepareForGame(it)
        }

    private fun playAll(sim: GameSim, tempo: Tempo = Tempo.NORMAL, onSnap: (GameSim) -> Unit = {}) {
        var n = 0
        while (!sim.isOver && n++ < 600) {
            when (sim.pending()) {
                is Pending.OffenseCall -> sim.submitOffense(listOf("inside_zone", "mesh", "four_verts", "smash")[n % 4], false, tempo, 10)
                is Pending.DefenseCall -> sim.submitDefense(listOf("c3_sky", "c1_press", "c2_zone")[n % 3], 8)
                is Pending.FourthDown -> sim.decideFourth(FourthDownChoice.PUNT)
                is Pending.Pat -> sim.decidePat(PatChoice.KICK)
                Pending.Over -> {}
                else -> sim.simNext(false)
            }
            onSnap(sim)
        }
    }

    @Test
    fun playersTireAndTheDefensiveLineRotates() {
        // Summed over five games: one game's split swings a lot with the score and the opponent's play calls.
        var lowest = 100
        var starterSnaps = 0
        var backupSnaps = 0
        for (seed in 95L..99L) {
            val c = career(seed = seed)
            // No in-game injuries here, so only rotation decides who plays.
            val setup = SeasonEngine.gameSetup(c, PlayMode.FULL, true, true).copy(injuries = false)
            val sim = GameSim(setup)
            val us = sim.team(setup.userSide)
            val dl = us.depthOrder(Position.DL).filter { !it.injured }
            val qbs = us.depthOrder(Position.QB).filter { !it.injured }
            // Starters stay in even in a blowout, so only rotation decides who plays.
            sim.setSubs(Side.OFFENSE, SubMode.STARTERS)
            sim.setSubs(Side.DEFENSE, SubMode.STARTERS)
            playAll(sim) { lowest = minOf(lowest, it.team(setup.userSide).groupEnergy(Position.DL)) }
            starterSnaps += dl.take(4).sumOf { us.snaps(it.id) }
            backupSnaps += dl.drop(4).sumOf { us.snaps(it.id) }
            assertEquals(0, qbs.drop(1).sumOf { us.snaps(it.id) }, "the quarterback plays every snap")
        }
        assertTrue(lowest < 90, "the defensive line wears down during drives (lowest $lowest)")
        assertTrue(backupSnaps > starterSnaps / 5, "backup linemen get real snaps (starters $starterSnaps, backups $backupSnaps)")
        assertTrue(starterSnaps > backupSnaps, "starters still play most of the snaps")
    }

    @Test
    fun ridingTheStartersMeansMoreSnapsForThemAndLessEnergy() {
        fun dlStarterSnapsOnce(plan: RotationPlan, seed: Long): Triple<Int, Int, Double> {
            val c = career(seed = seed)
            c.rotation[Position.DL] = plan
            val setup = SeasonEngine.gameSetup(c, PlayMode.FULL, true, true)
            val sim = GameSim(setup)
            val us = sim.team(setup.userSide)
            val starters = us.depthOrder(Position.DL).filter { !it.injured }.take(4)
            var energy = 0.0
            var count = 0
            playAll(sim) { energy += it.team(setup.userSide).groupEnergy(Position.DL); count++ }
            val all = us.depthOrder(Position.DL).sumOf { us.snaps(it.id) }
            return Triple(starters.sumOf { us.snaps(it.id) }, all, energy / count)
        }
        // Six games, not one: a single game can turn into a blowout where the backups finish it (three flipped on one seed
        // when the December 2026 two-point tuning changed how games play out).
        fun dlStarterSnaps(plan: RotationPlan): Pair<Int, Double> {
            val games = listOf(99L, 100L, 101L, 102L, 103L, 104L).map { dlStarterSnapsOnce(plan, it) }
            return games.sumOf { it.first } * 100 / games.sumOf { it.second } to games.map { it.third }.average()
        }
        val (heavySnaps, heavyEnergy) = dlStarterSnaps(RotationPlan.HEAVY)
        val (ironSnaps, ironEnergy) = dlStarterSnaps(RotationPlan.STARTERS)
        assertTrue(ironSnaps > heavySnaps, "riding the starters gives them a bigger share of the snaps ($ironSnaps vs $heavySnaps)")
        assertTrue(heavyEnergy > ironEnergy, "a heavy rotation keeps fresher legs on the field ($heavyEnergy vs $ironEnergy)")
    }

    @Test
    fun hurryUpWearsOutTheDefense() {
        fun theirDefenseEnergyOnce(tempo: Tempo, seed: Long): Double {
            val c = career(Role.OC)
            val setup = SeasonEngine.gameSetup(c, PlayMode.FULL, true, false).copy(seed = seed)
            val sim = GameSim(setup)
            val them = sim.team(setup.userSide.other())
            var sum = 0.0
            var n = 0
            playAll(sim, tempo) {
                if (it.possession == setup.userSide && !it.isOver) {
                    sum += listOf(Position.DL, Position.LB, Position.CB, Position.S).map { p -> them.groupEnergy(p) }.average(); n++
                }
            }
            return sum / n
        }
        // Eight games, not one: who has to go hurry-up late in a single close game can hide the effect.
        fun theirDefenseEnergy(tempo: Tempo) = (99L..106L).map { theirDefenseEnergyOnce(tempo, it) }.average()
        val normal = theirDefenseEnergy(Tempo.NORMAL)
        val hurry = theirDefenseEnergy(Tempo.HURRY)
        println("their defense: energy %.1f at normal tempo, %.1f at hurry-up".format(normal, hurry))
        assertTrue(hurry < normal - 2, "a hurry-up offense keeps the defense on the field tired ($hurry vs $normal)")
    }

    @Test
    fun rotationChangesReplayAndCarryIntoTheNextGame() {
        val c = career()
        val setup = SeasonEngine.gameSetup(c, PlayMode.FULL, true, true)
        val sim = GameSim(setup)
        var n = 0
        playAll(sim) { if (n++ == 40) it.setRotation(Position.RB, RotationPlan.HEAVY) }
        assertEquals(RotationPlan.HEAVY, sim.team(setup.userSide).rotation(Position.RB))
        val again = GameSim.replay(SeasonEngine.gameSetup(c, PlayMode.FULL, true, true), sim.actions)
        assertEquals(sim.homeScore to sim.awayScore, again.homeScore to again.awayScore)
        assertEquals(sim.plays.size, again.plays.size)
        SeasonEngine.finishUserGame(c, sim)
        assertEquals(RotationPlan.HEAVY, c.rotation[Position.RB])
        assertTrue(Position.DL !in c.rotation, "groups left on the staff default aren't stored")
        // And it survives a save.
        assertEquals(RotationPlan.HEAVY, SaveCodec.decode(SaveCodec.encode(c)).rotation[Position.RB])
    }

    @Test
    fun aCoordinatorOnlyRotatesHisOwnSide() {
        val c = career(Role.OC)
        val setup = SeasonEngine.gameSetup(c, PlayMode.FULL, true, false)
        val sim = GameSim(setup)
        sim.setRotation(Position.DL, RotationPlan.STARTERS)
        sim.setRotation(Position.WR, RotationPlan.HEAVY)
        val us = sim.team(setup.userSide)
        assertEquals(Rotation.default(Position.DL), us.rotation(Position.DL))
        assertEquals(RotationPlan.HEAVY, us.rotation(Position.WR))
    }

    @Test
    fun aVersionTwelveSaveLoadsWithStaffDefaults() {
        val text = javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText()
        assertTrue(text.contains("\"saveVersion\":12"))
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertTrue(c.rotation.isEmpty())
    }
}
