package com.pocketcoach.engine.sim

import kotlinx.serialization.Serializable

/**
 * The sections of a coordinator's laminated call sheet. The game picks the section that fits the
 * current snap so your pinned plays for it are one tap away.
 */
@Serializable
enum class SheetSituation(val label: String, val short: String) {
    BASE("1st and 2nd down", "Base"),
    THIRD_SHORT("3rd and short (1-3)", "3rd & short"),
    THIRD_MEDIUM("3rd and medium (4-6)", "3rd & medium"),
    THIRD_LONG("3rd and long (7+)", "3rd & long"),
    BACKED_UP("Backed up (own 10)", "Backed up"),
    RED_ZONE("Red zone", "Red zone"),
    GOAL_LINE("Goal line (inside the 5)", "Goal line"),
    TWO_MINUTE("Two-minute drill", "2-minute"),
}

/** Your personal call sheet: play ids pinned per situation, for offense and defense. Saved in the career. */
@Serializable
class CallSheet(
    val offense: MutableMap<SheetSituation, MutableList<String>> = mutableMapOf(),
    val defense: MutableMap<SheetSituation, MutableList<String>> = mutableMapOf(),
) {
    fun list(offenseSide: Boolean, s: SheetSituation): MutableList<String> =
        (if (offenseSide) offense else defense).getOrPut(s) { mutableListOf() }

    val isEmpty get() = offense.values.all { it.isEmpty() } && defense.values.all { it.isEmpty() }
}

object CallSheets {
    /** Plays per situation: a real sheet has a handful of calls per box, not the whole book. */
    const val MAX_PER_SITUATION = 5

    /**
     * Which box of the sheet fits this snap. Most specific wins: goal line, then the two-minute drill,
     * red zone, third (or fourth) down by distance, backed up, and finally base downs.
     */
    fun situation(quarter: Int, clock: Int, ballOn: Int, down: Int, distance: Int, overtime: Int = 0): SheetSituation {
        val twoMinute = overtime == 0 && (quarter == 2 || quarter == 4) && clock <= 120
        return when {
            ballOn >= 95 -> SheetSituation.GOAL_LINE
            twoMinute -> SheetSituation.TWO_MINUTE
            ballOn >= 80 -> SheetSituation.RED_ZONE
            down >= 3 && distance <= 3 -> SheetSituation.THIRD_SHORT
            down >= 3 && distance <= 6 -> SheetSituation.THIRD_MEDIUM
            down >= 3 -> SheetSituation.THIRD_LONG
            ballOn <= 10 -> SheetSituation.BACKED_UP
            else -> SheetSituation.BASE
        }
    }

    fun situation(sim: GameSim): SheetSituation =
        situation(sim.quarter, sim.clock, sim.ballOn, sim.down, sim.distance, sim.overtime)

    /** Pinned offensive plays for a situation that exist in the playbook and fit the field position. */
    fun offensePlays(sheet: CallSheet, s: SheetSituation, nearGoal: Boolean): List<OffPlay> =
        sheet.list(true, s).mapNotNull { Playbook.offOrNull(it) }.filter { nearGoal || it.formation != Formation.GOAL_LINE }

    fun defensePlays(sheet: CallSheet, s: SheetSituation, goalLine: Boolean): List<DefPlay> =
        sheet.list(false, s).mapNotNull { Playbook.defOrNull(it) }.filter { goalLine || it.category != DefCall.GOAL_LINE }

    fun isPinned(sheet: CallSheet, offenseSide: Boolean, s: SheetSituation, playId: String) = playId in sheet.list(offenseSide, s)

    /** Pin or unpin a play. Returns false when the box is already full. */
    fun toggle(sheet: CallSheet, offenseSide: Boolean, s: SheetSituation, playId: String): Boolean {
        val l = sheet.list(offenseSide, s)
        if (playId in l) { l.remove(playId); return true }
        if (l.size >= MAX_PER_SITUATION) return false
        l += playId
        return true
    }

    fun move(sheet: CallSheet, offenseSide: Boolean, s: SheetSituation, playId: String, up: Boolean) {
        val l = sheet.list(offenseSide, s)
        val i = l.indexOf(playId)
        val j = if (up) i - 1 else i + 1
        if (i < 0 || j !in l.indices) return
        l[i] = l[j].also { l[j] = l[i] }
    }

    /** A sensible starter sheet from your staff, built from standard college calls for each situation. */
    fun staffSheet(): CallSheet {
        val off = mapOf(
            SheetSituation.BASE to listOf("inside_zone", "pa_boot", "stick", "outside_zone", "bubble"),
            SheetSituation.THIRD_SHORT to listOf("power_o", "qb_power", "slants", "pa_flat"),
            SheetSituation.THIRD_MEDIUM to listOf("snag", "mesh", "spacing", "rb_screen"),
            SheetSituation.THIRD_LONG to listOf("y_cross", "dagger", "levels", "draw"),
            SheetSituation.BACKED_UP to listOf("power_o", "inside_zone", "quick_outs", "pa_boot"),
            SheetSituation.RED_ZONE to listOf("smash", "fades", "zone_read", "pa_cross"),
            SheetSituation.GOAL_LINE to listOf("qb_sneak", "power_o", "pa_flat", "fades"),
            SheetSituation.TWO_MINUTE to listOf("quick_outs", "curl_flat", "four_verts", "dagger"),
        )
        val def = mapOf(
            SheetSituation.BASE to listOf("c3_sky", "c4", "pinch", "c1_robber"),
            SheetSituation.THIRD_SHORT to listOf("robber_44", "pinch", "c0_blitz", "c1_press"),
            SheetSituation.THIRD_MEDIUM to listOf("fire_zone", "c1_robber", "2_man", "c3_match"),
            SheetSituation.THIRD_LONG to listOf("c4", "tampa2", "2_man", "fire_zone"),
            SheetSituation.BACKED_UP to listOf("pinch", "nickel_blitz", "c1_press"),
            SheetSituation.RED_ZONE to listOf("c1_press", "fire_zone", "c2_zone", "c3_match"),
            SheetSituation.GOAL_LINE to listOf("gl_62", "gl_zone"),
            SheetSituation.TWO_MINUTE to listOf("prevent", "tampa2", "c4"),
        )
        val sheet = CallSheet()
        off.forEach { (s, ids) -> sheet.list(true, s).addAll(ids.filter { Playbook.offOrNull(it) != null }) }
        def.forEach { (s, ids) -> sheet.list(false, s).addAll(ids.filter { Playbook.defOrNull(it) != null }) }
        return sheet
    }
}
