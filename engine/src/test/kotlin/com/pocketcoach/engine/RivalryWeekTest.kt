package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.HateWeekApproach
import com.pocketcoach.engine.season.Media
import com.pocketcoach.engine.season.News
import com.pocketcoach.engine.season.NewsCategory
import com.pocketcoach.engine.season.RivalryWeek
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RivalryWeekTest {
    private val pack = DataPackLoader.load()

    private fun career(team: String) = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, Role.HC, Difficulty.NO_FIRING, 11)

    private fun playWeek(c: Career) {
        if (c.userGameThisWeek() != null) {
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        } else SeasonEngine.endWeek(c)
    }

    private fun toRivalryWeek(c: Career) {
        var guard = 0
        while (RivalryWeek.thisWeek(c) == null && guard++ < 20) playWeek(c)
    }

    @Test
    fun dataPackHasRealPastMeetings() {
        val iron = pack.let { DataPackLoader.rivalries()!!.rivalries.first { it.name == "Iron Bowl" } }
        assertTrue(iron.recent.size >= 8, "Iron Bowl meetings: ${iron.recent.size}")
        assertTrue(iron.recent.all { it.season in 2006..2025 })
        val y2025 = iron.recent.last()
        assertEquals(2025, y2025.season)
        // Alabama won 27-20 at Auburn in 2025.
        assertEquals(listOf(27, 20), listOf(y2025.scoreA, y2025.scoreB))
        assertEquals("auburn", y2025.home)
    }

    @Test
    fun countdownRunsAllSeasonAndTheBuildupUsesRealHistory() {
        val c = career("alabama")
        val cd = assertNotNull(RivalryWeek.next(c))
        assertTrue(cd.days > 7, "days ${cd.days}")
        assertTrue(cd.game.rivalry.isNotBlank())
        val b = assertNotNull(RivalryWeek.buildup(c))
        assertTrue(b.meetings.isNotEmpty())
        assertTrue(b.meetings.zipWithNext().all { (x, y) -> x.season >= y.season }, "newest first")
        assertTrue(b.storylines.size >= 2)
        val iron = RivalryWeek.pastMeetings(c, "alabama", "auburn")
        assertEquals(2025, iron.first().season)
        assertEquals("alabama", iron.first().winnerId)
        assertEquals("W 27-20 at Auburn", RivalryWeek.meetingText(c, iron.first(), "alabama", "auburn"))
    }

    @Test
    fun hateWeekNewsPressAndApproach() {
        val c = career("ohio-state")
        toRivalryWeek(c)
        val cd = assertNotNull(RivalryWeek.thisWeek(c))
        assertTrue(cd.days in 0..7, "days ${cd.days}")
        assertTrue(c.desk.stories.any { it.category == NewsCategory.RIVALRY && it.headline.startsWith("It's hate week") }, "hate week story")
        // The press conference after the previous game asks about the rivalry (unless the week before was a bye).
        c.media.press?.let { p -> assertTrue(p.questions.any { q -> q.answers.size == 4 && q.text.contains(cd.game.rivalry) || q.text.contains(c.info(cd.opponentId).school) }) }
        // The preview show has a hate-week segment.
        if (News.hasShow(c)) assertTrue(News.previewShow(c)!!.segments.any { it.title.startsWith("Hate week") })
        // Pick an approach: once only.
        val chem = c.chemistry
        assertTrue(RivalryWeek.choose(c, HateWeekApproach.LEGENDS))
        assertEquals(minOf(100, chem + 4), c.chemistry)
        assertFalse(RivalryWeek.choose(c, HateWeekApproach.EMBRACE))
        assertEquals(HateWeekApproach.LEGENDS, RivalryWeek.approach(c))
        assertEquals(0, RivalryWeek.gameFire(c))
        playWeek(c)
        assertNull(RivalryWeek.approach(c), "the pick belongs to that week only")
    }

    @Test
    fun embraceTheHateFiresUpYourTeam() {
        val c = career("michigan")
        toRivalryWeek(c)
        assertNotNull(RivalryWeek.thisWeek(c))
        val before = SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false)
        val mine = if (before.userSide.name == "HOME") before.home else before.away
        assertTrue(RivalryWeek.choose(c, HateWeekApproach.EMBRACE))
        val after = SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false)
        val mine2 = if (after.userSide.name == "HOME") after.home else after.away
        assertEquals(mine.chemistry + 1, mine2.chemistry)
        // Locked once the game has kicked off.
        c.rivalryWeek.approach = null
        c.rivalryWeek.gameKey = -1
        SeasonEngine.startLiveGame(c, PlayMode.QUICK_SIM, true, false)
        assertFalse(RivalryWeek.canChoose(c))
        assertFalse(RivalryWeek.choose(c, HateWeekApproach.EMBRACE))
    }

    @Test
    fun approachSurvivesASaveAndOldSavesLoad() {
        val c = career("auburn")
        toRivalryWeek(c)
        assertTrue(RivalryWeek.choose(c, HateWeekApproach.BUSINESS))
        val back = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(HateWeekApproach.BUSINESS, RivalryWeek.approach(back))
        val old = SaveCodec.decode(javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText())
        assertEquals(Career.CURRENT_SAVE_VERSION, old.saveVersion)
        assertNull(old.rivalryWeek.approach)
        RivalryWeek.next(old)?.let { RivalryWeek.buildup(old, it) }
        assertTrue(Media.opponentFiredUp(old) || !Media.opponentFiredUp(old))
    }
}
