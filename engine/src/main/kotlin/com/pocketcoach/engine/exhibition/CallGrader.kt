package com.pocketcoach.engine.exhibition

import com.pocketcoach.engine.sim.DefCall
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.GameStart
import com.pocketcoach.engine.sim.OffConcept
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.Tempo

/**
 * Grades a late-game call by win chance: before the result is shown, the rest of the game is simulated many
 * times from the same snap for the call you made and for one play of every other concept. A call that keeps
 * close to the best option's win chance is graded well, however that one snap turns out.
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
        val chosenPlay = Playbook.off(playId)
        val reps = OffConcept.entries.mapNotNull { c -> Playbook.forConcept(c, nearGoal).firstOrNull()?.let { c.label to it.id } }
        val chosen = Option(chosenPlay.name, winPct(sim, snap, sims) { it.submitOffense(playId, flipped, tempo, 0) })
        val options = reps.filter { it.first != chosenPlay.concept.label }.map { (label, id) ->
            Option(label, winPct(sim, snap, sims) { it.submitOffense(id, false, tempo, 0) })
        } + chosen
        return result(chosen, options)
    }

    fun gradeDefense(sim: GameSim, snap: GameStart, defId: String, sims: Int = 40): Result {
        val chosenPlay = Playbook.def(defId)
        val reps = DefCall.entries.filter { it != DefCall.GOAL_LINE || snap.ballOn >= 90 }
            .mapNotNull { c -> Playbook.forCategory(c).firstOrNull()?.let { c.label to it.id } }
        val chosen = Option(chosenPlay.name, winPct(sim, snap, sims) { it.submitDefense(defId, 0) })
        val options = reps.filter { it.first != chosenPlay.category.label }.map { (label, id) ->
            Option(label, winPct(sim, snap, sims) { it.submitDefense(id, 0) })
        } + chosen
        return result(chosen, options)
    }

    private fun result(chosen: Option, options: List<Option>): Result {
        val best = options.maxBy { it.winPct }
        val gap = best.winPct - chosen.winPct
        val grade = when {
            gap <= 3 -> Grade.GREAT
            gap <= 8 -> Grade.GOOD
            gap <= 15 -> Grade.RISKY
            else -> Grade.COSTLY
        }
        return Result(grade, chosen, best, options.sortedByDescending { it.winPct })
    }

    /** Percent of what-if games the user's side wins after [call]. The same seeds are used for every option. */
    private fun winPct(sim: GameSim, snap: GameStart, sims: Int, call: (GameSim) -> Unit): Int {
        var wins = 0
        repeat(sims) { i ->
            val g = GameSim(sim.setup.copy(seed = 77_000L + i * 7919L, start = snap, mode = PlayMode.FULL))
            call(g)
            g.simToEnd()
            if (g.score(sim.userSide) > g.score(sim.userSide.other())) wins++
        }
        return (wins * 100 + sims / 2) / sims
    }
}
