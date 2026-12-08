package com.pocketcoach.engine.sim

import com.pocketcoach.engine.model.Player
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/** One player's film grade for one game: 0-100 and how many snaps it covers. */
data class FilmLine(val grade: Int, val snaps: Int)

/**
 * The coaches' film review of one game, done snap by snap like a real staff grading tape: every player on the
 * field gets credit or blame for his part of each play (a block that held or got beaten, a route won, a tackle
 * made or missed, a throw on target or not), on top of how the play went for his unit.
 *
 * Grades use their own dice ([seed]), never the game's, so grading can't change a single snap.
 * Scale: 60 is an average day's work for a starter, 70 good, 80 very good, 90 and up elite, under 50 a rough day.
 */
class FilmGrader(seed: Long) {
    private val rng = Random(seed xor 0x5F11A6L)

    private class Tally { var sum = 0.0; var snaps = 0; var form = Double.NaN }

    private val tallies = mutableMapOf<Int, Tally>()

    private fun gauss(): Double {
        val u1 = rng.nextDouble().coerceAtLeast(1e-9)
        val u2 = rng.nextDouble()
        return kotlin.math.sqrt(-2.0 * kotlin.math.ln(u1)) * kotlin.math.cos(2 * Math.PI * u2)
    }

    private fun tally(id: Int) = tallies.getOrPut(id) { Tally() }
    private fun add(id: Int?, v: Double) { if (id != null) tally(id).sum += v }

    /** Pick one of [ids], the weaker players (by [weight]) more often. */
    private fun blame(ids: List<Int>, weight: (Int) -> Double): Int? {
        if (ids.isEmpty()) return null
        val w = ids.map { it to weight(it).coerceAtLeast(0.05) }
        var roll = rng.nextDouble() * w.sumOf { it.second }
        for ((id, x) in w) { roll -= x; if (roll <= 0) return id }
        return w.last().first
    }

    /**
     * Grade one scrimmage snap. [players] finds anyone in the game by id; [tacklerId] is who the box score
     * credited with the tackle; [ballOn] is where the snap started. A flag before the snap ([PlayResult.film] is null) only blames the guilty man.
     */
    fun snap(
        r: PlayResult, offense: GameTeam, defense: GameTeam, players: (Int) -> Player?,
        ballOn: Int, down: Int, distance: Int, tacklerId: Int?,
    ) {
        val film = r.film
        if (film == null) {
            preSnapFlag(r, offense, defense)
            return
        }
        val offIds = film.offense.map { it.first }
        val defIds = film.defense.map { it.first }
        fun job(id: Int) = film.offense.firstOrNull { it.first == id }?.second ?: film.defense.firstOrNull { it.first == id }?.second
        val ol = film.offense.filter { it.second == "OL" }.map { it.first }
        val front = film.defense.filter { it.second == "DL" || it.second == "LB" }.map { it.first }
        val dbs = film.defense.filter { it.second == "CB" || it.second == "S" }.map { it.first }

        // Everyone on the field: the snap counts, plus his own technique on the play (better players win more reps).
        for (id in offIds + defIds) {
            val t = tally(id)
            t.snaps++
            if (t.form.isNaN()) t.form = gauss() * 0.06
            val ovr = players(id)?.overall ?: 70
            t.sum += 0.05 * ((ovr - 72) / 10.0) + t.form + gauss() * 0.12 - (JOB_BASELINE[job(id)] ?: 0.0)
        }

        if (r.type == PlayType.PENALTY) {
            postSnapFlag(r, film, ol, front, dbs, players)
            return
        }

        val turnover = r.type == PlayType.INTERCEPTION || r.type == PlayType.FUMBLE_LOST
        val success = TendencyTracker.success(down, distance, r.yards, turnover)
        offIds.forEach { add(it, if (success) 0.05 else -0.04) }
        defIds.forEach { add(it, if (success) -0.04 else 0.05) }

        val y = r.yards
        val fumbled = r.type == PlayType.FUMBLE_LOST
        val play = if (fumbled) r.fumbledPlay ?: PlayType.RUN else r.type
        when (play) {
            PlayType.RUN -> {
                val carrier = r.ballCarrierId
                add(carrier, ((y - 4) / 6.0).coerceIn(-0.8, 1.6))
                ol.forEach { add(it, ((y - 3.5) / 10.0).coerceIn(-0.4, 0.4)) }
                front.forEach { add(it, ((3.5 - y) / 10.0).coerceIn(-0.4, 0.35)) }
                if (y < 0) add(blame(ol) { 100.0 - (players(it)?.ratings?.runBlock ?: 70) }, -0.7)
                if (y >= 20) {
                    dbs.forEach { add(it, if (job(it) == "S") -0.3 else -0.1) }
                    ol.forEach { add(it, 0.15) }
                }
            }
            PlayType.SCRAMBLE -> {
                add(r.ballCarrierId, ((y - 2) / 8.0).coerceIn(-0.3, 1.4))
                pressure(film, ol, players, sack = false)
            }
            PlayType.SACK -> {
                add(r.passerId, -0.25)
                add(r.defenderId, 1.4)
                pressure(film, ol, players, sack = true)
            }
            PlayType.PASS_COMPLETE -> {
                val gain = min(y, 40)
                add(r.passerId, 0.35 + gain / 50.0)
                add(r.ballCarrierId, 0.3 + gain / 45.0)
                add(film.coverId, -0.2 - max(0, gain) / 50.0)
                if (film.pressured) add(film.rusherId, 0.3) else cleanPocket(film, ol)
            }
            PlayType.INCOMPLETE -> {
                when (film.miss) {
                    PassMiss.DROPPED -> { add(film.targetId, -0.9); add(r.passerId, 0.1); add(film.coverId, 0.1) }
                    PassMiss.OFF_TARGET -> { add(r.passerId, -0.45); add(film.coverId, 0.15) }
                    PassMiss.BROKEN_UP -> { add(film.coverId, 0.8); add(r.passerId, -0.15); add(film.targetId, -0.1) }
                    PassMiss.THROWN_AWAY, null -> add(r.passerId, if (film.pressured) 0.05 else -0.1)
                }
                if (film.pressured) pressure(film, ol, players, sack = false) else cleanPocket(film, ol)
            }
            PlayType.INTERCEPTION -> {
                add(r.passerId, -1.4)
                add(r.defenderId, 1.8)
                add(film.targetId, -0.2)
                if (film.pressured) add(film.rusherId, 0.5)
            }
            else -> {}
        }
        if (!turnover && ballOn + y >= 100) {
            add(r.ballCarrierId, 0.4)
            if (play == PlayType.PASS_COMPLETE) add(r.passerId, 0.4)
        }
        if (fumbled) add(r.ballCarrierId, -1.6)
        if (tacklerId != null && !turnover) {
            add(tacklerId, when {
                y < 0 -> 0.9
                play == PlayType.RUN && y <= 3 -> 0.35
                play == PlayType.PASS_COMPLETE && y <= 5 -> 0.3
                else -> 0.05
            })
        }
    }

    private fun cleanPocket(film: SnapFilm, ol: List<Int>) {
        ol.forEach { add(it, 0.08) }
        film.rushers.forEach { add(it, -0.03) }
    }

    /** The rush got home: the rusher who won gets credit, one blocker (the weaker ones more often) gets the blame. */
    private fun pressure(film: SnapFilm, ol: List<Int>, players: (Int) -> Player?, sack: Boolean) {
        if (!sack) add(film.rusherId, 0.5)
        val guilty = blame(ol) { 100.0 - (players(it)?.ratings?.passBlock ?: 70) }
        add(guilty, if (sack) -1.1 else -0.4)
        if (sack) ol.filter { it != guilty }.forEach { add(it, -0.1) }
    }

    private fun preSnapFlag(r: PlayResult, offense: GameTeam, defense: GameTeam) {
        val p = r.penalty ?: return
        when (p.text) {
            "False start" -> add(offense.ol.randomPick()?.id, -1.0)
            "Delay of game", "Illegal formation", "Illegal shift" -> add(offense.qb.id, -0.3)
            "Offside", "Encroachment", "Neutral zone infraction" -> add(defense.dl.randomPick()?.id, -0.9)
        }
    }

    private fun postSnapFlag(r: PlayResult, film: SnapFilm, ol: List<Int>, front: List<Int>, dbs: List<Int>, players: (Int) -> Player?) {
        val p = r.penalty ?: return
        when (p.text) {
            "Holding" -> add(blame(ol) { 100.0 - (players(it)?.ratings?.passBlock ?: 70) }, -1.0)
            "Pass interference" -> add(film.coverId ?: dbs.randomPick(), -1.0)
            "Offensive pass interference" -> add(film.targetId, -1.0)
            "Defensive holding" -> add(film.coverId ?: dbs.randomPick(), -0.8)
            "Roughing the passer" -> add(film.rusherId ?: front.randomPick(), -1.0)
            "Face mask", "Unnecessary roughness" -> add(front.randomPick(), -0.9)
        }
    }

    private fun <T> List<T>.randomPick(): T? = if (isEmpty()) null else this[rng.nextInt(size)]

    /** Kickers and punters: one "snap" per kick. */
    fun fieldGoal(kickerId: Int, distance: Int, good: Boolean) {
        val t = tally(kickerId)
        t.snaps++
        t.sum += if (good) 0.4 + (distance - 35).coerceAtLeast(0) / 40.0 else (-1.3 + (distance - 45).coerceAtLeast(0) / 25.0).coerceAtMost(-0.3)
    }

    fun pat(kickerId: Int, good: Boolean) {
        val t = tally(kickerId)
        t.snaps++
        t.sum += if (good) 0.15 else -1.5
    }

    /** [net]: yards the punt gained after the return (a touchback counts what it gave up). */
    fun punt(punterId: Int, net: Int) {
        val t = tally(punterId)
        t.snaps++
        // About 39 yards net is an average punt (real FBS net punting is in the high 30s).
        t.sum += ((net - 39) / 10.0).coerceIn(-1.2, 1.2)
    }

    /** Every player who played enough to grade: [MIN_SNAPS] snaps, or one kick for kickers and punters. */
    fun results(kickers: Set<Int> = emptySet()): Map<Int, FilmLine> =
        tallies.filter { (id, t) -> t.snaps >= (if (id in kickers) 1 else MIN_SNAPS) }
            .mapValues { (_, t) -> FilmLine(toGrade(t.sum, t.snaps), t.snaps) }

    companion object {
        const val MIN_SNAPS = 6

        /**
         * What an average player at each job earns per snap just by doing it (a quarterback piles up credit on
         * completions, a corner rarely gets thrown at), taken off so 60-65 means an average day at every position.
         */
        private val JOB_BASELINE = mapOf(
            "QB" to 0.16, "RB" to 0.07, "FB" to 0.02, "WR" to 0.07, "TE" to 0.04, "OL" to 0.07,
            "DL" to 0.04, "LB" to 0.02, "CB" to 0.05, "S" to 0.04,
        )

        /** Average credit per snap to 0-100: a few snaps can't swing a grade as far as a full game can. */
        fun toGrade(sum: Double, snaps: Int): Int = (62 + 110 * sum / (snaps + 5)).roundToInt().coerceIn(20, 99)

        /** What a grade means, in the words a staff uses. */
        fun label(grade: Int): String = when {
            grade >= 90 -> "Elite"
            grade >= 80 -> "Very good"
            grade >= 70 -> "Good"
            grade >= 60 -> "Average"
            grade >= 50 -> "Below average"
            else -> "Poor"
        }
    }
}
