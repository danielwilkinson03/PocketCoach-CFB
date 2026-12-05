package com.pocketcoach.engine.sim

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/** Down-and-distance buckets, the way a real quality-control coach breaks down film. */
enum class Situation(val label: String) {
    FIRST("1st down"),
    SECOND_SHORT("2nd and short"),
    SECOND_LONG("2nd and long"),
    THIRD_SHORT("3rd/4th and short"),
    THIRD_MEDIUM("3rd/4th and medium"),
    THIRD_LONG("3rd/4th and long");

    /** A typical down and distance for this bucket (used to build the league-average prior). */
    val sampleDown get() = when (this) { FIRST -> 1; SECOND_SHORT, SECOND_LONG -> 2; else -> 3 }
    val sampleDistance get() = when (this) { FIRST -> 10; SECOND_SHORT -> 3; SECOND_LONG -> 8; THIRD_SHORT -> 1; THIRD_MEDIUM -> 5; THIRD_LONG -> 9 }

    companion object {
        fun of(down: Int, distance: Int): Situation = when {
            down <= 1 -> FIRST
            down == 2 -> if (distance <= 4) SECOND_SHORT else SECOND_LONG
            distance <= 2 -> THIRD_SHORT
            distance <= 6 -> THIRD_MEDIUM
            else -> THIRD_LONG
        }
    }
}

/**
 * The user's play-calling tendencies carried from game to game (opponents study film).
 * Counts are weighted and fade a little after every game, so recent games matter most.
 * Keys: offense "SITUATION|CONCEPT", formations "FORMATION|RUN" / "FORMATION|PASS", defense "SITUATION|DEFCALL".
 */
@Serializable
class TendencyFilm(
    val offense: MutableMap<String, Double> = mutableMapOf(),
    val formations: MutableMap<String, Double> = mutableMapOf(),
    val defense: MutableMap<String, Double> = mutableMapOf(),
    /** How many of your games are on the film (weighted). */
    var games: Double = 0.0,
) {
    fun faded(factor: Double) = TendencyFilm(
        offense.mapValues { it.value * factor }.toMutableMap(),
        formations.mapValues { it.value * factor }.toMutableMap(),
        defense.mapValues { it.value * factor }.toMutableMap(),
        games * factor,
    )
}

/** One snap the user called, as the other team's film room sees it. */
data class CalledSnap(
    val userOnOffense: Boolean,
    /** The exact play: offensive play id when on offense, defensive play id on defense. */
    val playId: String,
    val situation: Situation,
    val quarter: Int,
    val concept: OffConcept,
    val formation: Formation,
    val aim: Aim?,
    val defCall: DefCall,
    val yards: Int,
    val success: Boolean,
)

/**
 * Tracks the calls the user makes during a game and turns them into predictions for the computer coach.
 * Nothing here is saved directly: a game in progress is rebuilt from its inputs, which rebuilds this too.
 */
class TendencyTracker(private val film: TendencyFilm? = null, private val filmWeight: Double = 0.0) {
    val snaps = mutableListOf<CalledSnap>()
    /** Times the computer defense changed its call after seeing your formation. */
    var checks = 0
    val checkNotes = mutableListOf<String>()
    /** Quarter of each check, so a halftime report counts only the first half. */
    val checkQuarters = mutableListOf<Int>()

    fun record(s: CalledSnap) { snaps += s }

    /** How many of the user's last [window] calls on this side were [playId]. */
    fun recentRepeats(onOffense: Boolean, playId: String, window: Int = REPEAT_WINDOW): Int =
        snaps.filter { it.userOnOffense == onOffense }.takeLast(window).count { it.playId == playId }

    /**
     * Repetition: run the same play again and again and defenders start jumping it (or, on defense,
     * the quarterback starts recognizing the coverage). Returns how much edge the repeated side loses.
     */
    fun repetitionPenalty(onOffense: Boolean, playId: String, concept: OffConcept?, oppCoach: Int): Double {
        val same = recentRepeats(onOffense, playId)
        val sameConcept = if (onOffense && concept != null)
            snaps.filter { it.userOnOffense }.takeLast(REPEAT_WINDOW).count { it.concept == concept } else 0
        val raw = 0.28 * max(0, same - 1) + 0.08 * max(0, sameConcept - 3)
        return min(raw, 1.8) * (0.6 + 0.4 * oppCoach.coerceIn(1, 99) / 100.0)
    }

    fun offenseSnaps(maxQuarter: Int = 99) = snaps.filter { it.userOnOffense && it.quarter <= maxQuarter }
    fun defenseSnaps(maxQuarter: Int = 99) = snaps.filter { !it.userOnOffense && it.quarter <= maxQuarter }

    val filmGames get() = film?.games ?: 0.0

    /** Film counts for one situation, scaled so film leans the prediction but never drowns out this game. */
    private fun filmCounts(map: Map<String, Double>?, prefix: String, keys: List<String>): DoubleArray {
        val raw = DoubleArray(keys.size) { map?.get("$prefix|${keys[it]}") ?: 0.0 }
        val total = raw.sum()
        if (total <= 0.0 || filmWeight <= 0.0) return DoubleArray(keys.size)
        val scale = min(total * filmWeight, FILM_CAP) / total
        return DoubleArray(keys.size) { raw[it] * scale }
    }

    /** Predicted chance of each offensive concept in this situation (film + this game, shrunk toward league average). */
    fun conceptOdds(sit: Situation): DoubleArray {
        val prior = AiCoach.conceptPrior(sit)
        val counts = DoubleArray(OffConcept.entries.size)
        offenseSnaps().filter { it.situation == sit }.forEach { counts[it.concept.ordinal] += 1.0 }
        val f = filmCounts(film?.offense, sit.name, OffConcept.entries.map { it.name })
        return posterior(prior, counts, f)
    }

    /** Predicted chance of each defensive call in this situation. */
    fun defenseOdds(sit: Situation): DoubleArray {
        val prior = AiCoach.defensePrior(sit)
        val counts = DoubleArray(DefCall.entries.size)
        defenseSnaps().filter { it.situation == sit }.forEach { counts[it.defCall.ordinal] += 1.0 }
        val f = filmCounts(film?.defense, sit.name, DefCall.entries.map { it.name })
        return posterior(prior, counts, f)
    }

    /** Runs and passes seen from a formation (this game plus film). */
    fun formationRunPass(form: Formation): Pair<Double, Double> {
        val mine = offenseSnaps().filter { it.formation == form }
        val f = filmCounts(film?.formations, form.name, listOf("RUN", "PASS"))
        return (mine.count { !it.concept.isPass } + f[0]) to (mine.count { it.concept.isPass } + f[1])
    }

    private fun posterior(prior: DoubleArray, counts: DoubleArray, film: DoubleArray): DoubleArray {
        val n = counts.sum() + film.sum()
        return DoubleArray(prior.size) { (counts[it] + film[it] + PRIOR_WEIGHT * prior[it]) / (n + PRIOR_WEIGHT) }
    }

    /** This game's calls added to the season film. Older games fade. */
    fun mergedFilm(old: TendencyFilm?): TendencyFilm {
        val out = TendencyFilm()
        old?.let { o ->
            o.offense.forEach { (k, v) -> out.offense[k] = v * FILM_DECAY }
            o.formations.forEach { (k, v) -> out.formations[k] = v * FILM_DECAY }
            o.defense.forEach { (k, v) -> out.defense[k] = v * FILM_DECAY }
            out.games = o.games * FILM_DECAY
        }
        fun add(m: MutableMap<String, Double>, k: String) { m[k] = (m[k] ?: 0.0) + 1.0 }
        snaps.forEach { s ->
            if (s.userOnOffense) {
                add(out.offense, "${s.situation.name}|${s.concept.name}")
                add(out.formations, "${s.formation.name}|${if (s.concept.isPass) "PASS" else "RUN"}")
            } else add(out.defense, "${s.situation.name}|${s.defCall.name}")
        }
        // Drop tiny leftovers so the save stays small.
        listOf(out.offense, out.formations, out.defense).forEach { m -> m.entries.removeIf { it.value < 0.05 } }
        if (snaps.isNotEmpty()) out.games += 1.0
        return out
    }

    companion object {
        /** How many league-average snaps the prediction starts with: the AI needs real evidence before it leans. */
        const val PRIOR_WEIGHT = 6.0
        /** Most film snaps that count in one situation. */
        const val FILM_CAP = 8.0
        /** Each new game, older film counts this much. */
        const val FILM_DECAY = 0.7
        /** Recent calls that count for repetition. */
        const val REPEAT_WINDOW = 10

        /** Did this play stay "on schedule"? (40% of the distance on 1st down, 60% on 2nd, all of it on 3rd/4th.) */
        fun success(down: Int, distance: Int, yards: Int, turnover: Boolean): Boolean {
            if (turnover) return false
            val need = when (down) { 1 -> 0.4; 2 -> 0.6; else -> 1.0 } * distance
            return yards >= need
        }
    }
}

/**
 * How the computer coordinator leans on your tendencies. Better coordinators trust the film more,
 * but they only shift odds: the AI never knows the play you picked, and a balanced caller gives it nothing.
 */
object TendencyLearning {
    /** How hard a coordinator with this rating (1..99) leans on what they've seen. */
    fun strength(coach: Int) = 0.35 + 0.85 * coach.coerceIn(1, 99) / 100.0

    private const val SCALE = 1.6
    private const val MAX_SHIFT = 1.3

    /** Weight multiplier for each defensive call against an offense with these predicted concept odds. */
    fun defenseMultipliers(odds: DoubleArray, prior: DoubleArray, coach: Int): DoubleArray {
        val s = strength(coach)
        return DoubleArray(DefCall.entries.size) { d ->
            val delta = OffConcept.entries.sumOf { c -> (odds[c.ordinal] - prior[c.ordinal]) * Matchups.edge(c, DefCall.entries[d]) }
            exp((-s * SCALE * delta).coerceIn(-MAX_SHIFT, MAX_SHIFT))
        }
    }

    /** Weight multiplier for each offensive concept against a defense with these predicted call odds. */
    fun offenseMultipliers(odds: DoubleArray, prior: DoubleArray, coach: Int): DoubleArray {
        val s = strength(coach)
        return DoubleArray(OffConcept.entries.size) { c ->
            val delta = DefCall.entries.sumOf { d -> (odds[d.ordinal] - prior[d.ordinal]) * Matchups.edge(OffConcept.entries[c], d) }
            exp((s * SCALE * delta).coerceIn(-MAX_SHIFT, MAX_SHIFT))
        }
    }

    /**
     * After you break the huddle, a sharp defense can check out of its call if your formation gives the play away.
     * Returns the new call, or null to stay in the original one.
     */
    fun formationCheck(
        tracker: TendencyTracker, formation: Formation, current: DefCall, sit: Situation, tempo: Tempo,
        coach: Int, roll: Double,
    ): DefCall? {
        if (current == DefCall.GOAL_LINE || current == DefCall.PREVENT) return null
        val (runs, passes) = tracker.formationRunPass(formation)
        val n = runs + passes
        if (n < 4) return null
        val runShare = runs / n
        val skew = abs(runShare - 0.5) * 2
        if (skew < 0.6) return null
        var p = 0.15 * coach.coerceIn(1, 99) / 100.0 * skew * (n / (n + 4))
        if (tempo == Tempo.HURRY) p *= 0.4 // no time to check against a fast tempo
        if (roll >= p) return null
        val choices = if (runShare > 0.5) listOf(DefCall.RUN_STUFF, DefCall.BLITZ, DefCall.BASE_ZONE)
            else if (sit == Situation.THIRD_LONG || sit == Situation.THIRD_MEDIUM) listOf(DefCall.TWO_DEEP, DefCall.MAN_PRESS, DefCall.BLITZ)
            else listOf(DefCall.TWO_DEEP, DefCall.MAN_PRESS, DefCall.BASE_ZONE)
        // Pick the call that best handles the formation's run/pass split.
        val best = choices.minBy { d ->
            OffConcept.entries.sumOf { c ->
                val share = if (c.isPass) (1 - runShare) / 5.0 else runShare / 3.0
                share * Matchups.edge(c, d)
            }
        }
        return if (best == current) null else best
    }
}

/** One line in the self-scout report. [warn] = the other team can use it against you. */
data class ScoutItem(val text: String, val warn: Boolean = false)

/** The halftime (or any time) self-scout: what your calls look like from the other sideline. */
data class SelfScoutReport(
    /** 0 = impossible to read, 100 = they know what's coming. */
    val predictability: Int,
    val predictabilityLabel: String,
    val offense: List<ScoutItem>,
    val defense: List<ScoutItem>,
    /** What the other coaches have changed because of it. */
    val theirAdjustments: List<String>,
    /** How to break your tendencies. */
    val tips: List<String>,
)

object SelfScout {
    private fun pct(a: Int, b: Int) = if (b == 0) 0 else (a * 100.0 / b).toInt()

    /**
     * How well a scout could call it, 0..1: the favorite's share above a coin flip ([base]), with a couple of
     * imaginary even snaps added so three plays in a row don't look like a habit.
     */
    private fun readability(favorite: Int, n: Int, base: Double = 0.5): Double {
        val other = n - favorite
        val share = (max(favorite, if (base == 0.5) other else 0) + 1.5 * base * 2) / (n + 3.0)
        return ((share - base) / (1 - base)).coerceIn(0.0, 1.0)
    }

    fun report(g: GameSim, maxQuarter: Int = 99): SelfScoutReport {
        val t = g.tendencies
        val off = t.offenseSnaps(maxQuarter)
        val def = t.defenseSnaps(maxQuarter)
        val offense = mutableListOf<ScoutItem>()
        val defense = mutableListOf<ScoutItem>()
        val adjustments = mutableListOf<String>()
        val tips = mutableListOf<String>()
        val readScores = mutableListOf<Pair<Double, Int>>() // (how readable 0..1, snaps)

        if (off.isNotEmpty()) {
            val runs = off.count { !it.concept.isPass }
            offense += ScoutItem("You ran on $runs of ${off.size} calls (${pct(runs, off.size)}%).")
            // Run/pass by situation.
            for (sit in Situation.entries) {
                val s = off.filter { it.situation == sit }
                if (s.isEmpty()) continue
                val r = s.count { !it.concept.isPass }
                val share = r.toDouble() / s.size
                readScores += readability(r, s.size) to s.size
                if (s.size >= 3 && (share >= 0.75 || share <= 0.25)) {
                    val what = if (share >= 0.75) "ran" else "threw"
                    val k = if (share >= 0.75) r else s.size - r
                    offense += ScoutItem("${sit.label}: you $what on $k of ${s.size}.", warn = true)
                }
            }
            // Formation tells.
            off.groupBy { it.formation }.forEach { (f, s) ->
                val r = s.count { !it.concept.isPass }
                val share = r.toDouble() / s.size
                readScores += readability(r, s.size) to s.size
                if (s.size >= 3 && (share >= 0.8 || share <= 0.2)) {
                    offense += ScoutItem(if (share >= 0.8) "${f.label}: you ran $r of ${s.size} times. That formation is a tell."
                        else "${f.label}: you threw ${s.size - r} of ${s.size} times. That formation is a tell.", warn = true)
                }
            }
            // Run direction.
            val runAims = off.filter { !it.concept.isPass && it.aim != null }
            if (runAims.size >= 4) {
                val left = runAims.count { it.aim == Aim.LEFT }; val right = runAims.count { it.aim == Aim.RIGHT }
                if (right >= runAims.size * 0.7) offense += ScoutItem("Your runs went right $right of ${runAims.size} times.", warn = true)
                else if (left >= runAims.size * 0.7) offense += ScoutItem("Your runs went left $left of ${runAims.size} times.", warn = true)
            }
            // Same play over and over.
            off.takeLast(TendencyTracker.REPEAT_WINDOW).groupBy { it.playId }.maxByOrNull { it.value.size }?.let { (id, s) ->
                if (s.size >= 4) offense += ScoutItem("Defenders are jumping ${Playbook.off(id).name}: ${s.size} of your last ${min(off.size, TendencyTracker.REPEAT_WINDOW)} calls.", warn = true)
            }
            // Favorite call.
            off.groupBy { it.concept }.maxByOrNull { it.value.size }?.let { (c, s) ->
                if (off.size >= 6 && s.size >= off.size * 0.4) offense += ScoutItem("Your go-to is ${c.label.lowercase()}: ${s.size} of ${off.size} calls.", warn = true)
            }
            // What's working.
            val byConcept = off.groupBy { it.concept }.filter { it.value.size >= 2 }
            byConcept.maxByOrNull { e -> e.value.map { it.yards }.average() }?.let { (c, s) ->
                offense += ScoutItem("Working: ${c.label.lowercase()}, ${"%.1f".format(s.map { it.yards }.average())} yards a call (${s.size} calls).")
            }
            if (byConcept.size >= 2) byConcept.minByOrNull { e -> e.value.map { it.yards }.average() }?.let { (c, s) ->
                val ok = s.count { it.success }
                offense += ScoutItem("Not working: ${c.label.lowercase()}, ${"%.1f".format(s.map { it.yards }.average())} yards a call, $ok of ${s.size} stayed on schedule.")
            }
            // What their defense has done about it.
            for (sit in Situation.entries) {
                val s = off.filter { it.situation == sit }
                if (s.size < 3) continue
                val prior = AiCoach.defensePrior(sit)
                s.groupBy { it.defCall }.forEach { (d, list) ->
                    val share = list.size.toDouble() / s.size
                    if (list.size >= 3 && share - prior[d.ordinal] >= 0.25) {
                        adjustments += "On ${sit.label}, their defense has called ${d.label.lowercase()} on ${list.size} of ${s.size} snaps."
                        val counter = OffConcept.entries.maxBy { Matchups.edge(it, d) }
                        tips += "On ${sit.label}, ${counter.label.lowercase()} beats ${d.label.lowercase()}."
                    }
                }
            }
            val checks = t.checkQuarters.count { it <= maxQuarter }
            if (checks > 0) adjustments += "Their defense checked out of its call $checks time${if (checks == 1) "" else "s"} after seeing your formation."
            if (offense.any { it.warn && "jumping" in it.text }) tips += "Spread your calls around: the same play loses punch every time they see it."
            if (offense.any { it.warn && "formation" in it.text }) tips += "Run and pass from the same formations so the alignment gives nothing away."
            if (offense.any { it.warn && "1st down" in it.text }) tips += "Break your 1st-down habit: one surprise call keeps them honest."
        }

        if (def.isNotEmpty()) {
            val pressure = def.count { it.defCall == DefCall.BLITZ }
            defense += ScoutItem("You blitzed on $pressure of ${def.size} calls (${pct(pressure, def.size)}%).")
            val man = def.count { it.defCall.isMan }
            defense += ScoutItem("Man coverage on $man of ${def.size} calls.")
            for (sit in Situation.entries) {
                val s = def.filter { it.situation == sit }
                if (s.isEmpty()) continue
                val top = s.groupBy { it.defCall }.maxBy { it.value.size }
                val share = top.value.size.toDouble() / s.size
                // Six-ish calls to pick from: a 1-in-3 favorite is normal, more starts to tip it off.
                readScores += readability(top.value.size, s.size, base = 1.0 / 3) to s.size
                if (s.size >= 3 && share >= 0.6) defense += ScoutItem("${sit.label}: ${top.key.label.lowercase()} on ${top.value.size} of ${s.size}.", warn = true)
            }
            def.takeLast(TendencyTracker.REPEAT_WINDOW).groupBy { it.playId }.maxByOrNull { it.value.size }?.let { (id, s) ->
                if (s.size >= 4) defense += ScoutItem("Their QB is reading ${Playbook.def(id).name} before the snap: ${s.size} of your last ${min(def.size, TendencyTracker.REPEAT_WINDOW)} calls.", warn = true)
            }
            val byCall = def.groupBy { it.defCall }.filter { it.value.size >= 2 }
            byCall.minByOrNull { e -> e.value.map { it.yards }.average() }?.let { (d, s) ->
                defense += ScoutItem("Working: ${d.label.lowercase()}, ${"%.1f".format(s.map { it.yards }.average())} yards allowed a snap.")
            }
            if (byCall.size >= 2) byCall.maxByOrNull { e -> e.value.map { it.yards }.average() }?.let { (d, s) ->
                defense += ScoutItem("Not working: ${d.label.lowercase()}, ${"%.1f".format(s.map { it.yards }.average())} yards allowed a snap.")
            }
            for (sit in Situation.entries) {
                val s = def.filter { it.situation == sit }
                if (s.size < 3) continue
                val prior = AiCoach.conceptPrior(sit)
                s.groupBy { it.concept }.forEach { (c, list) ->
                    val share = list.size.toDouble() / s.size
                    if (list.size >= 2 && share - prior[c.ordinal] >= 0.25) {
                        adjustments += "On ${sit.label}, their offense has gone to ${c.label.lowercase()} ${list.size} of ${s.size} times."
                        val counter = DefCall.entries.filter { it != DefCall.GOAL_LINE }.minBy { Matchups.edge(c, it) }
                        tips += "On ${sit.label}, ${counter.label.lowercase()} shuts down ${c.label.lowercase()}."
                    }
                }
            }
        }

        val total = readScores.sumOf { it.second }
        val readable = if (total == 0) 0.0 else readScores.sumOf { it.first * it.second } / total
        val score = (readable * 100).toInt().coerceIn(0, 100)
        val label = when {
            off.isEmpty() && def.isEmpty() -> "No calls yet"
            score < 35 -> "Hard to read"
            score < 60 -> "A few tells"
            else -> "Predictable"
        }
        if (t.filmGames >= 0.5) adjustments.add(0, "They came in with film on your recent games.")
        return SelfScoutReport(score, label, offense, defense, adjustments.distinct().take(5), tips.distinct().take(4))
    }
}
