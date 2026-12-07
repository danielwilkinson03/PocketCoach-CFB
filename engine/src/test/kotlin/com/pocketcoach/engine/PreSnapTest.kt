package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.sim.BlitzAdjust
import com.pocketcoach.engine.sim.DefAdjust
import com.pocketcoach.engine.sim.DefCall
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.GameAction
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.HotRoute
import com.pocketcoach.engine.sim.OffenseCall
import com.pocketcoach.engine.sim.PatChoice
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayContext
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.PlayResolver
import com.pocketcoach.engine.sim.PlayType
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.PreSnap
import com.pocketcoach.engine.sim.Slots
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.Tempo
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Audibles, hot routes and defensive checks at the line. */
class PreSnapTest {
    private val pack = DataPackLoader.load()

    private fun setup() = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, 7).let { c ->
        while (c.userGameThisWeek() == null) SeasonEngine.endWeek(c)
        SeasonEngine.prepareForGame(c)
        SeasonEngine.gameSetup(c, PlayMode.FULL, true, true)
    }

    /** A whole game where every call lines up first and often changes at the line, like a player would. */
    private fun playWithLineUps(sim: GameSim) {
        var n = 0
        while (!sim.isOver && n++ < 1500) {
            when (sim.pending()) {
                is Pending.OffenseCall -> {
                    val first = listOf("mesh", "inside_zone", "four_verts", "stick", "power_o", "slants")[n % 6]
                    val play = Playbook.off(first)
                    assertTrue(sim.lineUp(first, n % 2 == 0, Tempo.NORMAL))
                    assertFalse(sim.lineUp(first), "only one line-up per snap")
                    sim.pending()
                    // Every third snap: audible to another play in the same formation.
                    val final = if (n % 3 == 0) PreSnap.audibles(play, emptyList()).last() else play
                    val slots = PreSnap.hotSlots(final)
                    if (slots.isNotEmpty() && n % 2 == 1) sim.adjustOffense(mapOf(slots.first() to HotRoute.SLANT, slots.last() to HotRoute.BLOCK))
                    sim.submitOffense(final.id, n % 4 == 0, Tempo.NORMAL, 10)
                }
                is Pending.DefenseCall -> {
                    val id = listOf("c3_sky", "c0_blitz", "c2_zone", "fire_zone")[n % 4]
                    assertTrue(sim.lineUp(id))
                    sim.pending()
                    if (n % 3 == 0) sim.adjustDefense(DefAdjust(BlitzAdjust.entries[n % 4], flip = n % 2 == 0))
                    sim.submitDefense(if (n % 5 == 0) "c4" else id, 8)
                }
                is Pending.FourthDown -> sim.decideFourth(if (sim.ballOn > 60) FourthDownChoice.FIELD_GOAL else FourthDownChoice.PUNT)
                is Pending.Pat -> sim.decidePat(if (n % 3 == 0) PatChoice.TWO else PatChoice.KICK)
                else -> sim.simNext(false)
            }
        }
    }

    @Test
    fun gamesWithChangesAtTheLineReplayExactly() {
        val base = setup()
        val a = GameSim(base).also { playWithLineUps(it) }
        assertTrue(a.isOver)
        assertTrue(a.actions.count { it.kind == GameAction.LINEUP } > 60)
        assertTrue(a.actions.count { it.kind == GameAction.PRESNAP } > 20)
        val b = GameSim.replay(base, a.actions)
        assertEquals(a.homeScore to a.awayScore, b.homeScore to b.awayScore)
        assertEquals(a.plays.map { it.text }, b.plays.map { it.text })
    }

    @Test
    fun aSavedGameResumesLinedUp() {
        val base = setup()
        val a = GameSim(base).also { playWithLineUps(it) }
        // Load the game as if it was saved right after the user lined up, before the snap.
        val cut = a.actions.indices.first { it > 40 && a.actions[it].kind == GameAction.LINEUP }
        val b = GameSim.replay(base, a.actions.subList(0, cut + 1))
        val lu = assertNotNull(b.lineUp)
        assertEquals(a.actions[cut].id, lu.playId)
        // Still waiting for the snap, and a timeout sends everyone back to the huddle.
        assertTrue(b.pending() is Pending.OffenseCall || b.pending() is Pending.DefenseCall)
        if (b.timeouts(b.userSide) > 0) {
            b.callTimeout(b.userSide)
            assertNull(b.lineUp)
        }
    }

    @Test
    fun hotRoutesChangeThePlay() {
        val verts = Playbook.off("four_verts")
        val hot = PreSnap.withHotRoutes(verts, mapOf(Slots.SL to HotRoute.SLANT, Slots.RB to HotRoute.BLOCK))
        assertEquals("Slant", hot.routes[Slots.SL]!!.name)
        assertFalse(Slots.RB in hot.routes, "a back kept in to block has no route")
        assertEquals(Slots.SL, hot.reads.first(), "the quick hot route is the first read")
        assertEquals(setOf(Slots.SL, Slots.RB), hot.hot)
        // Can't keep everyone in.
        val all = PreSnap.hotSlots(verts).associateWith { HotRoute.BLOCK }
        assertEquals(verts, PreSnap.withHotRoutes(verts, all))
        // Runs and trick plays have no hot routes.
        assertTrue(PreSnap.hotSlots(Playbook.off("inside_zone")).isEmpty())
        assertTrue(PreSnap.hotSlots(Playbook.off("flea_flicker")).isEmpty())
        // Audibles stay in the formation and never go to a trick play.
        val aud = PreSnap.audibles(verts, emptyList())
        assertTrue(aud.all { it.formation == verts.formation && it.trick == null })
        assertTrue(aud.size >= 5)
    }

    @Test
    fun defensiveChecksMoveThePressure() {
        val c3 = Playbook.def("c3_sky")
        val sent = PreSnap.adjust(c3, DefAdjust(BlitzAdjust.SEND_LB))
        assertEquals(5, sent.rushers.size)
        assertEquals(DefCall.BLITZ, sent.category)
        assertFalse("LB_M" in sent.zones)
        val c0 = Playbook.def("c0_blitz")
        val out = PreSnap.adjust(c0, DefAdjust(BlitzAdjust.BACK_OUT))
        assertEquals(4, out.rushers.size)
        assertEquals(DefCall.MAN_PRESS, out.category)
        val fz = Playbook.def("fire_zone")
        val flipped = PreSnap.adjust(fz, DefAdjust(flip = true))
        assertTrue("DE_R" in flipped.rushers && "DE_L" !in flipped.rushers)
        assertEquals(-fz.zones["CB_L"]!!.at.x, flipped.zones["CB_R"]!!.at.x)
        assertEquals(PreSnap.decodeDefense(PreSnap.encodeDefense(DefAdjust(BlitzAdjust.SEND_SAFETY, true))), DefAdjust(BlitzAdjust.SEND_SAFETY, true))
        assertEquals(mapOf("X" to HotRoute.GO, "RB" to HotRoute.BLOCK), PreSnap.decodeOffense(PreSnap.encodeOffense(mapOf("X" to HotRoute.GO, "RB" to HotRoute.BLOCK))))
    }

    @Test
    fun smartQuarterbacksCheckOutOfBadPlays() {
        val run = OffenseCall(Playbook.off("power_o"))
        val check = assertNotNull(PreSnap.qbCheck(run, DefCall.RUN_STUFF, 90, 80, false, roll = 0.0))
        assertEquals(run.formation, check.formation)
        assertTrue(check.concept.isPass)
        // A bad roll, or a play that's already fine, stays.
        assertNull(PreSnap.qbCheck(run, DefCall.RUN_STUFF, 90, 80, false, roll = 0.99))
        assertNull(PreSnap.qbCheck(run, DefCall.TWO_DEEP, 90, 80, false, roll = 0.0))
        // Louder stadiums and dumber quarterbacks miss more calls.
        assertTrue(PreSnap.bustChance(true, 0, 1.0, 50) > PreSnap.bustChance(true, 0, 0.0, 50))
        assertTrue(PreSnap.bustChance(true, 0, 0.0, 40) > PreSnap.bustChance(true, 0, 0.0, 95))
        assertEquals(0.0, PreSnap.bustChance(false, 0, 1.0, 50))
    }

    @Test
    fun aHotRouteBeatsTheBlitz() {
        val home = TeamFactory.aiTeam(pack.teams.first { it.id == "ohio-state" }, 1L, 2026, idBase = 100_000)
        val away = TeamFactory.aiTeam(pack.teams.first { it.id == "michigan" }, 1L, 2026, idBase = 200_000)
        val blitz = Playbook.def("c0_blitz")
        val verts = Playbook.off("four_verts")
        val hot = PreSnap.withHotRoutes(verts, mapOf(Slots.SL to HotRoute.SLANT, Slots.TE to HotRoute.SLANT))
        fun sacks(play: com.pocketcoach.engine.sim.OffPlay): Int {
            val r = PlayResolver(Random(11))
            return (0 until 1500).count {
                val ctx = PlayContext(home, away, OffenseCall(play), blitz, 40, 2, 8, 0.0, 0.0, 0.0, withAnimation = false)
                r.resolve(ctx, com.pocketcoach.engine.sim.DefLook.of(DefCall.BLITZ, emptySet())).type == PlayType.SACK
            }
        }
        val plain = sacks(verts)
        val withHot = sacks(hot)
        println("Sacks vs Cover 0 in 1500 snaps: four verts $plain, with two hot slants $withHot")
        assertTrue(withHot < plain * 0.8, "hot routes cut sacks: $plain -> $withHot")
    }
}
