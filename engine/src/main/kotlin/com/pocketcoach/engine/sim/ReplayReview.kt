package com.pocketcoach.engine.sim

import kotlin.random.Random

/**
 * Instant replay under the real college rules (NCAA Rule 12, 2026 season):
 *  - The replay booth watches every play. Scoring plays and turnovers ruled on the field are always checked; the booth
 *    stops the game for other close calls only when it sees reasonable evidence of a mistake.
 *  - A ruling is overturned only with indisputable video evidence. Otherwise it is upheld.
 *  - Each head coach has two challenges a game, and winning either of the first two earns a third. A challenge needs a
 *    timeout: a lost challenge costs that timeout, a won challenge doesn't. It must come before the next snap, and a
 *    coach can't challenge a ruling the booth already reviewed.
 *
 * The engine first decides what really happened. On a bang-bang play the officials' ruling on the field may differ
 * from it; the dots always show what really happened, so a sharp-eyed coach can spot a missed call.
 */
enum class ReviewKind(val label: String) {
    CATCH("Catch or incomplete"),
    INTERCEPTION("Interception or incomplete"),
    FUMBLE("Fumble or down by contact"),
    SPOT("Spot of the ball"),
    GOAL_LINE("Touchdown or short"),
}

/** A bang-bang play: what was ruled on the field and what a review could change it to. */
class CloseCall(
    val kind: ReviewKind,
    /** The ruling on the field (what counts unless it is overturned). */
    val field: PlayResult,
    /** The other ruling (what the play becomes if it is overturned). */
    val other: PlayResult,
    /** The officials got it wrong on the field. */
    val fieldWrong: Boolean,
    /** The replay angles are clear enough to overturn it (only matters when [fieldWrong]). */
    val conclusive: Boolean,
    val fieldShort: String,
    val otherShort: String,
    /** The field ruling went against the offense (so the offense would challenge it). */
    val againstOffense: Boolean,
    /** Scoring plays and turnovers ruled on the field: the booth always checks them. */
    val automatic: Boolean,
) {
    val overturns get() = fieldWrong && conclusive
}

/** The user (head coach) may challenge the last play before the next snap. */
data class ChallengeOffer(
    val snapNo: Int,
    val kind: ReviewKind,
    /** e.g. "short of the line to gain". */
    val ruled: String,
    /** What you would be asking for, e.g. "a first down". */
    val wanted: String,
    /** What the coaches upstairs saw on the replay (right more often than not, never certain). */
    val hint: String,
    val challengesLeft: Int,
    val timeoutsLeft: Int,
)

/** What a review did on one snap, for the screen (banner, sounds). */
data class ReviewNote(val byChallenge: Boolean, val challenger: TeamSide?, val overturned: Boolean, val kind: ReviewKind)

object ReplayReview {
    /** Chance the field ruling on a close call is wrong. */
    const val WRONG_ON_FIELD = 0.42
    /** Chance the replay angles are clear enough to overturn a wrong call. */
    const val CONCLUSIVE = 0.72
    /** Challenges each head coach starts with, and the most a coach can earn (2026 rule). */
    const val CHALLENGES = 2
    const val MAX_CHALLENGES = 3

    /** Dice for one snap's review, apart from the field dice so a review never shifts what happens on the field. */
    fun dice(seed: Long, snapNo: Int) = Random(seed xor 0x2E91E3L + snapNo * 104729L)

    /**
     * Was this snap close enough that the ruling on the field might be wrong? [r] is what really happened.
     * [carrier] names a player id; [defenders] are the defensive backs who could make a diving pick. Returns null for clear-cut plays (almost all of them).
     */
    fun closeCall(r: PlayResult, ballOn: Int, down: Int, distance: Int, rng: Random, defenders: List<Int> = emptyList(), carrier: (Int?) -> String): CloseCall? {
        val toGoal = 100 - ballOn
        val td = r.type != PlayType.FUMBLE_LOST && r.type != PlayType.INTERCEPTION && ballOn + r.yards >= 100
        val name = carrier(r.ballCarrierId ?: r.passerId)
        val prefix = r.text.substringBefore(": ", "").let { if (it.isEmpty() || it.length > 40) "" else "$it: " }
        var kind: ReviewKind? = null
        var other: PlayResult? = null
        when (r.type) {
            PlayType.PASS_COMPLETE, PlayType.RUN, PlayType.SCRAMBLE -> {
                val catchOdds = if (r.type != PlayType.PASS_COMPLETE) 0.0 else if (r.outOfBounds) 0.06 else if (td) 0.05 else 0.022
                when {
                    rng.nextDouble() < catchOdds -> {
                        kind = ReviewKind.CATCH
                        other = r.copy(
                            type = PlayType.INCOMPLETE, yards = 0, clockStops = true, outOfBounds = false, bigHit = false,
                            text = "${prefix}Pass to $name ruled incomplete: no control before going to the ground${if (r.outOfBounds) " (no foot down in bounds)" else ""}.",
                        )
                    }
                    td && rng.nextDouble() < (if (r.yards <= 10) 0.11 else 0.035) -> {
                        kind = ReviewKind.GOAL_LINE
                        other = r.copy(
                            yards = toGoal - 1, clockStops = r.outOfBounds,
                            text = "$prefix$name is ruled down at the 1, a gain of ${toGoal - 1}.",
                        )
                    }
                    !td && ballOn + r.yards == 99 && rng.nextDouble() < 0.3 -> {
                        kind = ReviewKind.GOAL_LINE
                        other = r.copy(yards = toGoal, clockStops = true, text = "$prefix$name breaks the plane... TOUCHDOWN! $toGoal yards.")
                    }
                    !td && down >= 3 && (r.yards == distance || r.yards == distance - 1) && ballOn + r.yards + 1 < 100 && rng.nextDouble() < 0.28 -> {
                        kind = ReviewKind.SPOT
                        val y = if (r.yards >= distance) r.yards - 1 else r.yards + 1
                        other = r.copy(yards = y, text = respot(r.text, r.yards, y))
                    }
                    !td && rng.nextDouble() < 0.006 -> {
                        kind = ReviewKind.FUMBLE
                        other = r.copy(
                            type = PlayType.FUMBLE_LOST, fumbledPlay = r.type, turnoverReturn = 0, clockStops = true, touchback = false,
                            text = "$prefix$name is hit and the ball comes loose... defense recovers! Ruled a fumble.",
                        )
                    }
                }
            }
            PlayType.INCOMPLETE -> if (rng.nextDouble() < 0.012) {
                kind = ReviewKind.INTERCEPTION
                val air = minOf(10, toGoal - 1)
                other = r.copy(
                    type = PlayType.INTERCEPTION, yards = air, turnoverReturn = 0, touchback = false, defenderId = defenders.randomOrNull(rng),
                    text = "${prefix}Diving catch by the defense... ruled an INTERCEPTION!",
                )
            }
            PlayType.INTERCEPTION -> if (rng.nextDouble() < 0.14) {
                kind = ReviewKind.INTERCEPTION
                other = r.copy(
                    type = PlayType.INCOMPLETE, yards = 0, turnoverReturn = 0, touchback = false, clockStops = true,
                    text = "${prefix}The ball hit the ground before the defender secured it. Incomplete.",
                )
            }
            PlayType.FUMBLE_LOST -> if (rng.nextDouble() < 0.2) {
                kind = ReviewKind.FUMBLE
                val play = r.fumbledPlay ?: PlayType.RUN
                val y = r.yards.coerceAtMost(toGoal - 1)
                other = r.copy(
                    type = play, yards = y, fumbledPlay = null, turnoverReturn = 0, touchback = false,
                    clockStops = false,
                    text = "$prefix$name is ruled down by contact before the ball came out, ${if (y < 0) "a loss of ${-y}" else "$y yard${if (y == 1) "" else "s"}"}.",
                )
            }
            else -> {}
        }
        val k = kind ?: return null
        val alt = other ?: return null
        val wrong = rng.nextDouble() < WRONG_ON_FIELD
        val conclusive = rng.nextDouble() < CONCLUSIVE
        val field = if (wrong) alt else r
        val second = if (wrong) r else alt
        val against = value(field, ballOn, distance) < value(second, ballOn, distance)
        val automatic = isTurnover(field) || isTouchdown(field, ballOn)
        return CloseCall(k, field, second, wrong, conclusive, short(k, field, ballOn, distance), short(k, second, ballOn, distance), against, automatic)
    }

    /** Does the booth stop the game for this close call? Scoring plays and turnovers: always. */
    fun boothStops(cc: CloseCall, rng: Random): Boolean = cc.automatic || rng.nextDouble() < (if (cc.overturns) 0.55 else 0.2)

    /** What the coaches upstairs tell the head coach after looking at the replay. */
    fun hint(cc: CloseCall, rng: Random): String {
        val roll = rng.nextDouble()
        val looksWrong = "Booth coaches: \"It looks like ${cc.otherShort}. I'd challenge.\""
        val unsure = "Booth coaches: \"Tough angle. Could go either way.\""
        val looksRight = "Booth coaches: \"Looks like they got it right.\""
        return when {
            cc.overturns -> if (roll < 0.72) looksWrong else if (roll < 0.93) unsure else looksRight
            cc.fieldWrong -> if (roll < 0.3) looksWrong else if (roll < 0.85) unsure else looksRight
            else -> if (roll < 0.12) looksWrong else if (roll < 0.45) unsure else looksRight
        }
    }

    /** Does a computer head coach challenge this call? They see roughly what the upstairs coaches see. */
    fun aiChallenges(cc: CloseCall, rng: Random, timeouts: Int, lateAndClose: Boolean): Boolean {
        if (timeouts <= 0) return false
        // Late in a close game a timeout is precious, unless the call is big.
        val big = cc.kind == ReviewKind.GOAL_LINE || cc.kind == ReviewKind.FUMBLE || cc.kind == ReviewKind.INTERCEPTION
        val keen = if (lateAndClose && timeouts == 1 && !big) 0.5 else 1.0
        val p = when {
            cc.overturns -> 0.6
            cc.fieldWrong -> 0.25
            else -> 0.08
        }
        return rng.nextDouble() < p * keen
    }

    fun isTurnover(r: PlayResult) = r.type == PlayType.INTERCEPTION || r.type == PlayType.FUMBLE_LOST
    fun isTouchdown(r: PlayResult, ballOn: Int) = !isTurnover(r) && r.type != PlayType.PENALTY && ballOn + r.yards >= 100

    /** How good a ruling is for the offense, to know who would challenge it. */
    private fun value(r: PlayResult, ballOn: Int, distance: Int): Int = when {
        isTurnover(r) -> -100
        isTouchdown(r, ballOn) -> 100
        r.type == PlayType.INCOMPLETE -> 0
        else -> r.yards + if (r.yards >= distance) 10 else 0
    }

    private fun short(kind: ReviewKind, r: PlayResult, ballOn: Int, distance: Int): String = when {
        r.type == PlayType.INCOMPLETE -> "an incomplete pass"
        r.type == PlayType.INTERCEPTION -> "an interception"
        r.type == PlayType.FUMBLE_LOST -> "a fumble"
        isTouchdown(r, ballOn) -> "a touchdown"
        kind == ReviewKind.GOAL_LINE -> "down short of the goal line"
        kind == ReviewKind.SPOT -> if (r.yards >= distance) "a first down" else "short of the line to gain"
        kind == ReviewKind.FUMBLE -> "down by contact"
        r.type == PlayType.PASS_COMPLETE -> "a catch"
        else -> "the play as called"
    }

    /** Move the yardage in a play's text by a foot: "runs left for 4 yards." becomes "runs left for 3 yards.". */
    internal fun respot(text: String, from: Int, to: Int): String {
        val re = Regex("(?<![0-9-])$from( yards?)?(?=[ ,.!])")
        val m = re.findAll(text).lastOrNull() ?: return "$text (Spotted for $to.)"
        val unit = if (m.groupValues[1].isEmpty()) "" else if (to == 1) " yard" else " yards"
        return text.replaceRange(m.range, "$to$unit")
    }
}
