package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.FilmQuestion
import com.pocketcoach.engine.season.OpponentFilm
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.TodoTarget
import com.pocketcoach.engine.season.WeekTodo
import com.pocketcoach.engine.sim.FilmReads
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.TeamSide
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The opponent film room: clips from real habits, easy questions, and a small, real edge on game day. */
class OpponentFilmTest {
    private val pack = DataPackLoader.load()
    private fun career(role: Role = Role.HC, team: String = "tulane", seed: Long = 7) =
        SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NORMAL, seed)

    /** Week with a game for the user (week 0 may be a bye for some schools). */
    private fun gameWeek(c: Career): Career {
        while (c.userGameThisWeek() == null) c.week++
        return c
    }

    @Test
    fun clipsFollowTheRoleAndAreWellFormed() {
        for ((role, off, def) in listOf(Triple(Role.HC, 3, 3), Triple(Role.OC, 0, 6), Triple(Role.DC, 6, 0))) {
            val c = gameWeek(career(role))
            val clips = OpponentFilm.clips(c)
            assertEquals(OpponentFilm.CLIPS, clips.size, "$role")
            assertEquals(off, clips.count { it.theirOffense }, "$role offense clips")
            assertEquals(def, clips.count { !it.theirOffense }, "$role defense clips")
            for (clip in clips) {
                assertTrue(clip.correct in clip.options.indices, clip.prompt)
                assertEquals(clip.options.size, clip.options.toSet().size, "duplicate option: ${clip.options}")
                assertEquals(22, clip.dots.size)
                assertTrue(clip.reveal.isNotEmpty() && clip.habit.isNotBlank())
                if (clip.theirOffense) assertTrue(clip.concept != null && clip.call == null)
                else assertTrue(clip.call != null && clip.concept == null && clip.defPlayId != null)
                // The safeties answer matches the picture: deep defenders 12+ yards off the ball.
                if (clip.question == FilmQuestion.SAFETIES) {
                    val deep = clip.dots.count { !it.offense && it.at.y >= 12f }
                    assertEquals(clip.correct, deep, "safety count")
                }
            }
            // Same week, same film.
            assertEquals(clips.map { it.prompt to it.correct }, OpponentFilm.clips(SaveCodec.decode(SaveCodec.encode(c))).map { it.prompt to it.correct })
        }
    }

    @Test
    fun answersAreFinalAndRightAnswersBecomeReads() {
        val c = gameWeek(career())
        val clips = OpponentFilm.clips(c)
        assertTrue(OpponentFilm.reads(c).isEmpty)
        assertTrue(WeekTodo.items(c).any { it.target == TodoTarget.OPPONENT_FILM && !it.done })
        // Miss the first, get the rest right.
        OpponentFilm.answer(c, 0, (clips[0].correct + 1) % clips[0].options.size)
        assertFalse(OpponentFilm.answer(c, 0, clips[0].correct), "answers can't be changed")
        for (i in 1 until clips.size) assertTrue(OpponentFilm.answer(c, i, clips[i].correct))
        val g = OpponentFilm.grade(c)
        assertTrue(g.done)
        assertEquals(clips.size - 1, g.right)
        val expected = clips.drop(1)
        assertTrue(expected.mapNotNull { it.concept }.all { it in g.reads.theirConcepts })
        assertTrue(expected.mapNotNull { it.call }.all { it in g.reads.theirCalls })
        assertTrue(WeekTodo.items(c).first { it.target == TodoTarget.OPPONENT_FILM }.done)

        // The answers survive a save and reach the game.
        val loaded = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(g.reads, OpponentFilm.reads(loaded))
        val setup = SeasonEngine.gameSetup(loaded, PlayMode.QUICK_SIM, hcOffense = true, hcDefense = true)
        val me = if (setup.userSide == TeamSide.HOME) setup.home else setup.away
        assertEquals(g.reads, me.film)
    }

    @Test
    fun noFilmOnceTheGameHasStarted() {
        val c = gameWeek(career())
        SeasonEngine.startLiveGame(c, PlayMode.FULL, hcOffense = true, hcDefense = true)
        assertFalse(OpponentFilm.available(c))
        assertFalse(OpponentFilm.answer(c, 0, 0))
        assertTrue(WeekTodo.items(c).none { it.target == TodoTarget.OPPONENT_FILM })
    }

    /** Perfect film is worth a little, not a lot: a few points of margin over many games. */
    @Test
    fun filmEdgeIsSmallButReal() {
        val c = gameWeek(career())
        val base = SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, hcOffense = false, hcDefense = false)
        val all = FilmReads(
            com.pocketcoach.engine.sim.OffConcept.entries.toSet(),
            com.pocketcoach.engine.sim.DefCall.entries.toSet(),
        )
        fun margin(film: FilmReads): Double {
            var total = 0
            val n = 300
            for (s in 0 until n) {
                val me = if (base.userSide == TeamSide.HOME) base.home else base.away
                val opp = if (base.userSide == TeamSide.HOME) base.away else base.home
                val mine = me.copyForSim(film)
                val setup = base.copy(
                    home = if (base.userSide == TeamSide.HOME) mine else opp.copyForSim(),
                    away = if (base.userSide == TeamSide.HOME) opp.copyForSim() else mine,
                    seed = 1000L + s,
                )
                val g = GameSim(setup)
                g.simToEnd()
                total += g.score(base.userSide) - g.score(base.userSide.other())
            }
            return total.toDouble() / n
        }
        val none = margin(FilmReads.NONE)
        val perfect = margin(all)
        val gain = perfect - none
        println("Film edge: margin without film %.1f, with perfect film %.1f, gain %.1f points".format(none, perfect, gain))
        assertTrue(gain > 0.5, "film should help a little (gain $gain)")
        assertTrue(gain < 7.0, "film must not be drastic (gain $gain)")
    }

    /** A version 25 save (before the film room) loads with no film studied. */
    @Test
    fun oldSaveLoadsWithNoFilm() {
        val text = javaClass.classLoader!!.getResource("saves/v25-before-film.json")!!.readText()
        assertTrue(text.contains("\"saveVersion\":25"))
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertTrue(c.prep.filmQuiz.isEmpty())
        assertTrue(OpponentFilm.reads(c).isEmpty)
    }
}
