package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Daniel, Dec 13 2026: "The down line (1st and 10) gives away the result of the play the moment the snap is taken."
 * The game screen now takes a [Scoreboard] just before each snap and shows it until the play animation ends. This
 * checks the snapshot is exactly what the score bar showed before the snap, and that it doesn't follow the game.
 */
class QaScoreboardRegressionTest {
    private val teams = DataPackLoader.load().teams

    @Test
    fun snapshotBeforeTheSnapKeepsThePreSnapSituation() {
        val g = GameSim(
            GameSetup(
                TeamFactory.aiTeam(teams[0], 1L, 2026, idBase = 100_000), TeamFactory.aiTeam(teams[1], 1L, 2026, idBase = 200_000),
                TeamSide.HOME, false, false, false, PlayMode.FULL, 4242L,
            ),
        )
        var animated = 0
        var changed = 0
        var guard = 0
        while (!g.isOver && guard++ < 600) {
            g.pending()
            val before = g.scoreboard()
            val copy = before.copy()
            assertEquals(g.situationText(), before.situation)
            assertEquals(g.periodText(), before.period)
            assertEquals(g.clock, before.clock)
            assertEquals(g.homeScore to g.awayScore, before.homeScore to before.awayScore)
            val o = g.simNext(withAnimation = true)
            // The snapshot is a plain value: playing the snap doesn't move it.
            assertEquals(copy, before)
            if (o.anim != null) {
                animated++
                if (g.scoreboard() != before) changed++
            }
            // A snapshot taken with the screen's own ticking clock shows that clock.
            assertEquals(123, g.scoreboard(shownClock = 123).clock)
        }
        assertTrue(g.isOver)
        assertTrue(animated > 50, "animated snaps: $animated")
        // Nearly every animated snap changes what the live bar would show, which is why the screen holds the snapshot.
        assertTrue(changed > animated / 2, "changed $changed of $animated")
    }
}
