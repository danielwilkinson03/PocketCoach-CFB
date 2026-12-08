package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Fans
import com.pocketcoach.engine.season.FanVoice
import com.pocketcoach.engine.season.Media
import com.pocketcoach.engine.season.OffseasonStep
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FansTest {
    private val pack = DataPackLoader.load()

    private fun playWeek(c: Career) {
        if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); return }
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false))
        sim.simToEnd()
        SeasonEngine.finishUserGame(c, sim)
    }

    @Test
    fun aSeasonFillsTheFeedAndMovesTheMood() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "ohio-state", Role.HC, Difficulty.NORMAL, 11)
        assertTrue(c.fans.posts.isNotEmpty(), "preseason post")
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 40) {
            playWeek(c)
            c.media.press?.let { p -> p.questions.indices.forEach { Media.answer(c, it, 0) } }
        }
        SeasonEngine.reviewSeason(c)
        val f = c.fans
        assertTrue(f.posts.size >= 25, "posts: ${f.posts.size}")
        assertTrue(f.posts.size <= Fans.MAX_POSTS)
        assertTrue(f.trend.size >= c.regularWeeks, "trend: ${f.trend}")
        assertTrue(f.drivers.isNotEmpty())
        assertTrue(f.posts.any { it.voice == FanVoice.FAN })
        assertTrue(f.mood in 0..100)
        // No placeholder text slipped through.
        f.posts.forEach { assertTrue(!it.text.contains("null") && !it.text.contains("\$"), it.text) }
        println("Mood ${f.mood} (${Fans.moodLabel(f.mood)}), trend ${f.trend}")
        f.drivers.forEach { println("  ${it.weekLabel}: ${it.text} ${it.delta}") }
        f.posts.take(12).forEach { println("[${it.weekLabel}] ${it.author} ${it.handle} (${it.voice}): ${it.text} · ${it.likes}") }
    }

    @Test
    fun upsetsMoveFansMoreThanExpectedResults() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "alabama", Role.HC, Difficulty.NORMAL, 5)
        val game = c.gamesFor(c.userTeamId).first()
        fun after(won: Boolean, chance: Double): Int {
            val copy = SaveCodec.decode(SaveCodec.encode(c))
            copy.fans.mood = 55
            val ctx = Media.GameContext(won, if (won) 24 else 17, if (won) 17 else 24, game.opponentOf(copy.userTeamId), 0, "", emptyMap())
            Fans.afterGame(copy, game, ctx, chance)
            return copy.fans.mood - 55
        }
        val expectedWin = after(true, 0.9)
        val upsetWin = after(true, 0.2)
        val upsetLoss = after(false, 0.9)
        val expectedLoss = after(false, 0.2)
        assertTrue(upsetWin > expectedWin && expectedWin > 0, "$upsetWin vs $expectedWin")
        assertTrue(upsetLoss < expectedLoss && expectedLoss < 0, "$upsetLoss vs $expectedLoss")
    }

    @Test
    fun fanMoodOnlyNudgesTheHotSeat() {
        assertEquals(2, Fans.weeklyHotSeat(10))
        assertEquals(1, Fans.weeklyHotSeat(30))
        assertEquals(0, Fans.weeklyHotSeat(55))
        assertEquals(-1, Fans.weeklyHotSeat(90))
    }

    @Test
    fun anOldVersion15SaveLoadsWithNeutralFansAndKeepsPlaying() {
        val text = javaClass.classLoader!!.getResource("saves/v15.json")!!.readText()
        assertTrue(text.contains("\"saveVersion\":15"))
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertEquals(Fans.NEUTRAL, c.fans.mood)
        assertTrue(c.fans.posts.isEmpty())
        repeat(3) { playWeek(c) }
        assertTrue(c.fans.posts.isNotEmpty())
        assertEquals(c.userTeamId, c.fans.teamId)
    }

    @Test
    fun aNewJobBringsANewFanBase() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "tulane", Role.HC, Difficulty.NORMAL, 3)
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 40) playWeek(c)
        SeasonEngine.reviewSeason(c)
        val offer = c.offers.firstOrNull { it.teamId != "tulane" } ?: return
        offer.status = com.pocketcoach.engine.season.OfferStatus.OFFERED // as if the interview went well
        SeasonEngine.beginOffseason(c, offer)
        assertEquals(offer.teamId, c.fans.teamId)
        assertTrue(c.fans.posts.all { it.teamId == offer.teamId }, "old school's posts cleared")
        guard = 0
        while (c.offseasonStep != OffseasonStep.NONE && guard++ < 20) SeasonEngine.advanceOffseason(c)
        assertTrue(c.fans.posts.isNotEmpty())
    }
}
