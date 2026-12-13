package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.*
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Daniel, Dec 13 2026: "add a timeout button in time management". Head coaches already had one; coordinators had no
 * way to stop the clock. Now a coordinator asks the computer head coach, who says yes unless it hurts the team.
 */
class QaTimeoutRegressionTest {
    private val teams = DataPackLoader.load().teams

    private fun setup(i: Int, hc: Boolean, start: GameStart? = null): GameSetup {
        val r = Random(i * 17L + 3)
        val h = teams[r.nextInt(teams.size)]; var a = teams[r.nextInt(teams.size)]
        if (a.id == h.id) a = teams[(teams.indexOf(a) + 1) % teams.size]
        return GameSetup(TeamFactory.aiTeam(h, 1L, 2026, idBase = 100_000), TeamFactory.aiTeam(a, 1L, 2026, idBase = 200_000),
            TeamSide.HOME, true, true, hc, PlayMode.FULL, 7000L + i, recordAnims = false, start = start)
    }

    private fun fp(g: GameSim) = "${g.homeScore}-${g.awayScore} q${g.quarter} c${g.clock} d${g.down}@${g.ballOn} " +
        "to${g.homeTimeouts}/${g.awayTimeouts} ${g.clockRunning}|" + g.log.joinToString("|")

    @Test
    fun coordinatorAsksAndTheHeadCoachGrantsItInTheFirstHalf() {
        val g = GameSim(setup(1, hc = false, GameStart(2, 400, 7, 7, TeamSide.HOME, 40, clockRunning = true)))
        g.pending()
        assertTrue(g.canAskForTimeout)
        assertFalse(g.callTimeout(g.userSide), "a coordinator still can't call one himself")
        val answer = g.askForTimeout()
        assertNotNull(answer)
        assertTrue(answer.contains("Timeout"), answer)
        assertEquals(2, g.timeouts(g.userSide))
        assertFalse(g.clockRunning)
        assertEquals(fp(g), fp(GameSim.replay(g.setup, g.actions.toList())))
    }

    @Test
    fun headCoachSavesHisLastSecondHalfTimeoutAndWontHelpATrailingOpponent() {
        // Last timeout, middle of the 3rd quarter: he keeps it.
        val g = GameSim(setup(2, hc = false, GameStart(3, 500, 14, 10, TeamSide.HOME, 30, homeTimeouts = 1, clockRunning = true)))
        g.pending()
        val n = g.actions.size
        val no = g.askForTimeout()
        assertNotNull(no)
        assertTrue(no.contains("saving"), no)
        assertEquals(1, g.timeouts(g.userSide))
        assertEquals(n + 1, g.actions.size)
        assertEquals(fp(g), fp(GameSim.replay(g.setup, g.actions.toList())))

        // Ahead late with the opponent driving: stopping the clock only helps them.
        val d = GameSim(setup(3, hc = false, GameStart(4, 200, 21, 14, TeamSide.AWAY, 40, clockRunning = true)))
        d.pending()
        assertTrue(d.askForTimeout()!!.contains("clock is our friend"))
        assertEquals(3, d.timeouts(d.userSide))

        // Last two minutes: the last one is his to spend.
        val e = GameSim(setup(4, hc = false, GameStart(4, 90, 10, 14, TeamSide.HOME, 50, homeTimeouts = 1, clockRunning = true)))
        e.pending()
        e.askForTimeout()
        assertEquals(0, e.timeouts(e.userSide))
        assertFalse(e.canAskForTimeout)
        assertNull(e.askForTimeout())
    }

    @Test
    fun headCoachCallsHisOwnTimeoutsAndNeverAsks() {
        val g = GameSim(setup(5, hc = true, GameStart(2, 400, 7, 7, TeamSide.HOME, 40, clockRunning = true)))
        g.pending()
        assertFalse(g.canAskForTimeout)
        val n = g.actions.size
        assertNull(g.askForTimeout())
        assertEquals(n, g.actions.size)
        assertTrue(g.callTimeout(g.userSide))
        assertEquals(2, g.timeouts(g.userSide))
    }
}
