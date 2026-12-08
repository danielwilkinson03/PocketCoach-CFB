package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.BoosterWish
import com.pocketcoach.engine.season.Boosters
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Goals
import com.pocketcoach.engine.season.JobLevel
import com.pocketcoach.engine.season.OffseasonStep
import com.pocketcoach.engine.season.Recruiting
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BoostersTest {
    private val pack = DataPackLoader.load()

    private fun career(team: String = "texas", role: Role = Role.HC, seed: Long = 11) =
        SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NORMAL, seed)

    private fun playWeek(c: Career) {
        if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); return }
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
        sim.simToEnd()
        SeasonEngine.finishUserGame(c, sim)
    }

    private fun playToReview(c: Career) {
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 60) playWeek(c)
    }

    @Test
    fun wishesFitTheJob() {
        for (team in listOf("texas", pack.teams.minByOrNull { it.prestige }!!.id)) {
            val c = career(team)
            val level = Goals.level(c)
            val wishes = Recruiting.state(c).boosters.map { it.wish }
            wishes.forEach { assertTrue(it in Boosters.wishesFor(c, true), "$team ($level): $it") }
            if (level == JobLevel.BUILDING) assertTrue(wishes.none { it == BoosterWish.WIN_CONFERENCE || it == BoosterWish.FIVE_STAR })
            if (level == JobLevel.BLUE_BLOOD) assertTrue(wishes.none { it == BoosterWish.BOWL_GAME })
            Recruiting.state(c).boosters.filter { it.wish == BoosterWish.BEAT_RIVAL }.forEach { assertTrue(it.target.isNotEmpty()) }
        }
    }

    @Test
    fun metWishPaysAndMissedWishCosts() {
        val c = career()
        val st = Recruiting.state(c)
        val b = st.boosters.first()
        b.pitched = true
        b.wish = BoosterWish.NINE_WINS
        b.target = ""
        val pool = st.nilPoolK
        val gift = b.yearlyK
        val seat = c.hotSeat
        c.userSeason.wins = 9
        Boosters.check(c, Boosters.Moment.WEEK)
        assertEquals(true, b.wishResult)
        assertTrue(st.nilPoolK > pool, "bonus added")
        assertTrue(b.yearlyK > gift, "gives more")
        assertTrue(c.hotSeat < seat || seat == 0, "seat cools")

        val c2 = career(seed = 12)
        val st2 = Recruiting.state(c2)
        val b2 = st2.boosters.first()
        b2.pitched = true
        b2.wish = BoosterWish.NINE_WINS
        b2.mood = 30
        val seat2 = c2.hotSeat
        c2.userSeason.wins = 5
        Boosters.check(c2, Boosters.Moment.WEEK)
        assertEquals(null, b2.wishResult, "not decided mid-season")
        Boosters.check(c2, Boosters.Moment.SEASON_OVER)
        assertEquals(false, b2.wishResult)
        assertTrue(b2.walkedAway && !b2.pitched, "an angry booster pulls his money")
        assertTrue(c2.hotSeat > seat2, "seat warms")
        assertEquals(10, Recruiting.pitchHours(b2))
        Recruiting.state(c2).hoursLeft = 20
        Recruiting.pitchBooster(c2, b2)
        assertTrue(b2.pitched && !b2.walkedAway)
    }

    @Test
    fun boostersStayAcrossSeasonsWithNewWishes() {
        val c = career(seed = 21)
        val st = Recruiting.state(c)
        st.hoursLeft = 50
        st.boosters.filter { it.proId == 0 }.forEach { Recruiting.pitchBooster(c, it) }
        val names = st.boosters.filter { it.proId == 0 }.map { it.name }
        playToReview(c)
        SeasonEngine.reviewSeason(c)
        assertTrue(st.boosters.filter { it.wish != BoosterWish.BEAT_RIVAL && it.wish != BoosterWish.IN_STATE_QB && it.wish.name.let { n -> "CLASS" !in n && "STAR" !in n } }
            .all { it.wishResult != null }, "season wishes decided at the review")
        SeasonEngine.beginOffseason(c, null)
        var guard = 0
        while (c.offseasonStep != OffseasonStep.NONE && guard++ < 20) SeasonEngine.advanceOffseason(c)
        val next = Recruiting.state(c)
        assertEquals(c.season, next.season)
        val kept = next.boosters.filter { it.name in names }
        assertEquals(names.size, kept.size, "same boosters next year")
        assertTrue(kept.all { it.wishResult == null }, "fresh wishes")
        assertTrue(kept.filter { !it.walkedAway }.all { it.pitched && it.yearsGiving >= 1 })
        assertEquals(next.boosters.size, next.boosters.map { it.name }.toSet().size, "no duplicate boosters")
    }

    @Test
    fun versionTwelveSaveLoadsWithNeutralBoosters() {
        val text = javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText()
        assertTrue(text.contains("\"saveVersion\":12"))
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        val st = assertNotNull(c.recruiting)
        assertTrue(st.boosters.isNotEmpty())
        st.boosters.forEach { assertEquals(55, it.mood); assertEquals(null, it.wishResult); assertFalse(it.walkedAway) }
        // And it plays on.
        repeat(3) { playWeek(c) }
        val again = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(c.recruiting!!.boosters.map { it.mood }, again.recruiting!!.boosters.map { it.mood })
    }
}
