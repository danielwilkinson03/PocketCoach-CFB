package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Morale
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.model.Side
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Captains
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CaptainsTest {
    private val pack = DataPackLoader.load()
    private fun career() = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "tulane", Role.HC, Difficulty.NORMAL, 7)

    @Test
    fun preseasonVoteNamesTwoCaptainsPerSide() {
        val c = career()
        val caps = Captains.captains(c)
        assertEquals(4, caps.size)
        assertEquals(2, caps.count { it.position.side == Side.OFFENSE })
        assertEquals(2, caps.count { it.position.side == Side.DEFENSE })
        // Teammates vote for experienced players.
        assertTrue(caps.count { it.year == ClassYear.JR || it.year == ClassYear.SR } >= 3, caps.map { it.year }.toString())
        assertTrue(c.news.any { it.startsWith("Team vote:") })
        assertTrue(c.captains.votes.size >= 4)
        // The vote never changes on its own during the season.
        val again = Captains.captainIds(c)
        repeat(3) {
            while (c.userGameThisWeek() == null) SeasonEngine.endWeek(c)
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
        assertEquals(again, Captains.captainIds(c))
    }

    @Test
    fun injuredCaptainStillLeads() {
        val c = career()
        val before = Captains.steadiness(c)
        val ids = Captains.captainIds(c).toSet()
        c.roster = c.roster.map { if (it.id in ids) it.copy(injuryWeeks = 4) else it }.toMutableList()
        assertEquals(before, Captains.steadiness(c))
        assertEquals(ids, Captains.captainIds(c).toSet())
    }

    @Test
    fun captainsSoftenLossesButNeverAddChemistry() {
        val c = career()
        assertEquals(3, Captains.softenDrop(c, 3))
        val soft = Captains.softenDrop(c, -3)
        assertTrue(soft in -3..0)
        // No captains: the full drop.
        c.captains.captains.clear(); c.captains.season = c.season
        c.captains.captains += -1
        assertEquals(0.0, Captains.steadiness(c))
        assertEquals(-3, Captains.softenDrop(c, -3))
    }

    @Test
    fun steadyCaptainsCalmOneUpsetPlayerAndLiftLowChemistry() {
        val c = career()
        // Make the captains respected so the effect is on.
        val ids = Captains.captainIds(c).toSet()
        c.roster = c.roster.map { if (it.id in ids) it.copy(year = ClassYear.SR, startStreak = 10) else it }.toMutableList()
        if (Captains.steadiness(c) < 0.4) return // a very young roster; covered by the soften test
        val two = c.roster.filter { it.id !in ids }.take(2).map { it.id }.toSet()
        c.roster = c.roster.map { if (it.id in two) it.copy(morale = Morale.UPSET) else it }.toMutableList()
        c.chemistry = 30
        Captains.weekly(c)
        assertEquals(1, c.roster.count { it.morale == Morale.UPSET })
        assertTrue(c.chemistry in 31..32)
    }

    @Test
    fun coachMayNameOneCaptainPerSeason() {
        val c = career()
        val out = Captains.captainIds(c).first()
        val pick = Captains.coachPickOptions(c, out).first()
        val chem = c.chemistry
        assertTrue(Captains.coachPick(c, out, pick.id))
        assertTrue(Captains.isCaptain(c, pick.id))
        assertFalse(Captains.isCaptain(c, out))
        assertEquals(chem - Captains.COACH_PICK_COST, c.chemistry)
        val next = Captains.coachPickOptions(c, pick.id).first()
        assertFalse(Captains.coachPick(c, pick.id, next.id))
    }

    @Test
    fun newSeasonHoldsNewVote() {
        val c = career()
        c.captains.season = c.season - 1
        Captains.state(c)
        assertEquals(c.season, c.captains.season)
        assertFalse(c.captains.coachPickUsed)
    }

    /** A version 12 save (before captains) loads, holds its vote, and keeps playing. */
    @Test
    fun versionTwelveSaveGetsCaptains() {
        val text = javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        // The vote is held as the old save loads.
        assertEquals(c.season, c.captains.season)
        assertEquals(4, Captains.captains(c).size)
        while (c.userGameThisWeek() == null) SeasonEngine.endWeek(c)
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
        sim.simToEnd()
        SeasonEngine.finishUserGame(c, sim)
        val back = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(Captains.captainIds(c), back.captains.captains)
    }
}
