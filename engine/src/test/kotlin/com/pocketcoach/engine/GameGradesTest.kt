package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.exhibition.CallGrader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.GameGrades
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.MomentKind
import com.pocketcoach.engine.sim.PlayMode
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GameGradesTest {
    private val pack = DataPackLoader.load()

    private fun stats(xs: List<Int>): Pair<Double, Double> {
        val m = xs.average()
        return m to sqrt(xs.sumOf { (it - m) * (it - m) } / xs.size)
    }

    /** Grades sit on the film-grade scale: an ordinary day in the 60s, a real spread, both sidelines alike. */
    @Test
    fun gradesSpreadLikeFilmGrades() {
        val hc = mutableListOf<Int>(); val oc = mutableListOf<Int>(); val dc = mutableListOf<Int>()
        val winners = mutableListOf<Int>(); val losers = mutableListOf<Int>()
        for ((team, seed) in listOf("tulane" to 3L, "alabama" to 4L, "kansas" to 5L, "oregon" to 6L)) {
            val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, Role.HC, Difficulty.NORMAL, seed)
            var guard = 0
            while (c.phase != SeasonPhase.REVIEW && guard++ < 40) {
                if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); continue }
                SeasonEngine.prepareForGame(c)
                val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false))
                sim.simToEnd()
                SeasonEngine.finishUserGame(c, sim)
                val r = c.grades.games.first()
                assertEquals(6, r.coaches.size)
                for (g in r.coaches) {
                    when (g.role) { Role.HC -> hc += g.grade; Role.OC -> oc += g.grade; Role.DC -> dc += g.grade }
                    assertTrue(g.grade in 20..99)
                    assertTrue(g.notes.isNotEmpty() == (g.teamId == r.teamId))
                }
                r.coaches.filter { it.role == Role.HC }.forEach { g -> if ((g.teamId == r.teamId) == r.won) winners += g.grade else losers += g.grade }
            }
        }
        val (hm, hs) = stats(hc); val (om, os) = stats(oc); val (dm, ds) = stats(dc)
        println("HC %.1f ±%.1f  OC %.1f ±%.1f  DC %.1f ±%.1f  (n=%d) winners %.1f losers %.1f".format(hm, hs, om, os, dm, ds, hc.size, winners.average(), losers.average()))
        for ((m, s) in listOf(hm to hs, om to os, dm to ds)) {
            // 102 grades with a spread of 13 move by a point or two when any rule changes (DC 73.6, then 74.5).
            assertTrue(m in 60.0..76.0, "mean $m")
            assertTrue(s in 6.0..18.0, "spread $s")
        }
        assertTrue(winners.average() > losers.average() + 8)
    }

    /** Key calls: every kind can be replayed and graded, fast enough for the post-game screen. */
    @Test
    fun keyCallsAreGraded() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "kansas", Role.HC, Difficulty.NORMAL, 21)
        // Skip ahead to conference play (closer games than the openers).
        while (c.week < 6) {
            if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); continue }
            SeasonEngine.prepareForGame(c)
            SeasonEngine.finishUserGame(c, GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false)).also { it.simToEnd() })
        }
        while (c.userGameThisWeek() == null) SeasonEngine.endWeek(c)
        SeasonEngine.prepareForGame(c)
        val kinds = mutableSetOf<MomentKind>()
        var graded = 0
        var worstMs = 0L
        repeat(8) { i -> // Kansas is usually outmatched here, so play enough games to see close ones
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true).copy(seed = 500L + i))
            sim.simToEnd()
            val moments = GameGrades.keyMoments(sim)
            assertTrue(moments.all { it.side == sim.userSide })
            val t0 = System.nanoTime()
            val calls = GameGrades.gradeKeyCalls(sim)
            val ms = (System.nanoTime() - t0) / 1_000_000
            worstMs = maxOf(worstMs, ms)
            println("Game ${i + 1}: ${sim.awayScore}-${sim.homeScore}, ${moments.size} key moments, ${calls.size} graded in $ms ms")
            calls.forEach { println("  ${it.situation} [${it.role}] ${it.call}: ${it.verdict} ${it.grade} (${it.winPct}% vs ${it.best} ${it.bestPct}%)") }
            assertTrue(calls.size <= GameGrades.MAX_KEY_CALLS)
            calls.forEach { assertTrue(it.grade in 30..97 && it.bestPct >= it.winPct) }
            kinds += moments.map { it.kind }
            graded += calls.size
        }
        assertTrue(graded > 0)
        assertTrue(MomentKind.FOURTH in kinds)
        assertTrue(worstMs < 120_000, "grading took $worstMs ms")
    }

    /** A clearly bad 4th-down call grades worse than the right one. */
    @Test
    fun fourthDownGradesTellGoodFromBad() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "ohio-state", Role.HC, Difficulty.NORMAL, 8)
        while (c.userGameThisWeek() == null) SeasonEngine.endWeek(c)
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
        sim.simToEnd()
        val us = sim.userSide
        // Down 2 with 1:00 left, 4th & 2 at midfield: punting loses, going for it can still set up a winning kick.
        val start = com.pocketcoach.engine.sim.GameStart(
            quarter = 4, clock = 60, homeScore = if (us == com.pocketcoach.engine.sim.TeamSide.HOME) 22 else 24,
            awayScore = if (us == com.pocketcoach.engine.sim.TeamSide.HOME) 24 else 22, possession = us, ballOn = 50, down = 4, distance = 2,
            homeTimeouts = 0, awayTimeouts = 0,
        )
        // 150 what-if games: with 60, a small gap could fall inside the luck margin and read as only "Good".
        fun grade(choice: String) = CallGrader.gradeMoment(sim,
            com.pocketcoach.engine.sim.CallMoment(MomentKind.FOURTH, us, true, start, choice, false, true, "Q4 1:00", 0), 150)!!
        val go = grade("GO"); val punt = grade("PUNT")
        println("Go: ${go.text} (${go.score}); Punt: ${punt.text} (${punt.score})")
        assertTrue(go.score > punt.score)
        assertTrue(punt.grade == CallGrader.Grade.RISKY || punt.grade == CallGrader.Grade.COSTLY)
        assertTrue(punt.score < 75)
    }

    /** Saves from before report cards (version 13) load with an empty grade book and keep playing. */
    @Test
    fun versionThirteenSaveLoads() {
        val text = javaClass.classLoader!!.getResource("saves/v13.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertTrue(c.grades.games.isEmpty())
        while (c.userGameThisWeek() == null) SeasonEngine.endWeek(c)
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, false, true))
        sim.simToEnd()
        SeasonEngine.finishUserGame(c, sim)
        assertEquals(1, c.grades.games.size)
        val again = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(c.grades.games.first().coaches.map { it.grade }, again.grades.games.first().coaches.map { it.grade })
    }
}
