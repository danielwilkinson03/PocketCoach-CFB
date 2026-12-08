package com.pocketcoach.engine.exhibition

import com.pocketcoach.engine.sim.CallMoment
import com.pocketcoach.engine.sim.DefCall
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.GameStart
import com.pocketcoach.engine.sim.MomentKind
import com.pocketcoach.engine.sim.OffConcept
import com.pocketcoach.engine.sim.PatChoice
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.Tempo
import kotlin.math.roundToInt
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

    data class Result(
        val grade: Grade, val chosen: Option, val best: Option, val options: List<Option>,
        /** Win-chance points behind the best option, after the what-if games' own luck is taken off. */
        val gap: Double = 0.0,
    ) {
        /**
         * The call on the 0-100 film-grade scale: how it compares with the average other choice (about 74 for an
         * ordinary call, 85+ for one clearly better than most), minus any real gap to the best choice.
         */
        val score: Int get() {
            val others = options.filter { it.label != chosen.label }.map { it.winPct }
            val vsAverage = if (others.isEmpty()) 0.0 else chosen.winPct - others.average()
            val raw = (74.0 + vsAverage - gap * 1.6).roundToInt()
            // No real gap to the best choice: a sound call, whatever the what-if games' luck says.
            return (if (gap <= 0.0) maxOf(raw, 70) else raw).coerceIn(30, 97)
        }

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

    /**
     * Grade a call from a finished (or running) game's [CallMoment]s, for the post-game report card: any team, any
     * moment (a 3rd-down or two-minute play call, a 4th-down or two-point decision), whoever made the call. The
     * what-if games start at the moment with that team's choices made the same way, then the computer plays the rest.
     * Null when the moment can't be replayed (the what-if game isn't waiting for that call).
     */
    fun gradeMoment(sim: GameSim, m: CallMoment, sims: Int = 24): Result? {
        val probe = whatIf(sim, m, 0L)
        val ready = when (m.kind) {
            MomentKind.SNAP -> probe.readyForWhatIfSnap().let { if (m.offense) it is Pending.OffenseCall else it is Pending.DefenseCall }
            MomentKind.FOURTH -> probe.pending() is Pending.FourthDown
            MomentKind.TRY -> probe.pending() is Pending.Pat
        }
        if (!ready) return null
        return when (m.kind) {
            MomentKind.SNAP -> if (m.offense) {
                val chosenPlay = sim.offPlay(m.call)
                val reps = OffConcept.entries.mapNotNull { c -> Playbook.forConcept(c, m.start.ballOn >= 85).firstOrNull()?.let { c.label to it.id } }
                val chosen = Candidate(chosenPlay.name, momentWins(sim, m, sims) { it.submitOffense(m.call, m.flipped, Tempo.NORMAL, 0) })
                result(chosen, reps.filter { it.first != chosenPlay.concept.label }.map { (label, id) ->
                    Candidate(label, momentWins(sim, m, sims) { it.submitOffense(id, false, Tempo.NORMAL, 0) })
                } + chosen)
            } else {
                val chosenPlay = sim.defPlay(m.call)
                val reps = DefCall.entries.filter { it != DefCall.GOAL_LINE || m.start.ballOn >= 90 }
                    .mapNotNull { c -> Playbook.forCategory(c).firstOrNull()?.let { c.label to it.id } }
                val chosen = Candidate(chosenPlay.name, momentWins(sim, m, sims) { it.submitDefense(m.call, 0) })
                result(chosen, reps.filter { it.first != chosenPlay.category.label }.map { (label, id) ->
                    Candidate(label, momentWins(sim, m, sims) { it.submitDefense(id, 0) })
                } + chosen)
            }
            MomentKind.FOURTH -> {
                val picked = FourthDownChoice.entries.firstOrNull { it.name == m.call } ?: return null
                val fgDist = 100 - m.start.ballOn + 17
                val choices = listOfNotNull(FourthDownChoice.GO, FourthDownChoice.PUNT.takeIf { m.start.ballOn < 75 },
                    FourthDownChoice.FIELD_GOAL.takeIf { fgDist <= GameSim.MAX_FIELD_GOAL }, picked).distinct()
                val all = choices.map { ch ->
                    Candidate(ch.label, momentWins(sim, m, sims * 2) { g ->
                        g.decideFourth(ch)
                        // Going for it: the computer calls the 4th-down play.
                        if (ch == FourthDownChoice.GO && !g.isOver) { g.pending(); g.simNext(false) }
                    })
                }
                result(all.first { it.label == picked.label }, all)
            }
            MomentKind.TRY -> {
                val picked = PatChoice.entries.firstOrNull { it.name == m.call } ?: return null
                val all = PatChoice.entries.map { ch ->
                    Candidate(ch.label, momentWins(sim, m, sims * 2) { g ->
                        g.decidePat(ch)
                        if (ch == PatChoice.TWO && !g.isOver) { g.pending(); g.simNext(false) }
                    })
                }
                result(all.first { it.label == picked.label }, all)
            }
        }
    }

    /**
     * A quick look at [m]'s team's win chance (percent) with the call it made, from a few what-if games: to skip
     * moments when the game was already decided before spending a full grade on them.
     */
    fun quickChance(sim: GameSim, m: CallMoment, sims: Int = 10): Int {
        val won = momentWins(sim, m, sims) { g ->
            when (m.kind) {
                MomentKind.SNAP -> if (m.offense) g.submitOffense(m.call, m.flipped, Tempo.NORMAL, 0) else g.submitDefense(m.call, 0)
                MomentKind.FOURTH -> FourthDownChoice.entries.firstOrNull { it.name == m.call }?.let { ch ->
                    g.decideFourth(ch)
                    if (ch == FourthDownChoice.GO && !g.isOver) { g.pending(); g.simNext(false) }
                }
                MomentKind.TRY -> PatChoice.entries.firstOrNull { it.name == m.call }?.let { ch ->
                    g.decidePat(ch)
                    if (ch == PatChoice.TWO && !g.isOver) { g.pending(); g.simNext(false) }
                }
            }
        }
        return won.count { it } * 100 / won.size.coerceAtLeast(1)
    }

    /** A what-if game from [m]: that team makes every call that comes up, so the moment waits for its choice. */
    private fun whatIf(sim: GameSim, m: CallMoment, seed: Long): GameSim {
        val live = sim.setup
        return GameSim(live.copy(
            home = live.home.copyForSim(), away = live.away.copyForSim(), seed = seed, start = m.start, mode = PlayMode.FULL,
            userSide = m.side, userCallsOffense = true, userCallsDefense = true, userBigDecisions = true,
            scouting = false, userFilm = null, recordAnims = false,
        ))
    }

    /** What-if games from [m] after [call]: true for each one [m]'s team wins. Game i rolls the same dice for every option. */
    private fun momentWins(sim: GameSim, m: CallMoment, sims: Int, call: (GameSim) -> Unit): BooleanArray =
        BooleanArray(sims) { i ->
            val seed = 91_000L + i * 7919L
            val g = whatIf(sim, m, seed)
            if (m.kind == MomentKind.SNAP) g.readyForWhatIfSnap() else g.pending()
            call(g)
            g.reseedForWhatIf(seed * 31 + 5)
            g.simToEnd()
            g.score(m.side) > g.score(m.side.other())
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
        return Result(grade, chosen.option(), best.option(), all.map { it.option() }.sortedByDescending { it.winPct }, gap)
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
