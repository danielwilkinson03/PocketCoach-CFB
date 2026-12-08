package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.OffseasonStep
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.SpringGame
import com.pocketcoach.engine.season.WeekPlanner
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpringGameTest {
    private val pack = DataPackLoader.load()

    private fun simSeason(c: Career) {
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 40) {
            if (c.userGameThisWeek() == null) {
                if (c.phase == SeasonPhase.POSTSEASON && c.champion != null) { SeasonEngine.reviewSeason(c); break }
                SeasonEngine.endWeek(c); continue
            }
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
        if (c.phase != SeasonPhase.REVIEW) SeasonEngine.reviewSeason(c)
    }

    /** A career sitting at spring practice, without playing a season first. */
    private fun atSpring(team: String, role: Role, seed: Long): Career {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NO_FIRING, seed)
        c.phase = SeasonPhase.OFFSEASON
        c.offseasonStep = OffseasonStep.SPRING
        return c
    }

    @Test
    fun squadsAreFairAndOnlyReturningPlayersPlay() {
        for ((team, seed) in listOf("alabama" to 1L, "texas" to 2L, "boise-state" to 3L, "michigan" to 4L)) {
            val c = atSpring(team, Role.HC, seed)
            val s = SpringGame.state(c)
            val byId = c.roster.associateBy { it.id }
            val all = s.squadA + s.squadB
            val gone = com.pocketcoach.engine.season.FifthYears.movingOn(c)
            assertTrue(all.all { id -> byId[id]?.let { com.pocketcoach.engine.season.FifthYears.hasYearLeft(it, gone) } ?: true }, "players out of eligibility are gone by spring")
            assertTrue(kotlin.math.abs(s.squadA.toSet().size - s.squadB.toSet().size) <= 8, "$team squads are even: ${s.squadA.size} vs ${s.squadB.size}")
            assertTrue(s.nameA != s.nameB, "$team squads have two names: ${s.nameA} / ${s.nameB}")
            for (b in s.battles) {
                assertTrue(b.incumbentId in s.squadA && b.challengerId in s.squadB, "battlers play for opposite squads")
                assertTrue(byId[b.incumbentId]!!.overall - byId[b.challengerId]!!.overall <= SpringGame.BATTLE_GAP)
            }
            // Both squads field a full team.
            val sim = GameSim(SpringGame.setup(c, s, PlayMode.QUICK_SIM, false, false))
            sim.simToEnd()
            assertTrue(sim.isOver)
            assertTrue(sim.homeScore + sim.awayScore in 3..120, "$team spring game score ${sim.homeScore}-${sim.awayScore}")
        }
    }

    @Test
    fun colorNames() {
        assertEquals("Crimson", SpringGame.colorName("#9E1B32"))
        assertEquals("White", SpringGame.colorName("#FFFFFF"))
        assertEquals("Orange", SpringGame.colorName("#FF8200"))
        assertEquals("Navy", SpringGame.colorName("#00274C"))
        assertEquals("Black", SpringGame.colorName("#000000"))
    }

    @Test
    fun aSpringGameInProgressResumesAndSettlesBattles() {
        val c = atSpring("alabama", Role.OC, 11)
        val s = SpringGame.state(c)
        val sim = SpringGame.start(c, PlayMode.FULL, true, false)
        // Play a few user snaps, save, and load.
        var n = 0
        while (!sim.isOver && n < 20) {
            when (sim.pending()) {
                is Pending.OffenseCall -> { sim.submitOffense(if (n % 2 == 0) "inside_zone" else "mesh", false, com.pocketcoach.engine.sim.Tempo.NORMAL, 8); n++ }
                is Pending.DefenseCall -> { sim.submitDefense("c3_sky", 8); n++ }
                is Pending.FourthDown -> sim.decideFourth(com.pocketcoach.engine.sim.FourthDownChoice.PUNT)
                is Pending.Pat -> sim.decidePat(com.pocketcoach.engine.sim.PatChoice.KICK)
                is Pending.Kickoff -> sim.decideKickoff(com.pocketcoach.engine.sim.KickoffChoice.DEEP)
                is Pending.PuntReturn -> sim.decideReturn(com.pocketcoach.engine.sim.ReturnCall.RETURN_MIDDLE)
                is Pending.KickReturn -> sim.decideReturn(com.pocketcoach.engine.sim.ReturnCall.RETURN_MIDDLE)
                is Pending.IceKicker -> sim.decideIce(false)
                Pending.Auto -> sim.simNext(false)
                Pending.Over -> {}
            }
        }
        SpringGame.record(c, sim)
        val loaded = SaveCodec.decode(SaveCodec.encode(c))
        val resumed = SpringGame.resume(loaded)
        assertNotNull(resumed, "the spring game resumes")
        assertEquals(sim.homeScore, resumed.homeScore)
        assertEquals(sim.plays.size, resumed.plays.size, "same snap")
        sim.simToEnd()
        SpringGame.finish(c, sim)
        assertTrue(s.played)
        assertNull(s.live)
        assertTrue(s.battles.all { it.winnerId != null }, "every battle has a winner")
        assertTrue(c.news.any { it.startsWith("Spring game:") })
    }

    @Test
    fun battleWinnersStartNextSeason() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "georgia", Role.HC, Difficulty.NO_FIRING, 21)
        simSeason(c)
        SeasonEngine.beginOffseason(c, null)
        while (c.offseasonStep != OffseasonStep.SPRING) SeasonEngine.advanceOffseason(c)
        val s = SpringGame.state(c)
        assertTrue(s.battles.isNotEmpty(), "a big roster has a close battle somewhere")
        SeasonEngine.advanceOffseason(c) // the staff run the spring game
        assertTrue(s.played && s.staffRan)
        while (c.offseasonStep != OffseasonStep.NONE) SeasonEngine.advanceOffseason(c)
        assertEquals(SeasonPhase.REGULAR, c.phase)
        WeekPlanner.bestLineup(c)
        val byId = c.roster.associateBy { it.id }
        for (b in s.battles) {
            val w = byId[b.winnerId] ?: continue
            val l = byId[if (w.id == b.incumbentId) b.challengerId else b.incumbentId] ?: continue
            if (w.injured || l.injured || w.overall < l.overall - 3) continue
            val order = c.depth[b.position]!!
            assertTrue(order.indexOf(w.id) < order.indexOf(l.id), "${b.position} winner ${w.name} is ahead of ${l.name}")
        }
    }

    @Test
    fun oldSavesLoadWithNoSpringGame() {
        val text = javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertNull(c.spring)
        assertNull(SpringGame.resume(c))
    }
}
