package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.*
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * December 2026: Daniel, as Rice, hung with Notre Dame all game and then watched them score twice in about 30 seconds
 * to retake the lead, and it felt scripted. Nothing in the sim looks at the score to help a favorite, and favorites
 * play no better in the 4th quarter of a close game than earlier. What was off: ratings decided games too tightly.
 * Final margins sat about 14 points around the expected margin (real FBS about 15.35, arXiv 2212.08116) and 17-35 point
 * underdogs won about half as often as real ones (Phil Steele, every FBS line since 1997: 7.3% at 17.5-24, 3.1% at
 * 24.5-35). Each team now rolls a game-day form at kickoff ([DayForm]) that stays the same all game.
 */
class QaUpsetRegressionTest {
    private val pack = DataPackLoader.load()

    private class Result(val expected: Double, val margin: Int, val favQ4Close: Int?)

    private fun games(n: Int, seed: Long): List<Result> {
        val rng = Random(seed)
        val fbs = pack.teams
        return List(n) { i ->
            val h = fbs[rng.nextInt(fbs.size)]; var a = fbs[rng.nextInt(fbs.size)]
            while (a.id == h.id) a = fbs[rng.nextInt(fbs.size)]
            val home = TeamFactory.aiTeam(h, 1L + i, 2026, idBase = 100_000)
            val away = TeamFactory.aiTeam(a, 2L + i, 2026, idBase = 200_000)
            val exp = WinProbability.pregameHomeMargin(home, away, false)
            val g = GameSim(GameSetup(home, away, TeamSide.HOME, true, true, true, PlayMode.QUICK_SIM, seed * 10_000 + i))
            g.simToEnd()
            val margin = g.score(TeamSide.HOME) - g.score(TeamSide.AWAY)
            // The home margin when the 4th quarter starts, and what the favorite did in the 4th from there.
            val q4 = g.plays.firstOrNull { it.quarterNumber == 4 && it.overtime == 0 }
            val atQ4 = q4?.let { if (it.offense == TeamSide.HOME) it.marginBefore else -it.marginBefore }
            val endReg = g.plays.lastOrNull { it.overtime == 0 }?.let { last ->
                if (g.plays.any { it.overtime > 0 }) (if (last.offense == TeamSide.HOME) last.marginBefore else -last.marginBefore) else margin
            }
            val sign = if (exp >= 0) 1 else -1
            val favQ4 = if (atQ4 != null && endReg != null && abs(atQ4) <= 8) sign * (endReg - atQ4) else null
            Result(exp, margin, favQ4)
        }
    }

    @Test
    fun formIsFixedAtKickoffFromTheSeed() {
        assertEquals(DayForm.roll(42L), DayForm.roll(42L))
        val rolls = (1L..2000L).map { DayForm.roll(it).first }
        assertTrue(rolls.all { abs(it) <= DayForm.CAP })
        val sd = sqrt(rolls.map { it * it }.average())
        assertTrue(abs(sd - DayForm.SPREAD) < 0.03, "form spread $sd")
        // The same game replayed has the same form, and a what-if copied from it keeps it.
        val t = { id: String, base: Int -> TeamFactory.aiTeam(pack.teams.first { it.id == id }, 1L, 2026, idBase = base) }
        val setup = GameSetup(t("notre-dame", 100_000), t("rice", 200_000), TeamSide.AWAY, true, true, true, PlayMode.QUICK_SIM, 77L)
        val g = GameSim(setup)
        val form = setup.home.dayForm to setup.away.dayForm
        assertEquals(DayForm.roll(77L), form)
        g.simToEnd()
        val again = GameSim(setup.copy()); again.simToEnd()
        assertEquals(g.score(TeamSide.HOME) to g.score(TeamSide.AWAY), again.score(TeamSide.HOME) to again.score(TeamSide.AWAY))
        assertEquals(form.first, setup.home.copyForSim().dayForm)
    }

    @Test
    fun underdogsWinAboutAsOftenAsRealOnes() {
        val r = games(500, 61L)
        val resid = r.map { it.margin - it.expected }
        val mean = resid.average()
        val sd = sqrt(resid.map { (it - mean) * (it - mean) }.average())
        val big = r.filter { abs(it.expected) in 17.0..35.0 }
        val upsets = big.count { (it.expected > 0) != (it.margin > 0) && it.margin != 0 }
        val close = r.mapNotNull { it.favQ4Close }
        println("margin spread %.1f around expected; 17-35 point underdogs won %d of %d; favorite's 4th quarter in close games %+.2f"
            .format(sd, upsets, big.size, close.average()))
        assertTrue(sd in 14.6..17.5, "final margins should sit about 15 points around the expected margin: $sd")
        assertTrue(upsets >= 2, "17-35 point underdogs should win sometimes: $upsets of ${big.size}")
        // No late boost: in games within 8 going into the 4th, the favorite's 4th quarter is ordinary.
        assertTrue(close.average() < 5.0, "favorite's 4th-quarter edge in close games: ${close.average()}")
    }
}
