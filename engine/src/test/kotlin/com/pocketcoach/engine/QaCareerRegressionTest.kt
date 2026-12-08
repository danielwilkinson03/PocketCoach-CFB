package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.data.Names
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.Award
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Honors
import com.pocketcoach.engine.season.Intensity
import com.pocketcoach.engine.season.Jobs
import com.pocketcoach.engine.season.League
import com.pocketcoach.engine.season.OffseasonStep
import com.pocketcoach.engine.season.ProPlayer
import com.pocketcoach.engine.season.Pros
import com.pocketcoach.engine.season.RecruitAction
import com.pocketcoach.engine.season.Recruiting
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.Staff
import com.pocketcoach.engine.season.WeekPlanner
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.save.SaveCodec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Regression tests for career bugs found in a long-career QA pass (rosters, NIL, weeks, postseason, staff, jobs, pros). */
class QaCareerRegressionTest {
    private val pack = DataPackLoader.load()

    private fun playWeek(c: Career) {
        if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); return }
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
        sim.simToEnd()
        SeasonEngine.finishUserGame(c, sim)
    }

    private fun playSeason(c: Career) {
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 60) playWeek(c)
        SeasonEngine.reviewSeason(c)
    }

    // ---------- 1. computer rosters age ----------

    @Test
    fun computerRostersAgeClassByClassForTwelveSeasons() {
        for (id in listOf("alabama", "kent-state", "iowa")) {
            val info = pack.teams.first { it.id == id }
            var prev: Map<String, com.pocketcoach.engine.model.Player>? = null
            val baseOff = TeamFactory.aiTeam(info, 3L, pack.season).offenseRating
            for (yr in 0..12) {
                val gt = TeamFactory.aiTeam(info, 3L, pack.season + yr)
                val players = gt.players
                assertTrue(players.size in 75..105, "$id ${pack.season + yr}: full roster (${players.size})")
                val classes = players.groupingBy { it.year }.eachCount()
                ClassYear.entries.forEach { y -> assertTrue((classes[y] ?: 0) >= 9, "$id ${pack.season + yr}: a real $y class ($classes)") }
                assertTrue(players.count { it.position == Position.K } >= 2 && players.count { it.position == Position.P } >= 2, "two kickers and two punters")
                assertTrue(kotlin.math.abs(gt.offenseRating - baseOff) <= 3, "$id strength tracks its rating (${gt.offenseRating} vs $baseOff)")
                assertTrue(players.none { it.firstName == it.lastName }, "no 'Carter Carter'")
                val byKey = players.associateBy { it.name + "|" + it.position }
                prev?.let { pv ->
                    val back = byKey.filterKeys { it in pv }
                    assertTrue(back.size >= players.size / 2, "$id ${pack.season + yr}: most of last year's players are back (${back.size})")
                    for ((k, p) in back) {
                        val was = pv[k]!!
                        if (was.year == ClassYear.SR) {
                            assertTrue(!was.fifthYear && p.year == ClassYear.SR && p.fifthYear, "$k: only a fourth-year senior comes back, for his fifth season")
                        } else assertEquals(was.year.ordinal + 1, p.year.ordinal, "$k moves up a class")
                        // A walk-on-level freshman (low 30s) can jump a little more: his growth plus the yearly shift
                        // that keeps the side at the school's strength, on ratings that were floored at 15.
                        assertTrue(p.overall - was.overall in -5..(if (was.overall < 40) 17 else 15), "$k develops plausibly (${was.overall} -> ${p.overall})")
                    }
                }
                prev = byKey
            }
        }
    }

    @Test
    fun aRealRosterIsTheSameInItsFirstSeasonAndListedDbsKeepTheirPosition() {
        val info = pack.teams.first { it.id == "utah" }
        val a = TeamFactory.aiTeam(info, 9L, pack.season).players.map { it.name + it.position }
        val b = TeamFactory.aiTeam(info, 9L, pack.season + 1).players.filter { it.year != ClassYear.FR }.map { it.name + it.position }
        assertTrue(b.all { it in a }, "every returning player keeps his name and position")
        // The data pack lists each player once.
        for ((team, list) in DataPackLoader.rosters()) {
            assertEquals(list.size, list.map { Triple(it.f, it.l, it.pos) }.toSet().size, "$team duplicates")
        }
        val rng = kotlin.random.Random(1)
        repeat(2000) { val f = Names.first[rng.nextInt(Names.first.size)]; assertTrue(Names.lastFor(f, rng) != f) }
    }

    /**
     * Ten seasons as head coach: the draft stays full, drafted and early-entry players leave their schools, your
     * juniors don't all declare, Heisman winners aren't all freshmen, NIL stays in the black, two kickers.
     */
    @Test
    fun tenSeasonCareerKeepsTheNationRealistic() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "iowa", Role.HC, Difficulty.NO_FIRING, 5)
        var userDeclared = 0
        var userJuniors = 0
        repeat(10) { si ->
            assertTrue(Recruiting.nilLeftK(c) >= 0, "season ${c.season} starts with NIL money left (${Recruiting.nilLeftK(c)})")
            assertTrue(c.roster.count { it.position == Position.K } >= 2 && c.roster.count { it.position == Position.P } >= 2, "two kickers and punters on your roster")
            if (si >= 4) {
                for (id in listOf("georgia", "kent-state")) {
                    val t = League.roster(c, id).players
                    assertTrue(t.size >= 75 && t.count { it.year == ClassYear.SR } >= 4, "$id still has a full roster with seniors in ${c.season}: ${t.size}, ${t.groupingBy { it.year }.eachCount()}")
                }
            }
            playSeason(c)
            assertTrue(c.schedule.filter { it.date.length >= 4 && it.week >= c.firstPostseasonWeek && it.label.isNotEmpty() }.all { it.date.take(4).toInt() in c.season..c.season + 1 },
                "bowl dates move with the season")
            SeasonEngine.beginOffseason(c, null)
            userJuniors += c.roster.count { it.year == ClassYear.JR }
            while (c.offseasonStep != OffseasonStep.DRAFT) SeasonEngine.advanceOffseason(c)
            userDeclared += c.pros.board.count { it.school == c.userTeamId && it.year == ClassYear.JR && it.declared == true }
            val gone = c.pros.board.filter { it.school != c.userTeamId && it.declared == true }.map { it.school to (it.first + " " + it.last + "|" + it.position) }.toSet()
            // A declared player is at least this class; a younger player with the same generated name is someone else.
            val goneYear = c.pros.board.filter { it.school != c.userTeamId && it.declared == true }.associate { (it.school to (it.first + " " + it.last + "|" + it.position)) to it.year }
            val draft = c.pros.drafts.last()
            assertEquals(Pros.TOTAL_PICKS, draft.picks.size, "a full draft in ${draft.year}")
            assertTrue(draft.picks.map { it.school }.toSet().size >= 40, "players drafted from many schools")
            // Names can repeat: a portal transfer or junior college signee who shares a departing player's name isn't him.
            val transfersIn = c.recruiting?.takeIf { it.season == c.season }?.prospects.orEmpty().filter { it.transfer && it.committedTo != null }
                .map { it.committedTo to (it.player.name + "|" + it.player.position) }.toSet()
            val jucoSignees = Recruiting.state(c).prospects.filter { it.juco && it.committedTo != null }.map { it.committedTo to (it.name + "|" + it.position) }.toSet()
            SeasonEngine.advanceOffseason(c) // summer conditioning
            SeasonEngine.advanceOffseason(c) // next season
            for (school in gone.map { it.first }.toSet()) {
                val roster = League.roster(c, school).players.filter { it.year != ClassYear.FR && (school to (it.name + "|" + it.position)) !in jucoSignees }
                val back = gone.filter { g -> g.first == school && g !in transfersIn && roster.any { it.name + "|" + it.position == g.second && it.year >= goneYear[g]!! } }
                assertTrue(back.isEmpty(), "drafted / declared players are gone from $school in ${c.season}: $back")
            }
            assertTrue(c.roster.size <= Recruiting.ROSTER_LIMIT)
        }
        assertTrue(userDeclared * 2 <= userJuniors.coerceAtLeast(2), "most of your juniors stay ($userDeclared of $userJuniors declared)")
        val heismans = Honors.state(c).seasons.mapNotNull { s -> s.awards.firstOrNull { it.award == Award.HEISMAN }?.winner }
        assertTrue(heismans.size >= 9, "a Heisman every year")
        assertTrue(heismans.count { it.year == "FR" } <= 3, "Heisman winners aren't all freshmen: ${heismans.map { it.year }}")
    }

    @Test
    fun aNewJobLateInACareerInheritsAFullRosterAndItsJuniorsLeaveProperly() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "iowa", Role.OC, Difficulty.NO_FIRING, 8)
        c.season = pack.season + 5
        SeasonEngine.startSeason(c)
        playSeason(c)
        val seen = League.roster(c, "michigan", c.schedule.count { it.involves("michigan") }).players
        SeasonEngine.beginOffseason(c, com.pocketcoach.engine.season.JobOffer("michigan", Role.HC, "test"))
        assertEquals("michigan", c.userTeamId)
        assertTrue(c.roster.size >= 75, "a full roster (${c.roster.size})")
        assertTrue(c.roster.count { it.year == ClassYear.FR } < c.roster.size / 2, "not a team of freshmen")
        assertEquals(seen.map { it.name to it.overall }, c.roster.map { it.name to it.overall }, "the roster you saw on the field")
        // The school's legacy pros played the NFL season that just ended: someone has more games than they could have
        // played without it (17 a season). Any recent class works, since one class can be a single pick who never played.
        assertTrue(c.pros.players.any { it.legacy && it.school == "michigan" && it.games > 17 * (c.season - it.draftYear) }, "new school's history is up to date: " +
            c.pros.players.filter { it.legacy && it.school == "michigan" }.groupBy { it.draftYear }.mapValues { (_, v) -> v.map { it.games } } + " season ${c.season}")
        while (c.offseasonStep != OffseasonStep.DRAFT) SeasonEngine.advanceOffseason(c)
        val proIds = Pros.declaredJuniorIds(c)
        assertTrue(c.roster.none { it.id in proIds }, "declared juniors left after spring")
        val drafted = c.pros.drafts.last().picks.filter { it.school == "michigan" }.map { it.name }.toSet()
        assertTrue(c.roster.none { it.name in drafted && it.year != ClassYear.FR }, "drafted players are gone")
    }

    // ---------- 2, 10, 11. NIL, roster spots, your own transfers ----------

    @Test
    fun nilAndRosterSpotsStartInTheBlackEverywhere() {
        for (t in pack.teams) {
            val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, t.id, Role.HC, Difficulty.NORMAL, 5)
            assertTrue(Recruiting.nilLeftK(c) >= 0, "${t.id}: NIL left ${Recruiting.nilLeftK(c)}")
            assertTrue(Recruiting.openSpots(c) >= 0, "${t.id}: open spots ${Recruiting.openSpots(c)}")
            assertTrue(Staff.payrollK(c) <= Staff.budgetK(c), "${t.id}: staff payroll ${Staff.payrollK(c)} over budget ${Staff.budgetK(c)}")
        }
    }

    @Test
    fun offersAndRaisesMustFitTheNilLeftAndDealsFollowCommitments() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "georgia", Role.HC, Difficulty.NORMAL, 4)
        val st = Recruiting.state(c)
        st.staffHandlesRecruiting = false
        val p = st.prospects.first { it.committedTo == null && c.userTeamId !in it.offers }
        val tooMuch = Recruiting.nilLeftK(c) + 1
        val msg = Recruiting.act(c, p, RecruitAction.OFFER, tooMuch)
        assertTrue(msg.startsWith("Not enough NIL money left"), msg)
        assertFalse(c.userTeamId in p.offers)
        // A fair offer works and is counted right away.
        val left = Recruiting.nilLeftK(c)
        Recruiting.act(c, p, RecruitAction.OFFER, 100)
        assertEquals(left - 100, Recruiting.nilLeftK(c))
        // He commits: a deal at his NIL; a raise changes it; flipping away removes it.
        p.committedTo = c.userTeamId
        Recruiting.syncDeals(c)
        assertEquals(100, st.deals.single { it.playerName == p.name && it.startSeason == c.season + 1 }.perYearK)
        st.hoursLeft = 50
        Recruiting.act(c, p, RecruitAction.RAISE_NIL, 150)
        assertEquals(150, st.deals.single { it.playerName == p.name && it.startSeason == c.season + 1 }.perYearK)
        p.committedTo = c.teams.first { it.id != c.userTeamId }.id
        Recruiting.syncDeals(c)
        assertTrue(st.deals.none { it.playerName == p.name && it.startSeason == c.season + 1 }, "no dead deal for a recruit who flipped")
        // A full class: no more offers, and nobody else can commit to you.
        st.hoursLeft = 10_000
        var guard = 0
        while (Recruiting.classRoom(c) > 0 && guard++ < 200) {
            st.prospects.first { it.committedTo == null && !it.signed && !it.transfer }.committedTo = c.userTeamId
        }
        val q = st.prospects.first { it.committedTo == null && !it.signed && !it.transfer && c.userTeamId !in it.offers }
        val r = st.prospects.first { it.committedTo == null && !it.signed && !it.transfer && it !== q }
        r.offers += c.userTeamId
        r.interest.keys.toList().forEach { r.interest[it] = 0 }
        r.interest[c.userTeamId] = 1000
        Recruiting.act(c, r, RecruitAction.CALL)
        assertNull(r.committedTo, "no scholarship left for him")
        assertEquals("No roster spots left", Recruiting.canAct(c, q, RecruitAction.OFFER))
    }

    @Test
    fun raisesNeedTheMoneyAndYourDepartingTransfersCantBeRecruited() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "iowa", Role.HC, Difficulty.NORMAL, 6)
        playSeason(c)
        SeasonEngine.beginOffseason(c, null)
        val st = Recruiting.state(c)
        val r = com.pocketcoach.engine.season.RaiseRequest(c.roster.first().id, maxOf(Recruiting.nilLeftK(c), com.pocketcoach.engine.season.RevenueShare.nextRoomK(c)) + 50)
        st.raises += r
        assertNotNull(Recruiting.answerRaise(c, r, true))
        assertNull(r.answer, "an unaffordable raise isn't paid")
        assertNull(Recruiting.answerRaise(c, r, false))
        SeasonEngine.advanceOffseason(c) // keep -> portal
        st.raises.forEach { assertNotNull(it.answer) }
        val own = Recruiting.portalPlayers(c).firstOrNull { it.fromTeam == c.userTeamId }
        if (own != null) {
            assertEquals("He's leaving your program", Recruiting.canAct(c, own, RecruitAction.OFFER))
            assertEquals("He's leaving your program", Recruiting.canAct(c, own, RecruitAction.CALL))
        }
        while (c.offseasonStep != OffseasonStep.NONE) SeasonEngine.advanceOffseason(c)
        assertTrue(c.roster.size <= Recruiting.ROSTER_LIMIT)
    }

    // ---------- 3, 5, 8. the week ----------

    @Test
    fun nextWeekNeverSimsYourGameAndPracticeRunsOncePerWeek() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, 3)
        while (c.userGameThisWeek() == null) SeasonEngine.endWeek(c)
        val g = c.userGameThisWeek()!!
        val week = c.week
        assertFalse(SeasonEngine.endWeek(c), "a second tap does nothing")
        assertEquals(week, c.week)
        assertFalse(g.played)
        SeasonEngine.prepareForGame(c)
        val after = c.roster.map { it.ratings to it.injuryWeeks }
        SeasonEngine.prepareForGame(c)
        assertEquals(after, c.roster.map { it.ratings to it.injuryWeeks }, "practice isn't applied twice")
    }

    @Test
    fun byeWeekPracticeCountsAndRestsMore() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, 11)
        var guard = 0
        while (guard++ < 20) {
            if (c.userGameThisWeek() == null && c.phase == SeasonPhase.REGULAR && c.week > 1) break
            playWeek(c)
        }
        assertNull(c.userGameThisWeek(), "found a bye week")
        c.prep.practice.keys.forEach { c.prep.practice[it] = mutableListOf(Intensity.HARD, Intensity.NORMAL, Intensity.HARD, Intensity.REST) }
        val before = c.roster.sumOf { it.overall }
        SeasonEngine.endWeek(c)
        assertTrue(c.roster.sumOf { it.overall } > before, "bye-week practice grows players")
        // Extra rest: a tired player gets more back in a bye week.
        c.roster = c.roster.map { it.copy(energy = 40) }.toMutableList()
        WeekPlanner.recoverAndHeal(c, bye = true)
        assertTrue(c.roster.all { it.energy == 40 + WeekPlanner.BYE_RECOVERY })
    }

    @Test
    fun aGameInjuryMissesTheAnnouncedNumberOfGames() {
        var checked = 0
        for (seed in 1L..8L) {
            val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "iowa", Role.HC, Difficulty.NORMAL, seed)
            var guard = 0
            while (c.phase == SeasonPhase.REGULAR && guard++ < 20 && checked < 3) {
                val had = c.userGameThisWeek() != null
                val n = c.news.size
                playWeek(c)
                // The last regular-season week rolls into the postseason break, which heals on its own schedule.
                if (!had || c.phase != SeasonPhase.REGULAR) continue
                for (line in c.news.take(c.news.size - n).filter { it.contains("hurt in the game:") }) {
                    val weeks = Regex("out about (\\d+) week").find(line)!!.groupValues[1].toInt()
                    val p = c.roster.first { it.name == line.substringBefore(" (") }
                    assertEquals(weeks, p.injuryWeeks, "$line: still out for the next $weeks games")
                    checked++
                }
            }
            if (checked >= 3) break
        }
        assertTrue(checked > 0, "saw a game injury")
        // The rule itself: hurt this week, no healing until next week.
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "iowa", Role.HC, Difficulty.NORMAL, 1)
        val id = c.roster.first().id
        c.roster = c.roster.map { if (it.id == id) it.copy(injuryWeeks = 1) else it }.toMutableList()
        WeekPlanner.recoverAndHeal(c, setOf(id))
        assertEquals(1, c.roster.first { it.id == id }.injuryWeeks)
        WeekPlanner.recoverAndHeal(c)
        assertEquals(0, c.roster.first { it.id == id }.injuryWeeks)
    }

    // ---------- 4, 12. postseason ----------

    @Test
    fun armyAndNavyCanWinTheAmericanAndStillPlayEachOther() {
        var inTitle = 0
        var top2 = 0
        for (seed in 1L..4L) {
            val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, seed)
            c.ts("army")!!.rating = 95; c.ts("navy")!!.rating = 93
            c.ts("army")!!.offense = 92; c.ts("army")!!.defense = 92; c.ts("navy")!!.offense = 90; c.ts("navy")!!.defense = 90
            var guard = 0
            while (c.phase == SeasonPhase.REGULAR && guard++ < 30) playWeek(c)
            val conf = c.info("army").conference
            val title = c.schedule.firstOrNull { it.label == "$conf Championship" }
            val leaders = SeasonEngine.standings(c, conf).take(2).map { it.id }
            if ("army" in leaders || "navy" in leaders) { top2++; if (title != null && (title.involves("army") || title.involves("navy"))) inTitle++ }
            while (c.phase != SeasonPhase.REVIEW && guard++ < 60) playWeek(c)
            val armyNavy = c.schedule.filter { it.involves("army") && it.involves("navy") && it.label.isEmpty() }
            assertTrue(armyNavy.isNotEmpty() && armyNavy.all { it.played && it.week >= c.firstPostseasonWeek }, "Army-Navy is played after the title games")
            for ((w, gs) in c.schedule.groupBy { it.week }) {
                val teams = gs.flatMap { listOf(it.homeId, it.awayId) }.filter { it != "fcs" }
                assertEquals(teams.size, teams.toSet().size, "nobody plays twice in week $w")
            }
        }
        assertTrue(top2 > 0 && inTitle == top2, "Army or Navy in the top two plays for the title ($inTitle of $top2)")
    }

    // ---------- 6, 7. staff and jobs ----------

    @Test
    fun cheaperHiresAreAlwaysAllowedAndFiringIsReal() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "boise-state", Role.HC, Difficulty.NORMAL, 7)
        Staff.carousel(c)
        val oc = Staff.coach(c, Role.OC)!!
        val cheaper = c.coachPool.filter { it.role == Role.OC && it.salaryK <= oc.salaryK }.minByOrNull { it.salaryK }
        if (cheaper != null) assertNull(Staff.hire(c, cheaper), "a cheaper replacement can be hired")
        // Fired at a small school: still three offers, and you leave.
        val f = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, pack.teams.minByOrNull { it.prestige }!!.id, Role.HC, Difficulty.RUTHLESS, 7)
        playSeason(f)
        f.fired = true
        f.offers = Jobs.offers(f).toMutableList()
        assertTrue(f.offers.size >= 3, "fired coaches get offers (${f.offers.size})")
        val old = f.userTeamId
        SeasonEngine.beginOffseason(f, null)
        assertTrue(f.userTeamId != old, "you don't keep the job you were fired from")
        assertFalse(f.fired)
    }

    // ---------- 14. pros ----------

    @Test
    fun retiredAlumniKeepAgingAndKickersNeverMakeMoreThanTheyTry() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "ohio-state", Role.HC, Difficulty.NORMAL, 2)
        val p = ProPlayer(999_999, "Old", "Timer", Position.QB, "ohio-state", false, 2010, 1, 5, "x", age = 30, rating = 70, ceiling = 70, active = false, retiredYear = c.season - 14)
        assertEquals(44, Pros.ageNow(c, p))
        for (k in c.pros.players.filter { it.position == Position.K }) {
            assertTrue(k.totals[0] <= k.totals[1], "${k.name}: ${k.totals[0]} FGM of ${k.totals[1]} FGA")
            k.seasons.forEach { s -> assertTrue(s.stats[0] <= s.stats[1]) }
        }
    }

    /**
     * Saves written by versions 9, 11 and 12 (12 = before computer rosters aged) load, keep the user's roster exactly
     * as saved, and play on through the season and the offseason into the next year.
     */
    @Test
    fun oldVersionNineElevenAndTwelveSavesLoadAndKeepPlaying() {
        for ((file, version) in listOf("v9.json" to 9, "v11.json" to 11, "v12-before-roster-ageing.json" to 12)) {
            val text = javaClass.classLoader!!.getResource("saves/$file")!!.readText()
            assertTrue(text.contains("\"saveVersion\":$version"), file)
            val c = SaveCodec.decode(text)
            assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion, file)
            assertEquals("tulane", c.userTeamId, file)
            val saved = Json.parseToJsonElement(text).jsonObject["roster"]!!.jsonArray.map {
                val o = it.jsonObject
                "${o["id"]!!.jsonPrimitive.content} ${o["firstName"]!!.jsonPrimitive.content} ${o["lastName"]!!.jsonPrimitive.content}"
            }
            assertEquals(saved, c.roster.map { "${it.id} ${it.firstName} ${it.lastName}" }, "$file roster unchanged")
            val season = c.season
            var guard = 0
            while (c.phase != SeasonPhase.REVIEW && guard++ < 40) playWeek(c)
            assertEquals(SeasonPhase.REVIEW, c.phase, file)
            SeasonEngine.reviewSeason(c)
            SeasonEngine.beginOffseason(c, c.offers.firstOrNull())
            guard = 0
            while (c.offseasonStep != OffseasonStep.NONE && guard++ < 20) SeasonEngine.advanceOffseason(c)
            assertEquals(season + 1, c.season, file)
            assertTrue(c.roster.size in 75..105, "$file roster ${c.roster.size}")
            assertEquals(c.roster.size, c.roster.map { it.id }.toSet().size, "$file unique ids")
        }
    }
}
