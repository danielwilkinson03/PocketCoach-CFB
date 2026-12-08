package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.*
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Final QA pass: schedules after realignment, later-season balance, real future games after a reload, pack dates. */
class QaFinalScheduleRegressionTest {
    private val pack = DataPackLoader.load()

    private fun career(seed: Long = 11L, team: String = "kent-state", role: Role = Role.HC) =
        SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NO_FIRING, seed)

    private fun move(c: Career, moves: List<Pair<String, String>>) {
        val m = moves.toMap()
        c.teamInfo = c.teamInfo.map { t -> m[t.id]?.let { t.copy(conference = it) } ?: t }
    }

    /** Pairs of schools that really meet twice in the data pack's season (a regular-season rematch). */
    private val packRematches: Set<Set<String>> = DataPackLoader.schedule()!!.games.filter { it.home != "fcs" && it.away != "fcs" }
        .groupingBy { setOf(it.home, it.away) }.eachCount().filter { it.value > 1 }.keys

    private fun line(id: String, g: List<ScheduledGame>) = "$id: " + g.filter { it.involves(id) }.joinToString {
        "w${it.week} ${it.awayId}@${it.homeId}${if (it.conference) "*" else ""}${if (it.neutral) " (n)" else ""}${if (it.label.isNotEmpty()) " [${it.label}]" else ""}"
    }

    /** Everything wrong with one season's schedule. */
    private fun problems(c: Career, season: Int, games: List<ScheduledGame>, homeRoad: Boolean): List<String> {
        val out = mutableListOf<String>()
        val confGames = pack.conferences.associate { it.name to it.confGames }
        val sizes = c.teamInfo.groupingBy { it.conference }.eachCount()
        val packConf = pack.teams.associate { it.id to it.conference }
        val moved = c.teamInfo.filter { packConf[it.id] != it.conference }
        val redrawn = (moved.map { it.conference } + moved.mapNotNull { packConf[it.id] }).toSet()
        for (t in c.teams) {
            val id = t.id
            val g = games.filter { it.involves(id) }
            // Real signed games are locked: a school whose weeks are mostly real games can't always be evened out.
            val real = FutureSchedule.gamesIn(c, season).count { it.kind == FutureKind.REAL && it.involves(id) }
            val most = Schedule.allowance(c, games, id)
            if (g.size < Schedule.FULL_SEASON_GAMES || g.size > most) out += "$season games=${g.size} (most $most) ${line(id, games)}"
            if (g.map { it.week }.toSet().size != g.size) out += "$season double-booked ${line(id, games)}"
            val dup = g.filter { it.opponentOf(id) != "fcs" && setOf(id, it.opponentOf(id)) !in packRematches }
                .groupingBy { it.opponentOf(id) }.eachCount().filter { it.value > 1 }
            if (dup.isNotEmpty()) out += "$season plays twice $dup ${line(id, games)}"
            val conf = c.info(id).conference
            val cg = g.count { it.conference }
            if (g.any { it.conference && c.info(it.opponentOf(id)).conference != conf }) out += "$season conference game across leagues ${line(id, games)}"
            if (conf == "Independent") {
                if (cg > 0) out += "$season independent with $cg conference games ${line(id, games)}"
            } else if (conf in redrawn && real < 4) {
                val league = confGames[conf] ?: 8
                // One short is fine in an odd-sized league, or when the one partner left has already been played.
                if (sizes.getValue(conf) >= 8 && (cg > league || cg < league - 1)) out += "$season $conf plays $league, has $cg ${line(id, games)}"
            }
            val home = g.count { it.homeId == id && !it.neutral }
            val road = g.count { it.awayId == id && !it.neutral }
            if (homeRoad && real < 8 && (home < Schedule.MIN_HOME_OR_ROAD || road < Schedule.MIN_HOME_OR_ROAD)) out += "$season home=$home road=$road ${line(id, games)}"
        }
        return out
    }

    private fun season(c: Career, s: Int) = Schedule.forSeason(c, Random(c.worldSeed + s), s, preview = true)

    /** The real 2026 season is left as it was played; later seasons must have both ends covered. */
    private fun scan(c: Career, seasons: IntRange, homeRoad: Boolean = true): List<String> =
        seasons.flatMap { s -> problems(c, s, season(c, s), homeRoad = homeRoad && s > 2026) }

    @Test
    fun labelledGamesCountAfterAConferenceMove() {
        val c = career()
        move(c, listOf("memphis" to "ACC"))
        val bad = scan(c, 2026..2029)
        assertTrue(bad.isEmpty(), bad.take(10).joinToString("\n"))
        val games = season(c, 2026)
        for (id in listOf("north-carolina", "louisville", "virginia")) assertEquals(12, games.count { it.involves(id) }, line(id, games))
    }

    @Test
    fun forcedMovesLeaveEvenSchedules() {
        for (seed in listOf(5L, 9L)) {
            val c = career(seed)
            move(c, listOf("kent-state" to "Big Ten", "appalachian-state" to "American", "notre-dame" to "ACC", "texas" to "Independent",
                "marshall" to "Conference USA", "oregon-state" to "Mountain West", "washington-state" to "Mountain West", "georgia-southern" to "MAC"))
            val bad = scan(c, 2026..2030, homeRoad = false)
            assertTrue(bad.isEmpty(), "seed $seed:\n" + bad.take(10).joinToString("\n"))
            for (s in 2026..2030) {
                val games = season(c, s)
                val home = games.count { it.homeId == "texas" && !it.neutral }
                val road = games.count { it.awayId == "texas" && !it.neutral }
                assertTrue(home <= 8 && road >= 4, "independent Texas $s: $home home, $road road. ${line("texas", games)}")
            }
        }
    }

    @Test
    fun laterSeasonsKeepTwelveGamesAndBothEnds() {
        for (seed in listOf(3L, 11L, 27L)) {
            val c = career(seed)
            val bad = scan(c, 2026..2034)
            assertTrue(bad.isEmpty(), "seed $seed:\n" + bad.take(10).joinToString("\n"))
            for (s in 2027..2034) {
                val games = season(c, s)
                val trip = games.any { it.homeId == "hawaii" && it.awayId == "san-jose-state" }
                if (!trip) assertEquals(12, games.count { it.involves("san-jose-state") }, "San Jose State $s, no trip to Hawaii. ${line("san-jose-state", games)}")
            }
        }
    }

    /** One copy of the career goes through a save and reload at every offseason step, the other never does. */
    @Test
    fun reloadedAndNeverReloadedCareersGetTheSameSchedules() {
        val a = career(9, role = Role.DC)
        val checked = mutableListOf<Int>()
        var guard = 0
        while (a.season < 2029 && guard++ < 400) {
            if (a.phase != SeasonPhase.REVIEW) { SimAhead.simWeek(a); continue }
            SeasonEngine.reviewSeason(a)
            SeasonEngine.beginOffseason(a, null)
            var b = SaveCodec.decode(SaveCodec.encode(a))
            var steps = 0
            while (a.offseasonStep != OffseasonStep.NONE && steps++ < 40) {
                SeasonEngine.advanceOffseason(a)
                SeasonEngine.advanceOffseason(b)
                b = SaveCodec.decode(SaveCodec.encode(b))
                for (s in a.season + 1..a.season + 3) {
                    val x = Schedule.forSeason(a, Random(s * 7L), s, preview = true).map { "${it.week} ${it.awayId}@${it.homeId}" }
                    val y = Schedule.forSeason(b, Random(s * 7L), s, preview = true).map { "${it.week} ${it.awayId}@${it.homeId}" }
                    assertEquals(x, y, "season $s preview after offseason step $steps of ${a.season}")
                }
            }
            assertEquals(a.season, b.season)
            assertEquals(a.teamInfo.map { it.conference }, b.teamInfo.map { it.conference })
            assertEquals(a.schedule.map { "${it.week} ${it.awayId}@${it.homeId} ${it.conference}" }, b.schedule.map { "${it.week} ${it.awayId}@${it.homeId} ${it.conference}" },
                "${a.season} schedule")
            checked += a.season
        }
        assertEquals(listOf(2027, 2028, 2029), checked)
        // After James Madison's real move: no real "non-conference" game is left between two league mates.
        val inLeague = FutureSchedule.state(a).all().filter { g ->
            g.homeId != "fcs" && g.awayId != "fcs" && a.info(g.homeId).conference == a.info(g.awayId).conference && a.info(g.homeId).conference != "Independent"
        }
        assertTrue(inLeague.isEmpty(), inLeague.take(5).joinToString { "${it.season} ${it.awayId}@${it.homeId}" })
    }

    @Test
    fun packGamesAreDatedOnTheLocalDay() {
        // Real games ESPN lists on a Sunday (Labor Day weekend, and one slot it has on a Sunday).
        val sundays = setOf(setOf("notre-dame", "wisconsin"), setOf("ole-miss", "louisville"), setOf("washington", "washington-state"), setOf("oklahoma", "ole-miss"))
        val sched = DataPackLoader.schedule()!!
        val wrong = sched.games.filter { it.date.length >= 10 && LocalDate.parse(it.date.take(10)).dayOfWeek == DayOfWeek.SUNDAY && setOf(it.home, it.away) !in sundays }
        assertTrue(wrong.isEmpty(), wrong.take(10).joinToString { "w${it.week} ${it.away}@${it.home} ${it.date} ${it.kickoff}" })
        // Week 0 at night in Las Vegas is still Saturday there; Hawaii's night games are Saturdays in Honolulu.
        assertEquals("2026-08-29", sched.games.first { it.home == "unlv" && it.away == "memphis" }.date)
        assertTrue(sched.games.filter { it.home == "hawaii" }.all { LocalDate.parse(it.date).dayOfWeek == DayOfWeek.SATURDAY })
        // Every title game is on the Friday or Saturday of championship weekend.
        assertTrue(sched.championships.all { LocalDate.parse(it.date).dayOfWeek in setOf(DayOfWeek.FRIDAY, DayOfWeek.SATURDAY) }, sched.championships.joinToString { it.date })
    }
}
