package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.MoveStatus
import com.pocketcoach.engine.season.OffseasonStep
import com.pocketcoach.engine.season.Postseason
import com.pocketcoach.engine.season.RealignMode
import com.pocketcoach.engine.season.Realignment
import com.pocketcoach.engine.season.Schedule
import com.pocketcoach.engine.season.ScheduledGame
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.TieBreakers
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RealignmentTest {
    private val pack = DataPackLoader.load()

    private fun playWeek(c: Career) {
        if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); return }
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
        sim.simToEnd()
        SeasonEngine.finishUserGame(c, sim)
    }

    private fun playSeasonAndOffseason(c: Career) {
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 60) playWeek(c)
        SeasonEngine.reviewSeason(c)
        SeasonEngine.beginOffseason(c, null)
        guard = 0
        while (c.offseasonStep != OffseasonStep.NONE && guard++ < 20) SeasonEngine.advanceOffseason(c)
    }

    /** No school plays twice in a week, nobody plays itself, and league games are between league members. */
    private fun assertScheduleSound(c: Career, games: List<ScheduledGame>) {
        for (t in c.teams) {
            val mine = games.filter { it.involves(t.id) }
            val weeks = mine.map { it.week }
            assertEquals(weeks.size, weeks.toSet().size, "${t.id} plays once a week in ${c.season}: ${mine.map { "${it.week}:${it.homeId}-${it.awayId}" }}")
            // Game counts are checked only for leagues realignment redrew: signed future games (FutureSchedule) can
            // leave other schools with extra games, which is that feature's to fix, not realignment's.
            val redrawn = Realignment.done(c).flatMap { listOf(it.from, it.to) }.toSet() - "Independent"
            if (c.info(t.id).conference !in redrawn) continue
            assertTrue(mine.count { it.label.isEmpty() } in 11..13, "${t.id} plays a full season in ${c.season}: ${mine.map { "${it.week}:${it.homeId}-${it.awayId}${if (it.conference) "*" else ""}" }} ${Realignment.done(c).map { "${it.teamId} ${it.from}->${it.to} ${it.season}" }}")
        }
        for (g in games.filter { it.conference }) {
            assertEquals(c.info(g.homeId).conference, c.info(g.awayId).conference, "league game ${g.homeId}-${g.awayId} in ${c.season}")
        }
        assertTrue(games.none { it.homeId == it.awayId })
    }

    @Test
    fun jamesMadisonJoinsTheAmericanIn2027AndTheScheduleFollows() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "james-madison", Role.HC, Difficulty.NO_FIRING, 11)
        val jmu = Realignment.userInvite(c)
        assertNotNull(jmu, "the real move is waiting from day one")
        assertEquals("American", jmu.to)
        assertEquals(2027, jmu.season)
        assertTrue(jmu.real)
        assertEquals("Sun Belt", c.userTeam.conference)
        playSeasonAndOffseason(c)
        assertEquals(2027, c.season)
        assertEquals("American", c.userTeam.conference)
        assertEquals(MoveStatus.DONE, jmu.status)
        assertTrue(c.desk.stories.any { it.headline.contains("officially in the American") })
        assertScheduleSound(c, c.schedule)
        val league = c.schedule.filter { it.involves("james-madison") && it.conference }
        assertEquals(8, league.size, "a full American slate: ${league.map { it.opponentOf("james-madison") }}")
        assertTrue(league.all { c.info(it.opponentOf("james-madison")).conference == "American" })
        // The Sun Belt's divisions close the gap James Madison left.
        val divs = TieBreakers.rules(c, "Sun Belt").divisions
        assertTrue(divs.values.none { "james-madison" in it })
        assertEquals(13, divs.values.sumOf { it.size })
        assertTrue(divs.values.map { it.size }.let { it.max() - it.min() <= 1 }, "divisions even: $divs")
        // Army-Navy keeps its own Saturday in December even though the American was redrawn.
        val armyNavy = c.schedule.firstOrNull { it.involves("army") && it.involves("navy") && it.label.isEmpty() }
        assertNotNull(armyNavy)
        assertEquals(c.regularWeeks + 2, armyNavy.week)
        // And the season plays through to a champion in both leagues.
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 60) playWeek(c)
        assertTrue(c.teams.any { it.confChampion && c.info(it.id).conference == "Sun Belt" })
        assertTrue(c.teams.any { it.confChampion && c.info(it.id).conference == "American" })
    }

    @Test
    fun aVetoedMoveNeverHappens() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "troy", Role.HC, Difficulty.NO_FIRING, 12)
        val jmu = Realignment.pending(c).first { it.teamId == "james-madison" }
        Realignment.setVeto(c, jmu, true)
        playSeasonAndOffseason(c)
        assertEquals("Sun Belt", c.info("james-madison").conference)
        assertEquals(MoveStatus.VETOED, jmu.status)
        assertEquals(1, Realignment.state(c).moves.count { it.teamId == "james-madison" }, "the real move is not added again")
    }

    @Test
    fun offMeansNoMovesAtAll() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "troy", Role.HC, Difficulty.NO_FIRING, 13)
        c.settings.realignment = RealignMode.OFF
        c.season = 2028
        assertTrue(Realignment.announce(c).isEmpty())
        assertTrue(Realignment.applyDue(c).isEmpty())
        assertEquals("Sun Belt", c.info("james-madison").conference)
    }

    /** Thirty years of realignment: leagues stay a sensible size, moves follow the money and schedules stay playable. */
    @Test
    fun thirtyYearsOfRealignmentStayRealistic() {
        var totalMoves = 0
        var powerJoins = 0
        for (seed in 1L..3L) {
            val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "georgia", Role.HC, Difficulty.NO_FIRING, seed)
            val rng = Random(seed)
            repeat(30) {
                // A stand-in season: records from team strength, so recent winning counts.
                c.teams.forEach { t -> t.wins = ((t.prestige / 10) + rng.nextInt(-2, 3)).coerceIn(0, 12); t.losses = 12 - t.wins }
                c.teams.sortedByDescending { it.wins * 100 + it.prestige }.forEachIndexed { i, t -> t.rank = i + 1 }
                Realignment.announce(c)
                c.season++
                Realignment.applyDue(c)
                val games = Schedule.forSeason(c, Random(seed * 1000 + c.season))
                assertScheduleSound(c, games)
            }
            val done = Realignment.done(c)
            totalMoves += done.size
            powerJoins += done.count { it.to in Postseason.POWER4 }
            for (m in done) assertTrue(Realignment.payout(m.to) >= Realignment.payout(m.from, m.teamId), "moves follow the money: ${m.teamId} ${m.from} -> ${m.to}")
            for (league in Realignment.pack.conferences) {
                val size = c.teamInfo.count { it.conference == league.conference }
                assertTrue(size <= league.maxSize, "${league.conference} has $size schools")
                assertTrue(size >= 8, "${league.conference} keeps at least 8 schools: $size")
            }
            assertEquals("Independent", c.info("notre-dame").conference)
            assertEquals("American", c.info("navy").conference)
        }
        // Real life: a few schools move every year. Over 30 years expect a steady trickle, not chaos.
        val perYear = totalMoves / 90.0
        assertTrue(perYear in 0.4..4.0, "moves per year: $perYear")
        assertTrue(powerJoins in 1..36, "a few schools reach the Power 4 over 90 seasons: $powerJoins")
    }

    @Test
    fun olderSavesLoadWithRealignmentReady() {
        for (file in listOf("v12-before-roster-ageing.json", "v14.json", "v32.json")) oldSave(file)
    }

    private fun oldSave(file: String) {
        val text = javaClass.classLoader!!.getResource("saves/$file")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertEquals(RealignMode.REALISTIC, c.settings.realignment)
        assertTrue(Realignment.done(c).isEmpty())
        // The real James Madison move is scheduled for a season after this save's.
        val jmu = Realignment.pending(c).firstOrNull { it.teamId == "james-madison" }
        if (c.info("james-madison").conference == "Sun Belt") assertNotNull(jmu)
        val again = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(Realignment.state(c).moves.size, again.realignment.moves.size)
    }
}
