package com.pocketcoach.engine.exhibition

import com.pocketcoach.engine.sim.DefCall
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.GameStart
import com.pocketcoach.engine.sim.OffConcept
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.Tempo
import kotlin.math.sqrt

/**
 * Grades a late-game call by win chance: before the result is shown, the rest of the game is simulated many
 * times from the same snap for the call you made and for one play of every other concept. A call that keeps
 * close to the best option's win chance is graded well, however that one snap turns out.
 *
 * Every option plays its what-if games on the same dice (game i of every option uses the same seeds, before and
 * after the graded snap), and a gap only counts once it is bigger than the what-if games' own luck, so two calls
 * that are really just as good are never told apart by chance.
 */
object CallGrader {
    enum class Grade(val label: String) { GREAT("Great call"), GOOD("Good call"), RISKY("Risky call"), COSTLY("Costly call") }

    data class Option(val label: String, val winPct: Int)

    data class Result(val grade: Grade, val chosen: Option, val best: Option, val options: List<Option>) {
        /** One line for the screen. */
        val text: String get() = if (best.label == chosen.label || grade == Grade.GREAT) {
            "${grade.label}: ${chosen.winPct}% win chance with ${chosen.label}."
        } else {
            "${grade.label}: ${chosen.winPct}% win chance. ${best.label} was best at ${best.winPct}%."
        }
    }

    /** Grading runs in the last 6 minutes of the 4th quarter (and not in overtime), where each call swings the game. */
    fun canGrade(sim: GameSim): Boolean =
        !sim.isOver && sim.atScrimmage && sim.overtime == 0 && sim.quarter == 4 && sim.clock in 1..360

    /** The situation right now, to start what-if games from. */
    fun snapshot(sim: GameSim): GameStart = GameStart(
        quarter = sim.quarter, clock = sim.clock, homeScore = sim.homeScore, awayScore = sim.awayScore,
        possession = sim.possession, ballOn = sim.ballOn, down = sim.down, distance = sim.distance,
        homeTimeouts = sim.homeTimeouts, awayTimeouts = sim.awayTimeouts, clockRunning = sim.clockRunning,
    )

    fun gradeOffense(sim: GameSim, snap: GameStart, playId: String, flipped: Boolean, tempo: Tempo, sims: Int = 40): Result {
        val nearGoal = snap.ballOn >= 85
        // The sim's own lookup, so a play drawn in the editor keeps its name and its concept.
        val chosenPlay = sim.offPlay(playId)
        val reps = OffConcept.entries.mapNotNull { c -> Playbook.forConcept(c, nearGoal).firstOrNull()?.let { c.label to it.id } }
        val chosen = Candidate(chosenPlay.name, wins(sim, snap, sims) { it.submitOffense(playId, flipped, tempo, 0) })
        val options = reps.filter { it.first != chosenPlay.concept.label }.map { (label, id) ->
            Candidate(label, wins(sim, snap, sims) { it.submitOffense(id, false, tempo, 0) })
        } + chosen
        return result(chosen, options)
    }

    fun gradeDefense(sim: GameSim, snap: GameStart, defId: String, sims: Int = 40): Result {
        val chosenPlay = sim.defPlay(defId)
        val reps = DefCall.entries.filter { it != DefCall.GOAL_LINE || snap.ballOn >= 90 }
            .mapNotNull { c -> Playbook.forCategory(c).firstOrNull()?.let { c.label to it.id } }
        val chosen = Candidate(chosenPlay.name, wins(sim, snap, sims) { it.submitDefense(defId, 0) })
        val options = reps.filter { it.first != chosenPlay.category.label }.map { (label, id) ->
            Candidate(label, wins(sim, snap, sims) { it.submitDefense(id, 0) })
        } + chosen
        return result(chosen, options)
    }

    /** One option's what-if results: game i won or not. */
    private class Candidate(val label: String, val won: BooleanArray) {
        val pct: Int get() = (won.count { it } * 100 + won.size / 2) / won.size
        fun option() = Option(label, pct)
    }

    /**
     * How far behind the best option a call is, in win-chance points, after taking off the what-if games' luck:
     * twice the standard error of the paired difference (same dice for both), so only a real gap counts.
     */
    internal fun realGap(best: BooleanArray, chosen: BooleanArray): Double {
        val n = best.size
        if (n == 0) return 0.0
        val d = DoubleArray(n) { (if (best[it]) 1.0 else 0.0) - (if (chosen[it]) 1.0 else 0.0) }
        val mean = d.average()
        val variance = d.sumOf { (it - mean) * (it - mean) } / (n - 1).coerceAtLeast(1)
        val se = sqrt(variance / n)
        return ((mean - 2.0 * se) * 100.0).coerceAtLeast(0.0)
    }

    private fun result(chosen: Candidate, all: List<Candidate>): Result {
        val best = all.maxBy { it.pct }
        val gap = realGap(best.won, chosen.won)
        val grade = when {
            gap <= 3 -> Grade.GREAT
            gap <= 8 -> Grade.GOOD
            gap <= 15 -> Grade.RISKY
            else -> Grade.COSTLY
        }
        return Result(grade, chosen.option(), best.option(), all.map { it.option() }.sortedByDescending { it.winPct })
    }

    /**
     * What-if games after [call]: true for each one the user's side wins. The what-if teams are copies, so nothing
     * here can touch the live game (it may still be running on another thread).
     */
    private fun wins(sim: GameSim, snap: GameStart, sims: Int, call: (GameSim) -> Unit): BooleanArray {
        val live = sim.setup
        return BooleanArray(sims) { i ->
            val seed = 77_000L + i * 7919L
            val g = GameSim(live.copy(home = live.home.copyForSim(), away = live.away.copyForSim(), seed = seed, start = snap, mode = PlayMode.FULL))
            val p = g.readyForWhatIfSnap()
            if (p is Pending.OffenseCall || p is Pending.DefenseCall) {
                call(g)
                // The rest of the game rolls the same dice whatever was called.
                g.reseedForWhatIf(seed * 31 + 5)
            }
            g.simToEnd()
            g.score(sim.userSide) > g.score(sim.userSide.other())
        }
    }
}
