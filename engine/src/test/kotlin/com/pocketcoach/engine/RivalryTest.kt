package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Rivalries
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RivalryTest {
    private val pack = DataPackLoader.load()

    private fun playSeason(c: Career) {
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 40) {
            if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); continue }
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
        SeasonEngine.reviewSeason(c)
    }

    @Test
    fun rivalryNamesAndRealHistoryComeFromTheDataPack() {
        val riv = assertNotNull(DataPackLoader.rivalries())
        assertEquals(2025, riv.lastSeason)
        assertTrue(riv.rivalries.size >= 80, "rivalries: ${riv.rivalries.size}")
        assertEquals("Iron Bowl", Rivalries.nameFor("auburn", "alabama"))
        // Most series have their real all-time record.
        val known = riv.rivalries.count { it.known }
        assertTrue(known * 10 >= riv.rivalries.size * 8, "known series: $known of ${riv.rivalries.size}")
        val iron = riv.rivalries.first { it.teams.toSet() == setOf("alabama", "auburn") }
        assertTrue(iron.known && iron.winsA + iron.winsB + iron.ties >= 89, "Iron Bowl meetings")
        val programs = assertNotNull(DataPackLoader.programs())
        assertTrue(programs.programs.size >= 130)
        val bama = programs.programs.first { it.id == "alabama" }
        assertTrue(bama.wins > 900 && bama.nationalTitles.size >= 15, "Alabama history: ${bama.wins} wins, ${bama.nationalTitles.size} titles")
    }

    @Test
    fun aSeasonUpdatesSeriesTrophiesStreaksAndProgramTotals() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "minnesota", Role.HC, Difficulty.NORMAL, 11)
        val st = Rivalries.state(c)
        val before = st.series.associate { "${it.a}|${it.b}" to it.meetingsTotal }
        val winsBefore = st.programs.mapValues { it.value.wins + it.value.losses }
        playSeason(c)
        // Every game between two rivals added exactly one meeting, and the trophy went to the winner.
        for (s in st.series) {
            val games = c.schedule.filter { it.played && it.involves(s.a) && it.involves(s.b) }
            assertEquals(before["${s.a}|${s.b}"]!! + games.size, s.meetingsTotal, s.name)
            // A title-game or bowl rematch counts in the series, but the trophy goes with the rivalry game itself.
            val last = games.filter { it.label.isEmpty() }.maxByOrNull { it.week }
            if (last != null && s.trophy.isNotEmpty()) assertEquals(last.winnerId(), s.holder, s.trophy)
        }
        // Program records grew by the games played.
        for (t in c.teams) {
            assertEquals(winsBefore[t.id]!! + t.wins + t.losses, st.programs[t.id]!!.wins + st.programs[t.id]!!.losses, t.id)
        }
        c.champion?.let { assertTrue(c.season in st.programs[it]!!.nationalTitles) }
        // Your coaching record matches your season.
        assertEquals(c.userSeason.wins, st.coachVs.sumOf { it.wins })
        // Everything survives a save.
        val back = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(st.series.sumOf { it.meetingsTotal }, back.legacy.series.sumOf { it.meetingsTotal })
        assertEquals(st.trophyCase.size, back.legacy.trophyCase.size)
    }

    /** A save from version 2 (before rivalries) loads, builds its history and counts the games it already played. */
    @Test
    fun versionTwoSaveLoadsAndCountsPlayedGames() {
        val text = javaClass.classLoader!!.getResource("saves/v2_minnesota.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertEquals("minnesota", c.userTeamId)
        assertEquals(5, c.week)
        val st = Rivalries.state(c)
        val base = DataPackLoader.programs()?.programs?.firstOrNull { it.id == "minnesota" }
        val p = st.programs["minnesota"]!!
        assertEquals((base?.wins ?: 0) + c.userSeason.wins, p.wins)
        assertEquals(c.userSeason.wins, st.coachVs.sumOf { it.wins })
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false))
        sim.simToEnd()
        SeasonEngine.finishUserGame(c, sim)
        assertEquals((base?.wins ?: 0) + c.userSeason.wins, Rivalries.program(c, "minnesota")!!.wins)
    }
}
