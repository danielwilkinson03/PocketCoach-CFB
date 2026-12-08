package com.pocketcoach.engine.sim

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.sign

/**
 * Plays the user draws in the play editor. They are saved with the career and work everywhere a playbook play does:
 * the play-call carousel, the player-by-player resolver and the dot animation.
 *
 * Coordinates are yards like the rest of the playbook: x across the field (0 = ball, + = offense's right),
 * y downfield from the line of scrimmage. Custom routes are stored as offsets from where the receiver lines up
 * at the snap, with x pointing to the offense's right (not "outside"), so what you draw is what runs.
 */
@Serializable
data class CustomRun(val carrier: String, val holeX: Float, val scheme: RunScheme)

@Serializable
data class CustomMotion(val slot: String, val from: Pt)

@Serializable
data class CustomOffense(
    val id: String,
    val name: String,
    /** The formation it was drawn from. The defense reads this name pre-snap and the right personnel take the field. */
    val base: Formation,
    /** Where each of the 11 players lines up at the snap. */
    val spots: Map<String, Pt>,
    /** Route offsets by slot (first point is 0,0). */
    val routes: Map<String, List<Pt>> = emptyMap(),
    /** Null = a pass play. */
    val run: CustomRun? = null,
    /** QB's progression, first look first. */
    val reads: List<String> = emptyList(),
    val motion: CustomMotion? = null,
    val playAction: Boolean = false,
    /** Null = worked out from the drawing. */
    val conceptOverride: OffConcept? = null,
    /** A trick play on top of the design. Pass tricks need a pass play, run tricks a run. */
    val trick: TrickPlay? = null,
    /** Who is on the field (4 receivers, 2 tight ends...). Null = the formation's usual personnel. */
    val personnel: Personnel? = null,
)

@Serializable
enum class DefJob(val label: String) { RUSH("Rush"), ZONE("Zone"), MAN("Man") }

@Serializable
data class CustomDefense(
    val id: String,
    val name: String,
    /** Every defender's job by key (DE_L, DT_L, DT_R, DE_R, LB_W, LB_M, NB, CB_L, CB_R, FS, SS). */
    val jobs: Map<String, DefJob>,
    /** Zone landmark for each defender whose job is ZONE (drawn with the offense's strength to the right). */
    val zones: Map<String, Pt> = emptyMap(),
    /** Null = worked out from the drawing. */
    val callOverride: DefCall? = null,
    /** The personnel package this defense is drawn for. Null = sub in whatever matches the offense. */
    val pkg: DefPackage? = null,
)

/** Everything the user has drawn, saved in the career. */
@Serializable
data class CustomPlaybook(
    val offense: List<CustomOffense> = emptyList(),
    val defense: List<CustomDefense> = emptyList(),
    val nextId: Int = 1,
) {
    fun offensePlays(): List<OffPlay> = offense.map { CustomPlays.toOffPlay(it) }
    fun defensePlays(): List<DefPlay> = defense.map { CustomPlays.toDefPlay(it) }

    fun save(p: CustomOffense): CustomPlaybook =
        if (offense.any { it.id == p.id }) copy(offense = offense.map { if (it.id == p.id) p else it })
        else copy(offense = offense + p, nextId = nextId + 1)

    fun save(p: CustomDefense): CustomPlaybook =
        if (defense.any { it.id == p.id }) copy(defense = defense.map { if (it.id == p.id) p else it })
        else copy(defense = defense + p, nextId = nextId + 1)

    fun deleteOffense(id: String) = copy(offense = offense.filterNot { it.id == id })
    fun deleteDefense(id: String) = copy(defense = defense.filterNot { it.id == id })

    fun newOffenseId() = CustomPlays.OFF_PREFIX + nextId
    fun newDefenseId() = CustomPlays.DEF_PREFIX + nextId
}

object CustomPlays {
    const val OFF_PREFIX = "cp_"
    const val DEF_PREFIX = "cd_"
    const val MAX_PLAYS = 60

    val defenseKeys = listOf("DE_L", "DT_L", "DT_R", "DE_R", "LB_W", "LB_M", "NB", "CB_L", "CB_R", "FS", "SS")
    private val eligible = setOf(Slots.X, Slots.Z, Slots.SL, Slots.TE, Slots.RB)

    /** Field limits for the editor. */
    const val SIDELINE = 25.5f
    const val MAX_BACKFIELD = -8f

    // ---------- starting points ----------

    /** A blank play from a formation: everyone blocks until you draw routes or a run. */
    fun blankOffense(id: String, name: String, f: Formation): CustomOffense =
        CustomOffense(id, name, f, formationSpots(f).mapValues { it.value.at })

    /** A copy of a playbook play to edit. */
    fun fromPlaybook(id: String, name: String, play: OffPlay): CustomOffense {
        val spots = play.lineup().mapValues { it.value.at }
        val routes = play.routes.mapValues { (k, r) ->
            val start = spots.getValue(k)
            routePoints(r, start, false).map { Pt(it.x - start.x, it.y - start.y) }
        }
        return CustomOffense(
            id, name, play.formation, spots, routes,
            play.run?.let { CustomRun(it.carrier, it.holeX, it.scheme) },
            play.reads.filter { it in routes }, playAction = play.concept == OffConcept.PLAY_ACTION, trick = play.trick,
            personnel = play.personnelOverride,
        )
    }

    fun fromPlaybook(id: String, name: String, play: DefPlay): CustomDefense {
        val jobs = defenseKeys.associateWith { k ->
            when {
                k in play.rushers -> DefJob.RUSH
                play.zones.containsKey(k) -> DefJob.ZONE
                play.man -> DefJob.MAN
                else -> DefJob.ZONE
            }
        }
        val zones = defenseKeys.filter { jobs[it] == DefJob.ZONE }.associateWith { k ->
            play.zones[k]?.at ?: PlayArt.defenseSpot(k).let { Pt(it.x, it.y + 3f) }
        }
        return CustomDefense(id, name, jobs, zones)
    }

    // ---------- conversion to playbook plays ----------

    fun toOffPlay(c: CustomOffense): OffPlay {
        val base = formationSpots(c.base)
        val spots = Slots.line.plus(listOf(Slots.QB)).plus(Slots.skill).associateWith { k ->
            FormationSpot(base[k]?.label ?: "WR", c.spots[k] ?: base.getValue(k).at)
        }
        val trick = c.trick?.takeIf { it.isPass == (c.run == null) }
        // On the Philly Special the quarterback slips out as a receiver.
        val canRun = if (trick == TrickPlay.PHILLY_SPECIAL) eligible + Slots.QB else eligible
        val routes = c.routes.filterKeys { it in canRun && it != c.run?.carrier }.mapValues { (k, pts) ->
            val start = spots.getValue(k).at
            val name = routeName(pts, start.x, start.y)
            // A back swinging out of the backfield is a short route, not a screen.
            val depth = if (name == "Swing") 1 else routeDepth(pts)
            RouteDef(name, listOf(Pt(0f, 0f)) + pts.drop(1), depth, absolute = true)
        }
        val run = c.run?.let { RunDef(it.carrier, it.holeX, it.scheme) }
        val reads = c.reads.filter { it in routes }.ifEmpty { if (run == null) routes.keys.sortedByDescending { routes.getValue(it).depth }.take(3) else emptyList() }
        val motion = c.motion?.takeIf { it.slot in spots && it.slot !in Slots.line }?.let { PreSnapMotion(it.slot, it.from) }
        val pers = c.personnel?.takeIf { it in Personnel.optionsFor(c.base) }
        val partial = OffPlay(c.id, c.name.ifBlank { "Custom play" }, OffConcept.QUICK_PASS, c.base, routes, run, reads, "", trick, spots, motion, c.playAction && run == null,
            personnelOverride = pers)
        val concept = if (trick != null) OffConcept.TRICK else c.conceptOverride?.takeIf { it.isPass == (run == null) && it != OffConcept.TRICK } ?: autoConcept(partial)
        return partial.copy(concept = concept, blurb = describe(partial.copy(concept = concept)))
    }

    fun toDefPlay(c: CustomDefense): DefPlay {
        val jobs = defenseKeys.associateWith { c.jobs[it] ?: DefJob.ZONE }
        val zones = jobs.filter { it.value == DefJob.ZONE }.keys.associateWith { k ->
            val at = c.zones[k] ?: PlayArt.defenseSpot(k).let { Pt(it.x, it.y + 3f) }
            zoneOf(at)
        }
        val rushers = defenseKeys.filter { jobs[it] == DefJob.RUSH }
        val man = jobs.values.any { it == DefJob.MAN }
        val partial = DefPlay(c.id, c.name.ifBlank { "Custom defense" }, DefCall.BASE_ZONE, man, rushers, zones, pkg = c.pkg)
        val call = c.callOverride ?: autoCall(partial)
        return partial.copy(category = call, blurb = describe(partial.copy(category = call)))
    }

    /** Deep zones sit 13+ yards off the ball; flats are wide and shallow. */
    fun zoneOf(at: Pt) = Zone(at, deep = at.y >= 13f, flat = !(at.y >= 13f) && abs(at.x) >= 10f && at.y <= 7f)

    // ---------- reading the drawing ----------

    /** Depth class of a drawn route: 0 screen (behind the line), 1 short, 2 medium, 3 deep. */
    fun routeDepth(pts: List<Pt>): Int {
        val maxY = pts.maxOf { it.y }
        val endY = pts.last().y
        return when {
            maxY < 1f -> 0
            maxY < 7.5f && endY < 7.5f -> 1
            maxY < 16f -> 2
            else -> 3
        }
    }

    /** A drawn route's closest name from the route tree (used in play art notes and by the resolver's matchup reads). */
    fun routeName(pts: List<Pt>, startX: Float, startY: Float = 0f): String {
        if (pts.size < 2) return "Block"
        val out = if (startX == 0f) 1f else startX.sign
        val maxY = pts.maxOf { it.y }
        val end = pts.last()
        val prev = pts[pts.size - 2]
        val dx = (end.x - prev.x) * out
        val dy = end.y - prev.y
        val endOut = end.x * out
        return when {
            maxY < 1f && startY < -2.5f && abs(end.x) >= 4f && end.y > -0.5f -> "Swing"
            maxY < 1f -> if (endOut > 1f) "Bubble" else if (endOut < -1f) "Tunnel" else "Screen"
            maxY >= 18f && abs(dx) < dy * 0.35f -> if (abs(endOut) < 2f && abs(startX) < 15f) "Seam" else "Go"
            maxY >= 15f && dy > 0 && dx < 0 -> "Post"
            maxY >= 15f && dy > 0 && dx > 0 -> if (pts.any { it.y < 8f && it.x * out > 4f }) "Wheel" else "Corner"
            dy < -0.4f && maxY >= 11f -> if (dx > 0) "Comeback" else "Curl"
            dy < -0.4f -> "Hitch"
            abs(dx) > abs(dy) && dx < 0 -> when { end.y < 4.5f -> "Drag"; end.y < 9f -> "Slant"; end.y < 16f -> "Dig"; else -> "Deep cross" }
            abs(dx) > abs(dy) && dx > 0 -> when { end.y < 3f -> "Flat"; end.y < 7f -> "Quick out"; else -> "Out" }
            dy > 0 && dx < 0 && maxY < 10f -> "Slant"
            maxY < 7f -> "Sit"
            else -> "Release"
        }
    }

    fun autoConcept(p: OffPlay): OffConcept {
        val run = p.run
        if (run != null) {
            return when {
                run.carrier == Slots.QB || run.scheme == RunScheme.OPTION -> OffConcept.QB_OPTION
                run.scheme == RunScheme.OUTSIDE || abs(run.holeX) >= 5f -> OffConcept.OUTSIDE_RUN
                else -> OffConcept.INSIDE_RUN
            }
        }
        if (p.playAction) return OffConcept.PLAY_ACTION
        val first = p.reads.firstOrNull()?.let { p.routes[it] } ?: p.routes.values.maxByOrNull { it.depth }
        return when (first?.depth ?: 1) {
            0 -> OffConcept.SCREEN
            1 -> OffConcept.QUICK_PASS
            2 -> OffConcept.MEDIUM_PASS
            else -> OffConcept.DEEP_SHOT
        }
    }

    fun autoCall(d: DefPlay): DefCall {
        val rush = d.rushers.size
        val deep = d.zones.values.count { it.deep }
        val boxZones = d.zones.values.count { !it.deep && it.at.y <= 5f && abs(it.at.x) <= 6f }
        return when {
            rush >= 6 -> DefCall.BLITZ
            rush <= 3 && deep >= 3 -> DefCall.PREVENT
            rush == 5 && (d.man || deep >= 2) -> DefCall.BLITZ
            rush == 5 -> DefCall.RUN_STUFF
            d.man -> DefCall.MAN_PRESS
            boxZones >= 3 -> DefCall.RUN_STUFF
            deep == 2 || deep >= 4 -> DefCall.TWO_DEEP
            else -> DefCall.BASE_ZONE
        }
    }

    private fun describe(p: OffPlay): String {
        p.trick?.let { return "Your design: ${it.label.lowercase()}. ${it.blurb}" }
        val run = p.run
        val motion = p.motion?.let { " ${p.lineup()[it.slot]?.label ?: "Player"} in motion." } ?: ""
        if (run != null) {
            val dir = when { run.holeX < -1f -> "left"; run.holeX > 1f -> "right"; else -> "up the middle" }
            val who = if (run.carrier == Slots.QB) "QB" else p.lineup()[run.carrier]?.label ?: "Back"
            return "Your design: ${run.scheme.label.lowercase()} run, $who goes $dir.$motion"
        }
        val names = p.routes.values.map { it.name }.distinct().take(4).joinToString(", ")
        return "Your design: ${if (p.playAction) "play action, " else ""}${p.routes.size} routes ($names).$motion"
    }

    private fun describe(d: DefPlay): String {
        val deep = d.zones.values.count { it.deep }
        return "Your design: ${d.rushers.size} rush, $deep deep${if (d.man) ", man underneath" else ", zone"}."
    }

    /** Problems that stop a play from being saved, in plain English. Empty = good to go. */
    fun problems(c: CustomOffense): List<String> = buildList {
        val run = c.run
        // On a trick pass someone other than the thrower has to be running a route (the QB can on the Philly Special).
        val passer = c.trick?.takeIf { it.isPass && run == null && it.passer != Slots.QB }?.passer
        val canRoute = if (c.trick == TrickPlay.PHILLY_SPECIAL) eligible + Slots.QB else eligible
        if (run == null && c.routes.none { it.key in eligible && it.value.size >= 2 }) add("A pass play needs at least one route. Pick a receiver and draw one.")
        else if (run == null && passer != null && c.routes.none { it.key in canRoute && it.key != passer && it.value.size >= 2 }) {
            add("The ${c.trick?.label?.lowercase() ?: "trick play"} needs someone to throw to. Draw a route for a player other than the thrower.")
        }
        if (run != null && run.carrier !in eligible + Slots.QB) add("Pick who carries the ball.")
        val pts = c.spots.entries.toList()
        for (i in pts.indices) for (j in i + 1 until pts.size) {
            if (pts[i].value.dist(pts[j].value) < 0.9f) { add("Two players are standing on the same spot. Drag one of them apart."); return@buildList }
        }
        if (c.spots.values.any { it.y > -0.3f }) add("Everyone must line up behind the line of scrimmage.")
        val m = c.motion
        if (m != null && (m.slot == Slots.QB || m.slot in Slots.line)) add("Only receivers and backs can go in motion.")
    }

    /** Problems that stop a defense from being saved. Empty = good to go. */
    fun problems(c: CustomDefense): List<String> = buildList {
        val jobs = defenseKeys.map { c.jobs[it] ?: DefJob.ZONE }
        if (jobs.none { it != DefJob.RUSH }) add("Somebody has to cover. Give at least one defender a zone or a man.")
    }

    // ---------- what a custom design is good against ----------

    /**
     * The classic answers, worked out from the drawing instead of a play name: crossers and rubs beat man,
     * three or four verticals stress Cover 3 but die against quarters, quick throws punish the blitz,
     * a corner over a flat (high-low on the corner) beats Cover 2, and runs away from a slanting front hit.
     */
    fun designEdge(p: OffPlay, d: DefPlay): Double {
        val c3 = d.zones.values.count { it.deep } == 3
        val c2 = d.zones.values.count { it.deep } == 2
        val c4 = d.zones.values.count { it.deep } >= 4
        val blitz = d.category == DefCall.BLITZ
        var e = 0.0
        val run = p.run
        if (run != null) {
            if (run.scheme == RunScheme.DRAW) e += if (blitz) 0.6 else if (d.category == DefCall.RUN_STUFF) -0.4 else 0.0
            if (run.scheme == RunScheme.OPTION && d.man) e += 0.4
            if (run.scheme == RunScheme.OUTSIDE && d.category == DefCall.RUN_STUFF) e += 0.3
            return e.coerceIn(-1.0, 1.0)
        }
        val routes = p.routes.values
        val spots = p.lineup()
        val crossers = p.routes.count { (k, r) ->
            val start = spots[k]?.at?.x ?: 0f
            val end = start + r.points.last().x
            abs(end - start) >= 8f && (end - start).sign != start.sign && start != 0f
        }
        val verticals = routes.count { it.name in setOf("Go", "Seam", "Post", "Wheel") }
        val quick = routes.count { it.depth <= 1 }
        val highLow = routes.any { it.name == "Corner" } && routes.any { it.name in setOf("Flat", "Hitch", "Quick out", "Sit") }
        if (d.man && crossers > 0) e += 0.35 + 0.2 * (crossers - 1).coerceAtMost(2)
        if (verticals >= 3) e += if (c3) 0.8 else if (c4) -0.8 else if (c2) 0.3 else 0.0
        if (blitz) e += if (quick >= 3) 0.5 else if (quick == 0) -0.4 else 0.0
        if (highLow && c2) e += 0.7
        if (!d.man && routes.size >= 4 && routes.map { it.depth }.distinct().size >= 3) e += 0.3 // levels stretch a zone
        if (p.motion != null) e += if (d.man) 0.3 else 0.1
        return e.coerceIn(-1.0, 1.2)
    }
}

/**
 * Names for drawn plays, built by tapping words (the app has no keyboard): a first word, an optional second
 * word and an optional number 1-9, like "Trips Flood 3" or "Storm Robber". Separate lists for offense and defense.
 */
object PlayNames {
    const val MAX_LENGTH = 28

    val offenseFirst = listOf("Gun", "Trips", "Bunch", "Ace", "Heavy", "Spread", "Empty", "Jet", "Power", "Pistol", "Twins", "Wing", "Tight", "Quick")
    val offenseSecond = listOf("Right", "Left", "Cross", "Flood", "Smash", "Dagger", "Mesh", "Go", "Zone", "Sweep", "Screen", "Stick", "Slant", "Wheel", "Counter", "Shot")
    val defenseFirst = listOf("Storm", "Blitz", "Cover", "Fire", "Thunder", "Bear", "Okie", "Nickel", "Dime", "Tiger", "Sam", "Will", "Mike", "Bandit")
    val defenseSecond = listOf("Right", "Left", "Cloud", "Robber", "Zone", "Press", "Sky", "Bracket", "Trap", "Spy", "Edge", "Zero", "Drop", "Sink", "Lock", "Cat")

    fun firstWords(offense: Boolean) = if (offense) offenseFirst else defenseFirst
    fun secondWords(offense: Boolean) = if (offense) offenseSecond else defenseSecond

    /** "Trips" + "Flood" + 3 -> "Trips Flood 3". */
    fun build(first: String, second: String?, number: Int?): String =
        listOfNotNull(first, second, number?.takeIf { it in 1..9 }?.toString()).joinToString(" ").take(MAX_LENGTH)

    /** [name], or "[name] (2)", "(3)"... if another play on the same side already has it (case ignored). */
    fun unique(name: String, taken: Collection<String>): String {
        val used = taken.map { it.trim().lowercase() }.toSet()
        val base = name.trim().take(MAX_LENGTH - 4)
        if (name.trim().lowercase() !in used) return name.trim().take(MAX_LENGTH)
        var n = 2
        while ("$base ($n)".lowercase() in used) n++
        return "$base ($n)"
    }

    /** A random pick from the word lists (first word, second word, number or null) whose name no other play on this side has yet. */
    fun randomParts(offense: Boolean, taken: Collection<String>, rnd: kotlin.random.Random = kotlin.random.Random.Default): Triple<String, String, Int?> {
        var parts = Triple(firstWords(offense).random(rnd), secondWords(offense).random(rnd), null as Int?)
        repeat(40) {
            parts = Triple(firstWords(offense).random(rnd), secondWords(offense).random(rnd), if (rnd.nextBoolean()) rnd.nextInt(1, 10) else null)
            val n = build(parts.first, parts.second, parts.third)
            if (taken.none { it.equals(n, ignoreCase = true) }) return parts
        }
        return parts // all tries taken (a huge playbook): unique() still adds a number when it is used
    }

    /** Names already used by the other plays on the same side of the ball (not [exceptId], the play being named). */
    fun takenOffense(book: CustomPlaybook, exceptId: String) = book.offense.filter { it.id != exceptId }.map { it.name }
    fun takenDefense(book: CustomPlaybook, exceptId: String) = book.defense.filter { it.id != exceptId }.map { it.name }
}
