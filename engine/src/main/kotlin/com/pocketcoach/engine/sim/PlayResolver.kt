package com.pocketcoach.engine.sim

import com.pocketcoach.engine.model.Player
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.random.Random

enum class PlayType { RUN, PASS_COMPLETE, INCOMPLETE, SACK, INTERCEPTION, FUMBLE_LOST, SCRAMBLE, PENALTY }

data class Penalty(val text: String, val yards: Int, val onOffense: Boolean, val automaticFirst: Boolean = false)

data class PlayResult(
    val type: PlayType,
    /** Yards gained from the line of scrimmage (already capped at the goal line). */
    val yards: Int,
    val text: String,
    val clockStops: Boolean,
    val durationSeconds: Int,
    val anim: PlayAnim?,
    val penalty: Penalty? = null,
    /** For interceptions and fumbles: where the defense ends up, in yards from the LOS toward the offense's goal. */
    val turnoverReturn: Int = 0,
    val bigHit: Boolean = false,
    val ballCarrierId: Int? = null,
    val passerId: Int? = null,
    /** True when the ball carrier went out of bounds (stops the clock in the last 2 minutes of a half). */
    val outOfBounds: Boolean = false,
    /** The defender who made the sack or interception (for player stats). */
    val defenderId: Int? = null,
)

/** Everything the resolver needs to know about the situation. */
data class PlayContext(
    val offense: GameTeam,
    val defense: GameTeam,
    val call: OffenseCall,
    val defPlay: DefPlay,
    /** Yards from the offense's own goal line, 1..99. */
    val ballOn: Int,
    val down: Int,
    val distance: Int,
    /** 0..1, how loud the crowd is against the offense. */
    val hostileCrowd: Double,
    val offenseFatigue: Double,
    val defenseFatigue: Double,
    val withAnimation: Boolean = true,
    /** Weather and setting (see [GameConditions]). */
    val conditions: GameConditions = GameConditions(),
    /** The offense is on the road. */
    val offenseIsAway: Boolean = false,
    /** The offense snaps on a silent count: fewer false starts, but the line gets off the ball late. */
    val silentCount: Boolean = false,
    /** Trailing (or tied) in the last two minutes of a half: ball carriers fight to get out of bounds. */
    val hurryUp: Boolean = false,
    /**
     * Positive when the defense has seen this exact call over and over (defenders jump it);
     * negative when the offense keeps seeing the same coverage. Taken off the offense's edge.
     */
    val familiarity: Double = 0.0,
) {
    val defCall get() = defPlay.category
}

/** One player in his spot for this snap. */
class Slot(val key: String, val label: String, val player: Player, val start: Pt, val offense: Boolean)

/**
 * Decides one snap player by player: play design against the defensive call, individual matchups,
 * fatigue and crowd, star power, then real chance. Produces the result and the matching movement.
 */
class PlayResolver(
    private val rng: Random,
    /** Dice for movement details only. A separate stream means drawing a play never changes what happens next. */
    private val animRng: Random = rng,
) {
    private val choreo = Choreographer(animRng)

    private fun gauss(): Double {
        val u1 = rng.nextDouble().coerceAtLeast(1e-9)
        val u2 = rng.nextDouble()
        return kotlin.math.sqrt(-2.0 * kotlin.math.ln(u1)) * kotlin.math.cos(2 * Math.PI * u2)
    }

    private fun chance(p: Double) = rng.nextDouble() < p

    @Suppress("unused")
    private fun sigmoid(x: Double) = 1.0 / (1.0 + exp(-x))

    /**
     * Talent gaps matter, but with diminishing returns: a huge mismatch helps a lot less than
     * twice as much as a big one (real blowouts top out around 50-7, not 140-0).
     */
    private fun soft(x: Double, cap: Double) = cap * kotlin.math.tanh(x / cap)

    // ---------- lineup ----------

    fun offenseSlots(ctx: PlayContext): List<Slot> {
        val o = ctx.offense
        val spots = ctx.call.play.lineup()
        val ol = o.ol
        val wr = o.wrs
        val te = o.starters(com.pocketcoach.engine.model.Position.TE, 3)
        val flip = ctx.call.flipped
        return spots.map { (key, spot) ->
            val p: Player = when (key) {
                Slots.LT -> ol[0]; Slots.LG -> ol[1]; Slots.C -> ol[2]; Slots.RG -> ol[3]; Slots.RT -> ol[4]
                Slots.QB -> o.qb
                Slots.RB -> o.rb
                Slots.X -> if (spot.label == "TE") te.getOrElse(2) { te.last() } else wr[0]
                Slots.Z -> wr[1]
                Slots.TE -> te[0]
                else -> if (spot.label == "WR") wr[2] else te.getOrElse(1) { te[0] }
            }
            Slot(key, spot.label, p, if (flip) flipPt(spot.at) else spot.at, true)
        }
    }

    private fun receiversOf(off: List<Slot>) = off.filter { it.key in Slots.skill && abs(it.start.x) > 3f }

    /** Strong side: where most receivers line up (+1 right, -1 left). */
    private fun strength(off: List<Slot>): Float {
        val s = receiversOf(off).sumOf { it.start.x.sign.toDouble() }
        return if (s < 0) -1f else 1f
    }

    fun defenseSlots(ctx: PlayContext, look: DefLook, off: List<Slot>): List<Slot> {
        val d = ctx.defense
        val dl = d.dl
        val lb = d.lbs
        val cb = d.cbs
        val s = d.safeties
        val recv = receiversOf(off)
        val leftWide = recv.filter { it.start.x < 0 }.minByOrNull { it.start.x }?.start ?: Pt(-12f, 0f)
        val rightWide = recv.filter { it.start.x > 0 }.maxByOrNull { it.start.x }?.start ?: Pt(12f, 0f)
        val str = strength(off)
        val slotRecv = recv.filter { it.start != leftWide && it.start != rightWide && abs(it.start.x) > 8f }
            .minByOrNull { abs(it.start.x - str * 12f) }
        val nickel = slotRecv != null && ctx.defCall != DefCall.GOAL_LINE && look.boxDefenders < 8
        val cbDepth = if (look.cornersPress) 1.2f else 7f
        val lShade = if (look.leftCbInside) 1.6f else 0f
        val rShade = if (look.rightCbInside) -1.6f else 0f
        val lbDepth = 4.5f
        val slots = mutableListOf(
            Slot("DE_L", "DL", dl[0], Pt(-5.6f, 1f), false),
            Slot("DT_L", "DL", dl[1], Pt(-1.6f, 1f), false),
            Slot("DT_R", "DL", dl[2], Pt(1.6f, 1f), false),
            Slot("DE_R", "DL", dl[3], Pt(5.6f, 1f), false),
            Slot("LB_W", "LB", lb[0], Pt(-4f * str, if (look.linebackerWalkUp) 1.6f else lbDepth), false),
            Slot("LB_M", "LB", lb[1], Pt(0f, lbDepth + 0.5f), false),
            Slot("CB_L", "CB", cb[0], Pt(leftWide.x + lShade, cbDepth), false),
            Slot("CB_R", "CB", cb[1], Pt(rightWide.x + rShade, cbDepth), false),
        )
        slots += if (nickel) Slot("NB", "CB", cb[2], Pt(slotRecv!!.start.x - str * 1f, if (look.cornersPress) 1.5f else 5.5f), false)
        else Slot("NB", "LB", lb[2], Pt(4f * str, if (look.boxDefenders >= 8) 2.5f else lbDepth), false)
        when (look.deepSafeties) {
            2 -> {
                slots += Slot("FS", "S", s[0], Pt(-10f * str, 13f), false)
                slots += Slot("SS", "S", s[1], Pt(10f * str, if (look.safetyCreep) 9f else 13f), false)
            }
            1 -> {
                slots += Slot("FS", "S", s[0], Pt(0f, 14f), false)
                slots += Slot("SS", "S", s[1], Pt(7f * str, if (look.safetyCreep) 5f else 8f), false)
            }
            else -> {
                slots += Slot("FS", "S", s[0], Pt(-3f * str, 6f), false)
                slots += Slot("SS", "S", s[1], Pt(6f * str, 4f), false)
            }
        }
        return slots
    }

    /** Zone landmarks for the real call, mirrored to the offense's strong side. */
    private fun zonesFor(ctx: PlayContext, off: List<Slot>): Map<String, Pt> {
        val str = strength(off)
        return ctx.defPlay.zones.mapValues { (_, z) -> Pt(z.at.x * str, z.at.y) }
    }

    /** Man assignments for the real call: defender key -> receiver key. */
    private fun manFor(ctx: PlayContext, def: List<Slot>, receivers: List<Slot>): Map<String, String> {
        if (!ctx.defPlay.man) return emptyMap()
        val zoneKeys = ctx.defPlay.zones.keys
        val order = listOf("CB_L", "CB_R", "NB", "SS", "LB_W", "LB_M", "FS")
        val free = receivers.toMutableList()
        val out = linkedMapOf<String, String>()
        // Corners take the widest receivers first, then everyone else takes the nearest.
        for (k in order) {
            if (k in ctx.defPlay.rushers || k in zoneKeys) continue
            val dSlot = def.firstOrNull { it.key == k } ?: continue
            val pick = when (k) {
                "CB_L" -> free.filter { it.start.x < 0 }.minByOrNull { it.start.x } ?: free.minByOrNull { it.start.dist(dSlot.start) }
                "CB_R" -> free.filter { it.start.x > 0 }.maxByOrNull { it.start.x } ?: free.minByOrNull { it.start.dist(dSlot.start) }
                else -> free.minByOrNull { abs(it.start.x - dSlot.start.x) + abs(it.start.y - dSlot.start.y) * 0.3f }
            } ?: break
            out[k] = pick.key
            free.remove(pick)
        }
        return out
    }

    // ---------- main entry ----------

    fun resolve(ctx: PlayContext, look: DefLook): PlayResult {
        val bigDown = ctx.down >= 3
        val noise = ctx.hostileCrowd
        val silentCut = if (ctx.silentCount) 0.4 else 1.0
        val falseStart = 0.010 + noise * (if (bigDown) 0.03 else 0.012) * silentCut
        if (chance(falseStart)) {
            val loud = noise >= 0.55
            return PlayResult(
                PlayType.PENALTY, -5,
                if (loud) "False start! The crowd noise gets to the line. 5 yards." else "False start on the offense, 5 yards.",
                clockStops = true, durationSeconds = 0, anim = null, penalty = Penalty("False start", -5, onOffense = true),
            )
        }
        // Can't hear the call: the play clock runs out while the offense sorts it out.
        if (noise > 0.65 && chance((noise - 0.65) * 0.08 * (if (ctx.silentCount) 0.5 else 1.0))) {
            return PlayResult(
                PlayType.PENALTY, -5, "They can't hear the call over the crowd. Delay of game, 5 yards.", clockStops = true,
                durationSeconds = 0, anim = null, penalty = Penalty("Delay of game", -5, onOffense = true),
            )
        }
        if (chance(0.008)) {
            return PlayResult(
                PlayType.PENALTY, 5, "Offside on the defense, 5 yards.", clockStops = true,
                durationSeconds = 0, anim = null, penalty = Penalty("Offside", 5, onOffense = false),
            )
        }

        val off = offenseSlots(ctx)
        val def = defenseSlots(ctx, look, off)
        val play = ctx.call.play
        val result = (if (play.isPass) pass(ctx, off, def) else run(ctx, off, def)).let { r ->
            val m = play.motion
            if (m == null || r.anim == null) r else r.copy(anim = withMotion(r.anim, m, off, ctx.call.flipped))
        }

        if (result.type != PlayType.PENALTY && chance(0.035)) {
            val holding = !play.isPass || chance(0.6)
            return if (holding && result.yards > 0) {
                result.copy(
                    type = PlayType.PENALTY, yards = -10, text = "Holding on the offense wipes it out. 10-yard penalty.",
                    clockStops = true, penalty = Penalty("Holding", -10, onOffense = true),
                )
            } else if (play.isPass && result.type == PlayType.INCOMPLETE) {
                val y = (8 + rng.nextInt(15)).coerceAtMost(99 - ctx.ballOn)
                result.copy(
                    type = PlayType.PENALTY, yards = y, text = "Pass interference on the defense! $y yards and a first down.",
                    clockStops = true, penalty = Penalty("Pass interference", y, onOffense = false, automaticFirst = true),
                )
            } else result
        }
        return result
    }

    /**
     * Pre-snap motion: hold everyone still while the man in motion jogs from where he first lined up
     * to his spot, then play the snap exactly as resolved.
     */
    private fun withMotion(anim: PlayAnim, m: PreSnapMotion, off: List<Slot>, flipped: Boolean): PlayAnim {
        val slotIdx = off.indexOfFirst { it.key == m.slot }
        if (slotIdx < 0 || slotIdx >= anim.tracks.size) return anim
        val track = anim.tracks[slotIdx]
        if (!track.offense) return anim
        val to = track.points.first()
        val from = if (flipped) flipPt(m.from) else m.from
        val dist = from.dist(to)
        if (dist < 0.5f) return anim
        val n = ((dist / 6.5f) / anim.dt).toInt().coerceIn(4, 40) + 3 // jog at ~6.5 yd/s, then a short set
        val tracks = anim.tracks.mapIndexed { i, t ->
            val pre = if (i == slotIdx) List(n) { k -> lerp(from, to, (k.toFloat() / (n - 3)).coerceAtMost(1f)) }
            else List(n) { t.points.first() }
            t.copy(points = pre + t.points)
        }
        return anim.copy(tracks = tracks, ball = List(n) { anim.ball.first() } + anim.ball)
    }

    // ---------- helpers ----------

    private fun fatigueMult(p: Player, gameFatigue: Double): Double =
        (0.82 + 0.18 * p.energy / 100.0) * (1.0 - gameFatigue * (100 - p.ratings.stamina) / 400.0)

    private fun planEdge(ctx: PlayContext): Double {
        var e = 0.0
        val c = ctx.call.concept
        val dc = ctx.defCall
        val op = ctx.offense.gamePlan
        val dp = ctx.defense.gamePlan
        if (GamePlanPoint.BEAT_THE_BLITZ in op && dc == DefCall.BLITZ && (c == OffConcept.QUICK_PASS || c == OffConcept.SCREEN)) e += 0.5
        if (GamePlanPoint.PLAY_ACTION_SHOTS in op && c == OffConcept.PLAY_ACTION) e += 0.4
        if (GamePlanPoint.POUND_THE_RUN in op && (c == OffConcept.INSIDE_RUN || c == OffConcept.OUTSIDE_RUN)) e += 0.3
        if (GamePlanPoint.STOP_THE_I_FORM_RUN in dp && ctx.call.formation == Formation.I_FORM && !c.isPass) e -= 0.5
        if (GamePlanPoint.SIT_ON_SHOTGUN_PASSES in dp && ctx.call.formation in setOf(Formation.SHOTGUN, Formation.DOUBLES, Formation.BUNCH, Formation.EMPTY) && c.isPass) e -= 0.3
        if (GamePlanPoint.BRACKET_DEEP_SHOTS in dp && (c == OffConcept.DEEP_SHOT || c == OffConcept.PLAY_ACTION)) e -= 0.4
        if (GamePlanPoint.SNIFF_OUT_SCREENS in dp && c == OffConcept.SCREEN) e -= 0.6
        if (DefTendency.SOFT_VS_RUN in ctx.defense.defTendencies && !c.isPass) e += 0.4
        e += 0.15 * (ctx.offense.chemistry - ctx.defense.chemistry)
        return e
    }

    /**
     * Play design vs coverage: the classic answers. Smash beats Cover 2, Mesh beats man,
     * Four Verticals stresses Cover 3, a draw punishes a blitz, a counter beats a slanting line.
     */
    private fun designEdge(play: OffPlay, d: DefPlay): Double {
        if (play.isCustom) return CustomPlays.designEdge(play, d)
        val c3 = d.id.startsWith("c3") || d.id == "fire_zone" || d.id == "pinch" || d.id == "stunt_fill" || d.id == "robber_44"
        val c2 = d.id == "c2_zone" || d.id == "tampa2"
        val c4 = d.id == "c4" || d.id == "prevent"
        val man = d.man
        val blitz = d.category == DefCall.BLITZ
        return when (play.id) {
            "smash" -> if (c2) 1.0 else if (c4) -0.3 else 0.0
            "mesh" -> if (man) 1.0 else -0.2
            "slants" -> if (man || blitz) 0.6 else if (c2 || d.id == "tampa2" || d.category == DefCall.BASE_ZONE) -0.4 else 0.0
            "snag" -> if (c3 || c2) 0.5 else -0.2
            "stick", "spacing", "curl_flat" -> if (!man) 0.6 else -0.4
            "quick_outs" -> if (c3 || c4) 0.6 else if (c2) -0.6 else 0.0
            "four_verts" -> if (c3) 0.9 else if (c2) 0.4 else if (c4) -1.0 else 0.0
            "post_wheel" -> if (c3 || man) 0.6 else 0.0
            "dagger" -> if (c3 || d.id == "c1_press") 0.6 else if (d.id == "tampa2") -0.4 else 0.0
            "levels" -> if (c3 || c4) 0.5 else 0.0
            "y_cross" -> if (c3 || d.id == "c1_press") 0.7 else if (d.id == "c1_robber") -0.6 else 0.0
            "fades" -> if (d.id == "c1_press" || d.id == "c0_blitz") 0.8 else if (c2) -0.6 else 0.0
            "mills" -> if (c4 || c3) 0.5 else 0.0
            "rb_screen" -> if (blitz) 0.6 else if (d.category == DefCall.RUN_STUFF) -0.3 else 0.0
            "bubble" -> if (d.id == "c1_press" || blitz) 0.3 else if (c3) 0.3 else 0.0
            "draw", "qb_draw" -> if (blitz) 0.8 else if (d.category == DefCall.PREVENT) 1.0 else if (d.category == DefCall.RUN_STUFF) -0.5 else 0.0
            "counter" -> if (d.id == "pinch" || d.id == "stunt_fill") 0.8 else 0.0
            "power_o", "duo" -> if (d.id == "robber_44" || d.category == DefCall.GOAL_LINE) -0.4 else if (d.category == DefCall.TWO_DEEP) 0.4 else 0.0
            "outside_zone", "stretch" -> if (d.id == "pinch") 0.7 else if (d.id == "robber_44") -0.3 else 0.0
            "toss" -> if (d.id == "pinch" || blitz) 0.5 else if (d.category == DefCall.GOAL_LINE) -0.6 else 0.0
            "zone_read", "speed_option" -> if (d.id == "fire_zone") -0.4 else if (man) 0.5 else 0.0
            "pa_post", "pa_shot" -> if (d.category == DefCall.RUN_STUFF || d.id == "c1_robber") 0.8 else if (c4) -0.5 else 0.0
            "pa_boot" -> if (blitz) -0.5 else 0.3
            else -> 0.0
        }
    }

    private fun edgeFor(ctx: PlayContext) =
        Matchups.edge(ctx.call.concept, ctx.defCall) * 0.8 + designEdge(ctx.call.play, ctx.defPlay) + planEdge(ctx) - ctx.familiarity

    private fun clampYards(ctx: PlayContext, y: Int): Int = y.coerceIn(-ctx.ballOn, 100 - ctx.ballOn)

    private fun clampX(x: Float) = x.coerceIn(-25.8f, 25.8f)

    // ---------- runs ----------

    private fun run(ctx: PlayContext, off: List<Slot>, def: List<Slot>): PlayResult {
        val play = ctx.call.play
        val rd = play.run!!
        val c = play.concept
        val qb = off.first { it.key == Slots.QB }
        val edge = edgeFor(ctx)
        val flipSign = if (ctx.call.flipped) -1f else 1f
        val holeX = rd.holeX * flipSign

        val option = rd.scheme == RunScheme.OPTION
        val readCrash = ctx.defCall == DefCall.RUN_STUFF || ctx.defCall == DefCall.BLITZ
        val qbKeeps = when {
            rd.carrier == Slots.QB -> true
            option -> chance(0.35 + (if (readCrash) 0.25 else 0.0) + (qb.player.ratings.decisions - 60) / 200.0)
            else -> false
        }
        // Speed option: QB may pitch instead.
        val pitch = play.id == "speed_option" && chance(0.45)
        val designed = off.first { it.key == rd.carrier }
        val rbSlot = off.first { it.key == Slots.RB }
        val carrier = when {
            pitch -> rbSlot
            option && !qbKeeps -> designed
            qbKeeps -> qb
            else -> designed
        }
        val cr = carrier.player.ratings
        val cm = fatigueMult(carrier.player, ctx.offenseFatigue)

        val blockers = off.filter { it.label == "OL" || it.label == "TE" || it.label == "FB" }
        val block = blockers.map { (if (it.label == "OL") it.player.ratings.runBlock else it.player.ratings.blocking) * fatigueMult(it.player, ctx.offenseFatigue) }.average() -
            (if (ctx.silentCount) 2.5 else 0.0)
        val front = def.filter { it.label == "DL" || it.label == "LB" }
            .map { (it.player.ratings.runStop * 0.6 + it.player.ratings.blockShedding * 0.4) * fatigueMult(it.player, ctx.defenseFatigue) }.average()
        // Numbers in the box: extra blockers (2-TE, fullback) help, an 8-man box hurts.
        val boxCount = def.count { it.start.y < 6f && abs(it.start.x) < 9f }
        val blockerCount = blockers.size
        val numbers = (blockerCount - boxCount) * 0.25
        val trench = soft((block - front) / 36.0, 0.7) + numbers

        val side = holeX.sign
        val shadeBonus = if (abs(holeX) > 5f && ((side < 0 && DefTendency.LEFT_CB_SHADES_INSIDE in ctx.defense.defTendencies) ||
                (side > 0 && DefTendency.RIGHT_CB_SHADES_INSIDE in ctx.defense.defTendencies))) 0.4 else 0.0

        val skill = when (rd.scheme) {
            RunScheme.ZONE -> (cr.vision * 0.4 + cr.elusiveness * 0.2 + cr.speed * 0.2 + cr.strength * 0.2)
            RunScheme.GAP -> (cr.strength * 0.35 + cr.vision * 0.2 + cr.speed * 0.25 + cr.elusiveness * 0.2)
            RunScheme.OUTSIDE -> (cr.speed * 0.45 + cr.acceleration * 0.2 + cr.elusiveness * 0.2 + cr.vision * 0.15)
            else -> (cr.vision + cr.elusiveness + cr.speed + cr.strength) / 4.0
        }.let { it * cm }
        val tackleD = def.filter { it.label != "DL" }.map { it.player.ratings.tackling }.average()
        // The carrier against the men trying to bring him down, not against an absolute scale.
        val skillGap = soft((skill - tackleD) / 36.0, 0.7)
        val shortYardage = play.id == "qb_sneak" || play.id == "fb_dive"
        val spread = when (rd.scheme) {
            RunScheme.OUTSIDE -> 3.4
            RunScheme.ZONE -> 2.6
            else -> 2.8
        }
        val mean = if (shortYardage) 1.9 + 0.5 * trench + 0.3 * edge
        else 4.1 + 1.1 * (edge + shadeBonus) + 0.85 * trench + 0.6 * skillGap
        var yards = (mean + gauss() * (if (shortYardage) 1.4 else spread)).roundToInt()
        val tflP = (if (rd.scheme == RunScheme.OUTSIDE) 0.08 else 0.055) - 0.02 * trench - 0.02 * edge
        if (!shortYardage && chance(tflP)) yards = -rng.nextInt(1, 4)
        val safetySpeed = def.filter { it.label == "S" }.map { it.player.ratings.speed }.average()
        val breakP = (0.035 + 0.02 * (edge + shadeBonus) + soft((cr.speed - safetySpeed) / 350.0 + (cr.elusiveness - tackleD) / 450.0, 0.04) + 0.01 * skillGap +
            (if (rd.scheme == RunScheme.OUTSIDE) 0.01 else 0.0)).coerceIn(0.005, 0.18) * ctx.conditions.footing
        val broke = !shortYardage && yards > 3 && chance(breakP)
        if (broke) yards += 8 + (rng.nextDouble() * rng.nextDouble() * 70).toInt()
        if (qbKeeps && carrier === qb && !shortYardage) yards += ((qb.player.ratings.speed - 70) / 10.0).roundToInt()
        yards = clampYards(ctx, yards)

        val fumble = chance(0.011 * (1.0 + soft((70 - cr.carrying) / 60.0, 0.35)) * (if (ctx.defCall == DefCall.RUN_STUFF) 1.2 else 1.0) * ctx.conditions.fumbleMult(ctx.offenseIsAway))
        val td = ctx.ballOn + yards >= 100
        val outOfBounds = !td && !fumble && abs(holeX) > 5f && yards > 4 && chance(if (ctx.hurryUp) 0.5 else 0.25)
        val bigHit = chance(0.12) || (yards <= 0 && chance(0.3))

        val name = carrier.player.shortName
        val dir = if (holeX < -1) "left" else if (holeX > 1) "right" else "up the middle"
        val text = when {
            fumble -> "$name fumbles! The defense recovers."
            td -> "${play.name}: $name runs it in from ${100 - ctx.ballOn} out. TOUCHDOWN!"
            pitch && yards > 0 -> "${play.name}: ${qb.player.shortName} pitches to $name, $yards yard${if (yards == 1) "" else "s"}${if (outOfBounds) ", out of bounds" else ""}."
            yards < 0 -> "${play.name}: $name stopped for a loss of ${-yards}."
            yards == 0 -> "${play.name}: $name stuffed at the line, no gain."
            option && qbKeeps -> "${play.name}: ${qb.player.shortName} keeps and runs $dir for $yards."
            else -> "${play.name}: $name runs $dir for $yards yard${if (yards == 1) "" else "s"}${if (outOfBounds) ", out of bounds" else ""}."
        }

        val anim = if (ctx.withAnimation) animateRun(ctx, off, def, carrier, designed, holeX, yards, td, outOfBounds, qbKeeps, pitch) else null
        return PlayResult(
            type = if (fumble) PlayType.FUMBLE_LOST else PlayType.RUN,
            yards = yards,
            text = text,
            clockStops = outOfBounds || fumble || td,
            durationSeconds = (5 + abs(yards) / 6).coerceAtMost(12),
            anim = anim,
            turnoverReturn = if (fumble) rng.nextInt(0, 6) else 0,
            bigHit = bigHit,
            ballCarrierId = carrier.player.id,
            outOfBounds = outOfBounds,
        )
    }

    private fun animateRun(
        ctx: PlayContext, off: List<Slot>, def: List<Slot>, carrier: Slot, designed: Slot, holeX: Float, yards: Int,
        td: Boolean, oob: Boolean, qbKeeps: Boolean, pitch: Boolean,
    ): PlayAnim {
        val play = ctx.call.play
        val qb = off.first { it.key == Slots.QB }
        val rb = off.first { it.key == Slots.RB }
        val side = if (holeX == 0f) 1f else holeX.sign
        val underCenter = qb.start.y > -2f
        val endY = if (td) (100 - ctx.ballOn) + 1.5f else yards.toFloat()
        val drift = when {
            yards > 8 -> side * min(yards * 0.35f, 14f) + (animRng.nextFloat() - 0.5f) * 4f
            else -> (animRng.nextFloat() - 0.5f) * 2f
        }
        var endX = clampX(holeX * 1.15f + drift)
        if (oob) endX = 26.6f * (if (endX == 0f) side else endX.sign)
        val endPt = Pt(endX, endY)
        val holePt = Pt(holeX, 0.4f)
        val fixed = mutableMapOf<String, SampledPath>()
        val fixedUntil = mutableMapOf<String, Float>()

        // QB: open to the mesh, hand off (or keep), then carry out his fake.
        val mesh = Pt((qb.start.x + rb.start.x) / 2f + side * 0.6f, if (underCenter) qb.start.y - 1.6f else qb.start.y + 0.3f)
        val carrierWps: List<Pt>
        var handoffT = 0.7f
        if (carrier === qb) {
            val ride = if (play.run?.scheme == RunScheme.OPTION) listOf(mesh) else emptyList()
            val press = Pt(holeX * 0.7f, -0.6f)
            val cut = Pt(clampX(holeX + (endX - holeX) * 0.3f), min(endY, 4f).coerceAtLeast(endY.coerceAtMost(0f)))
            carrierWps = ride + listOf(press, holePt) + (if (endY > 4f) listOf(cut) else emptyList()) + endPt
            fixed[Slots.QB] = Motion.follow(qb.start, carrierWps, qb.player, delay = 0.25f)
            handoffT = 0.25f
            // Back runs his fake / pitch relationship.
            val fakeEnd = if (play.id == "speed_option") Pt(clampX(holeX * 1.6f), 2f) else Pt(-side * 4f, rb.start.y + 3f)
            fixed[Slots.RB] = Motion.follow(rb.start, listOf(mesh, fakeEnd), rb.player, delay = 0.1f)
            fixedUntil[Slots.RB] = 1.4f
        } else if (pitch) {
            // QB attacks the edge, pitches to the trailing back.
            val qbPath = Motion.follow(qb.start, listOf(Pt(holeX * 0.6f, qb.start.y + 1.5f)), qb.player, delay = 0.2f)
            fixed[Slots.QB] = qbPath
            handoffT = 1.0f
            val trail = Pt(holeX * 0.8f, rb.start.y + 1f)
            carrierWps = listOf(trail, Pt(holeX * 1.2f, 0.5f)) + (if (endY > 4f) listOf(Pt(clampX(holeX * 1.3f), 4f)) else emptyList()) + endPt
            fixed[Slots.RB] = Motion.follow(rb.start, carrierWps, rb.player, delay = 0.1f)
        } else {
            val toss = play.id == "toss"
            val wps = mutableListOf<Pt>()
            if (toss) wps += Pt(holeX * 0.5f, carrier.start.y + 0.8f) else wps += mesh
            if (play.run?.scheme == RunScheme.ZONE) wps += Pt(holeX * 0.8f, -1.2f)
            if (play.run?.scheme == RunScheme.DRAW) wps += Pt(carrier.start.x * 0.5f, carrier.start.y + 0.6f)
            wps += holePt
            if (endY > 4f) {
                // Second-level cut: zone runs sometimes cut back.
                val cutback = play.run?.scheme == RunScheme.ZONE && animRng.nextFloat() < 0.35f
                val cx = if (cutback) holeX - side * 3f else holeX + side * 1.5f
                wps += Pt(clampX(cx), min(endY, 5f))
            }
            wps += endPt
            carrierWps = wps
            val delay = if (play.run?.scheme == RunScheme.DRAW) 0.9f else 0.12f
            val path = Motion.follow(carrier.start, carrierWps, carrier.player, delay = delay)
            fixed[carrier.key] = path
            handoffT = if (toss) 0.45f else (path.timeNear(mesh, 0.6f) ?: 0.7f)
            // QB meets the back at the mesh, then fakes a bootleg.
            val qbWps = if (toss) listOf(Pt(side * 0.8f, qb.start.y - 0.6f), Pt(-side * 1.5f, qb.start.y - 1.5f))
            else if (play.run?.scheme == RunScheme.DRAW) listOf(Pt(qb.start.x, qb.start.y - 2f), mesh, Pt(-side * 3f, qb.start.y - 1.5f))
            else listOf(mesh, Pt(-side * 4f, mesh.y - 0.5f))
            fixed[Slots.QB] = Motion.follow(qb.start, qbWps, qb.player, delay = 0.15f, speedScale = 0.7f)
            if (play.run?.scheme == RunScheme.OPTION && designed.key != carrier.key) {
                // (handled above)
            }
        }
        // Decoy routes on runs (e.g. receivers clearing out on a draw).
        for ((k, r) in play.routes) {
            val s = off.firstOrNull { it.key == k } ?: continue
            if (s === carrier || fixed.containsKey(k)) continue
            fixed[k] = Motion.follow(s.start, routePoints(r, s.start, ctx.call.flipped).drop(1).map { Pt(clampX(it.x), it.y) }, s.player, delay = 0.1f)
            fixedUntil[k] = 1.3f
        }
        val carrierPath = fixed[carrier.key]!!
        val tWhistle = (carrierPath.timeNear(endPt, 0.1f) ?: carrierPath.duration).coerceAtLeast(1.2f)
        val qbPath = fixed[Slots.QB]!!
        val ball: (Float) -> Pt = { t ->
            when {
                t < 0.2f -> lerp(Pt(0f, -0.7f), qb.start, t / 0.2f)
                carrier === qb -> qbPath.at(t)
                pitch -> if (t < handoffT) qbPath.at(t) else if (t < handoffT + 0.3f) lerp(qbPath.at(handoffT), carrierPath.at(handoffT + 0.3f), (t - handoffT) / 0.3f) else carrierPath.at(t)
                t < handoffT -> qbPath.at(t)
                else -> carrierPath.at(t)
            }
        }
        val scene = Scene(
            off = off, def = def, defPlay = ctx.defPlay, fixed = fixed.mapValues { (k, p) -> limit(p, fixedUntil[k]) },
            ball = ball, tWhistle = tWhistle, endPt = endPt, isRun = true, holeX = holeX,
            rushers = ctx.defPlay.rushers.toSet(), man = manFor(ctx, def, receiversOf(off)), zones = zonesFor(ctx, off),
            carrierKey = carrier.key, tCarry = handoffT, noTackle = td || oob,
            runReadDelay = if (play.run?.scheme == RunScheme.DRAW) 1.0f else 0.4f,
            highlightKey = carrier.key,
        )
        return choreo.render(scene, ctx.distance.toFloat())
    }

    /** A fixed path that only applies until [until]; afterwards the player moves freely. */
    private fun limit(p: SampledPath, until: Float?): SampledPath {
        if (until == null) return p
        return SampledPath(p.dt, p.pts, until)
    }

    // ---------- passes ----------

    class Route(val slot: Slot, val def: RouteDef, val path: SampledPath) {
        val depthClass get() = def.depth
        fun at(t: Float) = path.at(t)
    }

    private fun routesFor(ctx: PlayContext, off: List<Slot>, pressCorners: Boolean): List<Route> {
        val play = ctx.call.play
        return play.routes.mapNotNull { (k, r) ->
            val s = off.firstOrNull { it.key == k } ?: return@mapNotNull null
            val wide = abs(s.start.x) > 15f
            val jam = if (pressCorners && wide) 0.25f * (1f - s.player.ratings.release / 120f) else 0f
            val pts = routePoints(r, s.start, ctx.call.flipped).drop(1).map { Pt(clampX(it.x), it.y) }
            val delay = when {
                r.depth == 0 && k == Slots.RB -> 0.6f // screens: sell the block first
                r.depth == 0 && s.label == "TE" -> 0.7f
                else -> 0.05f + jam
            }
            Route(s, r, Motion.follow(s.start, pts, s.player, delay = delay, maxTime = 8f))
        }
    }

    private fun qbDropPath(ctx: PlayContext, qb: Slot): SampledPath {
        val c = ctx.call.concept
        val play = ctx.call.play
        val under = qb.start.y > -2f
        val flip = if (ctx.call.flipped) -1f else 1f
        val wps: List<Pt> = when {
            play.id == "pa_boot" -> listOf(Pt(1.2f * flip, qb.start.y - 1.5f), Pt(-8f * flip, -6.5f))
            c == OffConcept.PLAY_ACTION || play.playAction -> listOf(Pt(0.9f * flip, qb.start.y - (if (under) 1.8f else 0.3f)), Pt(0f, if (under) -7.5f else -7.2f))
            c == OffConcept.SCREEN -> listOf(Pt(0f, qb.start.y - (if (under) 4.5f else 2.5f)))
            c == OffConcept.QUICK_PASS -> listOf(Pt(0f, qb.start.y - (if (under) 2.8f else 1.0f)))
            c == OffConcept.MEDIUM_PASS -> listOf(Pt(0f, qb.start.y - (if (under) 5.0f else 2.2f)))
            else -> listOf(Pt(0f, qb.start.y - (if (under) 6.2f else 3.2f)))
        }
        return Motion.follow(qb.start, wps, qb.player, delay = 0.12f, speedScale = 0.62f)
    }

    private fun pass(ctx: PlayContext, off: List<Slot>, def: List<Slot>): PlayResult {
        val play = ctx.call.play
        val c = play.concept
        val dp = ctx.defPlay
        val screen = c == OffConcept.SCREEN
        val qbSlot = off.first { it.key == Slots.QB }
        val qb = qbSlot.player
        val qr = qb.ratings
        val qm = fatigueMult(qb, ctx.offenseFatigue)
        val edge = edgeFor(ctx)
        val press = dp.man && (dp.category == DefCall.MAN_PRESS || dp.category == DefCall.BLITZ || dp.category == DefCall.GOAL_LINE)
        val routes = routesFor(ctx, off, press)
        val routeKeys = routes.map { it.slot.key }.toSet()
        val man = manFor(ctx, def, routes.map { it.slot })
        val zones = zonesFor(ctx, off)

        // Protection: linemen plus anyone who stays in, against the rushers.
        val blockers = off.filter { it.key != Slots.QB && it.key !in routeKeys }
        val rushGroup = def.filter { it.key in dp.rushers }
        val protect = blockers.map {
            (if (it.label == "OL") it.player.ratings.passBlock else it.player.ratings.blocking) * fatigueMult(it.player, ctx.offenseFatigue)
        }.average() + (if (c == OffConcept.PLAY_ACTION || play.playAction) 3.0 else 0.0) - (if (ctx.silentCount) 3.0 else 0.0)
        // A roaring home crowd gets its pass rush off the ball first.
        val crowdJump = if (ctx.offenseIsAway) ctx.hostileCrowd * 3.0 else 0.0
        val rush = rushGroup.map { it.player.ratings.passRush * fatigueMult(it.player, ctx.defenseFatigue) }.average() + crowdJump
        val unblocked = (rushGroup.size - blockers.size).coerceAtLeast(0)
        val extraBlock = (blockers.size - rushGroup.size).coerceAtLeast(0)
        val timeToPressure = (2.75 + soft((protect - rush) / 36.0, 0.3) - (rushGroup.size - 4) * 0.35 - unblocked * 0.45 + extraBlock * 0.15 + gauss() * 0.6)
            .coerceAtLeast(0.9)
        val needed = when (c) {
            OffConcept.QUICK_PASS -> 1.6
            OffConcept.MEDIUM_PASS -> 2.5
            OffConcept.DEEP_SHOT -> 3.0
            OffConcept.PLAY_ACTION -> 2.9
            OffConcept.SCREEN -> 1.35
            else -> 2.5
        }

        data class Option(val route: Route, val cover: Slot, val open: Double, val read: Int)
        val tLook = needed.toFloat()
        val options = routes.filter { !screen || it.depthClass == 0 }.map { r ->
            val recv = r.slot.player
            val rr = recv.ratings
            val rm = fatigueMult(recv, ctx.offenseFatigue)
            val spot = r.at(tLook + 0.5f)
            val manDef = man.entries.firstOrNull { it.value == r.slot.key }?.key?.let { k -> def.first { it.key == k } }
            val zoneDef = if (!dp.man || manDef == null) zones.entries.filter { it.key !in dp.rushers }
                .minByOrNull { it.value.dist(spot) }?.let { e -> def.first { it.key == e.key } } else null
            // Custom defenses can mix man and zone: a receiver nobody mans up is only free if no zone sits near him either.
            val uncovered = dp.man && manDef == null && (!dp.id.startsWith(CustomPlays.DEF_PREFIX) || zoneDef == null)
            val cover = manDef ?: zoneDef ?: def.filter { it.key !in dp.rushers }.minBy { it.start.dist(spot) }
            val cvr = cover.player.ratings
            val cm = fatigueMult(cover.player, ctx.defenseFatigue)
            val recvSkill = (rr.routeRunning * 0.4 + rr.speed * 0.35 + rr.release * 0.25) * rm
            val defSkill = (if (manDef != null) cvr.manCoverage * 0.6 + cvr.speed * 0.4 else cvr.zoneCoverage * 0.6 + cvr.awareness * 0.2 + cvr.speed * 0.2) * cm
            var open = soft((recvSkill - defSkill) / 28.0, 0.9) + edge
            if (zoneDef != null) {
                // Holes in the zone: distance from the nearest landmark to where the ball arrives.
                val gap = zones[zoneDef.key]!!.dist(spot)
                open += ((gap - 4.5) / 6.0).coerceIn(-0.5, 1.0) * 0.6
            }
            if (uncovered) open += if (dp.category == DefCall.BLITZ) 1.6 else 1.2
            if (recv.overall >= 85 && cover.player.overall <= 72) open += 0.4
            // A corner shading inside gets beaten outside and deep.
            val outsideBreak = r.def.name in setOf("Go", "Out", "Quick out", "Corner", "Comeback", "Wheel", "Hitch", "Fade")
            val leftShade = DefTendency.LEFT_CB_SHADES_INSIDE in ctx.defense.defTendencies && cover.key == "CB_L"
            val rightShade = DefTendency.RIGHT_CB_SHADES_INSIDE in ctx.defense.defTendencies && cover.key == "CB_R"
            if ((leftShade || rightShade) && outsideBreak) open += 1.1 +
                if (GamePlanPoint.ATTACK_SHADING_CORNER in ctx.offense.gamePlan) 0.4 else 0.0
            if (DefTendency.SAFETY_BITES_RUN in ctx.defense.defTendencies && (c == OffConcept.PLAY_ACTION || play.playAction) && r.depthClass == 3) open += 1.2
            val read = play.reads.indexOf(r.slot.key).let { if (it < 0) 9 else it }
            Option(r, cover, open, read)
        }.ifEmpty {
            val r = routes.first()
            listOf(Option(r, def.first { it.key == "LB_M" }, 0.0, 0))
        }
        // Progression: first read that looks open enough, else the best he sees, else the checkdown.
        val noise = 0.3 + (100 - qr.decisions) / 80.0
        val ordered = options.sortedBy { it.read }
        val threshold = 0.35
        val seen = ordered.map { it to it.open + gauss() * noise * 0.5 }
        val pick = seen.firstOrNull { it.second >= threshold && it.first.read < 9 }?.first
            ?: seen.maxBy { it.second - it.first.read * 0.08 }.first

        val pressured = !screen && timeToPressure < needed
        val rusher = rushGroup.maxByOrNull { it.player.ratings.passRush + rng.nextInt(20) } ?: def.first()
        val qbPath = qbDropPath(ctx, qbSlot)
        if (pressured) {
            val pocket = (qr.decisions + qr.speed) / 2.0
            val sackP = (0.30 - soft((pocket - rush) / 300.0, 0.08)).coerceIn(0.15, 0.45)
            when {
                chance(sackP) -> {
                    val tSack = (timeToPressure + 0.35).toFloat()
                    val y = clampYards(ctx, qbPath.at(tSack).y.roundToInt().coerceAtMost(-2) - rng.nextInt(0, 3))
                    val strip = chance(0.08 * ctx.conditions.fumbleMult(ctx.offenseIsAway))
                    val text = if (strip) "${rusher.player.shortName} strip-sacks ${qb.shortName}! Defense recovers."
                    else "${qb.shortName} sacked by ${rusher.player.shortName} for a loss of ${-y}."
                    return PlayResult(
                        if (strip) PlayType.FUMBLE_LOST else PlayType.SACK, y, text, clockStops = strip,
                        durationSeconds = 5, anim = if (ctx.withAnimation) animateSack(ctx, off, def, routes, qbPath, rusher, tSack, y, man, zones) else null,
                        bigHit = true, ballCarrierId = qb.id, passerId = qb.id, defenderId = rusher.player.id,
                    )
                }
                qr.speed >= 70 && chance(0.5) -> {
                    var y = (2 + gauss() * 4 + (qr.speed - 70) / 5.0).roundToInt().coerceAtLeast(-2)
                    if (chance(0.06)) y += 15 + rng.nextInt(25)
                    y = clampYards(ctx, y)
                    val td = ctx.ballOn + y >= 100
                    val oob = !td && chance(0.4)
                    val text = if (td) "${qb.shortName} escapes and scrambles in for a TOUCHDOWN!" else "${qb.shortName} flushed out, scrambles for $y${if (oob) " and steps out" else ""}."
                    return PlayResult(
                        PlayType.SCRAMBLE, y, text, clockStops = oob || td, durationSeconds = 6,
                        anim = if (ctx.withAnimation) animateScramble(ctx, off, def, routes, qbPath, y, timeToPressure.toFloat(), td, oob, man, zones) else null,
                        ballCarrierId = qb.id, passerId = qb.id, outOfBounds = oob,
                    )
                }
                chance(0.25) -> {
                    val tThrow = timeToPressure.toFloat()
                    val side = if (pick.route.slot.start.x < 0) -1f else 1f
                    val away = Pt(side * 28f, max(2f, pick.route.at(tThrow).y))
                    return PlayResult(
                        PlayType.INCOMPLETE, 0, "Pressure! ${qb.shortName} throws it away.", clockStops = true, durationSeconds = 5,
                        anim = if (ctx.withAnimation) animatePass(ctx, off, def, routes, qbPath, pick.route, pick.cover, tThrow, away, PassResult.THROWN_AWAY, 0, 0, man, zones) else null,
                        passerId = qb.id,
                    )
                }
            }
        }

        // The throw.
        val tThrow = if (pressured) timeToPressure.toFloat() else needed.toFloat().coerceAtMost(pick.route.path.duration + 0.4f)
        val from = qbPath.at(tThrow)
        var air = 0.35f + pick.route.at(tThrow).dist(from) / 22f
        air = 0.35f + pick.route.at(tThrow + air).dist(from) / 22f
        val catchPt = pick.route.at(tThrow + air)
        val depth = catchPt.y.roundToInt()
        val recv = pick.route.slot.player
        // Rattled: a loud road crowd gets into a less aware quarterback's head.
        val rattled = if (ctx.offenseIsAway) ctx.hostileCrowd * (100 - qr.awareness) / 100.0 * 10.0 else 0.0
        val acc = (if (depth >= 15) qr.deepAccuracy else qr.shortAccuracy) * qm - (if (pressured) 12 else 0) -
            ctx.conditions.accuracyPenalty(depth) - rattled
        // Accuracy and hands count with diminishing returns, so even elite passers miss about a third of the time.
        // Both are measured against the defenders on the field, so two weak teams still play recognizable football.
        val cvr = pick.cover.player.ratings
        val accEdge = soft((acc - (cvr.zoneCoverage + cvr.manCoverage) / 2.0) * 0.0025, 0.06)
        val handsEdge = soft((recv.ratings.catching - cvr.ballSkills) * 0.0015, 0.025)
        val baseP = when {
            screen -> 0.8
            depth < 6 -> 0.66
            depth < 15 -> 0.52
            depth < 25 -> 0.38
            else -> 0.30
        }
        // Defenders who've seen this exact play all day jump the route.
        val jump = ctx.familiarity.coerceAtLeast(0.0)
        val pComplete = (baseP + 0.05 + soft(pick.open * 0.05, 0.06) + accEdge + handsEdge - ctx.conditions.catchPenalty(ctx.offenseIsAway) - jump * 0.07)
            .coerceIn(0.05, 0.88)
        val cover = pick.cover
        val pInt = ((0.016 + (if (depth >= 15) 0.02 else 0.0)) * (1.0 - pick.open * 0.22).coerceAtLeast(0.2) *
            (1.0 - soft((qr.decisions - 70) / 100.0, 0.3)) * (0.7 + cover.player.ratings.ballSkills / 160.0) * (if (pressured) 1.6 else 1.0) * (1.0 + jump * 0.8))
            .coerceIn(0.004, 0.15)

        val roll = rng.nextDouble()
        if (roll < pInt) {
            val ret = (rng.nextDouble() * rng.nextDouble() * 40).toInt()
            val pick6 = (ctx.ballOn + depth) - ret <= 0
            val text = if (pick6) "INTERCEPTED by ${cover.player.shortName}... and he takes it back for a TOUCHDOWN!"
            else "INTERCEPTED! ${cover.player.shortName} jumps the ${pick.route.def.name.lowercase()}."
            return PlayResult(
                PlayType.INTERCEPTION, depth.coerceAtMost(100 - ctx.ballOn), text, clockStops = true, durationSeconds = 6,
                anim = if (ctx.withAnimation) animatePass(ctx, off, def, routes, qbPath, pick.route, cover, tThrow, catchPt, PassResult.INTERCEPTED, 0, ret, man, zones, air) else null,
                turnoverReturn = ret, passerId = qb.id, defenderId = cover.player.id,
            )
        }
        if (roll < pInt + pComplete) {
            val rr = recv.ratings
            val dc = ctx.defCall
            var yac = when {
                screen -> 4.0 + gauss() * 5 + (if (dc == DefCall.BLITZ) 9.0 else 0.0) + (if (dc == DefCall.RUN_STUFF) -2.0 else 0.0)
                depth < 6 -> 2.5 + gauss() * 3
                depth < 15 -> 3.0 + gauss() * 3.5
                else -> 4.0 + gauss() * 8
            } + soft((rr.elusiveness + rr.speed - cover.player.ratings.tackling - cover.player.ratings.speed) / 25.0, 1.5)
            if (chance(0.04 + pick.open * 0.02 + (rr.speed - 80) / 400.0)) yac += 10 + rng.nextDouble() * rng.nextDouble() * 60
            if (!dp.man && depth >= 15) yac -= 2
            var total = (depth + yac.coerceAtLeast(0.0) * ctx.conditions.footing).roundToInt()
            total = clampYards(ctx, total)
            val fumble = chance(0.006 * ctx.conditions.fumbleMult(ctx.offenseIsAway))
            val td = ctx.ballOn + total >= 100
            val oob = !fumble && !td && chance(
                if (ctx.hurryUp) (if (abs(catchPt.x) > 12) 0.65 else 0.2) else if (abs(catchPt.x) > 15) 0.35 else 0.08,
            )
            val text = when {
                fumble -> "${recv.shortName} catches it but fumbles! Defense recovers."
                td -> "${play.name}: ${qb.shortName} finds ${recv.shortName}... TOUCHDOWN! ${100 - ctx.ballOn} yards."
                else -> "${play.name}: ${qb.shortName} to ${recv.shortName} on the ${pick.route.def.name.lowercase()}, $total yard${if (total == 1) "" else "s"}${if (oob) ", out of bounds" else ""}."
            }
            return PlayResult(
                if (fumble) PlayType.FUMBLE_LOST else PlayType.PASS_COMPLETE, total, text, clockStops = oob || td || fumble,
                durationSeconds = (6 + total / 8).coerceAtMost(12),
                anim = if (ctx.withAnimation) animatePass(ctx, off, def, routes, qbPath, pick.route, cover, tThrow, catchPt,
                    if (td) PassResult.TOUCHDOWN else if (oob) PassResult.COMPLETE_OOB else PassResult.COMPLETE, total, 0, man, zones, air) else null,
                bigHit = chance(0.15), ballCarrierId = recv.id, passerId = qb.id, outOfBounds = oob,
            )
        }
        val why = when {
            pick.open < -0.5 -> "broken up by ${cover.player.shortName}"
            chance(0.3) -> "dropped by ${recv.shortName}"
            else -> "off target"
        }
        return PlayResult(
            PlayType.INCOMPLETE, 0, "${play.name}: ${qb.shortName} looking for ${recv.shortName}, incomplete, $why.", clockStops = true, durationSeconds = 5,
            anim = if (ctx.withAnimation) animatePass(ctx, off, def, routes, qbPath, pick.route, cover, tThrow, catchPt, PassResult.INCOMPLETE, 0, 0, man, zones, air) else null,
            passerId = qb.id,
        )
    }

    private enum class PassResult { COMPLETE, COMPLETE_OOB, TOUCHDOWN, INCOMPLETE, INTERCEPTED, THROWN_AWAY }

    private fun concat(a: SampledPath, untilT: Float, b: SampledPath): SampledPath {
        val n = ((untilT / a.dt).toInt() + 1).coerceIn(1, a.pts.size)
        return SampledPath(a.dt, a.pts.take(n) + b.pts.drop(1))
    }

    private fun animatePass(
        ctx: PlayContext, off: List<Slot>, def: List<Slot>, routes: List<Route>, qbPath: SampledPath, target: Route, cover: Slot,
        tThrow: Float, catchPt: Pt, result: PassResult, totalYards: Int, intReturn: Int,
        man: Map<String, String>, zones: Map<String, Pt>, airTime: Float? = null,
    ): PlayAnim {
        val air = airTime ?: (0.35f + catchPt.dist(qbPath.at(tThrow)) / 22f)
        val tCatch = tThrow + air
        val fixed = mutableMapOf<String, SampledPath>()
        fixed[Slots.QB] = qbPath
        val completed = result == PassResult.COMPLETE || result == PassResult.COMPLETE_OOB || result == PassResult.TOUCHDOWN
        var endPt = catchPt
        var tWhistle = tCatch + 0.4f
        var interceptReturn: SampledPath? = null
        for (r in routes) {
            if (r === target && completed) {
                val endY = if (result == PassResult.TOUCHDOWN) (100 - ctx.ballOn) + 2f else totalYards.toFloat()
                var endX = clampX(catchPt.x + (if (abs(catchPt.x) < 20f) catchPt.x.sign * min(4f, (endY - catchPt.y) * 0.25f) else 0f) + (animRng.nextFloat() - 0.5f) * 3f)
                if (result == PassResult.COMPLETE_OOB) endX = 26.6f * (if (catchPt.x == 0f) 1f else catchPt.x.sign)
                endPt = Pt(endX, max(endY, catchPt.y))
                val mid = Pt(clampX((catchPt.x + endX) / 2f + (animRng.nextFloat() - 0.5f) * 3f), (catchPt.y + endPt.y) / 2f)
                val speedAtCatch = Motion.len((r.at(tCatch) - r.at(tCatch - 0.1f)) * 10f)
                val yac = Motion.follow(catchPt, if (endPt.dist(catchPt) > 6f) listOf(mid, endPt) else listOf(endPt), r.slot.player, startSpeed = speedAtCatch * 0.7f)
                val full = concat(r.path, tCatch, yac)
                fixed[r.slot.key] = full
                tWhistle = (full.timeNear(endPt, 0.1f) ?: full.duration).coerceAtLeast(tCatch + 0.3f)
            } else {
                fixed[r.slot.key] = r.path
            }
        }
        if (result == PassResult.INTERCEPTED) {
            val goal = -ctx.ballOn.toFloat() - 1f
            val retEnd = Pt(clampX(catchPt.x * 0.7f + (animRng.nextFloat() - 0.5f) * 8f), max(goal, catchPt.y - intReturn))
            interceptReturn = Motion.follow(catchPt, listOf(retEnd), cover.player, startSpeed = 2f)
            endPt = retEnd
            tWhistle = tCatch + (interceptReturn.timeNear(retEnd, 0.1f) ?: interceptReturn.duration).coerceAtLeast(0.4f)
        }
        // Receivers stop running their routes when the ball is caught or falls incomplete.
        val untilFree = if (completed) tCatch else tCatch + 0.3f
        val limited = fixed.mapValues { (k, p) ->
            if (k == Slots.QB || (completed && k == target.slot.key)) p else limit(p, untilFree)
        }
        val ballFrom = qbPath.at(tThrow)
        val carrierPath = if (completed) fixed[target.slot.key] else null
        val ball: (Float) -> Pt = { t ->
            when {
                t < 0.2f -> lerp(Pt(0f, -0.7f), off.first { it.key == Slots.QB }.start, t / 0.2f)
                t < tThrow -> qbPath.at(t)
                t < tCatch -> lerp(ballFrom, catchPt, (t - tThrow) / air)
                completed -> carrierPath!!.at(t)
                interceptReturn != null -> interceptReturn.at(t - tCatch)
                result == PassResult.THROWN_AWAY -> catchPt
                else -> lerp(catchPt, catchPt + Pt(0f, 1.5f), ((t - tCatch) / 0.4f).coerceAtMost(1f))
            }
        }
        val scene = Scene(
            off = off, def = def, defPlay = ctx.defPlay, fixed = limited, ball = ball, tWhistle = tWhistle, endPt = endPt,
            isRun = false, rushers = ctx.defPlay.rushers.toSet(), man = man, zones = zones,
            tThrow = tThrow, tCatch = tCatch, catchPt = catchPt,
            carrierKey = if (completed) target.slot.key else null, tCarry = tCatch,
            interceptorKey = if (result == PassResult.INTERCEPTED) cover.key else null, interceptReturn = interceptReturn,
            coverKey = if (result == PassResult.THROWN_AWAY) null else cover.key,
            noTackle = !completed || result != PassResult.COMPLETE,
            runReadDelay = if (ctx.call.concept == OffConcept.PLAY_ACTION) 0.9f else 0.45f,
            highlightKey = target.slot.key,
        )
        return choreo.render(scene, ctx.distance.toFloat())
    }

    private fun animateSack(
        ctx: PlayContext, off: List<Slot>, def: List<Slot>, routes: List<Route>, qbPath: SampledPath, rusher: Slot, tSack: Float, yards: Int,
        man: Map<String, String>, zones: Map<String, Pt>,
    ): PlayAnim {
        val qbAt = qbPath.at(tSack)
        val sackPt = Pt(qbAt.x, max(yards.toFloat(), qbAt.y - 1f))
        val qbFinal = concat(qbPath, tSack - 0.2f, Motion.follow(qbPath.at(tSack - 0.2f), listOf(sackPt), off.first { it.key == Slots.QB }.player, startSpeed = 1f))
        val fixed = mutableMapOf<String, SampledPath>(Slots.QB to qbFinal)
        for (r in routes) fixed[r.slot.key] = limit(r.path, tSack + 0.3f)
        val scene = Scene(
            off = off, def = def, defPlay = ctx.defPlay, fixed = fixed,
            ball = { t -> if (t < 0.2f) lerp(Pt(0f, -0.7f), off.first { it.key == Slots.QB }.start, t / 0.2f) else qbFinal.at(t) },
            tWhistle = tSack + 0.15f, endPt = sackPt, isRun = false, rushers = ctx.defPlay.rushers.toSet(), man = man, zones = zones,
            forcedTackler = rusher.key, highlightKey = Slots.QB,
        )
        return choreo.render(scene, ctx.distance.toFloat())
    }

    private fun animateScramble(
        ctx: PlayContext, off: List<Slot>, def: List<Slot>, routes: List<Route>, qbPath: SampledPath, yards: Int, tFlush: Float,
        td: Boolean, oob: Boolean, man: Map<String, String>, zones: Map<String, Pt>,
    ): PlayAnim {
        val side = if (chance(0.5)) -1f else 1f
        val at = qbPath.at(tFlush)
        val escape = Pt(at.x + side * 5f, at.y + 0.5f)
        val endY = if (td) (100 - ctx.ballOn) + 1.5f else yards.toFloat()
        var endX = clampX(escape.x + side * (3f + abs(yards) * 0.3f))
        if (oob) endX = 26.6f * side
        val endPt = Pt(endX, endY)
        val qb = off.first { it.key == Slots.QB }
        val run = Motion.follow(at, listOf(escape, endPt), qb.player, startSpeed = 1f)
        val qbFull = concat(qbPath, tFlush, run)
        val fixed = mutableMapOf<String, SampledPath>(Slots.QB to qbFull)
        for (r in routes) fixed[r.slot.key] = limit(r.path, tFlush + 0.8f)
        val tWhistle = (qbFull.timeNear(endPt, 0.1f) ?: qbFull.duration)
        val scene = Scene(
            off = off, def = def, defPlay = ctx.defPlay, fixed = fixed,
            ball = { t -> if (t < 0.2f) lerp(Pt(0f, -0.7f), qb.start, t / 0.2f) else qbFull.at(t) },
            tWhistle = tWhistle, endPt = endPt, isRun = false, rushers = ctx.defPlay.rushers.toSet(), man = man, zones = zones,
            carrierKey = Slots.QB, tCarry = tFlush, noTackle = td || oob, highlightKey = Slots.QB,
        )
        return choreo.render(scene, ctx.distance.toFloat())
    }

    /** Pre-snap picture without running the play, for the call screen. */
    fun preSnapPicture(ctx: PlayContext, look: DefLook): List<Triple<String, Boolean, Pt>> {
        val off = offenseSlots(ctx)
        val def = defenseSlots(ctx, look, off)
        return off.map { Triple(it.label, true, it.start) } + def.map { Triple(it.label, false, it.start) }
    }

    @Suppress("unused")
    private fun clamp01(f: Float) = min(1f, max(0f, f))
}
