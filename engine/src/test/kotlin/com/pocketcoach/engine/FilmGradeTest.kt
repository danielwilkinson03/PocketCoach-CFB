package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.FilmGrades
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FilmGradeTest {
    private val pack = DataPackLoader.load()

    private fun sim(homeId: String, awayId: String, seed: Long): GameSim {
        val home = TeamFactory.aiTeam(pack.teams.first { it.id == homeId }, 1L, 2026, idBase = 100_000)
        val away = TeamFactory.aiTeam(pack.teams.first { it.id == awayId }, 1L, 2026, idBase = 200_000)
        val g = GameSim(GameSetup(home, away, TeamSide.HOME, false, false, false, PlayMode.QUICK_SIM, seed))
        g.simToEnd()
        return g
    }

    /** Starters land around 60-65 on average with a real spread: some 80s and 90s, some rough days in the 40s. */
    @Test
    fun gradesHaveARealisticSpread() {
        val all = mutableListOf<Int>()
        val byPos = mutableMapOf<Position, MutableList<Int>>()
        repeat(40) { i ->
            val g = sim(listOf("ohio-state", "texas", "iowa", "kansas")[i % 4], listOf("michigan", "oklahoma", "nebraska", "baylor")[i % 4], 500L + i)
            for ((id, line) in g.filmGrades()) {
                if (line.snaps < 30 && g.playerOf(id)?.position !in setOf(Position.K, Position.P)) continue
                all += line.grade
                byPos.getOrPut(g.playerOf(id)!!.position) { mutableListOf() } += line.grade
            }
        }
        val mean = all.average()
        val sd = sqrt(all.map { (it - mean) * (it - mean) }.average())
        println("Film grades: mean ${"%.1f".format(mean)}, sd ${"%.1f".format(sd)}, min ${all.min()}, max ${all.max()}, 80+ ${all.count { it >= 80 } * 100 / all.size}%, under 50 ${all.count { it < 50 } * 100 / all.size}%")
        byPos.toSortedMap().forEach { (p, l) -> println("  ${p.label}: mean ${"%.1f".format(l.average())}, min ${l.min()}, max ${l.max()}, n ${l.size}") }
        assertTrue(mean in 57.0..70.0, "mean $mean")
        assertTrue(sd in 6.0..16.0, "spread $sd")
        assertTrue(all.any { it >= 80 } && all.any { it < 50 }, "both great and poor games happen")
        byPos.forEach { (p, l) -> assertTrue(l.average() in 50.0..76.0, "${p.label} average ${l.average()}") }
    }

    /** Better players grade better over a season of film, but a single game can go either way. */
    @Test
    fun betterPlayersGradeBetter() {
        val sums = mutableMapOf<Int, MutableList<Int>>()
        val ovr = mutableMapOf<Int, Int>()
        repeat(30) { i ->
            val g = sim("georgia", "kent-state", 900L + i)
            for ((id, line) in g.filmGrades()) {
                if (line.snaps < 20) continue
                sums.getOrPut(id) { mutableListOf() } += line.grade
                ovr[id] = g.playerOf(id)!!.overall
            }
        }
        val georgia = sums.filterKeys { it < 200_000 }.values.flatten().average()
        val kent = sums.filterKeys { it >= 200_000 }.values.flatten().average()
        println("Georgia starters average $georgia, Kent State $kent")
        assertTrue(georgia > kent + 4, "Georgia $georgia vs Kent State $kent")
    }

    @Test
    fun gradingNeverChangesTheGame() {
        // The same seed twice gives the same game and the same grades.
        val a = sim("lsu", "alabama", 42L)
        val b = sim("lsu", "alabama", 42L)
        assertEquals(a.log, b.log)
        assertEquals(a.filmGrades(), b.filmGrades())
    }

    @Test
    fun careerGamesAreGradedSavedAndFlagDepthChartCalls() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "oregon", Role.HC, Difficulty.NO_FIRING, 12)  // seed picked so the starting QB stays healthy long enough to grade a trend
        var played = 0
        var guard = 0
        while (played < 5 && guard++ < 20) {
            if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); continue }
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
            played++
        }
        assertEquals(5, FilmGrades.games(c).size)
        // The starter can get hurt (in-game injuries) and miss a game, so take the busiest QB who played the last one.
        val qb = c.roster.filter { it.position == Position.QB && FilmGrades.lastGame(c)!!.grades.containsKey(it.id) }
            .maxBy { FilmGrades.history(c, it.id).size }
        val s = FilmGrades.summary(c, qb.id)!!
        assertEquals(FilmGrades.history(c, qb.id).size, s.games)
        assertTrue(s.games >= 3, "QB graded in ${s.games} of 5")
        assertTrue(s.trend != null && s.last != null)
        assertTrue(FilmGrades.lastGame(c)!!.label.matches(Regex("[WL] \\d+-\\d+ (vs|at) .+")), FilmGrades.lastGame(c)!!.label)
        // Every listed starter who played is graded; the opponent's players are not kept.
        val ours = c.roster.map { it.id }.toSet()
        FilmGrades.games(c).forEach { g -> assertTrue(g.grades.keys.all { it in ours }) }
        FilmGrades.depthNotes(c) // runs without trouble on a real season
        val back = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(FilmGrades.games(c).map { it.grades }, FilmGrades.games(back).map { it.grades })
        assertEquals(s, FilmGrades.summary(back, qb.id))
    }

    @Test
    fun versionTwelveSaveLoadsWithEmptyFilmRoom() {
        val text = javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertTrue(c.film.games.isEmpty())
        assertTrue(FilmGrades.depthNotes(c).isEmpty())
    }
}
