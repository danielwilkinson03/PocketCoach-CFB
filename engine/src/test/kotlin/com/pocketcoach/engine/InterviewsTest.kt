package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Ask
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Contracts
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Interviews
import com.pocketcoach.engine.season.JobOffer
import com.pocketcoach.engine.season.Jobs
import com.pocketcoach.engine.season.OfferStatus
import com.pocketcoach.engine.season.Pitch
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class InterviewsTest {
    private val pack = DataPackLoader.load()

    private fun career(team: String, role: Role, seed: Long = 5) =
        SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NORMAL, seed)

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

    private fun interviewFor(c: Career, team: String, role: Role = Role.HC, reach: Boolean = false) =
        JobOffer(team, role, "test", status = OfferStatus.INTERVIEW, reach = reach).also { c.offers.add(it) }

    private fun best(c: Career, o: JobOffer) = Interviews.questions(c, o).map { q -> q.answers.maxBy { Interviews.points(Interviews.style(c, o), it.first) }.first }
    private fun worst(c: Career, o: JobOffer) = Interviews.questions(c, o).map { q -> q.answers.minBy { Interviews.points(Interviews.style(c, o), it.first) }.first }

    @Test
    fun everyQuestionOffersWhatTheBossWantsAndWhatTheBossDislikes() {
        val c = career("kansas", Role.HC)
        for (team in listOf("georgia", "tulane", "umass", "oregon", "iowa")) {
            val o = interviewFor(c, team)
            val s = Interviews.style(c, o)
            val qs = Interviews.questions(c, o)
            assertEquals(Interviews.QUESTIONS, qs.size)
            assertEquals("What does your first year look like?", qs[0].text)
            qs.forEach { q ->
                val pitches = q.answers.map { it.first }
                assertEquals(3, pitches.toSet().size, q.text)
                assertTrue(s.wants in pitches && s.dislikes in pitches, "$team ${q.text}")
            }
            assertEquals(qs.map { it.text }, Interviews.questions(c, o).map { it.text }, "same questions every time")
        }
    }

    @Test
    fun answersDecideAJobYouCouldGoEitherWayOn() {
        // Find jobs where the resume alone is close to the other finalist: good answers win, bad answers lose.
        var checked = 0
        for (seed in 1L..12L) {
            val c = career("kansas", Role.HC, seed)
            c.reputation = 60
            for (t in c.teams.filter { it.prestige in 60..75 }.take(15)) {
                val probe = JobOffer(t.id, Role.HC, "probe", status = OfferStatus.INTERVIEW)
                val gap = Interviews.resume(c, probe) - Interviews.rival(c, probe)
                if (gap !in -15..5) continue
                val good = interviewFor(c, t.id)
                assertTrue(Interviews.interview(c, good, best(c, good)).hired, "great answers win ${t.id} (gap $gap)")
                assertEquals(OfferStatus.OFFERED, good.status)
                c.offers.remove(good)
                val bad = interviewFor(c, t.id)
                val r = Interviews.interview(c, bad, worst(c, bad))
                assertFalse(r.hired, "bad answers lose ${t.id} (gap $gap)")
                assertEquals(OfferStatus.PASSED, bad.status)
                c.offers.remove(bad)
                checked++
            }
        }
        assertTrue(checked >= 5, "found $checked close jobs")
    }

    @Test
    fun oneInterviewPerJobAndNoContractTalksBeforeAnOffer() {
        val c = career("kansas", Role.HC)
        val o = interviewFor(c, "georgia")
        assertEquals("Win the interview first.", Contracts.negotiate(c, o, Ask.MONEY))
        assertEquals("", o.talks)
        val first = Interviews.interview(c, o, worst(c, o))
        val again = Interviews.interview(c, o, best(c, o))
        assertEquals(first.score, again.score, "no retakes")
    }

    @Test
    fun aJobYouHaventWonCantBeTakenAndPromisesSetTheHotSeat() {
        val c = career("kansas", Role.HC)
        playSeason(c)
        c.fired = false
        val o = JobOffer("georgia", Role.HC, "test", status = OfferStatus.INTERVIEW)
        c.offers = mutableListOf(o)
        SeasonEngine.beginOffseason(c, o)
        assertEquals("kansas", c.userTeamId, "an interview isn't a job")

        val d = career("kansas", Role.HC)
        playSeason(d)
        d.fired = false
        d.reputation = 90
        val win = JobOffer("tulane", Role.HC, "test", status = OfferStatus.INTERVIEW)
        d.offers = mutableListOf(win)
        val r = Interviews.interview(d, win, List(Interviews.QUESTIONS) { Pitch.WIN_NOW })
        assertTrue(r.hired, r.feedback)
        assertTrue(r.promise > 0)
        SeasonEngine.beginOffseason(d, win)
        assertEquals("tulane", d.userTeamId)
        assertEquals(15 + r.promise, d.hotSeat, "bold promises mean higher expectations")
    }

    @Test
    fun theCarouselBringsInterviewsALongShotAndAFiredCoachAlwaysHasAnOffer() {
        val c = career("kansas", Role.HC)
        playSeason(c)
        c.fired = false
        c.reputation = 55
        val offers = Jobs.offers(c)
        assertTrue(offers.all { it.status == OfferStatus.INTERVIEW }, "schools interview before offering")
        offers.filter { it.reach }.forEach { o ->
            assertTrue(Interviews.outlook(c, o) in listOf("Underdog", "Long shot"), "${o.teamId} ${Interviews.outlook(c, o)}")
            assertTrue(Interviews.interview(c, o.also { c.offers.add(it) }, worst(c, o)).hired.not(), "a long shot needs a great interview")
        }
        c.fired = true
        val fired = Jobs.offers(c)
        assertTrue(fired.size >= 3)
        assertEquals(1, fired.count { it.status == OfferStatus.OFFERED }, "one school offers outright")
        // Losing every interview still leaves a job.
        c.offers = fired.toMutableList()
        c.offers.filter { it.status == OfferStatus.INTERVIEW }.forEach { Interviews.interview(c, it, worst(c, it)) }
        val old = c.userTeamId
        SeasonEngine.beginOffseason(c, null)
        assertNotEquals(old, c.userTeamId)
    }

    @Test
    fun coordinatorJobsAreInterviewsWithTheHeadCoach() {
        val c = career("kansas", Role.OC)
        val o = interviewFor(c, "oregon", Role.OC)
        assertEquals("Head coach", Interviews.interviewer(o))
        assertEquals("Athletic director", Interviews.interviewer(interviewFor(c, "oregon", Role.HC)))
    }

    /** A save written by version 14 (before interviews) at the carousel keeps its offers as firm offers. */
    @Test
    fun versionFourteenSaveAtTheCarouselKeepsItsOffers() {
        val text = javaClass.classLoader!!.getResource("saves/v14-carousel.json")!!.readText()
        assertTrue(text.contains("\"saveVersion\":14"))
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertTrue(c.offers.isNotEmpty())
        assertTrue(c.offers.all { it.status == OfferStatus.OFFERED && it.interview == null })
        val pick = c.offers.first()
        SeasonEngine.beginOffseason(c, pick)
        assertEquals(pick.teamId, c.userTeamId)
    }

    /** Writes the v14 fixture (run once with WRITE_V14_SAVE=1). */
    @Test
    fun writeVersionFourteenFixture() {
        if (System.getenv("WRITE_V14_SAVE") != "1") return
        var c: Career
        var seed = 3L
        do {
            c = career("tulane", Role.HC, seed++)
            playSeason(c)
            c.fired = false
            c.offers = Jobs.offers(c).onEach { Contracts.terms(c, it) }.toMutableList()
        } while (c.offers.isEmpty())
        val obj = Json.parseToJsonElement(SaveCodec.encode(c)).jsonObject
        val offers = JsonArray(obj["offers"]!!.let { it as JsonArray }.map { o ->
            JsonObject(o.jsonObject - "status" - "interview" - "reach")
        })
        val out = JsonObject(obj + ("offers" to offers) + ("saveVersion" to JsonPrimitive(14)))
        File("src/test/resources/saves/v14-carousel.json").writeText(out.toString())
    }
}
