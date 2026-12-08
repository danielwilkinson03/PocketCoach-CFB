package com.pocketcoach.engine.sim

import com.pocketcoach.engine.model.Side
import kotlin.random.Random

/** What the coach tells the team in the locker room at halftime. */
enum class HalftimeSpeech(val label: String, val blurb: String) {
    /** No speech: the captains talk and nothing changes. */
    NONE("Let the captains talk", "No speech. Nothing changes."),
    CALM("Stay calm", "Steady them. A small lift that never backfires, best when the game is close or you lead."),
    FIERY("Light a fire", "Get in their faces. A bigger lift when you trail and the locker room is close, but it can make them play tight."),
    FIX("Fix one thing", "Spend the break on one problem. No team-wide lift, a solid boost on that one thing."),
}

/** The one problem a [HalftimeSpeech.FIX] speech works on. [side] is the side of the ball it helps. */
enum class FixTarget(val label: String, val side: Side) {
    RUN_GAME("Win up front in the run game", Side.OFFENSE),
    PROTECTION("Protect the quarterback", Side.OFFENSE),
    BALL_SECURITY("Hold onto the ball", Side.OFFENSE),
    RUN_DEFENSE("Stop the run", Side.DEFENSE),
    PASS_DEFENSE("Tighten up pass coverage", Side.DEFENSE),
}

/** How the staff calls the offense when the user isn't calling it (and on Key moments' quiet snaps). */
enum class OffStyle(val label: String, val blurb: String) {
    BALANCED("Balanced", "Call the game by down and distance."),
    RUN_FIRST("Run first", "More runs, fewer passes."),
    PASS_FIRST("Pass first", "More passes, fewer runs."),
    BALL_CONTROL("Ball control", "Short, safe calls and runs. Few deep shots; more careful on 4th down."),
    AGGRESSIVE("Aggressive", "More deep shots and play action; bolder on 4th down."),
}

/** How the staff calls the defense when the user isn't calling it. */
enum class DefStyle(val label: String, val blurb: String) {
    BALANCED("Balanced", "Mix calls by down and distance."),
    PRESSURE("Bring pressure", "More blitzes and press man."),
    BEND_DONT_BREAK("Bend, don't break", "Two deep safeties, few blitzes: keep everything in front."),
    STOP_THE_RUN("Stop the run", "Load the box against the run."),
    TAKE_AWAY_PASS("Take away the pass", "Extra coverage, lighter boxes."),
}

/** What a halftime speech did. [lift] is a team-wide edge for the sides it reached; [fixLift] the boost on [fix]. */
data class SpeechResult(
    val speech: HalftimeSpeech,
    val lift: Double,
    val fix: FixTarget? = null,
    val fixLift: Double = 0.0,
    val text: String,
)

/**
 * Halftime: speeches and second-half styles. Effects are modest (a team-wide lift is at most about the gap between
 * an OK and a great locker room) and fade: full strength in the 3rd quarter, half in the 4th, gone in overtime.
 */
object Halftime {
    /** Biggest team-wide lift a speech can give. For scale: one step of team chemistry is 0.15. */
    const val MAX_LIFT = 0.07

    /**
     * Roll the speech. [diff] is the speaker's lead (negative when trailing), [chemistry] the team's -1..1 locker
     * room. Uses its own dice, so a speech never changes what the field dice do.
     */
    fun speak(speech: HalftimeSpeech, fix: FixTarget?, diff: Int, chemistry: Int, rng: Random): SpeechResult = when (speech) {
        HalftimeSpeech.NONE -> SpeechResult(speech, 0.0, text = "The captains talk it over. Same team in the second half.")
        HalftimeSpeech.CALM -> {
            val lift = when {
                diff >= 0 -> 0.03
                diff >= -8 -> 0.025
                else -> 0.01 // down big, "stay calm" doesn't move anyone much
            } * (1.0 + 0.25 * chemistry)
            SpeechResult(speech, lift, text = if (diff < -8) "They nod, but a calm talk doesn't move a team down this much. A small lift."
                else "The room settles. They come out focused: a small lift.")
        }
        HalftimeSpeech.FIERY -> {
            val trailing = diff < 0
            // A close locker room rallies behind the coach; a fractured one tunes him out or tightens up.
            val works = rng.nextDouble() < (if (trailing) 0.55 else 0.35) + 0.2 * chemistry
            when {
                works && trailing -> SpeechResult(speech, if (diff <= -8) MAX_LIFT else 0.05,
                    text = "The room comes alive. They storm out of the tunnel: a big lift.")
                works -> SpeechResult(speech, 0.035, text = "They don't need it, but they take it to heart: a lift.")
                else -> SpeechResult(speech, -0.02, text = "It falls flat. Some players look tight coming out: a small drop.")
            }
        }
        HalftimeSpeech.FIX -> {
            val t = fix ?: return speak(HalftimeSpeech.NONE, null, diff, chemistry, rng)
            val fl = 0.12 * (1.0 + 0.2 * chemistry)
            SpeechResult(speech, 0.0, t, fl, text = "You spend the break on one thing: ${t.label.lowercase()}.")
        }
    }

    /**
     * The computer head coach's speech: fire them up when trailing with a room that will listen, otherwise calm.
     * Down big with a fractured room, he works on the run defense or ball security instead.
     */
    fun aiSpeech(diff: Int, chemistry: Int, stats: TeamStats, oppStats: TeamStats): Pair<HalftimeSpeech, FixTarget?> = when {
        diff <= -7 && chemistry >= 0 -> HalftimeSpeech.FIERY to null
        diff <= -7 && stats.turnovers >= 2 -> HalftimeSpeech.FIX to FixTarget.BALL_SECURITY
        diff <= -7 && oppStats.rushYds >= 150 -> HalftimeSpeech.FIX to FixTarget.RUN_DEFENSE
        diff <= -7 && oppStats.passYds >= 200 -> HalftimeSpeech.FIX to FixTarget.PASS_DEFENSE
        else -> HalftimeSpeech.CALM to null
    }

    /** The computer staff's second-half offense: chase points when behind, shorten the game when ahead. */
    fun aiOffStyle(diff: Int): OffStyle = when {
        diff <= -14 -> OffStyle.PASS_FIRST
        else -> OffStyle.BALANCED // a team ahead already runs clock through its normal late-game sense
    }

    /** The computer staff's second-half defense: take away what hurt them in the first half. */
    fun aiDefStyle(diff: Int, oppStats: TeamStats): DefStyle = when {
        oppStats.rushYds >= 140 && oppStats.rushYds > oppStats.passYds -> DefStyle.STOP_THE_RUN
        oppStats.passYds >= 200 && oppStats.passYds > oppStats.rushYds * 2 -> DefStyle.TAKE_AWAY_PASS
        else -> DefStyle.BALANCED
    }

    /** Multiply the staff's concept weights for [style]. */
    fun applyOffStyle(style: OffStyle, w: MutableMap<OffConcept, Double>) {
        val m: (OffConcept) -> Double = when (style) {
            OffStyle.BALANCED -> { _ -> 1.0 }
            OffStyle.RUN_FIRST -> { c -> if (c.isPass) 0.8 else 1.35 }
            OffStyle.PASS_FIRST -> { c -> if (c.isPass) 1.3 else 0.75 }
            OffStyle.BALL_CONTROL -> { c ->
                when (c) {
                    OffConcept.INSIDE_RUN, OffConcept.QUICK_PASS -> 1.2
                    OffConcept.DEEP_SHOT -> 0.5
                    OffConcept.PLAY_ACTION -> 0.8
                    else -> 1.0
                }
            }
            OffStyle.AGGRESSIVE -> { c ->
                when (c) {
                    OffConcept.DEEP_SHOT -> 1.8
                    OffConcept.PLAY_ACTION -> 1.4
                    OffConcept.QUICK_PASS -> 0.85
                    else -> 1.0
                }
            }
        }
        for (k in w.keys.toList()) w[k] = w.getValue(k) * m(k)
    }

    /** Multiply the staff's defensive call weights for [style]. */
    fun applyDefStyle(style: DefStyle, w: MutableMap<DefCall, Double>) {
        val m: Map<DefCall, Double> = when (style) {
            DefStyle.BALANCED -> emptyMap()
            DefStyle.PRESSURE -> mapOf(DefCall.BLITZ to 2.0, DefCall.MAN_PRESS to 1.3, DefCall.TWO_DEEP to 0.8)
            DefStyle.BEND_DONT_BREAK -> mapOf(DefCall.TWO_DEEP to 1.5, DefCall.BLITZ to 0.4, DefCall.MAN_PRESS to 0.7)
            DefStyle.STOP_THE_RUN -> mapOf(DefCall.RUN_STUFF to 1.8, DefCall.BLITZ to 1.1, DefCall.TWO_DEEP to 0.8)
            DefStyle.TAKE_AWAY_PASS -> mapOf(DefCall.TWO_DEEP to 1.4, DefCall.MAN_PRESS to 1.2, DefCall.RUN_STUFF to 0.5)
        }
        for ((k, f) in m) w[k]?.let { w[k] = it * f }
    }

    /** 4th-down boldness from the offense's style. */
    fun styleAggressiveness(style: OffStyle): Double = when (style) {
        OffStyle.AGGRESSIVE -> 0.15
        OffStyle.BALL_CONTROL -> -0.15
        else -> 0.0
    }

    /** Pack the user's halftime choices into the [GameAction.HALF] id. */
    /** [head] is the game plan part of the input ("PLAN,..." plus any matchup adjustments). */
    fun encode(head: String, h: HalftimeChoices): String =
        listOf(head, h.speech.name, h.fix?.name ?: "", h.offStyle.name, h.defStyle.name).joinToString(";")

    fun decodePlan(id: String): Set<GamePlanPoint> =
        id.substringBefore(";").split(",").filter { it.isNotBlank() }.mapNotNull { n -> GamePlanPoint.entries.firstOrNull { it.name == n } }.toSet()

    /** Null when the id has no halftime choices (games recorded before speeches existed). */
    fun decodeChoices(id: String): HalftimeChoices? {
        val p = id.split(";")
        if (p.size < 5) return null
        return HalftimeChoices(
            HalftimeSpeech.entries.firstOrNull { it.name == p[1] } ?: HalftimeSpeech.NONE,
            FixTarget.entries.firstOrNull { it.name == p[2] },
            OffStyle.entries.firstOrNull { it.name == p[3] } ?: OffStyle.BALANCED,
            DefStyle.entries.firstOrNull { it.name == p[4] } ?: DefStyle.BALANCED,
        )
    }
}

/** The user's halftime choices beyond the game plan. */
data class HalftimeChoices(
    val speech: HalftimeSpeech = HalftimeSpeech.NONE,
    val fix: FixTarget? = null,
    val offStyle: OffStyle = OffStyle.BALANCED,
    val defStyle: DefStyle = DefStyle.BALANCED,
)
