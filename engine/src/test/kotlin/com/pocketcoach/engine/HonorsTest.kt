package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Award
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Honors
import com.pocketcoach.engine.season.NationalStats
import com.pocketcoach.engine.season.RecordMark
import com.pocketcoach.engine.season.RecordScope
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.Stat
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HonorsTest {
    private val pack = DataPackLoader.load()

    private fun playSeason(c: Career) {
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 40) {
            if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); continue }
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
        SeasonEngine.reviewSeason(c)
    }

    @Test
    fun realHistoryShipsInTheDataPack() {
        val h = Honors.history
        assertTrue(h.heisman.size >= 90, "heisman winners: ${h.heisman.size}")
        assertEquals("Fernando Mendoza", h.heisman.first { it.year == 2025 }.name)
        assertEquals(5967, Honors.realNational(RecordScope.SEASON, Stat.PASS_YDS)!!.value)
        // Every Heisman school in FBS maps to a team in the pack.
        h.heisman.filter { it.teamId.isNotBlank() }.forEach { w -> assertTrue(pack.teams.any { it.id == w.teamId }, w.school) }
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "ohio-state", Role.HC, Difficulty.NORMAL, 3)
        val ring = Honors.ringFor(c, "ohio-state")
        assertTrue(ring.any { it.name == "Archie Griffin" && "twice" in it.reason }, ring.joinToString { it.name })
    }

    @Test
    fun aSeasonHandsOutAwardsAndFillsRecordBooks() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NO_FIRING, 77)
        playSeason(c)
        val season = Honors.season(c, c.season)
        assertNotNull(season, "awards for the season")
        Award.entries.forEach { a -> assertTrue(season.awards.any { it.award == a }, "missing ${a.label}") }
        assertEquals(10, season.heisman.size)
        assertTrue(season.allAmerica.count { it.team == 1 } == 25, "first team size ${season.allAmerica.count { it.team == 1 }}")
        assertTrue(season.conferences.size >= 9)
        assertTrue(season.leaders.isNotEmpty())

        // Simulated box scores (every game the user isn't in) give leaders like real college football.
        val t = NationalStats.table(c)
        fun lead(s: Stat) = t.rows.values.filter { it.teamId != c.userTeamId }.maxOf { it[s] }
        val passLeader = lead(Stat.PASS_YDS)
        val rushLeader = lead(Stat.RUSH_YDS)
        val recLeader = lead(Stat.REC_YDS)
        val sackLeader = lead(Stat.SACKS)
        val tackleLeader = lead(Stat.TACKLES)
        println("Leaders: pass $passLeader rush $rushLeader rec $recLeader sacks $sackLeader tackles $tackleLeader")
        println("Heisman: " + season.heisman.take(4).joinToString { "${it.who.name} ${it.who.pos} ${c.info(it.who.teamId).abbr} ${it.points} (${it.who.line})" })
        assertTrue(passLeader in 3500..6200, "pass $passLeader")
        assertTrue(rushLeader in 1300..2700, "rush $rushLeader")
        assertTrue(recLeader in 1100..2100, "rec $recLeader")
        assertTrue(sackLeader in 9..25, "sacks $sackLeader")
        assertTrue(tackleLeader in 90..200, "tackles $tackleLeader")

        val st = Honors.state(c)
        assertTrue(st.records.any { it.book == "texas" && it.scope == RecordScope.SEASON }, "school book filled")
        // Real national records still stand after one season (they're hard to beat).
        val fbs = Honors.book(c, RecordMark.FBS, RecordScope.CAREER)
        assertTrue(fbs.first { it.label == Stat.REC_YDS.label }.real)
        // The user's real box scores are kept through the review, so the stat tables don't change after the awards.
        assertTrue(st.userLines.isNotEmpty(), "game lines kept until next season")
        assertEquals(c.season, st.linesSeason)
        assertTrue(st.legacies.isNotEmpty())
    }

    @Test
    fun honorsSurviveSavingAndTheSaveStaysSmall() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "georgia", Role.OC, Difficulty.NO_FIRING, 5)
        playSeason(c)
        SeasonEngine.runOffseason(c, null)
        playSeason(c)
        val text = SaveCodec.encode(c)
        println("Save size after 2 seasons: ${text.length / 1024} KB, records ${c.honors.records.size}, legacies ${c.honors.legacies.size}")
        val h = com.pocketcoach.engine.save.SaveCodec.encode(c).length
        val json = kotlinx.serialization.json.Json { encodeDefaults = true; allowStructuredMapKeys = true }
        println("honors ${json.encodeToString(com.pocketcoach.engine.season.HonorsState.serializer(), c.honors).length / 1024} KB; records ${json.encodeToString(kotlinx.serialization.builtins.ListSerializer(RecordMark.serializer()), c.honors.records).length / 1024} KB; legacies ${json.encodeToString(kotlinx.serialization.builtins.ListSerializer(com.pocketcoach.engine.season.Legacy.serializer()), c.honors.legacies).length / 1024} KB; seasons ${json.encodeToString(kotlinx.serialization.builtins.ListSerializer(com.pocketcoach.engine.season.SeasonHonors.serializer()), c.honors.seasons).length / 1024} KB")
        println("league ${json.encodeToString(com.pocketcoach.engine.season.LeagueState.serializer(), c.league).length / 1024} KB; recruiting ${c.recruiting?.let { json.encodeToString(com.pocketcoach.engine.season.RecruitingState.serializer(), it).length / 1024 }} KB; pros ${json.encodeToString(com.pocketcoach.engine.season.ProState.serializer(), c.pros).length / 1024} KB")
        println("coaches ${json.encodeToString(com.pocketcoach.engine.season.CoachLeagueState.serializer(), c.coaches).length / 1024} KB")
        // Main sits at about 2.49 MB here; any rule change shifts the simulated results (and so the honors and
        // records kept) by roughly 1%, so the cap leaves that much room. A real size problem is far bigger.
        // The fan feed adds about 13 KB (60 posts).
        // Every computer head coach's resume and feud (about 25 KB) joined in version 30.
        assertTrue(text.length < 2_600_000, "save ${text.length}")
        val back = SaveCodec.decode(text)
        assertEquals(c.honors.seasons.size, back.honors.seasons.size)
        assertEquals(c.honors.records.size, back.honors.records.size)
        assertEquals(2, back.honors.seasons.size)
    }
}

class HonorsSaveMigrationTest {
    /** A real version 10 save (mid-season, week 9, written by the game before awards existed) loads and finishes the season with awards. */
    @Test
    fun previousVersionSaveLoadsAndGetsAwards() {
        val text = javaClass.classLoader!!.getResource("saves/v10.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertEquals("oregon", c.userTeamId)
        assertTrue(c.honors.seasons.isEmpty())
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 40) {
            if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); continue }
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
        SeasonEngine.reviewSeason(c)
        val s = Honors.season(c, c.season)
        assertNotNull(s)
        assertTrue(s.awards.any { it.award == Award.HEISMAN })
        // Weeks played before the update still count (their box scores are rebuilt from the scores).
        assertTrue(NationalStats.table(c).rows.isNotEmpty())
    }
}
