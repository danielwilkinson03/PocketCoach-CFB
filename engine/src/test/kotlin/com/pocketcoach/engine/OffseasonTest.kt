package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Focus
import com.pocketcoach.engine.season.OffseasonStep
import com.pocketcoach.engine.season.PortalStage
import com.pocketcoach.engine.season.RecruitAction
import com.pocketcoach.engine.season.Recruiting
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.Staff
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PatChoice
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.Tempo
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OffseasonTest {
    private val pack = DataPackLoader.load()

    private fun simSeason(c: com.pocketcoach.engine.season.Career) {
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

    @Test
    fun recruitingCycleSignsAClassAndPortalMovesPlayers() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "ohio-state", Role.HC, Difficulty.NORMAL, 21)
        val st = Recruiting.state(c)
        assertTrue(st.prospects.size >= 400, "a national prospect pool")
        assertTrue(st.prospects.none { it.origin == com.pocketcoach.engine.season.RecruitOrigin.HIGH_SCHOOL && it.scouted > 0 && !it.campAttended }, "high school ratings hidden until scouted or seen at your camp (JUCO film and academy tape start partly scouted)")
        assertEquals(2, c.staff.size, "head coach has an OC and a DC")
        // The user works a few prospects by hand in week 1.
        val target = st.prospects.first { it.stars == 5 && !it.campAttended }
        assertNull(Recruiting.canAct(c, target, RecruitAction.SCOUT))
        Recruiting.act(c, target, RecruitAction.SCOUT)
        assertEquals(1, target.scouted)
        assertTrue(target.overallRange().let { it.last - it.first } < 20, "scouting narrows the range")
        Recruiting.act(c, target, RecruitAction.OFFER)
        assertTrue(c.userTeamId in target.offers)

        simSeason(c)
        assertTrue(st.earlySigningDone, "early signing period ran")
        val commits = st.prospects.count { it.committedTo == c.userTeamId }
        assertTrue(commits >= 8, "staff and user landed commits ($commits)")

        SeasonEngine.beginOffseason(c, null)
        assertEquals(SeasonPhase.OFFSEASON, c.phase)
        assertEquals(OffseasonStep.PORTAL_KEEP, c.offseasonStep)
        SeasonEngine.advanceOffseason(c)
        assertEquals(OffseasonStep.PORTAL, c.offseasonStep)
        assertEquals(PortalStage.OPEN, st.portalStage)
        assertTrue(Recruiting.portalPlayers(c).size >= 60)
        SeasonEngine.advanceOffseason(c)
        assertEquals(PortalStage.DONE, st.portalStage)
        assertEquals(OffseasonStep.SIGNING, c.offseasonStep)
        SeasonEngine.advanceOffseason(c)
        assertEquals(OffseasonStep.SPRING, c.offseasonStep)
        val incoming = Recruiting.incoming(c)
        assertTrue(incoming.isNotEmpty())
        val names = incoming.map { it.name }.toSet()
        SeasonEngine.advanceOffseason(c, Focus.PASSING)
        // Draft night comes after spring practice, then the new season.
        assertEquals(OffseasonStep.DRAFT, c.offseasonStep)
        assertTrue(c.pros.drafts.isNotEmpty())
        SeasonEngine.advanceOffseason(c)
        // Summer conditioning comes after the draft, then the new season.
        assertEquals(OffseasonStep.SUMMER, c.offseasonStep)
        SeasonEngine.advanceOffseason(c)
        assertEquals(2027, c.season)
        assertEquals(OffseasonStep.NONE, c.offseasonStep)
        assertTrue(c.roster.size in 60..105, "roster within the limit (${c.roster.size})")
        assertTrue(c.roster.count { it.name in names } >= names.size * 8 / 10, "signees and transfers joined")
        // NIL deals carry over into the new cycle.
        assertTrue(Recruiting.state(c).deals.isNotEmpty())
        println("Class: ${incoming.count { !it.transfer }} recruits, ${incoming.count { it.transfer }} transfers. Roster ${c.roster.size}")
    }

    @Test
    fun coordinatorNeedsHeadCoachApprovalAndOnlyRecruitsOwnSide() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "tulane", Role.DC, Difficulty.NORMAL, 3)
        val st = Recruiting.state(c)
        assertEquals(25 + Staff.recruitingHours(c), st.hoursPerWeek)
        val qb = st.prospects.first { it.position == com.pocketcoach.engine.model.Position.QB }
        assertEquals("Not your side of the ball", Recruiting.canAct(c, qb, RecruitAction.CALL))
        assertTrue(c.staff.any { it.role == Role.HC } && c.staff.any { it.role == Role.OC })
        assertEquals("Only the head coach hires coordinators", Staff.hire(c, c.staff.first()))
    }

    @Test
    fun headCoachHiresFromThePoolWithinBudget() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, 5)
        simSeason(c)
        SeasonEngine.beginOffseason(c, null)
        assertTrue(c.coachPool.isNotEmpty())
        val cheap = c.coachPool.filter { it.role == Role.DC }.minByOrNull { it.salaryK }!!
        assertNull(Staff.hire(c, cheap))
        assertEquals(cheap.name, Staff.coach(c, Role.DC)!!.name)
        SeasonEngine.runOffseason(c, null)
        assertEquals(2027, c.season)
    }

    @Test
    fun takingANewJobMidOffseasonGivesTheNewSchoolsRoster() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "tulane", Role.OC, Difficulty.NORMAL, 8)
        simSeason(c)
        val offer = com.pocketcoach.engine.season.JobOffer("lsu", Role.HC, "test")
        SeasonEngine.runOffseason(c, offer)
        assertEquals("lsu", c.userTeamId)
        assertEquals(Role.HC, c.role)
        assertEquals(2, c.staff.size)
        assertTrue(c.roster.size >= 60)
    }

    @Test
    fun gameInProgressReplaysExactlyFromItsSave() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "alabama", Role.HC, Difficulty.NORMAL, 44)
        while (c.userGameThisWeek() == null) SeasonEngine.endWeek(c)
        SeasonEngine.prepareForGame(c)
        val sim = SeasonEngine.startLiveGame(c, PlayMode.FULL, true, true)
        val rng = Random(1)
        var steps = 0
        while (!sim.isOver && steps++ < 90) {
            when (val p = sim.pending()) {
                is Pending.OffenseCall -> sim.submitOffense(Playbook.offense[rng.nextInt(Playbook.offense.size)].id, rng.nextBoolean(), Tempo.NORMAL, rng.nextInt(5, 20))
                is Pending.DefenseCall -> sim.submitDefense(Playbook.defense[rng.nextInt(Playbook.defense.size)].id, rng.nextInt(5, 20))
                is Pending.FourthDown -> sim.decideFourth(FourthDownChoice.PUNT) ?: Unit
                is Pending.Pat -> sim.decidePat(PatChoice.KICK)
                else -> sim.simNext()
            }
            if (sim.atHalftime) sim.halftimeChanges(true, false, emptySet())
            if (steps == 40) sim.callTimeout(sim.userSide)
        }
        SeasonEngine.recordLiveGame(c, sim)
        val back = SaveCodec.decode(SaveCodec.encode(c))
        val again = SeasonEngine.resumeLiveGame(back)
        assertNotNull(again)
        assertEquals(sim.homeScore, again.homeScore)
        assertEquals(sim.awayScore, again.awayScore)
        assertEquals(sim.quarter, again.quarter)
        assertEquals(sim.clock, again.clock)
        assertEquals(sim.ballOn, again.ballOn)
        assertEquals(sim.log, again.log)
        sim.simToEnd()
        SeasonEngine.finishUserGame(c, sim)
        assertNull(c.liveGame)
    }
}
