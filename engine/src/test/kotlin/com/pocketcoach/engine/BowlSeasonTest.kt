package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.BowlPlan
import com.pocketcoach.engine.season.BowlSeason
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.OptOutPitch
import com.pocketcoach.engine.season.OptOutStatus
import com.pocketcoach.engine.season.Pros
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BowlSeasonTest {
    private val pack = DataPackLoader.load()

    private fun playWeek(c: Career) {
        if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); return }
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
        sim.simToEnd()
        SeasonEngine.finishUserGame(c, sim)
    }

    /** A career played up to selection day (the first postseason week). */
    private fun toBowlWeek(team: String, seed: Long): Career {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, Role.HC, Difficulty.NO_FIRING, seed)
        var guard = 0
        while (c.phase != SeasonPhase.POSTSEASON && c.phase != SeasonPhase.REVIEW && guard++ < 40) playWeek(c)
        return c
    }

    /** A career whose team is in a (non-playoff) bowl this week. */
    private fun bowlCareer(): Career {
        for ((team, seed) in listOf("lsu" to 5L, "texas-a-m" to 6L, "usc" to 7L, "miami" to 8L, "florida" to 9L, "tennessee" to 10L)) {
            val c = toBowlWeek(team, seed)
            val g = c.userGameThisWeek()
            if (g != null && !BowlSeason.isPlayoff(g) && BowlSeason.state(c)?.cases?.isNotEmpty() == true) return c
        }
        error("No bowl team with draft prospects found")
    }

    @Test
    fun optOutRatesFollowRealPatterns() {
        fun ch(r: Int, playoff: Boolean = false, y: ClassYear = ClassYear.SR) = BowlSeason.optOutChance(r, y, playoff, 0, false)
        assertTrue(ch(1) > 0.7, "most first-round seniors skip a minor bowl")
        assertTrue(ch(1) > ch(2) && ch(2) > ch(3) && ch(3) > ch(4) && ch(4) > ch(6) && ch(6) > ch(8))
        assertTrue(ch(8) < 0.05, "undrafted players almost always play")
        assertTrue(ch(1, playoff = true) < 0.06, "almost nobody opts out of the playoff")
        assertTrue(ch(3, y = ClassYear.JR) < ch(3), "juniors only sit out if they're turning pro")
    }

    @Test
    fun bowlSeasonOpensWithOptOutsPitchesPracticesAndTrip() {
        val c = bowlCareer()
        val st = BowlSeason.state(c)!!
        assertTrue(st.gameLabel.isNotEmpty())
        assertTrue(st.cases.all { case -> c.roster.first { it.id == case.playerId }.year in setOf(ClassYear.SR, ClassYear.JR) })
        // Other bowl teams have opt-outs too: a realistic national total (dozens, not hundreds).
        val national = st.cpuOptOuts.values.sumOf { it.size }
        assertTrue(national in 10..250, "national opt-outs $national")
        // The bowl trip starts in the locker room for a neutral-site bowl.
        val g = c.userGameThisWeek()!!
        if (g.neutral) assertTrue(c.event?.bowlTrip == true, "bowl trip event waiting")

        // One pitch per player.
        val case = st.cases.first()
        val odds = BowlSeason.pitchChance(c, case, OptOutPitch.TEAM)
        assertTrue(odds in 0.03..0.92)
        BowlSeason.pitch(c, case, OptOutPitch.TEAM)
        assertTrue(case.status != OptOutStatus.CONSIDERING)
        assertNotNull(BowlSeason.pitchProblem(c, case, OptOutPitch.TEAM))

        // Save and load in the middle of bowl week keeps everything.
        val loaded = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(Career.CURRENT_SAVE_VERSION, loaded.saveVersion)
        assertEquals(st.cases.map { it.status }, BowlSeason.state(loaded)!!.cases.map { it.status })

        BowlSeason.choosePlan(c, BowlPlan.YOUNG)
        SeasonEngine.prepareForGame(c)
        assertTrue(st.decided && st.cases.none { it.status == OptOutStatus.CONSIDERING })
        assertTrue(st.practiceNotes.isNotEmpty())
        assertTrue(c.prep.gamePlan.size <= 2, "young-player plan allows 2 keys")
        assertTrue(c.event?.bowlTrip != true, "staff wrap up the trip at kickoff")
        // Nobody who opted out (or was sent home) suits up.
        val out = BowlSeason.unavailable(c)
        val team = SeasonEngine.userGameTeam(c, emptySet())
        assertTrue(team.players.none { it.id in out })
        // The opponent's opt-outs miss the game too.
        val oppId = g.opponentOf(c.userTeamId)
        val oppOut = BowlSeason.cpuUnavailable(c, oppId)
        assertTrue(SeasonEngine.opponentGameTeam(c, oppId).players.none { it.id in oppOut })

        // Juniors who opted out have declared for the draft.
        val optedJuniors = st.cases.filter { it.status == OptOutStatus.OPTED_OUT && it.year == ClassYear.JR }.map { it.playerId }.toSet()
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 10) playWeek(c)
        SeasonEngine.reviewSeason(c)
        SeasonEngine.beginOffseason(c, null)
        for (id in optedJuniors) {
            val d = Pros.state(c).board.firstOrNull { it.playerId == id && it.school == c.userTeamId } ?: continue
            assertEquals(true, d.declared, "${d.name} opted out, so he's in the draft")
        }
    }

    @Test
    fun youngPlayerPracticesGrowFreshmenMore() {
        val base = bowlCareer()
        val text = SaveCodec.encode(base)
        fun youngGain(plan: BowlPlan): Int {
            val c = SaveCodec.decode(text)
            val before = c.roster.filter { it.year == ClassYear.FR || it.year == ClassYear.SO }.associate { it.id to it.overall }
            BowlSeason.choosePlan(c, plan)
            SeasonEngine.prepareForGame(c)
            return c.roster.filter { it.id in before }.sumOf { it.overall - before[it.id]!! }
        }
        val young = youngGain(BowlPlan.YOUNG)
        val prep = youngGain(BowlPlan.GAME_PREP)
        assertTrue(young > prep, "young plan $young vs game prep $prep")
    }
}
