package com.pocketcoach.engine.sim

import kotlinx.serialization.Serializable

/**
 * Trick plays. Any offensive play (built-in or drawn in create-a-play) can carry one of these on [OffPlay.trick].
 * Pass tricks need a pass play (no run design); run tricks need a run play. The resolver handles each one the same
 * way whatever routes the play has, so a custom play only has to name the trick.
 *
 * Order matters: saved custom plays store the name, but keep new values at the end anyway.
 */
@Serializable
enum class TrickPlay(val label: String, val isPass: Boolean, val blurb: String) {
    FLEA_FLICKER("Flea flicker", true, "Hand off, the back pitches it back to the QB, who throws deep."),
    HB_PASS("Halfback pass", true, "Looks like a toss sweep, then the running back pulls up and throws."),
    WR_PASS("WR pass", true, "The X receiver takes an end-around handoff and throws it."),
    DOUBLE_PASS("Double pass", true, "QB throws a backward lateral to the X receiver, who throws downfield."),
    PHILLY_SPECIAL("Philly Special", true, "Direct snap to the back, pitch to the tight end, who throws to the QB."),
    HOOK_AND_LADDER("Hook and ladder", true, "Short catch, then a lateral to a teammate running past."),
    REVERSE("Reverse", false, "Back runs one way and hands to a receiver coming back the other way."),
    DOUBLE_REVERSE("Double reverse", false, "Two handoffs: back to one receiver, then to another going back."),
    END_AROUND("End-around", false, "A receiver comes in motion and takes the handoff around the far edge."),
    STATUE_OF_LIBERTY("Statue of Liberty", false, "QB fakes a throw; the back takes the ball from behind his back."),
    ;

    /** Who throws on a pass trick. */
    val passer: String
        get() = when (this) {
            HB_PASS -> Slots.RB
            WR_PASS, DOUBLE_PASS -> Slots.X
            PHILLY_SPECIAL -> Slots.TE
            else -> Slots.QB
        }

    /** Ball exchanges before the throw or the run, each one a chance to put it on the ground. */
    val exchanges: Int
        get() = when (this) {
            FLEA_FLICKER, DOUBLE_REVERSE, PHILLY_SPECIAL -> 2
            HB_PASS, WR_PASS, DOUBLE_PASS, REVERSE, STATUE_OF_LIBERTY -> 1
            END_AROUND, HOOK_AND_LADDER -> 0
        }
}

/** Special-teams kickoff choices (head coach). */
@Serializable
enum class KickoffChoice(val label: String, val blurb: String) {
    DEEP("Kick deep", "Normal kickoff. Usually a touchback."),
    SQUIB("Squib kick", "Low line drive. No big return, but they start further up."),
    ONSIDE("Onside kick", "Try to get the ball back. Works far more often when they don't expect it."),
}
