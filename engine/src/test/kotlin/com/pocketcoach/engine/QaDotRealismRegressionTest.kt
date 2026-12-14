package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.DefLook
import com.pocketcoach.engine.sim.OffenseCall
import com.pocketcoach.engine.sim.PlayContext
import com.pocketcoach.engine.sim.PlayResolver
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.TeamFactory
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Dec 14 2026, Daniel: "Receivers stop well before a pass gets to them. Runners go out of bounds with completely open
 * field ahead of them. Players stop, wait for defenders to catch up, and are tackled." Measured over every play against
 * every defense from two spots on the field (about 7,500 plays). Before the fix: 9% of catches had the receiver standing
 * still for 0.4 s or more, other receivers stood still 16% of the time, 42% of runs out of bounds had nobody within
 * 3 yards, and on 38% of tackles the ball carrier slowed down for 0.3 s or more with nobody within 1.5 yards.
 * DOT_DUMP=1 writes examples to engine/build/dots/ to look at.
 */
class QaDotRealismRegressionTest {
    private val pack = DataPackLoader.load()
    private val home = TeamFactory.aiTeam(pack.teams.first { it.id == "ohio-state" }, 1L, 2026, idBase = 100_000)
    private val away = TeamFactory.aiTeam(pack.teams.first { it.id == "michigan" }, 1L, 2026, idBase = 200_000)

    @Test
    fun dotsMoveLikeRealTrackingData() {
        val m = DotMetrics().apply { if (System.getenv("DOT_DUMP") != null) dumpDir = java.io.File("build/dots") }
        val resolver = PlayResolver(Random(31))
        for (ballOn in listOf(25, 60)) for (op in Playbook.offense) for (dp in Playbook.defense) {
            val ctx = PlayContext(home, away, OffenseCall(op, ballOn == 60), dp, ballOn = ballOn, down = 1, distance = 10, hostileCrowd = 0.2)
            m.add(resolver.resolve(ctx, DefLook.of(dp.category, emptySet())), ballOn)
        }
        m.report()
        assertTrue(m.catches > 2000 && m.tackles > 3000 && m.oob > 150, "too few plays measured")
        assertTrue(m.pct(m.stalledCatches, m.catches) < 4.0, "receivers standing still waiting for the ball: ${m.stalledCatches} of ${m.catches}")
        assertTrue(m.pct(m.otherRecvStill, m.otherRecvFrames) < 9.0, "receivers standing around while the ball is live")
        assertTrue(m.pct(m.oobLonely, m.oob) < 12.0, "out of bounds with nobody near: ${m.oobLonely} of ${m.oob}")
        assertTrue(m.pct(m.waited, m.tackles) < 9.0, "ball carriers slowing down to wait for the tackler: ${m.waited} of ${m.tackles}")
    }
}
