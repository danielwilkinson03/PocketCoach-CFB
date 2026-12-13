package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.PositionGroup
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Development
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Focus
import com.pocketcoach.engine.season.Intensity
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DevelopmentTest {
    private val pack = DataPackLoader.load()

    /** Plays a regular season. [practice] sets the user's week before each game (null = staff default). */
    private fun playSeason(c: Career, practice: ((Career) -> Unit)?) {
        var guard = 0
        while (c.phase == SeasonPhase.REGULAR && guard++ < 40) {
            if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); continue }
            practice?.invoke(c)
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
    }

    /** Average overall gain of players present at both points who had room to grow. */
    private fun avgGain(before: List<Player>, after: List<Player>): Double {
        val now = after.associateBy { it.id }
        return before.filter { it.potential - it.overall >= 4 }.mapNotNull { b -> now[b.id]?.let { it.overall - b.overall } }.average()
    }

    private fun hardFocusWeek(c: Career) {
        PositionGroup.entries.forEach { c.prep.practice[it] = MutableList(4) { Intensity.HARD } }
        c.prep.focus = Focus.PASSING
        c.prep.rested.clear()
        c.prep.practiceSet = true
    }

    @Test
    fun everyoneGrowsByTheSameModestRules() {
        // Three careers: one season's injuries and results move a single roster's average by a few tenths.
        val gains = (43L..45L).map { seed ->
            val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, seed)
            val userBefore = c.roster.toList()
            val cpuIds = c.teams.map { it.id }.filter { it != c.userTeamId }.take(25)
            // Fresh rosters (no weeks yet) for the same teams, to compare against end of season.
            val cpuStart = cpuIds.associateWith { id ->
                com.pocketcoach.engine.season.League.roster(c, id).players
            }
            playSeason(c, null)
            avgGain(userBefore, c.roster) to cpuIds.map { id -> avgGain(cpuStart[id]!!, SeasonEngine.computerTeam(c, id).players) }.average()
        }
        val user = gains.map { it.first }.average()
        val cpu = gains.map { it.second }.average()
        println("In-season gain with staff practice: user %.2f, computer %.2f".format(user, cpu))
        assertTrue(cpu in 0.8..2.5, "computer teams grow a little in season: $cpu")
        assertTrue(user in 0.8..2.5, "user team grows a little in season: $user")
        // Same weekly rules; the gap is roster make-up (which players still have room), about 0.5 over these careers.
        assertTrue(kotlin.math.abs(user - cpu) < 0.8, "same rules for everyone: user $user vs computer $cpu")
    }

    @Test
    fun maxPracticeIsAnEdgeNotARunaway() {
        val a = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, 7)
        val b = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, 7)
        val before = a.roster.toList()
        playSeason(a, null)
        playSeason(b, ::hardFocusWeek)
        val staff = avgGain(before, a.roster)
        val hard = avgGain(before, b.roster)
        println("In-season gain: staff %.2f, hard + focus every week %.2f".format(staff, hard))
        assertTrue(hard > staff, "practice choices matter: $hard vs $staff")
        assertTrue(hard < staff * 1.6 && hard < 3.5, "no runaway: $hard vs $staff")
    }

    @Test
    fun computerGrowthIsStableAndOnlyGoesUp() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, 3)
        val info = c.info("ohio-state")
        val fresh = com.pocketcoach.engine.sim.TeamFactory.aiTeam(info, c.worldSeed, c.season).players
        val seed = 99L
        val w5 = Development.growComputerRoster(fresh, seed, 5)
        val w10 = Development.growComputerRoster(fresh, seed, 10)
        assertEquals(w5.map { it.overall }, Development.growComputerRoster(fresh, seed, 5).map { it.overall })
        w5.indices.forEach { i ->
            assertTrue(w5[i].overall >= fresh[i].overall && w10[i].overall >= w5[i].overall)
            assertTrue(w10[i].overall <= maxOf(fresh[i].potential, fresh[i].overall) + 1)
        }
    }
}
