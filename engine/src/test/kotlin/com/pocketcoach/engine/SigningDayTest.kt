package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.OffseasonStep
import com.pocketcoach.engine.season.Recruiting
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.SigningDay
import com.pocketcoach.engine.season.SigningKind
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SigningDayTest {
    private val pack = DataPackLoader.load()

    private fun simSeason(c: Career) {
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
    fun realSigningCalendar() {
        assertEquals(LocalDate.of(2026, 12, 2), SigningDay.earlyDate(2026))
        assertEquals(LocalDate.of(2027, 2, 3), SigningDay.nationalDate(2026))
        assertEquals(DayOfWeek.WEDNESDAY, SigningDay.earlyDate(2031).dayOfWeek)
        assertEquals("Wednesday, December 2, 2026", SigningDay.dateLabel(SigningDay.earlyDate(2026)))
        assertEquals("7:05 PM ET", SigningDay.clock(19 * 60 + 5))
        assertEquals("12:00 PM ET", SigningDay.clock(12 * 60))
    }

    @Test
    fun earlyAndNationalShowsSignTheWholeClass() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "georgia", Role.HC, Difficulty.NORMAL, 11)
        simSeason(c)
        val st = Recruiting.state(c)
        val early = assertNotNull(SigningDay.show(c, national = false), "early signing show ran in December")
        assertEquals("Wednesday, December 2, 2026", early.dateLabel)
        assertTrue(early.events.isNotEmpty())
        assertTrue(early.events.size <= 60, "a watchable show (${early.events.size})")
        assertEquals(early.events.sortedBy { it.minute }, early.events, "moments in time order")
        assertTrue(early.events.all { it.top.size == 5 && it.yourRank >= 1 }, "every moment carries the ranking ticker")
        assertTrue(early.events.any { it.kind == SigningKind.HAT }, "live hat announcements")
        assertTrue(early.events.any { it.kind == SigningKind.WAIT }, "some top recruits wait for February")
        early.events.filter { it.kind == SigningKind.HAT }.forEach { assertTrue(it.school in it.hats, "his pick is one of the hats on the table") }
        // Every recruit who signed with you is in your class, and your signees appear in the show.
        val yours = st.prospects.filter { it.signed && it.committedTo == c.userTeamId && !it.transfer }
        assertTrue(yours.size >= 8, "most of the class signs early (${yours.size})")
        assertEquals(early.yourSignees, yours.size)
        val shown = early.events.filter { it.school == c.userTeamId }.map { it.prospectId }.toSet()
        assertTrue(yours.all { it.id in shown }, "each of your signees gets a moment")
        val waiting = st.prospects.count { !it.signed && !it.transfer && it.committedTo == null }
        assertTrue(waiting > 0, "uncommitted recruits left for February")
        early.events.forEach { assertTrue(SigningDay.headline(c, it).isNotBlank() && SigningDay.take(c, it).isNotBlank()) }
        // Moments are saved packed into one line each and come back the same.
        early.events.forEach { assertEquals(it.pack(), com.pocketcoach.engine.season.SigningEvent.unpack(it.pack()).pack()) }

        SeasonEngine.beginOffseason(c, null)
        SeasonEngine.advanceOffseason(c)
        SeasonEngine.advanceOffseason(c)
        assertEquals(OffseasonStep.SIGNING, c.offseasonStep)
        // The app runs the show first; moving on doesn't run Signing Day twice.
        Recruiting.signingDay(c)
        val national = assertNotNull(SigningDay.show(c, national = true))
        assertEquals("Wednesday, February 3, 2027", national.dateLabel)
        assertTrue(national.events.none { it.kind == SigningKind.WAIT }, "nobody waits past National Signing Day")
        assertTrue(st.prospects.filter { !it.transfer && it.offers.isNotEmpty() }.all { it.signed }, "everyone with an offer signs")
        SeasonEngine.advanceOffseason(c)
        assertEquals(OffseasonStep.SPRING, c.offseasonStep)
        assertEquals(2, st.shows.size)
        assertTrue(c.news.any { it.startsWith("Early Signing Day:") })
    }

    @Test
    fun flipsHappenButAreRare() {
        var flips = 0
        var signings = 0
        for (seed in 1..3) {
            val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, listOf("texas", "lsu", "kansas")[seed - 1], Role.HC, Difficulty.NORMAL, seed * 7L)
            simSeason(c)
            val early = SigningDay.show(c, national = false)!!
            flips += early.flips
            assertTrue(early.events.count { it.kind == SigningKind.FLIP } <= early.flips)
            signings += Recruiting.state(c).prospects.count { it.signed && !it.transfer }
        }
        println("Signing day flips: $flips of $signings")
        assertTrue(flips >= 1, "signing day flips happen")
        assertTrue(flips * 10 < signings, "but most commits hold ($flips of $signings)")
    }

    @Test
    fun versionThirteenSaveLoadsWithNoShows() {
        val text = javaClass.classLoader!!.getResource("saves/v13-signingday.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertNull(SigningDay.show(c, national = false))
        assertTrue(Recruiting.state(c).shows.isEmpty())
        // The season keeps going and the early show runs when December comes.
        simSeason(c)
        assertNotNull(SigningDay.show(c, national = false))
        val again = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(SigningDay.show(c, false)!!.events.size, SigningDay.show(again, false)!!.events.size)
    }
}
