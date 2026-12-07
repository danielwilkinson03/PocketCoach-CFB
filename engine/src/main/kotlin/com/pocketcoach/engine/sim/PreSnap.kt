package com.pocketcoach.engine.sim

/**
 * Pre-snap adjustments at the line of scrimmage: once a play is called both teams line up, and until the ball
 * is snapped the offense can audible (another play from the same formation), flip the play and hot-route
 * receivers, and the defense can check to another coverage or move its pressure.
 *
 * Changes made at the line can be missed by a player or two ("not everyone got the call"), more often in a loud
 * stadium and with a less savvy quarterback or defense.
 */

/** A hot route: the new route a receiver runs, or [BLOCK] to keep him in to protect. */
enum class HotRoute(val label: String, val route: RouteDef?) {
    SLANT("Slant", Routes.slant),
    HITCH("Hitch", Routes.hitch),
    QUICK_OUT("Quick out", Routes.quickOut),
    DRAG("Drag", Routes.shallow),
    OUT("Out", Routes.out),
    CURL("Curl", Routes.curl),
    GO("Fade / go", Routes.go),
    FLAT("Flat", Routes.flat),
    BLOCK("Stay in and block", null),
}

/** Moving the pressure at the line. */
enum class BlitzAdjust(val label: String, val blurb: String) {
    NONE("As called", "Rush as the call says."),
    SEND_LB("Send a linebacker", "One more rusher. A hole opens in the coverage behind him."),
    SEND_SAFETY("Bring the safety", "The strong safety blitzes. Fast pressure, thin over the top."),
    BACK_OUT("Back out", "Extra rushers drop into coverage: rush only the front four."),
}

/** The defense's changes at the line. [flip] mirrors the pressure and the zone rotation to the other side. */
data class DefAdjust(val blitz: BlitzAdjust = BlitzAdjust.NONE, val flip: Boolean = false) {
    val any get() = blitz != BlitzAdjust.NONE || flip
}

/** What the user's side did at the line, kept from the line-up until the snap. */
data class LineUp(
    /** True when the user is on offense. */
    val offense: Boolean,
    /** The play the team lined up in (offense or defense play id). */
    val playId: String,
    val flipped: Boolean = false,
    val tempo: Tempo = Tempo.NORMAL,
    /** What happened across the line when you lined up (a defensive shift, a quarterback's check). */
    val note: String? = null,
    /** On offense: the computer defense already made its check against the formation here. */
    val formationChecked: Boolean = false,
)

object PreSnap {
    private val front4 = setOf("DE_L", "DT_L", "DT_R", "DE_R")

    /** Plays you can audible to: the same formation (everyone is already lined up), no trick plays. */
    fun audibles(play: OffPlay, custom: List<OffPlay>): List<OffPlay> {
        val same = (Playbook.forFormation(play.formation) + custom.filter { it.formation == play.formation && it.spots == null })
            .filter { it.trick == null || it.id == play.id }
        return (listOf(play) + same).distinctBy { it.id }
    }

    /** Skill players who can be hot-routed on this play (pass plays only, not trick plays). */
    fun hotSlots(play: OffPlay): List<String> {
        if (!play.isPass || play.trick != null) return emptyList()
        val spots = play.lineup()
        return listOf(Slots.X, Slots.SL, Slots.TE, Slots.Z, Slots.RB).filter { it in spots }
    }

    /** Route choices for one player: backs get the flat, everyone can stay in. */
    fun routesFor(slot: String): List<HotRoute> =
        if (slot == Slots.RB) listOf(HotRoute.FLAT, HotRoute.SLANT, HotRoute.DRAG, HotRoute.GO, HotRoute.BLOCK)
        else HotRoute.entries.filter { it != HotRoute.FLAT }

    /**
     * The play with its hot routes: changed routes replace the drawn ones, a kept-in blocker loses his route,
     * and a quick hot route becomes the quarterback's first read. Never leaves the play without a receiver.
     */
    fun withHotRoutes(play: OffPlay, hot: Map<String, HotRoute>): OffPlay {
        val valid = hot.filterKeys { it in hotSlots(play) }
        if (valid.isEmpty()) return play
        val routes = play.routes.toMutableMap()
        for ((k, h) in valid) {
            val r = h.route
            if (r == null) routes.remove(k) else routes[k] = r
        }
        if (routes.isEmpty()) return play
        val quick = valid.filter { (_, h) -> h.route != null && h.route.depth <= 1 }.keys.toList()
        val reads = (quick + play.reads + valid.filter { it.value.route != null }.keys).distinct().filter { it in routes }
        return play.copy(routes = routes, reads = reads, hot = valid.keys)
    }

    /** The defense after its changes at the line. The play keeps its id (it is still the call, adjusted). */
    fun adjust(play: DefPlay, adj: DefAdjust): DefPlay {
        if (!adj.any) return play
        var rushers = play.rushers
        var zones = play.zones
        when (adj.blitz) {
            BlitzAdjust.NONE -> {}
            BlitzAdjust.SEND_LB -> listOf("LB_M", "LB_W", "NB").firstOrNull { it !in rushers }?.let { k -> rushers = rushers + k; zones = zones - k }
            BlitzAdjust.SEND_SAFETY -> listOf("SS", "FS").firstOrNull { it !in rushers }?.let { k -> rushers = rushers + k; zones = zones - k }
            BlitzAdjust.BACK_OUT -> {
                val extra = rushers.filter { it !in front4 }
                if (extra.isNotEmpty() && rushers.size - extra.size >= 3) {
                    rushers = rushers - extra.toSet()
                    if (!play.man) zones = zones + extra.associateWith { k -> underneath(k) }
                }
            }
        }
        if (adj.flip) {
            rushers = rushers.map { mirrorKey(it) }
            zones = zones.entries.associate { (k, z) -> mirrorKey(k) to z.copy(at = Pt(-z.at.x, z.at.y)) }
        }
        val cat = when {
            play.category == DefCall.GOAL_LINE || play.category == DefCall.RUN_STUFF -> play.category
            rushers.size >= 5 && play.category != DefCall.PREVENT -> DefCall.BLITZ
            play.category == DefCall.BLITZ && rushers.size <= 4 -> if (play.man) DefCall.MAN_PRESS else DefCall.BASE_ZONE
            else -> play.category
        }
        return play.copy(rushers = rushers, zones = zones, category = cat)
    }

    /** Can this blitz change do anything to the play? */
    fun canAdjust(play: DefPlay, b: BlitzAdjust): Boolean = when (b) {
        BlitzAdjust.NONE -> true
        BlitzAdjust.SEND_LB -> listOf("LB_M", "LB_W", "NB").any { it !in play.rushers }
        BlitzAdjust.SEND_SAFETY -> listOf("SS", "FS").any { it !in play.rushers }
        BlitzAdjust.BACK_OUT -> play.rushers.count { it !in front4 }.let { it > 0 && play.rushers.size - it >= 3 }
    }

    private fun underneath(k: String): Zone = when (k) {
        "LB_W" -> Zone(Pt(-8f, 7f), false)
        "LB_M" -> Zone(Pt(0f, 9f), false)
        "NB" -> Zone(Pt(8f, 7f), false)
        "SS" -> Zone(Pt(6f, 10f), false)
        "FS" -> Zone(Pt(0f, 18f), true)
        else -> Zone(Pt(if (k.endsWith("_L")) -14f else 14f, 8f), false)
    }

    private fun mirrorKey(k: String) = when {
        k.endsWith("_L") -> k.dropLast(2) + "_R"
        k.endsWith("_R") -> k.dropLast(2) + "_L"
        else -> k
    }

    // ---------- the saved form (one GameAction) ----------

    fun encodeOffense(hot: Map<String, HotRoute>): String = "O|" + hot.entries.joinToString(",") { "${it.key}=${it.value.name}" }
    fun encodeDefense(adj: DefAdjust): String = "D|${adj.blitz.name}|${if (adj.flip) 1 else 0}"

    fun decodeOffense(s: String): Map<String, HotRoute> = s.removePrefix("O|").split(",").filter { "=" in it }.mapNotNull { p ->
        val r = HotRoute.entries.firstOrNull { it.name == p.substringAfter("=") } ?: return@mapNotNull null
        p.substringBefore("=") to r
    }.toMap()

    fun decodeDefense(s: String): DefAdjust {
        val parts = s.split("|")
        return DefAdjust(BlitzAdjust.entries.firstOrNull { it.name == parts.getOrNull(1) } ?: BlitzAdjust.NONE, parts.getOrNull(2) == "1")
    }

    // ---------- the computer quarterback's check ----------

    /**
     * The computer quarterback reads the defense's look and checks out of a play it beats: a smarter QB and a
     * better offensive coordinator check more often. [roll] decides whether he sees it. Returns the new call, or
     * null when he keeps the play.
     */
    fun qbCheck(call: OffenseCall, shown: DefCall, decisions: Int, coach: Int, nearGoal: Boolean, roll: Double, scale: Double = 1.0): OffenseCall? {
        if (call.play.trick != null || call.play.isCustom) return null
        val now = Matchups.edge(call.concept, shown)
        if (now > -0.5) return null
        val p = (((decisions - 40) / 100.0) * 0.6 + coach / 400.0).coerceIn(0.05, 0.6) * scale
        if (roll >= p) return null
        val best = Playbook.forFormation(call.formation)
            .filter { it.trick == null && (nearGoal || it.formation != Formation.GOAL_LINE) }
            .maxByOrNull { Matchups.edge(it.concept, shown) } ?: return null
        if (Matchups.edge(best.concept, shown) <= now) return null
        return OffenseCall(best, call.flipped)
    }

    /**
     * Chance that a change at the line isn't heard by everyone. [noise] is the crowd against the side changing
     * (0..1.15), [smarts] the quarterback's or defense's football IQ (0..100).
     */
    fun bustChance(audible: Boolean, changes: Int, noise: Double, smarts: Int): Double {
        if (!audible && changes == 0) return 0.0
        var p = (if (audible) 0.03 + noise * 0.12 else 0.0) + changes * (0.015 + noise * 0.04)
        p *= (1.4 - smarts / 100.0).coerceIn(0.5, 1.2)
        return p.coerceAtMost(0.35)
    }

    /** How much a missed call at the line costs the side that made it (taken off its edge on the play). */
    const val BUST_EDGE = 1.2
}
