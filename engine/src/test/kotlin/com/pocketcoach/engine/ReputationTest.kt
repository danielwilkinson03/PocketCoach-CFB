package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.OffseasonStep
import com.pocketcoach.engine.season.Reputation
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.SeasonRecord
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Reputation follows a resume with diminishing returns; prestige drifts toward results and brand. */
class ReputationTest {
    private val pack = DataPackLoader.load()

    private fun career(team: String = "iowa", role: Role = Role.HC) =
        SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NO_FIRING, 5)

    /** Adds a finished season with this grade and moves reputation, like the season review does. */
    private fun season(c: Career, grade: Int, finish: String = "Bowl team") {
        val before = c.reputation
        c.history += SeasonRecord(c.season + c.history.size, c.userTeamId, c.role, 8, 4, finish, 2, 3, grade, before)
        Reputation.closeSeason(c)
    }

    @Test
    fun aSolidCoachSettlesWhereTheResumeSaysAndNeverMaxesOut() {
        val c = career()
        c.reputation = 30
        val path = mutableListOf<Int>()
        repeat(10) { season(c, 65); path += c.reputation }
        assertTrue(path.all { it <= 68 }, "a 65-grade coach never runs past the resume: $path")
        assertTrue(path.last() >= 60, "but he does get there: $path")
        assertTrue(path[0] < 50, "not in one season: $path")
    }

    @Test
    fun onlyTitlesGetYouToTheTopAndItTakesYears() {
        val c = career()
        c.reputation = 50
        val path = mutableListOf<Int>()
        repeat(6) { season(c, 100, "National champion"); path += c.reputation }
        assertTrue(path[0] < 75 && path[1] < 90, "no overnight legends: $path")
        assertTrue(path.last() >= 95, "a dynasty does reach the top: $path")
        // Great but title-less seasons keep you in the 80s, not 100.
        val d = career()
        d.reputation = 50
        repeat(10) { season(d, 85) }
        assertTrue(d.reputation in 80..86, "title-less 85s settle in the 80s: ${d.reputation}")
    }

    @Test
    fun badYearsCostAndLegacyCushionsTheFall() {
        val c = career()
        c.reputation = 80
        repeat(4) { season(c, 80) }
        val before = c.reputation
        season(c, 25)
        assertTrue(before - c.reputation >= 5, "a bad year hurts: $before -> ${c.reputation}")
        repeat(3) { season(c, 25) }
        assertTrue(c.reputation <= 45, "years of losing sink you: ${c.reputation}")
        val champ = career()
        champ.reputation = 95
        repeat(3) { season(champ, 100, "National champion") }
        season(champ, 25)
        assertTrue(champ.reputation >= 80, "three rings soften one bad year: ${champ.reputation}")
    }

    @Test
    fun smallBumpsShrinkNearTheTop() {
        val c = career()
        c.reputation = 40; Reputation.nudge(c, 3); assertEquals(43, c.reputation)
        c.reputation = 60; Reputation.nudge(c, 3); assertEquals(62, c.reputation)
        c.reputation = 80; Reputation.nudge(c, 3); assertEquals(81, c.reputation)
        c.reputation = 95; Reputation.nudge(c, 3); assertEquals(95, c.reputation)
        c.reputation = 95; Reputation.nudge(c, -3); assertEquals(92, c.reputation)
    }

    @Test
    fun seasonGradesFitTheJob() {
        val c = career("georgia")
        val us = c.userSeason
        us.wins = 7; us.losses = 5; us.rank = 0
        val meh = Reputation.seasonGrade(c, 0, 3)
        us.wins = 11; us.losses = 1; us.rank = 4; us.confChampion = true
        val great = Reputation.seasonGrade(c, 3, 3)
        assertTrue(meh < 50, "7-5 at Georgia is a bad year: $meh")
        assertTrue(great in 85..94, "11-1 SEC champs is a great year, but not a title: $great")
        val k = career("kent-state")
        k.userSeason.wins = 7; k.userSeason.losses = 5; k.userSeason.rank = 0
        val kent = Reputation.seasonGrade(k, 3, 3)
        assertTrue(kent > meh, "7-5 at Kent State beats 7-5 at Georgia: $kent vs $meh")
        val oc = career("kent-state", Role.OC)
        oc.userSeason.wins = 7; oc.userSeason.losses = 5; oc.userSeason.rank = 0
        assertTrue(Reputation.seasonGrade(oc, 3, 3) < kent, "coordinators get less of the credit")
    }

    private fun playSeason(c: Career) {
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 60) {
            if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); continue }
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
        SeasonEngine.reviewSeason(c)
    }

    /** Six seasons: the prestige spread holds, blue bloods stay blue, nobody piles up at 99, and the user's reputation is graded. */
    @Test
    fun prestigeKeepsTheCountryShapedLikeTheRealOne() {
        val c = career()
        val start = c.teams.associate { it.id to it.prestige }
        repeat(6) {
            playSeason(c)
            val rec = c.history.last()
            assertTrue(rec.grade in 0..100 && rec.reputationBefore >= 0 && rec.reputationAfter == c.reputation, "season graded: ${rec.grade}")
            SeasonEngine.beginOffseason(c, null)
            var guard = 0
            while (c.offseasonStep != OffseasonStep.NONE && guard++ < 20) SeasonEngine.advanceOffseason(c)
        }
        val now = c.teams.map { it.prestige }
        assertTrue(now.count { it >= 97 } <= 2, "prestige doesn't pile up at the cap: ${now.sortedDescending().take(10)}")
        assertTrue(now.count { it >= 80 } in 5..20, "a real group of elite programs: ${now.sortedDescending().take(20)}")
        assertTrue(now.count { it <= 25 } >= 8, "and a real bottom: ${now.sorted().take(15)}")
        for (id in listOf("ohio-state", "georgia", "alabama", "texas")) {
            assertTrue(c.ts(id)!!.prestige >= 75, "$id stays a blue blood: ${start[id]} -> ${c.ts(id)!!.prestige}")
        }
        val moves = c.teams.map { kotlin.math.abs(it.prestige - start[it.id]!!) }
        assertTrue(moves.average() in 2.0..15.0, "programs rise and fall, but slowly (average move ${moves.average()})")
    }

    @Test
    fun oldSavesWithoutGradesStillGradeTheNextSeason() {
        val text = javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertTrue(c.history.all { it.grade == -1 }, "old seasons have no grade")
        val before = c.reputation
        playSeason(c)
        val rec = c.history.last()
        assertTrue(rec.grade >= 0, "the new season is graded")
        assertTrue(kotlin.math.abs(c.reputation - before) <= 30, "reputation moves sensibly from an old save: $before -> ${c.reputation}")
    }
}
