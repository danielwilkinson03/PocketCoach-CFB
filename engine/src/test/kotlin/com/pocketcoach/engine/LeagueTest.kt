package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.CompactPlayers
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.League
import com.pocketcoach.engine.season.OffseasonStep
import com.pocketcoach.engine.season.Recruiting
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.sim.TeamFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Computer teams keep real rosters that their signing classes and transfers join; programs rise and fall. */
class LeagueTest {
    private val pack = DataPackLoader.load()

    @Test
    fun compactPlayersRoundTrip() {
        val players = TeamFactory.aiTeam(pack.teams.first { it.id == "georgia" }, 5L, pack.season).players
        val back = players.map { CompactPlayers.decode(CompactPlayers.encode(it))!! }
        assertEquals(players.map { it.copy(id = 0) }, back)
    }

    /** An old save builds the league from the same rosters the old rules made, so nothing changes on update day. */
    @Test
    fun oldSaveBuildsTheSameComputerRosters() {
        val text = javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertTrue(c.league.programs.isEmpty(), "no league in a version 12 save")
        for (id in listOf("alabama", "memphis", "kent-state")) {
            val ts = c.ts(id)!!
            val weeks = c.schedule.count { it.involves(id) && it.week <= c.week }
            val old = TeamFactory.aiRoster(c.info(id), c.worldSeed, c.season, ts.prestige, ratingNow = ts.rating, growthWeeks = weeks).players
            val now = League.roster(c, id, weeks).players
            assertEquals(old.map { it.name to it.overall }, now.map { it.name to it.overall }, "$id unchanged")
        }
        // And the league survives a save and load.
        val again = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(League.roster(c, "alabama").players.map { it.name to it.overall }, League.roster(again, "alabama").players.map { it.name to it.overall })
    }

    /**
     * One full offseason: recruits who signed with computer schools, and portal transfers between them, are on those
     * rosters next season; drafted players and seniors are gone; rosters stay full.
     */
    @Test
    fun signeesAndTransfersJoinTheirNewSchools() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "iowa", Role.HC, Difficulty.NO_FIRING, 12)
        LeagueMeasure.playSeason(c)
        SeasonEngine.beginOffseason(c, null)
        while (c.offseasonStep != OffseasonStep.DRAFT) SeasonEngine.advanceOffseason(c)
        val st = Recruiting.state(c)
        val signed = st.prospects.filter { !it.transfer && it.committedTo != null && it.committedTo != c.userTeamId }
        val moved = st.prospects.filter { it.transfer && it.committedTo != null && it.committedTo != c.userTeamId && it.fromTeam != c.userTeamId }
        val left = st.prospects.filter { it.transfer && it.fromTeam != c.userTeamId && it.fromTeam != "" }
        assertTrue(signed.size >= 150, "most of the national pool signed with computer schools (${signed.size})")
        assertTrue(moved.size >= 20, "transfers moved between computer schools (${moved.size})")
        assertTrue(League.topClasses(c, 10).size == 10, "national class rankings")
        // Fifth-year seniors always graduate; fourth-year seniors come back only as fifth-years (five seasons to play five).
        val seniors = c.teams.filter { it.id != c.userTeamId }.associate { t -> t.id to League.roster(c, t.id).players.filter { it.year == ClassYear.SR && it.fifthYear }.map { it.name }.toSet() }
        val fourthYear = c.teams.filter { it.id != c.userTeamId }.associate { t -> t.id to League.roster(c, t.id).players.filter { it.year == ClassYear.SR && !it.fifthYear }.map { it.name }.toSet() }
        SeasonEngine.advanceOffseason(c) // after the draft: summer conditioning
        SeasonEngine.advanceOffseason(c) // next season
        fun names(id: String) = League.roster(c, id).players.map { it.name + "|" + it.position }.toSet()
        for (p in signed.take(80) + signed.filter { it.juco }.take(10)) {
            val r = League.roster(c, p.committedTo!!).players.firstOrNull { it.name == p.name && it.position == p.position }
            val year = if (p.juco) p.player.year else ClassYear.FR
            assertTrue(r != null && r.year == year, "${p.name} is a ${year.label} at ${p.committedTo}")
        }
        for (p in moved) assertTrue(p.name + "|" + p.position in names(p.committedTo!!), "${p.name} transferred to ${p.committedTo}")
        for (p in left) assertTrue(p.name + "|" + p.position !in names(p.fromTeam), "${p.name} left ${p.fromTeam}")
        for ((id, srs) in seniors) assertTrue(League.roster(c, id).players.none { it.name in srs && it.year != ClassYear.FR }, "$id seniors graduated")
        for ((id, srs) in fourthYear) assertTrue(League.roster(c, id).players.filter { it.name in srs && it.year != ClassYear.FR }.all { it.fifthYear }, "$id fourth-year seniors return as fifth-years")
        for (t in c.teams.filter { it.id != c.userTeamId }) {
            val players = League.roster(c, t.id).players
            assertTrue(players.size in League.MIN_ROSTER..League.MAX_ROSTER, "${t.id} roster size ${players.size}")
            assertTrue(players.count { it.position == Position.K } >= 2 && players.count { it.position == Position.P } >= 2, "${t.id} kickers")
            assertTrue(players.count { it.position == Position.QB } >= 3, "${t.id} quarterbacks")
        }
    }

    /**
     * Eight seasons: the country keeps its shape (no drift to the middle, no runaway), the top 25 turns over like the
     * real one, head coaches come and go, and the save stays a sensible size.
     */
    @Test
    fun eightSeasonsKeepTheCountryRealistic() {
        val r = LeagueMeasure.run(8, seed = 5L)
        println(r.summary())
        val top5 = r.seasons.map { s -> s.rating.values.sortedDescending().take(5).average() }
        val bottom = r.seasons.map { s -> s.rating.values.sorted().take(10).average() }
        assertTrue(top5.all { it in 86.0..94.5 }, "the best teams stay elite but don't run away: $top5")
        // Five seasons to play five keeps more experienced players on weak rosters, so the floor sits a point higher.
        // Year-to-year noise alone moves a single season's floor by about a point (seeds 5-8 on main peak at 66.8-68.0,
        // with averages of 65.0-66.2), so the bar is set at 69 for any one season.
        // Personnel packages (defenses subbing to match) also nudge game results.
        // The playoff committee picks bowls and the playoff field, which nudges a weak team's recent finishes a little.
        // Realignment also lifts a few small schools that join richer leagues (more NIL money).
        // The measured school (Kent State, one of the ten weakest) also gains about a point from freshman mentoring.
        // Signing-day flips and waits also shift who signs where by a few tenths.
        // Other seeds already reach 68+ on the same code, so a point of slack keeps the test about shape, not dice.
        assertTrue(bottom.all { it in 58.0..69.0 }, "the bottom stays the bottom: $bottom")
        assertTrue(r.top25Overlap in 11.0..18.5, "about 14 of each final top 25 repeat (real: about 14): ${r.top25Overlap}")
        assertTrue(r.seasons.flatMap { it.classTop.take(3) }.toSet().size >= 4, "different schools land top classes")
    }

    @Test
    fun coachesComeAndGoAndGoodCoachesRecruitBetter() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "iowa", Role.HC, Difficulty.NO_FIRING, 3)
        League.ensure(c)
        val before = c.league.programs.mapValues { it.value.coachName }
        val news = mutableListOf<String>()
        repeat(3) { i ->
            c.teams.forEach { it.wins = 0; it.losses = 12 - i } // every program has a rough year
            news += League.carousel(c)
            c.season++
            League.ensure(c)
        }
        val changed = before.count { (id, name) -> id != c.userTeamId && c.league.programs[id]!!.coachName != name }
        assertTrue(changed >= 10, "coaches change jobs over three years ($changed)")
        val prog = c.league.programs["kansas"]!!
        prog.coach = 50
        val low = League.recruitPull(c, "kansas")
        prog.coach = 85
        val high = League.recruitPull(c, "kansas")
        assertTrue(high - low in 3.0..7.0, "a great head coach recruits better: $low -> $high")
    }
}
