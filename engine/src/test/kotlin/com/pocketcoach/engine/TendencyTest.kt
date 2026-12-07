package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.sim.AiCoach
import com.pocketcoach.engine.sim.DefCall
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PatChoice
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.SelfScout
import com.pocketcoach.engine.sim.Situation
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import com.pocketcoach.engine.sim.Tempo
import com.pocketcoach.engine.sim.TendencyLearning
import com.pocketcoach.engine.sim.TendencyTracker
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TendencyTest {
    private val pack = DataPackLoader.load()

    /** User is the OC and calls [pick] for every snap; everything else answered simply. */
    private fun playAsOc(seed: Long, scouting: Boolean, pick: (GameSim) -> String): GameSim {
        val home = TeamFactory.aiTeam(pack.teams.first { it.id == "texas" }, 5L, 2026, idBase = 100_000)
        val away = TeamFactory.aiTeam(pack.teams.first { it.id == "oklahoma" }, 5L, 2026, idBase = 200_000)
        val g = GameSim(GameSetup(home, away, TeamSide.HOME, true, false, false, PlayMode.FULL, seed, scouting = scouting))
        var steps = 0
        while (!g.isOver && steps++ < 3000) {
            when (g.pending()) {
                is Pending.OffenseCall -> g.submitOffense(pick(g), false, Tempo.NORMAL, 12)
                is Pending.FourthDown -> g.decideFourth(FourthDownChoice.PUNT)
                is Pending.Pat -> g.decidePat(PatChoice.KICK)
                is Pending.Kickoff -> g.decideKickoff(com.pocketcoach.engine.sim.KickoffChoice.DEEP)
                is Pending.DefenseCall -> g.submitDefense("c3_sky", 10)
                is Pending.PuntReturn, is Pending.KickReturn, is Pending.IceKicker -> g.simNext(false)
                Pending.Auto -> g.simNext(false)
                Pending.Over -> {}
            }
        }
        assertTrue(g.isOver)
        return g
    }

    /** Runs inside on every 1st down, throws slants otherwise. */
    private val predictable: (GameSim) -> String = { g -> if (g.down == 1) "inside_zone" else "slants" }

    @Test
    fun defenseLearnsAPredictableFirstDownRun() {
        var stuffOn = 0; var stuffOff = 0; var nOn = 0; var nOff = 0
        var ydsOn = 0; var ydsOff = 0
        repeat(40) { i ->
            for (scouting in listOf(true, false)) {
                val g = playAsOc(900L + i, scouting, predictable)
                val firstDownRuns = g.tendencies.offenseSnaps().filter { it.situation == Situation.FIRST && it.quarter >= 3 }
                val stuffed = firstDownRuns.count { it.defCall == DefCall.RUN_STUFF }
                val yds = firstDownRuns.sumOf { it.yards }
                if (scouting) { stuffOn += stuffed; nOn += firstDownRuns.size; ydsOn += yds } else { stuffOff += stuffed; nOff += firstDownRuns.size; ydsOff += yds }
            }
        }
        val rateOn = stuffOn.toDouble() / nOn
        val rateOff = stuffOff.toDouble() / nOff
        println("2nd-half 1st-down run stuff: learning ${"%.2f".format(rateOn)} vs off ${"%.2f".format(rateOff)}; yards/carry ${"%.2f".format(ydsOn.toDouble() / nOn)} vs ${"%.2f".format(ydsOff.toDouble() / nOff)}")
        assertTrue(rateOn > rateOff * 1.8, "defense should sell out on the run it keeps seeing ($rateOn vs $rateOff)")
        assertTrue(rateOn < 0.8, "but never become a sure thing ($rateOn)")
        assertTrue(ydsOn.toDouble() / nOn < ydsOff.toDouble() / nOff, "being predictable should cost yards")
    }

    @Test
    fun aBalancedCallerGivesTheAiNothing() {
        for (sit in Situation.entries) {
            val prior = AiCoach.conceptPrior(sit)
            TendencyLearning.defenseMultipliers(prior, prior, 99).forEach { assertEquals(1.0, it, 1e-9) }
            val dPrior = AiCoach.defensePrior(sit)
            TendencyLearning.offenseMultipliers(dPrior, dPrior, 99).forEach { assertEquals(1.0, it, 1e-9) }
        }
        // And an empty tracker predicts exactly the league average.
        val t = TendencyTracker()
        val odds = t.conceptOdds(Situation.THIRD_LONG)
        AiCoach.conceptPrior(Situation.THIRD_LONG).forEachIndexed { i, p -> assertEquals(p, odds[i], 1e-9) }
    }

    @Test
    fun selfScoutFlagsTheTendencyAndTheirAdjustment() {
        val g = playAsOc(4242L, true, predictable)
        val r = SelfScout.report(g, maxQuarter = 2)
        println("Self-scout ${r.predictability} ${r.predictabilityLabel}; user snaps by quarter ${g.tendencies.snaps.groupBy { it.quarter }.mapValues { it.value.size }}, plays ${g.homeStats.plays}/${g.awayStats.plays}, score ${g.homeScore}-${g.awayScore}")
        (r.offense.map { (if (it.warn) "! " else "  ") + it.text } + r.theirAdjustments.map { "> $it" } + r.tips.map { "+ $it" }).forEach { println(it) }
        assertTrue(r.offense.any { it.warn && "1st down" in it.text }, "should flag the 1st-down run habit")
        assertTrue(r.predictability >= 60, "a run-every-1st-down caller is predictable (${r.predictability})")
        assertEquals("Predictable", r.predictabilityLabel)
    }

    @Test
    fun mixingItUpScoresAsHardToRead() {
        val plays = Playbook.offense.filter { it.formation != com.pocketcoach.engine.sim.Formation.GOAL_LINE }
        val rng = kotlin.random.Random(7)
        val g = playAsOc(777L, true) { plays.random(rng).id }
        val r = SelfScout.report(g)
        println("Random caller self-scout ${r.predictability} ${r.predictabilityLabel}")
        assertTrue(r.predictability < 60, "random calls should not read as predictable (${r.predictability})")
    }

    @Test
    fun defenseChecksAgainstAFormationTell() {
        var checks = 0
        repeat(10) { i ->
            // Power O (I-form) on every run, slants from doubles on every pass.
            val g = playAsOc(3000L + i, true) { gs -> if (gs.down <= 2) "power_o" else "slants" }
            checks += g.tendencies.checks
        }
        println("Formation checks over 10 games: $checks")
        assertTrue(checks in 3..120, "a sharp defense should sometimes check out of its call ($checks)")
    }

    @Test
    fun gamesWithLearningReplayExactly() {
        val g = playAsOc(55L, true, predictable)
        val again = GameSim.replay(g.setup, g.actions)
        assertEquals(g.homeScore, again.homeScore)
        assertEquals(g.awayScore, again.awayScore)
        assertEquals(g.log, again.log)
        assertEquals(g.tendencies.checks, again.tendencies.checks)
    }

    @Test
    fun filmCarriesToTheNextGameAndSurvivesSaving() {
        val c = SeasonEngine.newCareer(pack, com.pocketcoach.engine.season.CareerMode.PICK_ANY, "tulane", com.pocketcoach.engine.model.Role.OC, com.pocketcoach.engine.season.Difficulty.NORMAL, 31)
        while (c.userGameThisWeek() == null) SeasonEngine.endWeek(c)
        SeasonEngine.prepareForGame(c)
        val sim = SeasonEngine.startLiveGame(c, PlayMode.FULL, true, false)
        var steps = 0
        while (!sim.isOver && steps++ < 3000) {
            when (sim.pending()) {
                is Pending.OffenseCall -> sim.submitOffense(predictable(sim), false, Tempo.NORMAL, 12)
                is Pending.FourthDown -> sim.decideFourth(FourthDownChoice.PUNT)
                is Pending.Pat -> sim.decidePat(PatChoice.KICK)
                else -> sim.simNext(false)
            }
        }
        SeasonEngine.finishUserGame(c, sim)
        val film = assertNotNull(c.userFilm)
        assertTrue((film.offense["FIRST|INSIDE_RUN"] ?: 0.0) >= 5.0, "1st-down runs are on film")
        val back = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(film.offense, back.userFilm!!.offense)
        // Next opponent comes in expecting the run on 1st down.
        while (back.userGameThisWeek() == null) SeasonEngine.endWeek(back)
        val next = GameSim(SeasonEngine.gameSetup(back, PlayMode.FULL, true, false))
        val odds = next.tendencies.conceptOdds(Situation.FIRST)
        val prior = AiCoach.conceptPrior(Situation.FIRST)
        assertTrue(odds[com.pocketcoach.engine.sim.OffConcept.INSIDE_RUN.ordinal] > prior[com.pocketcoach.engine.sim.OffConcept.INSIDE_RUN.ordinal] + 0.2)
    }

    /**
     * Saves must survive app updates: this file was written by save version 2 with a game in progress.
     * The career loads; the unfinished game was recorded under older sim rules, so it is set aside and
     * that week's game starts fresh instead of replaying into a different game.
     */
    @Test
    fun versionTwoSaveWithGameInProgressStillLoads() {
        val text = javaClass.classLoader!!.getResource("saves/v2-live-game.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertEquals(null, c.userFilm)
        val live = assertNotNull(c.liveGame)
        assertFalse(live.scouting, "old games keep playing without learning")
        assertEquals(1, live.rules)
        assertEquals(null, SeasonEngine.resumeLiveGame(c), "old-rules game is not replayed")
        assertEquals(null, c.liveGame, "and is cleared so the week's game starts fresh")
        val fresh = SeasonEngine.startLiveGame(c, live.mode, live.hcOffense, live.hcDefense)
        assertEquals(GameSim.RULES_VERSION, c.liveGame!!.rules)
        assertEquals("0-0 q1", "${fresh.homeScore}-${fresh.awayScore} q${fresh.quarter}")
    }
}
