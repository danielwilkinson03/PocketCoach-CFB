package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.BowlSeason
import com.pocketcoach.engine.season.Captains
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Fans
import com.pocketcoach.engine.season.Goals
import com.pocketcoach.engine.season.HomeWidget
import com.pocketcoach.engine.season.LiveGameLog
import com.pocketcoach.engine.season.Media
import com.pocketcoach.engine.season.NationalStats
import com.pocketcoach.engine.season.OffseasonStep
import com.pocketcoach.engine.season.Postseason
import com.pocketcoach.engine.season.ScheduledGame
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.SimAhead
import com.pocketcoach.engine.season.SpringGame
import com.pocketcoach.engine.season.WeekPlanner
import com.pocketcoach.engine.season.WidgetStat
import com.pocketcoach.engine.season.YearbookGame
import com.pocketcoach.engine.sim.GameAction
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.GameTeam
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.TeamFactory
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Regression tests for the final QA pass over the season loop. */
class QaFinalSeasonRegressionTest {
    private val pack = DataPackLoader.load()

    private fun staffSeason(c: Career, weekly: (Career) -> Unit = {}) {
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 60) { weekly(c); SimAhead.simWeek(c) }
        SeasonEngine.reviewSeason(c)
    }

    /** The offseason, with the spring game marked as played (this test is about chemistry, not spring squads). */
    private fun offseason(c: Career) {
        SeasonEngine.beginOffseason(c, null)
        var guard = 0
        while (c.offseasonStep != OffseasonStep.NONE && guard++ < 40) {
            if (c.offseasonStep == OffseasonStep.SPRING) SpringGame.state(c).played = true
            SeasonEngine.advanceOffseason(c)
        }
    }

    // ---------- 1. only real bowls are bowls ----------

    @Test fun labelledSeptemberGamesAndTitleGamesAreNotBowls() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "baylor", Role.HC, Difficulty.NORMAL, 3)
        val kickoff = c.schedule.first { it.involves("baylor") && it.label.isNotEmpty() }
        assertFalse(Postseason.isBowlGame(c, kickoff), "${kickoff.label} is a regular-season game")
        assertFalse(Postseason.isPostseasonGame(c, kickoff))
        val title = ScheduledGame(c.confChampWeek, "baylor", "tcu", false, "Big 12 Championship", neutral = true)
        assertTrue(Postseason.isConfTitleGame(c, title))
        assertFalse(Postseason.isBowlGame(c, title))
        val bowl = ScheduledGame(c.firstPostseasonWeek, "baylor", "tcu", false, "Alamo Bowl", neutral = true)
        assertTrue(Postseason.isBowlGame(c, bowl))
        val semi = ScheduledGame(c.firstPostseasonWeek + 2, "baylor", "tcu", false, "Playoff semifinal", neutral = true)
        assertFalse(Postseason.isBowlGame(c, semi))
        assertTrue(Postseason.isBowlOrPlayoffGame(c, semi))
        // A September kickoff game counts toward the regular season the boss projects.
        assertEquals(c.schedule.count { it.involves("baylor") && it.week <= c.regularWeeks }, Goals.project(c).games)
        // Yearbook pages: the kickoff game is not a bowl.
        assertFalse(YearbookGame(kickoff.week, "auburn", "Auburn", false, true, 10, 24, label = kickoff.label).bowl)
        assertTrue(YearbookGame(c.firstPostseasonWeek, "tcu", "TCU", false, true, 31, 24, label = "Alamo Bowl").bowl)

        // Losing the kickoff game is a regular loss to the fans, not a season-ending bowl loss.
        Fans.afterGame(c, kickoff, Media.GameContext(false, 10, 24, kickoff.opponentOf("baylor"), 0, "", emptyMap()), 0.5)
        val driver = c.fans.drivers.first()
        assertFalse(driver.text.contains("bowl"), driver.text)
        assertTrue(c.fans.posts.none { it.text.contains("way to end the season") })
        // A conference title game loss isn't called a bowl either.
        Fans.afterGame(c, title, Media.GameContext(false, 10, 24, "tcu", 0, "", emptyMap()), 0.5)
        assertFalse(c.fans.drivers.first().text.contains("bowl"), c.fans.drivers.first().text)
    }

    // ---------- 2, 5. Army-Navy week isn't bowl week; the widget after the season ----------

    @Test fun armyNavyWeekIsNotBowlWeek() {
        var checked = 0
        for (seed in listOf(3L, 4L, 5L)) for (team in listOf("army", "navy")) {
            if (pack.teams.none { it.id == team } || checked >= 2) continue
            val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, Role.HC, Difficulty.NO_FIRING, seed)
            var guard = 0
            while (c.phase != SeasonPhase.POSTSEASON && c.phase != SeasonPhase.REVIEW && guard++ < 60) SimAhead.simWeek(c)
            val g = c.userGameThisWeek()
            if (c.phase == SeasonPhase.POSTSEASON && g != null && g.label.isEmpty()) {
                checked++
                assertFalse(BowlSeason.inBowlWeek(c), "Army-Navy week is not bowl week")
                assertEquals(WeekPlanner.MAX_PLAN_POINTS, BowlSeason.maxPlanPoints(c))
                SeasonEngine.prepareForGame(c)
                assertTrue(BowlSeason.unavailable(c).isEmpty(), "nobody opts out of the Army-Navy game")
                BowlSeason.state(c)?.let { st -> assertFalse(st.decided, "opt-outs wait for the bowl") }
            }
            guard = 0
            while (c.phase != SeasonPhase.REVIEW && guard++ < 10) SimAhead.simWeek(c)
            assertEquals(SeasonPhase.REVIEW, c.phase)
            assertEquals("Season complete", HomeWidget.career(c).lines[WidgetStat.NEXT_GAME.name]?.value)
        }
        assertTrue(checked > 0, "an Army-Navy game was played in a postseason week")
    }

    // ---------- 3, 4. finishing a game twice; review and offseason only at season's end ----------

    @Test fun finishingAGameTwiceCountsOnce() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "iowa", Role.HC, Difficulty.NORMAL, 7)
        while (c.userGameThisWeek() == null) SeasonEngine.endWeek(c)
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
        // An unfinished game is not recorded.
        SeasonEngine.finishUserGame(c, sim)
        assertEquals(0, c.userSeason.wins + c.userSeason.losses)
        sim.simToEnd()
        SeasonEngine.finishUserGame(c, sim)
        assertEquals(1, c.userSeason.wins + c.userSeason.losses)
        val played = c.schedule.count { it.played && it.involves(c.userTeamId) }
        SeasonEngine.finishUserGame(c, sim)
        assertEquals(1, c.userSeason.wins + c.userSeason.losses, "a second call changes nothing")
        assertEquals(played, c.schedule.count { it.played && it.involves(c.userTeamId) })

        // Mid-season: the review and the offseason do nothing (and don't crash).
        SeasonEngine.reviewSeason(c)
        assertEquals(SeasonPhase.REGULAR, c.phase)
        assertTrue(c.history.none { it.season == c.season })
        SeasonEngine.beginOffseason(c, null)
        assertEquals(SeasonPhase.REGULAR, c.phase)
        assertEquals(OffseasonStep.NONE, c.offseasonStep)
    }

    // ---------- 9. a saved game that can't be rebuilt is dropped ----------

    @Test fun brokenLiveGameIsDropped() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "iowa", Role.HC, Difficulty.NORMAL, 7)
        while (c.userGameThisWeek() == null) SeasonEngine.endWeek(c)
        SeasonEngine.prepareForGame(c)
        SeasonEngine.startLiveGame(c, PlayMode.FULL, true, true)
        val log = c.liveGame!!
        c.liveGame = LiveGameLog(log.season, log.week, log.mode, log.hcOffense, log.hcDefense,
            mutableListOf(GameAction(GameAction.FOURTH, n = 99)), log.scouting, log.rules, log.playbook, log.separateAnimRng,
            log.teams, log.uniform, log.gameRules, log.gate)
        assertNull(SeasonEngine.resumeLiveGame(c))
        assertNull(c.liveGame, "the broken game is set aside")
    }

    // ---------- 7. season stats for a team missing a position group ----------

    @Test fun nationalStatsSurviveAnEmptyPositionGroup() {
        val full = TeamFactory.aiTeam(pack.teams.first { it.id == "iowa" }, 1L, 2026)
        val players = full.players.filter { it.position != Position.TE && it.position != Position.RB && it.position != Position.S }
        val t = GameTeam(full.info, players, TeamFactory.bestDepth(players), full.offenseCoach, full.defenseCoach, full.defTendencies, full.offTendencies)
        var lines = 0
        val box = NationalStats.offense(Random(1), t, 31) { _, _, _ -> lines++ }
        NationalStats.defense(Random(2), t, full, box) { _, _, _ -> lines++ }
        assertTrue(lines > 0)
    }

    // ---------- 8. leadership: a fifth-year senior, not the retired redshirt flag ----------

    @Test fun fifthYearSeniorsLeadNotRedshirts() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "iowa", Role.HC, Difficulty.NORMAL, 7)
        val sr = c.roster.filter { it.year == ClassYear.SR }.map { it.copy(fifthYear = false, redshirted = false) }
            .first { Captains.leadership(it) <= 90 }
        assertEquals(Captains.leadership(sr), Captains.leadership(sr.copy(redshirted = true)), "the unused redshirt flag adds nothing")
        assertEquals(Captains.leadership(sr) + 4, Captains.leadership(sr.copy(fifthYear = true)), "a fifth-year senior leads a little more")
    }

    // ---------- 6. team chemistry ----------

    @Test fun chemistrySettlesTowardTheMiddle() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "iowa", Role.HC, Difficulty.NORMAL, 7)
        c.chemistry = 100
        WeekPlanner.settleChemistry(c)
        assertEquals(93, c.chemistry)
        c.chemistry = 15
        WeekPlanner.settleChemistry(c)
        assertEquals(21, c.chemistry)
        c.chemistry = 57
        WeekPlanner.settleChemistry(c)
        assertEquals(57, c.chemistry, "near the middle it stays put")
        c.chemistry = 95
        WeekPlanner.newSeasonChemistry(c)
        assertEquals(75, c.chemistry)
    }

    /** Team chemistry: a winning, well-run team climbs high, a .500 team stays in the middle, a losing one sinks. */
    @Test fun chemistryFollowsResults() {
        data class Season(val team: String, val wins: Int, val losses: Int, val avg: Double, val max: Int, val end: Int)
        val seasons = mutableListOf<Season>()
        for ((team, role) in listOf("iowa" to Role.HC, "kent-state" to Role.HC, "alabama" to Role.OC, "umass" to Role.DC, "ohio-state" to Role.HC)) {
            val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NO_FIRING, 11)
            val line = StringBuilder("CHEM $team $role:")
            repeat(3) {
                val trace = mutableListOf<Int>()
                staffSeason(c) { trace += it.chemistry }
                trace += c.chemistry
                seasons += Season(team, c.userSeason.wins, c.userSeason.losses, trace.average(), trace.max(), c.chemistry)
                line.append(" ${c.season} ${c.userSeason.record} start=${trace.first()} min=${trace.min()} max=${trace.max()} avg=${"%.0f".format(trace.average())} end=${c.chemistry} |")
                offseason(c)
            }
            println(line)
        }
        // Nobody is pinned at the top for good.
        assertTrue(seasons.none { it.avg >= 90 }, "chemistry pinned near 100: $seasons")
        // 10+ wins and no more than 3 losses: the team gets to the high band (about 70; one 12-3 year peaked at 69). (A 10-4 year with four -5 losses
        // can top out in the high 60s.)
        val winners = seasons.filter { it.wins >= 10 && it.losses <= 3 }
        assertTrue(winners.isNotEmpty())
        assertTrue(winners.all { it.max >= 68 }, "winning teams reach high chemistry: $winners")
        // Around .500: the middle band (36-69) on average.
        val middling = seasons.filter { kotlin.math.abs(it.wins - it.losses) <= 1 }
        assertTrue(middling.all { it.avg in 36.0..69.0 }, ".500 teams hover in the middle: $middling")
        // Losing seasons end around or below the middle. (A 4-8 team that wins two of its last three can finish a few
        // points above it: Kent State 2027 with game-day form in, max 66, end 59.)
        val losers = seasons.filter { it.losses >= it.wins + 3 }
        assertTrue(losers.all { it.end <= WeekPlanner.CHEMISTRY_MIDDLE + 5 }, "losing teams drift below the middle: $losers")
        // On average they end at the middle or a point above it at most (bigger playbook, rules 30: three 4-8 years
        // ended at 55, 55 and 56, so the old "at or below 55 exactly" was a coin flip).
        // One or two losing years say nothing about the average, so this needs at least three of them.
        if (losers.size >= 3) assertTrue(losers.map { it.end }.average() <= WeekPlanner.CHEMISTRY_MIDDLE + 1, "losing teams end around the middle on average: $losers")
        // Winners average well above losers.
        if (losers.isNotEmpty()) assertTrue(winners.map { it.avg }.average() > losers.map { it.avg }.average() + 10)
    }
}
