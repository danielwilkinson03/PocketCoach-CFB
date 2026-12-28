package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.PositionGroup
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.PositionCoach
import com.pocketcoach.engine.season.PositionCoaches
import com.pocketcoach.engine.season.RecruitAction
import com.pocketcoach.engine.season.Recruiting
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PositionCoachesTest {
    private val pack = DataPackLoader.load()

    private fun career(team: String, role: Role, seed: Long) = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NORMAL, seed)

    private fun setAll(c: Career, rating: Int) {
        c.positionCoaches = PositionGroup.entries.map { PositionCoach("Coach ${it.name}", it, rating, rating, 100, 45) }.toMutableList()
    }

    @Test
    fun everyCareerStartsWithAFullStaffWithinBudget() {
        for (team in listOf("texas", "tulane", "appalachian-state")) {
            val c = career(team, Role.HC, 11)
            assertEquals(PositionGroup.entries.toSet(), c.positionCoaches.map { it.group }.toSet(), team)
            assertTrue(PositionCoaches.payrollK(c) <= PositionCoaches.budgetK(c) + PositionGroup.entries.size * PositionCoaches.MIN_SALARY_K, "$team payroll ${PositionCoaches.payrollK(c)} vs ${PositionCoaches.budgetK(c)}")
            PositionGroup.entries.forEach { g -> assertTrue(PositionCoaches.candidates(c, g).isNotEmpty(), "$team has candidates for $g") }
            println("$team: usual level ${PositionCoaches.usualLevel(c)}, budget ${PositionCoaches.budgetK(c)}K, staff " +
                c.positionCoaches.joinToString { "${it.group.name} ${it.recruiting}/${it.development} ${it.salaryK}K" })
        }
    }

    @Test
    fun effectsStayModest() {
        val c = career("texas", Role.HC, 3)
        setAll(c, 99)
        PositionGroup.entries.forEach { assertTrue(PositionCoaches.developmentFactor(c, it) <= 1.15) }
        assertTrue(PositionCoaches.recruitingFactor(c, Position.QB) <= 1.2)
        c.positionCoaches.clear()
        PositionGroup.entries.forEach { assertTrue(PositionCoaches.developmentFactor(c, it) >= 0.85) }
        // A coach at the usual level for the school is the even line.
        setAll(c, PositionCoaches.usualLevel(c))
        assertEquals(1.0, PositionCoaches.developmentFactor(c, PositionGroup.OL), 1e-9)
        assertEquals(1.0, PositionCoaches.recruitingFactor(c, Position.CB), 1e-9)
        assertEquals(0, PositionCoaches.offseasonBonus(c, PositionGroup.OL))
    }

    @Test
    fun coordinatorsRunTheirOwnSide() {
        val c = career("tulane", Role.OC, 4)
        val qb = PositionCoaches.candidates(c, PositionGroup.QB).minByOrNull { it.salaryK }!!
        val dl = PositionCoaches.candidates(c, PositionGroup.DL).first()
        assertNotNull(PositionCoaches.hire(c, dl))
        assertNull(PositionCoaches.hire(c, qb))
        assertEquals(qb.name, PositionCoaches.coach(c, PositionGroup.QB)!!.name)
        assertTrue(qb !in c.positionPool)
        // Firing leaves the spot to a graduate assistant (vacant rating) until the next season.
        PositionCoaches.fire(c, PositionCoaches.coach(c, PositionGroup.QB)!!)
        assertNull(PositionCoaches.coach(c, PositionGroup.QB))
        PositionCoaches.fire(c, PositionCoaches.coach(c, PositionGroup.DL)!!)
        assertNotNull(PositionCoaches.coach(c, PositionGroup.DL), "an OC can't fire the DL coach")
    }

    @Test
    fun aGreatRecruiterWinsMoreInterest() {
        fun gain(rating: Int): Int {
            val c = career("tulane", Role.HC, 9)
            setAll(c, rating)
            val st = Recruiting.state(c)
            val p = st.prospects.first { it.position == Position.WR && it.committedTo == null && !it.transfer }
            val before = p.interest[c.userTeamId] ?: 0
            Recruiting.act(c, p, RecruitAction.CALL)
            return (p.interest[c.userTeamId] ?: 0) - before
        }
        val weak = gain(40)
        val great = gain(95)
        println("Call interest: weak WR coach +$weak, great WR coach +$great")
        assertTrue(great > weak)
        assertTrue(great < weak * 1.5, "an edge, not a runaway")
    }

    private fun playSeason(c: Career) {
        var guard = 0
        while (c.phase == SeasonPhase.REGULAR && guard++ < 40) {
            if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); continue }
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
    }

    private fun avgGain(before: List<Player>, after: List<Player>): Double {
        val now = after.associateBy { it.id }
        return before.filter { it.potential - it.overall >= 4 }.mapNotNull { b -> now[b.id]?.let { it.overall - b.overall } }.average()
    }

    @Test
    fun greatDevelopersHelpGrowthWithoutBreakingBalance() {
        // Three seasons: how much one roster grows in one season also depends on the breaks of twelve games.
        var w = 0.0; var g = 0.0
        val seeds = listOf(21L, 22L, 23L)
        for (seed in seeds) {
            val weak = career("texas", Role.HC, seed).also { setAll(it, 40) }
            val great = career("texas", Role.HC, seed).also { setAll(it, 95) }
            val before = weak.roster.toList()
            playSeason(weak)
            playSeason(great)
            val a = avgGain(before, weak.roster); val b = avgGain(before, great.roster)
            println("seed $seed weak %.2f great %.2f".format(a, b))
            w += a / seeds.size; g += b / seeds.size
        }
        println("In-season gain: weak position coaches %.2f, great %.2f".format(w, g))
        assertTrue(g > w, "better coaches grow players faster")
        // About half again as much growth (1.8 to 2.6 points here); the gap moves with the roster's mix of young players.
        assertTrue(g < w * 1.5 && g - w < 0.95, "a modest edge: $g vs $w")
    }

    @Test
    fun seasonEndCarouselRefreshesThePool() {
        val c = career("texas", Role.HC, 5)
        c.positionPool.clear()
        val news = PositionCoaches.carousel(c)
        assertTrue(c.positionPool.isNotEmpty())
        assertTrue(c.positionCoaches.all { it.years == 1 } || news.isNotEmpty())
    }

    /** Saves from before position coaches load with a full staff. */
    @Test
    fun oldSaveGetsAPositionStaff() {
        val text = javaClass.classLoader!!.getResource("saves/v11.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertEquals(PositionGroup.entries.size, c.positionCoaches.size)
        assertTrue(c.positionPool.isNotEmpty())
        val again = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(c.positionCoaches.map { it.name }, again.positionCoaches.map { it.name })
    }
}
