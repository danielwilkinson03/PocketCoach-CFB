package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Facilities
import com.pocketcoach.engine.season.FutureKind
import com.pocketcoach.engine.season.FutureSchedule
import com.pocketcoach.engine.season.Proposal
import com.pocketcoach.engine.season.Schedule
import com.pocketcoach.engine.season.ScheduledGame
import com.pocketcoach.engine.season.SeasonEngine
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FutureScheduleTest {
    private val pack = DataPackLoader.load()

    private fun career(team: String, role: Role = Role.HC) = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NO_FIRING, 11)

    /** Every school plays at most once a week and keeps the number of regular-season games it had without signed games. */
    private fun assertSane(c: Career, games: List<ScheduledGame>, base: List<ScheduledGame>) {
        val weeks = FutureSchedule.regularWeeks()
        for (t in c.teams.map { it.id }) {
            val mine = games.filter { it.involves(t) && it.week <= weeks }
            assertEquals(mine.size, mine.map { it.week }.toSet().size, "$t plays twice in a week")
            val before = base.count { it.involves(t) && it.week <= weeks }
            assertEquals(before, mine.size, "$t game count")
            assertTrue(mine.none { it.homeId == it.awayId }, "$t plays itself")
        }
    }

    @Test
    fun everySchoolHasNonConferenceSlots() {
        val c = career("mississippi-state")
        for (t in c.teams) assertTrue(FutureSchedule.slotCount(t.id) in 1..12, "${t.id} slots ${FutureSchedule.slotCount(t.id)}")
        assertTrue(FutureSchedule.neutralSites.isNotEmpty())
        assertTrue(FutureSchedule.fcsNames.size > 20)
    }

    @Test
    fun realSignedGamesAreLockedOnTheCalendar() {
        val c = career("ohio-state")
        val real = FutureSchedule.state(c).all().filter { it.kind == FutureKind.REAL }
        val packGames = DataPackLoader.future().games.count { it.season > 2026 }
        if (packGames == 0) return
        assertTrue(real.size > packGames / 2, "seeded ${real.size} of $packGames")
        real.groupBy { it.season }.forEach { (s, list) ->
            for (t in c.teams.map { it.id }) {
                val mine = list.filter { it.involves(t) }
                assertTrue(mine.size <= FutureSchedule.slotCount(t), "$t $s has ${mine.size} signed games")
                assertEquals(mine.size, mine.map { it.week }.toSet().size, "$t $s two games in a week")
            }
        }
        val g = real.first()
        assertNotNull(FutureSchedule.canCancel(c, g), "real games can't be cancelled")
        // They appear in that season's schedule.
        val season = real.minOf { it.season }
        c.season = season
        val built = Schedule.forSeason(c, Random(3))
        val wanted = real.filter { it.season == season }
        val placed = wanted.count { f -> built.any { it.week == f.week && it.homeId == f.homeId && it.awayId == f.awayId } }
        assertTrue(placed >= wanted.size * 9 / 10, "placed $placed of ${wanted.size}")
    }

    @Test
    fun headCoachSignsAHomeAndHomeAndItIsPlayed() {
        val c = career("mississippi-state")
        val season = c.season + 6
        val before = FutureSchedule.openSlots(c, c.userTeamId, season)
        val yes = FutureSchedule.candidates(c, FutureKind.HOME_AND_HOME, season).filter { it.second == null }
        assertTrue(yes.isNotEmpty())
        val opp = yes.first().first
        val p = Proposal(FutureKind.HOME_AND_HOME, opp, season)
        assertNull(FutureSchedule.check(c, p))
        FutureSchedule.book(c, p)
        assertEquals(before - 1, FutureSchedule.openSlots(c, c.userTeamId, season))
        assertNotNull(FutureSchedule.check(c, p), "can't sign the same game twice")
        val deal = c.future.games.filter { it.bookedBy == c.userTeamId }
        assertEquals(listOf(season, season + 1), deal.map { it.season })
        assertEquals(c.userTeamId, deal[0].homeId)
        assertEquals(opp, deal[1].homeId)

        val base = run {
            val fresh = career("mississippi-state")
            fresh.future.games.clear()
            fresh.season = season
            Schedule.forSeason(fresh, Random(5))
        }
        c.season = season
        val built = Schedule.forSeason(c, Random(5))
        assertTrue(built.any { it.homeId == c.userTeamId && it.awayId == opp && it.week == deal[0].week }, "signed game on the schedule")
        assertSane(c, built, base)
        val preview = FutureSchedule.weeks(c, c.userTeamId, season + 1)
        assertTrue(preview.any { it.opponentId == opp && !it.home })
    }

    @Test
    fun opponentsSayNoForRealisticReasons() {
        val small = career("kent-state")
        val s = small.season + 7
        assertNotNull(FutureSchedule.check(small, Proposal(FutureKind.HOME_AND_HOME, "ohio-state", s)), "Ohio State won't visit Kent State")
        assertNull(FutureSchedule.check(small, Proposal(FutureKind.ROAD_GUARANTEE, "ohio-state", s)), "but will pay them to visit")
        assertNotNull(FutureSchedule.check(small, Proposal(FutureKind.NEUTRAL, "ohio-state", s)))
        val big = career("ohio-state")
        assertNull(FutureSchedule.check(big, Proposal(FutureKind.BUY_GAME, "kent-state", s)))
        assertNotNull(FutureSchedule.check(big, Proposal(FutureKind.BUY_GAME, "michigan", s)), "conference opponent")
        assertNull(FutureSchedule.check(big, Proposal(FutureKind.BUY_GAME, "fcs", s, fcsName = FutureSchedule.fcsNames.first())))
        val coord = career("ohio-state", Role.OC)
        assertNotNull(FutureSchedule.check(coord, Proposal(FutureKind.BUY_GAME, "kent-state", s)), "coordinators can't sign")
        // Buy games cost the home school; the visitor gets paid.
        val buy = FutureSchedule.gamesFor(big, Proposal(FutureKind.BUY_GAME, "kent-state", s))[0]
        assertTrue(buy.guaranteeK in 500..2500, "guarantee ${buy.guaranteeK}")
        val road = FutureSchedule.gamesFor(small, Proposal(FutureKind.ROAD_GUARANTEE, "ohio-state", s))[0]
        assertTrue(FutureSchedule.moneyK(small, road) > 0)
    }

    @Test
    fun cancellingCostsABuyoutAndMoneyArrivesAtSeasonStart() {
        val c = career("texas")
        val s = c.season + 7
        val opp = FutureSchedule.candidates(c, FutureKind.BUY_GAME, s).first { it.second == null }.first
        FutureSchedule.book(c, Proposal(FutureKind.BUY_GAME, opp, s))
        val g = c.future.games.last()
        Facilities.state(c).fundK = 50_000
        assertNull(FutureSchedule.canCancel(c, g))
        val cost = FutureSchedule.buyoutK(c, g.dealId)
        FutureSchedule.cancel(c, g)
        assertEquals(50_000 - cost, Facilities.state(c).fundK)
        assertTrue(c.future.games.none { it.dealId == g.dealId })

        val s2 = c.season + 8
        val opp2 = FutureSchedule.candidates(c, FutureKind.BUY_GAME, s2).first { it.second == null }.first
        FutureSchedule.book(c, Proposal(FutureKind.BUY_GAME, opp2, s2))
        val signed = c.future.games.last()
        val money = FutureSchedule.moneyK(c, signed)
        val fund = Facilities.state(c).fundK
        c.season = s2 - 1
        assertNotNull(FutureSchedule.canCancel(c, signed), "next season's games are set")
        c.season = s2
        c.future.settledSeason = 0
        FutureSchedule.settle(c)
        assertEquals(fund + money, Facilities.state(c).fundK)
        FutureSchedule.settle(c)
        assertEquals(fund + money, Facilities.state(c).fundK, "paid once")
    }

    @Test
    fun signedGamesSurviveASaveAndAVersionTwelveSaveGetsRealGames() {
        val c = career("oregon")
        val s = c.season + 7
        val opp = FutureSchedule.candidates(c, FutureKind.HOME_AND_HOME, s).first { it.second == null }.first
        FutureSchedule.book(c, Proposal(FutureKind.HOME_AND_HOME, opp, s, hostFirst = false))
        val back = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(c.future.games.size, back.future.games.size)
        assertEquals(opp, back.future.games.last { it.season == s }.homeId)

        val old = SaveCodec.decode(javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText())
        assertEquals(Career.CURRENT_SAVE_VERSION, old.saveVersion)
        val st = FutureSchedule.state(old)
        assertTrue(st.all().all { it.season > old.season })
        if (DataPackLoader.future().games.any { it.season > old.season }) assertTrue(st.all().isNotEmpty())
        // Real games aren't written into the save; they come back the same way when it's opened.
        val again = SaveCodec.decode(SaveCodec.encode(old))
        assertEquals(st.all().size, FutureSchedule.state(again).all().size)
    }

    /**
     * Every school keeps its 2026 number of regular-season games (12, or 13 for a trip to Hawaii) in every later season,
     * with no game after the last regular week except Army-Navy. (A James Madison career once gave Notre Dame and
     * San Jose State 14 games in 2027.)
     */
    @Test
    fun everySchoolKeepsItsRegularSeasonGameCountInLaterSeasons() {
        val weeks = FutureSchedule.regularWeeks()
        for (team in listOf("james-madison", "notre-dame")) {
            val c = career(team)
            val base = Schedule.forSeason(c, Random(1), c.season, preview = true)
            for (season in c.season + 1..c.season + 10) {
                val games = Schedule.forSeason(c, Random(season.toLong()), season, preview = true)
                for (t in c.teams.map { it.id }) {
                    // A 13th game only in a season with a trip to Hawaii (San Jose State's 2026 trip isn't every year).
                    val before = minOf(base.count { it.involves(t) && it.week <= weeks }, Schedule.allowance(c, games, t))
                    val mine = games.filter { it.involves(t) }
                    val regular = mine.filter { it.week <= weeks }
                    assertEquals(before, regular.size, "$t regular-season games in $season ($team career): ${regular.sortedBy { it.week }.map { "${it.week}:${it.opponentOf(t)}" }}")
                    assertEquals(regular.size, regular.map { it.week }.toSet().size, "$t plays twice in a week in $season")
                    assertTrue(mine.count { it.week > weeks } == base.count { it.involves(t) && it.week > weeks },
                        "$t games after the regular season in $season: ${mine.filter { it.week > weeks }.map { "${it.week}:${it.opponentOf(t)}" }}")
                }
            }
        }
    }
}
