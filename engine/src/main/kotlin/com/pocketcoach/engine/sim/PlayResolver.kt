package com.pocketcoach.engine.sim

import com.pocketcoach.engine.model.Player
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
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
    /** For [PlayType.FUMBLE_LOST]: what the play was before the ball came out (a run, a catch, a sack), for the box score. */
    val fumbledPlay: PlayType? = null,
    /** For turnovers: the defense ends up with a touchback (caught or recovered in its own end zone and not brought out). */
    val touchback: Boolean = false,
    /** Who was on the field and who did what, for the film grades (see [FilmGrader]). Null for pre-snap flags. */
    val film: SnapFilm? = null,
)

/** How a pass that wasn't caught went wrong, for the film grades. */
enum class PassMiss { DROPPED, OFF_TARGET, BROKEN_UP, THROWN_AWAY }

/**
 * What the coaches see on film for one snap: everyone on the field by job, plus the matchups that decided it.
 * Filled in by [PlayResolver] without rolling any dice, so grading never changes what happens in a game.
 */
data class SnapFilm(
    /** Offense on the field: player id to job ("QB", "RB", "WR", "TE", "OL", "FB"). */
    val offense: List<Pair<Int, String>>,
    /** Defense on the field: player id to job ("DL", "LB", "CB", "S"). */
    val defense: List<Pair<Int, String>>,
    /** Pass plays: the receiver the ball went to and the man covering him. */
    val targetId: Int? = null,
    val coverId: Int? = null,
    /** Pass plays: who rushed, whether the rush got there before the throw, and the rusher who got there first. */
    val rushers: List<Int> = emptyList(),
    val pressured: Boolean = false,
    val rusherId: Int? = null,
    val miss: PassMiss? = null,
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
    val withAnimation: Boolean = true,
    /** How many times this offense has already run this play's trick in this game (defenses catch on). */
    val trickSeen: Int = 0,
    /** Weather and setting (see [GameConditions]). */
    val conditions: GameConditions = GameConditions(),
    /** The offense is on the road. */
    val offenseIsAway: Boolean = false,
    /** The offense snaps on a silent count: fewer false starts, but the line gets off the ball late. */
    val silentCount: Boolean = false,
    /** The quarterback uses a hard count on this snap (see [HardCount]): the defense may jump, the rush waits on the ball. */
    val hardCount: Boolean = false,
    /** Extra chance of a defensive offside from the hard count. */
    val hardCountJump: Double = 0.0,
    /** Extra chance the offense's own line flinches at the hard count. */
    val hardCountFlinch: Double = 0.0,
    /** Trailing (or tied) in the last two minutes of a half: ball carriers fight to get out of bounds. */
    val hurryUp: Boolean = false,
    /** The offense wants the clock running: ball carriers cut back inside instead of stepping out (a yard shorter). */
    val stayInBounds: Boolean = false,
    /**
     * Positive when the defense has seen this exact call over and over (defenders jump it);
     * negative when the offense keeps seeing the same coverage. Taken off the offense's edge.
     */
    val familiarity: Double = 0.0,
    /** The defense's personnel. Null = sub in whatever matches the offense (see [DefPackage.match]). */
    val defPackage: DefPackage? = null,
    /** Added to the offense's edge by what happened at the line (a missed audible or a busted defensive check). */
    val preSnapEdge: Double = 0.0,
    /** Passes each player has caught so far this game: a defense that keeps getting beaten by one man keys on him. */
    val catchesSoFar: (Int) -> Int = { 0 },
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

    /** The pass matchups of the snap being resolved (target, cover man, rush), for [SnapFilm]. */
    private var passFilm: SnapFilm? = null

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
        val flip = ctx.call.flipped
        // Receivers and tight ends come off the depth chart in order: the split end, flanker and slot get the top
        // three receivers, a fourth receiver plays the tight end's spot in 10 personnel; tight ends (and the
        // fullback) fill from the tight end spot outward.
        val wrOrder = listOf(Slots.X, Slots.Z, Slots.SL, Slots.TE, Slots.RB).filter { spots[it]?.label == "WR" }
        val teOrder = listOf(Slots.TE, Slots.SL, Slots.X, Slots.Z).filter { spots[it]?.label == "TE" || spots[it]?.label == "FB" }
        val wr = o.starters(com.pocketcoach.engine.model.Position.WR, wrOrder.size.coerceAtLeast(3))
        val te = o.starters(com.pocketcoach.engine.model.Position.TE, teOrder.size.coerceAtLeast(3))
        return spots.map { (key, spot) ->
            val p: Player = when (key) {
                Slots.LT -> ol[0]; Slots.LG -> ol[1]; Slots.C -> ol[2]; Slots.RG -> ol[3]; Slots.RT -> ol[4]
                Slots.QB -> o.qb
                Slots.RB -> if (spot.label == "WR") wr.getOrElse(wrOrder.indexOf(key)) { wr.last() } else o.rb
                else -> when (spot.label) {
                    "WR" -> wr.getOrElse(wrOrder.indexOf(key)) { wr.last() }
                    else -> te.getOrElse(teOrder.indexOf(key)) { te.last() }
                }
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

    /** The defense's personnel for this snap: the call's own, or whatever matches the offense on the field. */
    fun packageFor(ctx: PlayContext): DefPackage = ctx.defPackage ?: ctx.defPlay.pkg
        ?: DefPackage.match(ctx.call.play.personnel, ctx.down, ctx.distance, ctx.ballOn, ctx.defCall)

    fun defenseSlots(ctx: PlayContext, look: DefLook, off: List<Slot>): List<Slot> {
        val d = ctx.defense
        val pkg = packageFor(ctx)
        val recv = receiversOf(off)
        val leftWide = recv.filter { it.start.x < 0 }.minByOrNull { it.start.x }?.start ?: Pt(-12f, 0f)
        val rightWide = recv.filter { it.start.x > 0 }.maxByOrNull { it.start.x }?.start ?: Pt(12f, 0f)
        val str = strength(off)
        val slotRecv = recv.filter { it.start != leftWide && it.start != rightWide && abs(it.start.x) > 8f }
            .minByOrNull { abs(it.start.x - str * 12f) }
        // Who is on the field. Linemen and linebackers by the depth chart; the third-down rush package puts the
        // four best pass rushers up front, even if one of them is a linebacker.
        val lbAll = d.lbs
        val dlAll = d.dl
        val cb = d.cbs
        val s = d.safeties
        // The extra man for a package: the next one on the depth chart who isn't already out there.
        fun extra(pos: com.pocketcoach.engine.model.Position, onField: List<Player>, n: Int) =
            d.starters(pos, n).firstOrNull { it !in onField }
        val dl: List<Player>
        val lb: List<Player>
        if (pkg == DefPackage.RUSH) {
            val rushers = (dlAll + lbAll).distinct().sortedByDescending { it.ratings.passRush }.take(4)
            dl = rushers
            lb = (lbAll + dlAll).distinct().filter { it !in rushers }
        } else { dl = dlAll; lb = lbAll }
        val dbsInSlot = pkg == DefPackage.NICKEL || pkg == DefPackage.DIME || pkg == DefPackage.RUSH
        val cbDepth = if (look.cornersPress) 1.2f else 7f
        val lShade = if (look.leftCbInside) 1.6f else 0f
        val rShade = if (look.rightCbInside) -1.6f else 0f
        val lbDepth = 4.5f
        // Dime: the sixth DB (fourth corner or third safety, whoever covers better) plays the middle linebacker's job.
        val dimeBack = if (pkg != DefPackage.DIME) cb.last() else
            listOfNotNull(extra(com.pocketcoach.engine.model.Position.CB, cb, 4), extra(com.pocketcoach.engine.model.Position.S, s, 3))
                .maxByOrNull { it.ratings.manCoverage + it.ratings.zoneCoverage } ?: cb.last()
        val slots = mutableListOf(
            Slot("DE_L", "DL", dl[0], Pt(-5.6f, 1f), false),
            Slot("DT_L", "DL", dl[1], Pt(-1.6f, 1f), false),
            Slot("DT_R", "DL", dl[2], Pt(1.6f, 1f), false),
            Slot("DE_R", "DL", dl[3], Pt(5.6f, 1f), false),
            Slot("LB_W", "LB", lb[0], Pt(-4f * str, if (look.linebackerWalkUp) 1.6f else lbDepth), false),
            if (pkg == DefPackage.DIME) Slot("LB_M", "CB", dimeBack, Pt(0f, lbDepth + 2f), false)
            else Slot("LB_M", "LB", lb[1], Pt(0f, lbDepth + 0.5f), false),
            Slot("CB_L", "CB", cb[0], Pt(leftWide.x + lShade, cbDepth), false),
            Slot("CB_R", "CB", cb[1], Pt(rightWide.x + rShade, cbDepth), false),
        )
        slots += when {
            pkg == DefPackage.GOAL_LINE -> Slot("NB", "DL", extra(com.pocketcoach.engine.model.Position.DL, dlAll, 5) ?: lb.getOrElse(2) { lb.last() }, Pt(4f * str, 1f), false)
            dbsInSlot && slotRecv != null -> Slot("NB", "CB", cb[2], Pt(slotRecv.start.x - str * 1f, if (look.cornersPress) 1.5f else 5.5f), false)
            dbsInSlot -> Slot("NB", "CB", cb[2], Pt(6f * str, if (look.cornersPress) 3f else 5.5f), false)
            else -> Slot("NB", "LB", lb.getOrElse(2) { lb.last() }, Pt(4f * str, if (look.boxDefenders >= 8) 2.5f else lbDepth), false)
        }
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
        if (MatchupAdjustment.SHADOW_TOP_RECEIVER in d.liveMatchups) shadow(ctx, slots, recv, leftWide, rightWide, if (dbsInSlot) slotRecv else null)
        return slots
    }

    /**
     * Shadow: the best cover corner lines up over their best receiver wherever he goes, trading places with the
     * corner who would have had him. A receiver tucked in tight (an in-line tight end) is left to the normal plan.
     */
    private fun shadow(ctx: PlayContext, slots: MutableList<Slot>, recv: List<Slot>, leftWide: Pt, rightWide: Pt, slotRecv: Slot?) {
        val star = MatchupAdjustment.topReceiver(ctx.offense) ?: return
        val corner = MatchupAdjustment.shadowCorner(ctx.defense) ?: return
        val target = recv.firstOrNull { it.player.id == star.id } ?: return
        val key = when {
            target.start == leftWide -> "CB_L"
            target.start == rightWide -> "CB_R"
            slotRecv != null && target === slotRecv -> "NB"
            else -> return
        }
        val i = slots.indexOfFirst { it.key == key }
        if (i < 0 || slots[i].label != "CB" || slots[i].player.id == corner.id) return
        val j = slots.indexOfFirst { it.player.id == corner.id && it.label == "CB" }
        val was = slots[i]
        slots[i] = Slot(was.key, was.label, corner, was.start, false)
        if (j >= 0) slots[j] = Slot(slots[j].key, slots[j].label, was.player, slots[j].start, false)
    }

    /** Zone landmarks for the real call, mirrored to the offense's strong side. */
    private fun zonesFor(ctx: PlayContext, off: List<Slot>): Map<String, Pt> {
        val str = strength(off)
        // Deep zones can't sit past the end line: in the red zone the whole coverage squeezes into the end zone.
        val back = endLine(ctx) - 1.5f
        return ctx.defPlay.zones.mapValues { (_, z) -> Pt(z.at.x * str, min(z.at.y, back)) }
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
        // Flag rates are tuned so a game has about 6 accepted penalties a team, like real FBS games (2024: 6.0 for 52 yards).
        val falseStart = 0.017 + noise * (if (bigDown) 0.03 else 0.012) * silentCut + ctx.hardCountFlinch
        if (chance(falseStart)) {
            val loud = noise >= 0.55
            return PlayResult(
                PlayType.PENALTY, -5,
                if (ctx.hardCount) "Hard count, but the offense's own line flinches. False start, 5 yards."
                else if (loud) "False start! The crowd noise gets to the line. 5 yards." else "False start on the offense, 5 yards.",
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
        if (chance(0.005)) {
            val what = if (chance(0.5)) "Illegal formation" else "Illegal shift"
            return PlayResult(
                PlayType.PENALTY, -5, "$what on the offense, 5 yards.", clockStops = true,
                durationSeconds = 0, anim = null, penalty = Penalty(what, -5, onOffense = true),
            )
        }
        if (chance(0.015 + ctx.hardCountJump)) {
            val what = listOf("Offside", "Encroachment", "Neutral zone infraction")[rng.nextInt(3)]
            return PlayResult(
                PlayType.PENALTY, 5, if (ctx.hardCount) "The hard count works! $what on the defense, 5 yards." else "$what on the defense, 5 yards.", clockStops = true,
                durationSeconds = 0, anim = null, penalty = Penalty(what, 5, onOffense = false),
            )
        }

        val off = offenseSlots(ctx)
        val def = defenseSlots(ctx, look, off)
        val play = ctx.call.play
        passFilm = null
        val result = (if (play.isPass) pass(ctx, off, def) else run(ctx, off, def)).let { r ->
            val m = play.motion
            if (m == null || r.anim == null) r else r.copy(anim = withMotion(r.anim, m, off, ctx.call.flipped))
        }.let { r ->
            val base = passFilm ?: SnapFilm(emptyList(), emptyList())
            r.copy(film = base.copy(offense = off.map { it.player.id to it.label }, defense = def.map { it.player.id to it.label }))
        }

        return afterTheSnapFlags(ctx, result)
    }

    /**
     * Fouls during the play. Accepted only when they help the other side, like the real thing: holding on a run
     * that lost yards is declined. NCAA yardage: holding 10 from the spot of the snap, defensive pass interference
     * up to 15 and a first down, offensive pass interference 15, defensive holding 5 and a first down,
     * personal fouls 15 (and a first down against the defense).
     */
    private fun afterTheSnapFlags(ctx: PlayContext, result: PlayResult): PlayResult {
        if (result.type == PlayType.PENALTY || result.type == PlayType.INTERCEPTION || result.type == PlayType.FUMBLE_LOST) return result
        val play = ctx.call.play
        val td = ctx.ballOn + result.yards >= 100
        val roomToGoal = 99 - ctx.ballOn
        fun flag(type: Penalty, text: String) = result.copy(type = PlayType.PENALTY, yards = type.yards, text = text, clockStops = true, penalty = type)
        // Offensive holding: wipes out a gain.
        if (result.yards > 0 && chance(if (play.isPass) 0.028 else 0.033)) {
            return flag(Penalty("Holding", -10, onOffense = true), "Holding on the offense wipes it out. 10-yard penalty.")
        }
        if (play.isPass) {
            if (result.type == PlayType.INCOMPLETE && chance(0.06)) {
                val y = (8 + rng.nextInt(15)).coerceAtMost(15).coerceAtMost(roomToGoal)
                return flag(Penalty("Pass interference", y, onOffense = false, automaticFirst = true), "Pass interference on the defense! $y yards and a first down.")
            }
            if (result.type == PlayType.PASS_COMPLETE && !td && chance(0.008)) {
                return flag(Penalty("Offensive pass interference", -15, onOffense = true), "Offensive pass interference wipes out the catch. 15 yards.")
            }
            if ((result.type == PlayType.INCOMPLETE || result.type == PlayType.SACK || result.yards < 5) && chance(0.012)) {
                val y = 5.coerceAtMost(roomToGoal)
                return flag(Penalty("Defensive holding", y, onOffense = false, automaticFirst = true), "Defensive holding. 5 yards and a first down.")
            }
            if (result.type == PlayType.INCOMPLETE && chance(0.025)) {
                val y = 15.coerceAtMost(roomToGoal)
                return flag(Penalty("Roughing the passer", y, onOffense = false, automaticFirst = true), "Roughing the passer! 15 yards and a first down.")
            }
        } else if (result.yards <= 2 && !td && chance(0.012)) {
            val y = 15.coerceAtMost(roomToGoal)
            val what = if (chance(0.5)) "Face mask" else "Unnecessary roughness"
            return flag(Penalty(what, y, onOffense = false, automaticFirst = true), "$what on the defense. 15 yards and a first down.")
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

    private fun planEdge(ctx: PlayContext): Double {
        var e = 0.0
        val c = ctx.call.concept
        val dc = ctx.defCall
        val op = ctx.offense.gamePlan
        val dp = ctx.defense.gamePlan
        if (GamePlanPoint.BEAT_THE_BLITZ in op && dc == DefCall.BLITZ && (c == OffConcept.QUICK_PASS || c == OffConcept.SCREEN)) e += 0.5
        if (GamePlanPoint.PLAY_ACTION_SHOTS in op && c == OffConcept.PLAY_ACTION) e += 0.4
        if (GamePlanPoint.POUND_THE_RUN in op && (c == OffConcept.INSIDE_RUN || c == OffConcept.OUTSIDE_RUN)) e += 0.3
        if (GamePlanPoint.STOP_THE_I_FORM_RUN in dp && ctx.call.formation.iForm && !c.isPass) e -= 0.5
        if (GamePlanPoint.SIT_ON_SHOTGUN_PASSES in dp && ctx.call.formation.gun && c.isPass) e -= 0.3
        if (GamePlanPoint.BRACKET_DEEP_SHOTS in dp && (c == OffConcept.DEEP_SHOT || c == OffConcept.PLAY_ACTION)) e -= 0.4
        if (GamePlanPoint.SNIFF_OUT_SCREENS in dp && c == OffConcept.SCREEN) e -= 0.6
        if (DefTendency.SOFT_VS_RUN in ctx.defense.defTendencies && !c.isPass) e += 0.4
        // Film study: you saw this call on tape this week, so your players read it a beat sooner.
        if (dc in ctx.offense.film.theirCalls) e += FilmReads.EDGE
        if (c in ctx.defense.film.theirConcepts) e -= FilmReads.EDGE
        e += 0.15 * (ctx.offense.chemistry - ctx.defense.chemistry)
        // Halftime speeches: a team-wide lift (or drop) and the one thing a "fix" talk worked on.
        e += ctx.offense.liftOff - ctx.defense.liftDef
        // Good day or bad day: each team's form, fixed at kickoff.
        e += (ctx.offense.dayForm ?: 0.0) - (ctx.defense.dayForm ?: 0.0)
        e += ctx.offense.fixEdge(true, c.isPass, dc == DefCall.BLITZ) - ctx.defense.fixEdge(false, c.isPass, dc == DefCall.BLITZ)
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
        return when (play.design) {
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
            // December 2026 designs.
            "all_hitch", "hank" -> if (!man) 0.5 else -0.3
            "slant_flat" -> if (man || blitz) 0.4 else if (c3) 0.3 else 0.0
            "texas", "rb_angle" -> if (man) 0.6 else 0.0
            "whip" -> if (man) 0.7 else -0.2
            "ins_outs" -> if (!man) 0.4 else 0.0
            "y_option" -> if (man) 0.5 else 0.3
            "drive" -> if (c3 || c4) 0.6 else if (man) -0.2 else 0.0
            "shallow_cross" -> if (man) 0.7 else 0.1
            "flood" -> if (c3) 0.8 else if (c2) -0.3 else 0.0
            "bench" -> if (c2) 0.6 else if (c3) 0.3 else 0.0
            "deep_outs" -> if (c3 || c4) 0.4 else if (man) -0.2 else 0.0
            "double_post" -> if (c3 || d.id == "c1_press") 0.7 else if (c4) -0.4 else 0.0
            "scissors", "pa_scissors" -> if (c4 || c2) 0.6 else 0.0
            "sluggo" -> if (d.id == "c1_press" || d.id == "c0_blitz") 0.7 else if (c2) -0.3 else 0.0
            "double_move" -> if (man) 0.6 else if (c4) -0.4 else 0.0
            "post_corner" -> if (c4 || d.id == "c1_robber") 0.8 else 0.0
            "verts_bender" -> if (c2 || c3) 0.7 else if (c4) -0.6 else 0.0
            "jailbreak", "slip_screen", "fb_screen" -> if (blitz) 0.7 else if (d.category == DefCall.RUN_STUFF) -0.3 else 0.0
            "swing_screen" -> if (!man) 0.3 else 0.0
            "pa_yankee" -> if (d.category == DefCall.RUN_STUFF || c3) 0.7 else if (c4) -0.4 else 0.0
            "pa_leak" -> if (d.category == DefCall.RUN_STUFF || man) 0.6 else 0.0
            "pa_switch" -> if (c3) 0.6 else if (c4) -0.4 else 0.0
            "pa_jumbo" -> if (d.category == DefCall.RUN_STUFF || d.category == DefCall.GOAL_LINE) 0.7 else 0.0
            "pa_slide" -> if (d.category == DefCall.RUN_STUFF) 0.6 else 0.2
            "iso" -> if (d.id == "robber_44" || d.category == DefCall.GOAL_LINE) -0.4 else if (d.category == DefCall.TWO_DEEP) 0.4 else 0.0
            "trap" -> if (blitz || d.id == "pinch") 0.6 else 0.0
            "split_zone", "weak_stretch" -> if (d.id == "pinch") 0.5 else if (d.id == "robber_44") -0.3 else 0.0
            "wham" -> if (d.id == "pinch" || d.id == "stunt_fill") 0.5 else 0.0
            "counter_trey", "qb_counter" -> if (d.id == "pinch" || d.id == "stunt_fill") 0.8 else 0.0
            "lead_draw" -> if (blitz) 0.7 else if (d.category == DefCall.PREVENT) 0.9 else if (d.category == DefCall.RUN_STUFF) -0.5 else 0.0
            "dart" -> if (d.category == DefCall.TWO_DEEP) 0.3 else 0.0
            "jet_sweep" -> if (man) 0.6 else if (d.id == "pinch") 0.5 else 0.0
            "crack_toss", "pitch_crack" -> if (d.id == "pinch" || blitz) 0.5 else if (d.category == DefCall.GOAL_LINE) -0.6 else 0.0
            "buck_sweep" -> if (d.category == DefCall.TWO_DEEP) 0.4 else if (d.category == DefCall.GOAL_LINE) -0.5 else 0.0
            "inverted_veer" -> if (d.id == "fire_zone") -0.4 else if (man) 0.5 else 0.0
            "midline" -> if (blitz) -0.3 else if (man) 0.4 else 0.0
            "triple_option" -> if (man) 0.6 else if (d.id == "fire_zone") -0.4 else 0.0
            else -> 0.0
        }
    }

    private fun edgeFor(ctx: PlayContext) =
        Matchups.edge(if (ctx.call.play.trick?.isPass == false) OffConcept.OUTSIDE_RUN else ctx.call.concept, ctx.defCall) * 0.8 +
            designEdge(ctx.call.play, ctx.defPlay) * (1.0 - 0.25 * ctx.call.play.hot.size).coerceAtLeast(0.0) + planEdge(ctx) - ctx.familiarity +
            ctx.preSnapEdge + personnelEdge(ctx)

    /** Who is on the field: a linebacker on a fourth receiver, or a dime back against a fullback (see [DefPackage.mismatchEdge]). */
    private fun personnelEdge(ctx: PlayContext): Double {
        val play = ctx.call.play
        val isPass = play.isPass && play.trick?.isPass != false
        return DefPackage.mismatchEdge(play.personnel, packageFor(ctx), isPass, play.concept == OffConcept.PLAY_ACTION || play.playAction)
    }

    /** Yards from the line of scrimmage to the back of the end zone. */
    private fun endLine(ctx: PlayContext) = (110 - ctx.ballOn).toFloat()

    /**
     * How short the field is, 0 outside the opponent's 20 up to 1 at the goal line: with no room behind them,
     * defenders sit on every route and the box fills with bodies, so throws get contested and runs get stuffed.
     */
    private fun shortField(ctx: PlayContext) = ((20.0 - (100 - ctx.ballOn)) / 20.0).coerceIn(0.0, 1.0)

    private fun clampYards(ctx: PlayContext, y: Int): Int = y.coerceIn(-ctx.ballOn, 100 - ctx.ballOn)

    private fun clampX(x: Float) = x.coerceIn(-25.8f, 25.8f)

    // ---------- runs ----------

    private fun run(ctx: PlayContext, off: List<Slot>, def: List<Slot>): PlayResult {
        val play = ctx.call.play
        val rd = play.run!!
        val c = play.concept
        val qb = off.first { it.key == Slots.QB }
        val trick = play.trick?.takeIf { !it.isPass }
        val tr = trick?.let { readTrick(ctx, it, def) }
        val edge = edgeFor(ctx) + (tr?.let { 1.3 * it.bite } ?: 0.0)
        val flipSign = if (ctx.call.flipped) -1f else 1f
        val trickCarrier: Slot? = trick?.let { t -> trickRunCarrier(t, rd, off) }
        // Reverses and end-arounds finish on the side away from where the receiver lined up.
        val holeX = if (trickCarrier != null && trick != TrickPlay.STATUE_OF_LIBERTY) {
            -(if (trickCarrier.start.x == 0f) 1f else trickCarrier.start.x.sign) * abs(rd.holeX).coerceIn(6f, 12f)
        } else rd.holeX * flipSign

        val option = trick == null && rd.scheme == RunScheme.OPTION
        val readCrash = ctx.defCall == DefCall.RUN_STUFF || ctx.defCall == DefCall.BLITZ
        val qbKeeps = when {
            trick != null -> false
            rd.carrier == Slots.QB -> true
            option -> chance(0.35 + (if (readCrash) 0.25 else 0.0) + (qb.player.ratings.decisions - 60) / 200.0)
            else -> false
        }
        // Speed option: QB may pitch instead.
        val pitch = play.design == "speed_option" && chance(0.45)
        val designed = trickCarrier ?: off.firstOrNull { it.key == rd.carrier } ?: off.first { it.key == Slots.RB }
        val rbSlot = off.first { it.key == Slots.RB }
        val carrier = when {
            trickCarrier != null -> trickCarrier
            pitch -> rbSlot
            option && !qbKeeps -> designed
            qbKeeps -> qb
            else -> designed
        }
        val cr = carrier.player.ratings
        val cm = ctx.offense.freshness(carrier.player)

        val blockers = off.filter { it.label == "OL" || it.label == "TE" || it.label == "FB" }
        val block = blockers.map { (if (it.label == "OL") it.player.ratings.runBlock else it.player.ratings.blocking) * ctx.offense.freshness(it.player) }.average() -
            (if (ctx.silentCount) 2.5 else 0.0)
        val front = def.filter { it.label == "DL" || it.label == "LB" }
            .map { (it.player.ratings.runStop * 0.6 + it.player.ratings.blockShedding * 0.4) * ctx.defense.freshness(it.player) }.average()
        // Numbers in the box: extra blockers (2-TE, fullback) help, an 8-man box hurts.
        val boxCount = def.count { it.start.y < 6f && abs(it.start.x) < 9f }
        val blockerCount = blockers.size
        // Box numbers don't matter on a reverse: the play goes where the box isn't.
        val numbers = if (trick != null && trick != TrickPlay.STATUE_OF_LIBERTY) 0.0 else (blockerCount - boxCount) * 0.25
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
        val shortYardage = play.design == "qb_sneak" || play.design == "fb_dive"
        val spread = when (rd.scheme) {
            RunScheme.OUTSIDE -> 3.4
            RunScheme.ZONE -> 2.6
            else -> 2.8
        }
        // A safety rolled over their best receiver is one fewer man against the run.
        val doubleCost = if (MatchupAdjustment.DOUBLE_TOP_RECEIVER in ctx.defense.liveMatchups) 0.35 else 0.0
        val mean = (if (shortYardage) 1.9 + 0.5 * trench + 0.3 * edge
        else 4.8 + 1.1 * (edge + shadeBonus) + 0.85 * trench + 0.6 * skillGap + doubleCost) - RZ_RUN * shortField(ctx)
        var yards = (mean + gauss() * (if (shortYardage) 1.4 else spread)).roundToInt()
        val tflP = (if (rd.scheme == RunScheme.OUTSIDE) 0.08 else 0.055) - 0.02 * trench - 0.02 * edge
        if (!shortYardage && chance(tflP)) yards = -rng.nextInt(1, 4)
        val safetySpeed = def.filter { it.label == "S" }.map { it.player.ratings.speed }.average()
        val breakP = (0.04 + 0.02 * (edge + shadeBonus) + soft((cr.speed - safetySpeed) / 350.0 + (cr.elusiveness - tackleD) / 450.0, 0.04) + 0.01 * skillGap +
            (if (rd.scheme == RunScheme.OUTSIDE) 0.01 else 0.0)).coerceIn(0.005, 0.18) * ctx.conditions.footing
        val broke = !shortYardage && yards > 3 && chance(breakP)
        if (broke) yards += 8 + (rng.nextDouble() * rng.nextDouble() * 70).toInt()
        if (qbKeeps && carrier === qb && !shortYardage) {
            yards += ((qb.player.ratings.speed - 70) / 10.0).roundToInt()
            // A spy mirrors the quarterback: keepers and designed runs are cut short.
            if (MatchupAdjustment.SPY_QB in ctx.defense.liveMatchups && yards > 0) yards = (yards * 0.65).roundToInt()
        }
        var botched = false
        if (trick != null && tr != null) {
            // Sniffed out: the backside defender is waiting and the play goes backwards in a hurry.
            if (tr.sniffed && chance(0.4)) yards = -rng.nextInt(4, 12)
            botched = exchangeFumbled(trick, trickRunHandlers(trick, off, carrier))
        }
        yards = clampYards(ctx, yards)

        val fumble = chance(0.009 * (1.0 + soft((70 - cr.carrying) / 60.0, 0.35)) * (if (ctx.defCall == DefCall.RUN_STUFF) 1.2 else 1.0) * ctx.conditions.fumbleMult(ctx.offenseIsAway) * ctx.offense.fumbleMult) || botched
        val td = ctx.ballOn + yards >= 100
        val nearSideline = !td && !fumble && abs(holeX) > 5f && yards > 4 && chance(if (ctx.hurryUp) 0.5 else 0.25)
        val outOfBounds = nearSideline && !ctx.stayInBounds
        // Told to stay in bounds: he cuts back inside into the pursuit instead of stepping out.
        if (nearSideline && ctx.stayInBounds) yards -= 1
        val bigHit = chance(0.12) || (yards <= 0 && chance(0.3))

        val name = carrier.player.shortName
        val dir = if (holeX < -1) "left" else if (holeX > 1) "right" else "up the middle"
        val trickName = trick?.label?.lowercase()
        val text = if (trick != null) when {
            botched -> "${play.name}: the exchange is botched! The defense falls on it."
            fumble -> "${play.name}: $name fumbles! The defense recovers."
            td -> "${play.name}: $name takes the $trickName ${100 - ctx.ballOn} yards for a TOUCHDOWN!"
            tr?.sniffed == true && yards < 0 -> "They sniffed out the $trickName! $name dropped for a loss of ${-yards}."
            yards < 0 -> "${play.name}: $name caught behind the line, loss of ${-yards}."
            yards == 0 -> "${play.name}: $name strung out, no gain."
            else -> "${play.name}: $name around the $dir edge for $yards yard${if (yards == 1) "" else "s"}${if (outOfBounds) ", out of bounds" else ""}."
        } else when {
            fumble -> "$name fumbles! The defense recovers."
            td -> "${play.name}: $name runs it in from ${100 - ctx.ballOn} out. TOUCHDOWN!"
            pitch && yards > 0 -> "${play.name}: ${qb.player.shortName} pitches to $name, $yards yard${if (yards == 1) "" else "s"}${if (outOfBounds) ", out of bounds" else ""}."
            yards < 0 -> "${play.name}: $name stopped for a loss of ${-yards}."
            yards == 0 -> "${play.name}: $name stuffed at the line, no gain."
            option && qbKeeps -> "${play.name}: ${qb.player.shortName} keeps and runs $dir for $yards."
            else -> "${play.name}: $name runs $dir for $yards yard${if (yards == 1) "" else "s"}${if (outOfBounds) ", out of bounds" else ""}."
        }

        val anim = if (!ctx.withAnimation) null
        else if (trick != null) animateTrickRun(ctx, off, def, carrier, trick, holeX, yards, td, outOfBounds)
        else animateRun(ctx, off, def, carrier, designed, holeX, yards, td, outOfBounds, qbKeeps, pitch)
        return PlayResult(
            type = if (fumble) PlayType.FUMBLE_LOST else PlayType.RUN,
            yards = yards,
            text = text,
            clockStops = outOfBounds || fumble || td,
            durationSeconds = (5 + abs(yards) / 6 + (if (trick != null) 1 else 0)).coerceAtMost(12),
            anim = anim,
            turnoverReturn = if (fumble) rng.nextInt(0, 6) else 0,
            bigHit = bigHit,
            ballCarrierId = carrier.player.id,
            outOfBounds = outOfBounds,
            fumbledPlay = if (fumble) PlayType.RUN else null,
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
            carrierWps = ride + listOf(press, holePt) + (if (oob) toSideline(holePt, endY, endX.sign) else (if (endY > 4f) listOf(cut) else emptyList()) + endPt)
            fixed[Slots.QB] = Motion.follow(qb.start, carrierWps, qb.player, delay = 0.25f)
            handoffT = 0.25f
            // Back runs his fake / pitch relationship.
            val fakeEnd = if (play.design == "speed_option") Pt(clampX(holeX * 1.6f), 2f) else Pt(-side * 4f, rb.start.y + 3f)
            fixed[Slots.RB] = Motion.follow(rb.start, listOf(mesh, fakeEnd), rb.player, delay = 0.1f)
            fixedUntil[Slots.RB] = 1.4f
        } else if (pitch) {
            // QB attacks the edge, pitches to the trailing back.
            val qbPath = Motion.follow(qb.start, listOf(Pt(holeX * 0.6f, qb.start.y + 1.5f)), qb.player, delay = 0.2f)
            fixed[Slots.QB] = qbPath
            handoffT = 1.0f
            val trail = Pt(holeX * 0.8f, rb.start.y + 1f)
            val edge = Pt(holeX * 1.2f, 0.5f)
            carrierWps = listOf(trail, edge) + (if (oob) toSideline(edge, endY, endX.sign) else (if (endY > 4f) listOf(Pt(clampX(holeX * 1.3f), 4f)) else emptyList()) + endPt)
            fixed[Slots.RB] = Motion.follow(rb.start, carrierWps, rb.player, delay = 0.1f)
        } else {
            val toss = play.design == "toss"
            val wps = mutableListOf<Pt>()
            if (toss) wps += Pt(holeX * 0.5f, carrier.start.y + 0.8f) else wps += mesh
            if (play.run?.scheme == RunScheme.ZONE) wps += Pt(holeX * 0.8f, -1.2f)
            if (play.run?.scheme == RunScheme.DRAW) wps += Pt(carrier.start.x * 0.5f, carrier.start.y + 0.6f)
            wps += holePt
            if (oob) {
                wps += toSideline(holePt, endY, endX.sign)
            } else if (endY > 4f) {
                // Second-level cut: zone runs sometimes cut back.
                val cutback = play.run?.scheme == RunScheme.ZONE && animRng.nextFloat() < 0.35f
                val cx = if (cutback) holeX - side * 3f else holeX + side * 1.5f
                wps += Pt(clampX(cx), min(endY, 5f))
            }
            if (!oob) wps += endPt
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
        // He runs at full speed into the tackle (or through the sideline) instead of pulling up at the spot.
        var tContact: Float? = null
        var tWhistle: Float
        if (!td) {
            val f = Motion.finish(fixed[carrier.key]!!, endPt, oob, notBefore = handoffT + 0.2f)
            fixed[carrier.key] = f.path
            tContact = f.tContact
            tWhistle = f.tEnd.coerceAtLeast(1.2f)
        } else {
            val p = fixed[carrier.key]!!
            tWhistle = (p.timeNear(endPt, 0.1f) ?: p.duration).coerceAtLeast(1.2f)
        }
        val carrierPath = fixed[carrier.key]!!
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
            carrierKey = carrier.key, tCarry = handoffT, noTackle = td || oob, pushOut = oob,
            runReadDelay = if (play.run?.scheme == RunScheme.DRAW) 1.0f else 0.4f,
            highlightKey = carrier.key, deepZones = deepZoneKeys(ctx), tContact = tContact,
        )
        return choreo.render(scene, ctx.distance.toFloat(), endLine(ctx))
    }

    /**
     * How a ball carrier gets to the sideline at [endY]: if he can angle out from [from] he runs upfield and bends
     * toward the sideline; if it's too far for that (a strung-out sweep), he bounces wide near the line first. Either
     * way the last leg is never flatter than about 50 degrees, so nobody turns 90 degrees and jogs out of bounds.
     */
    private fun toSideline(from: Pt, endY: Float, side: Float): List<Pt> {
        val sl = 26.6f * side
        val down = endY - from.y
        val ratio = 1.2f
        val lateral = abs(sl - from.x)
        if (down < 1f) return listOf(Pt(sl - side * 2f, (from.y + endY) / 2f), Pt(sl, endY))
        if (lateral <= down * ratio) {
            val bendY = from.y + (down - lateral / ratio) * 0.8f
            return listOf(Pt(from.x + (sl - from.x) * 0.15f, bendY), Pt(sl, endY))
        }
        val turnY = from.y + min(down * 0.25f, 1.5f)
        val xT = sl - side * (endY - turnY) * ratio
        return listOf(Pt(lerp(from, Pt(xT, turnY), 0.5f).x, turnY + 0.2f), Pt(xT, turnY), Pt(sl, endY))
    }

    /** Defenders playing a deep zone (they carry vertical routes). */
    private fun deepZoneKeys(ctx: PlayContext) = ctx.defPlay.zones.filterValues { it.deep }.keys

    /** A fixed path that only applies until [until]; afterwards the player moves freely. */
    private fun limit(p: SampledPath, until: Float?): SampledPath {
        if (until == null) return p
        return SampledPath(p.dt, p.pts, until)
    }

    // ---------- passes ----------

    /** [wps] and [delay]: how the path was built, so the animation can draw the same route run on past its end. */
    class Route(val slot: Slot, val def: RouteDef, val path: SampledPath, val wps: List<Pt> = emptyList(), val delay: Float = 0f) {
        val depthClass get() = def.depth
        fun at(t: Float) = path.at(t)
    }

    private fun routesFor(ctx: PlayContext, off: List<Slot>, pressCorners: Boolean): List<Route> {
        val play = ctx.call.play
        // Near the goal line a deep route runs out of field: the receiver settles a yard inside the end line and
        // works along it (a fade ends in the back corner, a post flattens across the back of the end zone).
        val routeBack = endLine(ctx) - ROUTE_END_LINE_GAP
        return play.routes.mapNotNull { (k, r) ->
            val s = off.firstOrNull { it.key == k } ?: return@mapNotNull null
            val wide = abs(s.start.x) > 15f
            val jam = if (pressCorners && wide) 0.25f * (1f - s.player.ratings.release / 120f) else 0f
            // A quarterback running a route (Philly Special) first drifts up behind the tackle, then releases.
            val base = if (k == Slots.QB) Pt(if (ctx.call.flipped) -3.5f else 3.5f, -1.3f) else s.start
            val pts = (if (k == Slots.QB) listOf(base) else emptyList()) +
                routePoints(r, base, ctx.call.flipped).drop(1).map { Pt(clampX(it.x), min(it.y, routeBack)) }
            val delay = when {
                k == Slots.QB -> 1.0f // Philly Special: the QB slips out after the pitch
                r.depth == 0 && k == Slots.RB -> 0.6f // screens: sell the block first
                r.depth == 0 && s.label == "TE" -> 0.7f
                else -> 0.05f + jam
            }
            Route(s, r, Motion.follow(s.start, pts, s.player, delay = delay, maxTime = 8f), pts, delay)
        }
    }

    private fun qbDropPath(ctx: PlayContext, qb: Slot): SampledPath {
        val c = ctx.call.concept
        val play = ctx.call.play
        val under = qb.start.y > -2f
        val flip = if (ctx.call.flipped) -1f else 1f
        val wps: List<Pt> = when {
            play.trick == TrickPlay.HOOK_AND_LADDER -> listOf(Pt(0f, qb.start.y - (if (under) 5.0f else 2.2f)))
            play.design == "pa_boot" -> listOf(Pt(1.2f * flip, qb.start.y - 1.5f), Pt(-8f * flip, -6.5f))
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
        val realQb = off.first { it.key == Slots.QB }
        val trick = play.trick?.takeIf { it.isPass }
        val tr = trick?.let { readTrick(ctx, it, def) }
        // On a trick pass the thrower may be the back, a receiver or the tight end ("qb" below means the thrower).
        val qbSlot = trick?.let { t -> off.firstOrNull { it.key == t.passer } } ?: realQb
        val qb = qbSlot.player
        val nonQbThrower = qbSlot !== realQb
        val qr = if (nonQbThrower) trickThrower(qb.ratings) else qb.ratings
        val qm = ctx.offense.freshness(qb)
        val edge = edgeFor(ctx)
        val press = dp.man && (dp.category == DefCall.MAN_PRESS || dp.category == DefCall.BLITZ || dp.category == DefCall.GOAL_LINE)
        val routes = routesFor(ctx, off, press).filter { it.slot.key != qbSlot.key }
        val routeKeys = routes.map { it.slot.key }.toSet()
        // Nobody is assigned to cover the quarterback on a throwback, unless the defense saw it coming.
        val man = manFor(ctx, def, routes.map { it.slot }.filter { it.key != Slots.QB || tr?.sniffed == true })
        val zones = zonesFor(ctx, off)
        val setup = if (trick != null && trick != TrickPlay.HOOK_AND_LADDER) trickPassSetup(ctx, off, trick, qbSlot) else null
        val tReady = setup?.tReady ?: 0f
        val trickDelay = trick?.let { trickDelay(it) } ?: 0.0

        // MatchupAdjustment adjustments (see [MatchupAdjustment]).
        val dm = ctx.defense.liveMatchups
        val om = ctx.offense.liveMatchups
        val star = if (MatchupAdjustment.DOUBLE_TOP_RECEIVER in dm || MatchupAdjustment.SHADOW_TOP_RECEIVER in dm || MatchupAdjustment.FEED_TOP_RECEIVER in om)
            MatchupAdjustment.topReceiver(ctx.offense) else null
        val feed = MatchupAdjustment.FEED_TOP_RECEIVER in om && star != null
        val spy = if (MatchupAdjustment.SPY_QB in dm) (def.firstOrNull { it.key == "LB_M" } ?: def.firstOrNull { it.label == "LB" }) else null
        // A spy who would have rushed stays home (unless that leaves fewer than three rushers); otherwise he leaves his zone.
        val spyFromRush = spy != null && spy.key in dp.rushers && dp.rushers.size >= 4
        val spyFromCoverage = spy != null && !spyFromRush && spy.key !in dp.rushers
        val doubled = if (MatchupAdjustment.DOUBLE_TOP_RUSHER in om) MatchupAdjustment.topRusher(ctx.defense)?.id else null
        // Chipping the rusher: the back (or else the tight end) helps first and releases late.
        val chipper = if (doubled != null) listOf(Slots.RB, Slots.TE).firstOrNull { it in routeKeys } else null

        // Protection: linemen plus anyone who stays in, against the rushers.
        val blockers = off.filter { it.key != Slots.QB && it.key != qbSlot.key && it.key !in routeKeys }
        val rushGroup = def.filter { it.key in dp.rushers && !(spyFromRush && it === spy) }
        val protect = blockers.map {
            (if (it.label == "OL") it.player.ratings.passBlock else it.player.ratings.blocking) * ctx.offense.freshness(it.player)
        }.average() + (if (c == OffConcept.PLAY_ACTION || play.playAction) 3.0 else 0.0) - (if (ctx.silentCount) 3.0 else 0.0) +
            // After a hard count the rush has to wait on the ball instead of timing the snap.
            (if (ctx.hardCount) 1.5 else 0.0)
        // A roaring home crowd gets its pass rush off the ball first.
        val crowdJump = if (ctx.offenseIsAway) ctx.hostileCrowd * 3.0 else 0.0
        // A doubled rusher is mostly neutralized.
        val rush = rushGroup.map { (it.player.ratings.passRush - (if (it.player.id == doubled) DOUBLED_RUSH else 0)) * ctx.defense.freshness(it.player) }.average() + crowdJump
        val unblocked = (rushGroup.size - blockers.size).coerceAtLeast(0)
        val extraBlock = (blockers.size - rushGroup.size).coerceAtLeast(0)
        val timeToPressure = (2.75 + soft((protect - rush) / 36.0, 0.3) - (rushGroup.size - 4) * 0.35 - unblocked * 0.45 + extraBlock * 0.15 + gauss() * 0.6)
            .coerceAtLeast(0.9) + (if (doubled != null && rushGroup.any { it.player.id == doubled }) 0.04 else 0.0) +
            // The fake freezes the rush (unless they read it).
            (if (tr != null) trickDelay * 0.55 + (if (!tr.sniffed) 0.4 * tr.bite.coerceAtLeast(0.0) else 0.0) else 0.0)
        val needed = if (trick != null) (if (trick == TrickPlay.HOOK_AND_LADDER) 2.3 else 2.7) + trickDelay else when (c) {
            OffConcept.QUICK_PASS -> 1.6
            OffConcept.MEDIUM_PASS -> 2.5
            OffConcept.DEEP_SHOT -> 3.0
            OffConcept.PLAY_ACTION -> 2.9
            OffConcept.SCREEN -> 1.35
            else -> 2.5
        }

        data class Option(val route: Route, val cover: Slot, val open: Double, val read: Int)
        // A quick hot route is thrown on time, before the rest of the play has developed.
        fun quickHot(r: Route) = r.slot.key in play.hot && r.depthClass <= 1
        val tLook = needed.toFloat()
        val options = routes.filter { !screen || it.depthClass == 0 }.mapTo(mutableListOf()) { r ->
            val recv = r.slot.player
            val rr = recv.ratings
            val rm = ctx.offense.freshness(recv)
            val spot = r.at((if (quickHot(r)) min(tLook, HOT_TIME.toFloat()) else tLook) + 0.5f).let { Pt(it.x, min(it.y, endLine(ctx) - 1f)) }
            val manDef = man.entries.firstOrNull { it.value == r.slot.key }?.key?.let { k -> def.first { it.key == k } }
            val zoneDef = if (!dp.man || manDef == null) zones.entries.filter { it.key !in dp.rushers && !(spyFromCoverage && it.key == spy?.key) }
                .minByOrNull { it.value.dist(spot) }?.let { e -> def.first { it.key == e.key } } else null
            // Custom defenses can mix man and zone: a receiver nobody mans up is only free if no zone sits near him either.
            val uncovered = dp.man && manDef == null && (!dp.id.startsWith(CustomPlays.DEF_PREFIX) || zoneDef == null)
            // Everyone rushing (a drawn all-out blitz): the nearest man, even a rusher, is the only one who can get there.
            val cover = manDef ?: zoneDef ?: def.filter { it.key !in dp.rushers }.minByOrNull { it.start.dist(spot) } ?: def.minBy { it.start.dist(spot) }
            val cvr = cover.player.ratings
            val cm = ctx.defense.freshness(cover.player)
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
            if (tr != null) {
                // Defenders who bit on the fake leave receivers behind them; a sniffed-out trick is blanketed.
                open += if (r.depthClass >= 2) (tr.bite - 0.5) * 1.5 else tr.bite * 0.6
                if (trick == TrickPlay.PHILLY_SPECIAL && r.slot.key == Slots.QB && !tr.sniffed) open += 1.0
            }
            val isStar = star != null && recv.id == star.id
            if (MatchupAdjustment.DOUBLE_TOP_RECEIVER in dm) {
                // Corner underneath, safety over the top: the star is blanketed, and the deep help is gone elsewhere.
                if (isStar) open -= if (r.depthClass >= 2) 0.4 else 0.25 else if (r.depthClass >= 2) open += 0.3
            }
            // In zone the shadow corner can't follow him everywhere, but the coverage still leans his way.
            if (MatchupAdjustment.SHADOW_TOP_RECEIVER in dm && isStar && !dp.man) open -= 0.15
            if (feed && isStar) open -= 0.08
            if (chipper != null && r.slot.key == chipper) open -= 0.35
            open -= keyedOn(ctx, recv)
            val read = if (feed && isStar) -1 else play.reads.indexOf(r.slot.key).let { if (it < 0) 9 else it }
            Option(r, cover, open, read)
        }
        val qbPath = setup?.passerPath ?: qbDropPath(ctx, qbSlot)
        val extra = setup?.extra ?: emptyMap()
        val preBall = setup?.ball
        if (options.isEmpty()) {
            if (routes.isEmpty()) return nobodyOpen(ctx, off, def, routes, qbSlot, qbPath, rushGroup, timeToPressure, needed, man, zones, extra, preBall, tReady)
            options += Option(routes.first(), def.firstOrNull { it.key == "LB_M" } ?: def.first(), 0.0, 0)
        }
        // Progression: first read that looks open enough, else the best he sees, else the checkdown.
        val noise = 0.3 + (100 - qr.decisions) / 80.0
        val ordered = options.sortedBy { it.read }
        val threshold = 0.35
        val meanOvr = options.map { it.route.slot.player.overall }.average()
        val seen = ordered.map { it to it.open + gauss() * noise * 0.5 + (it.route.slot.player.overall - meanOvr) / 10.0 * TALENT_PREF }
        // A back or receiver throwing a trick pass is locked onto his first target.
        val pick = if (nonQbThrower) ordered.first() else seen.firstOrNull { it.second >= threshold && it.first.read < 9 }?.first
            ?: seen.maxBy { it.second - it.first.read * 0.08 }.first

        val onTime = if (quickHot(pick.route)) min(needed, HOT_TIME) else needed
        val pressured = !screen && timeToPressure < onTime
        val rusher = pickRusher(rushGroup, doubled) ?: def.first()
        // A spy shadows the quarterback: he can't escape the pocket nearly as often.
        val spied = spy != null && !nonQbThrower
        passFilm = SnapFilm(
            emptyList(), emptyList(), targetId = pick.route.slot.player.id, coverId = pick.cover.player.id,
            rushers = rushGroup.map { it.player.id }, pressured = pressured, rusherId = rusher.player.id,
        )
        if (trick != null && exchangeFumbled(trick, trickPassHandlers(trick, off))) {
            val tLoose = (if (setup != null) tReady else 1.2f).coerceAtLeast(0.6f)
            val y = clampYards(ctx, qbPath.at(tLoose).y.roundToInt().coerceAtMost(-1) - rng.nextInt(0, 3))
            return PlayResult(
                PlayType.FUMBLE_LOST, y, "${play.name}: the exchange is botched! ${rusher.player.shortName} falls on it.", clockStops = true,
                durationSeconds = 5,
                anim = if (ctx.withAnimation) animateSack(ctx, off, def, routes, qbPath, rusher, tLoose, y, man, zones, qbSlot.key, extra, preBall, tReady) else null,
                turnoverReturn = rng.nextInt(0, 4), ballCarrierId = qb.id, fumbledPlay = PlayType.RUN,
            )
        }
        if (pressured) {
            val pocket = (qr.decisions + qr.speed) / 2.0
            val sackP = (SACK_BASE - soft((pocket - rush) / 300.0, 0.07) + (if (spied) 0.015 else 0.0)).coerceIn(SACK_MIN, SACK_MAX)
            when {
                chance(sackP) -> {
                    val tSack = (timeToPressure + 0.35).toFloat().coerceAtLeast(tReady + 0.25f)
                    val y = clampYards(ctx, qbPath.at(tSack).y.roundToInt().coerceAtMost(-2) - rng.nextInt(0, 3))
                    val strip = chance(0.08 * ctx.conditions.fumbleMult(ctx.offenseIsAway))
                    val text = if (strip) "${rusher.player.shortName} strip-sacks ${qb.shortName}! Defense recovers."
                    else "${qb.shortName} sacked by ${rusher.player.shortName} for a loss of ${-y}."
                    return PlayResult(
                        if (strip) PlayType.FUMBLE_LOST else PlayType.SACK, y, text, clockStops = strip,
                        durationSeconds = 5, anim = if (ctx.withAnimation) animateSack(ctx, off, def, routes, qbPath, rusher, tSack, y, man, zones, qbSlot.key, extra, preBall, tReady) else null,
                        bigHit = true, ballCarrierId = qb.id, passerId = qb.id, defenderId = rusher.player.id,
                        fumbledPlay = if (strip) PlayType.SACK else null,
                    )
                }
                qr.speed >= 70 && chance(if (spied) 0.22 else 0.5) -> {
                    var y = (2 + gauss() * 4 + (qr.speed - 70) / 5.0).roundToInt().coerceAtLeast(-2)
                    if (chance(if (spied) 0.015 else 0.06)) y += 15 + rng.nextInt(25)
                    // The spy is waiting for him.
                    if (spied && y > 0) y = (y * 0.55).roundToInt()
                    y = clampYards(ctx, y)
                    val td = ctx.ballOn + y >= 100
                    val oob = !td && chance(0.4) && !ctx.stayInBounds
                    val text = if (td) "${qb.shortName} escapes and scrambles in for a TOUCHDOWN!" else "${qb.shortName} flushed out, scrambles for $y${if (oob) " and steps out" else ""}."
                    return PlayResult(
                        PlayType.SCRAMBLE, y, text, clockStops = oob || td, durationSeconds = 6,
                        anim = if (ctx.withAnimation) animateScramble(ctx, off, def, routes, qbPath, y, timeToPressure.toFloat().coerceAtLeast(tReady + 0.2f), td, oob, man, zones, qbSlot.key, extra, preBall, tReady) else null,
                        ballCarrierId = qb.id, passerId = qb.id, outOfBounds = oob,
                    )
                }
                chance(0.25) -> {
                    val tThrow = timeToPressure.toFloat().coerceAtLeast(tReady + 0.2f)
                    val side = if (pick.route.slot.start.x < 0) -1f else 1f
                    val away = Pt(side * 28f, max(2f, min(pick.route.at(tThrow).y, endLine(ctx) - 1f)))
                    passFilm = passFilm?.copy(miss = PassMiss.THROWN_AWAY)
                    return PlayResult(
                        PlayType.INCOMPLETE, 0, "Pressure! ${qb.shortName} throws it away.", clockStops = true, durationSeconds = 5,
                        anim = if (ctx.withAnimation) animatePass(ctx, off, def, routes, qbPath, pick.route, pick.cover, tThrow, away, PassResult.THROWN_AWAY, 0, 0, man, zones,
                            passerKey = qbSlot.key, extra = extra, preBall = preBall, tReady = tReady) else null,
                        passerId = qb.id,
                    )
                }
            }
        }

        // The throw.
        val tThrow = (if (pressured) timeToPressure.toFloat() else onTime.toFloat().coerceAtMost(pick.route.path.duration + 0.4f))
            .coerceAtLeast(tReady + 0.15f)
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
        // A quarterback catching a throwback has soft hands enough, whatever his card says.
        val recvCatch = if (recv.id == realQb.player.id) max(recv.ratings.catching, 60) else recv.ratings.catching
        val handsEdge = soft((recvCatch - cvr.ballSkills) * 0.0015, 0.025)
        val baseP = when {
            screen -> 0.8
            depth < 6 -> 0.66
            depth < 15 -> 0.52
            depth < 25 -> 0.38
            else -> 0.30
        }
        val trickP = if (tr == null) 0.0 else if (tr.sniffed) -0.08 else 0.06 * (tr.bite - 0.3)
        // Defenders who've seen this exact play all day jump the route.
        val jump = ctx.familiarity.coerceAtLeast(0.0)
        val pComplete = (baseP + 0.075 + soft(pick.open * 0.05, 0.06) + accEdge + handsEdge - ctx.conditions.catchPenalty(ctx.offenseIsAway) + trickP - jump * 0.07 -
            RZ_COMP * shortField(ctx))
            .coerceIn(0.05, 0.88)
        val cover = pick.cover
        val pInt = ((0.016 + (if (depth >= 15) 0.02 else 0.0)) * (1.0 - pick.open * 0.22).coerceAtLeast(0.2) *
            (1.0 - soft((qr.decisions - 70) / 100.0, 0.3)) * (0.7 + cover.player.ratings.ballSkills / 160.0) * (if (pressured) 1.6 else 1.0) * (1.0 + jump * 0.8))
            .coerceIn(0.004, 0.15)

        val roll = rng.nextDouble()
        if (roll < pInt) {
            val ret = (rng.nextDouble() * rng.nextDouble() * 40).toInt()
            // Where the interceptor ends up, on his own team's yard line (0 or less = still in his end zone).
            val caughtAt = 100 - (ctx.ballOn + depth)
            val endsAt = caughtAt + ret
            // Picked off in the end zone: he takes a knee unless he can bring it out past the 20.
            val touchback = caughtAt <= 0 && endsAt < GameSim.TOUCHBACK_SPOT
            val pick6 = endsAt >= 100
            val capped = depth.coerceAtMost(100 - ctx.ballOn)
            val text = when {
                pick6 -> "INTERCEPTED by ${cover.player.shortName}... and he takes it back for a TOUCHDOWN!"
                touchback -> "INTERCEPTED in the end zone by ${cover.player.shortName}! Touchback."
                else -> "INTERCEPTED! ${cover.player.shortName} jumps the ${pick.route.def.name.lowercase()}."
            }
            return PlayResult(
                PlayType.INTERCEPTION, capped, text, clockStops = true, durationSeconds = 6,
                anim = if (ctx.withAnimation) animatePass(ctx, off, def, routes, qbPath, pick.route, cover, tThrow, catchPt, PassResult.INTERCEPTED, 0,
                    if (touchback) 0 else ret, man, zones, air, passerKey = qbSlot.key, extra = extra, preBall = preBall, tReady = tReady) else null,
                // Counted from the capped spot, so the game puts the ball exactly where the text says.
                turnoverReturn = if (touchback) 0 else endsAt - (100 - (ctx.ballOn + capped)),
                passerId = qb.id, defenderId = cover.player.id, touchback = touchback,
            )
        }
        if (roll < pInt + pComplete) {
            val rr = recv.ratings
            val dc = ctx.defCall
            var yac = when {
                screen -> 4.0 + gauss() * 5 + (if (dc == DefCall.BLITZ) 9.0 else 0.0) + (if (dc == DefCall.RUN_STUFF) -2.0 else 0.0)
                depth < 6 -> 3.5 + gauss() * 3
                depth < 15 -> 3.8 + gauss() * 3.5
                else -> 4.0 + gauss() * 8
            } + soft((rr.elusiveness + rr.speed - cover.player.ratings.tackling - cover.player.ratings.speed) / 25.0, 1.5)
            if (chance(0.05 + pick.open * 0.02 + (rr.speed - 80) / 400.0)) yac += 10 + rng.nextDouble() * rng.nextDouble() * 60
            if (!dp.man && depth >= 15) yac -= 2
            var total = (depth + yac.coerceAtLeast(0.0) * ctx.conditions.footing).roundToInt()
            // Hook and ladder: the catcher pitches to a teammate running past him.
            var ladder: Route? = null
            var ladderLost = false
            var ladderLoose = false
            if (trick == TrickPlay.HOOK_AND_LADDER) {
                val tLat = tThrow + air + 0.45f
                val trailer = routes.filter { it !== pick.route }.minByOrNull { it.at(tLat).dist(catchPt) }
                    ?.takeIf { it.at(tLat).dist(catchPt) < 9f }
                if (trailer != null) {
                    if (chance(0.07 + (100 - recv.ratings.awareness) / 1000.0)) {
                        ladderLost = chance(0.55)
                        ladderLoose = true
                        total = depth
                    } else {
                        ladder = trailer
                        total = depth + (4 + gauss() * 4 + (tr?.bite ?: 0.0) * 2).roundToInt().coerceAtLeast(0)
                        if (chance(0.10 + 0.05 * (tr?.bite ?: 0.0))) total += 15 + (rng.nextDouble() * 50).toInt()
                    }
                }
            }
            total = clampYards(ctx, total)
            val fumble = chance(0.006 * ctx.conditions.fumbleMult(ctx.offenseIsAway) * ctx.offense.fumbleMult) || ladderLost
            val td = ctx.ballOn + total >= 100
            // Out of bounds only when he can actually get there: a catch in the middle with a short gain can't end at the sideline.
            val sidelineReach = (26.6f - abs(catchPt.x)) <= (total - depth).coerceAtLeast(0) * 1.3f + 4f
            val nearSideline = !fumble && !td && !ladderLoose && chance(
                if (ctx.hurryUp) (if (abs(catchPt.x) > 12) 0.65 else 0.2) else if (abs(catchPt.x) > 15) 0.35 else 0.08,
            ) && sidelineReach
            val oob = nearSideline && !ctx.stayInBounds
            if (nearSideline && ctx.stayInBounds && total > 1) total -= 1
            val ladderName = ladder?.slot?.player?.shortName
            val text = when {
                ladderLost -> "${play.name}: ${recv.shortName} pitches it... it's loose! The defense recovers."
                fumble -> "${recv.shortName} catches it but fumbles! Defense recovers."
                ladderLoose -> "${play.name}: ${recv.shortName}'s pitch hits the turf, but the offense falls on it. $total yards."
                ladderName != null && td -> "${play.name}: ${recv.shortName} catches, laterals to $ladderName... TOUCHDOWN! ${100 - ctx.ballOn} yards."
                ladderName != null -> "${play.name}: ${recv.shortName} catches and pitches to $ladderName, $total yards${if (oob) ", out of bounds" else ""}."
                trick != null && td -> "${play.name}: ${qb.shortName} throws to ${recv.shortName}... TOUCHDOWN! ${100 - ctx.ballOn} yards on the ${trick.label.lowercase()}."
                trick != null && nonQbThrower -> "${play.name}: ${qb.shortName} throws to ${recv.shortName}, $total yard${if (total == 1) "" else "s"}${if (oob) ", out of bounds" else ""}."
                td -> "${play.name}: ${qb.shortName} finds ${recv.shortName}... TOUCHDOWN! ${100 - ctx.ballOn} yards."
                else -> "${play.name}: ${qb.shortName} to ${recv.shortName} on the ${pick.route.def.name.lowercase()}, $total yard${if (total == 1) "" else "s"}${if (oob) ", out of bounds" else ""}."
            }
            return PlayResult(
                if (fumble) PlayType.FUMBLE_LOST else PlayType.PASS_COMPLETE, total, text, clockStops = oob || td || fumble,
                durationSeconds = (6 + total / 8).coerceAtMost(12),
                anim = if (ctx.withAnimation) animatePass(ctx, off, def, routes, qbPath, pick.route, cover, tThrow, catchPt,
                    if (td) PassResult.TOUCHDOWN else if (oob) PassResult.COMPLETE_OOB else PassResult.COMPLETE, total, 0, man, zones, air,
                    passerKey = qbSlot.key, extra = extra, preBall = preBall, tReady = tReady, ladder = ladder,
                    // How open he was decides how close the cover man is at the catch: about a yard on a contested
                    // ball, two or three when he won, more only on a blown coverage.
                    coverSep = if (screen) null else (1.3f + 0.9f * pick.open.toFloat() + (animRng.nextFloat() - 0.5f) * 0.8f).coerceIn(0.7f, 5.5f)) else null,
                bigHit = chance(0.15), ballCarrierId = recv.id, passerId = qb.id, outOfBounds = oob,
                fumbledPlay = if (fumble) PlayType.PASS_COMPLETE else null,
            )
        }
        val why = when {
            pick.open < -0.5 -> "broken up by ${cover.player.shortName}"
            else -> {
                // One roll splits the rest. Drops are mostly the contested ones (a man draped on him or a hit as the
                // ball arrives); a wide-open drop happens, but rarely. The tighter the coverage, the more often the
                // defender gets a hand on it. Real FBS: about one incompletion in eight is a drop, one in four a breakup.
                val u = rng.nextDouble()
                val pDrop = (0.2 - 0.06 * pick.open).coerceIn(0.06, 0.26)
                val pBreakup = (0.24 - 0.12 * pick.open).coerceIn(0.04, 0.36)
                when {
                    u < pDrop -> "dropped by ${recv.shortName}"
                    u < pDrop + pBreakup -> "broken up by ${cover.player.shortName}"
                    else -> "off target"
                }
            }
        }
        passFilm = passFilm?.copy(miss = when {
            why.startsWith("broken") -> PassMiss.BROKEN_UP
            why.startsWith("dropped") -> PassMiss.DROPPED
            else -> PassMiss.OFF_TARGET
        })
        return PlayResult(
            PlayType.INCOMPLETE, 0, "${play.name}: ${qb.shortName} looking for ${recv.shortName}, incomplete, $why.", clockStops = true, durationSeconds = 5,
            anim = if (ctx.withAnimation) animatePass(ctx, off, def, routes, qbPath, pick.route, cover, tThrow, catchPt, PassResult.INCOMPLETE, 0, 0, man, zones, air,
                passerKey = qbSlot.key, extra = extra, preBall = preBall, tReady = tReady, miss = passFilm?.miss,
                // Broken up: he's on the ball. Dropped: he's close and maybe hits him as it arrives. Off target: close enough
                // that the throw had to be perfect.
                coverSep = if (screen) null else when {
                    why.startsWith("broken") -> 0.5f
                    why.startsWith("dropped") -> 0.7f + animRng.nextFloat() * (0.6f + 0.8f * pick.open.toFloat().coerceIn(0f, 2f))
                    else -> 0.9f + animRng.nextFloat() * 1.6f
                }) else null,
            passerId = qb.id,
        )
    }

    private class InStride(val tThrow: Float, val air: Float, val catchPt: Pt, val path: SampledPath)

    /** Hitches, curls and other routes where the receiver stops and turns back to the ball. */
    private fun settles(r: Route): Boolean {
        val w = r.wps
        if (w.isEmpty() || r.def.name in SETTLE_ROUTES) return true
        val leg = w.last() - (if (w.size >= 2) w[w.size - 2] else r.slot.start)
        return (leg.y < -0.2f && r.def.depth > 0) || Motion.len(leg) < 2f
    }

    /**
     * The route as the dots show it: the same waypoints, but a receiver keeps running through the end of a
     * breaking route (a slant keeps crossing, a go keeps going) and eases to a stop on a settling one.
     */
    private fun shownPath(ctx: PlayContext, r: Route, speedScale: Float = 1f, wait: Float = 0f): SampledPath {
        if (r.wps.isEmpty()) return r.path
        val wps = if (settles(r)) {
            // He doesn't freeze when he settles: he turns and works back toward the quarterback a step or two, the way
            // a real receiver comes back to the ball on a hitch, curl or sit.
            val last = r.wps.last()
            val back = last + Motion.norm(Pt(0f, -5f) - last) * 1.4f
            r.wps + Pt(clampX(back.x), back.y)
        } else {
            val last = r.wps.last()
            val dir = Motion.norm(last - (if (r.wps.size >= 2) r.wps[r.wps.size - 2] else r.slot.start))
            val back = endLine(ctx) - ROUTE_END_LINE_GAP
            val on = last + dir * 12f
            if (abs(on.x) > 24.5f && abs(dir.x) > 0.5f) {
                // Running out of room at the sideline: he turns it upfield along the boundary.
                val edge = 24.5f * (if (on.x > 0f) 1f else -1f)
                val k = if (abs(dir.x) > 1e-3f) ((edge - last.x) / dir.x).coerceAtLeast(0f) else 0f
                val at = Pt(edge, min(last.y + dir.y * k, back))
                val up = Pt(edge, min(at.y + 8f, back))
                listOf(at, up).filter { it.dist(last) >= 0.8f }.let { r.wps + it.distinct() }
            } else {
                val ext = Pt(on.x.coerceIn(-25f, 25f), min(on.y, back))
                if (ext.dist(last) >= 1.5f) r.wps + ext else r.wps
            }
        }
        return Motion.follow(r.slot.start, wps, r.slot.player, delay = r.delay + wait, maxTime = 9f + wait, speedScale = speedScale, endSpeed = 0f)
    }

    /**
     * When to throw so the ball meets the receiver in stride at the catch spot the play decided. If he gets there
     * before the quarterback could have thrown, the ball leads him a little further along his route instead
     * (as long as that still fits the result), or he runs the route a touch slower.
     */
    private fun inStride(
        ctx: PlayContext, target: Route, shown: SampledPath, qbPath: SampledPath, simThrow: Float, simAir: Float, simCatch: Pt,
        tReady: Float, maxY: Float,
    ): InStride {
        // A real college throw: a short dart is there in about half a second, a deep ball in about two.
        fun airTo(t: Float, p: Pt) = 0.22f + p.dist(qbPath.at(t)) / 25f
        val qbSet = qbPath.timeNear(qbPath.end, 0.4f) ?: 0f
        val earliest = max(tReady + 0.15f, min(simThrow, max(0.75f, qbSet - 0.15f)))
        val backY = endLine(ctx) - 0.6f
        var firstArrive: Float? = null
        for (scale in listOf(1f, 0.9f, 0.8f, 0.7f)) {
            val path = if (scale == 1f) shown else shownPath(ctx, target, scale)
            val t0 = path.timeNear(simCatch, 0.35f) ?: continue
            if (firstArrive == null) firstArrive = t0
            var tT = t0 - airTo(t0, simCatch)
            tT = t0 - airTo(tT.coerceAtLeast(0f), simCatch)
            if (tT >= earliest) return InStride(tT, t0 - tT, path.at(t0), path)
            var tc = earliest + airTo(earliest, path.at(t0))
            tc = earliest + airTo(earliest, path.at(tc))
            val p = path.at(tc)
            if (abs(p.x) <= 25.8f && p.y <= min(maxY, backY) && p.dist(simCatch) < 9f) return InStride(earliest, tc - earliest, p, path)
        }
        // Still too quick for the throw: he takes a beat before releasing (a back checks for the blitz, a receiver
        // fights a jam), then runs the route at full speed into the ball.
        val t1 = firstArrive
        if (t1 != null) {
            val tc = earliest + airTo(earliest, simCatch)
            val wait = tc - t1 + 0.05f
            // A back or tight end can stay in to block for a long beat first; a wideout only gets held up so long.
            if (wait in 0f..(if (target.slot.label == "WR") 1.3f else 2.3f)) {
                val path = shownPath(ctx, target, wait = wait)
                val t0 = path.timeNear(simCatch, 0.35f)
                if (t0 != null) {
                    val tT = max(earliest, t0 - airTo(earliest, simCatch))
                    val tc = max(t0, tT + 0.3f)
                    return InStride(tT, tc - tT, path.at(tc), path)
                }
            }
        }
        return InStride(simThrow, simAir, simCatch, target.path)
    }

    private enum class PassResult { COMPLETE, COMPLETE_OOB, TOUCHDOWN, INCOMPLETE, INTERCEPTED, THROWN_AWAY }

    /**
     * Who gets home on a sack: any rusher can, the best pass rushers most often (an elite edge rusher gets
     * about a third to two fifths of his team's sacks, like a real All-American).
     */
    private fun pickRusher(rushGroup: List<Slot>, doubled: Int? = null): Slot? {
        if (rushGroup.isEmpty()) return null
        val w = rushGroup.map { s ->
            val pr = (s.player.ratings.passRush - 35).coerceAtLeast(5).toDouble()
            pr * pr * (if (s.label == "DL") 1.0 else 0.7) * (if (s.player.id == doubled) 0.45 else 1.0)
        }
        var r = rng.nextDouble() * w.sum()
        for ((i, s) in rushGroup.withIndex()) {
            r -= w[i]
            if (r <= 0) return s
        }
        return rushGroup.last()
    }

    /** A pass with nobody to throw to (a drawn play whose only route is the thrower's): he holds it, then eats it or throws it away. */
    private fun nobodyOpen(
        ctx: PlayContext, off: List<Slot>, def: List<Slot>, routes: List<Route>, qbSlot: Slot, qbPath: SampledPath, rushGroup: List<Slot>,
        timeToPressure: Double, needed: Double, man: Map<String, String>, zones: Map<String, Pt>,
        extra: Map<String, SampledPath>, preBall: ((Float) -> Pt)?, tReady: Float,
    ): PlayResult {
        val qb = qbSlot.player
        val rusher = pickRusher(rushGroup) ?: def.first()
        if (rushGroup.isNotEmpty() && (timeToPressure < needed + 1.0 || chance(0.4))) {
            val tSack = (min(timeToPressure, needed + 1.0) + 0.35).toFloat().coerceAtLeast(tReady + 0.25f)
            val y = clampYards(ctx, qbPath.at(tSack).y.roundToInt().coerceAtMost(-2) - rng.nextInt(0, 3))
            return PlayResult(
                PlayType.SACK, y, "${ctx.call.play.name}: nobody open. ${qb.shortName} sacked by ${rusher.player.shortName} for a loss of ${-y}.",
                clockStops = false, durationSeconds = 5,
                anim = if (ctx.withAnimation) animateSack(ctx, off, def, routes, qbPath, rusher, tSack, y, man, zones, qbSlot.key, extra, preBall, tReady) else null,
                bigHit = true, ballCarrierId = qb.id, passerId = qb.id, defenderId = rusher.player.id,
            )
        }
        val tThrow = (needed + 0.8).toFloat().coerceAtLeast(tReady + 0.2f)
        val away = Pt(if (qbPath.at(tThrow).x < 0) -28f else 28f, 2f)
        val target = Route(qbSlot, RouteDef("Throwaway", listOf(Pt(0f, 0f)), 1), qbPath)
        return PlayResult(
            PlayType.INCOMPLETE, 0, "${ctx.call.play.name}: nobody open. ${qb.shortName} throws it away.", clockStops = true, durationSeconds = 5,
            anim = if (ctx.withAnimation) animatePass(ctx, off, def, routes, qbPath, target, rusher, tThrow, away, PassResult.THROWN_AWAY, 0, 0, man, zones,
                passerKey = qbSlot.key, extra = extra, preBall = preBall, tReady = tReady) else null,
            passerId = qb.id,
        )
    }

    private fun concat(a: SampledPath, untilT: Float, b: SampledPath): SampledPath {
        val n = ((untilT / a.dt).toInt() + 1).coerceAtLeast(1)
        // If the first path already ended (receiver finished his route), he waits at its end until [untilT].
        val head = if (n <= a.pts.size) a.pts.take(n) else a.pts + List(n - a.pts.size) { a.pts.last() }
        // Resample the second path on the same clock, so the hand-over frame is no faster than any other.
        val tail = List(((b.duration - (n * a.dt - untilT)) / a.dt).toInt().coerceAtLeast(0) + 2) { i -> b.at(n * a.dt - untilT + i * a.dt) }
        return SampledPath(a.dt, head + tail)
    }

    private fun animatePass(
        ctx: PlayContext, off: List<Slot>, def: List<Slot>, routes: List<Route>, qbPath: SampledPath, target: Route, cover: Slot,
        simThrow: Float, simCatchPt: Pt, result: PassResult, totalYards: Int, intReturn: Int,
        man: Map<String, String>, zones: Map<String, Pt>, airTime: Float? = null,
        passerKey: String = Slots.QB, extra: Map<String, SampledPath> = emptyMap(), preBall: ((Float) -> Pt)? = null, tReady: Float = 0f,
        ladder: Route? = null, coverSep: Float? = null, miss: PassMiss? = null,
    ): PlayAnim {
        val simAir = airTime ?: (0.35f + simCatchPt.dist(qbPath.at(simThrow)) / 22f)
        // Drawn like real tracking data: routes keep running past their last break, and the ball is thrown so it
        // meets the receiver in stride (or as he settles on a hitch or curl), not after he's stood waiting for a second.
        // The result is unchanged: same catch spot whenever possible, same end spot, same yards.
        val retime = ladder == null && result != PassResult.THROWN_AWAY && target.wps.isNotEmpty()
        val shown: Map<Route, SampledPath> = routes.associateWith { if (retime || (ladder != null && it !== target && it !== ladder)) shownPath(ctx, it) else it.path }
        val endYards = if (result == PassResult.TOUCHDOWN) (100 - ctx.ballOn) + 2f else totalYards.toFloat()
        val thrown = if (!retime) InStride(simThrow, simAir, simCatchPt, target.path) else inStride(
            ctx, target, shown[target] ?: target.path, qbPath, simThrow, simAir, simCatchPt, tReady,
            maxY = if (result == PassResult.COMPLETE || result == PassResult.COMPLETE_OOB) endYards - 1f else Float.MAX_VALUE,
        )
        val tThrow = thrown.tThrow
        val air = thrown.air
        val catchPt = thrown.catchPt
        val targetPath = thrown.path
        val tCatch = tThrow + air
        // Which way the receiver is moving as the ball gets there (for the catch, the drop and the miss).
        val runDir = Motion.norm(targetPath.at(tCatch) - targetPath.at(tCatch - 0.15f)).let { if (Motion.len(it) < 0.5f) Pt(0f, 1f) else it }
        val backY = endLine(ctx) - 0.3f
        fun onField(p: Pt) = Pt(p.x.coerceIn(-28f, 28f), min(p.y, backY))
        // An off-target throw sails past him, lands behind him or goes too wide: it never hits him in the hands.
        val aimPt = if (result == PassResult.INCOMPLETE && miss == PassMiss.OFF_TARGET) {
            val side = Pt(if (catchPt.x >= 0f) 1f else -1f, 0f)
            val roll = animRng.nextFloat()
            val deep = catchPt.y >= 15f
            onField(when {
                roll < (if (deep) 0.55f else 0.3f) -> catchPt + runDir * (2.5f + animRng.nextFloat() * 2.5f)
                roll < (if (deep) 0.8f else 0.65f) -> catchPt + side * (2.2f + animRng.nextFloat() * 2f)
                else -> catchPt + runDir * -(1.8f + animRng.nextFloat() * 1.5f) + Pt(0f, -0.6f)
            })
        } else catchPt
        // After an incompletion the ball pops off his hands (drop), is knocked away (breakup) or skids on (miss).
        val loosePt = when {
            result != PassResult.INCOMPLETE -> catchPt
            miss == PassMiss.BROKEN_UP -> onField(aimPt + Motion.norm(Pt(-runDir.y, runDir.x) * (if (animRng.nextBoolean()) 1f else -1f) + runDir * -0.5f) * (2f + animRng.nextFloat()))
            miss == PassMiss.OFF_TARGET -> onField(aimPt + Motion.norm(aimPt - qbPath.at(tThrow)) * 1.5f)
            else -> onField(aimPt + runDir * (1.2f + animRng.nextFloat()) + Pt(0f, 0.3f))
        }
        val fixed = mutableMapOf<String, SampledPath>()
        fixed.putAll(extra)
        fixed[passerKey] = qbPath
        var carrierKey = target.slot.key
        var tCarry = tCatch
        val completed = result == PassResult.COMPLETE || result == PassResult.COMPLETE_OOB || result == PassResult.TOUCHDOWN
        var endPt = catchPt
        var tWhistle = tCatch + 0.4f
        var tContact: Float? = null
        var interceptReturn: SampledPath? = null
        val tackledOrOut = result == PassResult.COMPLETE || result == PassResult.COMPLETE_OOB
        for (r in routes) {
            if (r === target && completed) {
                @Suppress("NAME_SHADOWING") val r = Route(r.slot, r.def, targetPath, r.wps, r.delay)
                val endY = if (result == PassResult.TOUCHDOWN) (100 - ctx.ballOn) + 2f else totalYards.toFloat()
                // He carries on the way he was running: his momentum takes him a few yards that way while he turns
                // upfield (a slant keeps crossing, an out keeps heading for the sideline), never back against it.
                val yacLen = (endY - catchPt.y).coerceAtLeast(0f)
                val speedIn = Motion.len((targetPath.at(tCatch) - targetPath.at(tCatch - 0.1f)) * 10f)
                // Short of a few yards he goes down along the line he was running, driven down by the tackle.
                val slope = abs(runDir.x) / max(runDir.y, 0.05f)
                val stopDist = speedIn * speedIn / (2f * Motion.TACKLE_DECEL)
                // Hit at the catch: the tackle stops him within a few yards, so his momentum (not a turn) decides where.
                val hitAtCatch = result == PassResult.COMPLETE && speedIn > 3f && yacLen < stopDist * 1.2f
                val drift = if (hitAtCatch) {
                    val d = max(yacLen, min(stopDist, 3.6f) * 0.85f)
                    runDir.x.sign * min(slope * yacLen, sqrt((d * d - yacLen * yacLen).coerceAtLeast(0f)))
                } else runDir.x.sign * min(slope * yacLen, speedIn * speedIn / (2f * Motion.accel(r.slot.player)))
                var endX = clampX(catchPt.x + drift + (animRng.nextFloat() - 0.5f) * min(2f, yacLen * 0.2f))
                if (result == PassResult.COMPLETE_OOB) endX = 26.6f * (if (catchPt.x == 0f) 1f else catchPt.x.sign)
                endPt = Pt(endX, max(endY, catchPt.y))
                val mid = Pt(clampX((catchPt.x + endX) / 2f + (animRng.nextFloat() - 0.5f) * 3f), (catchPt.y + endPt.y) / 2f)
                val speedAtCatch = Motion.len((r.at(tCatch) - r.at(tCatch - 0.1f)) * 10f)
                if (ladder != null) {
                    // Catcher takes two steps, pitches to the trailer, who takes it the rest of the way.
                    val tLat = tCatch + 0.45f
                    val step = Motion.follow(catchPt, listOf(catchPt + Pt(-catchPt.x.sign * 1.5f, 1f)), r.slot.player, startSpeed = speedAtCatch * 0.4f)
                    fixed[r.slot.key] = concat(r.path, tCatch, step)
                    val latFrom = ladder.at(tLat)
                    val trail = Motion.follow(latFrom, if (endPt.dist(latFrom) > 6f) listOf(lerp(latFrom, endPt, 0.5f), endPt) else listOf(endPt), ladder.slot.player,
                        startSpeed = Motion.len((ladder.at(tLat) - ladder.at(tLat - 0.1f)) * 10f) * 0.8f)
                    val trailed = concat(ladder.path, tLat, trail)
                    val fin = if (tackledOrOut) Motion.finish(trailed, endPt, result == PassResult.COMPLETE_OOB, notBefore = tLat + 0.2f) else null
                    val full = fin?.path ?: trailed
                    fixed[ladder.slot.key] = full
                    carrierKey = ladder.slot.key
                    tCarry = tLat + 0.2f + latFrom.dist(catchPt) / 14f
                    tWhistle = (fin?.tEnd ?: full.timeNear(endPt, 0.1f) ?: full.duration).coerceAtLeast(tCarry + 0.3f)
                    tContact = fin?.tContact?.coerceAtLeast(tCarry)
                    continue
                }
                val yacWps = when {
                    result == PassResult.COMPLETE_OOB -> toSideline(catchPt, endPt.y, endX.sign)
                    endPt.dist(catchPt) > 6f -> listOf(mid, endPt)
                    else -> listOf(endPt)
                }
                // He carries his momentum through the catch: caught in stride, he bends upfield in a curve rather
                // than stopping and turning on a dime.
                val v0 = runDir * (speedAtCatch * 0.9f)
                val yac = if (hitAtCatch) Motion.driveDown(catchPt, endPt, speedAtCatch * 0.95f)
                else if (speedAtCatch > 3f) Motion.carry(catchPt, v0, yacWps, r.slot.player, maxY = max(endPt.y, endLine(ctx) - 0.6f), tackled = result == PassResult.COMPLETE)
                else Motion.follow(catchPt, yacWps, r.slot.player, startSpeed = speedAtCatch * 0.85f)
                val caught = concat(r.path, tCatch, yac)
                // After the catch he runs at full speed into the tackle or through the sideline, not easing to a stop.
                val fin = if (tackledOrOut && endPt.dist(catchPt) > 0.3f) Motion.finish(caught, endPt, result == PassResult.COMPLETE_OOB, notBefore = tCatch + 0.1f) else null
                val full = fin?.path ?: caught
                fixed[r.slot.key] = full
                tWhistle = (fin?.tEnd ?: full.timeNear(endPt, 0.1f) ?: full.duration).coerceAtLeast(tCatch + 0.3f)
                tContact = fin?.tContact?.coerceAtLeast(tCatch)
            } else if (r !== ladder || !completed) {
                fixed[r.slot.key] = if (r === target) targetPath else shown[r] ?: r.path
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
            when {
                k == passerKey || k in extra || (completed && (k == target.slot.key || k == carrierKey)) -> p
                // A receiver whose route is over keeps working (see Choreographer.workOpen) rather than standing still.
                k == target.slot.key -> limit(p, untilFree)
                else -> limit(p, min(untilFree, max(0.6f, p.duration - 0.25f)))
            }
        }
        val ballFrom = qbPath.at(tThrow)
        val catcherPath = if (completed) fixed[target.slot.key] else null
        val carrierPath = if (completed) fixed[carrierKey] else null
        val ball: (Float) -> Pt = { t ->
            when {
                preBall != null && t < tReady -> preBall(t)
                t < 0.2f -> lerp(Pt(0f, -0.7f), off.first { it.key == Slots.QB }.start, t / 0.2f)
                t < tThrow -> qbPath.at(t)
                t < tCatch -> lerp(ballFrom, aimPt, (t - tThrow) / air)
                completed && carrierKey != target.slot.key && t < tCatch + 0.45f -> catcherPath!!.at(t)
                completed && carrierKey != target.slot.key && t < tCarry ->
                    lerp(catcherPath!!.at(tCatch + 0.45f), carrierPath!!.at(tCarry), (t - (tCatch + 0.45f)) / (tCarry - tCatch - 0.45f))
                completed -> carrierPath!!.at(t)
                interceptReturn != null -> interceptReturn.at(t - tCatch)
                result == PassResult.THROWN_AWAY -> catchPt
                else -> lerp(aimPt, loosePt, ((t - tCatch) / 0.4f).coerceAtMost(1f))
            }
        }
        val scene = Scene(
            off = off, def = def, defPlay = ctx.defPlay, fixed = limited, ball = ball, tWhistle = tWhistle, endPt = endPt,
            isRun = false, rushers = ctx.defPlay.rushers.toSet(), man = man, zones = zones,
            tThrow = tThrow, tCatch = tCatch, catchPt = catchPt,
            carrierKey = if (completed) carrierKey else null, tCarry = tCarry,
            interceptorKey = if (result == PassResult.INTERCEPTED) cover.key else null, interceptReturn = interceptReturn,
            coverKey = if (result == PassResult.THROWN_AWAY) null else cover.key,
            noTackle = !completed || result != PassResult.COMPLETE, pushOut = result == PassResult.COMPLETE_OOB,
            coverSep = coverSep, deepZones = deepZoneKeys(ctx), tContact = tContact,
            runReadDelay = if (ctx.call.concept == OffConcept.PLAY_ACTION || ctx.call.concept == OffConcept.TRICK) 0.9f else 0.45f,
            highlightKey = if (completed) carrierKey else target.slot.key,
            passerKey = passerKey,
        )
        return choreo.render(scene, ctx.distance.toFloat(), endLine(ctx))
    }

    private fun animateSack(
        ctx: PlayContext, off: List<Slot>, def: List<Slot>, routes: List<Route>, qbPath: SampledPath, rusher: Slot, tSack: Float, yards: Int,
        man: Map<String, String>, zones: Map<String, Pt>,
        passerKey: String = Slots.QB, extra: Map<String, SampledPath> = emptyMap(), preBall: ((Float) -> Pt)? = null, tReady: Float = 0f,
    ): PlayAnim {
        val qbAt = qbPath.at(tSack)
        val sackPt = Pt(qbAt.x, max(yards.toFloat(), qbAt.y - 1f))
        val qbFinal = concat(qbPath, tSack - 0.2f, Motion.follow(qbPath.at(tSack - 0.2f), listOf(sackPt), off.first { it.key == passerKey }.player, startSpeed = 1f))
        val fixed = mutableMapOf<String, SampledPath>()
        for ((k, p) in extra) fixed[k] = limit(p, tSack + 0.3f)
        fixed[passerKey] = qbFinal
        for (r in routes) fixed[r.slot.key] = limit(r.path, tSack + 0.3f)
        val scene = Scene(
            off = off, def = def, defPlay = ctx.defPlay, fixed = fixed,
            ball = { t ->
                if (preBall != null && t < tReady && t < tSack) preBall(t)
                else if (t < 0.2f) lerp(Pt(0f, -0.7f), off.first { it.key == Slots.QB }.start, t / 0.2f) else qbFinal.at(t)
            },
            tWhistle = tSack + 0.15f, endPt = sackPt, isRun = false, rushers = ctx.defPlay.rushers.toSet(), man = man, zones = zones,
            forcedTackler = rusher.key, highlightKey = passerKey, passerKey = passerKey, deepZones = deepZoneKeys(ctx),
        )
        return choreo.render(scene, ctx.distance.toFloat(), endLine(ctx))
    }

    private fun animateScramble(
        ctx: PlayContext, off: List<Slot>, def: List<Slot>, routes: List<Route>, qbPath: SampledPath, yards: Int, tFlush: Float,
        td: Boolean, oob: Boolean, man: Map<String, String>, zones: Map<String, Pt>,
        passerKey: String = Slots.QB, extra: Map<String, SampledPath> = emptyMap(), preBall: ((Float) -> Pt)? = null, tReady: Float = 0f,
    ): PlayAnim {
        val side = if (animRng.nextBoolean()) -1f else 1f
        val at = qbPath.at(tFlush)
        val escape = Pt(at.x + side * 5f, at.y + 0.5f)
        val endY = if (td) (100 - ctx.ballOn) + 1.5f else yards.toFloat()
        var endX = clampX(escape.x + side * (3f + abs(yards) * 0.3f))
        if (oob) endX = 26.6f * side
        val endPt = Pt(endX, endY)
        val qb = off.first { it.key == passerKey }
        val run = Motion.follow(at, listOf(escape) + (if (oob) toSideline(escape, endY, side) else listOf(endPt)), qb.player, startSpeed = 1f)
        val scrambled = concat(qbPath, tFlush, run)
        val fin = if (td) null else Motion.finish(scrambled, endPt, oob, notBefore = tFlush + 0.2f)
        val qbFull = fin?.path ?: scrambled
        val fixed = mutableMapOf<String, SampledPath>()
        for ((k, p) in extra) fixed[k] = limit(p, tFlush + 0.8f)
        fixed[passerKey] = qbFull
        for (r in routes) fixed[r.slot.key] = limit(r.path, tFlush + 0.8f)
        val tWhistle = fin?.tEnd ?: (qbFull.timeNear(endPt, 0.1f) ?: qbFull.duration)
        val snapTo = off.first { it.key == Slots.QB }.start
        val scene = Scene(
            off = off, def = def, defPlay = ctx.defPlay, fixed = fixed,
            ball = { t ->
                if (preBall != null && t < tReady) preBall(t)
                else if (t < 0.2f) lerp(Pt(0f, -0.7f), snapTo, t / 0.2f) else qbFull.at(t)
            },
            tWhistle = tWhistle, endPt = endPt, isRun = false, rushers = ctx.defPlay.rushers.toSet(), man = man, zones = zones,
            carrierKey = passerKey, tCarry = tFlush, noTackle = td || oob, pushOut = oob, highlightKey = passerKey, passerKey = passerKey,
            deepZones = deepZoneKeys(ctx), tContact = fin?.tContact,
        )
        return choreo.render(scene, ctx.distance.toFloat(), endLine(ctx))
    }

    // ---------- trick plays ----------

    /** How the defense reacts to a trick: [sniffed] = they read it; [bite] > 0 = they over-committed to the fake. */
    private class TrickRead(val sniffed: Boolean, val bite: Double)

    /**
     * Once one receiver has hurt them, a real defense keeps a man's eyes on him (a safety rolled his way, a linebacker
     * walling his crossing route), so the ball spreads to the others. Open-ness taken off for each catch past
     * [KEY_FREE_CATCHES] this game, up to [KEY_MAX]. Keeps 15-catch games as rare as real ones.
     */
    internal fun keyedOn(ctx: PlayContext, recv: Player): Double =
        ((ctx.catchesSoFar(recv.id) - KEY_FREE_CATCHES).coerceAtLeast(0) * KEY_PER_CATCH).coerceAtMost(KEY_MAX)

    private fun readTrick(ctx: PlayContext, trick: TrickPlay, def: List<Slot>): TrickRead {
        val back7 = def.filter { it.label == "LB" || it.label == "S" || it.label == "CB" }
        val aw = if (back7.isEmpty()) 70.0 else back7.map { it.player.ratings.awareness }.average()
        val desperate = ctx.down >= 3 && ctx.distance >= 12
        val pSniff = (0.15 + (aw - 70) / 250.0 + 0.22 * ctx.trickSeen + (ctx.defense.defenseCoach - 60) / 500.0 +
            (if (desperate) 0.08 else 0.0) +
            (if (GamePlanPoint.SNIFF_OUT_SCREENS in ctx.defense.gamePlan && trick == TrickPlay.HOOK_AND_LADDER) 0.1 else 0.0))
            .coerceIn(0.05, 0.85)
        if (chance(pSniff)) return TrickRead(true, -1.4)
        val dc = ctx.defCall
        var bite = when (trick) {
            // Underneath trick: best against soft, deep zones.
            TrickPlay.HOOK_AND_LADDER -> when (dc) {
                DefCall.PREVENT -> 1.0; DefCall.TWO_DEEP -> 0.6; DefCall.BASE_ZONE -> 0.4; DefCall.BLITZ -> -0.2; else -> 0.0
            }
            // Reverses and end-arounds: punish fast-flowing, aggressive fronts.
            TrickPlay.REVERSE, TrickPlay.DOUBLE_REVERSE, TrickPlay.END_AROUND, TrickPlay.STATUE_OF_LIBERTY -> when (dc) {
                DefCall.RUN_STUFF -> 1.6; DefCall.BLITZ -> 1.4; DefCall.GOAL_LINE -> 0.6; DefCall.MAN_PRESS -> 0.7
                DefCall.BASE_ZONE -> 0.3; DefCall.TWO_DEEP -> -0.1; DefCall.PREVENT -> 0.0
            }
            // Fake-the-run tricks: punish defenses selling out against the run.
            else -> when (dc) {
                DefCall.RUN_STUFF -> 1.2; DefCall.BLITZ -> 1.0; DefCall.GOAL_LINE -> 0.8; DefCall.MAN_PRESS -> 0.6
                DefCall.BASE_ZONE -> 0.3; DefCall.TWO_DEEP -> -0.1; DefCall.PREVENT -> -0.9
            }
        }
        if (DefTendency.SAFETY_BITES_RUN in ctx.defense.defTendencies && trick != TrickPlay.HOOK_AND_LADDER) bite += 0.4
        if (trick == TrickPlay.PHILLY_SPECIAL && ctx.ballOn >= 85) bite += 0.3
        return TrickRead(false, bite)
    }

    /** Extra seconds before the ball is ready to throw on a trick pass. */
    private fun trickDelay(t: TrickPlay): Double = when (t) {
        TrickPlay.FLEA_FLICKER -> 1.0
        TrickPlay.HB_PASS -> 0.8
        TrickPlay.WR_PASS -> 1.1
        TrickPlay.DOUBLE_PASS -> 0.9
        TrickPlay.PHILLY_SPECIAL -> 1.1
        else -> 0.0
    }

    /** Backs and receivers can throw a little: they have a feel for it even if it's not on their ratings card. */
    private fun trickThrower(r: com.pocketcoach.engine.model.Ratings) = r.copy(
        shortAccuracy = max(r.shortAccuracy, 55 + (r.awareness - 60) / 3),
        deepAccuracy = max(r.deepAccuracy, 46 + (r.awareness - 60) / 3),
        decisions = max(r.decisions, 55),
    )

    private fun exchangeFumbled(trick: TrickPlay, handlers: List<Player>): Boolean {
        for (i in 0 until trick.exchanges) {
            val h = handlers.getOrNull(i) ?: continue
            if (chance(0.013 * (110 - max(h.ratings.carrying, h.ratings.catching)) / 45.0)) return true
        }
        return false
    }

    private fun slotPlayer(off: List<Slot>, key: String) = off.firstOrNull { it.key == key }?.player

    private fun trickPassHandlers(t: TrickPlay, off: List<Slot>): List<Player> = when (t) {
        TrickPlay.FLEA_FLICKER -> listOfNotNull(slotPlayer(off, Slots.RB), slotPlayer(off, Slots.QB))
        TrickPlay.HB_PASS -> listOfNotNull(slotPlayer(off, Slots.RB))
        TrickPlay.WR_PASS, TrickPlay.DOUBLE_PASS -> listOfNotNull(slotPlayer(off, Slots.X))
        TrickPlay.PHILLY_SPECIAL -> listOfNotNull(slotPlayer(off, Slots.RB), slotPlayer(off, Slots.TE))
        else -> emptyList()
    }

    private fun trickRunHandlers(t: TrickPlay, off: List<Slot>, carrier: Slot): List<Player> = when (t) {
        TrickPlay.DOUBLE_REVERSE -> listOfNotNull(slotPlayer(off, Slots.RB), slotPlayer(off, Slots.X))
        else -> listOf(carrier.player)
    }

    /** Who ends up with the ball on a trick run. */
    private fun trickRunCarrier(t: TrickPlay, rd: RunDef, off: List<Slot>): Slot {
        val receivers = setOf(Slots.X, Slots.Z, Slots.SL, Slots.TE)
        return when (t) {
            TrickPlay.STATUE_OF_LIBERTY -> off.firstOrNull { it.key == rd.carrier && it.key != Slots.QB } ?: off.first { it.key == Slots.RB }
            TrickPlay.DOUBLE_REVERSE -> off.firstOrNull { it.key == rd.carrier && it.key in receivers && it.key != Slots.X } ?: off.firstOrNull { it.key == Slots.Z } ?: off.first { it.key == Slots.RB }
            else -> off.firstOrNull { it.key == rd.carrier && it.key in receivers } ?: off.firstOrNull { it.key == Slots.Z } ?: off.first { it.key == Slots.RB }
        }
    }

    /** The backfield sleight of hand before a trick pass: who moves where and where the ball goes until the thrower has it. */
    private class TrickSetup(val passerPath: SampledPath, val extra: Map<String, SampledPath>, val ball: (Float) -> Pt, val tReady: Float)

    private fun trickPassSetup(ctx: PlayContext, off: List<Slot>, trick: TrickPlay, passer: Slot): TrickSetup {
        val qb = off.first { it.key == Slots.QB }
        val rb = off.first { it.key == Slots.RB }
        val center = Pt(0f, -0.7f)
        val under = qb.start.y > -2f
        val f = if (ctx.call.flipped) -1f else 1f
        val snapToQb: (Float) -> Pt = { t -> lerp(center, qb.start, (t / 0.2f).coerceAtMost(1f)) }
        fun sgn(x: Float, fallback: Float) = if (x == 0f) fallback else x.sign
        return when (trick) {
            TrickPlay.FLEA_FLICKER -> {
                val mesh = Pt((qb.start.x + rb.start.x) / 2f + 0.6f * f, if (under) qb.start.y - 1.6f else qb.start.y + 0.3f)
                val rbPath = Motion.follow(rb.start, listOf(mesh, Pt(mesh.x + 0.8f * f, -1.4f), Pt(mesh.x + 0.6f * f, -2.0f)), rb.player, delay = 0.1f)
                val qbPath = Motion.follow(qb.start, listOf(mesh, Pt(0f, -7.5f)), qb.player, delay = 0.15f, speedScale = 0.62f)
                val tHand = rbPath.timeNear(mesh, 0.6f) ?: 0.6f
                val tPitch = rbPath.duration.coerceAtLeast(tHand + 0.5f)
                val tReady = tPitch + 0.35f
                TrickSetup(qbPath, mapOf(Slots.RB to limit(rbPath, tPitch + 0.2f)), { t ->
                    when {
                        t < 0.2f -> snapToQb(t)
                        t < tHand -> qbPath.at(t)
                        t < tPitch -> rbPath.at(t)
                        else -> lerp(rbPath.at(tPitch), qbPath.at(tReady), ((t - tPitch) / 0.35f).coerceAtMost(1f))
                    }
                }, tReady)
            }
            TrickPlay.HB_PASS -> {
                val side = f
                val qbPath = Motion.follow(qb.start, listOf(Pt(side * 0.8f, qb.start.y - 0.6f), Pt(-side * 1.5f, qb.start.y - 1.5f)), qb.player, delay = 0.15f, speedScale = 0.7f)
                val rbPath = Motion.follow(rb.start, listOf(Pt(side * 4f, rb.start.y + 0.5f), Pt(side * 8f, -3.5f), Pt(side * 8.5f, -4.3f)), passer.player, delay = 0.1f)
                val tToss = 0.45f
                TrickSetup(rbPath, mapOf(Slots.QB to qbPath), { t ->
                    when {
                        t < 0.2f -> snapToQb(t)
                        t < tToss -> qbPath.at(t)
                        else -> lerp(qbPath.at(tToss), rbPath.at(tToss + 0.3f), ((t - tToss) / 0.3f).coerceAtMost(1f))
                    }
                }, tToss + 0.3f)
            }
            TrickPlay.WR_PASS -> {
                val xs = passer.start
                val toward = -sgn(xs.x, f)
                val hand = Pt(-toward * 1.0f, qb.start.y - 1.0f)
                val xPath = Motion.follow(xs, listOf(Pt(xs.x * 0.5f, qb.start.y + 0.5f), hand, Pt(toward * 6f, qb.start.y - 1.2f), Pt(toward * 7f, qb.start.y - 2.2f)), passer.player)
                val tHand = xPath.timeNear(hand, 0.9f) ?: 1.2f
                val qbPath = Motion.follow(qb.start, listOf(Pt(-toward * 0.7f, qb.start.y - 0.5f), Pt(-toward * 3f, qb.start.y - 1.5f)), qb.player, delay = (tHand - 0.2f).coerceAtLeast(0.2f), speedScale = 0.6f)
                TrickSetup(xPath, mapOf(Slots.QB to qbPath), { t ->
                    when {
                        t < 0.2f -> snapToQb(t)
                        t < tHand -> qbPath.at(t)
                        else -> xPath.at(t)
                    }
                }, tHand)
            }
            TrickPlay.DOUBLE_PASS -> {
                val xs = passer.start
                val catchAt = Pt(xs.x * 0.7f, qb.start.y - 0.8f)
                val xPath = Motion.follow(xs, listOf(Pt(xs.x * 0.8f, -2.5f), catchAt), passer.player)
                val qbPath = Motion.follow(qb.start, listOf(Pt(qb.start.x, qb.start.y - 0.6f)), qb.player, delay = 0.15f, speedScale = 0.6f)
                val tLat = 0.75f
                val air = 0.3f + qbPath.at(tLat).dist(catchAt) / 20f
                val tReady = tLat + air
                TrickSetup(xPath, mapOf(Slots.QB to qbPath), { t ->
                    when {
                        t < 0.2f -> snapToQb(t)
                        t < tLat -> qbPath.at(t)
                        else -> lerp(qbPath.at(tLat), xPath.at(tReady), ((t - tLat) / air).coerceAtMost(1f))
                    }
                }, tReady)
            }
            TrickPlay.PHILLY_SPECIAL -> {
                val te = passer.start
                val toward = sgn(te.x, f)
                val meet = Pt(toward * 3.5f, rb.start.y + 0.3f)
                val rbPath = Motion.follow(rb.start, listOf(meet, Pt(toward * 5f, rb.start.y + 0.8f)), rb.player, delay = 0.25f, speedScale = 0.8f)
                val tePath = Motion.follow(te, listOf(Pt(te.x * 0.8f, -2.5f), meet, Pt(-toward * 4f, rb.start.y - 0.5f), Pt(-toward * 5f, rb.start.y - 1.3f)), passer.player, delay = 0.1f)
                val tPitch = tePath.timeNear(meet, 1.0f) ?: 1.1f
                val tReady = tPitch + 0.25f
                TrickSetup(tePath, mapOf(Slots.RB to limit(rbPath, tReady + 0.3f)), { t ->
                    when {
                        t < 0.3f -> lerp(center, rb.start, t / 0.3f)
                        t < tPitch -> rbPath.at(t)
                        else -> lerp(rbPath.at(tPitch), tePath.at(tReady), ((t - tPitch) / 0.25f).coerceAtMost(1f))
                    }
                }, tReady)
            }
            else -> TrickSetup(qbDropPath(ctx, qb), emptyMap(), { t -> snapToQb(t) }, 0f)
        }
    }

    /** Reverses, end-arounds and the Statue of Liberty: every handoff drawn, the ball following it. */
    private fun animateTrickRun(
        ctx: PlayContext, off: List<Slot>, def: List<Slot>, carrier: Slot, trick: TrickPlay, holeX: Float, yards: Int, td: Boolean, oob: Boolean,
    ): PlayAnim {
        val play = ctx.call.play
        val qb = off.first { it.key == Slots.QB }
        val rb = off.first { it.key == Slots.RB }
        val side = if (holeX == 0f) 1f else holeX.sign
        val under = qb.start.y > -2f
        val center = Pt(0f, -0.7f)
        val endY = if (td) (100 - ctx.ballOn) + 1.5f else yards.toFloat()
        var endX = clampX(holeX * 1.2f + (if (yards > 8) side * min(yards * 0.3f, 10f) else 0f) + (animRng.nextFloat() - 0.5f) * 3f)
        if (oob) endX = 26.6f * side
        val endPt = Pt(endX, endY)
        val holePt = Pt(holeX, 0.5f)
        val tail = if (oob) toSideline(holePt, endY, side) else (if (endY > 4f) listOf(Pt(clampX(holeX * 1.1f), min(endY, 4f))) else emptyList()) + endPt
        val fixed = mutableMapOf<String, SampledPath>()
        val until = mutableMapOf<String, Float>()
        val mesh = Pt((qb.start.x + rb.start.x) / 2f - side * 0.6f, if (under) qb.start.y - 1.6f else qb.start.y + 0.3f)
        // Ball handlers in order with the time each one takes it.
        val handoffs = mutableListOf<Pair<SampledPath, Float>>()
        val qbPath: SampledPath
        val carrierPath: SampledPath
        when (trick) {
            TrickPlay.REVERSE, TrickPlay.DOUBLE_REVERSE -> {
                qbPath = Motion.follow(qb.start, listOf(mesh, Pt(side * 3f, mesh.y - 0.8f)), qb.player, delay = 0.15f, speedScale = 0.7f)
                val ex1 = Pt(-side * 3.5f, -3.8f)
                val rbPath = Motion.follow(rb.start, listOf(mesh, ex1), rb.player, delay = 0.1f, speedScale = 0.75f)
                val tHand = rbPath.timeNear(mesh, 0.6f) ?: 0.6f
                handoffs += qbPath to 0.2f
                handoffs += rbPath to tHand
                fixed[Slots.RB] = rbPath
                if (trick == TrickPlay.DOUBLE_REVERSE) {
                    // First receiver comes from the flow side, second from the other side.
                    val first = off.firstOrNull { it.key == Slots.X && it !== carrier } ?: off.first { it.key == Slots.SL }
                    val ex2 = Pt(side * 4f, -4.5f)
                    val firstPath = Motion.follow(first.start, listOf(Pt(first.start.x * 0.5f, -2.5f), ex1, ex2), first.player)
                    val t1 = firstPath.timeNear(ex1, 1.0f) ?: 1.8f
                    val t2 = firstPath.timeNear(ex2, 1.0f) ?: 2.8f
                    val probe = Motion.follow(carrier.start, listOf(Pt(carrier.start.x * 0.5f, -2.5f), ex2), carrier.player)
                    val wait = ((t2 - (probe.timeNear(ex2, 1.0f) ?: 2f))).coerceAtLeast(0f)
                    carrierPath = Motion.follow(carrier.start, listOf(Pt(carrier.start.x * 0.5f, -2.5f), ex2, holePt) + tail, carrier.player, delay = wait)
                    fixed[first.key] = firstPath
                    until[first.key] = t2 + 0.3f
                    until[Slots.RB] = t1 + 0.3f
                    handoffs += firstPath to t1
                    handoffs += carrierPath to (carrierPath.timeNear(ex2, 1.0f) ?: t2)
                } else {
                    carrierPath = Motion.follow(carrier.start, listOf(Pt(carrier.start.x * 0.5f, -2.5f), ex1, holePt) + tail, carrier.player, delay = 0.1f)
                    val tEx = carrierPath.timeNear(ex1, 1.0f) ?: 1.8f
                    until[Slots.RB] = tEx + 0.3f
                    handoffs += carrierPath to tEx
                }
            }
            TrickPlay.END_AROUND -> {
                val hand = Pt(-side * 1.0f, qb.start.y - 1.0f)
                carrierPath = Motion.follow(carrier.start, listOf(Pt(carrier.start.x * 0.5f, qb.start.y + 0.5f), hand, Pt(side * 4f, qb.start.y + 0.3f), holePt) + tail, carrier.player)
                val tHand = carrierPath.timeNear(hand, 0.9f) ?: 1.2f
                qbPath = Motion.follow(qb.start, listOf(Pt(-side * 0.5f, qb.start.y - 0.4f), Pt(-side * 3f, qb.start.y - 1.2f)), qb.player, delay = (tHand - 0.1f).coerceAtLeast(0.2f), speedScale = 0.6f)
                fixed[Slots.RB] = Motion.follow(rb.start, listOf(Pt(-side * 2f, rb.start.y + 1.5f), Pt(-side * 3f, 0f)), rb.player, delay = 0.2f)
                until[Slots.RB] = 1.5f
                handoffs += qbPath to 0.2f
                handoffs += carrierPath to tHand
            }
            else -> { // Statue of Liberty
                val drop = Pt(qb.start.x, qb.start.y - (if (under) 3.0f else 1.5f))
                qbPath = Motion.follow(qb.start, listOf(drop), qb.player, delay = 0.12f, speedScale = 0.62f)
                val behind = Pt(drop.x - side * 0.4f, drop.y - 0.6f)
                carrierPath = Motion.follow(carrier.start, listOf(behind, Pt(side * 3f, drop.y + 0.5f), holePt) + tail, carrier.player, delay = 0.5f)
                val tHand = (carrierPath.timeNear(behind, 0.7f) ?: 1.2f).coerceAtLeast(qbPath.duration)
                handoffs += qbPath to 0.2f
                handoffs += carrierPath to tHand
            }
        }
        fixed[Slots.QB] = qbPath
        var tContact: Float? = null
        var carried = carrierPath
        var tEnd: Float? = null
        if (!td) {
            val f = Motion.finish(carrierPath, endPt, oob, notBefore = handoffs.last().second + 0.2f)
            carried = f.path; tContact = f.tContact; tEnd = f.tEnd
            val last = handoffs.removeAt(handoffs.lastIndex)
            handoffs += carried to last.second
        }
        fixed[carrier.key] = carried
        for ((k, r) in play.routes) {
            val s = off.firstOrNull { it.key == k } ?: continue
            if (fixed.containsKey(k)) continue
            fixed[k] = Motion.follow(s.start, routePoints(r, s.start, ctx.call.flipped).drop(1).map { Pt(clampX(it.x), it.y) }, s.player, delay = 0.1f)
            until[k] = 1.6f
        }
        val tCarry = handoffs.last().second
        val tWhistle = (tEnd ?: carrierPath.timeNear(endPt, 0.1f) ?: carrierPath.duration).coerceAtLeast(tCarry + 0.8f)
        val ball: (Float) -> Pt = { t ->
            if (t < 0.2f) lerp(center, qb.start, t / 0.2f)
            else handoffs.last { it.second <= t || it === handoffs.first() }.first.at(t)
        }
        val scene = Scene(
            off = off, def = def, defPlay = ctx.defPlay, fixed = fixed.mapValues { (k, p) -> limit(p, until[k]) },
            ball = ball, tWhistle = tWhistle, endPt = endPt, isRun = true, holeX = -holeX * 0.5f,
            rushers = ctx.defPlay.rushers.toSet(), man = manFor(ctx, def, receiversOf(off)), zones = zonesFor(ctx, off),
            carrierKey = carrier.key, tCarry = tCarry, noTackle = td || oob, pushOut = oob, runReadDelay = 0.3f, highlightKey = carrier.key,
            deepZones = deepZoneKeys(ctx), tContact = tContact,
        )
        return choreo.render(scene, ctx.distance.toFloat(), endLine(ctx))
    }

    /** Pre-snap picture without running the play, for the call screen. */
    fun preSnapPicture(ctx: PlayContext, look: DefLook): List<Triple<String, Boolean, Pt>> {
        val off = offenseSlots(ctx)
        val def = defenseSlots(ctx, look, off)
        return off.map { Triple(it.label, true, it.start) } + def.map { Triple(it.label, false, it.start) }
    }

    @Suppress("unused")
    private fun clamp01(f: Float) = min(1f, max(0f, f))

    companion object {
        /** How much passRush a doubled rusher loses (a guard sliding over plus a chip from the back). */
        const val DOUBLED_RUSH = 9
        /** Sack chance once the rush gets home before the throw (FBS teams are sacked on about 6% of dropbacks). */
        const val SACK_BASE = 0.19
        const val SACK_MIN = 0.08
        const val SACK_MAX = 0.30
        /** Seconds before a quick hot route is thrown. */
        const val HOT_TIME = 1.7
        /** Catches a receiver gets before the defense starts keying on him, open-ness off per catch after that, and its cap. */
        const val KEY_FREE_CATCHES = 2
        const val KEY_PER_CATCH = 0.15
        const val KEY_MAX = 1.0
        /**
         * How much a quarterback's eyes lean toward his better players, per 10 overall points above the average of
         * the receivers on the play: offenses are built to get their best receiver the ball.
         */
        const val TALENT_PREF = 0.4
        /** How far inside the end line (the back of the end zone) a route runner stays. */
        const val ROUTE_END_LINE_GAP = 1.0f
        private val SETTLE_ROUTES = setOf("Hitch", "Stick", "Curl", "Comeback", "Sit")
        /**
         * The short field near the goal line (see [shortField]), at its fullest: a run's average gain drops this many
         * yards and a throw's completion chance this much. Set so about 62% of red zone trips end in a touchdown and
         * 84% score, like real FBS (2024: 62.1% and 83.9%); before, the sim scored touchdowns on about 70%.
         */
        const val RZ_RUN = 2.0
        const val RZ_COMP = 0.24
    }
}
