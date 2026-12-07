package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.OffseasonStep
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

class EarlyEnrolleeTest {
    private val pack = DataPackLoader.load()

    private fun playWeek(c: Career) {
        if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); return }
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
        sim.simToEnd()
        SeasonEngine.finishUserGame(c, sim)
    }

    /** Real-life rates: about half of a power program's high school signees enroll early, fewer at small schools. */
    @Test
    fun earlyEnrollmentRatesLookReal() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "ohio-state", Role.HC, Difficulty.NORMAL, 7)
        val st = Recruiting.state(c)
        val hs = st.prospects.filter { !it.transfer }
        fun share(school: String, pick: (com.pocketcoach.engine.season.Prospect) -> Boolean = { true }): Double {
            val group = hs.filter(pick)
            return group.count { p -> val was = p.committedTo; p.committedTo = school; val y = Recruiting.plansEarly(c, p); p.committedTo = was; y } / group.size.toDouble()
        }
        val big = share("ohio-state") { it.stars >= 4 }
        val small = share(pack.teams.minByOrNull { it.prestige }!!.id) { it.stars <= 3 }
        val qbs = share("ohio-state") { it.position == com.pocketcoach.engine.model.Position.QB }
        assertTrue(big in 0.45..0.80, "4-5 stars at Ohio State: $big")
        assertTrue(small in 0.10..0.35, "2-3 stars at the smallest school: $small")
        assertTrue(qbs > share("ohio-state"), "quarterbacks enroll early more often")
        // The plan never changes: asking twice gives the same answer.
        hs.take(50).forEach { p -> p.committedTo = "ohio-state"; assertEquals(Recruiting.plansEarly(c, p), Recruiting.plansEarly(c, p)) }
    }

    @Test
    fun askingACommitToEnrollEarlyCostsAnHourAndCanOnlyBeAskedOnce() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "ohio-state", Role.HC, Difficulty.NORMAL, 7)
        val st = Recruiting.state(c)
        val asks = st.prospects.filter { !it.transfer && it.committedTo == null }.take(60)
        asks.forEach { it.committedTo = c.userTeamId }
        var yes = 0
        var asked = 0
        for (p in asks) {
            st.hoursLeft = 10
            if (Recruiting.plansEarly(c, p)) { assertNotNull(Recruiting.askEarlyProblem(c, p)); continue }
            assertNull(Recruiting.askEarlyProblem(c, p))
            Recruiting.askEarly(c, p)
            asked++
            assertEquals(10 - Recruiting.ASK_EARLY_HOURS, st.hoursLeft)
            assertTrue(p.earlyAsk in 1..2)
            if (p.earlyAsk == 1) { yes++; assertTrue(Recruiting.plansEarly(c, p)) }
            assertNotNull(Recruiting.askEarlyProblem(c, p), "only one ask")
        }
        assertTrue(asked > 5 && yes in 1 until asked, "some say yes, some no: $yes of $asked")
        // A signed recruit can't be asked; neither can someone else's commit.
        val other = st.prospects.first { !it.transfer && it.committedTo == null }
        other.committedTo = "michigan"
        assertNotNull(Recruiting.askEarlyProblem(c, other))
    }

    /**
     * A version 14 save made after the early signing period loads, its December signees are marked, and the early
     * enrollees go through spring practice: they join ahead of their recruit rating, summer arrivals don't.
     */
    @Test
    fun oldSaveEarlyEnrolleesGrowInSpringAndSummerArrivalsDoNot() {
        val text = javaClass.classLoader!!.getResource("saves/v14-before-early-enrollees.json")!!.readText()
        assertTrue(text.contains("\"saveVersion\":14"))
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        val signees = Recruiting.incoming(c).filter { !it.transfer }
        assertTrue(signees.isNotEmpty() && signees.all { it.signedEarly }, "December signees marked")
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 40) playWeek(c)
        SeasonEngine.reviewSeason(c)
        SeasonEngine.beginOffseason(c, null)
        guard = 0
        while (c.offseasonStep != OffseasonStep.SPRING && guard++ < 10) SeasonEngine.advanceOffseason(c)
        val early = Recruiting.earlyEnrollees(c)
        val summer = Recruiting.incoming(c).filter { !it.transfer && it !in early }
        assertTrue(early.isNotEmpty(), "Tulane has some early enrollees")
        assertTrue(summer.isNotEmpty(), "and some summer arrivals")
        assertTrue(summer.none { it.signedEarly && Recruiting.isEarlyEnrollee(c, it) })
        SeasonEngine.advanceOffseason(c)
        fun joined(p: com.pocketcoach.engine.season.Prospect) = c.roster.firstOrNull {
            it.year == ClassYear.FR && it.firstName == p.player.firstName && it.lastName == p.player.lastName && it.position == p.position
        }
        for (p in early) {
            val r = joined(p) ?: continue
            val room = p.player.potential - p.trueOverall
            assertTrue(r.overall > p.trueOverall || room <= 0, "${p.name} grew in spring: ${p.trueOverall} -> ${r.overall}")
        }
        for (p in summer) {
            val r = joined(p) ?: continue
            assertEquals(p.trueOverall, r.overall, "${p.name} arrives in summer unchanged")
        }
        assertTrue(c.news.any { "early enrollee" in it })
    }
}
