package com.pocketcoach.engine.sim

/** What a line of play art shows. */
enum class ArtKind { ROUTE, PRIMARY, BLOCK, RUN, QB, LINE, RUSH, ZONE_DEEP, ZONE_UNDER, ZONE_FLAT, MAN }

/** One player on a play diagram: where he lines up and the path drawn from there (yards from the ball). */
data class ArtLine(val label: String, val start: Pt, val path: List<Pt>, val kind: ArtKind, val note: String = "")

/**
 * Play art for the play-call carousel, the way a printed playbook draws it: routes with the first read
 * highlighted, run paths and blocking for offense; rush lanes, zone landmarks and man assignments for defense.
 */
object PlayArt {
    private val fallbackRoute = RouteDef("Block", listOf(Pt(0f, 0f), Pt(0f, 1.2f)), 0)

    fun offense(play: OffPlay, flipped: Boolean): List<ArtLine> {
        val spots = formationSpots(play.formation).mapValues { (_, s) -> if (flipped) FormationSpot(s.label, flipPt(s.at)) else s }
        val out = mutableListOf<ArtLine>()
        val firstRead = play.reads.firstOrNull()
        val run = play.run
        for ((key, spot) in spots) {
            val start = spot.at
            when {
                key in Slots.line -> {
                    val dir = when {
                        run == null -> Pt(start.x * 0.15f, -1.6f) // pass set
                        run.scheme == RunScheme.GAP -> Pt(start.x + (if (flipped) -1.5f else 1.5f) * 0.6f, 1.6f)
                        run.scheme == RunScheme.OUTSIDE || run.scheme == RunScheme.ZONE -> Pt(start.x + (if ((run.holeX < 0) != flipped) -1.6f else 1.6f), 1.3f)
                        else -> Pt(start.x, 1.6f)
                    }
                    out += ArtLine(spot.label, start, listOf(start, if (run == null) Pt(start.x + dir.x, start.y + dir.y) else dir), ArtKind.LINE)
                }
                key == Slots.QB -> {
                    val path = if (run != null && run.carrier == Slots.QB) runPath(start, run, flipped)
                    else if (run != null) listOf(start, Pt(start.x + (if ((run.holeX < 0) != flipped) -1f else 1f), start.y - 0.5f))
                    else listOf(start, Pt(start.x, start.y - if (start.y < -3f) 2f else 5f))
                    out += ArtLine("QB", start, path, if (run?.carrier == Slots.QB) ArtKind.RUN else ArtKind.QB)
                }
                run != null && key == run.carrier -> out += ArtLine(spot.label, start, runPath(start, run, flipped), ArtKind.RUN, run.scheme.label)
                play.routes.containsKey(key) -> {
                    val def = play.routes.getValue(key)
                    out += ArtLine(spot.label, start, routePoints(def, start, flipped), if (key == firstRead) ArtKind.PRIMARY else ArtKind.ROUTE, def.name)
                }
                else -> out += ArtLine(spot.label, start, routePoints(fallbackRoute, start, flipped), ArtKind.BLOCK, "Block")
            }
        }
        return out
    }

    private fun runPath(start: Pt, run: RunDef, flipped: Boolean): List<Pt> {
        val hole = if (flipped) -run.holeX else run.holeX
        return when (run.scheme) {
            RunScheme.OUTSIDE, RunScheme.OPTION -> listOf(start, Pt(hole * 0.6f, start.y + 1f), Pt(hole * 1.3f, 2f), Pt(hole * 1.4f, 7f))
            RunScheme.DRAW -> listOf(start, Pt(start.x, start.y - 0.8f), Pt(hole, 0.5f), Pt(hole, 6f))
            else -> listOf(start, Pt(hole * 0.7f, start.y * 0.4f), Pt(hole, 1f), Pt(hole * 1.1f, 7f))
        }
    }

    /** Base alignment for the defense diagram (a balanced 4-2-5 against a 2x2 set). [strength] = 1 right, -1 left. */
    private fun defStart(key: String, str: Float, goalLine: Boolean): Pt = when (key) {
        "DE_L" -> Pt(-5.6f, 1f); "DT_L" -> Pt(-1.6f, 1f); "DT_R" -> Pt(1.6f, 1f); "DE_R" -> Pt(5.6f, 1f)
        "LB_W" -> Pt(-4f * str, if (goalLine) 2.5f else 4.5f); "LB_M" -> Pt(0f, if (goalLine) 3f else 5f)
        "NB" -> if (goalLine) Pt(4f * str, 2.5f) else Pt(12f * str, 5.5f)
        "CB_L" -> Pt(if (goalLine) -9f else -20f, if (goalLine) 2f else 6f); "CB_R" -> Pt(if (goalLine) 9f else 20f, if (goalLine) 2f else 6f)
        "FS" -> Pt(-9f * str, if (goalLine) 5f else 12f); "SS" -> Pt(9f * str, if (goalLine) 4f else 12f)
        else -> Pt(0f, 5f)
    }

    private val defLabel = mapOf(
        "DE_L" to "DE", "DT_L" to "DT", "DT_R" to "DT", "DE_R" to "DE", "LB_W" to "LB", "LB_M" to "LB",
        "NB" to "NB", "CB_L" to "CB", "CB_R" to "CB", "FS" to "FS", "SS" to "SS",
    )

    fun defense(play: DefPlay, strength: Float = 1f): List<ArtLine> {
        val gl = play.category == DefCall.GOAL_LINE
        val keys = listOf("DE_L", "DT_L", "DT_R", "DE_R", "LB_W", "LB_M", "NB", "CB_L", "CB_R", "FS", "SS")
        // Man assignments in the diagram: corners on the outside receivers, nickel on the slot, safety/backer on the back.
        val manTargets = mapOf(
            "CB_L" to Pt(-20f, 0f), "CB_R" to Pt(20f, 0f), "NB" to Pt(12f * strength, 0f), "SS" to Pt(-12f * strength, 0f),
            "LB_W" to Pt(-1.8f, -5f), "LB_M" to Pt(1.8f, -5f), "FS" to Pt(7f * strength, 0f),
        )
        return keys.map { key ->
            val start = defStart(key, strength, gl)
            val label = defLabel.getValue(key)
            val zone = play.zones[key]
            when {
                key in play.rushers -> {
                    val target = Pt((start.x * 0.25f).coerceIn(-2.5f, 2.5f), -5f)
                    val mid = Pt(start.x + (target.x - start.x) * 0.4f, -0.5f)
                    ArtLine(label, start, listOf(start, mid, target), ArtKind.RUSH, if (start.y > 2f) "Blitz" else "Rush")
                }
                zone != null -> {
                    val at = Pt(zone.at.x * strength, zone.at.y)
                    ArtLine(label, start, listOf(start, at), when { zone.deep -> ArtKind.ZONE_DEEP; zone.flat -> ArtKind.ZONE_FLAT; else -> ArtKind.ZONE_UNDER },
                        when { zone.deep -> "Deep"; zone.flat -> "Flat"; else -> "Hook" })
                }
                play.man -> {
                    val t = manTargets[key] ?: Pt(start.x, 0f)
                    ArtLine(label, start, listOf(start, Pt(t.x, t.y + 1.2f)), ArtKind.MAN, "Man")
                }
                else -> ArtLine(label, start, listOf(start, Pt(start.x, start.y + 3f)), ArtKind.ZONE_UNDER, "Read")
            }
        }
    }

    /** Plays the carousel offers for a concept, with the formation's best plays first. */
    fun carousel(concept: OffConcept?, nearGoal: Boolean, formation: Formation? = null): List<OffPlay> {
        val base = if (concept != null) Playbook.forConcept(concept, nearGoal) else Playbook.offense.filter { nearGoal || it.formation != Formation.GOAL_LINE }
        return if (formation != null) base.filter { it.formation == formation }.ifEmpty { base } else base
    }
}
