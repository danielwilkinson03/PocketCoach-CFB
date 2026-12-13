package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.PlayResolver
import com.pocketcoach.engine.sim.TeamFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Dec 13 2026: Daniel had one receiver catch 21 passes for 430 yards in a game. The quarterback kept finding the
 * same open man and the defense never adjusted; the lead back also got nearly every carry.
 * Real FBS reference points (per team game): the game's leading receiver has about 30% of the catches, 10-catch
 * games are uncommon (about 5%), 200-yard receiving games about 1.5-2%, the lead back about 55-60% of the
 * non-quarterback carries, and 200-yard rushing games about 2%.
 */
class QaTargetShareRegressionTest {
    @Test fun catchesAndCarriesSpreadLikeRealGames() {
        val m = TargetShareMeasure.measure(600)
        println(m)
        assertTrue("leading receiver's share of catches ${m["topRecShare"]}", m["topRecShare"] in 0.27..0.35)
        assertTrue("10+ catch games ${m["rec10+%"]}%", m["rec10+%"] <= 8.0)
        assertTrue("13+ catch games ${m["rec13+%"]}%", m["rec13+%"] <= 2.0)
        assertTrue("200-yard receiving games ${m["yds200+%"]}%", m["yds200+%"] <= 3.5)
        assertTrue("receivers with 3+ catches ${m["playersWith3+rec"]}", m["playersWith3+rec"] >= 3.2)
        assertTrue("lead back's share of carries ${m["topRbCarryShare"]}", m["topRbCarryShare"] in 0.50..0.66)
        assertTrue("200-yard rushing games ${m["rush200+%"]}%", m["rush200+%"] <= 4.0)
    }

    @Test fun defenseKeysOnAReceiverWhoKeepsCatchingPasses() {
        val pack = DataPackLoader.load()
        val t = TeamFactory.aiTeam(pack.teams.first(), 1L, 2026)
        val wr = t.players.first { it.position == com.pocketcoach.engine.model.Position.WR }
        val r = PlayResolver(Random(1))
        fun keyed(catches: Int) = r.keyedOn(ctxWith(t, catches, wr.id), wr)
        assertEquals(0.0, keyed(0), 1e-9)
        assertEquals(0.0, keyed(PlayResolver.KEY_FREE_CATCHES), 1e-9)
        assertTrue(keyed(6) > keyed(4))
        assertEquals(PlayResolver.KEY_MAX, keyed(30), 1e-9)
    }

    /** Building a roster rolled a new random key on every sort comparison, which could crash ("violates its general contract"). */
    @Test fun rosterBuildingNeverBreaksTheSort() {
        val teams = DataPackLoader.load().teams
        val rng = Random(21L)
        repeat(4000) { i -> TeamFactory.aiTeam(teams[rng.nextInt(teams.size)], 1L + i, 2026, idBase = 100_000) }
    }

    private fun ctxWith(t: com.pocketcoach.engine.sim.GameTeam, catches: Int, id: Int) = com.pocketcoach.engine.sim.PlayContext(
        offense = t, defense = t, call = com.pocketcoach.engine.sim.OffenseCall(com.pocketcoach.engine.sim.Playbook.offense.first { it.reads.isNotEmpty() }),
        defPlay = com.pocketcoach.engine.sim.Playbook.defense.first(), ballOn = 25, down = 1, distance = 10, hostileCrowd = 0.0,
        catchesSoFar = { if (it == id) catches else 0 },
    )
}
