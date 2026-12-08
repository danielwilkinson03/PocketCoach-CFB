package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.CompactPlayers
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.AthleticDirectors
import com.pocketcoach.engine.season.BowlSeason
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.FutureKind
import com.pocketcoach.engine.season.FutureSchedule
import com.pocketcoach.engine.season.OffseasonStep
import com.pocketcoach.engine.season.Proposal
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.Tickets
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.GameAction
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.KickoffChoice
import com.pocketcoach.engine.sim.PatChoice
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.ReturnCall
import com.pocketcoach.engine.sim.TeamSide
import com.pocketcoach.engine.sim.Tempo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Final QA pass on saves: cached roster packing writes the same bytes, genuine version-48 fixtures from richer points
 * of a career keep loading and playing, and no reachable career state makes the save encoder throw.
 */
class QaFinalSaveRegressionTest {
    private val pack = DataPackLoader.load()

    private fun playWeek(c: Career) {
        if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); return }
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
        sim.simToEnd()
        SeasonEngine.finishUserGame(c, sim)
    }

    /** One step of the calendar: a week, the season review, or one offseason step. */
    private fun step(c: Career) {
        when {
            c.phase == SeasonPhase.OFFSEASON -> SeasonEngine.advanceOffseason(c)
            c.phase == SeasonPhase.REVIEW -> {
                if (c.history.none { it.season == c.season }) SeasonEngine.reviewSeason(c)
                SeasonEngine.beginOffseason(c, null)
            }
            else -> playWeek(c)
        }
    }

    /** Plays on until the season after [season] has started (its offseason done), with a save and load every few steps. */
    private fun playThroughNextOffseason(start: Career, season: Int): Career {
        var c = start
        var guard = 0
        while (!(c.season > season && c.phase == SeasonPhase.REGULAR) && guard++ < 120) {
            step(c)
            if (guard % 6 == 0) c = SaveCodec.decode(SaveCodec.encode(c))
        }
        assertTrue(c.season > season && c.phase == SeasonPhase.REGULAR, "reached the next season (at ${c.season} ${c.phase} ${c.offseasonStep} week ${c.week})")
        assertTrue(c.roster.size in 70..110, "roster ${c.roster.size}")
        assertEquals(c.roster.size, c.roster.map { it.id }.toSet().size, "no duplicate player ids")
        return c
    }

    private fun encodeWithCache(c: Career, on: Boolean): String {
        val was = CompactPlayers.cacheEnabled
        CompactPlayers.cacheEnabled = on
        try { return SaveCodec.encode(c) } finally { CompactPlayers.cacheEnabled = was }
    }

    // ---------- 1. cached roster packing ----------

    @Test
    fun cachedRosterPackingWritesExactlyTheSameBytesAllSeason() {
        CompactPlayers.clearCache()
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "tulane", Role.HC, Difficulty.NO_FIRING, 31L)
        val start = c.season
        var steps = 0
        var hitsSeen = 0
        while (!(c.season > start && c.phase == SeasonPhase.REGULAR) && steps++ < 120) {
            step(c)
            val before = CompactPlayers.cacheHits
            val cached = encodeWithCache(c, true)
            hitsSeen += CompactPlayers.cacheHits - before
            val plain = encodeWithCache(c, false)
            assertEquals(plain, cached, "save after step $steps (${c.season} ${c.phase} ${c.offseasonStep} week ${c.week}) matches packing every roster afresh")
            // And a second save in a row, now served from the cache, is the same too.
            assertEquals(plain, encodeWithCache(c, true))
        }
        assertTrue(c.season > start, "played a full season and offseason")
        assertTrue(hitsSeen > 0, "the cache was used")
        assertTrue(CompactPlayers.cacheSize() <= 400, "cache stays bounded (${CompactPlayers.cacheSize()})")
        // A loaded save written again is unchanged, with and without the cache.
        val text = encodeWithCache(c, true)
        assertEquals(text, encodeWithCache(SaveCodec.decode(text), true))
        assertEquals(text, encodeWithCache(SaveCodec.decode(text), false))
    }

    @Test
    fun unchangedRostersAreNotPackedAgain() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "tulane", Role.HC, Difficulty.NO_FIRING, 5L)
        SaveCodec.encode(c) // builds the computer rosters the first time they are needed
        CompactPlayers.clearCache()
        val rosters = c.league.programs.values.sumOf { (if (it.players.isNotEmpty()) 1 else 0) + (if (it.signees.isNotEmpty()) 1 else 0) }
        assertTrue(rosters > 100, "computer rosters in the league ($rosters)")
        val cold = SaveCodec.encode(c)
        assertEquals(0, CompactPlayers.cacheHits, "first save packs every roster")
        val warm = SaveCodec.encode(c)
        assertEquals(cold, warm)
        assertTrue(CompactPlayers.cacheHits >= rosters, "second save reuses every unchanged roster (${CompactPlayers.cacheHits} of $rosters)")
        // A change to one computer player is written, not served stale from the cache.
        val program = c.league.programs.values.first { it.players.isNotEmpty() }
        val old = program.players.first()
        val p = old.copy(ratings = old.ratings.copy(speed = if (old.ratings.speed > 60) old.ratings.speed - 10 else old.ratings.speed + 10))
        program.players = listOf(p) + program.players.drop(1)
        val changed = SaveCodec.encode(c)
        assertTrue(changed != warm, "changed player is saved")
        assertEquals(encodeWithCache(c, false), changed)
        val back = SaveCodec.decode(changed)
        val id = c.league.programs.entries.first { it.value === program }.key
        assertEquals(p.ratings.speed, back.league.programs[id]!!.players.first().ratings.speed)
    }

    /** Opt-in timing table for the report: QA_ENCODE_TIMES=1. */
    @Test
    fun encodeTimes() {
        if (System.getenv("QA_ENCODE_TIMES") == null) return
        fun table(label: String, c: Career) {
            repeat(5) { encodeWithCache(c, false); encodeWithCache(c, true) }
            val plain = (1..20).map { val t = System.nanoTime(); encodeWithCache(c, false); (System.nanoTime() - t) / 1e6 }.sorted()
            val cached = (1..20).map { val t = System.nanoTime(); encodeWithCache(c, true); (System.nanoTime() - t) / 1e6 }.sorted()
            println("ENCODE $label bytes=${SaveCodec.encode(c).length} uncached median=${"%.1f".format(plain[10])} min=${"%.1f".format(plain[0])} ms; cached median=${"%.1f".format(cached[10])} min=${"%.1f".format(cached[0])} ms")
        }
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "tulane", Role.HC, Difficulty.NO_FIRING, 5L)
        table("fresh career", c)
        val start = c.season
        var guard = 0
        while (c.season < start + 3 && guard++ < 400) step(c)
        table("3 seasons in (${c.season} ${c.phase} week ${c.week})", c)
    }

    // ---------- 2. genuine version-48 fixtures ----------

    private fun fixture(name: String): String = javaClass.classLoader!!.getResource("saves/$name")!!.readText()

    private fun assertResavesTheSame(text: String) {
        val e1 = SaveCodec.encode(SaveCodec.decode(text))
        val e2 = SaveCodec.encode(SaveCodec.decode(e1))
        assertEquals(e1, e2, "a loaded fixture saves the same twice")
    }

    /** Head coach, offseason after the second season, sitting on the transfer portal step. */
    private fun makeOffseasonHc(): Career {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "mississippi-state", Role.HC, Difficulty.NO_FIRING, 4801L)
        val start = c.season
        var guard = 0
        while (!(c.season == start + 1 && c.phase == SeasonPhase.OFFSEASON && c.offseasonStep == OffseasonStep.PORTAL) && guard++ < 200) step(c)
        assertEquals(OffseasonStep.PORTAL, c.offseasonStep)
        // What a head coach does from the office: the AD and ticket office opened, a home-and-home signed.
        AthleticDirectors.state(c)
        Tickets.state(c)
        val season = c.season + 4
        val opp = FutureSchedule.candidates(c, FutureKind.HOME_AND_HOME, season).first { it.second == null }.first
        val p = Proposal(FutureKind.HOME_AND_HOME, opp, season)
        assertNull(FutureSchedule.check(c, p))
        FutureSchedule.book(c, p)
        return c
    }

    /** Offensive coordinator at the start of bowl week. */
    private fun makeBowlWeekOc(): Career {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "ohio-state", Role.OC, Difficulty.NO_FIRING, 4802L)
        var guard = 0
        while (!BowlSeason.inBowlWeek(c) && c.phase != SeasonPhase.REVIEW && guard++ < 40) step(c)
        assertTrue(BowlSeason.inBowlWeek(c), "reached bowl week (${c.phase} week ${c.week})")
        return c
    }

    private fun input(g: GameSim, r: Random) {
        when (g.pending()) {
            is Pending.OffenseCall -> g.submitOffense(listOf("mesh", "four_verts", "slants", "inside_zone", "power_o").random(r), r.nextBoolean(), Tempo.entries.random(r), 8)
            is Pending.DefenseCall -> g.submitDefense(listOf("c3_sky", "c1_press", "c2_zone", "c0_blitz").random(r), 8)
            is Pending.FourthDown -> g.decideFourth(listOf(FourthDownChoice.GO, FourthDownChoice.PUNT, FourthDownChoice.FIELD_GOAL).random(r))
            is Pending.Pat -> g.decidePat(if (r.nextInt(4) == 0) PatChoice.TWO else PatChoice.KICK)
            is Pending.Kickoff -> g.decideKickoff(KickoffChoice.entries.random(r))
            is Pending.PuntReturn -> g.decideReturn(ReturnCall.forPunt.random(r))
            is Pending.KickReturn -> g.decideReturn(ReturnCall.forKickoff.random(r))
            is Pending.IceKicker -> g.decideIce(r.nextBoolean())
            else -> g.simNext(false)
        }
    }

    /** Head coach in a live full game, saved mid-game with a timeout and a fourth-down call among the inputs. */
    private fun makeMidGame(): Career {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, 4803L)
        repeat(3) { playWeek(c) }
        while (c.userGameThisWeek() == null) SeasonEngine.endWeek(c)
        SeasonEngine.prepareForGame(c)
        val sim = SeasonEngine.startLiveGame(c, PlayMode.FULL, true, true)
        val mine = if (c.userGameThisWeek()!!.homeId == c.userTeamId) TeamSide.HOME else TeamSide.AWAY
        val r = Random(4803L)
        var n = 0
        fun has(kind: Int) = sim.actions.any { it.kind == kind }
        while (!sim.isOver && n++ < 600) {
            if (!has(GameAction.TIMEOUT) && sim.actions.size > 20 && sim.pending() is Pending.OffenseCall) sim.callTimeout(mine)
            input(sim, r)
            SeasonEngine.recordLiveGame(c, sim)
            if (sim.actions.size >= 60 && has(GameAction.TIMEOUT) && has(GameAction.FOURTH)) break
        }
        assertTrue(!sim.isOver, "game still going")
        return c
    }

    /** Opt-in: WRITE_SAVE_FIXTURE_V48=1 rewrites the three version-48 fixtures from the current code. */
    @Test
    fun writeVersion48Fixtures() {
        if (System.getenv("WRITE_SAVE_FIXTURE_V48") == null) return
        val dir = File("src/test/resources/saves")
        File(dir, "v48-offseason-hc.json").writeText(SaveCodec.encode(makeOffseasonHc()))
        File(dir, "v48-bowl-week-oc.json").writeText(SaveCodec.encode(makeBowlWeekOc()))
        File(dir, "v48-mid-game.json").writeText(SaveCodec.encode(makeMidGame()))
    }

    @Test
    fun version48OffseasonHeadCoachFixtureLoadsAndPlaysOn() {
        val text = fixture("v48-offseason-hc.json")
        assertResavesTheSame(text)
        val c = SaveCodec.decode(text)
        assertEquals(48, Json.parseToJsonElement(text).let { (it as JsonObject)["saveVersion"].toString().toInt() })
        assertEquals(Role.HC, c.role)
        assertEquals(SeasonPhase.OFFSEASON, c.phase)
        assertEquals(OffseasonStep.PORTAL, c.offseasonStep)
        assertEquals(2, c.history.size, "two seasons played")
        assertTrue(c.staff.isNotEmpty(), "coaching staff")
        assertTrue(c.positionCoaches.isNotEmpty(), "position coaches")
        assertNotNull(c.ad, "athletic director")
        assertTrue(c.tickets.season > 0 && c.tickets.seasonTickets > 0, "ticket office")
        assertTrue(c.future.games.any { it.bookedBy == c.userTeamId }, "a future game the head coach signed")
        val rec = assertNotNull(c.recruiting, "recruiting cycle")
        assertTrue(rec.boosters.isNotEmpty(), "boosters")
        assertTrue(rec.prospects.any { it.transfer }, "portal players")
        assertTrue(c.league.programs.size > 100 && c.league.programs.values.count { it.players.isNotEmpty() } > 100, "computer rosters")
        assertTrue(c.coaches.coaches.isNotEmpty(), "rival coaches")
        assertTrue(c.coachLog.games.isNotEmpty(), "coach log")
        playThroughNextOffseason(c, c.season + 1)
    }

    @Test
    fun version48BowlWeekCoordinatorFixtureLoadsAndPlaysOn() {
        val text = fixture("v48-bowl-week-oc.json")
        assertResavesTheSame(text)
        val c = SaveCodec.decode(text)
        assertEquals(Role.OC, c.role)
        assertEquals(SeasonPhase.POSTSEASON, c.phase)
        assertTrue(BowlSeason.inBowlWeek(c), "still bowl week")
        val bowl = assertNotNull(BowlSeason.state(c))
        assertTrue(bowl.gameLabel.isNotEmpty(), "your bowl")
        assertNotNull(c.userGameThisWeek(), "the bowl game is on the schedule")
        assertTrue(c.honors.toString().isNotEmpty() && c.committee.toString().isNotEmpty())
        assertTrue(c.history.isEmpty(), "first season, not yet reviewed")
        playThroughNextOffseason(c, c.season)
    }

    @Test
    fun version48MidGameFixtureResumesOrIsSetAside() {
        val text = fixture("v48-mid-game.json")
        assertResavesTheSame(text)
        val c = SaveCodec.decode(text)
        val log = assertNotNull(c.liveGame, "a game in progress")
        assertTrue(log.actions.size >= 40, "inputs ${log.actions.size}")
        assertTrue(log.actions.any { it.kind == GameAction.TIMEOUT }, "a timeout")
        assertTrue(log.actions.any { it.kind == GameAction.FOURTH }, "a fourth-down call")
        val sameRules = log.rules == GameSim.RULES_VERSION && log.teams == SeasonEngine.TEAM_RULES
        val week = c.week
        val sim = SeasonEngine.resumeLiveGame(c)
        if (sameRules) {
            // Same rules: the game picks up where it was saved and can be finished.
            assertNotNull(sim, "game resumes")
            assertEquals(log.actions.size, sim.actions.size)
            assertTrue(!sim.isOver)
            val r = Random(9)
            var n = 0
            while (!sim.isOver && n++ < 4000) input(sim, r)
            assertTrue(sim.isOver)
            SeasonEngine.recordLiveGame(c, sim)
            SeasonEngine.finishUserGame(c, sim)
        } else {
            // Older game rules: the unfinished game is set aside and the week's game can be played again from kickoff.
            assertNull(sim, "an unfinished game from older rules is not replayed")
            assertNull(c.liveGame, "and is set aside")
            assertEquals(week, c.week)
            assertNotNull(c.userGameThisWeek(), "this week's game can be played again")
            SeasonEngine.prepareForGame(c)
            val again = SeasonEngine.startLiveGame(c, PlayMode.QUICK_SIM, true, true)
            again.simToEnd()
            SeasonEngine.finishUserGame(c, again)
        }
        assertTrue(c.week > week || c.phase != SeasonPhase.REGULAR, "the week moved on")
        playThroughNextOffseason(c, c.season)
    }

    // ---------- 4. the save encoder never throws ----------

    private fun badNumbers(e: JsonElement, path: String, out: MutableList<String>) {
        when (e) {
            is JsonObject -> e.forEach { (k, v) -> badNumbers(v, "$path.$k", out) }
            is JsonArray -> e.forEachIndexed { i, v -> badNumbers(v, "$path[$i]", out) }
            is JsonPrimitive -> if (!e.isString) {
                val s = e.content
                if (s == "NaN" || s.contains("Infinity")) out += "$path=$s"
                else if (s != "true" && s != "false" && s != "null") s.toDoubleOrNull()?.let { if (!it.isFinite()) out += "$path=$s" }
            }
        }
    }

    @Test
    fun saveEncodeNeverThrowsAcrossTwoFuzzedSeasons() {
        val problems = mutableListOf<String>()
        for ((team, role, seed) in listOf(Triple("akron", Role.HC, 61L), Triple("lsu", Role.DC, 62L))) {
            val r = Random(seed)
            var c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NORMAL, seed)
            val start = c.season
            var guard = 0
            fun check(where: String) {
                val text = try { SaveCodec.encode(c) } catch (e: Throwable) { problems += "$team $where: encode threw ${e::class.simpleName}: ${e.message?.take(160)}"; return }
                val bad = mutableListOf<String>()
                badNumbers(Json.parseToJsonElement(text), "", bad)
                if (bad.isNotEmpty()) problems += "$team $where: ${bad.take(5)}"
                if (r.nextInt(4) == 0) c = SaveCodec.decode(text)
            }
            while (c.season < start + 2 && guard++ < 300 && !c.fired) {
                val where = "${c.season} ${c.phase} ${c.offseasonStep} week ${c.week}"
                if ((c.phase == SeasonPhase.REGULAR || c.phase == SeasonPhase.CONF_CHAMP || c.phase == SeasonPhase.POSTSEASON) && c.userGameThisWeek() != null) {
                    SeasonEngine.prepareForGame(c)
                    check("$where before kickoff")
                    if (r.nextInt(3) == 0) {
                        // A live game with random calls, saved every few snaps the way the app does.
                        val sim = SeasonEngine.startLiveGame(c, if (r.nextBoolean()) PlayMode.FULL else PlayMode.KEY_MOMENTS, role == Role.HC, role == Role.HC)
                        var n = 0
                        while (!sim.isOver && n++ < 3000) {
                            input(sim, r)
                            if (n % 25 == 0) { SeasonEngine.recordLiveGame(c, sim); check("$where mid-game snap $n") }
                        }
                        SeasonEngine.recordLiveGame(c, sim)
                        SeasonEngine.finishUserGame(c, sim)
                    } else {
                        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
                        sim.simToEnd()
                        SeasonEngine.finishUserGame(c, sim)
                    }
                } else step(c)
                check("after $where")
            }
            println("$team $role: fuzzed to ${c.season} ${c.phase}, fired=${c.fired}")
        }
        assertTrue(problems.isEmpty(), problems.joinToString("\n"))
    }
}
