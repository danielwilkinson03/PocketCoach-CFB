package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.model.Uniforms
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.UniformDay
import com.pocketcoach.engine.season.WornUniform
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class UniformsTest {
    private val pack = DataPackLoader.load()

    private fun step(c: Career) {
        if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); return }
        SeasonEngine.prepareForGame(c)
        val sim = SeasonEngine.startLiveGame(c, PlayMode.QUICK_SIM, true, true)
        sim.simToEnd()
        SeasonEngine.finishUserGame(c, sim)
    }

    @Test
    fun everySchoolHasRealHomeAndRoadSets() {
        for (t in pack.teams) {
            assertTrue(Uniforms.hasRealSets(t.id), "${t.id} has no uniforms in uniforms.json")
            val sets = Uniforms.forTeam(t)
            assertTrue(sets.size >= 2, "${t.id} needs a home and a road set")
            assertTrue(sets.any { it.light } && sets.any { !it.light }, "${t.id} needs a light and a dark set")
            assertTrue(sets.map { it.name }.toSet().size == sets.size, "${t.id} has two sets with the same name")
        }
    }

    @Test
    fun noGameEverHasClashingJerseys() {
        for (h in pack.teams) for (a in pack.teams) {
            if (h.id == a.id) continue
            for (seed in 1L..3L) {
                val m = Uniforms.matchup(h, a, seed, Uniforms.Occasion(night = seed == 2L, rivalry = seed == 3L))
                assertFalse(Uniforms.clash(m.home, m.away), "${h.id} ${m.home.name} vs ${a.id} ${m.away.name}")
            }
        }
    }

    @Test
    fun visitorsWearColorAtLsu() {
        val lsu = pack.teams.first { it.id == "lsu" }
        val bama = pack.teams.first { it.id == "alabama" }
        val m = Uniforms.matchup(lsu, bama, 1L)
        assertTrue(m.home.light, "LSU wears white at home")
        assertFalse(m.away.light, "Alabama must wear crimson at LSU")
        // The user's white set is off limits there.
        val vs = Uniforms.forGame(lsu, bama, userHome = false, userSet = 1, seed = 1L)
        assertFalse(Uniforms.clash(vs.home, vs.away))
    }

    @Test
    fun alternatesShowUpSometimesForSchoolsThatHaveThem() {
        val oregon = pack.teams.first { it.id == "oregon" }
        val picks = (1L..200L).map { Uniforms.homePick(oregon, it, Uniforms.Occasion(night = it % 3 == 0L)) }
        val alts = picks.count { it.alternate }
        assertTrue(alts in 20..140, "Oregon wore alternates $alts times in 200")
        val bama = pack.teams.first { it.id == "alabama" }
        assertTrue((1L..200L).all { !Uniforms.homePick(bama, it).alternate }, "Alabama has no alternates")
    }

    @Test
    fun careerGameUsesYourPickAndRecruitsNoticeAFreshAlternateAtHome() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "oregon", Role.HC, Difficulty.NORMAL, 11)
        // Find a home game.
        while (c.userGameThisWeek()?.homeId != c.userTeamId) step(c)
        val g = c.userGameThisWeek()!!
        val opts = UniformDay.options(c, g)
        assertTrue(opts.all { it.legal }, "At home every set is allowed")
        val alt = opts.indexOfFirst { it.uniform.alternate }
        val sim = SeasonEngine.startLiveGame(c, PlayMode.QUICK_SIM, true, true, uniform = alt)
        assertEquals(alt, sim.setup.uniforms!!.home.index)
        assertFalse(Uniforms.clash(sim.setup.uniforms!!.home, sim.setup.uniforms!!.away))
        assertEquals(alt, c.liveGame!!.uniform)
        assertEquals(4, UniformDay.recruitBuzz(c).first)
        // Saved and loaded mid-game, the pick survives.
        val back = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(alt, SeasonEngine.resumeLiveGame(back)!!.setup.uniforms!!.home.index)
        // The same alternate again soon is old news.
        c.uniforms.worn.add(c.uniforms.worn.size - 1, WornUniform(c.season, g.week - 1, alt, true))
        assertEquals(0, UniformDay.recruitBuzz(c).first)
    }

    @Test
    fun roadPicksThatClashAreOffLimits() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "alabama", Role.HC, Difficulty.NORMAL, 5)
        var checked = 0
        repeat(14) {
            val g = c.userGameThisWeek()
            if (g != null && g.awayId == c.userTeamId) {
                val home = UniformDay.homeOpponentPick(c, g)!!
                for (o in UniformDay.options(c, g)) assertEquals(!Uniforms.clash(o.uniform, home), o.legal)
                val m = UniformDay.matchup(c, g, 0)
                assertFalse(Uniforms.clash(m.home, m.away))
                checked++
            }
            step(c)
        }
        assertTrue(checked > 0)
    }

    @Test
    fun version12SaveLoadsWithNoUniformHistory() {
        val text = javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertTrue(c.uniforms.worn.isEmpty())
        val g = assertNotNull(c.userGameThisWeek())
        val m = UniformDay.matchup(c, g, -1)
        assertFalse(Uniforms.clash(m.home, m.away))
    }
}
