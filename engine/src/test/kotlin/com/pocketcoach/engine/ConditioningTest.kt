package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.PositionGroup
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Conditioning
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.OffseasonStep
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.SummerChoice
import com.pocketcoach.engine.season.SummerFocus
import com.pocketcoach.engine.season.SummerLoad
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConditioningTest {
    private val pack = DataPackLoader.load()

    private fun simSeason(c: Career) {
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 40) {
            if (c.userGameThisWeek() == null) {
                if (c.phase == SeasonPhase.POSTSEASON && c.champion != null) { SeasonEngine.reviewSeason(c); break }
                SeasonEngine.endWeek(c); continue
            }
            SeasonEngine.prepareForGame(c)
            val sim = com.pocketcoach.engine.sim.GameSim(SeasonEngine.gameSetup(c, com.pocketcoach.engine.sim.PlayMode.QUICK_SIM, true, false))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
        if (c.phase != SeasonPhase.REVIEW) SeasonEngine.reviewSeason(c)
    }

    private fun avgChange(c: Career, g: PositionGroup, choice: SummerChoice, pick: (com.pocketcoach.engine.model.Player) -> Int): Double {
        val ps = c.roster.filter { it.position.group == g }
        val rng = Random(4)
        var total = 0.0
        repeat(20) { ps.forEach { p -> total += pick(Conditioning.condition(p, choice, 1.0, rng)) - pick(p) } }
        return total / (20 * ps.size)
    }

    @Test
    fun focusesHaveRealTradeoffs() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "georgia", Role.HC, Difficulty.NO_FIRING, 3)
        val speed = SummerChoice(SummerFocus.SPEED)
        val strength = SummerChoice(SummerFocus.STRENGTH)
        // Speed work: faster, a little less strong.
        assertTrue(avgChange(c, PositionGroup.WR, speed) { it.ratings.speed } > 1.0)
        assertTrue(avgChange(c, PositionGroup.WR, speed) { it.ratings.strength } < 0)
        // Strength work: stronger and heavier, a step slower.
        assertTrue(avgChange(c, PositionGroup.OL, strength) { it.ratings.strength } > 1.0)
        assertTrue(avgChange(c, PositionGroup.OL, strength) { it.weight } > 3)
        assertTrue(avgChange(c, PositionGroup.OL, strength) { it.ratings.speed } < 0)
        // A well-matched focus helps a little; a mismatched one costs a little. Never more than about 2 overall.
        val wrSpeed = avgChange(c, PositionGroup.WR, speed) { it.overall }
        val olSpeed = avgChange(c, PositionGroup.OL, speed) { it.overall }
        val olStrength = avgChange(c, PositionGroup.OL, strength) { it.overall }
        assertTrue(wrSpeed in 0.2..2.0, "WR speed work $wrSpeed")
        assertTrue(olStrength in 0.2..2.0, "OL strength work $olStrength")
        assertTrue(olSpeed < olStrength, "OL speed work $olSpeed is worse than strength work")
        // Pushing makes bigger changes.
        val pushed = avgChange(c, PositionGroup.WR, SummerChoice(SummerFocus.SPEED, SummerLoad.PUSH)) { it.ratings.speed }
        assertTrue(pushed > avgChange(c, PositionGroup.WR, speed) { it.ratings.speed })
        // Endurance and recovery change stamina and durability.
        assertTrue(avgChange(c, PositionGroup.DL, SummerChoice(SummerFocus.ENDURANCE)) { it.ratings.stamina } > 3)
        assertTrue(avgChange(c, PositionGroup.DL, SummerChoice(SummerFocus.RECOVERY)) { it.ratings.injury } > 2)
    }

    @Test
    fun freshmenChangeMostAndGainsStopAtPotential() {
        assertTrue(Conditioning.yearScale(ClassYear.FR) > Conditioning.yearScale(ClassYear.SR))
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "alabama", Role.HC, Difficulty.NO_FIRING, 8)
        val p = c.roster.first { it.position.group == PositionGroup.WR }
        val capped = p.copy(potential = p.overall)
        repeat(30) {
            val n = Conditioning.condition(capped, SummerChoice(SummerFocus.SPEED, SummerLoad.PUSH), 1.2, Random(it))
            assertTrue(n.overall <= capped.overall, "no overall gain past potential")
        }
    }

    @Test
    fun onlyPushingRisksInjuryAndRecoveryNever() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "lsu", Role.HC, Difficulty.NO_FIRING, 2)
        val p = c.roster.first()
        assertEquals(0.0, Conditioning.injuryChance(p, SummerChoice(SummerFocus.STRENGTH)))
        assertEquals(0.0, Conditioning.injuryChance(p, SummerChoice(SummerFocus.RECOVERY, SummerLoad.PUSH)))
        val risk = Conditioning.injuryChance(p, SummerChoice(SummerFocus.STRENGTH, SummerLoad.PUSH))
        assertTrue(risk in 0.005..0.05, "push risk $risk")
    }

    @Test
    fun coordinatorsOnlySetTheirSide() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "oregon", Role.OC, Difficulty.NO_FIRING, 2)
        Conditioning.setChoice(c, PositionGroup.WR, SummerChoice(SummerFocus.ENDURANCE))
        Conditioning.setChoice(c, PositionGroup.DB, SummerChoice(SummerFocus.ENDURANCE))
        assertEquals(SummerFocus.ENDURANCE, Conditioning.choiceFor(c, PositionGroup.WR).focus)
        assertEquals(Conditioning.staffPick(PositionGroup.DB), Conditioning.choiceFor(c, PositionGroup.DB))
        assertFalse(Conditioning.userSets(Role.DC, PositionGroup.QB))
    }

    @Test
    fun summerRunsAfterTheDraftAndBeforeTheSeason() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NO_FIRING, 6)
        simSeason(c)
        SeasonEngine.beginOffseason(c, null)
        while (c.offseasonStep != OffseasonStep.SUMMER) SeasonEngine.advanceOffseason(c)
        PositionGroup.entries.forEach { Conditioning.setChoice(c, it, SummerChoice(SummerFocus.STRENGTH, SummerLoad.PUSH)) }
        val before = c.roster.filter { it.position.group == PositionGroup.OL }.sumOf { it.ratings.strength }
        val back = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(SummerFocus.STRENGTH, back.summer.plan[PositionGroup.OL]?.focus)
        SeasonEngine.advanceOffseason(c)
        assertEquals(SeasonPhase.REGULAR, c.phase)
        assertEquals(c.season, c.summer.reportSeason)
        assertTrue(c.summer.report.size >= PositionGroup.entries.size - 1)
        assertTrue(c.roster.filter { it.position.group == PositionGroup.OL }.sumOf { it.ratings.strength } > before)
    }

    @Test
    fun versionThirteenSaveLoadsWithAnEmptySummerPlan() {
        val text = javaClass.classLoader!!.getResource("saves/v13.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertTrue(c.summer.plan.isEmpty())
        assertEquals(0, c.summer.reportSeason)
        assertEquals(Conditioning.staffPick(PositionGroup.OL), Conditioning.choiceFor(c, PositionGroup.OL))
    }
}
