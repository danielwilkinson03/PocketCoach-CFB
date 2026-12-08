package com.pocketcoach.engine.sim

import kotlin.math.sign

/**
 * The playbook: real formations, named plays with routes, and defensive calls with coverage art.
 * Coordinates are yards: x across the field (0 = ball, + = offense's right), y downfield from the line of scrimmage.
 * Route points are written relative to the receiver: dx > 0 means "toward his sideline" (outside), so a play can be flipped.
 */

/** Offensive slot keys used by formations, plays, the resolver and the animation. */
object Slots {
    const val LT = "LT"; const val LG = "LG"; const val C = "C"; const val RG = "RG"; const val RT = "RT"
    const val QB = "QB"; const val RB = "RB"; const val X = "X"; const val Z = "Z"; const val SL = "SL"; const val TE = "TE"
    val line = listOf(LT, LG, C, RG, RT)
    val skill = listOf(X, Z, SL, TE, RB)
}

data class FormationSpot(val label: String, val at: Pt)

/** Where everyone lines up. The five linemen are always the same. */
fun formationSpots(f: Formation): Map<String, FormationSpot> {
    val m = linkedMapOf(
        Slots.LT to FormationSpot("OL", Pt(-4.4f, -0.7f)),
        Slots.LG to FormationSpot("OL", Pt(-2.2f, -0.7f)),
        Slots.C to FormationSpot("OL", Pt(0f, -0.7f)),
        Slots.RG to FormationSpot("OL", Pt(2.2f, -0.7f)),
        Slots.RT to FormationSpot("OL", Pt(4.4f, -0.7f)),
    )
    fun put(k: String, label: String, x: Float, y: Float) { m[k] = FormationSpot(label, Pt(x, y)) }
    when (f) {
        Formation.SHOTGUN -> { // Gun Trips Right
            put(Slots.QB, "QB", 0f, -5f); put(Slots.RB, "RB", -1.8f, -5f)
            put(Slots.X, "WR", -21f, -0.6f); put(Slots.Z, "WR", 21f, -1.2f); put(Slots.SL, "WR", 14f, -1.2f); put(Slots.TE, "TE", 7f, -0.9f)
        }
        Formation.DOUBLES -> { // Gun Doubles (2x2)
            put(Slots.QB, "QB", 0f, -5f); put(Slots.RB, "RB", 1.8f, -5f)
            put(Slots.X, "WR", -21f, -0.6f); put(Slots.SL, "WR", -13f, -1.2f); put(Slots.Z, "WR", 21f, -0.6f); put(Slots.TE, "TE", 13f, -1.2f)
        }
        Formation.BUNCH -> { // Gun Bunch Right
            put(Slots.QB, "QB", 0f, -5f); put(Slots.RB, "RB", -1.8f, -5f)
            put(Slots.X, "WR", -21f, -0.6f); put(Slots.TE, "TE", 9f, -0.9f); put(Slots.Z, "WR", 11f, -0.9f); put(Slots.SL, "WR", 10f, -2.4f)
        }
        Formation.EMPTY -> {
            put(Slots.QB, "QB", 0f, -5f); put(Slots.RB, "RB", -13f, -1.2f)
            put(Slots.X, "WR", -21f, -0.6f); put(Slots.Z, "WR", 21f, -0.6f); put(Slots.SL, "WR", 14f, -1.2f); put(Slots.TE, "TE", 7f, -0.9f)
        }
        Formation.PISTOL -> {
            put(Slots.QB, "QB", 0f, -4f); put(Slots.RB, "RB", 0f, -7f)
            put(Slots.X, "WR", -21f, -0.6f); put(Slots.Z, "WR", 21f, -1.2f); put(Slots.SL, "WR", 14f, -1.2f); put(Slots.TE, "TE", 7f, -0.9f)
        }
        Formation.SINGLEBACK -> { // Singleback Ace (2 TE)
            put(Slots.QB, "QB", 0f, -1.3f); put(Slots.RB, "RB", 0f, -6.5f)
            put(Slots.X, "WR", -21f, -0.6f); put(Slots.Z, "WR", 21f, -1.2f); put(Slots.TE, "TE", 7f, -0.9f); put(Slots.SL, "TE", -7f, -0.9f)
        }
        Formation.I_FORM -> {
            put(Slots.QB, "QB", 0f, -1.3f); put(Slots.SL, "FB", 0f, -4.2f); put(Slots.RB, "RB", 0f, -7f)
            put(Slots.X, "WR", -21f, -0.6f); put(Slots.Z, "WR", 21f, -1.2f); put(Slots.TE, "TE", 7f, -0.9f)
        }
        Formation.GOAL_LINE -> {
            put(Slots.QB, "QB", 0f, -1.3f); put(Slots.SL, "FB", 0f, -4f); put(Slots.RB, "RB", 0f, -6.5f)
            put(Slots.X, "TE", -7f, -0.9f); put(Slots.Z, "WR", 12f, -0.6f); put(Slots.TE, "TE", 7f, -0.9f)
        }
    }
    return m
}

/**
 * One receiver's route: a name and points relative to his start (dx outward, dy downfield). Depth class: 0 screen, 1 short, 2 medium, 3 deep.
 * [absolute] routes (drawn in the play editor) use dx = toward the offense's right instead of outward.
 */
data class RouteDef(val name: String, val points: List<Pt>, val depth: Int, val absolute: Boolean = false)

object Routes {
    private fun r(name: String, depth: Int, vararg p: Pair<Float, Float>) = RouteDef(name, listOf(Pt(0f, 0f)) + p.map { Pt(it.first, it.second) }, depth)
    val hitch = r("Hitch", 1, 0f to 6f, -0.5f to 5f)
    val slant = r("Slant", 1, 0f to 2f, -5f to 7f)
    val quickOut = r("Quick out", 1, 0f to 4f, 4f to 4.5f)
    val out = r("Out", 2, 0f to 10f, 5f to 10f)
    val flat = r("Flat", 1, 2f to 1f, 7f to 2f)
    val arrow = r("Arrow", 1, 6f to 4f, 9f to 5f)
    val stick = r("Stick", 1, 0f to 6f, -1.5f to 6f)
    val curl = r("Curl", 2, 0f to 11f, -1f to 9.5f)
    val dig = r("Dig", 2, 0f to 12f, -10f to 13f)
    val comeback = r("Comeback", 2, 0f to 15f, 3f to 13f)
    val corner = r("Corner", 3, 0f to 11f, 8f to 22f)
    val post = r("Post", 3, 0f to 12f, -8f to 30f)
    val go = r("Go", 3, 0.5f to 40f)
    val seam = r("Seam", 3, -0.5f to 32f)
    val wheel = r("Wheel", 3, 4f to 2f, 7f to 6f, 7f to 28f)
    val drag = r("Drag", 1, -2f to 2f, -16f to 4f)
    val cross = r("Deep cross", 2, -2f to 8f, -22f to 15f)
    val shallow = r("Shallow", 1, -1f to 2f, -12f to 3f)
    val sit = r("Sit", 1, 0f to 5f)
    val swing = r("Swing", 1, 3f to -1f, 7f to 0.5f)
    val bubble = r("Bubble", 0, 2f to -1f, 5f to -0.5f)
    val tunnel = r("Tunnel", 0, -2f to -0.5f, -6f to -1f)
    val rbScreen = r("Screen", 0, 2f to -2f, 5f to -2.5f)
    val teScreen = r("Screen", 0, 1f to -1.5f, 4f to -1.5f)
    val release = r("Release", 1, 0f to 7f)
}

@kotlinx.serialization.Serializable
enum class RunScheme(val label: String) { ZONE("Zone"), GAP("Gap"), OUTSIDE("Outside"), OPTION("Option"), DRAW("Draw") }

/** Run design: which back carries, the hole (x, + = right), and the scheme. */
data class RunDef(val carrier: String, val holeX: Float, val scheme: RunScheme)

data class OffPlay(
    val id: String,
    val name: String,
    val concept: OffConcept,
    val formation: Formation,
    /** Receivers' routes by slot. A skill player with no route stays in to block. */
    val routes: Map<String, RouteDef> = emptyMap(),
    val run: RunDef? = null,
    /** QB's progression, first look first. */
    val reads: List<String> = emptyList(),
    val blurb: String = "",
    /** A trick play built on top of this design (flea flicker, reverse...), or null for a normal play. */
    val trick: TrickPlay? = null,
    /** Custom plays: where everyone lines up (after any motion). Null = the formation's standard spots. */
    val spots: Map<String, FormationSpot>? = null,
    /** Custom plays: one player in pre-snap motion, from where he first lines up. He ends at his [spots] position. */
    val motion: PreSnapMotion? = null,
    /** Custom plays: a run fake before the throw (plays from the playbook use the PLAY_ACTION concept instead). */
    val playAction: Boolean = false,
    /** Who is on the field, when it isn't the formation's usual group (four receivers from Doubles, say). */
    val personnelOverride: Personnel? = null,
    /** Receivers hot-routed at the line (see [PreSnap.withHotRoutes]): a quick one is thrown on time against pressure. */
    val hot: Set<String> = emptySet(),
) {
    val isPass get() = run == null
    val isCustom get() = id.startsWith(CustomPlays.OFF_PREFIX)

    /** Where everyone lines up at the snap, and who (WR, TE, FB...) is in each spot. */
    fun lineup(): Map<String, FormationSpot> {
        val base = spots ?: formationSpots(formation)
        return personnelOverride?.let { Personnel.relabel(base, it) } ?: base
    }

    /** The personnel package this play is called from (11, 12, 21...). */
    val personnel: Personnel by lazy { Personnel.count(lineup()) }
}

/** Pre-snap motion: [slot] starts at [from] and jogs to his lineup spot before the snap. */
data class PreSnapMotion(val slot: String, val from: Pt)

/** Rotate a route for the receiver's side and the play's flip. */
fun routePoints(def: RouteDef, start: Pt, flipped: Boolean): List<Pt> {
    if (def.absolute) {
        val m = if (flipped) -1f else 1f
        return def.points.map { p -> Pt(start.x + p.x * m, start.y + p.y) }
    }
    val side = if (start.x == 0f) (if (flipped) -1f else 1f) else start.x.sign
    return def.points.map { p -> Pt(start.x + p.x * side, start.y + p.y) }
}

fun flipPt(p: Pt) = Pt(-p.x, p.y)

object Playbook {
    private val R = Routes
    private fun pass(id: String, name: String, c: OffConcept, f: Formation, reads: List<String>, blurb: String, vararg r: Pair<String, RouteDef>) =
        OffPlay(id, name, c, f, mapOf(*r), null, reads, blurb)
    private fun run(id: String, name: String, c: OffConcept, f: Formation, carrier: String, hole: Float, scheme: RunScheme, blurb: String, vararg r: Pair<String, RouteDef>) =
        OffPlay(id, name, c, f, mapOf(*r), RunDef(carrier, hole, scheme), emptyList(), blurb)

    val offense: List<OffPlay> = listOf(
        // Inside runs
        run("inside_zone", "Inside Zone", OffConcept.INSIDE_RUN, Formation.PISTOL, Slots.RB, 1.5f, RunScheme.ZONE, "Line steps right together; back reads the first open crease."),
        run("power_o", "Power O", OffConcept.INSIDE_RUN, Formation.I_FORM, Slots.RB, 2.2f, RunScheme.GAP, "Fullback kicks out, back hits the B-gap behind him."),
        run("counter", "Counter", OffConcept.INSIDE_RUN, Formation.SINGLEBACK, Slots.RB, -2.2f, RunScheme.GAP, "Fake right, pull the guard and tight end, cut back left."),
        run("duo", "Duo", OffConcept.INSIDE_RUN, Formation.SINGLEBACK, Slots.RB, 0.5f, RunScheme.ZONE, "Double teams inside. A downhill, between-the-tackles run."),
        run("draw", "HB Draw", OffConcept.INSIDE_RUN, Formation.DOUBLES, Slots.RB, 0f, RunScheme.DRAW, "Looks like a pass, then a delayed handoff. Great against rushers.",
            Slots.X to R.go, Slots.Z to R.go).copy(personnelOverride = Personnel.TEN),
        run("fb_dive", "FB Dive", OffConcept.INSIDE_RUN, Formation.GOAL_LINE, Slots.SL, 0.8f, RunScheme.GAP, "Quick hitter for short yardage."),
        // Outside runs
        run("outside_zone", "Outside Zone", OffConcept.OUTSIDE_RUN, Formation.SINGLEBACK, Slots.RB, 7f, RunScheme.OUTSIDE, "Everyone reaches right; back presses the edge then cuts."),
        run("toss", "Toss Sweep", OffConcept.OUTSIDE_RUN, Formation.I_FORM, Slots.RB, 10f, RunScheme.OUTSIDE, "Pitch to the back racing for the sideline."),
        run("stretch", "Stretch", OffConcept.OUTSIDE_RUN, Formation.PISTOL, Slots.RB, -8f, RunScheme.OUTSIDE, "Wide zone to the left from the pistol."),
        run("pin_pull", "Pin and Pull", OffConcept.OUTSIDE_RUN, Formation.SHOTGUN, Slots.RB, 8.5f, RunScheme.GAP, "Guards pull to the trips side to lead the way."),
        // Quick passes
        pass("slants", "Slants", OffConcept.QUICK_PASS, Formation.DOUBLES, listOf(Slots.X, Slots.Z, Slots.SL), "Everyone slants. Ball out fast, beats the blitz.",
            Slots.X to R.slant, Slots.SL to R.slant, Slots.Z to R.slant, Slots.TE to R.slant, Slots.RB to R.swing).copy(personnelOverride = Personnel.TEN),
        pass("stick", "Stick", OffConcept.QUICK_PASS, Formation.SHOTGUN, listOf(Slots.TE, Slots.SL, Slots.RB), "Tight end sits at 6, slot runs to the flat. Zone beater.",
            Slots.X to R.hitch, Slots.Z to R.go, Slots.SL to R.flat, Slots.TE to R.stick, Slots.RB to R.swing),
        pass("quick_outs", "Quick Outs", OffConcept.QUICK_PASS, Formation.DOUBLES, listOf(Slots.Z, Slots.X, Slots.SL), "Fast outs to both sidelines. Stops the clock.",
            Slots.X to R.quickOut, Slots.SL to R.hitch, Slots.Z to R.quickOut, Slots.TE to R.hitch, Slots.RB to R.flat),
        pass("spacing", "Spacing", OffConcept.QUICK_PASS, Formation.EMPTY, listOf(Slots.SL, Slots.TE, Slots.RB), "Five quick options spread across the field.",
            Slots.X to R.hitch, Slots.Z to R.hitch, Slots.SL to R.sit, Slots.TE to R.stick, Slots.RB to R.quickOut).copy(personnelOverride = Personnel.TEN),
        pass("snag", "Snag", OffConcept.QUICK_PASS, Formation.BUNCH, listOf(Slots.SL, Slots.TE, Slots.Z), "Bunch triangle: corner, snag and flat stretch one defender.",
            Slots.X to R.slant, Slots.Z to R.flat, Slots.SL to R.sit, Slots.TE to R.corner, Slots.RB to R.swing),
        // Medium passes
        pass("mesh", "Mesh", OffConcept.MEDIUM_PASS, Formation.DOUBLES, listOf(Slots.SL, Slots.TE, Slots.RB), "Two drags cross underneath. Man-coverage killer.",
            Slots.X to R.corner, Slots.SL to R.drag, Slots.TE to R.shallow, Slots.Z to R.dig, Slots.RB to R.swing),
        pass("curl_flat", "Curl Flat", OffConcept.MEDIUM_PASS, Formation.SHOTGUN, listOf(Slots.Z, Slots.SL, Slots.TE), "Curls at 10 with a flat underneath.",
            Slots.X to R.curl, Slots.Z to R.curl, Slots.SL to R.flat, Slots.TE to R.dig, Slots.RB to R.swing),
        pass("smash", "Smash", OffConcept.MEDIUM_PASS, Formation.DOUBLES, listOf(Slots.SL, Slots.X, Slots.TE), "Hitch under a corner route. Beats Cover 2.",
            Slots.X to R.hitch, Slots.SL to R.corner, Slots.Z to R.hitch, Slots.TE to R.corner, Slots.RB to R.flat),
        pass("levels", "Levels", OffConcept.MEDIUM_PASS, Formation.SHOTGUN, listOf(Slots.SL, Slots.TE, Slots.X), "Digs at two depths across the middle.",
            Slots.X to R.post, Slots.Z to R.go, Slots.SL to R.dig, Slots.TE to R.shallow, Slots.RB to R.swing),
        pass("y_cross", "Y-Cross", OffConcept.MEDIUM_PASS, Formation.BUNCH, listOf(Slots.TE, Slots.Z, Slots.X), "Tight end crosses deep to the far side behind the linebackers.",
            Slots.X to R.post, Slots.Z to R.corner, Slots.SL to R.flat, Slots.TE to R.cross, Slots.RB to R.swing),
        // Deep shots
        pass("four_verts", "Four Verticals", OffConcept.DEEP_SHOT, Formation.DOUBLES, listOf(Slots.SL, Slots.TE, Slots.X, Slots.Z), "Four receivers go deep. Pressure on the safeties.",
            Slots.X to R.go, Slots.SL to R.seam, Slots.TE to R.seam, Slots.Z to R.go, Slots.RB to R.flat).copy(personnelOverride = Personnel.TEN),
        pass("post_wheel", "Post Wheel", OffConcept.DEEP_SHOT, Formation.SHOTGUN, listOf(Slots.SL, Slots.Z, Slots.X), "Slot wheels up the sideline under a post.",
            Slots.X to R.go, Slots.Z to R.post, Slots.SL to R.wheel, Slots.TE to R.dig),
        pass("dagger", "Dagger", OffConcept.DEEP_SHOT, Formation.SHOTGUN, listOf(Slots.Z, Slots.SL, Slots.TE), "Seam clears the middle for a deep dig behind it.",
            Slots.X to R.go, Slots.Z to R.dig, Slots.SL to R.seam, Slots.TE to R.sit),
        pass("mills", "Mills", OffConcept.DEEP_SHOT, Formation.SINGLEBACK, listOf(Slots.Z, Slots.X, Slots.TE), "Post over a dig. Max protection buys time.",
            Slots.X to R.dig, Slots.Z to R.post, Slots.TE to R.release),
        pass("fades", "Fade Away", OffConcept.DEEP_SHOT, Formation.EMPTY, listOf(Slots.X, Slots.Z, Slots.SL), "Outside fades against press coverage.",
            Slots.X to R.go, Slots.Z to R.go, Slots.SL to R.seam, Slots.TE to R.stick, Slots.RB to R.hitch).copy(personnelOverride = Personnel.TEN),
        // Screens
        pass("rb_screen", "HB Screen", OffConcept.SCREEN, Formation.DOUBLES, listOf(Slots.RB), "Let the rush in, dump it to the back behind a wall.",
            Slots.X to R.go, Slots.Z to R.go, Slots.SL to R.release, Slots.TE to R.release, Slots.RB to R.rbScreen),
        pass("bubble", "Bubble Screen", OffConcept.SCREEN, Formation.SHOTGUN, listOf(Slots.SL), "Instant throw to the slot with two blockers in front.",
            Slots.X to R.go, Slots.Z to R.release, Slots.SL to R.bubble, Slots.TE to R.release),
        pass("tunnel", "WR Tunnel", OffConcept.SCREEN, Formation.DOUBLES, listOf(Slots.Z), "Outside receiver cuts inside behind the linemen.",
            Slots.X to R.go, Slots.SL to R.release, Slots.Z to R.tunnel, Slots.TE to R.release),
        pass("te_screen", "TE Screen", OffConcept.SCREEN, Formation.SINGLEBACK, listOf(Slots.TE), "Tight end slips out after a fake block.",
            Slots.X to R.go, Slots.Z to R.go, Slots.TE to R.teScreen),
        // Play action
        pass("pa_boot", "PA Boot", OffConcept.PLAY_ACTION, Formation.SINGLEBACK, listOf(Slots.TE, Slots.SL, Slots.X), "Fake the zone run, QB rolls out with a flood.",
            Slots.X to R.cross, Slots.Z to R.corner, Slots.TE to R.flat, Slots.SL to R.drag),
        pass("pa_post", "PA Post", OffConcept.PLAY_ACTION, Formation.I_FORM, listOf(Slots.Z, Slots.X), "Hard run fake, deep post behind the safeties.",
            Slots.X to R.dig, Slots.Z to R.post, Slots.TE to R.release),
        pass("pa_cross", "PA Deep Cross", OffConcept.PLAY_ACTION, Formation.PISTOL, listOf(Slots.X, Slots.TE, Slots.Z), "Fake, then a deep crosser into the vacated middle.",
            Slots.X to R.cross, Slots.Z to R.go, Slots.SL to R.drag, Slots.TE to R.flat),
        pass("pa_shot", "Max Pro Shot", OffConcept.PLAY_ACTION, Formation.I_FORM, listOf(Slots.Z, Slots.X), "Eight protect, two go deep. Home-run swing.",
            Slots.X to R.go, Slots.Z to R.go),
        pass("pa_flat", "PA Flat", OffConcept.PLAY_ACTION, Formation.GOAL_LINE, listOf(Slots.TE, Slots.SL), "Goal-line fake, tight end leaks to the flat.",
            Slots.TE to R.flat, Slots.SL to R.arrow, Slots.Z to R.slant),
        // QB runs and option
        run("zone_read", "Zone Read", OffConcept.QB_OPTION, Formation.DOUBLES, Slots.RB, 1.5f, RunScheme.OPTION, "QB reads the end: hand off or keep."),
        run("speed_option", "Speed Option", OffConcept.QB_OPTION, Formation.PISTOL, Slots.QB, 9f, RunScheme.OPTION, "QB attacks the edge with the back trailing for a pitch."),
        run("qb_power", "QB Power", OffConcept.QB_OPTION, Formation.SHOTGUN, Slots.QB, 2f, RunScheme.GAP, "Back leads, QB follows the pulling guard."),
        run("qb_draw", "QB Draw", OffConcept.QB_OPTION, Formation.EMPTY, Slots.QB, 0f, RunScheme.DRAW, "Spread them out, then the QB runs it up the gut.",
            Slots.X to R.go, Slots.Z to R.go, Slots.SL to R.seam).copy(personnelOverride = Personnel.TEN),
        run("qb_sneak", "QB Sneak", OffConcept.QB_OPTION, Formation.GOAL_LINE, Slots.QB, 0.4f, RunScheme.GAP, "Push the pile for a yard."),
        // Trick plays: big gains when the defense over-commits, disasters when it sniffs them out.
        pass("flea_flicker", "Flea Flicker", OffConcept.TRICK, Formation.SINGLEBACK, listOf(Slots.Z, Slots.X, Slots.TE), TrickPlay.FLEA_FLICKER.blurb,
            Slots.X to R.post, Slots.Z to R.go, Slots.TE to R.seam).copy(trick = TrickPlay.FLEA_FLICKER),
        pass("hb_pass", "HB Pass", OffConcept.TRICK, Formation.I_FORM, listOf(Slots.TE, Slots.Z, Slots.X), TrickPlay.HB_PASS.blurb,
            Slots.X to R.post, Slots.Z to R.go, Slots.TE to R.corner).copy(trick = TrickPlay.HB_PASS),
        pass("wr_pass", "WR Reverse Pass", OffConcept.TRICK, Formation.DOUBLES, listOf(Slots.Z, Slots.TE, Slots.SL), TrickPlay.WR_PASS.blurb,
            Slots.Z to R.post, Slots.TE to R.wheel, Slots.SL to R.drag).copy(trick = TrickPlay.WR_PASS),
        pass("double_pass", "Double Pass", OffConcept.TRICK, Formation.SHOTGUN, listOf(Slots.Z, Slots.SL, Slots.TE), TrickPlay.DOUBLE_PASS.blurb,
            Slots.Z to R.go, Slots.SL to R.post, Slots.TE to R.flat).copy(trick = TrickPlay.DOUBLE_PASS),
        pass("philly_special", "Philly Special", OffConcept.TRICK, Formation.SHOTGUN, listOf(Slots.QB, Slots.SL, Slots.Z), "Direct snap, pitch to the tight end, who throws back to the QB. Built for the goal line.",
            Slots.QB to R.quickOut, Slots.Z to R.go, Slots.SL to R.corner, Slots.X to R.slant).copy(trick = TrickPlay.PHILLY_SPECIAL),
        pass("hook_ladder", "Hook and Ladder", OffConcept.TRICK, Formation.DOUBLES, listOf(Slots.X, Slots.Z), TrickPlay.HOOK_AND_LADDER.blurb,
            Slots.X to R.curl, Slots.SL to R.arrow, Slots.Z to R.go, Slots.TE to R.seam, Slots.RB to R.swing).copy(trick = TrickPlay.HOOK_AND_LADDER),
        run("reverse", "WR Reverse", OffConcept.TRICK, Formation.SINGLEBACK, Slots.Z, -10f, RunScheme.OUTSIDE, TrickPlay.REVERSE.blurb).copy(trick = TrickPlay.REVERSE),
        run("double_reverse", "Double Reverse", OffConcept.TRICK, Formation.SINGLEBACK, Slots.Z, -10f, RunScheme.OUTSIDE, TrickPlay.DOUBLE_REVERSE.blurb).copy(trick = TrickPlay.DOUBLE_REVERSE),
        run("end_around", "End-Around", OffConcept.TRICK, Formation.PISTOL, Slots.Z, -10f, RunScheme.OUTSIDE, TrickPlay.END_AROUND.blurb).copy(trick = TrickPlay.END_AROUND),
        run("statue", "Statue of Liberty", OffConcept.TRICK, Formation.SINGLEBACK, Slots.RB, -7f, RunScheme.OUTSIDE, TrickPlay.STATUE_OF_LIBERTY.blurb,
            Slots.X to R.go, Slots.Z to R.go).copy(trick = TrickPlay.STATUE_OF_LIBERTY),
    )

    private val byId = offense.associateBy { it.id }
    fun off(id: String) = byId[id] ?: offense.first()
    fun offOrNull(id: String): OffPlay? = byId[id]
    fun forConcept(c: OffConcept, nearGoal: Boolean = false) = offense.filter { it.concept == c && (nearGoal || it.formation != Formation.GOAL_LINE) }
    fun forFormation(f: Formation) = offense.filter { it.formation == f }
    /** Plays called from a personnel package (goal-line sets only near the goal line, like [forConcept]). */
    fun forPersonnel(p: Personnel, nearGoal: Boolean = false) = offense.filter { it.personnel == p && (nearGoal || it.formation != Formation.GOAL_LINE) }

    // ---------- defense ----------

    val defense: List<DefPlay> = DefPlays.all
    fun def(id: String) = defense.firstOrNull { it.id == id } ?: defense.first()
    fun defOrNull(id: String): DefPlay? = defense.firstOrNull { it.id == id }
    fun forCategory(c: DefCall) = defense.filter { it.category == c }
}

/** A zone landmark (where a dropping defender goes) in yards. */
data class Zone(val at: Pt, val deep: Boolean, val flat: Boolean = false)

/**
 * A defensive call. [category] drives the call matchup; [man] says whether coverage is man;
 * [rushers] lists which defenders rush (slot keys); [zones] gives droppers' landmarks.
 */
data class DefPlay(
    val id: String,
    val name: String,
    val category: DefCall,
    val man: Boolean,
    val rushers: List<String>,
    val zones: Map<String, Zone> = emptyMap(),
    val blurb: String = "",
    /** Drawn defenses can be tied to one personnel package; null = whatever matches the offense. */
    val pkg: DefPackage? = null,
)

object DefPlays {
    private val front4 = listOf("DE_L", "DT_L", "DT_R", "DE_R")
    private fun z(x: Float, y: Float, deep: Boolean = false, flat: Boolean = false) = Zone(Pt(x, y), deep, flat)

    private val cover3 = mapOf(
        "CB_L" to z(-17f, 16f, true), "CB_R" to z(17f, 16f, true), "FS" to z(0f, 18f, true),
        "SS" to z(13f, 5f, flat = true), "LB_W" to z(-12f, 5f, flat = true), "LB_M" to z(-3f, 8f), "NB" to z(5f, 8f),
    )
    private val cover2 = mapOf(
        "CB_L" to z(-18f, 4f, flat = true), "CB_R" to z(18f, 4f, flat = true), "FS" to z(-12f, 19f, true), "SS" to z(12f, 19f, true),
        "LB_W" to z(-8f, 8f), "LB_M" to z(0f, 10f), "NB" to z(8f, 8f),
    )
    private val tampa2 = cover2 + ("LB_M" to z(0f, 16f, true))
    private val cover4 = mapOf(
        "CB_L" to z(-18f, 18f, true), "CB_R" to z(18f, 18f, true), "FS" to z(-7f, 17f, true), "SS" to z(7f, 17f, true),
        "LB_W" to z(-13f, 5f, flat = true), "LB_M" to z(0f, 8f), "NB" to z(13f, 5f, flat = true),
    )
    private val prevent = mapOf(
        "CB_L" to z(-18f, 22f, true), "CB_R" to z(18f, 22f, true), "FS" to z(-6f, 28f, true), "SS" to z(6f, 28f, true),
        "LB_W" to z(-12f, 10f), "LB_M" to z(0f, 14f), "NB" to z(12f, 10f), "DE_L" to z(-5f, 6f),
    )

    val all = listOf(
        DefPlay("c3_sky", "Cover 3 Sky", DefCall.BASE_ZONE, false, front4, cover3, "Three deep, four under. Safe against the deep ball."),
        DefPlay("c3_buzz", "Cover 3 Buzz", DefCall.BASE_ZONE, false, front4, cover3 + ("SS" to z(6f, 8f)), "Safety buzzes to the hook. Tougher on crossers."),
        DefPlay("c3_match", "Cover 3 Match", DefCall.BASE_ZONE, false, front4, cover3 + ("LB_M" to z(0f, 10f)), "Zone that turns into man once routes declare."),
        DefPlay("c2_zone", "Cover 2", DefCall.TWO_DEEP, false, front4, cover2, "Two deep halves, corners sink the flats."),
        DefPlay("tampa2", "Tampa 2", DefCall.TWO_DEEP, false, front4, tampa2, "Middle linebacker runs the deep middle."),
        DefPlay("c4", "Cover 4 Quarters", DefCall.TWO_DEEP, false, front4, cover4, "Four deep quarters. Stops verticals, safeties fit the run."),
        DefPlay("c1_press", "Cover 1 Press", DefCall.MAN_PRESS, true, front4, mapOf("FS" to z(0f, 18f, true), "LB_W" to z(-4f, 7f)), "Press man with a single high safety."),
        DefPlay("c1_robber", "Cover 1 Robber", DefCall.MAN_PRESS, true, front4, mapOf("FS" to z(0f, 18f, true), "LB_W" to z(0f, 11f)), "Man with a robber jumping crossing routes."),
        DefPlay("2_man", "2 Man Under", DefCall.MAN_PRESS, true, front4, mapOf("FS" to z(-12f, 19f, true), "SS" to z(12f, 19f, true)), "Trail man underneath, two safeties over the top."),
        DefPlay("c0_blitz", "Cover 0 Blitz", DefCall.BLITZ, true, front4 + listOf("LB_W", "LB_M"), emptyMap(), "Six rush, no safety help. All or nothing."),
        DefPlay("fire_zone", "Fire Zone 3", DefCall.BLITZ, false, listOf("DE_L", "DT_L", "DT_R", "LB_W", "LB_M"),
            mapOf("CB_L" to z(-17f, 16f, true), "CB_R" to z(17f, 16f, true), "FS" to z(0f, 18f, true), "DE_R" to z(10f, 4f, flat = true), "SS" to z(-8f, 6f), "NB" to z(8f, 7f)),
            "Five-man pressure with zone behind it. An end drops into coverage."),
        DefPlay("nickel_blitz", "Nickel Blitz", DefCall.BLITZ, true, front4 + listOf("NB"), mapOf("FS" to z(0f, 18f, true)), "Slot corner comes off the edge."),
        DefPlay("pinch", "Run Blitz Pinch", DefCall.RUN_STUFF, false, front4 + listOf("LB_M"), cover3, "Line slants inside, linebacker shoots the gap."),
        DefPlay("stunt_fill", "Stunt and Fill", DefCall.RUN_STUFF, false, front4, cover3 + ("SS" to z(3f, 4f)), "Twist up front, safety fills the alley."),
        DefPlay("robber_44", "4-4 Robber", DefCall.RUN_STUFF, false, front4, cover3 + ("SS" to z(2f, 3f)) + ("NB" to z(4f, 4f)), "Eight in the box to stuff the run."),
        DefPlay("prevent", "Prevent", DefCall.PREVENT, false, listOf("DT_L", "DT_R", "DE_R"), prevent, "Three rush, everyone deep. Give up the short stuff."),
        DefPlay("gl_62", "Goal Line 6-2", DefCall.GOAL_LINE, true, front4 + listOf("LB_W"), emptyMap(), "Heavy front for the goal line."),
        DefPlay("gl_zone", "Goal Line Zone", DefCall.GOAL_LINE, false, front4, mapOf("CB_L" to z(-10f, 4f), "CB_R" to z(10f, 4f), "FS" to z(0f, 6f), "SS" to z(5f, 3f), "LB_W" to z(-4f, 3f), "LB_M" to z(0f, 3f), "NB" to z(4f, 3f)), "Zone wall at the goal line."),
    )
}
