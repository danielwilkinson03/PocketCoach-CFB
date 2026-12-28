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
    /** The defender who made the tackle on the field, for player stats. Null when nobody did (touchdown, out of bounds alone). */
    val tacklerId: Int? = null,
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
) {
    /** The pass matchups of the snap being resolved (target, cover man, rush), for [SnapFilm]. */
    private var passFilm: SnapFilm? = null
    /** How much of the rating gaps counts on this snap (see [SnapEngine.squeeze]). */
    private var squeeze = 0f

    private fun chance(p: Double) = rng.nextDouble() < p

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
        // Backed up on the goal line nobody lines up behind the end zone.
        val back = endLine(ctx) - 1f
        return if (slots.none { it.start.y > back }) slots else slots.map { if (it.start.y > back) Slot(it.key, it.label, it.player, Pt(it.start.x, back), false) else it }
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
        return ctx.defPlay.zones.keys.associateWith { k -> ctx.defPlay.zoneAt(k, str)!!.let { Pt(it.x, min(it.y, back)) } }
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
        squeeze = SnapEngine.squeeze(off, def)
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
        Matchups.edge(if (ctx.call.play.trick?.isPass == false) OffConcept.OUTSIDE_RUN else ctx.call.concept, ctx.defCall) * SCHEME_EDGE +
            designEdge(ctx.call.play, ctx.defPlay) * DESIGN_EDGE * (1.0 - 0.25 * ctx.call.play.hot.size).coerceAtLeast(0.0) + planEdge(ctx) - ctx.familiarity * FAMILIAR +
            ctx.preSnapEdge + personnelEdge(ctx)

    /** Who is on the field: a linebacker on a fourth receiver, or a dime back against a fullback (see [DefPackage.mismatchEdge]). */
    private fun personnelEdge(ctx: PlayContext): Double {
        val play = ctx.call.play
        val isPass = play.isPass && play.trick?.isPass != false
        val e = DefPackage.mismatchEdge(play.personnel, packageFor(ctx), isPass, play.concept == OffConcept.PLAY_ACTION || play.playAction)
        return if (isPass) e * 1.3 else e
    }

    /** Yards from the line of scrimmage to the back of the end zone. */
    private fun endLine(ctx: PlayContext) = (110 - ctx.ballOn).toFloat()

    private fun clampYards(ctx: PlayContext, y: Int): Int = y.coerceIn(-ctx.ballOn, 100 - ctx.ballOn)

    private fun clampX(x: Float) = x.coerceIn(-25.8f, 25.8f)

    // ---------- runs ----------

    /** The linemen who pull on a gap run, by design ([s]: +1 = the hole is to the right). */
    private fun pullersFor(design: String, s: Float): Set<String> {
        val backGuard = if (s > 0f) Slots.LG else Slots.RG
        val backTackle = if (s > 0f) Slots.LT else Slots.RT
        return when (design) {
            "power_o", "qb_power", "trap", "inverted_veer" -> setOf(backGuard)
            "counter", "counter_trey", "qb_counter" -> setOf(backGuard, backTackle)
            "dart" -> setOf(backTackle)
            "pin_pull", "buck_sweep" -> setOf(Slots.LG, Slots.RG)
            "crack_toss" -> setOf(if (s > 0f) Slots.RT else Slots.LT)
            else -> emptySet()
        }
    }

    private fun run(ctx: PlayContext, off: List<Slot>, def: List<Slot>): PlayResult {
        val play = ctx.call.play
        val rd = play.run!!
        val qb = off.first { it.key == Slots.QB }
        val trick = play.trick?.takeIf { !it.isPass }
        val tr = trick?.let { readTrick(ctx, it, def) }
        val flipSign = if (ctx.call.flipped) -1f else 1f
        val trickCarrier: Slot? = trick?.let { t -> trickRunCarrier(t, rd, off) }
        // Reverses and end-arounds finish on the side away from where the receiver lined up.
        val holeX = if (trickCarrier != null && trick != TrickPlay.STATUE_OF_LIBERTY) {
            -(if (trickCarrier.start.x == 0f) 1f else trickCarrier.start.x.sign) * abs(rd.holeX).coerceIn(6f, 12f)
        } else rd.holeX * flipSign
        val side = if (holeX == 0f) 1f else holeX.sign
        val designed = trickCarrier ?: off.firstOrNull { it.key == rd.carrier } ?: off.first { it.key == Slots.RB }
        val exchange = when {
            trick != null -> Exchange.SCRIPT
            play.design == "speed_option" -> Exchange.PITCH
            designed.key == Slots.QB -> Exchange.KEEP
            rd.scheme == RunScheme.OPTION -> Exchange.READ
            play.design in TOSSES -> Exchange.TOSS
            else -> Exchange.HANDOFF
        }
        val setup = if (trick != null) trickRunSetup(ctx, off, designed, trick, holeX) else null
        val lm = ctx.defense.liveMatchups
        val spy = if (MatchupAdjustment.SPY_QB in lm) def.firstOrNull { it.key == "LB_M" } else null
        // A corner shading inside is soft outside, and a safety rolled over a receiver is late to the run.
        val shade = if (abs(holeX) > 5f && ((side < 0 && DefTendency.LEFT_CB_SHADES_INSIDE in ctx.defense.defTendencies) ||
                (side > 0 && DefTendency.RIGHT_CB_SHADES_INSIDE in ctx.defense.defTendencies))) 0.4 else 0.0
        val doubled = if (MatchupAdjustment.DOUBLE_TOP_RECEIVER in lm) 0.35 else 0.0
        val edge = edgeFor(ctx) + shade + doubled + (tr?.let { 0.5 * it.bite } ?: 0.0)
        val plan = SnapPlan(
            off = off, def = def, isPass = false, goalY = (100 - ctx.ballOn).toFloat(), backY = endLine(ctx),
            rushers = ctx.defPlay.rushers.toSet(), man = manFor(ctx, def, receiversOf(off)), zones = zonesFor(ctx, off), deepZones = deepZoneKeys(ctx),
            category = ctx.defCall,
            routes = play.routes.mapNotNull { (k, r) ->
                val s = off.firstOrNull { it.key == k } ?: return@mapNotNull null
                if (s === designed || setup?.script?.containsKey(k) == true) null else liveRoute(ctx, s, r, 0.1f)
            },
            run = RunPlan(designed.key, holeX, rd.scheme, exchange, pullersFor(play.design, side), push = play.design == "qb_sneak" || play.design == "fb_dive"),
            script = setup?.script ?: emptyMap(), scriptBall = setup?.ball, tScript = setup?.tLive ?: 0f,
            ballLag = if (tr == null) 0.1f else if (tr.sniffed) 0.1f else (0.35f + 0.35f * tr.bite.toFloat()).coerceIn(0.15f, 1f),
            edge = edge.toFloat(), freshness = freshness(ctx),
            blockBonus = if (ctx.silentCount) -2.5f else 0f,
            rushBonus = if (ctx.defPlay.category == DefCall.RUN_STUFF && DefTendency.SOFT_VS_RUN in ctx.defense.defTendencies) -3f else 0f,
            footing = ctx.conditions.footing.toFloat(), getOut = ctx.hurryUp, stayIn = ctx.stayInBounds, spy = spy?.key,
        )
        val raw = SnapEngine(rng).play(plan, ctx.distance.toFloat(), ctx.withAnimation)
        val carrier = raw.carrier ?: designed
        val qbKeeps = carrier.key == Slots.QB
        val yards = clampYards(ctx, raw.y.roundToInt()).let { if (!raw.touchdown && ctx.ballOn + it >= 100) 99 - ctx.ballOn else it }
        val td = raw.touchdown
        val botched = trick != null && exchangeFumbled(trick, trickRunHandlers(trick, off, carrier))
        val cr = carrier.player.ratings
        val fumble = (!td && chance(0.009 * (1.0 + soft((70 - cr.carrying) / 60.0, 0.35)) * (if (ctx.defCall == DefCall.RUN_STUFF) 1.2 else 1.0) *
            ctx.conditions.fumbleMult(ctx.offenseIsAway) * ctx.offense.fumbleMult)) || botched
        val outOfBounds = raw.outOfBounds && !fumble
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
            raw.pitched && yards > 0 -> "${play.name}: ${qb.player.shortName} pitches to $name, $yards yard${if (yards == 1) "" else "s"}${if (outOfBounds) ", out of bounds" else ""}."
            yards < 0 -> "${play.name}: $name stopped for a loss of ${-yards}."
            yards == 0 -> "${play.name}: $name stuffed at the line, no gain."
            exchange == Exchange.READ && qbKeeps -> "${play.name}: ${qb.player.shortName} keeps it for $yards${if (outOfBounds) ", out of bounds" else ""}."
            else -> "${play.name}: $name runs $dir for $yards yard${if (yards == 1) "" else "s"}${if (outOfBounds) ", out of bounds" else ""}."
        }
        return PlayResult(
            type = if (fumble) PlayType.FUMBLE_LOST else PlayType.RUN,
            yards = yards,
            text = text,
            clockStops = outOfBounds || fumble || td,
            durationSeconds = clockFor(raw.seconds),
            anim = raw.anim,
            turnoverReturn = if (fumble) rng.nextInt(0, 6) else 0,
            bigHit = bigHit,
            ballCarrierId = carrier.player.id,
            outOfBounds = outOfBounds,
            fumbledPlay = if (fumble) PlayType.RUN else null,
            tacklerId = raw.tackler?.player?.id,
        )
    }

    /** Game-clock seconds for a snap that lasted [live] seconds: the officials' whistle and spot take a moment. */
    private fun clockFor(live: Float): Int = (live + 1.7f).roundToInt().coerceIn(3, 14)

    private fun freshness(ctx: PlayContext): (Slot) -> Float = { s -> (if (s.offense) ctx.offense else ctx.defense).freshness(s.player).toFloat() }

    /** Defenders playing a deep zone (they carry vertical routes). */
    private fun deepZoneKeys(ctx: PlayContext) = ctx.defPlay.zones.filterValues { it.deep }.keys

    /** A scripted path that only applies until [until]; afterwards the player moves freely. */
    private fun limit(p: SampledPath, until: Float?): SampledPath {
        if (until == null) return p
        return SampledPath(p.dt, p.pts, until)
    }

    // ---------- passes ----------

    private fun liveRoute(ctx: PlayContext, s: Slot, r: RouteDef, delay: Float): LiveRoute {
        // Near the goal line a deep route runs out of field: the receiver settles a yard inside the end line and
        // works along it (a fade ends in the back corner, a post flattens across the back of the end zone).
        val routeBack = endLine(ctx) - ROUTE_END_LINE_GAP
        // A quarterback running a route (Philly Special) first drifts up behind the tackle, then releases.
        val base = if (s.key == Slots.QB) Pt(if (ctx.call.flipped) -3.5f else 3.5f, -1.3f) else s.start
        val pts = (if (s.key == Slots.QB) listOf(base) else emptyList()) +
            routePoints(r, base, ctx.call.flipped).drop(1).map { Pt(clampX(it.x), min(it.y, routeBack)) }
        return SnapEngine.runRoute(s, r, pts.ifEmpty { listOf(Pt(s.start.x, s.start.y + 0.5f)) }, delay, endLine(ctx), squeeze, ctx.conditions.footing.toFloat())
    }

    private fun routesFor(ctx: PlayContext, off: List<Slot>, chipper: String?): List<LiveRoute> {
        return ctx.call.play.routes.mapNotNull { (k, r) ->
            val s = off.firstOrNull { it.key == k } ?: return@mapNotNull null
            val delay = when {
                k == Slots.QB -> 1.0f // Philly Special: the QB slips out after the pitch
                r.depth == 0 && k == Slots.RB -> 0.6f // screens: sell the block first
                r.depth == 0 && (s.label == "TE" || s.label == "FB") -> 0.7f
                else -> 0.1f
            } + (if (k == chipper) 0.5f else 0f)
            liveRoute(ctx, s, r, delay)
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
        var qbSlot = trick?.let { t -> off.firstOrNull { it.key == t.passer } } ?: realQb
        val nonQbThrower = qbSlot !== realQb
        val lineup = if (!nonQbThrower) off else {
            val s = qbSlot
            val thrower = Slot(s.key, s.label, s.player.copy(ratings = trickThrower(s.player.ratings)), s.start, true)
            qbSlot = thrower
            off.map { if (it === s) thrower else it }
        }
        val qb = qbSlot.player
        val qr = qb.ratings

        // Matchup adjustments (see [MatchupAdjustment]).
        val dm = ctx.defense.liveMatchups
        val om = ctx.offense.liveMatchups
        val star = if (MatchupAdjustment.DOUBLE_TOP_RECEIVER in dm || MatchupAdjustment.SHADOW_TOP_RECEIVER in dm || MatchupAdjustment.FEED_TOP_RECEIVER in om)
            MatchupAdjustment.topReceiver(ctx.offense) else null
        val feed = MatchupAdjustment.FEED_TOP_RECEIVER in om && star != null
        val spy = if (MatchupAdjustment.SPY_QB in dm) (def.firstOrNull { it.key == "LB_M" } ?: def.firstOrNull { it.label == "LB" }) else null
        // A spy who would have rushed stays home (unless that leaves fewer than three rushers); otherwise he leaves his zone.
        val spyFromRush = spy != null && spy.key in dp.rushers && dp.rushers.size >= 4
        val liveSpy = spy?.takeIf { spyFromRush || it.key !in dp.rushers }
        val doubled = if (MatchupAdjustment.DOUBLE_TOP_RUSHER in om) MatchupAdjustment.topRusher(ctx.defense)?.id else null
        // Chipping the rusher: the back (or else the tight end) helps first and releases late.
        val chipper = if (doubled != null) listOf(Slots.RB, Slots.TE).firstOrNull { it in play.routes } else null

        val routes = routesFor(ctx, lineup, chipper).filter { it.slot.key != qbSlot.key }
        // Nobody is assigned to cover the quarterback on a throwback, unless the defense saw it coming.
        val man = manFor(ctx, def, routes.map { it.slot }.filter { it.key != Slots.QB || tr?.sniffed == true })
        val setup = if (trick != null && trick != TrickPlay.HOOK_AND_LADDER) trickPassSetup(ctx, lineup, trick, qbSlot) else null
        val tReady = setup?.tReady ?: 0f
        if (trick != null && exchangeFumbled(trick, trickPassHandlers(trick, off))) return botchedTrickPass(ctx, lineup, def, qbSlot, setup, routes, man)

        val starKey = star?.let { s -> routes.firstOrNull { it.slot.player.id == s.id }?.slot?.key }
        val bracketer = if (MatchupAdjustment.DOUBLE_TOP_RECEIVER in dm && starKey != null) {
            val sx = routes.first { it.slot.key == starKey }.slot.start.x
            def.filter { it.label == "S" && it.key !in dp.rushers && it.key != liveSpy?.key }.minByOrNull { abs(it.start.x - sx) - it.start.y * 0.5f }?.key
        } else null
        val reads = (if (feed && starKey != null) listOf(starKey) else emptyList()) + play.reads
        val meanOvr = if (routes.isEmpty()) 0.0 else routes.map { it.slot.player.overall }.average()
        val fake = when {
            tr != null -> if (tr.sniffed) 0f else (0.5 + 0.45 * tr.bite).coerceIn(0.1, 1.4).toFloat()
            c != OffConcept.PLAY_ACTION && !play.playAction -> 0f
            else -> when (ctx.defCall) {
                DefCall.RUN_STUFF -> 0.95f; DefCall.GOAL_LINE -> 0.8f; DefCall.PREVENT -> 0.15f; DefCall.TWO_DEEP -> 0.45f; DefCall.BLITZ -> 0.5f
                else -> 0.6f
            }
        }
        // Rattled: a loud road crowd gets into a less aware quarterback's head.
        val rattled = if (ctx.offenseIsAway) ctx.hostileCrowd * (100 - qr.awareness) / 100.0 * 10.0 else 0.0
        val plan = SnapPlan(
            off = lineup, def = def, isPass = true, goalY = (100 - ctx.ballOn).toFloat(), backY = endLine(ctx),
            rushers = dp.rushers.filter { it != liveSpy?.key }.toSet(), man = man - setOfNotNull(liveSpy?.key), zones = zonesFor(ctx, off), deepZones = deepZoneKeys(ctx),
            category = ctx.defCall, matchZone = dp.id == "c4" || dp.id == "c3_match",
            routes = routes, reads = if (screen) routes.filter { it.def.depth == 0 }.map { it.slot.key }.ifEmpty { reads } else reads.distinct(),
            passer = qbSlot.key, passerPath = setup?.passerPath ?: qbDropPath(ctx, qbSlot), tReady = tReady, screen = screen, hot = play.hot,
            oneRead = nonQbThrower, fake = fake,
            script = setup?.extra ?: emptyMap(), scriptBall = setup?.ball, tScript = tReady,
            edge = (edgeFor(ctx) + (tr?.let { 0.45 * it.bite } ?: 0.0)).toFloat(), freshness = freshness(ctx),
            blockBonus = ((if (c == OffConcept.PLAY_ACTION || play.playAction || tr != null) 3.0 else 0.0) - (if (ctx.silentCount) 3.0 else 0.0) +
                // After a hard count the rush has to wait on the ball instead of timing the snap.
                (if (ctx.hardCount) 1.5 else 0.0)).toFloat(),
            // A roaring home crowd gets its pass rush off the ball first.
            rushBonus = (if (ctx.offenseIsAway) ctx.hostileCrowd * 3.0 else 0.0).toFloat(),
            doubledRusher = doubled?.let { id -> def.firstOrNull { it.player.id == id }?.key },
            spy = liveSpy?.key, bracketer = bracketer, bracketed = starKey,
            keyedOn = { s -> keyedOn(ctx, s.player).toFloat() * 0.9f },
            preferred = { s -> ((s.player.overall - meanOvr) / 10.0 * TALENT_PREF).toFloat() + (if (feed && s.key == starKey) 0.7f else 0f) },
            accuracyLoss = { depth -> (ctx.conditions.accuracyPenalty(depth) + rattled).toFloat() },
            catchLoss = ctx.conditions.catchPenalty(ctx.offenseIsAway).toFloat(), footing = ctx.conditions.footing.toFloat(),
            getOut = ctx.hurryUp, stayIn = ctx.stayInBounds,
            biters = if (DefTendency.SAFETY_BITES_RUN in ctx.defense.defTendencies) setOf("FS", "SS") else emptySet(),
            shaders = setOfNotNull("CB_L".takeIf { DefTendency.LEFT_CB_SHADES_INSIDE in ctx.defense.defTendencies }, "CB_R".takeIf { DefTendency.RIGHT_CB_SHADES_INSIDE in ctx.defense.defTendencies }),
            ladder = trick == TrickPlay.HOOK_AND_LADDER,
        )
        val raw = SnapEngine(rng).play(plan, ctx.distance.toFloat(), ctx.withAnimation)
        fun yardsAt(y: Float) = clampYards(ctx, y.roundToInt()).let { if (!raw.touchdown && ctx.ballOn + it >= 100) 99 - ctx.ballOn else it }
        val seconds = clockFor(raw.seconds)
        val target = raw.target
        val cover = raw.cover
        val route = routes.firstOrNull { it.slot === target }?.def?.name?.lowercase() ?: "throw"
        val rushIds = def.filter { it.key in plan.rushers }.map { it.player.id }
        passFilm = SnapFilm(
            emptyList(), emptyList(), targetId = target?.player?.id, coverId = (cover ?: man.entries.firstOrNull { it.value == target?.key }?.let { e -> def.first { it.key == e.key } })?.player?.id,
            rushers = rushIds, pressured = raw.pressured, rusherId = (raw.sacker ?: raw.rusher)?.player?.id ?: rushIds.firstOrNull(), miss = raw.miss,
        )
        fun yd(n: Int) = "$n yard${if (n == 1) "" else "s"}"
        return when (raw.end) {
            SnapEnd.SACK -> {
                val y = yardsAt(raw.y).coerceAtMost(-1).coerceAtLeast(-ctx.ballOn)
                val who = (raw.sacker ?: raw.rusher)?.player ?: def.first().player
                val strip = chance(0.08 * ctx.conditions.fumbleMult(ctx.offenseIsAway))
                PlayResult(
                    if (strip) PlayType.FUMBLE_LOST else PlayType.SACK, y,
                    if (strip) "${who.shortName} strip-sacks ${qb.shortName}! Defense recovers." else "${qb.shortName} sacked by ${who.shortName} for a loss of ${-y}.",
                    clockStops = strip, durationSeconds = seconds, anim = raw.anim, bigHit = true, ballCarrierId = qb.id, passerId = qb.id, defenderId = who.id,
                    fumbledPlay = if (strip) PlayType.SACK else null,
                )
            }
            SnapEnd.SCRAMBLE, SnapEnd.RUN -> {
                val y = yardsAt(raw.y)
                val text = if (raw.touchdown) "${qb.shortName} escapes and scrambles in for a TOUCHDOWN!" else "${qb.shortName} takes off and scrambles for $y${if (raw.outOfBounds) " and steps out" else ""}."
                PlayResult(
                    PlayType.SCRAMBLE, y, text, clockStops = raw.outOfBounds || raw.touchdown, durationSeconds = seconds, anim = raw.anim,
                    ballCarrierId = qb.id, passerId = qb.id, outOfBounds = raw.outOfBounds, tacklerId = raw.tackler?.player?.id,
                )
            }
            SnapEnd.INTERCEPTED -> {
                val who = cover!!.player
                val depth = raw.y.roundToInt()
                val ret = raw.returned.roundToInt().coerceAtLeast(0)
                // Where the interceptor ends up, on his own team's yard line.
                val caughtAt = 100 - (ctx.ballOn + depth)
                val pick6 = raw.touchdown
                val endsAt = if (pick6) 100 else (caughtAt + ret).coerceIn(1, 99)
                val capped = depth.coerceIn(-ctx.ballOn, 100 - ctx.ballOn)
                val text = when {
                    pick6 -> "INTERCEPTED by ${who.shortName}... and he takes it back for a TOUCHDOWN!"
                    raw.touchback -> "INTERCEPTED in the end zone by ${who.shortName}! Touchback."
                    else -> "INTERCEPTED! ${who.shortName} jumps the $route."
                }
                PlayResult(
                    PlayType.INTERCEPTION, capped, text, clockStops = true, durationSeconds = seconds, anim = raw.anim,
                    // Counted from the capped spot, so the game puts the ball exactly where the text says.
                    turnoverReturn = if (raw.touchback) 0 else endsAt - (100 - (ctx.ballOn + capped)),
                    passerId = qb.id, defenderId = who.id, touchback = raw.touchback,
                )
            }
            SnapEnd.INCOMPLETE -> {
                val why = when (raw.miss) {
                    PassMiss.THROWN_AWAY -> null
                    PassMiss.BROKEN_UP -> "broken up by ${cover?.player?.shortName ?: "the defense"}"
                    PassMiss.DROPPED -> "dropped by ${target?.player?.shortName}"
                    else -> "off target"
                }
                val text = when {
                    target == null -> "${play.name}: nobody open. ${qb.shortName} throws it away."
                    why == null -> if (raw.pressured) "Pressure! ${qb.shortName} throws it away." else "${play.name}: nobody open. ${qb.shortName} throws it away."
                    else -> "${play.name}: ${qb.shortName} looking for ${target.player.shortName}, incomplete, $why."
                }
                PlayResult(PlayType.INCOMPLETE, 0, text, clockStops = true, durationSeconds = seconds, anim = raw.anim, passerId = qb.id)
            }
            SnapEnd.COMPLETE, SnapEnd.LADDER_LOOSE -> {
                val recv = target!!.player
                val total = yardsAt(raw.y)
                val td = raw.touchdown
                val loose = raw.end == SnapEnd.LADDER_LOOSE
                val ladderLost = loose && chance(0.55)
                val fumble = !td && chance(0.006 * ctx.conditions.fumbleMult(ctx.offenseIsAway) * ctx.offense.fumbleMult) || ladderLost
                val oob = raw.outOfBounds && !fumble
                val out = if (oob) ", out of bounds" else ""
                val ladderName = raw.laddered?.player?.shortName
                val text = when {
                    ladderLost -> "${play.name}: ${recv.shortName} pitches it... it's loose! The defense recovers."
                    fumble -> "${recv.shortName} catches it but fumbles! Defense recovers."
                    loose -> "${play.name}: ${recv.shortName}'s pitch hits the turf, but the offense falls on it. $total yards."
                    ladderName != null && td -> "${play.name}: ${recv.shortName} catches, laterals to $ladderName... TOUCHDOWN! ${100 - ctx.ballOn} yards."
                    ladderName != null -> "${play.name}: ${recv.shortName} catches and pitches to $ladderName, ${yd(total)}$out."
                    trick != null && td -> "${play.name}: ${qb.shortName} throws to ${recv.shortName}... TOUCHDOWN! ${100 - ctx.ballOn} yards on the ${trick.label.lowercase()}."
                    trick != null && nonQbThrower -> "${play.name}: ${qb.shortName} throws to ${recv.shortName}, ${yd(total)}$out."
                    td -> "${play.name}: ${qb.shortName} finds ${recv.shortName}... TOUCHDOWN! ${100 - ctx.ballOn} yards."
                    else -> "${play.name}: ${qb.shortName} to ${recv.shortName} on the $route, ${yd(total)}$out."
                }
                PlayResult(
                    if (fumble) PlayType.FUMBLE_LOST else PlayType.PASS_COMPLETE, total, text, clockStops = oob || td || fumble,
                    durationSeconds = seconds, anim = raw.anim, bigHit = chance(0.15), ballCarrierId = recv.id, passerId = qb.id, outOfBounds = oob,
                    fumbledPlay = if (fumble) PlayType.PASS_COMPLETE else null, tacklerId = raw.tackler?.player?.id,
                )
            }
        }
    }

    /** The sleight of hand goes wrong: the ball is on the ground behind the line. */
    private fun botchedTrickPass(ctx: PlayContext, off: List<Slot>, def: List<Slot>, passer: Slot, setup: TrickSetup?, routes: List<LiveRoute>, man: Map<String, String>): PlayResult {
        // Drawn as a snap where the thrower never gets it away.
        val plan = SnapPlan(
            off = off, def = def, isPass = true, goalY = (100 - ctx.ballOn).toFloat(), backY = endLine(ctx), rushers = ctx.defPlay.rushers.toSet(), man = man,
            zones = zonesFor(ctx, off), deepZones = deepZoneKeys(ctx), category = ctx.defCall, routes = routes, reads = emptyList(), passer = passer.key,
            passerPath = setup?.passerPath ?: qbDropPath(ctx, passer), tReady = 99f, script = setup?.extra ?: emptyMap(), scriptBall = setup?.ball, tScript = setup?.tReady ?: 0f,
            fumbleAt = (if (setup != null) setup.tReady else 1.2f).coerceAtLeast(0.6f), freshness = freshness(ctx), footing = ctx.conditions.footing.toFloat(),
        )
        val raw = SnapEngine(rng).play(plan, ctx.distance.toFloat(), ctx.withAnimation)
        val y = clampYards(ctx, raw.y.roundToInt().coerceAtMost(-1))
        val who = def.minBy { it.start.dist(Pt(0f, raw.y)) }.player
        val rushIds = def.filter { it.key in ctx.defPlay.rushers }.map { it.player.id }
        passFilm = SnapFilm(emptyList(), emptyList(), rushers = rushIds, rusherId = rushIds.firstOrNull())
        return PlayResult(
            PlayType.FUMBLE_LOST, y, "${ctx.call.play.name}: the exchange is botched! ${who.shortName} falls on it.", clockStops = true,
            durationSeconds = clockFor(raw.seconds), anim = raw.anim, turnoverReturn = rng.nextInt(0, 4), ballCarrierId = passer.player.id, fumbledPlay = PlayType.RUN,
        )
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
                val tePath = Motion.follow(te, listOf(Pt(te.x * 0.8f, -2.5f), meet, Pt(toward * 1.5f, rb.start.y - 0.6f), Pt(toward * 0.5f, rb.start.y - 1.2f)), passer.player, delay = 0.1f)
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

    /** The handoffs of a trick run, up to the moment the last man has the ball; from there he's on his own. */
    private class TrickRunSetup(val script: Map<String, SampledPath>, val ball: (Float) -> Pt, val tLive: Float)

    /** Reverses, end-arounds and the Statue of Liberty: who meets whom in the backfield and when. */
    private fun trickRunSetup(ctx: PlayContext, off: List<Slot>, carrier: Slot, trick: TrickPlay, holeX: Float): TrickRunSetup {
        val qb = off.first { it.key == Slots.QB }
        val rb = off.first { it.key == Slots.RB }
        val side = if (holeX == 0f) 1f else holeX.sign
        val under = qb.start.y > -2f
        val center = Pt(0f, -0.7f)
        val holePt = Pt(holeX, 0.5f)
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
                    carrierPath = Motion.follow(carrier.start, listOf(Pt(carrier.start.x * 0.5f, -2.5f), ex2, holePt), carrier.player, delay = wait)
                    fixed[first.key] = firstPath
                    until[first.key] = t2 + 0.3f
                    until[Slots.RB] = t1 + 0.3f
                    handoffs += firstPath to t1
                    handoffs += carrierPath to (carrierPath.timeNear(ex2, 1.0f) ?: t2)
                } else {
                    carrierPath = Motion.follow(carrier.start, listOf(Pt(carrier.start.x * 0.5f, -2.5f), ex1, holePt), carrier.player, delay = 0.1f)
                    val tEx = carrierPath.timeNear(ex1, 1.0f) ?: 1.8f
                    until[Slots.RB] = tEx + 0.3f
                    handoffs += carrierPath to tEx
                }
            }
            TrickPlay.END_AROUND -> {
                val hand = Pt(-side * 1.0f, qb.start.y - 1.0f)
                carrierPath = Motion.follow(carrier.start, listOf(Pt(carrier.start.x * 0.5f, qb.start.y + 0.5f), hand, Pt(side * 4f, qb.start.y + 0.3f), holePt), carrier.player)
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
                carrierPath = Motion.follow(carrier.start, listOf(behind, Pt(side * 3f, drop.y + 0.5f), holePt), carrier.player, delay = 0.5f)
                val tHand = (carrierPath.timeNear(behind, 0.7f) ?: 1.2f).coerceAtLeast(qbPath.duration)
                handoffs += qbPath to 0.2f
                handoffs += carrierPath to tHand
            }
        }
        fixed[Slots.QB] = qbPath
        fixed[carrier.key] = carrierPath
        val tLive = handoffs.last().second + 0.1f
        until[carrier.key] = tLive
        val ball: (Float) -> Pt = { t ->
            if (t < 0.2f) lerp(center, qb.start, t / 0.2f)
            else handoffs.last { it.second <= t || it === handoffs.first() }.first.at(t)
        }
        return TrickRunSetup(fixed.mapValues { (k, p) -> limit(p, until[k]) }, ball, tLive)
    }

    /** Pre-snap picture without running the play, for the call screen. */
    fun preSnapPicture(ctx: PlayContext, look: DefLook): List<Triple<String, Boolean, Pt>> {
        val off = offenseSlots(ctx)
        val def = defenseSlots(ctx, look, off)
        squeeze = SnapEngine.squeeze(off, def)
        return off.map { Triple(it.label, true, it.start) } + def.map { Triple(it.label, false, it.start) }
    }

    companion object {
        /**
         * The right call against the right defense mostly wins on the field now (who is where, and who gets there first).
         * These small leftovers cover what the dots can't show, such as linemen's calls and technique.
         */
        /** Defenders who have seen a play before jump it: how hard repeating yourself costs you. */
        const val FAMILIAR = 2.0
        const val SCHEME_EDGE = 0.25
        const val DESIGN_EDGE = 0.35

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
        private val TOSSES = setOf("toss", "crack_toss", "pitch_crack", "jet_sweep")
    }
}
