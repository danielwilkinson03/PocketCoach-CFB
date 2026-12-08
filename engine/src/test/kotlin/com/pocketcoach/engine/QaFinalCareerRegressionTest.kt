package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.data.RosterGen
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.AthleticDirectors
import com.pocketcoach.engine.season.BoosterWish
import com.pocketcoach.engine.season.Boosters
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.ChemistryEvent
import com.pocketcoach.engine.season.Coach
import com.pocketcoach.engine.season.CoachingTree
import com.pocketcoach.engine.season.Contracts
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.JobOffer
import com.pocketcoach.engine.season.League
import com.pocketcoach.engine.season.NilDeal
import com.pocketcoach.engine.season.OffseasonStep
import com.pocketcoach.engine.season.PositionCoaches
import com.pocketcoach.engine.season.Recruiting
import com.pocketcoach.engine.season.RevenueShare
import com.pocketcoach.engine.season.RivalCoaches
import com.pocketcoach.engine.season.Scheme
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.SpringGame
import com.pocketcoach.engine.season.Staff
import com.pocketcoach.engine.season.Tickets
import com.pocketcoach.engine.season.TreeCoach
import com.pocketcoach.engine.season.TreeStop
import com.pocketcoach.engine.sim.PlayMode
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Regression tests for the final QA pass over careers and the offseason. */
class QaFinalCareerRegressionTest {
    private val pack = DataPackLoader.load()

    private fun atSpring(team: String, role: Role, seed: Long): Career {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NO_FIRING, seed)
        c.phase = SeasonPhase.OFFSEASON
        c.offseasonStep = OffseasonStep.SPRING
        return c
    }

    /** Keep only [keep] players (non-seniors, so they return) at each listed position. */
    private fun thin(c: Career, keep: Map<Position, Int>) {
        val out = mutableSetOf<Int>()
        for ((pos, n) in keep) {
            val at = c.roster.filter { it.position == pos }.sortedByDescending { it.overall }
            out += at.drop(n).map { it.id }
            out += at.take(n).filter { it.year == com.pocketcoach.engine.model.ClassYear.SR }.map { it.id }
        }
        c.roster = c.roster.filter { it.id !in out }.toMutableList()
        c.depth = com.pocketcoach.engine.sim.TeamFactory.bestDepth(c.roster).mapValues { it.value.toMutableList() }.toMutableMap()
    }

    private fun assertSquadsPlayable(c: Career, tag: String) {
        val s = SpringGame.state(c)
        assertEquals(s.squadA.size, s.squadA.toSet().size, "$tag: squad A lists a player twice")
        assertEquals(s.squadB.size, s.squadB.toSet().size, "$tag: squad B lists a player twice")
        val setup = SpringGame.setup(c, s, PlayMode.QUICK_SIM, false, false)
        for (team in listOf(setup.home, setup.away)) {
            assertEquals(team.players.size, team.players.map { it.id }.toSet().size, "$tag: a squad dresses one id twice")
            for (pos in Position.entries) {
                val n = team.players.count { it.position == pos }
                assertTrue(n >= maxOf(1, RosterGen.startersAt(pos)), "$tag: squad has only $n at $pos")
            }
        }
    }

    // ---------- 1. spring game ----------

    @Test
    fun thinDefenseSpringGameIsPlayed() {
        for ((team, seed) in listOf("georgia" to 22L, "toledo" to 3L, "kent-state" to 9L)) {
            val c = atSpring(team, Role.OC, seed)
            thin(c, mapOf(Position.LB to 2, Position.S to 2, Position.DL to 3))
            assertSquadsPlayable(c, team)
            SpringGame.simByStaff(c)
            val s = c.spring!!
            assertTrue(s.played, "$team: spring game was played")
            assertTrue(s.standouts.isNotEmpty(), "$team: the staff's spring game really ran (not called off)")
        }
    }

    @Test
    fun springSquadsNeverRepeatAPlayer() {
        val teams = listOf("georgia", "alabama", "toledo", "hawaii", "army", "kent-state", "ohio-state", "new-mexico-state")
        for ((i, team) in teams.withIndex()) for (seed in 1L..3L) {
            val c = atSpring(team, Role.entries[(i + seed.toInt()) % 3], seed * 31 + i)
            val rng = Random(seed * 7 + i)
            thin(c, Position.entries.associateWith { pos -> rng.nextInt(1, (RosterGen.rosterShape[pos] ?: 3) + 2) })
            assertSquadsPlayable(c, "$team/$seed")
        }
    }

    @Test
    fun springGameThatCannotBePlayedIsCalledOff() {
        val c = atSpring("georgia", Role.HC, 4)
        val s = SpringGame.state(c)
        val before = c.roster.associate { it.id to it.overall }
        SpringGame.callOff(c)
        assertTrue(s.played && s.staffRan)
        assertTrue(s.battles.isEmpty())
        SpringGame.applyBoosts(c)
        assertTrue(c.roster.all { before[it.id] == it.overall }, "no boosts without a game")
        // The offseason goes on.
        SeasonEngine.finishSpring(c, com.pocketcoach.engine.season.Focus.FUNDAMENTALS)
    }

    // ---------- 2. current team rating ----------

    @Test
    fun userOverallFollowsTheCurrentTeamNotThePack() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "alabama", Role.HC, Difficulty.NORMAL, 3)
        assertTrue(kotlin.math.abs(League.userOverall(c) - c.userTeam.overall) <= 8, "starts near the pack rating")
        c.userSeason.offense = 55
        c.userSeason.defense = 57
        assertEquals(60, League.userOverall(c))
        assertNotEquals(c.userTeam.overall, League.userOverall(c))
    }

    // ---------- 3. the head coach a coordinator works for ----------

    @Test
    fun coordinatorsBossCanRetireAndIsReplaced() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "iowa", Role.OC, Difficulty.NORMAL, 5)
        RivalCoaches.ensure(c)
        CoachingTree.noteMentor(c)
        val old = Staff.coach(c, Role.HC)!!
        c.staff.remove(old)
        c.staff += Coach(old.name, Role.HC, old.calling, old.recruiting, old.development, old.scheme, 0, 74)
        val news = League.carousel(c)
        val boss = Staff.coach(c, Role.HC)!!
        assertNotEquals(old.name, boss.name, "a 74-year-old boss retires")
        assertEquals(Role.OC, c.role, "you keep your job")
        assertEquals(boss.name, League.program(c, c.userTeamId)!!.coachName)
        assertTrue(news.any { it.contains(boss.name) && it.contains("retired") }, "news: $news")
        assertNull(c.tree.coaches.firstOrNull { it.mentor && it.active && it.teamId == c.userTeamId && it.name == old.name }, "old boss leaves the school in your tree")
        RivalCoaches.ensure(c)
        assertEquals(boss.name, RivalCoaches.coachAt(c, c.userTeamId)?.name)
        assertEquals(1, c.staff.count { it.role == Role.HC })
    }

    @Test
    fun staffGetOlderEveryOffseason() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "iowa", Role.HC, Difficulty.NORMAL, 5)
        val ages = c.staff.associate { it.name to it.age }
        Staff.ageStaff(c)
        for (co in c.staff) assertEquals(ages[co.name]!! + 1, co.age)
    }

    // ---------- 4. moving to a new school ----------

    @Test
    fun movingSchoolsLeavesTheOldSchoolBehind() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "georgia", Role.OC, Difficulty.NORMAL, 7)
        LeagueMeasure.playSeason(c)
        val st = Recruiting.state(c)
        st.prospects.filter { !it.transfer }.take(5).forEach { it.offers += c.userTeamId; it.userNil = 300; it.userRev = 50 }
        c.event = ChemistryEvent("Test", "Body", emptyList())
        c.captains.captains += c.roster.first().id
        val offer = JobOffer("toledo", Role.HC, "test")
        c.offers += offer
        Contracts.terms(c, offer)
        SeasonEngine.beginOffseason(c, offer)
        assertEquals("toledo", c.userTeamId)
        val ids = c.roster.map { it.id }.toSet()
        assertNull(c.event)
        assertEquals(Recruiting.nilPool(c), Recruiting.state(c).nilPoolK, "Toledo's NIL pool, not Georgia's")
        assertEquals(50 + Staff.recruitingHours(c), Recruiting.state(c).hoursPerWeek)
        assertTrue(Recruiting.state(c).prospects.none { it.userNil > 0 || it.userRev > 0 }, "old offers stay behind")
        assertTrue(Recruiting.nilLeftK(c) >= 0)
        assertEquals(0, c.tickets.lastSeasonAverage)
        assertTrue(c.tickets.seasonTickets <= Tickets.capacityFor(c, c.userTeamId))
        assertTrue(c.film.games.isEmpty())
        assertTrue(c.media.storylines.isEmpty())
        assertTrue(c.captains.captains.all { it in ids })
        assertEquals("toledo", c.payroll.schoolId)
        assertTrue(c.payroll.pay.keys.all { it in ids })
        val commits = Recruiting.state(c).prospects.filter { it.committedTo == c.userTeamId }.map { it.id }
        assertTrue(commits.all { it in c.fans.commits }, "the new school's existing commits are not fresh news")
        var guard = 0
        while (c.offseasonStep != OffseasonStep.NONE && guard++ < 20) SeasonEngine.advanceOffseason(c)
        assertTrue(c.tickets.seasonTickets <= Tickets.capacityFor(c, c.userTeamId))
        assertEquals(0, c.tickets.lastSeasonAverage)
    }

    // ---------- 5. tree coach hired and gone in one offseason ----------

    @Test
    fun treeCoachHiredAndGoneInOneOffseasonMovesOn() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "iowa", Role.HC, Difficulty.NORMAL, 5)
        val t = TreeCoach(c.tree.nextId++, "Tree Guy", servedUnder = "test", role = Role.OC, teamId = c.userTeamId, calling = 70, recruiting = 60,
            development = 60, scheme = Scheme.AIR_RAID, age = 45, stops = mutableListOf(TreeStop("toledo", Role.OC, c.season - 3).also { it.to = c.season }, TreeStop(c.userTeamId, Role.OC, c.season + 1)))
        c.tree.coaches += t
        val co = Coach(t.name, Role.OC, 70, 60, 60, Scheme.AIR_RAID, 500, 45, since = c.season + 1, treeId = t.id)
        assertNull(CoachingTree.leftStaff(c, co, "kent-state", Role.HC))
        assertEquals("kent-state", t.teamId)
        assertEquals(Role.HC, t.role)
        assertTrue(t.stops.none { it.teamId == c.userTeamId }, "he never coached a game here")
    }

    // ---------- 6. booster cuts never push NIL left below zero ----------

    @Test
    fun boosterCutNeverLeavesNegativeNil() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "alabama", Role.HC, Difficulty.NORMAL, 11)
        val st = Recruiting.state(c)
        st.boosters.forEach { it.wishResult = true }
        val b = st.boosters.first()
        b.pitched = true
        b.wishResult = null
        b.wish = BoosterWish.NINE_WINS
        b.yearlyK = 4000
        b.mood = 20
        st.deals += NilDeal("Somebody", Recruiting.nilLeftK(c), c.season + 1, 1)
        assertEquals(0, Recruiting.nilLeftK(c))
        val poolNext = st.bonusNextK
        c.phase = SeasonPhase.REVIEW
        Boosters.check(c, Boosters.Moment.SEASON_OVER)
        assertEquals(false, b.wishResult)
        assertTrue(Recruiting.nilLeftK(c) >= 0, "NIL left ${Recruiting.nilLeftK(c)}")
        assertTrue(st.bonusNextK < poolNext, "the gap comes out of next year's pool")
    }

    // ---------- 7. unique names ----------

    @Test
    fun headCoachesAndProspectsHaveUniqueNames() {
        for (seed in listOf(1L, 2L, 3L)) {
            val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "iowa", Role.HC, Difficulty.NORMAL, seed)
            RivalCoaches.ensure(c)
            val names = c.coaches.coaches.filter { it.active }.map { it.name }
            assertEquals(names.size, names.toSet().size, "seed $seed: two head coaches share a name")
            val made = Recruiting.state(c).prospects.filter { !it.transfer }.map { it.name }
            assertEquals(made.size, made.toSet().size, "seed $seed: two prospects share a name")
        }
    }

    // ---------- 8. loading a save changes nothing ----------

    @Test
    fun saveRoundTripIsStableThroughTwoOffseasons() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "kent-state", Role.HC, Difficulty.NORMAL, 13)
        repeat(2) { year ->
            LeagueMeasure.playSeason(c)
            SeasonEngine.beginOffseason(c, null)
            var guard = 0
            while (guard++ < 20) {
                val a = SaveCodec.encode(c)
                val b = SaveCodec.encode(SaveCodec.decode(a))
                assertEquals(a, b, "year $year step ${c.offseasonStep}: loading the save changed it")
                if (c.offseasonStep == OffseasonStep.NONE) break
                SeasonEngine.advanceOffseason(c)
            }
        }
    }

    // ---------- 9. position coach payroll ----------

    @Test
    fun positionCoachPayrollStaysInsideTheBudget() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "kent-state", Role.HC, Difficulty.NORMAL, 5)
        // One expensive coach leaves just the minimum for the eight empty spots: the minimum-salary floor must not
        // push the new hires past what's left.
        val keep = c.positionCoaches.first()
        c.positionCoaches.clear()
        val room = (PositionCoaches.budgetK(c) * 0.9).toInt()
        c.positionCoaches += keep.copyWith(salaryK = room - 8 * PositionCoaches.MIN_SALARY_K)
        PositionCoaches.ensure(c)
        assertEquals(9, c.positionCoaches.size)
        assertTrue(PositionCoaches.payrollK(c) <= room, "payroll ${PositionCoaches.payrollK(c)} over ${room} (budget ${PositionCoaches.budgetK(c)})")
        assertTrue(c.positionCoaches.all { it.salaryK >= PositionCoaches.MIN_SALARY_K })
        // A hire into an empty spot keeps the minimum for the spots still empty.
        val c2 = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "kent-state", Role.HC, Difficulty.NORMAL, 6)
        c2.positionCoaches.clear()
        val pick = c2.positionPool.first()
        val pricey = pick.copyWith(salaryK = PositionCoaches.budgetK(c2) - 2 * PositionCoaches.MIN_SALARY_K)
        c2.positionPool[0] = pricey
        assertNotNull(PositionCoaches.hire(c2, pricey), "can't spend the money the empty spots need")
    }

    // ---------- 10. no school id in game logic ----------

    @Test
    fun notreDameStillPaysLikeAPowerSchool() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "iowa", Role.HC, Difficulty.NORMAL, 5)
        val nd = Contracts.marketSalaryK(c, "notre-dame", Role.HC)
        val uconn = Contracts.marketSalaryK(c, "uconn", Role.HC)
        assertTrue(nd >= 2500 * 0.8, "Notre Dame pays Power 4 money: $nd")
        assertTrue(uconn < 2500, "UConn does not: $uconn")
    }

    // ---------- 11. fired coaches and the president ----------

    @Test
    fun firedCoachCannotGoToThePresident() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "iowa", Role.HC, Difficulty.NORMAL, 5)
        c.phase = SeasonPhase.REVIEW
        c.reputation = 90
        AthleticDirectors.state(c).confidence = 10
        c.fired = false
        assertNull(AthleticDirectors.presidentProblem(c))
        c.fired = true
        assertNotNull(AthleticDirectors.presidentProblem(c))
    }

    @Test
    fun theSchoolYouLeftDoesNotGrowTwice() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "georgia", Role.HC, Difficulty.NORMAL, 7)
        LeagueMeasure.playSeason(c)
        val offer = JobOffer("toledo", Role.HC, "test")
        c.offers += offer
        Contracts.terms(c, offer)
        val before = c.roster.sumOf { it.overall }
        SeasonEngine.beginOffseason(c, offer)
        val view = League.roster(c, "georgia", c.schedule.count { it.involves("georgia") }).players
        assertEquals(before, view.sumOf { it.overall }, "the roster you left is not grown through the season again")
        assertFalse(c.userTeamId == "georgia")
    }

    /** QA follow-up (Dec 2026): only the head coach may replace a player-voted captain; an OC or DC can't. */
    @Test
    fun onlyHeadCoachMayReplaceCaptain() {
        for (role in listOf(Role.OC, Role.DC)) {
            val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "tulane", role, Difficulty.NORMAL, 7)
            val before = com.pocketcoach.engine.season.Captains.captainIds(c)
            val out = before.first()
            val pick = com.pocketcoach.engine.season.Captains.coachPickOptions(c, out).first()
            val chem = c.chemistry
            assertFalse(com.pocketcoach.engine.season.Captains.canPickCaptain(role))
            assertFalse(com.pocketcoach.engine.season.Captains.coachPick(c, out, pick.id), "$role replaced a captain")
            assertEquals(before, com.pocketcoach.engine.season.Captains.captainIds(c))
            assertEquals(chem, c.chemistry)
            assertFalse(c.captains.coachPickUsed)
        }
        val hc = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "tulane", Role.HC, Difficulty.NORMAL, 7)
        val out = com.pocketcoach.engine.season.Captains.captainIds(hc).first()
        val pick = com.pocketcoach.engine.season.Captains.coachPickOptions(hc, out).first()
        assertTrue(com.pocketcoach.engine.season.Captains.coachPick(hc, out, pick.id))
    }
}
