package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.CampKind
import com.pocketcoach.engine.season.CampPlan
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Prospect
import com.pocketcoach.engine.season.RecruitAction
import com.pocketcoach.engine.season.RecruitPeriod
import com.pocketcoach.engine.season.Recruiting
import com.pocketcoach.engine.season.RecruitingTrail
import com.pocketcoach.engine.season.SeasonEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Recruiting calendar, official visits picked by game, in-home visits, summer camps and pipelines. */
class RecruitingTrailTest {
    private val pack = DataPackLoader.load()
    private fun career(team: String = "texas", seed: Long = 5) =
        SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, Role.HC, Difficulty.NORMAL, seed)

    /** An uncommitted prospect you can work, already offered. */
    private fun offered(c: Career, pick: (Prospect) -> Boolean = { true }): Prospect {
        val st = Recruiting.state(c)
        st.hoursLeft = 200
        val p = st.prospects.first { it.committedTo == null && !it.transfer && it.stars <= 3 && it.motives.none { m -> m.name == "NIL" } && pick(it) }
        assertNull(Recruiting.canAct(c, p, RecruitAction.OFFER))
        Recruiting.act(c, p, RecruitAction.OFFER, 10)
        assertTrue(c.userTeamId in p.offers)
        return p
    }

    @Test
    fun calendarFollowsTheSeason() {
        val c = career()
        assertEquals(RecruitPeriod.EVALUATION, RecruitingTrail.period(c))
        assertEquals(2, RecruitingTrail.hoursFor(c, RecruitAction.SCOUT), "scouting is cheaper in the evaluation period")
        c.week = c.regularWeeks - 1
        assertEquals(RecruitPeriod.CONTACT, RecruitingTrail.period(c))
        assertEquals(3, RecruitingTrail.hoursFor(c, RecruitAction.SCOUT))
    }

    @Test
    fun inHomeVisitsOnlyInAContactPeriod() {
        val c = career()
        val p = offered(c)
        assertEquals("Only in a contact period", Recruiting.canAct(c, p, RecruitAction.IN_HOME))
        c.week = c.regularWeeks - 1
        assertNull(Recruiting.canAct(c, p, RecruitAction.IN_HOME))
        val before = p.interest[c.userTeamId] ?: 0
        Recruiting.act(c, p, RecruitAction.IN_HOME)
        assertTrue(p.inHome)
        assertTrue((p.interest[c.userTeamId] ?: 0) - before >= 100, "an in-home visit is a big boost")
        assertEquals("Already visited his home", Recruiting.canAct(c, p, RecruitAction.IN_HOME))
    }

    @Test
    fun officialVisitHappensAtThePickedHomeGame() {
        val c = career()
        val p = offered(c)
        val games = RecruitingTrail.visitGames(c)
        assertTrue(games.isNotEmpty(), "home games to pick from")
        val g = games.first()
        Recruiting.act(c, p, RecruitAction.VISIT, visitWeek = g.week)
        assertEquals(g.week, p.visitWeek)
        assertTrue(!p.visited)
        assertEquals("Visit set for week ${g.week}", Recruiting.canAct(c, p, RecruitAction.VISIT))
        // The game is played (a home win), then the week's recruiting runs.
        g.homeScore = 38; g.awayScore = 10
        c.week = g.week
        val before = p.interest[c.userTeamId] ?: 0
        Recruiting.weekly(c)
        assertTrue(p.visited)
        assertTrue((p.interest[c.userTeamId] ?: 0) - before >= 150, "a home win on visit weekend sells the program")
        // A loss on the same day would have counted for much less.
        val win = RecruitingTrail.visitFactor(c, g)
        g.homeScore = 7; g.awayScore = 35
        assertTrue(RecruitingTrail.visitFactor(c, g) < win - 0.4)
    }

    @Test
    fun noVisitsInADeadPeriod() {
        val c = career()
        val p = offered(c)
        c.phase = com.pocketcoach.engine.season.SeasonPhase.POSTSEASON
        assertEquals(RecruitPeriod.DEAD, RecruitingTrail.period(c))
        assertEquals("Dead period: no visits", Recruiting.canAct(c, p, RecruitAction.VISIT))
    }

    @Test
    fun pipelinesStartFromTheRealRosterAndGrowWithSignees() {
        val c = career("texas")
        val tx = RecruitingTrail.pipeline(c, "TX")
        assertTrue(tx >= 70, "Texas recruits Texas (pipeline $tx)")
        assertTrue(RecruitingTrail.pipeline(c, "ND") == 0)
        val st = Recruiting.state(c)
        val texan = st.prospects.first { it.state == "TX" && !it.transfer }
        assertTrue(RecruitingTrail.pipelineFactor(c, texan) > 1.25)
        // Two signees from one high school make it a feeder; signees grow the state's pipeline.
        val fl = st.prospects.filter { it.state == "FL" && !it.transfer }.groupBy { RecruitingTrail.highSchool(c, it) }.values.first { it.size >= 2 }.take(2)
        val flBefore = RecruitingTrail.pipeline(c, "FL")
        RecruitingTrail.recordSignees(c, fl)
        assertTrue(RecruitingTrail.pipeline(c, "FL") > flBefore)
        assertTrue(RecruitingTrail.isFeeder(c, fl[0]))
        assertTrue(RecruitingTrail.ensure(c).feeders.keys.any { it.endsWith("|TX") }, "home-state feeder schools from day one")
    }

    @Test
    fun summerCampScoutsCampersAndFeedsThePipeline() {
        val c = career("texas")
        // Next summer: a satellite camp in Florida.
        c.trail.campPlan = CampPlan(CampKind.SATELLITE, "FL")
        val flBefore = RecruitingTrail.pipeline(c, "FL")
        c.season++
        c.recruiting = null
        val st = Recruiting.state(c)
        val campers = st.prospects.filter { it.campAttended }
        assertTrue(campers.size >= 15, "campers came (${campers.size})")
        assertTrue(campers.all { it.state == "FL" && it.scouted >= 1 })
        assertTrue(RecruitingTrail.pipeline(c, "FL") >= flBefore + 6 - 3, "satellite camp grows the pipeline")
        assertNull(c.trail.campPlan, "the plan is used up")
        assertTrue(c.trail.campReport.first().contains("Satellite camp in FL"))
    }

    @Test
    fun pipelineStatesStartWarmerAndComputerSchoolsUseTheirOwn() {
        val c = career("texas")
        val st = Recruiting.state(c)
        fun avg(f: (Prospect) -> Boolean) = st.prospects.filter { !it.transfer && it.committedTo == null && !it.campAttended && f(it) }.map { it.interest[c.userTeamId] ?: 0 }.average()
        val tx = avg { it.state == "TX" }
        val far = avg { RecruitingTrail.pipeline(c, it.state) == 0 }
        assertTrue(tx > far + 80, "Texans start warmer toward Texas ($tx vs $far)")
        // Computer schools lean on their own pipelines too.
        assertTrue(RecruitingTrail.aiPipelineFactor("georgia", "GA") > RecruitingTrail.aiPipelineFactor("georgia", "OR"))
    }

    @Test
    fun versionTwelveSaveGetsPipelinesOnLoad() {
        val text = javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertEquals("", c.trail.schoolId, "old saves have no trail yet")
        assertTrue(RecruitingTrail.pipeline(c, c.userTeam.state) >= 40)
        val st = assertNotNull(c.recruiting)
        assertTrue(st.prospects.all { it.visitWeek == 0 && !it.inHome })
        // Round trip keeps the new state.
        val again = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(c.trail.pipelines, again.trail.pipelines)
    }
}
