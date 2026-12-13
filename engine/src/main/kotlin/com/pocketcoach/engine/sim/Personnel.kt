package com.pocketcoach.engine.sim

import kotlinx.serialization.Serializable

/**
 * Offensive personnel, named the way real coaches call it: the first digit is running backs (fullback included),
 * the second is tight ends, and receivers fill out the five eligible spots. "11" = 1 back, 1 tight end, 3 receivers.
 *
 * A play's personnel comes from who lines up in it (see [OffPlay.personnel]). Changing personnel changes who is on
 * the field: a fourth receiver runs faster routes but can't block like a tight end, and two tight ends or a
 * fullback add a blocker but slow the passing game down.
 */
@Serializable
enum class Personnel(val code: String, val label: String, val backs: Int, val tightEnds: Int, val blurb: String) {
    // New entries go at the end: saved plays store the name, the play picker sorts by [order].
    TEN("10", "4 WR spread", 1, 0, "1 back, 4 receivers. Spreads the defense out and pulls a linebacker off the field."),
    ELEVEN("11", "3 WR", 1, 1, "1 back, 1 tight end, 3 receivers. The everyday college package."),
    TWELVE("12", "2 TE", 1, 2, "1 back, 2 tight ends. Run or throw from the same look."),
    TWENTY_ONE("21", "Fullback", 2, 1, "A fullback leads the way. Downhill runs and play action."),
    TWENTY_TWO("22", "Heavy / goal line", 2, 2, "2 backs, 2 tight ends, 1 receiver. For the goal line and short yardage."),
    THIRTEEN("13", "3 TE jumbo", 1, 3, "3 tight ends. All muscle for short yardage.");

    val receivers get() = 5 - backs - tightEnds

    /** "11 personnel (3 WR)" */
    val longName get() = "$code personnel ($label)"

    companion object {
        /** Display order: lightest to heaviest. */
        val order = listOf(TEN, ELEVEN, TWELVE, THIRTEEN, TWENTY_ONE, TWENTY_TWO)

        /** The package these players make (closest one for odd custom lineups). */
        fun of(backs: Int, tightEnds: Int): Personnel =
            entries.firstOrNull { it.backs == backs && it.tightEnds == tightEnds }
                ?: entries.minBy { kotlin.math.abs(it.backs - backs) * 2 + kotlin.math.abs(it.tightEnds - tightEnds) }

        /** Personnel a formation can line up in, the formation's own first (for the play editor). */
        fun optionsFor(f: Formation): List<Personnel> = when (f) {
            Formation.SHOTGUN, Formation.DOUBLES, Formation.BUNCH, Formation.EMPTY, Formation.PISTOL,
            Formation.SINGLEBACK_DOUBLES, Formation.SINGLEBACK_TRIPS -> listOf(ELEVEN, TEN, TWELVE)
            Formation.SINGLEBACK, Formation.GUN_TREY, Formation.PISTOL_WING -> listOf(TWELVE, ELEVEN, THIRTEEN)
            Formation.I_FORM, Formation.I_TWINS, Formation.STRONG_I, Formation.WEAK_I, Formation.GUN_SPLIT -> listOf(TWENTY_ONE)
            Formation.GOAL_LINE -> listOf(TWENTY_TWO, THIRTEEN)
        }

        /**
         * Who lines up where for [p] in a formation: relabels the flexible spots (the tight end, the slot,
         * the split end and the fullback). Spots keep their place; only the kind of player changes.
         */
        fun relabel(spots: Map<String, FormationSpot>, p: Personnel): Map<String, FormationSpot> {
            val out = LinkedHashMap(spots)
            fun set(k: String, label: String) { out[k]?.let { out[k] = it.copy(label = label) } }
            val fb = spots[Slots.SL]?.label == "FB"
            when (p) {
                TEN -> { set(Slots.TE, "WR"); if (!fb) set(Slots.SL, "WR"); set(Slots.X, "WR") }
                ELEVEN -> { set(Slots.TE, "TE"); if (!fb) set(Slots.SL, "WR"); set(Slots.X, "WR") }
                TWELVE -> { set(Slots.TE, "TE"); set(Slots.SL, "TE"); set(Slots.X, "WR") }
                THIRTEEN -> { set(Slots.TE, "TE"); set(Slots.SL, "TE"); set(Slots.X, "TE") }
                TWENTY_ONE -> { set(Slots.TE, "TE"); set(Slots.SL, "FB"); set(Slots.X, "WR") }
                TWENTY_TWO -> { set(Slots.TE, "TE"); set(Slots.SL, "FB"); set(Slots.X, "TE") }
            }
            return out
        }

        /** The personnel of a lineup, counted from who is in it. */
        fun count(spots: Map<String, FormationSpot>): Personnel {
            val skill = Slots.skill.mapNotNull { spots[it]?.label }
            return of(skill.count { it == "RB" || it == "FB" }, skill.count { it == "TE" })
        }
    }
}

/**
 * Defensive personnel. Every package keeps the same 11 jobs (the play's rush, zone and man assignments),
 * but different players fill them: a linebacker or a fifth defensive back at the nickel spot, a sixth
 * defensive back for the middle linebacker in dime, the best pass rushers up front on third and long.
 */
@Serializable
enum class DefPackage(val label: String, val short: String, val blurb: String) {
    // New entries go at the end: saved games store the position.
    BASE("Base 4-3", "Base", "4 linemen, 3 linebackers, 4 DBs. Big and strong against the run."),
    NICKEL("Nickel", "Nickel", "A fifth DB covers the slot. The everyday answer to 3 receivers."),
    DIME("Dime", "Dime", "Six DBs. Covers 4 receivers and long throws, but soft against the run."),
    RUSH("3rd-down rush", "Rush", "Nickel with your best pass rushers up front, linebackers at end. For passing downs."),
    GOAL_LINE("Goal line", "Goal line", "A fifth lineman. Stuffs short-yardage runs, gives up space outside.");

    /** Defensive backs on the field. */
    val dbs get() = when (this) { BASE, GOAL_LINE -> 4; NICKEL, RUSH -> 5; DIME -> 6 }

    companion object {
        /** DBs a defense wants against [p]: one more than the offense has receivers, never fewer than 4. */
        fun dbsFor(p: Personnel) = (p.receivers + 2).coerceIn(4, 6)

        /**
         * The edge (in the play resolver's units, + helps the offense) from who is on the field. Matched personnel is
         * even. Too few DBs: a linebacker ends up on a receiver in space and throws get easier. Too many: small
         * defenders in the box and power runs and play action hit. A linebacker playing tackle in the rush package
         * leaves the defense lighter against a draw.
         */
        fun mismatchEdge(p: Personnel, pkg: DefPackage, isPass: Boolean, playAction: Boolean): Double {
            val diff = dbsFor(p) - pkg.dbs
            var e = when {
                diff > 0 -> if (isPass) 0.35 * diff else -0.1 * diff
                diff < 0 -> if (!isPass) 0.35 * -diff else if (playAction) 0.2 * -diff else -0.12 * -diff
                else -> 0.0
            }
            if (pkg == RUSH && !isPass) e += 0.25
            return e.coerceIn(-0.6, 0.9)
        }

        /**
         * What a defense sends out to match the offense: nickel against 3 receivers, dime against 4,
         * base against tight ends and fullbacks, goal line in tight. Passing downs bring the pass rushers.
         */
        fun match(p: Personnel, down: Int, distance: Int, ballOn: Int, call: DefCall): DefPackage {
            val heavy = p.receivers <= 1
            return when {
                call == DefCall.GOAL_LINE -> if (p.receivers >= 3) NICKEL else GOAL_LINE
                heavy && ballOn >= 95 -> GOAL_LINE
                heavy && distance <= 1 && down >= 3 -> GOAL_LINE
                call == DefCall.PREVENT -> DIME
                call == DefCall.RUN_STUFF && p.receivers <= 3 -> BASE
                p.receivers >= 4 -> DIME
                p.receivers == 3 && down >= 3 && distance >= 7 -> RUSH
                p.receivers == 3 -> NICKEL
                else -> BASE
            }
        }

        /** Can this defense be run from [pkg]? (A nickel blitz needs a nickel back; a goal-line front needs big bodies.) */
        fun fits(pkg: DefPackage, d: DefPlay): Boolean {
            d.pkg?.let { return it == pkg }
            return when (pkg) {
                BASE -> d.id != "nickel_blitz"
                NICKEL -> d.category != DefCall.GOAL_LINE
                DIME -> d.category != DefCall.GOAL_LINE && d.id != "robber_44" && d.id != "pinch"
                RUSH -> d.category != DefCall.GOAL_LINE && d.category != DefCall.RUN_STUFF && d.category != DefCall.PREVENT
                GOAL_LINE -> d.category == DefCall.GOAL_LINE || d.category == DefCall.RUN_STUFF || d.id == "c0_blitz" || d.id == "c1_press"
            }
        }
    }
}
