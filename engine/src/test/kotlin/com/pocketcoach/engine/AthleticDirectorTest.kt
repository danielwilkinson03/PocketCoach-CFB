package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.AdAction
import com.pocketcoach.engine.season.AdStyle
import com.pocketcoach.engine.season.AthleticDirector
import com.pocketcoach.engine.season.AthleticDirectors
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.MeetingKind
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.SeasonRecord
import com.pocketcoach.engine.season.Staff
import com.pocketcoach.engine.season.TodoTarget
import com.pocketcoach.engine.season.WeekTodo
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AthleticDirectorTest {
    private val pack = DataPackLoader.load()

    private fun career(team: String = "kansas-state", role: Role = Role.HC, difficulty: Difficulty = Difficulty.NORMAL) =
        SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, difficulty, 11)

    private fun withAd(c: Career, style: AdStyle, patience: Int = 50, generosity: Int = 50) {
        AthleticDirectors.state(c).ad = AthleticDirector("Test Boss", c.season - 55, style, patience, generosity, c.season - 3, "Test")
    }

    private fun answer(c: Career, action: AdAction): String? {
        val m = AthleticDirectors.state(c).meeting ?: return null
        m.topics.forEachIndexed { ti, t ->
            val ci = t.choices.indexOfFirst { it.action == action }
            if (ci >= 0 && t.answered == null) return AthleticDirectors.answer(c, ti, ci)
        }
        return null
    }

    private fun playSeason(c: Career) {
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 60) {
            if (c.userGameThisWeek() == null) {
                if (c.phase == SeasonPhase.POSTSEASON && c.champion != null) break
                SeasonEngine.endWeek(c); continue
            }
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
        SeasonEngine.reviewSeason(c)
    }

    @Test
    fun headCoachMeetsTheAdBeforeTheSeasonWithADemand() {
        val c = career()
        val s = AthleticDirectors.state(c)
        assertTrue(s.ad.name.isNotBlank())
        val m = assertNotNull(s.meeting, "preseason meeting")
        assertEquals(MeetingKind.PRESEASON, m.kind)
        assertNotNull(s.demand, "every style makes a demand")
        assertTrue(c.userGameThisWeek() == null || WeekTodo.items(c).any { it.target == TodoTarget.ATHLETIC_DIRECTOR }, "the meeting is on the to-do list")
        assertNotNull(answer(c, AdAction.AGREE_DEMAND))
        assertNotNull(answer(c, AdAction.KEEP_BUDGET))
        assertNull(s.meeting, "meeting closes when every topic is answered")
        assertTrue(s.log.isNotEmpty())
    }

    @Test
    fun coordinatorsOnlySeeTheProfile() {
        val c = career(role = Role.OC)
        val s = AthleticDirectors.state(c)
        assertNull(s.meeting)
        assertNull(s.demand)
        assertEquals(1.0, AthleticDirectors.pressure(c))
        assertNotNull(AthleticDirectors.presidentProblem(c))
    }

    @Test
    fun generousAdsPayMoreAndSavingsShrinkTheBudget() {
        val c = career()
        withAd(c, AdStyle.BUILDER, generosity = 90)
        val rich = Staff.budgetK(c)
        val richFund = com.pocketcoach.engine.season.Facilities.yearlyIncomeK(c)
        withAd(c, AdStyle.BUDGET_HAWK, generosity = 10)
        val poor = Staff.budgetK(c)
        assertTrue(rich > poor * 1.15, "generous $rich vs tight $poor")
        assertTrue(richFund > com.pocketcoach.engine.season.Facilities.yearlyIncomeK(c) * 1.1)
        val before = Staff.budgetK(c)
        val conf = AthleticDirectors.state(c).confidence
        answer(c, AdAction.OFFER_SAVINGS)
        assertTrue(Staff.budgetK(c) < before, "saving 5% lowers the budget")
        assertEquals(conf + 7, AthleticDirectors.state(c).confidence, "a budget hawk loves savings")
    }

    @Test
    fun impatientAdsHeatTheSeatFaster() {
        val c = career()
        withAd(c, AdStyle.WIN_NOW, patience = 10)
        val hot = AthleticDirectors.scaleHotSeat(c, 10)
        withAd(c, AdStyle.OLD_SCHOOL, patience = 90)
        val calm = AthleticDirectors.scaleHotSeat(c, 10)
        assertTrue(hot > calm + 3, "impatient $hot vs patient $calm")
        assertEquals(-5, AthleticDirectors.scaleHotSeat(c, -5), "good news is never shrunk")
    }

    @Test
    fun pushingBackNeedsTrustAndDropsTheDemand() {
        val c = career()
        val s = AthleticDirectors.state(c)
        s.confidence = 20
        AthleticDirectors.seasonStart(c)
        assertFalse(s.meeting!!.topics.first().choices.first { it.action == AdAction.PUSH_BACK }.enabled, "low trust: can't push back")
        s.confidence = 60
        // A fresh meeting with enough trust.
        AthleticDirectors.seasonStart(c)
        answer(c, AdAction.PUSH_BACK)
        assertFalse(s.demand!!.accepted)
        assertEquals(54, s.confidence)
    }

    @Test
    fun theDemandIsSettledAtSeasonEndAndTheReviewMeetingFollows() {
        val c = career(difficulty = Difficulty.NO_FIRING)
        val conf = AthleticDirectors.state(c).confidence
        AthleticDirectors.skip(c)
        assertTrue(AthleticDirectors.state(c).demand!!.accepted, "a skipped meeting leaves the demand standing")
        assertEquals(conf, AthleticDirectors.state(c).confidence, "skipping changes nothing")
        playSeason(c)
        val s = AthleticDirectors.state(c)
        val d = s.demand!!
        assertNotNull(d.met, "demand graded")
        assertEquals(MeetingKind.REVIEW, s.meeting?.kind)
        // Skipping the review meeting changes nothing and the offseason carries on.
        SeasonEngine.runOffseason(c, null)
        assertEquals(2027, c.season)
        assertEquals(MeetingKind.PRESEASON, AthleticDirectors.state(c).meeting?.kind)
    }

    @Test
    fun trustDecidesCloseCalls() {
        val c = career()
        c.history += SeasonRecord(c.season - 1, c.userTeamId, Role.HC, 5, 7, "No postseason", 0, 2)
        val s = AthleticDirectors.state(c)
        s.confidence = 80
        assertFalse(AthleticDirectors.decideFiring(c, true), "a trusting AD saves you once")
        assertTrue(AthleticDirectors.decideFiring(c, true), "but not twice")
        s.confidence = 5
        c.hotSeat = 80
        assertTrue(AthleticDirectors.decideFiring(c, false), "no trust and a hot seat costs the job")
        val off = career(difficulty = Difficulty.NO_FIRING)
        AthleticDirectors.state(off).confidence = 0
        off.hotSeat = 100
        assertFalse(AthleticDirectors.decideFiring(off, false), "firing off means never")
    }

    @Test
    fun goingToThePresidentReplacesTheAdOrBackfires() {
        var replaced = 0; var backfired = 0
        for (seed in 1L..30L) {
            val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "kansas-state", Role.HC, Difficulty.NORMAL, seed)
            c.phase = SeasonPhase.REVIEW
            c.reputation = 75
            val s = AthleticDirectors.state(c)
            s.confidence = 20
            assertNull(AthleticDirectors.presidentProblem(c))
            val old = s.ad.name
            val seat = c.hotSeat
            AthleticDirectors.goToPresident(c)
            if (s.ad.name != old) { replaced++; assertTrue(c.hotSeat <= seat) } else { backfired++; assertTrue(c.hotSeat >= seat + 15) }
            assertNotNull(AthleticDirectors.presidentProblem(c), "once per job")
        }
        assertTrue(replaced > 0 && backfired > 0, "replaced $replaced, backfired $backfired")
    }

    @Test
    fun adsComeAndGoOverALongCareer() {
        val c = career()
        val first = AthleticDirectors.state(c).ad.name
        var changes = 0
        repeat(30) {
            if (AthleticDirectors.offseason(c).isNotEmpty()) changes++
            c.season++
        }
        assertTrue(changes in 1..12, "AD changes in 30 years: $changes")
        assertNotEquals(first, AthleticDirectors.state(c).ad.name)
    }

    @Test
    fun everySchoolHasItsOwnAdAndOffersShowThem() {
        val c = career()
        val a = AthleticDirectors.forSchool(c, "ohio-state", c.season)
        assertEquals(a.name, AthleticDirectors.forSchool(c, "ohio-state", c.season).name, "same AD every time")
        val styles = c.teams.map { AthleticDirectors.forSchool(c, it.id, c.season).style }.toSet()
        assertEquals(AdStyle.entries.toSet(), styles, "every personality shows up somewhere")
    }

    @Test
    fun oldSavesGetAnAdAndKeepPlaying() {
        val text = javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertNull(c.ad, "no AD saved yet")
        val s = AthleticDirectors.state(c)
        assertEquals(c.userTeamId, s.teamId)
        assertNull(s.demand, "no demand until next season")
        assertTrue(Staff.budgetK(c) > 0)
        // Round trip.
        val again = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(s.ad.name, again.ad?.ad?.name)
    }
}
