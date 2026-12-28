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
        Formation.GUN_TREY -> { // Gun Trey Open: tight end on the line, a second one off his hip, receiver wide (3x1, 12 personnel)
            put(Slots.QB, "QB", 0f, -5f); put(Slots.RB, "RB", -1.8f, -5f)
            put(Slots.X, "WR", -21f, -0.6f); put(Slots.TE, "TE", 7f, -0.9f); put(Slots.SL, "TE", 9.4f, -1.9f); put(Slots.Z, "WR", 20f, -0.6f)
        }
        Formation.GUN_SPLIT -> { // Gun Split Backs: a back on each side of the QB
            put(Slots.QB, "QB", 0f, -5f); put(Slots.SL, "FB", -2.3f, -5f); put(Slots.RB, "RB", 2.3f, -5f)
            put(Slots.X, "WR", -21f, -0.6f); put(Slots.Z, "WR", 21f, -1.2f); put(Slots.TE, "TE", 7f, -0.9f)
        }
        Formation.PISTOL_WING -> { // Pistol with a wing tight end off the left tackle
            put(Slots.QB, "QB", 0f, -4f); put(Slots.RB, "RB", 0f, -7f)
            put(Slots.X, "WR", -21f, -0.6f); put(Slots.SL, "TE", -6.4f, -1.7f); put(Slots.TE, "TE", 7f, -0.9f); put(Slots.Z, "WR", 21f, -1.2f)
        }
        Formation.SINGLEBACK_DOUBLES -> { // Under center, 2x2: slot left, tight end right
            put(Slots.QB, "QB", 0f, -1.3f); put(Slots.RB, "RB", 0f, -6.5f)
            put(Slots.X, "WR", -21f, -0.6f); put(Slots.SL, "WR", -13f, -1.2f); put(Slots.TE, "TE", 7f, -0.9f); put(Slots.Z, "WR", 21f, -0.6f)
        }
        Formation.SINGLEBACK_TRIPS -> { // Under center, three to the right
            put(Slots.QB, "QB", 0f, -1.3f); put(Slots.RB, "RB", 0f, -6.5f)
            put(Slots.X, "WR", -21f, -0.6f); put(Slots.TE, "TE", 7f, -0.9f); put(Slots.SL, "WR", 14f, -1.2f); put(Slots.Z, "WR", 21f, -0.6f)
        }
        Formation.I_TWINS -> { // I-formation with both receivers to the left, tight end right
            put(Slots.QB, "QB", 0f, -1.3f); put(Slots.SL, "FB", 0f, -4.2f); put(Slots.RB, "RB", 0f, -7f)
            put(Slots.Z, "WR", -21f, -0.6f); put(Slots.X, "WR", -14f, -1.2f); put(Slots.TE, "TE", 7f, -0.9f)
        }
        Formation.STRONG_I -> { // Fullback offset to the tight end side
            put(Slots.QB, "QB", 0f, -1.3f); put(Slots.SL, "FB", 2.3f, -4.2f); put(Slots.RB, "RB", 0f, -7f)
            put(Slots.X, "WR", -21f, -0.6f); put(Slots.Z, "WR", 21f, -1.2f); put(Slots.TE, "TE", 7f, -0.9f)
        }
        Formation.WEAK_I -> { // Fullback offset away from the tight end
            put(Slots.QB, "QB", 0f, -1.3f); put(Slots.SL, "FB", -2.3f, -4.2f); put(Slots.RB, "RB", 0f, -7f)
            put(Slots.X, "WR", -21f, -0.6f); put(Slots.Z, "WR", 21f, -1.2f); put(Slots.TE, "TE", 7f, -0.9f)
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
    val slant = r("Slant", 1, 0f to 2f, -5f to 5f)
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
    val rbScreen = r("Screen", 0, 2f to -1f, 5.5f to -0.3f)
    val teScreen = r("Screen", 0, 1f to -1.5f, 4f to -1f)
    val release = r("Release", 1, 0f to 7f)
    val fade = r("Fade", 3, 1.5f to 10f, 3f to 32f)
    val outUp = r("Out & up", 3, 0f to 6f, 3f to 6.5f, 4f to 30f)
    val sluggo = r("Sluggo", 3, -3f to 4f, -2.5f to 30f)
    val hitchGo = r("Hitch & go", 3, 0f to 6f, -0.3f to 5.5f, 0.5f to 30f)
    val postCorner = r("Post-corner", 3, 0f to 11f, -3f to 15f, 7f to 26f)
    val skinnyPost = r("Skinny post", 3, 0f to 10f, -3f to 30f)
    val bender = r("Bender", 3, 0f to 12f, -4f to 24f)
    val deepOut = r("Deep out", 2, 0f to 15f, 6f to 15f)
    val bench = r("Bench", 2, 0f to 10f, 6f to 13f)
    val sail = r("Sail", 2, 0f to 7f, 9f to 15f)
    val whip = r("Whip", 1, -3f to 4f, 1.5f to 4.5f)
    val inBreak = r("In", 1, 0f to 6f, -8f to 6.5f)
    val angle = r("Angle", 1, 3f to 1f, 1f to 5f, -4f to 7f)
    val delay = r("Delay", 1, 0f to 0.5f, -1f to 3f, -3f to 5f)
    val leak = r("Leak", 2, -3f to 3f, -20f to 14f)
}


/** Builders for formation versions of a play: the same design called from another formation. */
private fun Formation.key() = name.lowercase()

/** Where a jet-motion player is at the snap: in front of the QB, running across. */
private fun jetSpots(f: Formation): Map<String, FormationSpot> {
    val m = LinkedHashMap(formationSpots(f))
    val qbY = m.getValue(Slots.QB).at.y
    m[Slots.Z] = FormationSpot("WR", Pt(1.2f, if (qbY < -3f) -2.6f else -2.3f))
    return m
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
    /**
     * The design this play is a version of: the same concept called from another formation keeps its design
     * ("mesh" from Gun Doubles and from Singleback Doubles), so it beats the same coverages.
     */
    val design: String = id,
) {
    val isPass get() = run == null
    val isCustom get() = id.startsWith(CustomPlays.OFF_PREFIX)

    /** Where everyone lines up at the snap, and who (WR, TE, FB...) is in each spot. */
    fun lineup(): Map<String, FormationSpot> {
        val base = spots ?: formationSpots(formation)
        return personnelOverride?.let { Personnel.relabel(base, it) } ?: base
    }

    /** The name with its formation when another formation has a play of the same name ("Mesh · Trips"). */
    val fullName: String get() = if (design != id && Playbook.offOrNull(design)?.name == name) "$name · ${formation.short}" else name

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

    /** The original playbook (ids never change: saves, call sheets and tests refer to them). */
    private val core: List<OffPlay> = listOf(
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

    /** New designs (December 2026 playbook expansion). */
    private val designs: List<OffPlay> = listOf(
        // Inside runs
        run("iso", "Iso", OffConcept.INSIDE_RUN, Formation.I_FORM, Slots.RB, 1.2f, RunScheme.GAP, "Fullback leads straight up the A-gap and hits the linebacker."),
        run("trap", "Trap", OffConcept.INSIDE_RUN, Formation.SINGLEBACK, Slots.RB, -0.8f, RunScheme.GAP, "Let the tackle in free, then a pulling guard traps him. Quick hitter inside."),
        run("split_zone", "Split Zone", OffConcept.INSIDE_RUN, Formation.PISTOL_WING, Slots.RB, 1.8f, RunScheme.ZONE, "Zone right while the wing comes across to seal the backside end."),
        run("wham", "Wham", OffConcept.INSIDE_RUN, Formation.SINGLEBACK_TRIPS, Slots.RB, 0.6f, RunScheme.GAP, "Tight end comes across to blast the nose tackle. Up the middle."),
        run("counter_trey", "Counter Trey", OffConcept.INSIDE_RUN, Formation.GUN_TREY, Slots.RB, -2.6f, RunScheme.GAP, "Guard and tackle pull to the weak side; back takes a counter step and follows."),
        run("lead_draw", "Lead Draw", OffConcept.INSIDE_RUN, Formation.GUN_SPLIT, Slots.RB, 0.4f, RunScheme.DRAW, "Pass set, then the second back leads through the middle on a draw.",
            Slots.X to R.go, Slots.Z to R.go),
        run("dart", "Dart", OffConcept.INSIDE_RUN, Formation.DOUBLES, Slots.RB, -1.6f, RunScheme.GAP, "Backside tackle pulls inside: a quick gap run from the gun."),
        // Outside runs
        run("jet_sweep", "Jet Sweep", OffConcept.OUTSIDE_RUN, Formation.SHOTGUN, Slots.Z, -11f, RunScheme.OUTSIDE, "Receiver in jet motion takes the handoff at full speed around the end.")
            .copy(spots = jetSpots(Formation.SHOTGUN), motion = PreSnapMotion(Slots.Z, Pt(21f, -1.2f))),
        run("crack_toss", "Crack Toss", OffConcept.OUTSIDE_RUN, Formation.SINGLEBACK_DOUBLES, Slots.RB, 10f, RunScheme.OUTSIDE, "Receivers crack down on the linebackers, tackle pulls around for the corner."),
        run("buck_sweep", "Buck Sweep", OffConcept.OUTSIDE_RUN, Formation.STRONG_I, Slots.RB, 8f, RunScheme.GAP, "Both guards pull and lead around the strong side."),
        run("weak_stretch", "Weak Stretch", OffConcept.OUTSIDE_RUN, Formation.WEAK_I, Slots.RB, -8f, RunScheme.OUTSIDE, "Wide zone to the side away from the tight end, fullback cuts the end."),
        run("pitch_crack", "Pitch Crack", OffConcept.OUTSIDE_RUN, Formation.GUN_TREY, Slots.RB, 10f, RunScheme.OUTSIDE, "Quick pitch to the two-tight-end side with the receiver cracking inside."),
        // Quick passes
        pass("all_hitch", "All Hitch", OffConcept.QUICK_PASS, Formation.DOUBLES, listOf(Slots.SL, Slots.X, Slots.TE), "Every receiver stops at 6. Takes what soft coverage gives.",
            Slots.X to R.hitch, Slots.SL to R.hitch, Slots.Z to R.hitch, Slots.TE to R.hitch, Slots.RB to R.flat).copy(personnelOverride = Personnel.TEN),
        pass("slant_flat", "Slant Flat", OffConcept.QUICK_PASS, Formation.SHOTGUN, listOf(Slots.Z, Slots.SL), "Slant over a flat: the defender in between has to pick one.",
            Slots.X to R.slant, Slots.Z to R.slant, Slots.SL to R.flat, Slots.TE to R.stick, Slots.RB to R.swing),
        pass("texas", "Texas", OffConcept.QUICK_PASS, Formation.GUN_SPLIT, listOf(Slots.RB, Slots.TE, Slots.Z), "Back runs an angle route into the middle behind the linebackers.",
            Slots.X to R.go, Slots.Z to R.curl, Slots.TE to R.seam, Slots.RB to R.angle, Slots.SL to R.flat),
        pass("whip", "Whip", OffConcept.QUICK_PASS, Formation.BUNCH, listOf(Slots.SL, Slots.TE), "Slot fakes inside, whips back out. Beats tight man coverage.",
            Slots.X to R.slant, Slots.Z to R.go, Slots.SL to R.whip, Slots.TE to R.sit, Slots.RB to R.swing),
        pass("ins_outs", "Ins and Outs", OffConcept.QUICK_PASS, Formation.SINGLEBACK_DOUBLES, listOf(Slots.SL, Slots.TE, Slots.X), "Slots break in at 6, outside receivers sit. Quick read, ball out on time.",
            Slots.X to R.quickOut, Slots.SL to R.inBreak, Slots.TE to R.inBreak, Slots.Z to R.quickOut, Slots.RB to R.delay),
        pass("y_option", "Y-Option", OffConcept.QUICK_PASS, Formation.GUN_TREY, listOf(Slots.TE, Slots.SL), "Tight end reads his defender: breaks in or out, whichever way is open.",
            Slots.X to R.go, Slots.TE to R.sit, Slots.SL to R.flat, Slots.Z to R.go, Slots.RB to R.swing),
        // Medium passes
        pass("drive", "Drive", OffConcept.MEDIUM_PASS, Formation.SHOTGUN, listOf(Slots.TE, Slots.SL, Slots.Z), "Shallow under a dig. Hi-lo on the middle linebacker.",
            Slots.X to R.go, Slots.Z to R.dig, Slots.SL to R.shallow, Slots.TE to R.dig, Slots.RB to R.flat),
        pass("shallow_cross", "Shallow Cross", OffConcept.MEDIUM_PASS, Formation.DOUBLES, listOf(Slots.SL, Slots.TE, Slots.X), "Shallow crosser, a dig over it and a clear-out go. Man and zone answer.",
            Slots.X to R.dig, Slots.SL to R.shallow, Slots.Z to R.go, Slots.TE to R.sit, Slots.RB to R.swing),
        pass("flood", "Flood", OffConcept.MEDIUM_PASS, Formation.SINGLEBACK_TRIPS, listOf(Slots.SL, Slots.TE, Slots.Z), "Three levels to one side: go, sail and flat. Floods the zone.",
            Slots.X to R.dig, Slots.Z to R.go, Slots.SL to R.sail, Slots.TE to R.flat, Slots.RB to R.delay),
        pass("hank", "Hank", OffConcept.MEDIUM_PASS, Formation.DOUBLES, listOf(Slots.SL, Slots.TE, Slots.RB), "Curls outside, a seat route in the middle, the back swings out.",
            Slots.X to R.curl, Slots.SL to R.sit, Slots.Z to R.curl, Slots.TE to R.curl, Slots.RB to R.swing),
        pass("bench", "Bench", OffConcept.MEDIUM_PASS, Formation.GUN_TREY, listOf(Slots.SL, Slots.Z), "Inside man runs a 12-yard out to the sideline behind a hitch.",
            Slots.X to R.dig, Slots.Z to R.hitch, Slots.SL to R.bench, Slots.TE to R.flat, Slots.RB to R.swing),
        pass("deep_outs", "Deep Outs", OffConcept.MEDIUM_PASS, Formation.SINGLEBACK_DOUBLES, listOf(Slots.Z, Slots.X), "Fifteen-yard outs on both sides. Gets out of bounds.",
            Slots.X to R.deepOut, Slots.SL to R.curl, Slots.Z to R.deepOut, Slots.TE to R.flat, Slots.RB to R.delay),
        pass("rb_angle", "HB Angle", OffConcept.MEDIUM_PASS, Formation.EMPTY, listOf(Slots.RB, Slots.SL, Slots.TE), "Back splits out wide, then angles back inside on a linebacker.",
            Slots.X to R.go, Slots.Z to R.go, Slots.SL to R.dig, Slots.TE to R.sit, Slots.RB to R.angle),
        // Deep shots
        pass("double_post", "Double Post", OffConcept.DEEP_SHOT, Formation.DOUBLES, listOf(Slots.SL, Slots.X), "Two posts on one side split the deep safety.",
            Slots.X to R.post, Slots.SL to R.skinnyPost, Slots.Z to R.dig, Slots.TE to R.sit, Slots.RB to R.swing),
        pass("scissors", "Scissors", OffConcept.DEEP_SHOT, Formation.SINGLEBACK_DOUBLES, listOf(Slots.SL, Slots.X), "Post outside, corner inside: they cross and leave the safety guessing.",
            Slots.X to R.post, Slots.SL to R.corner, Slots.Z to R.dig, Slots.TE to R.release),
        pass("sluggo", "Sluggo Seam", OffConcept.DEEP_SHOT, Formation.SHOTGUN, listOf(Slots.Z, Slots.SL), "Sell the slant, then go deep. Punishes jumpy corners.",
            Slots.X to R.slant, Slots.Z to R.sluggo, Slots.SL to R.seam, Slots.TE to R.sit, Slots.RB to R.swing),
        pass("double_move", "Hitch and Go", OffConcept.DEEP_SHOT, Formation.DOUBLES, listOf(Slots.X, Slots.Z), "Pump the hitch, receivers take off. The corner bites, it's over his head.",
            Slots.X to R.hitchGo, Slots.SL to R.hitch, Slots.Z to R.outUp, Slots.TE to R.hitch),
        pass("post_corner", "Post-Corner", OffConcept.DEEP_SHOT, Formation.SINGLEBACK_TRIPS, listOf(Slots.SL, Slots.Z), "Break to the post, then snap back to the corner. Beats a robbing safety.",
            Slots.X to R.dig, Slots.Z to R.go, Slots.SL to R.postCorner, Slots.TE to R.release),
        pass("verts_bender", "Verts Bender", OffConcept.DEEP_SHOT, Formation.GUN_TREY, listOf(Slots.SL, Slots.TE, Slots.Z), "Four verticals, but the inside man bends away from the safety.",
            Slots.X to R.go, Slots.TE to R.bender, Slots.SL to R.seam, Slots.Z to R.go, Slots.RB to R.swing),
        // Screens
        pass("jailbreak", "Jailbreak Screen", OffConcept.SCREEN, Formation.SHOTGUN, listOf(Slots.Z), "Receiver comes back inside while the line releases to lead upfield.",
            Slots.X to R.go, Slots.SL to R.release, Slots.Z to R.tunnel, Slots.TE to R.release),
        pass("slip_screen", "Slip Screen", OffConcept.SCREEN, Formation.SINGLEBACK_TRIPS, listOf(Slots.RB), "Back slips out to the weak side behind two linemen.",
            Slots.X to R.go, Slots.Z to R.go, Slots.SL to R.release, Slots.RB to R.rbScreen),
        pass("swing_screen", "Swing Screen", OffConcept.SCREEN, Formation.EMPTY, listOf(Slots.RB), "Back swings wide with receivers blocking in front of him.",
            Slots.X to R.release, Slots.Z to R.go, Slots.SL to R.release, Slots.TE to R.release, Slots.RB to R.swing).copy(personnelOverride = Personnel.TEN),
        pass("fb_screen", "FB Screen", OffConcept.SCREEN, Formation.I_FORM, listOf(Slots.SL), "Nobody covers the fullback. He slips out behind the line.",
            Slots.X to R.go, Slots.Z to R.go, Slots.SL to R.rbScreen, Slots.TE to R.release),
        // Play action
        pass("pa_yankee", "PA Yankee", OffConcept.PLAY_ACTION, Formation.STRONG_I, listOf(Slots.Z, Slots.X), "Two deep crossers off a hard run fake: a post and a deep over.",
            Slots.X to R.cross, Slots.Z to R.post, Slots.TE to R.release),
        pass("pa_leak", "PA TE Leak", OffConcept.PLAY_ACTION, Formation.SINGLEBACK, listOf(Slots.SL, Slots.X), "Fake the stretch, the backside tight end leaks across all alone.",
            Slots.X to R.post, Slots.Z to R.dig, Slots.SL to R.leak, Slots.TE to R.release),
        pass("pa_scissors", "PA Scissors", OffConcept.PLAY_ACTION, Formation.PISTOL_WING, listOf(Slots.Z, Slots.TE), "Run fake, then a post and corner cross deep.",
            Slots.X to R.dig, Slots.Z to R.post, Slots.TE to R.corner, Slots.SL to R.flat),
        pass("pa_switch", "PA Switch Verts", OffConcept.PLAY_ACTION, Formation.SINGLEBACK_DOUBLES, listOf(Slots.SL, Slots.Z), "Fake, receivers swap lanes going deep. Confuses the deep thirds.",
            Slots.X to R.seam, Slots.SL to R.go, Slots.Z to R.go, Slots.TE to R.flat),
        pass("pa_slide", "PA Slide", OffConcept.PLAY_ACTION, Formation.GUN_SPLIT, listOf(Slots.SL, Slots.TE), "Fake the lead run, fullback slides to the flat behind the rush.",
            Slots.X to R.go, Slots.Z to R.dig, Slots.TE to R.cross, Slots.SL to R.flat),
        // QB runs and option
        run("inverted_veer", "Inverted Veer", OffConcept.QB_OPTION, Formation.SHOTGUN, Slots.QB, 1.2f, RunScheme.OPTION, "Back sweeps wide to hold the end, QB keeps it up the middle behind a pulling guard."),
        run("midline", "Midline Option", OffConcept.QB_OPTION, Formation.PISTOL, Slots.RB, 0.3f, RunScheme.OPTION, "QB reads the defensive tackle: give it inside or keep it."),
        run("qb_counter", "QB Counter", OffConcept.QB_OPTION, Formation.GUN_SPLIT, Slots.QB, -2.4f, RunScheme.GAP, "Backs fake one way, QB follows two pullers back the other."),
        // 13 personnel (three tight ends): short yardage muscle and play action off it.
        run("jumbo_power", "Jumbo Power", OffConcept.INSIDE_RUN, Formation.SINGLEBACK, Slots.RB, 2.2f, RunScheme.GAP, "Three tight ends, guard pulls, back hits the B-gap. Short yardage.")
            .copy(personnelOverride = Personnel.THIRTEEN, design = "power_o"),
        run("jumbo_zone", "Jumbo Zone", OffConcept.INSIDE_RUN, Formation.GUN_TREY, Slots.RB, 1.5f, RunScheme.ZONE, "Zone run with three tight ends to wall off the edge.")
            .copy(personnelOverride = Personnel.THIRTEEN, design = "inside_zone"),
        run("jumbo_toss", "Jumbo Toss", OffConcept.OUTSIDE_RUN, Formation.SINGLEBACK, Slots.RB, 10f, RunScheme.OUTSIDE, "Pitch outside behind three tight ends.")
            .copy(personnelOverride = Personnel.THIRTEEN, design = "toss"),
        pass("pa_jumbo", "PA Jumbo Pop", OffConcept.PLAY_ACTION, Formation.SINGLEBACK, listOf(Slots.TE, Slots.X), "Everyone sells the run, then a tight end pops up the seam.",
            Slots.TE to R.seam, Slots.X to R.flat, Slots.Z to R.post).copy(personnelOverride = Personnel.THIRTEEN),
        run("triple_option", "Triple Option", OffConcept.QB_OPTION, Formation.GUN_SPLIT, Slots.RB, 2f, RunScheme.OPTION, "Give, keep or pitch: the QB reads two defenders."),
    )

    /** Formation versions of a design: same routes and reads, a different look for the defense. */
    private fun alt(base: OffPlay, f: Formation, p: Personnel? = null, fix: Map<String, RouteDef?> = emptyMap()): OffPlay {
        val fb = formationSpots(f)[Slots.SL]?.label == "FB"
        val routes = (base.routes + fix).filterValues { it != null }.mapValues { it.value!! }.toMutableMap()
        // A fullback in the slot spot runs short: no seams or posts from the backfield.
        if (fb) routes[Slots.SL]?.let { if (it.depth >= 2) routes[Slots.SL] = Routes.flat }
        val reads = base.reads.filter { it == Slots.QB || it in routes }.ifEmpty { routes.keys.take(2) }
        return base.copy(
            id = "${base.id}_${f.key()}", formation = f, routes = routes, reads = reads,
            personnelOverride = p, spots = null, motion = null, design = base.design,
        )
    }

    private val variants: List<OffPlay> by lazy {
        val b = (core + designs).associateBy { it.id }
        fun v(id: String, vararg fs: Formation) = fs.map { alt(b.getValue(id), it) }
        fun v10(id: String, vararg fs: Formation) = fs.map { alt(b.getValue(id), it, Personnel.TEN) }
        listOf(
            // Inside runs
            v("inside_zone", Formation.SHOTGUN, Formation.SINGLEBACK_DOUBLES, Formation.GUN_TREY, Formation.WEAK_I),
            v("power_o", Formation.STRONG_I, Formation.GUN_TREY, Formation.PISTOL_WING),
            v("counter", Formation.PISTOL, Formation.GUN_TREY, Formation.SINGLEBACK_TRIPS),
            v("duo", Formation.I_FORM, Formation.PISTOL_WING, Formation.I_TWINS),
            v("iso", Formation.STRONG_I, Formation.WEAK_I, Formation.I_TWINS),
            v("trap", Formation.SINGLEBACK_DOUBLES, Formation.DOUBLES),
            v("split_zone", Formation.GUN_TREY, Formation.SINGLEBACK),
            v("draw", Formation.SHOTGUN, Formation.SINGLEBACK_DOUBLES),
            // Outside runs
            v("outside_zone", Formation.SHOTGUN, Formation.PISTOL_WING, Formation.SINGLEBACK_TRIPS),
            v("toss", Formation.STRONG_I, Formation.I_TWINS, Formation.SINGLEBACK_DOUBLES),
            v("stretch", Formation.SINGLEBACK, Formation.GUN_TREY),
            v("pin_pull", Formation.DOUBLES, Formation.GUN_TREY),
            v("buck_sweep", Formation.SINGLEBACK, Formation.PISTOL_WING),
            listOf(Formation.SINGLEBACK_TRIPS, Formation.PISTOL, Formation.BUNCH).map { f ->
                alt(b.getValue("jet_sweep"), f).copy(spots = jetSpots(f), motion = PreSnapMotion(Slots.Z, formationSpots(f).getValue(Slots.Z).at))
            },
            // Quick passes
            v("slants", Formation.SHOTGUN, Formation.SINGLEBACK_DOUBLES, Formation.BUNCH),
            v("stick", Formation.DOUBLES, Formation.SINGLEBACK_TRIPS, Formation.GUN_TREY, Formation.I_TWINS),
            v("quick_outs", Formation.SINGLEBACK_DOUBLES, Formation.EMPTY),
            v("spacing", Formation.BUNCH, Formation.SHOTGUN),
            v("snag", Formation.SHOTGUN, Formation.SINGLEBACK_TRIPS),
            v("slant_flat", Formation.DOUBLES, Formation.I_FORM, Formation.PISTOL),
            v("texas", Formation.DOUBLES, Formation.SINGLEBACK),
            v("all_hitch", Formation.EMPTY),
            // Medium passes
            v("mesh", Formation.SHOTGUN, Formation.BUNCH, Formation.SINGLEBACK_DOUBLES, Formation.EMPTY),
            v("curl_flat", Formation.DOUBLES, Formation.SINGLEBACK_DOUBLES, Formation.I_TWINS),
            v("smash", Formation.SHOTGUN, Formation.SINGLEBACK_DOUBLES, Formation.PISTOL),
            v("levels", Formation.DOUBLES, Formation.EMPTY),
            v("y_cross", Formation.SHOTGUN, Formation.SINGLEBACK_TRIPS, Formation.GUN_TREY),
            v("drive", Formation.DOUBLES, Formation.BUNCH, Formation.PISTOL),
            v("shallow_cross", Formation.SINGLEBACK_DOUBLES, Formation.SHOTGUN),
            v("flood", Formation.SHOTGUN), listOf(alt(b.getValue("flood"), Formation.STRONG_I, fix = mapOf(Slots.TE to Routes.sail, Slots.SL to Routes.flat))),
            // Deep shots
            v("four_verts", Formation.SHOTGUN, Formation.SINGLEBACK_DOUBLES),
            v10("four_verts", Formation.EMPTY),
            v("post_wheel", Formation.DOUBLES, Formation.BUNCH),
            v("dagger", Formation.DOUBLES, Formation.SINGLEBACK_TRIPS),
            v("mills", Formation.I_FORM, Formation.SINGLEBACK_DOUBLES),
            v("double_post", Formation.SHOTGUN),
            // Screens
            v("rb_screen", Formation.SHOTGUN, Formation.PISTOL, Formation.SINGLEBACK_DOUBLES),
            v("bubble", Formation.DOUBLES, Formation.BUNCH, Formation.SINGLEBACK_TRIPS),
            v("tunnel", Formation.SINGLEBACK_DOUBLES, Formation.EMPTY),
            v("te_screen", Formation.GUN_TREY, Formation.PISTOL_WING),
            // Play action
            v("pa_boot", Formation.STRONG_I, Formation.PISTOL_WING, Formation.SINGLEBACK_TRIPS, Formation.I_TWINS),
            v("pa_post", Formation.SINGLEBACK, Formation.PISTOL, Formation.WEAK_I),
            v("pa_cross", Formation.SINGLEBACK_DOUBLES, Formation.I_FORM, Formation.GUN_TREY),
            v("pa_shot", Formation.STRONG_I, Formation.SINGLEBACK),
            // QB runs and option
            v("zone_read", Formation.SHOTGUN, Formation.PISTOL, Formation.GUN_TREY, Formation.BUNCH),
            v("speed_option", Formation.SHOTGUN, Formation.GUN_SPLIT).map(::backToTheOption),
            v("qb_power", Formation.DOUBLES, Formation.GUN_TREY),
            v("inverted_veer", Formation.DOUBLES, Formation.PISTOL),
        ).flatten()
    }

    /** On a speed option from the gun the back lines up on the side the play is going, so he's out ahead for the pitch. */
    private fun backToTheOption(p: OffPlay): OffPlay {
        val at = p.lineup().getValue(Slots.RB)
        val hole = p.run!!.holeX
        if (at.at.x * hole >= 0f) return p
        return p.copy(spots = formationSpots(p.formation) + (Slots.RB to FormationSpot(at.label, Pt(-at.at.x, at.at.y))))
    }

    /** Every play: the original playbook, the new designs, then their formation versions. */
    val offense: List<OffPlay> by lazy { core + designs + variants }

    private val byId = offense.associateBy { it.id }
    fun off(id: String) = byId[id] ?: offense.first()
    fun offOrNull(id: String): OffPlay? = byId[id]
    fun forConcept(c: OffConcept, nearGoal: Boolean = false) = offense.filter { it.concept == c && (nearGoal || it.formation != Formation.GOAL_LINE) }
    fun forFormation(f: Formation) = offense.filter { it.formation == f }

    /**
     * The play browser on the call screen: every play matching all the filters that are set (null = any).
     * Goal-line sets only show near the goal line, unless the goal-line formation itself is picked.
     * [extra] are the user's drawn plays, listed first.
     */
    fun browse(
        concept: OffConcept? = null, formation: Formation? = null, personnel: Personnel? = null,
        nearGoal: Boolean = false, extra: List<OffPlay> = emptyList(),
    ): List<OffPlay> = (extra + offense).filter {
        (concept == null || it.concept == concept) && (formation == null || it.formation == formation) &&
            (personnel == null || it.personnel == personnel) &&
            (nearGoal || formation == Formation.GOAL_LINE || it.formation != Formation.GOAL_LINE)
    }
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
) {
    /**
     * Where a defender's zone is when the offense's strong side is [strength] (+1 right, -1 left). Safeties and
     * linebackers line up by the strong side, so theirs mirror. Corners and linemen always play their own side of the
     * field: against a left-handed formation each takes the job his partner across the field would have had.
     */
    fun zoneAt(key: String, strength: Float): Pt? {
        val own = zones[key]?.at ?: return null
        if (strength >= 0f) return own
        val partner = when {
            key.startsWith("CB_") || key.startsWith("DE_") || key.startsWith("DT_") -> key.dropLast(1) + (if (key.endsWith("L")) "R" else "L")
            else -> return Pt(-own.x, own.y)
        }
        return zones[partner]?.at?.let { Pt(-it.x, it.y) } ?: own
    }
}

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
        DefPlay("c3_buzz", "Cover 3 Buzz", DefCall.BASE_ZONE, false, front4, cover3 + ("SS" to z(6f, 8f)) + ("NB" to z(13f, 5f, flat = true)), "Safety buzzes to the hook. Tougher on crossers."),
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
        DefPlay("stunt_fill", "Stunt and Fill", DefCall.RUN_STUFF, false, front4, cover3 + ("SS" to z(3f, 4f)) + ("NB" to z(12f, 5f, flat = true)), "Twist up front, safety fills the alley."),
        DefPlay("robber_44", "4-4 Robber", DefCall.RUN_STUFF, false, front4, cover3 + ("SS" to z(2f, 3f)) + ("NB" to z(11f, 4f, flat = true)), "Eight in the box to stuff the run."),
        DefPlay("prevent", "Prevent", DefCall.PREVENT, false, listOf("DT_L", "DT_R", "DE_R"), prevent, "Three rush, everyone deep. Give up the short stuff."),
        DefPlay("gl_62", "Goal Line 6-2", DefCall.GOAL_LINE, true, front4 + listOf("LB_W"), emptyMap(), "Heavy front for the goal line."),
        DefPlay("gl_zone", "Goal Line Zone", DefCall.GOAL_LINE, false, front4, mapOf("CB_L" to z(-10f, 4f), "CB_R" to z(10f, 4f), "FS" to z(0f, 6f), "SS" to z(5f, 3f), "LB_W" to z(-4f, 3f), "LB_M" to z(0f, 3f), "NB" to z(4f, 3f)), "Zone wall at the goal line."),
    )
}
