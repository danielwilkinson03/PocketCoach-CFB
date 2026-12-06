package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.sim.Clip
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.GameEvent
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PatChoice
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayKind
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.PlayType
import com.pocketcoach.engine.sim.Tempo
import com.pocketcoach.engine.sim.TeamSide
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Instant replay, highlights, the box score and the drive chart. */
class ReplayTest {
    private val pack = DataPackLoader.load()

    private fun career(team: String = "texas") = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, Role.HC, Difficulty.NORMAL, 99).also {
        while (it.userGameThisWeek() == null) SeasonEngine.endWeek(it)
    }

    /** Plays a whole game the way the screen does: user calls both sides with a rotation of plays. */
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

    @Test
    fun everySnapIsRecordedAndDrawingNeverChangesTheGame() {
        val c = career()
        SeasonEngine.prepareForGame(c)
        val base = SeasonEngine.gameSetup(c, PlayMode.FULL, true, true)
        val t0 = System.nanoTime()
        val a = GameSim(base).also { playFull(it) }
        val ms = (System.nanoTime() - t0) / 1e6
        val b = GameSim(base.copy(recordAnims = false)).also { playFull(it) }
        assertEquals(a.homeScore to a.awayScore, b.homeScore to b.awayScore)
        assertEquals(a.plays.size, b.plays.size)
        val scrimmage = a.plays.filter { it.kind == PlayKind.SCRIMMAGE }
        assertTrue(scrimmage.size > 100, "snaps: ${scrimmage.size}")
        // Fake punts and field goals, kneel-downs and spikes are told in words, not drawn.
        val told = { t: String -> t.startsWith("FAKE") || "takes a knee" in t || "spikes it" in t }
        assertTrue(scrimmage.filter { !told(it.text) }.all { it.canReplay }, "every scrimmage play can be replayed: " + scrimmage.filter { !it.canReplay && !told(it.text) }.map { it.text })
        println("Full game with every play drawn: ${"%.0f".format(ms)} ms, ${scrimmage.size} snaps")

        // Replaying the saved inputs draws the same dots.
        val again = GameSim.replay(base, a.actions)
        val i = scrimmage[scrimmage.size / 2].index
        assertEquals(a.plays[i].anim!!.ball, again.plays[i].anim!!.ball)
    }

    @Test
    fun boxScoreAndDriveChartAddUp() {
        val c = career("ohio-state")
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.FULL, true, true))
        playFull(sim)
        for (side in TeamSide.entries) {
            assertEquals(sim.score(side), sim.pointsByPeriod(side).sum(), "quarter scores add up for $side")
            val st = sim.stats(side)
            assertTrue(st.thirdConv <= st.thirdAtt && st.thirdAtt > 0)
            assertTrue(st.passComp <= st.passAtt)
        }
        assertTrue(sim.drives.size >= 15, "drives: ${sim.drives.size}")
        assertTrue(sim.drives.none { it.open }, "every drive has a result")
        val tdEvents = sim.plays.count { GameEvent.TOUCHDOWN in it.events }
        val tdDrives = sim.drives.count { it.result == "Touchdown" || it.result == "Defensive touchdown" }
        assertEquals(tdEvents, tdDrives, sim.drives.joinToString { it.result })
        sim.drives.filter { it.result == "Touchdown" }.forEach { assertEquals(100, it.endBallOn) }
        val top = sim.possessionSeconds(TeamSide.HOME) + sim.possessionSeconds(TeamSide.AWAY)
        assertTrue(top in 3000..3600 || sim.overtime > 0, "time of possession $top")
        // Every play belongs to a drive, and plays are in drive order.
        val withDrive = sim.plays.filter { it.kind == PlayKind.SCRIMMAGE }
        assertTrue(withDrive.all { it.drive >= 0 })
        assertEquals(withDrive.map { it.drive }, withDrive.map { it.drive }.sorted())
        val hl = sim.highlights()
        assertTrue(hl.isNotEmpty())
        assertEquals(hl.map { it.highlightScore }, hl.map { it.highlightScore }.sortedDescending())
    }

    @Test
    fun clipsPackSmallAndUnpackToTheSamePlay() {
        val c = career()
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.FULL, true, true))
        playFull(sim)
        val r = sim.highlights(1).first()
        val clip = Clip.of(r, sim, 2026, 1, "test", true, 1L)!!
        val back = clip.toAnim()
        val a = r.anim!!
        assertEquals(a.tracks.size, back.tracks.size)
        a.tracks.zip(back.tracks).forEach { (x, y) ->
            x.points.zip(y.points).forEach { (p, q) -> assertTrue(abs(p.x - q.x) <= 0.051f && abs(p.y - q.y) <= 0.051f) }
        }
        val json = kotlinx.serialization.json.Json.encodeToString(Clip.serializer(), clip)
        assertTrue(json.length < 40_000, "clip size ${json.length}")
        println("Clip: ${clip.title} (${json.length} bytes)")
    }

    @Test
    fun topFivePlaysAndStarredHighlightsAreSaved() {
        val c = career()
        SeasonEngine.prepareForGame(c)
        val sim = SeasonEngine.startLiveGame(c, PlayMode.FULL, true, true)
        playFull(sim)
        val t0 = System.nanoTime()
        SeasonEngine.finishUserGame(c, sim)
        println("Week wrap-up with Top 5: ${(System.nanoTime() - t0) / 1_000_000} ms")
        assertTrue(c.topPlays.size in 3..5, "top plays: ${c.topPlays.size}")
        assertEquals(c.topPlays.map { it.score }, c.topPlays.map { it.score }.sortedDescending())
        assertTrue(c.topPlaysLabel.isNotEmpty())
        c.topPlays.forEach { println("  ${it.score} ${it.title} | ${it.game} | ${it.text}") }

        assertTrue(SeasonEngine.saveHighlight(c, c.topPlays.first()))
        assertFalse(SeasonEngine.saveHighlight(c, c.topPlays.first()), "can't star twice")
        val back = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(1, back.savedHighlights.size)
        assertEquals(c.topPlays.map { it.title }, back.topPlays.map { it.title })
        assertEquals(c.topPlays.first().toAnim().ball, back.savedHighlights.first().toAnim().ball)
    }

    /** Saves must survive app updates: a version 2 save (with a game in progress from older rules) loads and plays on. */
    @Test
    fun oldVersionTwoSaveStillLoadsAndPlays() {
        val text = javaClass.classLoader!!.getResource("saves/v2-live-game-oregon.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertEquals("oregon", c.userTeamId)
        assertTrue(c.savedHighlights.isEmpty() && c.topPlays.isEmpty())
        // A game in progress from older game rules is set aside; the week's game starts fresh.
        if (SeasonEngine.resumeLiveGame(c) == null) {
            SeasonEngine.prepareForGame(c)
            val sim = SeasonEngine.startLiveGame(c, PlayMode.FULL, true, true)
            playFull(sim)
            SeasonEngine.finishUserGame(c, sim)
        } else {
            val sim = SeasonEngine.resumeLiveGame(c)!!
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
        assertEquals(4, c.week)
        assertTrue(c.topPlays.isNotEmpty())
    }
}
