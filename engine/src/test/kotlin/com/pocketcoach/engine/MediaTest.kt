package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Media
import com.pocketcoach.engine.season.Pledge
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.StatLine
import com.pocketcoach.engine.sim.TeamSide
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MediaTest {
    private val pack = DataPackLoader.load()

    private fun playWeek(c: Career) {
        if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); return }
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false))
        sim.simToEnd()
        SeasonEngine.finishUserGame(c, sim)
    }

    @Test
    fun mediaDaysOpenTheSeasonAndAnswersMoveTheGame() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, 7)
        val press = assertNotNull(c.media.press)
        assertTrue(press.title.contains("media days"))
        val heat = c.hotSeat
        Media.answer(c, 0, 0) // "We're playing for a championship"
        assertEquals(heat + 6, c.hotSeat)
        assertNull(c.media.press, "one-question presser is done after one answer")
        assertTrue(c.news.first().contains("championship"))
    }

    @Test
    fun everyGameEndsWithAShortPressConference() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "ohio-state", Role.HC, Difficulty.NORMAL, 11)
        Media.skipPress(c)
        var pressers = 0
        var guard = 0
        val kinds = mutableSetOf<String>()
        while (c.phase != SeasonPhase.REVIEW && guard++ < 40) {
            val hadGame = c.userGameThisWeek() != null
            playWeek(c)
            val p = c.media.press
            if (hadGame && c.phase != SeasonPhase.REVIEW) {
                assertNotNull(p, "presser after week ${c.week - 1}")
                assertTrue(p.questions.size in 1..2, "kept short")
                pressers++
                p.questions.forEach { kinds += it.text.take(20) }
                // Answer everything with the first choice.
                p.questions.indices.forEach { Media.answer(c, it, 0) }
                assertNull(c.media.press)
            }
        }
        assertTrue(pressers >= 10, "pressers: $pressers")
        assertTrue(kinds.size >= 3, "variety: $kinds")
        println("Storylines: " + c.media.storylines.joinToString { "${it.headline} (${it.chapters.size})" })
    }

    @Test
    fun storylinesHappenOverASeason() {
        var total = 0
        for (seed in 1L..3L) {
            val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "georgia", Role.HC, Difficulty.NORMAL, seed)
            var guard = 0
            while (c.phase != SeasonPhase.REVIEW && guard++ < 40) {
                c.media.storylines.filter { it.active && it.choices.isNotEmpty() }.forEach { Media.choose(c, it.id, 0) }
                playWeek(c)
            }
            total += c.media.storylines.size
            c.media.storylines.forEach { s -> assertTrue(s.chapters.isNotEmpty()) }
        }
        assertTrue(total >= 3, "storylines in 3 seasons: $total")
    }

    @Test
    fun brokenGuaranteeHeatsTheSeat() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "kent-state", Role.HC, Difficulty.NORMAL, 3)
        c.hotSeat = 40
        c.media.pledge = Pledge("We will win.", winHotSeat = -4, loseHotSeat = 8, loseReputation = -3)
        val rep = c.reputation
        Media.afterGame(c, Media.GameContext(false, 10, 31, "georgia", 1, "", emptyMap<Int, StatLine>()))
        assertEquals(48, c.hotSeat)
        assertEquals(rep - 3, c.reputation)
        assertNull(c.media.pledge)
    }

    @Test
    fun trashTalkFiresUpTheOpponent() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "michigan", Role.HC, Difficulty.NORMAL, 5)
        while (c.userGameThisWeek() == null) SeasonEngine.endWeek(c)
        c.chemistry = 50
        val before = SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false)
        val oppSide = if (before.userSide == TeamSide.HOME) TeamSide.AWAY else TeamSide.HOME
        val chemBefore = (if (oppSide == TeamSide.HOME) before.home else before.away).chemistry
        c.media.firedUpGame = c.season * 100 + c.week
        val after = SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false)
        val chemAfter = (if (oppSide == TeamSide.HOME) after.home else after.away).chemistry
        assertEquals(minOf(1, chemBefore + 1), chemAfter)
    }

    /** Saves must survive app updates: this file was written by save version 3 (before press conferences) and must always load. */
    @Test
    fun oldVersionThreeSaveStillLoads() {
        val text = javaClass.classLoader!!.getResource("saves/v3.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertEquals("tulane", c.userTeamId)
        assertNull(c.media.press)
        val week = c.week
        playWeek(c)
        assertEquals(week + 1, c.week)
        assertTrue(SaveCodec.encode(c).contains("\"media\""))
    }
}
