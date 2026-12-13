package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.DefLook
import com.pocketcoach.engine.sim.MatchupAdjustment
import com.pocketcoach.engine.sim.OffenseCall
import com.pocketcoach.engine.sim.PlayContext
import com.pocketcoach.engine.sim.PlayResolver
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.TeamFactory
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * December 2026, Daniel on his phone: pass plays near the goal line sent receivers, defenders and the ball out the
 * back of the end zone (deep routes were drawn at full length, as if the field kept going). Every dot and the ball
 * must stay inside the end line, and route runners inside the sidelines.
 */
class QaEndZoneRegressionTest {
    private val pack = DataPackLoader.load()
    private val home = TeamFactory.aiTeam(pack.teams.first { it.id == "ohio-state" }, 1L, 2026, idBase = 100_000)
    private val away = TeamFactory.aiTeam(pack.teams.first { it.id == "michigan" }, 1L, 2026, idBase = 200_000)

    @Test
    fun passesNearTheGoalLineStayInTheEndZone() = check(matchups = false)

    /**
     * Daniel saw the same thing with the film room's matchup adjustments on (shadow, double, spy, chip, feed), which
     * change who covers and who gets the ball: those plays must stay inside the end zone too.
     */
    @Test
    fun matchupAdjustmentPlaysStayInTheEndZone() = check(matchups = true)

    private fun check(matchups: Boolean) {
        val all = if (matchups) MatchupAdjustment.entries.toSet() else emptySet()
        home.liveMatchups = all
        away.liveMatchups = all
        val resolver = PlayResolver(Random(7))
        val outBack = ArrayList<String>()
        val outSide = ArrayList<String>()
        var plays = 0
        for (ballOn in listOf(80, 88, 92, 95, 99)) {
            val endLine = (110 - ballOn).toFloat()
            for (op in Playbook.offense) for (dp in Playbook.defense) for (flip in listOf(false, true)) {
                val ctx = PlayContext(home, away, OffenseCall(op, flip), dp, ballOn = ballOn, down = 1,
                    distance = minOf(10, 100 - ballOn), hostileCrowd = 0.2)
                val r = resolver.resolve(ctx, DefLook.of(dp.category, emptySet()))
                val a = r.anim ?: continue
                plays++
                val deepest = (a.tracks.flatMap { it.points } + a.ball).maxOf { it.y }
                if (deepest > endLine + 0.05f) outBack += "ball on $ballOn, ${op.id} vs ${dp.id}: %.1f yd past the end line (${r.text})".format(deepest - endLine)
                // Route runners stay in bounds while the play is live (a carrier going out of bounds may step over).
                val whistle = (a.frameCount - 1 - 10).coerceAtLeast(0)
                for (t in a.tracks.filter { it.offense && !it.highlight }) {
                    val wide = t.points.take(whistle).maxOfOrNull { abs(it.x) } ?: 0f
                    if (wide > 26.7f) outSide += "${op.id} vs ${dp.id} ${t.label}: x=%.1f".format(wide)
                }
            }
        }
        println("END ZONE matchups=$matchups plays=$plays out the back=${outBack.size} e.g. ${outBack.take(5)}")
        println("END ZONE out the side=${outSide.size} e.g. ${outSide.take(5)}")
        assertTrue(outBack.isEmpty(), "dots past the back of the end zone: ${outBack.size}, e.g. ${outBack.take(5)}")
        assertTrue(outSide.isEmpty(), "route runners past the sideline: ${outSide.size}, e.g. ${outSide.take(5)}")
    }
}
