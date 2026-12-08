package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.exhibition.CallGrader
import com.pocketcoach.engine.exhibition.Exhibition
import com.pocketcoach.engine.exhibition.ExhibitionConfig
import com.pocketcoach.engine.exhibition.ExhibitionSave
import com.pocketcoach.engine.exhibition.Historic
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.TeamSide
import com.pocketcoach.engine.sim.Tempo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HistoricTest {
    private val pack = DataPackLoader.load()

    private fun cfg(id: String, seed: Long = 5) = Historic.game(id)!!.let { ExhibitionConfig(it.userId, it.opponentId, seed = seed, historicId = id) }

    @Test
    fun everyMomentLoadsWithItsRealSituationAndPlayers() {
        assertTrue(Historic.games.size >= 40, "games ${Historic.games.size}")
        for (g in Historic.games) {
            assertTrue(pack.teams.any { it.id == g.homeId } && pack.teams.any { it.id == g.awayId }, "${g.id} teams in pack")
            val sim = Exhibition.start(pack, cfg(g.id))
            val s = g.start
            assertEquals(s.homeScore, sim.homeScore, "${g.id} home score")
            assertEquals(s.awayScore, sim.awayScore, "${g.id} away score")
            assertEquals(if (s.possession == g.homeId) TeamSide.HOME else TeamSide.AWAY, sim.possession, "${g.id} possession")
            assertEquals(s.ballOn, sim.ballOn, "${g.id} ball")
            assertEquals(if (g.userId == g.homeId) TeamSide.HOME else TeamSide.AWAY, sim.userSide)
            if (!s.overtime) assertEquals(s.clock, sim.clock, "${g.id} clock")
            // The quarterback on the field is the real one from the box score.
            val realQb = g.players[s.possession]!!.first { it.pos == "QB" }
            val qb = sim.team(sim.possession).qb
            assertEquals("${realQb.f} ${realQb.l}", "${qb.firstName} ${qb.lastName}", "${g.id} QB")
            // Named stars are rated like stars.
            g.players.values.flatten().filter { it.star >= 90 }.forEach { st ->
                val p = (sim.setup.home.players + sim.setup.away.players).first { it.firstName == st.f && it.lastName == st.l }
                assertTrue(p.overall >= st.star - 12, "${g.id} ${st.l} overall ${p.overall} vs star ${st.star}")
            }
            assertTrue(g.real.plays.isNotEmpty(), "${g.id} has what really happened")
            sim.simToEnd()
            assertTrue(sim.isOver && sim.homeScore != sim.awayScore, "${g.id} finishes")
        }
    }

    @Test
    fun overtimeAnswerStartsWithTheOtherTeamsScoreOnTheBoard() {
        val g = Historic.game("second_and_26") ?: return
        val sim = Exhibition.start(pack, cfg(g.id))
        assertEquals(1, sim.overtime)
        assertEquals(75, sim.ballOn)
        assertEquals(3, sim.score(sim.userSide.other()) - sim.score(sim.userSide))
        sim.simToEnd()
        assertTrue(sim.isOver)
    }

    @Test
    fun momentsReplayExactly() {
        val c = cfg("rose_2006", 21)
        val sim = Exhibition.start(pack, c)
        var n = 0
        while (!sim.isOver && n < 6) {
            when (sim.pending()) {
                is Pending.OffenseCall -> { sim.submitOffense("mesh", false, Tempo.HURRY, 5); n++ }
                is Pending.DefenseCall -> { sim.submitDefense("c3_sky", 5); n++ }
                is Pending.FourthDown -> sim.decideFourth(com.pocketcoach.engine.sim.FourthDownChoice.GO)
                is Pending.Pat -> sim.decidePat(com.pocketcoach.engine.sim.PatChoice.KICK)
                is Pending.Kickoff -> sim.decideKickoff(com.pocketcoach.engine.sim.KickoffChoice.DEEP)
                is Pending.PuntReturn, is Pending.KickReturn, is Pending.IceKicker -> sim.simNext(false)
                Pending.Auto -> sim.simNext(false)
                Pending.Over -> {}
            }
        }
        val again = GameSim.replay(Exhibition.setup(pack, c), sim.actions)
        assertEquals(sim.clock, again.clock)
        assertEquals(sim.ballOn, again.ballOn)
        assertEquals(sim.homeScore, again.homeScore)
    }

    @Test
    fun callGradesRankOptionsQuickly() {
        val sim = Exhibition.start(pack, cfg("crabtree_2008"))
        assertTrue(CallGrader.canGrade(sim))
        val snap = CallGrader.snapshot(sim)
        val t0 = System.nanoTime()
        val r = CallGrader.gradeOffense(sim, snap, "four_verts", false, Tempo.HURRY)
        val ms = (System.nanoTime() - t0) / 1_000_000
        println("Grade: ${r.text} in $ms ms; options ${r.options}")
        assertTrue(r.options.size >= 6)
        assertTrue(r.best.winPct >= r.chosen.winPct)
        // Defense: Auburn stopping Alabama's last drive in the Kick Six game.
        val ds = Exhibition.start(pack, cfg("kick_six_2013"))
        val d = CallGrader.gradeDefense(ds, CallGrader.snapshot(ds), "c3_sky")
        println("Defense grade: ${d.text}")
        assertTrue(d.options.size >= 5)
        assertTrue(ms < 20_000, "grading took $ms ms")
    }

    @Test
    fun dailyStreakCountsConsecutiveWins() {
        val s = ExhibitionSave()
        Exhibition.recordDaily(s, 100, true)
        Exhibition.recordDaily(s, 101, true)
        assertEquals(2, s.dailyStreak)
        Exhibition.recordDaily(s, 101, false) // same day again doesn't count
        assertEquals(2, s.dailyStreak)
        Exhibition.recordDaily(s, 103, true) // skipped a day
        assertEquals(1, s.dailyStreak)
        Exhibition.recordDaily(s, 104, false)
        assertEquals(0, s.dailyStreak)
        assertEquals(2, s.dailyBestStreak)
        assertTrue(Historic.daily(20_000) != null)
    }
}
