package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Atmosphere
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.GameDay
import com.pocketcoach.engine.season.News
import com.pocketcoach.engine.season.NewsCategory
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.KickoffSlot
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AtmosphereTest {
    private val pack = DataPackLoader.load()

    private fun career(team: String, role: Role = Role.HC) = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NO_FIRING, 11)

    private fun playWeek(c: Career) {
        if (c.userGameThisWeek() != null) {
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        } else SeasonEngine.endWeek(c)
    }

    @Test
    fun everySchoolHasOneHomecomingAndOneColorOutAtHome() {
        val c = career("penn-state")
        for (t in c.teams) {
            val home = c.schedule.filter { it.homeId == t.id && !it.neutral && it.week <= c.regularWeeks }
            if (home.isEmpty()) continue
            val hc = Atmosphere.homecomingWeek(c, t.id)
            assertNotNull(hc, t.id)
            assertTrue(home.any { it.week == hc }, "${t.id} homecoming week $hc is a home game")
            val co = Atmosphere.colorOutWeek(c, t.id)
            if (co != null) assertTrue(home.any { it.week == co && it.awayId != "fcs" }, "${t.id} color-out at home")
        }
    }

    @Test
    fun colorOutsFollowSchoolColors() {
        val c = career("penn-state")
        assertEquals("Whiteout", Atmosphere.colorOutName(c, "penn-state"))
        assertEquals("Blackout", Atmosphere.colorOutName(c, "georgia"))
        assertEquals("Orange-out", Atmosphere.colorOutName(c, "tennessee"))
        assertEquals("Gold-out", Atmosphere.colorOutName(c, "michigan"))
        assertEquals("Purple-out", Atmosphere.colorOutName(c, "lsu"))
    }

    @Test
    fun theShowPicksABigGameAndTheNewsAnnouncesIt() {
        val c = career("ohio-state")
        val g = Atmosphere.showGame(c)
        assertNotNull(g)
        assertEquals(1, g.week)
        assertTrue(c.desk.stories.any { it.category == NewsCategory.TOP && it.headline.startsWith("Saturday Countdown heads to") })
        // The preview show goes live from that campus.
        val show = News.previewShow(c)!!
        assertTrue(show.segments.any { it.kicker == "ON CAMPUS" })
    }

    @Test
    fun picksNeverMoveDuringTheSeason() {
        val c = career("kent-state")
        val homecoming = c.teams.associate { it.id to Atmosphere.homecomingWeek(c, it.id) }
        val colorOut = c.teams.associate { it.id to Atmosphere.colorOutWeek(c, it.id) }
        val week1 = Atmosphere.showGame(c)
        repeat(4) { playWeek(c) }
        assertEquals(homecoming, c.teams.associate { it.id to Atmosphere.homecomingWeek(c, it.id) })
        assertEquals(colorOut, c.teams.associate { it.id to Atmosphere.colorOutWeek(c, it.id) })
        assertEquals(week1?.homeId, Atmosphere.showGame(c, 1)?.homeId)
        assertEquals(5, c.week)
        assertNotNull(Atmosphere.showGame(c))
    }

    @Test
    fun bigGamesMakeTheCrowdLouder() {
        val c = career("georgia")
        val week = Atmosphere.colorOutWeek(c, "georgia")!!
        val g = c.schedule.first { it.week == week && it.homeId == "georgia" }
        val wx = GameDay.conditions(c, g)
        val loud = GameDay.crowd(c, g, wx, extraBonus = 0.0)
        assertTrue(loud.reasons.any { "blackout" in it })
        // Same game with the blackout moved elsewhere is quieter.
        c.atmosphere.colorOut["georgia"] = 99
        val calm = GameDay.crowd(c, g, wx, extraBonus = 0.0)
        assertTrue(loud.base > calm.base || loud.base >= 95, "blackout ${loud.base} vs normal ${calm.base}")
    }

    @Test
    fun showGameBetweenRankedTeamsIsFlexedToPrimeTime() {
        val c = career("ohio-state")
        val g = Atmosphere.showGame(c)!!
        val big = Atmosphere.forGame(c, g)
        val bothRanked = (c.ts(g.homeId)?.rank ?: 0) in 1..25 && (c.ts(g.awayId)?.rank ?: 0) in 1..25
        if (!g.neutral && (bothRanked || g.rivalry.isNotBlank())) {
            assertTrue(big.primeTime)
            assertEquals(KickoffSlot.NIGHT, GameDay.conditions(c, g).kickoff)
        }
    }

    @Test
    fun headCoachCanMoveTheColorOutOnce() {
        val c = career("tennessee")
        val home = c.schedule.filter { it.homeId == "tennessee" && !it.neutral && it.week <= c.regularWeeks && !it.played }
        val current = Atmosphere.colorOutWeek(c, "tennessee")
        val other = home.first { it.week != current }
        assertNull(Atmosphere.canMoveColorOut(c, other))
        Atmosphere.moveColorOut(c, other)
        assertEquals(other.week, Atmosphere.colorOutWeek(c, "tennessee"))
        val third = home.firstOrNull { it.week != other.week }
        if (third != null) assertNotNull(Atmosphere.canMoveColorOut(c, third))
        // A coordinator can't.
        val oc = career("tennessee", Role.OC)
        assertNotNull(Atmosphere.canMoveColorOut(oc, home.first { it.week != Atmosphere.colorOutWeek(oc, "tennessee") }))
    }

    @Test
    fun aBigHomeGameHelpsOfficialVisits() {
        val c = career("penn-state")
        while (c.userGameThisWeek()?.let { it.homeId == c.userTeamId && !it.neutral } != true) playWeek(c)
        val g = c.userGameThisWeek()!!
        c.atmosphere.colorOut[c.userTeamId] = g.week
        assertTrue(Atmosphere.visitLift(c) > 1.05)
        c.atmosphere.colorOut[c.userTeamId] = 99
        c.atmosphere.homecoming[c.userTeamId] = 99
        c.atmosphere.showSites[c.week] = "none"
        assertEquals(1.0, Atmosphere.visitLift(c), 0.0001)
    }

    @Test
    fun atmosphereSurvivesSaving() {
        val c = career("michigan")
        val co = Atmosphere.colorOutWeek(c, "michigan")
        val back = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(co, back.atmosphere.colorOut["michigan"])
        assertEquals(c.atmosphere.showSites, back.atmosphere.showSites)
    }

    /** Saves must survive app updates: a version 12 save (before big-game atmosphere) loads and keeps playing. */
    @Test
    fun versionTwelveSaveLoads() {
        val text = javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertTrue(c.atmosphere.colorOut.isEmpty())
        Atmosphere.announce(c)
        assertTrue(c.atmosphere.homecoming.isNotEmpty() || c.phase.name in setOf("REVIEW", "OFFSEASON"))
        while (c.userGameThisWeek() == null && SeasonEngine.endWeek(c)) Unit
        val g = c.userGameThisWeek() ?: return
        val wx = GameDay.conditions(c, g)
        GameDay.crowd(c, g, wx)
    }
}
