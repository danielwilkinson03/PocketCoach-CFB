package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.Scrapbook
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.PatChoice
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.Tempo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScrapbookTest {
    private val pack = DataPackLoader.load()

    /** Plays a game snap by snap like the screen does (so plays keep their dots). */
    private fun playFull(sim: GameSim) {
        var n = 0
        while (!sim.isOver && n++ < 1500) {
            when (sim.pending()) {
                is Pending.OffenseCall -> sim.submitOffense(listOf("inside_zone", "mesh", "four_verts", "smash", "power_o", "pa_post")[n % 6], n % 2 == 0, Tempo.NORMAL, 10)
                is Pending.DefenseCall -> sim.submitDefense(listOf("c3_sky", "c1_press", "c2_zone", "c0_blitz")[n % 4], 8)
                is Pending.FourthDown -> sim.decideFourth(if (sim.ballOn > 60) FourthDownChoice.FIELD_GOAL else FourthDownChoice.PUNT)
                is Pending.Pat -> sim.decidePat(PatChoice.KICK)
                else -> sim.simNext(false)
            }
        }
    }

    /** Plays the first [fullGames] user games snap by snap and quick-sims the rest, then reviews the season. */
    private fun playSeason(c: Career, fullGames: Int = 0) {
        var guard = 0
        var played = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 40) {
            if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); continue }
            SeasonEngine.prepareForGame(c)
            val full = played++ < fullGames
            val sim = GameSim(SeasonEngine.gameSetup(c, if (full) PlayMode.FULL else PlayMode.QUICK_SIM, true, true))
            if (full) playFull(sim) else sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
        SeasonEngine.reviewSeason(c)
    }

    @Test
    fun aSeasonWritesAYearbookPage() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "georgia", Role.HC, Difficulty.NO_FIRING, 21)
        playSeason(c, fullGames = 3)
        val page = Scrapbook.page(c, c.season)
        assertNotNull(page)
        assertFalse(page.partial)
        assertEquals(c.userSeason.record, page.record)
        assertEquals(c.gamesFor(c.userTeamId).count { it.played }, page.games.size)
        assertEquals(page.wins, page.games.count { it.won })
        assertTrue(page.headline.isNotBlank() && page.story.isNotBlank())
        assertTrue(page.stars.isNotEmpty(), "stars")
        assertTrue(page.bestWins.size == minOf(3, page.games.count { it.won && it.oppId != "fcs" }))
        val sig = assertNotNull(page.signature, "signature play")
        assertEquals(c.season, sig.season)
        assertTrue(sig.offenseId == c.userTeamId || sig.defenseId == c.userTeamId)
        println("${page.season} ${page.headline}: ${page.story}")
        println("Best wins: ${page.bestWins}")
        println("Stars: ${page.stars.joinToString { "${it.name} ${it.pos} ${it.line} ${it.honors}" }}")
        println("Awards: ${page.awards} Trophies: ${page.trophies} Records: ${page.records.take(3)}")
        println("Signature: ${sig.title} (${sig.game})")
        // Reviewing twice never writes a second page; the season's play is cleared for next year.
        SeasonEngine.reviewSeason(c)
        assertEquals(1, c.yearbook.pages.size)
        assertNull(c.yearbook.bestPlay)

        // The page survives a save and load, and the scrapbook adds it up.
        val loaded = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(page.signature!!.paths, Scrapbook.page(loaded, c.season)!!.signature!!.paths)
        val back = Scrapbook.page(loaded, c.season)!!
        assertEquals(page.games.map { "${it.week} ${it.opponent} ${it.score} ${it.label} ${it.oppRank} ${it.oppRecord} ${it.rivalry} ${it.home} ${it.neutral}" },
            back.games.map { "${it.week} ${it.opponent} ${it.score} ${it.label} ${it.oppRank} ${it.oppRecord} ${it.rivalry} ${it.home} ${it.neutral}" })
        assertEquals(page.stars.map { "${it.name} ${it.pos} ${it.year} ${it.line} ${it.honors}" }, back.stars.map { "${it.name} ${it.pos} ${it.year} ${it.line} ${it.honors}" })
        val cover = Scrapbook.cover(loaded)
        assertEquals(1, cover.seasons)
        assertEquals(page.wins, cover.wins)
        val ms = Scrapbook.milestones(loaded)
        assertTrue(ms.any { it.title.startsWith("First season at") }, ms.joinToString { it.title })
        if (page.wins > 0) assertTrue(ms.any { it.title == "First win" })
    }

    @Test
    fun quickSimSeasonsStillGetAPage() {
        // Quick-simmed games keep no dots, so there is no signature play, but the page is complete otherwise.
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "tulane", Role.OC, Difficulty.NO_FIRING, 5)
        playSeason(c)
        val page = assertNotNull(Scrapbook.page(c, c.season))
        assertEquals(c.userSeason.record, page.record)
        assertNull(page.signature)
        assertTrue(page.stars.isNotEmpty())
    }

    @Test
    fun oldSavesGetPagesForSeasonsAlreadyPlayed() {
        // A save from version 29 (before the yearbook) with one finished season in its history.
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "oregon", Role.HC, Difficulty.NO_FIRING, 9)
        playSeason(c)
        val obj = Json.parseToJsonElement(SaveCodec.encode(c)).jsonObject
        val v29 = JsonObject(obj - "yearbook" + ("saveVersion" to JsonPrimitive(29))).toString()
        val old = SaveCodec.decode(v29)
        assertEquals(Career.CURRENT_SAVE_VERSION, old.saveVersion)
        assertTrue(old.yearbook.pages.isEmpty())
        val page = assertNotNull(Scrapbook.page(old, c.season))
        assertTrue(page.partial)
        assertEquals(c.userSeason.record, page.record)
        assertEquals(Scrapbook.page(c, c.season)!!.awards, page.awards)

        // The real version 12 save fixture loads and writes a full page at its next season review.
        val text = javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText()
        val f = SaveCodec.decode(text)
        assertTrue(Scrapbook.pages(f).isEmpty())
        playSeason(f)
        assertFalse(Scrapbook.page(f, f.season)!!.partial)
    }
}
