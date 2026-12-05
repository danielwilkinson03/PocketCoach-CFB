package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Analysis
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Recruiting
import com.pocketcoach.engine.season.SeasonEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Numbers behind the Front Office analysis panels: matchup report and recruit interest trends. */
class AnalysisTest {
    private val pack = DataPackLoader.load()

    @Test
    fun matchupReportFavorsTheStrongerTeam() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, 42)
        // Skip to Texas's first game.
        var guard = 0
        while (c.userGameThisWeek() == null && guard++ < 5) SeasonEngine.endWeek(c)
        val r = assertNotNull(Analysis.matchup(c))
        assertTrue(r.winPercent in 1..99)
        assertEquals(7, r.edges.size)
        r.edges.forEach { assertTrue(it.yours in 20..99 && it.theirs in 20..99, "${it.label}: ${it.yours} vs ${it.theirs}") }
        val opp = c.ts(c.userGameThisWeek()!!.opponentOf(c.userTeamId))!!
        if (opp.strength + 8 < c.userSeason.strength) assertTrue(r.winPercent > 60, "big favorite wins more often: ${r.winPercent}")
        if (opp.strength > c.userSeason.strength + 8) assertTrue(r.winPercent < 40, "big underdog: ${r.winPercent}")
    }

    @Test
    fun boardProspectsKeepAWeeklyInterestTrendThatSurvivesSaving() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, 7)
        val st = Recruiting.state(c)
        if (st.board.isEmpty()) Recruiting.staffWork(c, st)
        repeat(3) { Recruiting.weekly(c) }
        val p = st.prospects.first { it.id in st.board }
        assertEquals(3, p.trendYou.size)
        assertEquals(3, p.trendTop.size)
        assertTrue(p.trendYou.all { it in 0..100 })
        val back = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(p.trendYou, Recruiting.state(back).prospects.first { it.id == p.id }.trendYou)
    }
}
