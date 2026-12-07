package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Motive
import com.pocketcoach.engine.season.RecruitOrigin
import com.pocketcoach.engine.season.Recruiting
import com.pocketcoach.engine.season.SeasonEngine
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Junior college transfers, Australian punters and other international prospects. */
class RecruitOriginsTest {
    private val pack = DataPackLoader.load()
    private fun career(team: String = "iowa") = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, Role.HC, Difficulty.NO_FIRING, 7)

    @Test
    fun everyClassHasJucoAndInternationalProspects() {
        val c = career()
        val st = Recruiting.state(c)
        val hs = st.prospects.filter { it.origin == RecruitOrigin.HIGH_SCHOOL }
        val juco = st.prospects.filter { it.juco }
        val intl = st.prospects.filter { it.international }
        assertEquals(420, hs.size, "the high school class is unchanged")
        assertEquals(30, juco.size)
        assertEquals(18, intl.size)
        // JUCO: mostly juniors (two of five seasons used), older, ready to play, less growth left.
        assertTrue(juco.all { it.player.year == ClassYear.JR || it.player.year == ClassYear.SO })
        assertTrue(juco.count { it.player.year == ClassYear.JR } >= 15, "most JUCO players arrive as juniors")
        assertTrue(juco.all { Motive.PLAYING_TIME in it.motives && it.scouted == 1 && it.fromSchool.isNotBlank() })
        assertTrue(juco.map { it.originRank }.sorted() == (1..30).toList())
        for (stars in 3..4) {
            val j = juco.filter { it.stars == stars }.map { it.trueOverall }
            val h = hs.filter { it.stars == stars }.map { it.trueOverall }
            if (j.size >= 3) assertTrue(j.average() > h.average(), "$stars-star JUCOs are more ready than high schoolers: ${j.average()} vs ${h.average()}")
        }
        assertTrue(juco.map { it.player.potential - it.trueOverall }.average() < hs.map { it.player.potential - it.trueOverall }.average())
        // Australian punters: older, polished freshmen.
        val aussies = intl.filter { it.position == Position.P || it.position == Position.K }.filter { it.fromSchool == "ProKick Australia" }
        assertEquals(8, aussies.size)
        assertTrue(aussies.all { it.age in 21..26 && it.player.year == ClassYear.FR && it.trueOverall >= 55 })
        // Other internationals: raw, big upside, hard to scout, don't care about distance from home.
        val others = intl - aussies.toSet()
        assertTrue(others.all { it.player.potential - it.trueOverall >= 10 && it.scouted == 0 })
        assertTrue(intl.none { Motive.PROXIMITY in it.motives })
        fun width(list: List<com.pocketcoach.engine.season.Prospect>) = list.map { it.overallRange().let { r -> r.last - r.first } }.average()
        assertTrue(width(others) > width(hs.filter { it.scouted == 0 }), "international ranges are wider: ${width(others)} vs ${width(hs.filter { it.scouted == 0 })}")
        // Rival schools chase them too.
        assertTrue((juco + intl).count { it.offers.isNotEmpty() } >= 30)
    }

    @Test
    fun nilDealsNeverOutlastEligibility() {
        val c = career()
        val st = Recruiting.state(c)
        val p = st.prospects.first { it.juco && it.player.year == ClassYear.JR && it.committedTo == null }
        p.offers += c.userTeamId
        p.userNil = 50
        p.committedTo = c.userTeamId
        Recruiting.syncDeals(c, st)
        assertEquals(3, p.seasonsLeft(), "a JUCO junior used two of his five seasons")
        assertEquals(3, st.deals.first { it.playerName == p.name }.years, "NIL deals run 3 years at most and never past eligibility")
        val so = st.prospects.first { it.juco && it.player.year == ClassYear.SO }
        assertEquals(3, so.dealYears())
    }

    @Test
    fun signeesJoinTheRosterWithTheirClass() {
        val c = career()
        val st = Recruiting.state(c)
        val j = st.prospects.first { it.juco && it.player.year == ClassYear.JR && it.committedTo == null }
        val a = st.prospects.first { it.international && it.position == Position.P && it.committedTo == null }
        for (p in listOf(j, a)) { p.offers += c.userTeamId; p.committedTo = c.userTeamId; p.signed = true }
        SeasonEngine.advanceRoster(c, Random(3))
        assertEquals(ClassYear.JR, c.roster.first { it.name == j.name }.year)
        assertEquals(ClassYear.FR, c.roster.first { it.name == a.name }.year)
    }

    @Test
    fun mostOfThemSignSomewhere() {
        val c = career()
        val st = Recruiting.state(c)
        Recruiting.earlySigning(c)
        Recruiting.signingDay(c)
        val extras = st.prospects.filter { it.origin != RecruitOrigin.HIGH_SCHOOL }
        assertTrue(extras.count { it.signed } >= extras.size * 0.6, "${extras.count { it.signed }} of ${extras.size} signed")
    }

    @Test
    fun oldSaveGetsThisYearsJucoClassOnce() {
        val text = javaClass.classLoader!!.getResource("saves/v12.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertTrue(c.recruiting!!.prospects.all { it.origin == RecruitOrigin.HIGH_SCHOOL }, "v12 prospects load as high schoolers")
        val before = c.recruiting!!.prospects.size
        val st = Recruiting.state(c)
        assertEquals(before + 48, st.prospects.size, "the open class gains its JUCO and international prospects")
        assertEquals(st.prospects.size, st.prospects.map { it.id }.toSet().size, "ids stay unique")
        Recruiting.state(c)
        assertEquals(before + 48, st.prospects.size, "only once")
        // And it survives a save round trip.
        val again = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(48, again.recruiting!!.prospects.count { it.origin != RecruitOrigin.HIGH_SCHOOL })
    }
}
