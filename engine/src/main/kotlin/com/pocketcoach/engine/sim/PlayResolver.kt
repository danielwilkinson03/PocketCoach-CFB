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
)

/** Everything the resolver needs to know about the situation. */
data class PlayContext(
    val offense: GameTeam,
    val defense: GameTeam,
    val call: OffenseCall,
    val defCall: DefCall,
    /** Yards from the offense's own goal line, 1..99. */
    val ballOn: Int,
    val down: Int,
    val distance: Int,
    /** 0..1, how loud the crowd is against the offense. */
    val hostileCrowd: Double,
    val offenseFatigue: Double,
    val defenseFatigue: Double,
    val withAnimation: Boolean = true,
)

/**
 * Decides one snap player by player: call matchup, individual matchups, fatigue and crowd,
 * star power, then real chance. Produces the result and the matching dot animation.
 */
class PlayResolver(private val rng: Random) {

    private fun gauss(): Double {
        // Box-Muller
        val u1 = rng.nextDouble().coerceAtLeast(1e-9)
        val u2 = rng.nextDouble()
        return kotlin.math.sqrt(-2.0 * kotlin.math.ln(u1)) * kotlin.math.cos(2 * Math.PI * u2)
    }

    private fun chance(p: Double) = rng.nextDouble() < p
    private fun sigmoid(x: Double) = 1.0 / (1.0 + exp(-x))

    // ---------- lineup geometry ----------

    private data class Slot(val key: String, val label: String, val player: Player, val start: Pt)

    private fun offenseSlots(ctx: PlayContext): List<Slot> {
        val o = ctx.offense
        val f = ctx.call.formation
        val ol = o.ol
        val wr = o.wrs
        val te = o.tes
        val slots = mutableListOf(
            Slot("LT", "OL", ol[0], Pt(-4.4f, -0.7f)),
            Slot("LG", "OL", ol[1], Pt(-2.2f, -0.7f)),
            Slot("C", "OL", ol[2], Pt(0f, -0.7f)),
            Slot("RG", "OL", ol[3], Pt(2.2f, -0.7f)),
            Slot("RT", "OL", ol[4], Pt(4.4f, -0.7f)),
            Slot("X", "WR", wr[0], Pt(-21f, -0.6f)),
            Slot("Z", "WR", wr[1], Pt(21f, -1.2f)),
            Slot("TE", "TE", te[0], Pt(6.8f, -0.9f)),
        )
        when (f) {
            Formation.SHOTGUN -> {
                slots += Slot("QB", "QB", o.qb, Pt(0f, -5f))
                slots += Slot("RB", "RB", o.rb, Pt(-1.8f, -5f))
                slots += Slot("SL", "WR", wr[2], Pt(14f, -1.2f))
            }
            Formation.SINGLEBACK -> {
                slots += Slot("QB", "QB", o.qb, Pt(0f, -1.3f))
                slots += Slot("RB", "RB", o.rb, Pt(0f, -6.5f))
                slots += Slot("SL", "TE", te[1], Pt(-6.8f, -0.9f))
            }
            Formation.I_FORM -> {
                slots += Slot("QB", "QB", o.qb, Pt(0f, -1.3f))
                slots += Slot("RB", "RB", o.rb, Pt(0f, -7f))
                slots += Slot("SL", "FB", te[1], Pt(0f, -4.2f))
            }
            Formation.EMPTY -> {
                slots += Slot("QB", "QB", o.qb, Pt(0f, -5f))
                slots += Slot("RB", "RB", o.rb, Pt(-13f, -1.2f))
                slots += Slot("SL", "WR", wr[2], Pt(14f, -1.2f))
            }
            Formation.PISTOL -> {
                slots += Slot("QB", "QB", o.qb, Pt(0f, -4f))
                slots += Slot("RB", "RB", o.rb, Pt(0f, -7f))
                slots += Slot("SL", "WR", wr[2], Pt(14f, -1.2f))
            }
        }
        return slots
    }

    private fun defenseSlots(ctx: PlayContext, look: DefLook, off: List<Slot>): List<Slot> {
        val d = ctx.defense
        val dl = d.dl
        val lb = d.lbs
        val cb = d.cbs
        val s = d.safeties
        val x = off.first { it.key == "X" }.start
        val z = off.first { it.key == "Z" }.start
        val slotRecv = off.first { it.key == "SL" }
        val spread = slotRecv.label == "WR"
        val nickel = spread && ctx.defCall != DefCall.RUN_STUFF && ctx.defCall != DefCall.GOAL_LINE
        val cbDepth = if (look.cornersPress) 1.2f else 7f
        val lShade = if (look.leftCbInside) 1.6f else 0f
        val rShade = if (look.rightCbInside) -1.6f else 0f
        val lbDepth = 4.5f
        val slots = mutableListOf(
            Slot("DE_L", "DL", dl[0], Pt(-5.6f, 1f)),
            Slot("DT_L", "DL", dl[1], Pt(-1.6f, 1f)),
            Slot("DT_R", "DL", dl[2], Pt(1.6f, 1f)),
            Slot("DE_R", "DL", dl[3], Pt(5.6f, 1f)),
            Slot("LB_W", "LB", lb[0], Pt(-4f, if (look.linebackerWalkUp) 1.6f else lbDepth)),
            Slot("LB_M", "LB", lb[1], Pt(0f, lbDepth + 0.5f)),
            Slot("CB_L", "CB", cb[0], Pt(x.x + lShade, cbDepth)),
            Slot("CB_R", "CB", cb[1], Pt(z.x + rShade, cbDepth)),
        )
        slots += if (nickel) Slot("NB", "CB", cb[2], Pt(slotRecv.start.x - 1f, if (look.cornersPress) 1.5f else 5.5f))
        else Slot("NB", "LB", lb[2], Pt(4f, if (look.boxDefenders >= 8) 2.5f else lbDepth))
        when (look.deepSafeties) {
            2 -> {
                slots += Slot("FS", "S", s[0], Pt(-10f, 13f))
                slots += Slot("SS", "S", s[1], Pt(10f, if (look.safetyCreep) 9f else 13f))
            }
            1 -> {
                slots += Slot("FS", "S", s[0], Pt(0f, 14f))
                slots += Slot("SS", "S", s[1], Pt(7f, if (look.safetyCreep) 5f else 8f))
            }
            else -> {
                slots += Slot("FS", "S", s[0], Pt(-3f, 6f))
                slots += Slot("SS", "S", s[1], Pt(6f, 4f))
            }
        }
        return slots
    }

    // ---------- main entry ----------

    fun resolve(ctx: PlayContext, look: DefLook): PlayResult {
        // Pre-snap penalty: false starts rise with a hostile crowd on big downs.
        val bigDown = ctx.down >= 3
        val falseStart = 0.012 + ctx.hostileCrowd * (if (bigDown) 0.03 else 0.012)
        if (chance(falseStart)) {
            return PlayResult(
                PlayType.PENALTY, -5, "False start on the offense, 5 yards.", clockStops = true,
                durationSeconds = 0, anim = null, penalty = Penalty("False start", -5, onOffense = true),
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
        val c = ctx.call.concept
        val result = when {
            c == OffConcept.SCREEN -> pass(ctx, off, def, screen = true)
            c.isPass -> pass(ctx, off, def, screen = false)
            else -> run(ctx, off, def)
        }

        // Holding / interference after the play, at realistic rates.
        if (result.type != PlayType.PENALTY && chance(0.035)) {
            val holding = c.isPass.not() || chance(0.6)
            return if (holding && result.yards > 0) {
                result.copy(
                    type = PlayType.PENALTY, yards = -10, text = "Holding on the offense wipes it out. 10-yard penalty.",
                    clockStops = true, penalty = Penalty("Holding", -10, onOffense = true),
                )
            } else if (c.isPass && result.type == PlayType.INCOMPLETE) {
                val y = (8 + rng.nextInt(15)).coerceAtMost(99 - ctx.ballOn)
                result.copy(
                    type = PlayType.PENALTY, yards = y, text = "Pass interference on the defense! $y yards and a first down.",
                    clockStops = true, penalty = Penalty("Pass interference", y, onOffense = false, automaticFirst = true),
                )
            } else result
        }
        return result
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
        if (GamePlanPoint.SIT_ON_SHOTGUN_PASSES in dp && ctx.call.formation == Formation.SHOTGUN && c.isPass) e -= 0.3
        if (GamePlanPoint.BRACKET_DEEP_SHOTS in dp && (c == OffConcept.DEEP_SHOT || c == OffConcept.PLAY_ACTION)) e -= 0.4
        if (GamePlanPoint.SNIFF_OUT_SCREENS in dp && c == OffConcept.SCREEN) e -= 0.6
        if (DefTendency.SOFT_VS_RUN in ctx.defense.defTendencies && !c.isPass) e += 0.4
        e += 0.15 * (ctx.offense.chemistry - ctx.defense.chemistry)
        return e
    }

    private fun clampYards(ctx: PlayContext, y: Int): Int = y.coerceIn(-ctx.ballOn + 1 - 1, 100 - ctx.ballOn)

    // ---------- runs ----------

    private fun run(ctx: PlayContext, off: List<Slot>, def: List<Slot>): PlayResult {
        val c = ctx.call.concept
        val qb = off.first { it.key == "QB" }
        val rbSlot = off.first { it.key == "RB" }
        val edge = Matchups.edge(c, ctx.defCall) + planEdge(ctx)

        // Option: QB reads the end. Keep if the defense crashes inside.
        val qbKeeps = c == OffConcept.QB_OPTION && chance(
            0.35 + (if (ctx.defCall == DefCall.RUN_STUFF || ctx.defCall == DefCall.BLITZ) 0.25 else 0.0) +
                (qb.player.ratings.decisions - 60) / 200.0
        )
        val carrier = if (qbKeeps) qb else rbSlot
        val cr = carrier.player.ratings
        val cm = fatigueMult(carrier.player, ctx.offenseFatigue)

        val side = when (ctx.call.aim) {
            Aim.LEFT -> -1f
            Aim.RIGHT -> 1f
            Aim.MIDDLE -> if (c == OffConcept.INSIDE_RUN) 0f else (if (chance(0.5)) -1f else 1f)
            null -> if (chance(0.5)) -1f else 1f
        }
        val holeX = when (c) {
            OffConcept.INSIDE_RUN -> side * 2.2f
            OffConcept.OUTSIDE_RUN -> side * 9f
            else -> side * 6f
        }

        // Blocking up front vs box defenders near the hole.
        val blockers = off.filter { it.label == "OL" || it.label == "TE" || it.label == "FB" }
        val block = blockers.map { (if (it.label == "OL") it.player.ratings.runBlock else it.player.ratings.blocking) * fatigueMult(it.player, ctx.offenseFatigue) }.average()
        val front = def.filter { it.label == "DL" || it.label == "LB" }
            .map { (it.player.ratings.runStop * 0.6 + it.player.ratings.blockShedding * 0.4) * fatigueMult(it.player, ctx.defenseFatigue) }.average()
        val trench = (block - front) / 8.0

        // Aiming outside at a corner who shades inside helps outside runs too.
        val shadeBonus = if (c != OffConcept.INSIDE_RUN && ((side < 0 && DefTendency.LEFT_CB_SHADES_INSIDE in ctx.defense.defTendencies) ||
                (side > 0 && DefTendency.RIGHT_CB_SHADES_INSIDE in ctx.defense.defTendencies))) 0.4 else 0.0

        val skill = ((cr.vision + cr.elusiveness + cr.speed + cr.strength) / 4.0 * cm - 70) / 12.0
        val tackleD = def.filter { it.label != "DL" }.map { it.player.ratings.tackling }.average()
        val mean = 3.6 + 1.15 * (edge + shadeBonus) + 0.9 * trench + 0.6 * skill - (tackleD - 70) / 25.0
        var yards = (mean + gauss() * 2.8).roundToInt()
        // Tackle for loss when the front wins.
        if (chance(0.06 - 0.02 * trench - 0.02 * edge)) yards = -rng.nextInt(1, 4)
        // Breakaway: speed and elusiveness vs the last line of defense.
        val safetySpeed = def.filter { it.label == "S" }.map { it.player.ratings.speed }.average()
        val breakP = (0.035 + 0.02 * (edge + shadeBonus) + (cr.speed - safetySpeed) / 350.0 + (cr.elusiveness - tackleD) / 450.0 + 0.01 * skill)
            .coerceIn(0.005, 0.18)
        val broke = yards > 3 && chance(breakP)
        if (broke) yards += 8 + (rng.nextDouble() * rng.nextDouble() * 70).toInt()
        // Option keepers are slippery but take hits.
        if (qbKeeps) yards += ((qb.player.ratings.speed - 70) / 10.0).roundToInt()
        yards = clampYards(ctx, yards)

        val fumble = chance(0.011 * (110 - cr.carrying) / 45.0 * (if (ctx.defCall == DefCall.RUN_STUFF) 1.2 else 1.0))
        val outOfBounds = c == OffConcept.OUTSIDE_RUN && yards > 4 && chance(0.25)
        val tackler = def.minByOrNull { abs(it.start.x - holeX) + abs(it.start.y - max(yards, 0)) / 2 } ?: def.first()
        val bigHit = chance(0.12) || (yards <= 0 && chance(0.3))

        val name = carrier.player.shortName
        val td = ctx.ballOn + yards >= 100
        val text = when {
            fumble -> "$name fumbles! The defense recovers."
            td -> "$name runs it in from ${100 - ctx.ballOn} out. TOUCHDOWN!"
            yards < 0 -> "$name stopped for a loss of ${-yards}."
            yards == 0 -> "$name stuffed at the line, no gain."
            else -> "$name runs ${if (holeX < -1) "left" else if (holeX > 1) "right" else "up the middle"} for $yards yard${if (yards == 1) "" else "s"}${if (outOfBounds) ", out of bounds" else ""}."
        }

        val anim = if (ctx.withAnimation) animateRun(ctx, off, def, carrier, holeX, yards, tackler, qbKeeps) else null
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
        )
    }

    private fun animateRun(
        ctx: PlayContext, off: List<Slot>, def: List<Slot>, carrier: Slot, holeX: Float, yards: Int, tackler: Slot, qbKeeps: Boolean,
    ): PlayAnim {
        val qb = off.first { it.key == "QB" }
        val handoff = 0.7f
        val endPt = Pt(holeX * 1.6f + (if (yards > 15) holeX.sign * 4f else 0f), yards.toFloat())
        val holePt = Pt(holeX, 0.5f)
        val carrierSpeed = 6.5f + carrier.player.ratings.speed / 30f
        val carrierPath = if (qbKeeps) Path(listOf(carrier.start, Pt(holeX * 0.6f, carrier.start.y), holePt, endPt), carrierSpeed)
        else Path(listOf(carrier.start, Pt(holeX * 0.3f, qb.start.y - 0.5f), holePt, endPt), carrierSpeed)
        val tEnd = handoff + carrierPathTime(carrier.start, holePt, endPt, carrierSpeed)
        val duration = (tEnd + 0.5f).coerceIn(2.5f, 11f)
        val carrierFn: (Float) -> Pt = { t -> carrierPath.at(t) }

        val actors = mutableListOf<Triple<String, Boolean, (Float) -> Pt>>()
        for (s in off) {
            val fn: (Float) -> Pt = when {
                s === carrier -> carrierFn
                s.key == "QB" -> { t -> lerp(s.start, s.start + Pt(-holeX.sign * 1.5f, -1.5f), (t / 1.5f).coerceAtMost(1f)) }
                s.label == "OL" || s.label == "TE" || s.label == "FB" -> { t ->
                    val drive = Pt(holeX.sign * 0.8f, 1.6f)
                    lerp(s.start, s.start + drive, (t / 1.2f).coerceAtMost(1f))
                }
                s.key == "RB" -> { t -> lerp(s.start, s.start + Pt(holeX.sign * -4f, 2f), (t / 2f).coerceAtMost(1f)) }
                else -> { t -> lerp(s.start, s.start + Pt(0f, 5f), (t / 2.5f).coerceAtMost(1f)) } // receivers block downfield
            }
            actors += Triple(s.label, true, fn)
        }
        for (s in def) {
            val fn: (Float) -> Pt = if (s === tackler) {
                { t -> if (t < tEnd) lerp(s.start, endPt + Pt(0.6f, 0.8f), (t / tEnd)) else endPt + Pt(0.6f, 0.8f) }
            } else {
                val pursue = 0.55f + rng.nextFloat() * 0.35f
                val target = lerp(s.start, endPt + Pt(rng.nextFloat() * 4f - 2f, 1.5f), pursue);
                { t -> lerp(s.start, target, (t / tEnd).coerceAtMost(1f)) }
            }
            actors += Triple(s.label, false, fn)
        }
        val ball: (Float) -> Pt = { t -> if (t < handoff && !qbKeeps) lerp(Pt(0f, -0.7f), qb.start, (t / 0.2f).coerceAtMost(1f)) else carrierFn(t) }
        return PlayAnim.sample(duration, actors, ball, off.indexOf(carrier), ctx.distance.toFloat())
    }

    private fun carrierPathTime(a: Pt, b: Pt, c: Pt, speed: Float) = (a.dist(b) + b.dist(c)) / speed

    // ---------- passes ----------

    private data class Route(val slot: Slot, val path: Path, val depthClass: Int)

    private fun routesFor(ctx: PlayContext, off: List<Slot>, screen: Boolean): List<Route> {
        val c = ctx.call.concept
        val res = mutableListOf<Route>()
        for (s in off) {
            if (s.label == "OL" || s.key == "QB") continue
            val sp = 5.5f + s.player.ratings.speed / 25f
            val inward = -s.start.x.sign
            val outward = s.start.x.sign
            val st = s.start
            val pts: List<Pt>? = when {
                screen && s.key == "RB" -> listOf(st, st + Pt(-3f, -1f), st + Pt(-6f, -1.5f))
                screen -> listOf(st, st + Pt(0f, 6f)) // receivers release and block
                s.label == "FB" || (s.key == "RB" && c != OffConcept.QUICK_PASS && c != OffConcept.MEDIUM_PASS) ->
                    if (c == OffConcept.PLAY_ACTION || c == OffConcept.DEEP_SHOT) null // stays in to block
                    else listOf(st, st + Pt(outward * 6f + 3f, 2f))
                s.key == "RB" -> listOf(st, st + Pt(if (st.x <= 0) -6f else 6f, 3f))
                else -> when (c) {
                    OffConcept.QUICK_PASS -> when ((s.key.hashCode() + ctx.ballOn) % 3) {
                        0 -> listOf(st, st + Pt(0f, 5f), st + Pt(inward * 0.5f, 4f)) // hitch
                        1 -> listOf(st, st + Pt(0f, 2f), st + Pt(inward * 5f, 6f)) // slant
                        else -> listOf(st, st + Pt(0f, 4f), st + Pt(outward * 4f, 5f)) // quick out
                    }
                    OffConcept.MEDIUM_PASS -> if (s.label == "TE") listOf(st, st + Pt(0f, 8f), st + Pt(inward * 6f, 10f))
                    else listOf(st, st + Pt(0f, 12f), st + Pt(inward * 9f, 13f)) // dig
                    OffConcept.DEEP_SHOT, OffConcept.PLAY_ACTION -> if (s.label == "TE") listOf(st, st + Pt(0f, 10f), st + Pt(outward * 6f, 14f))
                    else if (s.key == "X" || s.key == "Z") listOf(st, st + Pt(outward * 0.5f, 40f)) // go
                    else listOf(st, st + Pt(0f, 12f), st + Pt(inward * 8f, 30f)) // post
                    else -> listOf(st, st + Pt(0f, 6f))
                }
            }
            if (pts != null) {
                val depthClass = when {
                    screen -> 0
                    c == OffConcept.QUICK_PASS || s.key == "RB" -> 1
                    c == OffConcept.MEDIUM_PASS || s.label == "TE" -> 2
                    else -> 3
                }
                res += Route(s, Path(pts, sp), depthClass)
            }
        }
        return res
    }

    private fun coverFor(recv: Slot, def: List<Slot>): Slot {
        fun d(k: String) = def.firstOrNull { it.key == k }
        return when (recv.key) {
            "X" -> d("CB_L")
            "Z" -> d("CB_R")
            "SL" -> d("NB")
            "TE" -> d("SS")
            "RB" -> d("LB_M")
            else -> null
        } ?: def.minBy { it.start.dist(recv.start) }
    }

    private fun pass(ctx: PlayContext, off: List<Slot>, def: List<Slot>, screen: Boolean): PlayResult {
        val c = ctx.call.concept
        val dc = ctx.defCall
        val qbSlot = off.first { it.key == "QB" }
        val qb = qbSlot.player
        val qr = qb.ratings
        val qm = fatigueMult(qb, ctx.offenseFatigue)
        val edge = Matchups.edge(c, dc) + planEdge(ctx)
        val routes = routesFor(ctx, off, screen)

        // Protection vs rush.
        val rushers = dc.rushers
        val protect = off.filter { it.label == "OL" }.map { it.player.ratings.passBlock * fatigueMult(it.player, ctx.offenseFatigue) }.average() +
            (if (c == OffConcept.PLAY_ACTION || c == OffConcept.DEEP_SHOT) 3.0 else 0.0)
        val rushCandidates = def.filter { it.label == "DL" } + def.filter { it.label == "LB" }.sortedByDescending { it.player.ratings.passRush }
        val rushGroup = rushCandidates.take(rushers)
        val rush = rushGroup.map { it.player.ratings.passRush * fatigueMult(it.player, ctx.defenseFatigue) }.average()
        val timeToPressure = (2.7 + (protect - rush) / 12.0 - (rushers - 4) * 0.45 + gauss() * 0.55).coerceAtLeast(0.9)
        val needed = when (c) {
            OffConcept.QUICK_PASS -> 1.6
            OffConcept.MEDIUM_PASS -> 2.5
            OffConcept.DEEP_SHOT -> 3.1
            OffConcept.PLAY_ACTION -> 3.0
            OffConcept.SCREEN -> 1.3
            else -> 2.5
        }
        val throwTime = needed.toFloat()

        // Pick a target: openness = receiver vs defender + call matchup + tendencies + aim.
        data class Option(val route: Route, val cover: Slot, val open: Double)
        val options = routes.filter { !screen || it.slot.key == "RB" }.map { r ->
            val recv = r.slot.player
            val rr = recv.ratings
            val rm = fatigueMult(recv, ctx.offenseFatigue)
            val cover = coverFor(r.slot, def)
            val cvr = cover.player.ratings
            val cm = fatigueMult(cover.player, ctx.defenseFatigue)
            val recvSkill = (rr.routeRunning * 0.4 + rr.speed * 0.35 + rr.release * 0.25) * rm
            val defSkill = (if (dc.isMan) cvr.manCoverage * 0.6 + cvr.speed * 0.4 else cvr.zoneCoverage * 0.6 + cvr.awareness * 0.2 + cvr.speed * 0.2) * cm
            var open = (recvSkill - defSkill) / 8.0 + edge
            // Star power: an elite target wins even into good coverage.
            if (recv.overall >= 85 && cover.player.overall <= 72) open += 1.0
            // Corner shading inside: outside-breaking and vertical routes beat him.
            val leftShade = DefTendency.LEFT_CB_SHADES_INSIDE in ctx.defense.defTendencies && r.slot.key == "X"
            val rightShade = DefTendency.RIGHT_CB_SHADES_INSIDE in ctx.defense.defTendencies && r.slot.key == "Z"
            if ((leftShade || rightShade) && r.depthClass >= 1) open += 1.1 +
                if (GamePlanPoint.ATTACK_SHADING_CORNER in ctx.offense.gamePlan) 0.4 else 0.0
            if (DefTendency.SAFETY_BITES_RUN in ctx.defense.defTendencies && c == OffConcept.PLAY_ACTION && r.depthClass == 3) open += 1.2
            // Aim: the QB looks to that side first.
            val aim = ctx.call.aim
            if (aim != null && aim != Aim.MIDDLE && aim.sign.toFloat() == r.slot.start.x.sign) open += 0.6
            if (aim == Aim.MIDDLE && abs(r.slot.start.x) < 8f) open += 0.4
            Option(r, cover, open)
        }.ifEmpty {
            val r = routes.first()
            listOf(Option(r, coverFor(r.slot, def), 0.0))
        }
        val noise = (100 - qr.decisions) / 25.0
        val pick = options.maxBy { it.open + gauss() * noise * 0.5 + (if (c == OffConcept.DEEP_SHOT || c == OffConcept.PLAY_ACTION) it.route.depthClass * 0.3 else 0.0) }

        // Pressure first.
        val pressured = !screen && timeToPressure < needed
        val rusher = rushGroup.maxBy { it.player.ratings.passRush + rng.nextInt(20) }
        if (pressured) {
            val sackP = (0.55 - qr.decisions / 300.0 - (qr.speed - 60) / 300.0).coerceIn(0.15, 0.6)
            when {
                chance(sackP) -> {
                    val loss = -(4 + rng.nextInt(6))
                    val y = clampYards(ctx, loss)
                    val strip = chance(0.08)
                    val text = if (strip) "${rusher.player.shortName} strip-sacks ${qb.shortName}! Defense recovers."
                    else "${qb.shortName} sacked by ${rusher.player.shortName} for a loss of ${-y}."
                    return PlayResult(
                        if (strip) PlayType.FUMBLE_LOST else PlayType.SACK, y, text, clockStops = strip,
                        durationSeconds = 5, anim = if (ctx.withAnimation) animateSack(ctx, off, def, routes, rusher, timeToPressure.toFloat(), y) else null,
                        bigHit = true, turnoverReturn = if (strip) 0 else 0, ballCarrierId = qb.id, passerId = qb.id,
                    )
                }
                qr.speed >= 70 && chance(0.5) -> {
                    var y = (2 + gauss() * 4 + (qr.speed - 70) / 5.0).roundToInt().coerceAtLeast(-2)
                    if (chance(0.06)) y += 15 + rng.nextInt(25)
                    y = clampYards(ctx, y)
                    val td = ctx.ballOn + y >= 100
                    val text = if (td) "${qb.shortName} escapes and scrambles in for a TOUCHDOWN!" else "${qb.shortName} flushed out, scrambles for $y."
                    return PlayResult(
                        PlayType.SCRAMBLE, y, text, clockStops = chance(0.4) || td, durationSeconds = 6,
                        anim = if (ctx.withAnimation) animateScramble(ctx, off, def, routes, y, timeToPressure.toFloat()) else null,
                        ballCarrierId = qb.id, passerId = qb.id,
                    )
                }
                chance(0.5) -> {
                    return PlayResult(
                        PlayType.INCOMPLETE, 0, "Pressure! ${qb.shortName} throws it away.", clockStops = true, durationSeconds = 5,
                        anim = if (ctx.withAnimation) animatePass(ctx, off, def, routes, pick.route, pick.cover, timeToPressure.toFloat(), Pt(pick.route.slot.start.x.sign * 26f, 4f), null, 0, false) else null,
                        passerId = qb.id,
                    )
                }
            }
        }

        // The throw.
        val tThrow = if (pressured) timeToPressure.toFloat() else throwTime
        val air = 0.35f + pick.route.path.at(tThrow).dist(qbSlot.start) / 22f
        val catchPt = pick.route.path.at(tThrow + air)
        val depth = catchPt.y.roundToInt()
        val recv = pick.route.slot.player
        val acc = (if (depth >= 15) qr.deepAccuracy else qr.shortAccuracy) * qm - (if (pressured) 12 else 0)
        val baseP = when {
            screen -> 0.78
            depth < 6 -> 0.66
            depth < 15 -> 0.52
            depth < 25 -> 0.38
            else -> 0.30
        }
        val pComplete = (baseP - 0.07 + pick.open * 0.05 + (acc - 70) * 0.006 + (recv.ratings.catching - 70) * 0.004 - ctx.hostileCrowd * 0.02)
            .coerceIn(0.05, 0.95)
        val cover = pick.cover
        val pInt = ((0.022 + (if (depth >= 15) 0.02 else 0.0)) * (1.0 - pick.open * 0.22).coerceAtLeast(0.2) *
            (115 - qr.decisions) / 55.0 * (0.7 + cover.player.ratings.ballSkills / 160.0) * (if (pressured) 1.6 else 1.0))
            .coerceIn(0.004, 0.12)

        val roll = rng.nextDouble()
        if (roll < pInt) {
            val ret = (rng.nextDouble() * rng.nextDouble() * 40).toInt()
            val pick6 = (ctx.ballOn + depth) - ret <= 0
            val text = if (pick6) "INTERCEPTED by ${cover.player.shortName}... and he takes it back for a TOUCHDOWN!"
            else "INTERCEPTED! ${cover.player.shortName} jumps the route."
            return PlayResult(
                PlayType.INTERCEPTION, depth.coerceAtMost(100 - ctx.ballOn), text, clockStops = true, durationSeconds = 6,
                anim = if (ctx.withAnimation) animatePass(ctx, off, def, routes, pick.route, cover, tThrow, catchPt, cover, -ret, true) else null,
                turnoverReturn = ret, passerId = qb.id,
            )
        }
        if (roll < pInt + pComplete) {
            // Yards after catch.
            val rr = recv.ratings
            var yac = when {
                screen -> 4.0 + gauss() * 5 + (if (dc == DefCall.BLITZ) 9.0 else 0.0) + (if (dc == DefCall.RUN_STUFF) -2.0 else 0.0)
                depth < 6 -> 2.5 + gauss() * 3
                depth < 15 -> 3.0 + gauss() * 3.5
                else -> 4.0 + gauss() * 8
            } + (rr.elusiveness + rr.speed - cover.player.ratings.tackling - cover.player.ratings.speed) / 25.0
            if (chance(0.04 + pick.open * 0.02 + (rr.speed - 80) / 400.0)) yac += 10 + rng.nextDouble() * rng.nextDouble() * 60
            if (!dc.isMan && depth >= 15) yac -= 2
            var total = (depth + yac.coerceAtLeast(0.0)).roundToInt()
            total = clampYards(ctx, total)
            val fumble = chance(0.006)
            val oob = !fumble && chance(if (abs(catchPt.x) > 15) 0.35 else 0.08)
            val td = ctx.ballOn + total >= 100
            val text = when {
                fumble -> "${recv.shortName} catches it but fumbles! Defense recovers."
                td -> "${qb.shortName} finds ${recv.shortName}... TOUCHDOWN! ${100 - ctx.ballOn} yards."
                else -> "${qb.shortName} to ${recv.shortName}, $total yard${if (total == 1) "" else "s"}${if (oob) ", out of bounds" else ""}."
            }
            return PlayResult(
                if (fumble) PlayType.FUMBLE_LOST else PlayType.PASS_COMPLETE, total, text, clockStops = oob || td || fumble,
                durationSeconds = (6 + total / 8).coerceAtMost(12),
                anim = if (ctx.withAnimation) animatePass(ctx, off, def, routes, pick.route, cover, tThrow, catchPt, null, total, false) else null,
                bigHit = chance(0.15), ballCarrierId = recv.id, passerId = qb.id,
            )
        }
        val why = when {
            pick.open < -0.5 -> "broken up by ${cover.player.shortName}"
            chance(0.3) -> "dropped by ${recv.shortName}"
            else -> "off target"
        }
        return PlayResult(
            PlayType.INCOMPLETE, 0, "${qb.shortName} looking for ${recv.shortName}, incomplete, $why.", clockStops = true, durationSeconds = 5,
            anim = if (ctx.withAnimation) animatePass(ctx, off, def, routes, pick.route, cover, tThrow, catchPt, null, null, false) else null,
            passerId = qb.id,
        )
    }

    // ---------- pass animations ----------

    private fun dropback(qb: Slot, c: OffConcept): Pt = qb.start + Pt(0f, when (c) {
        OffConcept.QUICK_PASS, OffConcept.SCREEN -> -1f
        OffConcept.MEDIUM_PASS -> -2.5f
        else -> -3.5f
    }.let { if (qb.start.y > -2f) it - 3f else it })

    private fun defenseDuringPass(
        ctx: PlayContext, s: Slot, def: List<Slot>, routes: List<Route>, rushers: Set<String>, qbSpot: Pt, tEvent: Float, after: (Float) -> Pt?,
    ): (Float) -> Pt {
        val manRoute = routes.firstOrNull { coverFor(it.slot, def) === s }
        val zone: Pt = when (ctx.defCall) {
            DefCall.TWO_DEEP, DefCall.PREVENT -> when (s.key) {
                "CB_L" -> Pt(-17f, 5f); "CB_R" -> Pt(17f, 5f)
                "FS" -> Pt(-12f, 18f); "SS" -> Pt(12f, 18f)
                "LB_W" -> Pt(-8f, 7f); "LB_M" -> Pt(0f, 10f); else -> Pt(8f, 7f)
            }
            else -> when (s.key) {
                "CB_L" -> Pt(-18f, 15f); "CB_R" -> Pt(18f, 15f)
                "FS" -> Pt(0f, 17f); "SS" -> Pt(12f, 6f)
                "LB_W" -> Pt(-8f, 6f); "LB_M" -> Pt(0f, 8f); else -> Pt(8f, 6f)
            }
        }
        val engageY = 0.2f
        return { t ->
            after(t) ?: when {
                s.key in rushers -> lerp(s.start, Pt(qbSpot.x + s.start.x * 0.3f, max(qbSpot.y + 1f, -2.5f)), (t / 2.6f).coerceAtMost(1f)).let {
                    if (s.label == "DL") Pt(it.x, max(it.y, engageY - 1.5f)) else it
                }
                ctx.defCall.isMan && manRoute != null -> manRoute.path.at(t) + Pt(0f, 1.2f)
                else -> lerp(s.start, zone, (t / 1.8f).coerceAtMost(1f))
            }
        }
    }

    private fun rushKeys(ctx: PlayContext, def: List<Slot>): Set<String> {
        val dl = def.filter { it.label == "DL" }.map { it.key }
        val extra = def.filter { it.label == "LB" || it.key == "NB" }.map { it.key }
        return (dl + extra).take(ctx.defCall.rushers).toSet()
    }

    private fun offenseDuringPass(ctx: PlayContext, s: Slot, routes: List<Route>, qbPath: (Float) -> Pt): (Float) -> Pt {
        val r = routes.firstOrNull { it.slot === s }
        return when {
            s.key == "QB" -> qbPath
            r != null -> { t -> r.path.at(t) }
            s.label == "OL" -> { t -> lerp(s.start, s.start + Pt(s.start.x * 0.1f, -1.5f), (t / 1f).coerceAtMost(1f)) }
            else -> { t -> lerp(s.start, s.start + Pt(0f, -1.2f), (t / 1f).coerceAtMost(1f)) } // pass protection
        }
    }

    private fun animatePass(
        ctx: PlayContext, off: List<Slot>, def: List<Slot>, routes: List<Route>, target: Route, cover: Slot,
        tThrow: Float, catchPt: Pt, interceptor: Slot?, totalYards: Int?, intercepted: Boolean,
    ): PlayAnim {
        val qb = off.first { it.key == "QB" }
        val drop = dropback(qb, ctx.call.concept)
        val qbPath: (Float) -> Pt = { t -> lerp(qb.start, drop, (t / 1.2f).coerceAtMost(1f)) }
        val air = 0.35f + catchPt.dist(drop) / 22f
        val tCatch = tThrow + air
        val complete = totalYards != null && !intercepted
        val endPt: Pt = when {
            intercepted -> Pt(catchPt.x * 0.6f, catchPt.y + (totalYards ?: 0))
            complete -> Pt(catchPt.x + (if (abs(catchPt.x) < 20) catchPt.x.sign * 2f else 0f), totalYards!!.toFloat())
            else -> catchPt
        }
        val runTime = if (complete || intercepted) (endPt.dist(catchPt) / 8f).coerceAtLeast(0.5f) else 0.8f
        val tEnd = tCatch + runTime
        val duration = (tEnd + 0.4f).coerceIn(2.5f, 12f)
        val rushers = rushKeys(ctx, def)
        val carrierAfter: (Float) -> Pt = { t -> lerp(catchPt, endPt, ((t - tCatch) / runTime).coerceIn(0f, 1f)) }

        val actors = mutableListOf<Triple<String, Boolean, (Float) -> Pt>>()
        for (s in off) {
            val base = offenseDuringPass(ctx, s, routes, qbPath)
            val fn: (Float) -> Pt = if (s === target.slot) {
                { t -> if (t < tCatch) target.path.at(t).let { p -> lerp(p, catchPt, ((t - tThrow) / air).coerceIn(0f, 1f)) } else if (complete) carrierAfter(t) else catchPt }
            } else if ((complete || intercepted) && s.label != "OL" && s.key != "QB") {
                val frozen = base(tCatch);
                { t -> if (t < tCatch) base(t) else lerp(frozen, endPt + Pt((s.start.x - catchPt.x) * 0.1f, -2f), ((t - tCatch) / runTime * 0.6f).coerceIn(0f, 1f)) }
            } else base
            actors += Triple(s.label, true, fn)
        }
        for (s in def) {
            val coverPos = defenseDuringPass(ctx, s, def, routes, rushers, drop, tCatch) { null }
            val fn: (Float) -> Pt = when {
                interceptor != null && s === interceptor -> { t ->
                    when {
                        t < tCatch -> lerp(coverPos(t), catchPt, ((t - tThrow) / air).coerceIn(0f, 1f))
                        else -> carrierAfter(t)
                    }
                }
                s === cover -> { t ->
                    if (t < tThrow) coverPos(t)
                    else if (t < tCatch) lerp(coverPos(tThrow), catchPt + Pt(0.8f, 0.8f), ((t - tThrow) / air).coerceIn(0f, 1f))
                    else if (complete) lerp(catchPt + Pt(0.8f, 0.8f), endPt + Pt(0.5f, 0.7f), ((t - tCatch) / runTime).coerceIn(0f, 1f))
                    else catchPt + Pt(0.8f, 0.8f)
                }
                else -> {
                    val pursue = 0.4f + rng.nextFloat() * 0.45f;
                    { t ->
                        if (t < tThrow) coverPos(t) else {
                            val from = coverPos(tThrow)
                            lerp(from, lerp(from, endPt, pursue), ((t - tThrow) / (tEnd - tThrow)).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            actors += Triple(s.label, false, fn)
        }
        val ball: (Float) -> Pt = { t ->
            when {
                t < 0.15f -> lerp(Pt(0f, -0.7f), qb.start, t / 0.15f)
                t < tThrow -> qbPath(t)
                t < tCatch -> lerp(drop, catchPt, (t - tThrow) / air)
                complete || intercepted -> carrierAfter(t)
                else -> lerp(catchPt, catchPt + Pt(0f, 2f), ((t - tCatch) / 0.5f).coerceAtMost(1f))
            }
        }
        return PlayAnim.sample(duration, actors, ball, off.indexOf(target.slot), ctx.distance.toFloat())
    }

    private fun animateSack(ctx: PlayContext, off: List<Slot>, def: List<Slot>, routes: List<Route>, rusher: Slot, tSack: Float, yards: Int): PlayAnim {
        val qb = off.first { it.key == "QB" }
        val drop = dropback(qb, ctx.call.concept)
        val sackPt = Pt(drop.x + rng.nextFloat() * 2f - 1f, yards.toFloat())
        val qbPath: (Float) -> Pt = { t -> if (t < 1.2f) lerp(qb.start, drop, t / 1.2f) else lerp(drop, sackPt, ((t - 1.2f) / (tSack - 1.2f).coerceAtLeast(0.3f)).coerceIn(0f, 1f)) }
        val duration = (tSack + 0.8f).coerceAtLeast(2.5f)
        val rushers = rushKeys(ctx, def)
        val actors = mutableListOf<Triple<String, Boolean, (Float) -> Pt>>()
        for (s in off) actors += Triple(s.label, true, offenseDuringPass(ctx, s, routes, qbPath))
        for (s in def) {
            val fn: (Float) -> Pt = if (s === rusher) {
                { t -> lerp(s.start, sackPt + Pt(0.5f, 0.5f), (t / tSack).coerceAtMost(1f)) }
            } else defenseDuringPass(ctx, s, def, routes, rushers, drop, tSack) { null }
            actors += Triple(s.label, false, fn)
        }
        val ball: (Float) -> Pt = { t -> if (t < 0.15f) lerp(Pt(0f, -0.7f), qb.start, t / 0.15f) else qbPath(t) }
        return PlayAnim.sample(duration, actors, ball, off.indexOfFirst { it.key == "QB" }, ctx.distance.toFloat())
    }

    private fun animateScramble(ctx: PlayContext, off: List<Slot>, def: List<Slot>, routes: List<Route>, yards: Int, tFlush: Float): PlayAnim {
        val qb = off.first { it.key == "QB" }
        val drop = dropback(qb, ctx.call.concept)
        val side = if (chance(0.5)) -1f else 1f
        val escape = drop + Pt(side * 5f, 0.5f)
        val endPt = Pt(escape.x + side * 4f, yards.toFloat())
        val run = escape.dist(endPt) / 7.5f
        val tEnd = tFlush + 0.6f + run
        val qbPath: (Float) -> Pt = { t ->
            when {
                t < 1.2f -> lerp(qb.start, drop, t / 1.2f)
                t < tFlush + 0.6f -> lerp(drop, escape, ((t - 1.2f) / (tFlush + 0.6f - 1.2f).coerceAtLeast(0.3f)).coerceIn(0f, 1f))
                else -> lerp(escape, endPt, ((t - tFlush - 0.6f) / run).coerceIn(0f, 1f))
            }
        }
        val rushers = rushKeys(ctx, def)
        val actors = mutableListOf<Triple<String, Boolean, (Float) -> Pt>>()
        for (s in off) actors += Triple(s.label, true, offenseDuringPass(ctx, s, routes, qbPath))
        for (s in def) {
            val base = defenseDuringPass(ctx, s, def, routes, rushers, drop, tFlush) { null }
            val pursue = 0.5f + rng.nextFloat() * 0.4f
            val fn: (Float) -> Pt = { t -> if (t < tFlush) base(t) else lerp(base(tFlush), lerp(base(tFlush), endPt, pursue), ((t - tFlush) / (tEnd - tFlush)).coerceIn(0f, 1f)) }
            actors += Triple(s.label, false, fn)
        }
        val ball: (Float) -> Pt = { t -> if (t < 0.15f) lerp(Pt(0f, -0.7f), qb.start, t / 0.15f) else qbPath(t) }
        return PlayAnim.sample((tEnd + 0.4f).coerceIn(2.5f, 12f), actors, ball, off.indexOfFirst { it.key == "QB" }, ctx.distance.toFloat())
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
