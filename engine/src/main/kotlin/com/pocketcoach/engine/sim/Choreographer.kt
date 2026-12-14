package com.pocketcoach.engine.sim

import com.pocketcoach.engine.model.Player
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Turns a decided play into believable movement.
 *
 * Every player is a moving body with a top speed and acceleration taken from his ratings, so nobody
 * teleports or glides. Blockers and defenders lock up and stay locked until one wins. Coverage players
 * mirror their man or sink to their zone, then break on the ball. Pursuers take angles and only the
 * players who can actually reach the ball carrier get there. When the whistle blows everyone slows
 * down where they are: only the tackler and a few nearby players end up at the pile.
 *
 * The outcome (yards, catch, sack, tackle spot) is decided before this runs; this only draws it.
 */

/** A path sampled at a fixed step. */
/** [validUntil]: after this time the player is no longer scripted and moves on his own. */
class SampledPath(val dt: Float, val pts: List<Pt>, val validUntil: Float = Float.MAX_VALUE) {
    fun at(t: Float): Pt {
        if (pts.isEmpty()) return Pt(0f, 0f)
        if (t <= 0f) return pts.first()
        val f = t / dt
        val i = f.toInt()
        if (i >= pts.size - 1) return pts.last()
        return lerp(pts[i], pts[i + 1], f - i)
    }

    val end get() = pts.last()
    val duration get() = dt * (pts.size - 1)

    /** First time the path comes within [r] yards of [p], or null. */
    fun timeNear(p: Pt, r: Float): Float? {
        for (i in pts.indices) if (pts[i].dist(p) <= r) return i * dt
        return null
    }
}

object Motion {
    const val DT = 0.05f
    /** How hard a tackle stops a running ball carrier (yards per second per second). */
    const val TACKLE_DECEL = 14f

    fun topSpeed(p: Player): Float = 4.8f + p.ratings.speed * 0.055f
    fun accel(p: Player): Float = 5f + p.ratings.acceleration * 0.07f

    /**
     * Walk [waypoints] from [start] like a real runner: speed ramps up with acceleration, and the
     * runner slows into sharp cuts (how much depends on agility). Holds still until [delay].
     */
    fun follow(
        start: Pt, waypoints: List<Pt>, p: Player, delay: Float = 0f, maxTime: Float = 14f,
        speedScale: Float = 1f, startSpeed: Float = 0f,
        /** Share of top speed he still has as he reaches the last point (0 = eases to a full stop). */
        endSpeed: Float = 0.3f,
    ): SampledPath {
        val top = topSpeed(p) * speedScale
        val acc = accel(p)
        val agility = p.ratings.agility / 100f
        val pts = ArrayList<Pt>()
        var pos = start
        var speed = startSpeed
        var leg = 0
        val legs = listOf(start) + waypoints
        var t = 0f
        while (t <= maxTime) {
            pts += pos
            if (t >= delay && leg < legs.size - 1) {
                val target = legs[leg + 1]
                val d = pos.dist(target)
                // Corner speed: how sharp is the next turn?
                val cornerSpeed = if (leg + 2 < legs.size) {
                    val a = norm(target - pos)
                    val b = norm(legs[leg + 2] - target)
                    val cos = (a.x * b.x + a.y * b.y).coerceIn(-1f, 1f)
                    top * (0.35f + 0.25f * agility + 0.4f * ((cos + 1f) / 2f))
                } else top * endSpeed
                val brakeDist = (speed * speed - cornerSpeed * cornerSpeed).coerceAtLeast(0f) / (2f * acc * 1.4f)
                speed = if (d <= brakeDist) max(cornerSpeed, speed - acc * 1.4f * DT) else min(top, speed + acc * DT)
                var step = speed * DT
                while (step > 0f && leg < legs.size - 1) {
                    val tgt = legs[leg + 1]
                    val dd = pos.dist(tgt)
                    if (dd <= step) {
                        pos = tgt; step -= dd; leg++
                    } else {
                        pos = pos + norm(tgt - pos) * step; step = 0f
                    }
                }
            } else if (leg >= legs.size - 1) {
                // Finished: stop smoothly (already at the end point).
                speed = 0f
            }
            t += DT
            if (leg >= legs.size - 1 && t > delay + 0.3f && pts.size > 2 && pts.last() == pos) {
                pts += pos
                break
            }
        }
        return SampledPath(DT, pts)
    }

    /**
     * A runner already moving at [v0] heads through [waypoints]: he can only change his velocity as fast as his
     * legs allow, so a turn becomes a curve instead of a corner (a receiver caught in stride bends upfield).
     * Passes each middle point within a stride and stops at the last one.
     */
    fun carry(
        start: Pt, v0: Pt, waypoints: List<Pt>, p: Player, maxTime: Float = 14f, maxY: Float = Float.MAX_VALUE,
        /** He's tackled at the last point: he only gets slowed down by the hit, which can stop him hard and short. */
        tackled: Boolean = false,
    ): SampledPath {
        val top = topSpeed(p)
        val acc = accel(p) * 1.15f
        val pts = ArrayList<Pt>()
        var pos = start
        var vel = v0
        var leg = 0
        var t = 0f
        while (t <= maxTime) {
            pts += pos
            if (leg >= waypoints.size) break
            val target = waypoints[leg]
            val last = leg == waypoints.size - 1
            val d = pos.dist(target)
            if (last && d < 0.08f) { pts += target; break }
            if (!last && d < 1.2f) { leg++; continue }
            val stop = if (last && tackled) TACKLE_DECEL else acc
            val speedWanted = if (last) min(top, sqrt(2f * stop * d) + 0.3f) else top
            val want = norm(target - pos) * speedWanted
            var dv = want - vel
            val l = len(dv)
            val lim = (if (speedWanted < len(vel)) max(acc, stop) else acc) * DT
            if (l > lim) dv = dv * (lim / l)
            vel = vel + dv
            val step = vel * DT
            pos = if (last && len(step) >= d) target else pos + step
            // He can't run through the back of the end zone.
            if (pos.y > maxY) { pos = Pt(pos.x, maxY); if (vel.y > 0f) vel = Pt(vel.x, 0f) }
            t += DT
        }
        return SampledPath(DT, pts)
    }

    /** Hit as he catches it: he's driven straight from [from] to [to], slowing evenly from [v] to a stop. */
    fun driveDown(from: Pt, to: Pt, v: Float): SampledPath {
        val l = from.dist(to)
        if (l < 0.05f || v < 0.5f) return SampledPath(DT, listOf(from, to, to))
        val a = v * v / (2f * l)
        val pts = ArrayList<Pt>()
        var t = 0f
        while (t < v / a) { pts += lerp(from, to, ((v * t - 0.5f * a * t * t) / l).coerceAtMost(1f)); t += DT }
        pts += to; pts += to
        return SampledPath(DT, pts)
    }

    /** A ball carrier's path finished the way real ones end: see [finish]. */
    class Finish(val path: SampledPath, val tEnd: Float, val tContact: Float)

    /**
     * Ends a ball carrier's [path] at [end] the way real tracking data does. The paths are built with a runner easing
     * to a stop at the spot, which looks like him pulling up to wait for the tackler. Instead he keeps the speed he had
     * when he started slowing right up to the hit, then is driven down over the last yard or two ([Finish.tContact] is
     * the hit, [Finish.tEnd] the whistle). Going out of bounds ([outOfBounds]) he runs through the sideline at speed and
     * pulls up beyond it, turning upfield along the boundary.
     */
    fun finish(path: SampledPath, end: Pt, outOfBounds: Boolean, notBefore: Float = 0f): Finish {
        val dt = path.dt
        val pts = path.pts
        val n0 = (notBefore / dt).toInt().coerceIn(1, pts.size - 1)
        val k = ((n0 until pts.size).firstOrNull { pts[it].dist(end) < 0.12f } ?: (pts.size - 1)).coerceAtLeast(n0)
        val head = pts.subList(0, k + 1)
        val s = FloatArray(head.size)
        for (i in 1 until head.size) s[i] = s[i - 1] + head[i].dist(head[i - 1])
        fun sp(i: Int) = if (i < 1) 0f else (s[i] - s[i - 1]) / dt
        val total = s[k]
        // Where he started braking for the spot.
        var b = k
        while (b > n0 && sp(b) <= sp(b - 1) + 0.02f) b--
        val vb = sp(b)
        if (total < 0.3f || vb < 1.5f) return Finish(path, k * dt, k * dt)
        fun posAt(arc: Float): Pt {
            var i = 0
            while (i < head.size - 1 && s[i + 1] < arc) i++
            if (i >= head.size - 1) return head.last()
            val seg = s[i + 1] - s[i]
            return if (seg < 1e-4f) head[i + 1] else lerp(head[i], head[i + 1], ((arc - s[i]) / seg).coerceIn(0f, 1f))
        }
        val out = ArrayList<Pt>(k + 60)
        if (outOfBounds) {
            out.addAll(head.subList(0, b + 1))
            var arc = s[b]
            while (arc + vb * dt < total) { arc += vb * dt; out += posAt(arc) }
            val tEnd = out.size * dt
            out += end
            // Through the sideline and pulling up beyond it, drifting upfield along the boundary.
            val dir = Motion.norm(head[k] - head[k - 1])
            var vel = norm(Pt(dir.x, max(dir.y, 0.6f))) * vb
            var pos = end
            val side = if (end.x >= 0f) 1f else -1f
            // (The spot is where he crossed; he pulls up within a step or two of it, so the ball stays near the spot.)
            while (len(vel) > 0.3f) {
                val v = len(vel)
                vel = vel * (max(0f, v - 15f * dt) / v)
                pos = pos + vel * dt
                if (abs(pos.x) > 27.4f) { pos = Pt(27.4f * side, pos.y); vel = Pt(0f, vel.y) }
                if (pos.y > end.y + 1.3f) { pos = Pt(pos.x, end.y + 1.3f); vel = Pt(vel.x, min(vel.y, 0f)) }
                out += pos
            }
            out += pos
            val p = SampledPath(dt, out, path.validUntil)
            val tContact = (p.pts.indexOfFirst { abs(it.x) >= 25.2f }.takeIf { it >= 0 }?.let { it * dt } ?: tEnd).coerceIn(tEnd - 0.5f, tEnd - 0.1f)
            return Finish(p, tEnd, tContact)
        }
        // A hard hit stops a runner in a yard or two; a slow runner just falls forward.
        val fall = (vb * vb / 26f).coerceIn(0.5f, 1.8f).coerceAtMost(total * 0.6f)
        val cS = total - fall
        val startIdx: Int
        val v0: Float
        if (cS <= s[b]) {
            startIdx = (0..k).first { s[it] >= cS }.coerceAtLeast(n0)
            v0 = max(sp(startIdx), 0.5f)
            out.addAll(head.subList(0, startIdx + 1))
        } else {
            startIdx = b
            out.addAll(head.subList(0, b + 1))
            var arc = s[b]
            while (arc + vb * dt < cS) { arc += vb * dt; out += posAt(arc) }
            out += posAt(cS)
            v0 = vb
        }
        val tContact = (out.size - 1) * dt
        val from = if (cS <= s[b]) s[startIdx] else cS
        val left = (total - from).coerceAtLeast(0.05f)
        val decel = v0 * v0 / (2f * left)
        val tStop = v0 / decel
        var t = dt
        while (t < tStop) { out += posAt(from + v0 * t - 0.5f * decel * t * t); t += dt }
        out += end
        val tEnd = (out.size - 1) * dt
        out += end
        return Finish(SampledPath(dt, out, path.validUntil), tEnd, tContact)
    }

    fun norm(p: Pt): Pt {
        val l = sqrt(p.x * p.x + p.y * p.y)
        return if (l < 1e-4f) Pt(0f, 0f) else Pt(p.x / l, p.y / l)
    }

    fun len(p: Pt) = sqrt(p.x * p.x + p.y * p.y)
}

/**
 * The script of a decided play. Offensive players listed in [fixed] follow those exact paths
 * (QB, route runners, the ball carrier). Everyone else is moved by the choreographer.
 */
data class Scene(
    val off: List<Slot>,
    val def: List<Slot>,
    val defPlay: DefPlay,
    val fixed: Map<String, SampledPath>,
    val ball: (Float) -> Pt,
    /** When the play ends (tackle, out of bounds, incompletion, score). */
    val tWhistle: Float,
    /** Where the ball ends. */
    val endPt: Pt,
    val isRun: Boolean,
    /** Run plays: x of the designed hole. */
    val holeX: Float = 0f,
    /** Defensive keys rushing the passer. */
    val rushers: Set<String> = emptySet(),
    /** Man coverage: defender key -> offensive key. */
    val man: Map<String, String> = emptyMap(),
    /** Zone landmarks: defender key -> spot. */
    val zones: Map<String, Pt> = emptyMap(),
    /** Ball in the air between these times. */
    val tThrow: Float? = null,
    val tCatch: Float? = null,
    val catchPt: Pt? = null,
    /** Offensive key of whoever carries the ball after [tCarry] (receiver after catch, RB after handoff). */
    val carrierKey: String? = null,
    val tCarry: Float = 0f,
    /** For interceptions: the defender who catches it and his return path (fixed after the catch). */
    val interceptorKey: String? = null,
    val interceptReturn: SampledPath? = null,
    /** Defender who makes a sack or the tackle and when he must arrive (he beats his block). */
    val forcedTackler: String? = null,
    val coverKey: String? = null,
    /** True when nobody should tackle at the end (touchdown, out of bounds, incomplete). */
    val noTackle: Boolean = false,
    /** Seconds before the snap reaction for zone defenders to read run (play action delays it). */
    val runReadDelay: Float = 0.45f,
    val highlightKey: String? = null,
    /** Who throws (the QB, or the back / receiver on a trick pass): rushers chase him and blockers protect him. */
    val passerKey: String = Slots.QB,
    /**
     * How far the covering defender ([coverKey]) is from the catch point when the ball arrives. The pass result
     * decides it: a tight window on a contested catch, a step on a breakup, a few yards when the receiver won.
     */
    val coverSep: Float? = null,
    /** The carrier is pushed out of bounds: a pursuer arrives at the sideline with him. */
    val pushOut: Boolean = false,
    /** Deep zone defenders stay on top of vertical routes (they carry them). */
    val deepZones: Set<String> = emptySet(),
    /**
     * When the tackler hits the ball carrier (he's still running at full speed until then), or on a run out of
     * bounds when the pursuer gets to him and drives him out. Null: the tackle happens at the whistle.
     */
    val tContact: Float? = null,
)

class Choreographer(private val rng: Random) {
    private companion object {
        const val SIDELINE_STOP = 26.3f
    }

    private class Body(val slot: Slot, val offense: Boolean) {
        var pos = slot.start
        var vel = Pt(0f, 0f)
        val top = Motion.topSpeed(slot.player)
        val acc = Motion.accel(slot.player)
        var engagedWith: Body? = null
        var engagedAt = 0f
        var shedAt = Float.MAX_VALUE
        var blockTarget: Body? = null
        var released = false
        /** Offset from the ball carrier once the tackler has hold of him. */
        var glue: Pt? = null
        /** Got to the ball carrier too soon and missed him: overruns until this time. */
        var missUntil = -1f
        var missed = false
        val key get() = slot.key
        val label get() = slot.label
        val r get() = slot.player.ratings
    }

    /**
     * [endLine] is how far the back of the end zone is from the line of scrimmage: nobody moving freely (defenders,
     * linemen, receivers once their route is over) drifts out the back of the end zone.
     */
    fun render(scene: Scene, firstDownY: Float, endLine: Float = Float.MAX_VALUE): PlayAnim {
        // One draw from the shared dice per play, so a second pass replays the same defense.
        val seed = rng.nextLong()
        dice = Random(seed)
        val first = pass(scene, firstDownY, endLine)
        val late = first.second
        val carrier = scene.carrierKey
        val path = carrier?.let { scene.fixed[it] }
        val tc = scene.tContact
        // Nobody can physically get to him by the hit (he broke into the open and a pursuer is chasing him down):
        // instead of pulling up to wait, he runs the rest a touch slower so the chase ends where the play says.
        if (late < 0.12f || path == null || tc == null || scene.interceptorKey != null || tc - scene.tCarry < 0.4f) return first.first
        val span = tc - scene.tCarry
        val k = (span / (span + late * 1.15f)).coerceAtLeast(0.72f)
        val shift = span / k - span
        val ease = min(0.5f, span * 0.5f)
        // Clock warp: full speed at the catch / handoff, easing down to [k] over [ease] seconds.
        fun warp(t: Float): Float {
            val u = t - scene.tCarry
            if (u <= 0f) return t
            return scene.tCarry + if (u < ease) u - (1f - k) * u * u / (2f * ease) else ease - (1f - k) * ease / 2f + (u - ease) * k
        }
        val n = ((path.duration + shift) / path.dt).toInt() + 2
        val warped = SampledPath(path.dt, List(n) { i -> path.at(warp(i * path.dt)) }, path.validUntil)
        val ball = scene.ball
        val again = scene.copy(
            fixed = scene.fixed + (carrier to warped), ball = { t -> ball(warp(t)) },
            tWhistle = scene.tWhistle + shift, tContact = tc + shift,
        )
        dice = Random(seed)
        return pass(again, firstDownY, endLine).first
    }

    private var dice: Random = rng

    /** One run of the play. Also returns how late the tackler got to the ball carrier after the hit should have come. */
    private fun pass(scene: Scene, firstDownY: Float, endLine: Float): Pair<PlayAnim, Float> {
        var arrived = Float.MAX_VALUE
        val offBodies = scene.off.map { Body(it, true) }
        val defBodies = scene.def.map { Body(it, false) }
        val all = offBodies + defBodies
        val byKeyO = offBodies.associateBy { it.key }
        val byKeyD = defBodies.associateBy { it.key }
        val tEnd = scene.tWhistle + 1.0f
        val steps = (tEnd / Motion.DT).toInt() + 1

        // Who catches/carries: position function of the ball carrier over time (for pursuit).
        val carrierPath: ((Float) -> Pt)? = when {
            scene.interceptorKey != null -> null
            scene.carrierKey != null -> scene.fixed[scene.carrierKey]?.let { p -> { t: Float -> p.at(t) } }
            else -> null
        }

        // Tackle / sack: chosen defender beats his man in time to arrive.
        var tackler: Body? = scene.forcedTackler?.let { byKeyD[it] }
        val tContact = (scene.tContact ?: scene.tWhistle).coerceAtMost(scene.tWhistle)
        val leadIn = 0.9f

        // Blocking assignments.
        assignBlocks(scene, offBodies, defBodies)

        // Reaction delays per defender.
        val react = defBodies.associateWith { 0.15f + (100 - it.r.awareness) / 300f + dice.nextFloat() * 0.12f }

        val tracks = all.associateWith { ArrayList<Pt>(steps / 2 + 2) }
        val ballPts = ArrayList<Pt>(steps / 2 + 2)

        var t = 0f
        var step = 0
        var catchOffset: Pt? = null
        val prev = HashMap<Body, Pt>()
        while (step < steps) {
            for (b in all) prev[b] = b.pos
            val whistle = t >= scene.tWhistle
            val carrierNow: Pt? = when {
                scene.interceptorKey != null && scene.tCatch != null && t >= scene.tCatch -> byKeyD[scene.interceptorKey]?.pos
                carrierPath != null && t >= scene.tCarry -> carrierPath(t)
                else -> null
            }

            // Pick the tackler as soon as someone has the ball: the defender who can get to the spot where the run
            // ends soonest (a blocked man first has to shed). He takes a pursuit angle to that spot from then on.
            // On a run he reads it a beat before the handoff; on a screen caught behind the line he's already coming.
            val tPick = when {
                scene.tThrow == null -> max(0.3f, scene.tCarry - 1.0f)
                (scene.catchPt?.y ?: 5f) < 1f -> max(0.3f, scene.tThrow - 0.8f)
                else -> scene.tThrow
            }
            // Until the ball carrier has it, the pick is redone every step (on a long pass the man who'll get there
            // first changes while the ball is in the air).
            val repick = scene.forcedTackler == null && tackler != null && t < scene.tCarry && tackler.glue == null
            if ((tackler == null || repick) && scene.interceptorKey == null && (!scene.noTackle || scene.pushOut) && carrierPath != null && t >= tPick && t < scene.tWhistle) {
                // The defender who can get to the spot of the hit first makes it.
                val hitAt = carrierPath(tContact)
                tackler = defBodies.filter { !it.missed }.minByOrNull { d ->
                    val shed = if (d.engagedWith != null) ((d.shedAt - t).coerceIn(0f, 2f) * 0.5f + 0.3f) else 0f
                    eta(d, hitAt) + shed + (if (d.key == scene.coverKey) -0.25f else 0f)
                }
            }

            for (b in all) {
                val fixed = if (b.offense) scene.fixed[b.key]?.takeIf { t <= it.validUntil } else null
                if (fixed != null) {
                    val p = fixed.at(t)
                    b.vel = (p - b.pos) * (1f / Motion.DT)
                    b.pos = p
                    continue
                }
                if (whistle) {
                    settle(b, scene, t)
                    continue
                }
                // Interceptor: forced to the catch point, then his return path.
                if (!b.offense && b.key == scene.interceptorKey && scene.tThrow != null && scene.tCatch != null) {
                    if (t >= scene.tCatch) {
                        if (catchOffset == null) catchOffset = b.pos - scene.catchPt!!
                        val fade = (1f - (t - scene.tCatch) / 0.6f).coerceIn(0f, 1f)
                        val p = (scene.interceptReturn?.at(t - scene.tCatch) ?: scene.catchPt!!) + catchOffset!! * fade
                        b.vel = (p - b.pos) * (1f / Motion.DT); b.pos = p
                        b.engagedWith = null
                        continue
                    }
                    if (t >= scene.tThrow) {
                        steer(b, scene.catchPt!!, b.top * 1.15f, boost = 1.6f)
                        continue
                    }
                }
                // The tackler on a carry: takes an angle to where the run ends and arrives with the ball carrier.
                val beforeCatch = scene.tCatch != null && t < scene.tCatch
                if (b === tackler && carrierPath != null && scene.forcedTackler == null && t >= tPick &&
                    !(beforeCatch && b.key == scene.coverKey && scene.coverSep != null)
                ) {
                    tackle(b, scene, t, carrierPath, tContact)
                    if (b.glue != null && arrived == Float.MAX_VALUE) arrived = t
                    continue
                }
                // Anyone else who gets to the ball carrier before the hit the play calls for misses him: he dives,
                // overruns or bounces off, then gets up and chases again (a broken tackle).
                if (!b.offense && carrierNow != null && scene.interceptorKey == null && b.key != scene.coverKey.takeIf { beforeCatch }) {
                    if (t < b.missUntil) { overrun(b); continue }
                    if (!b.missed && b.engagedWith == null && b !== tackler && t < tContact - 0.15f && b.pos.dist(carrierNow) < 1.0f) {
                        b.missed = true
                        b.missUntil = t + 0.55f + dice.nextFloat() * 0.3f
                        overrun(b)
                        continue
                    }
                }
                // Forced tackler / sacker: sheds and closes in the last moments.
                if (b === tackler && carrierNow != null || (b === tackler && scene.forcedTackler != null && !scene.isRun && scene.carrierKey == null)) {
                    val target = carrierNow ?: byKeyO[scene.passerKey]!!.pos
                    val tLeft = scene.tWhistle - t
                    if (tLeft <= leadIn) {
                        release(b)
                        val goal = target + Motion.norm(b.pos - target) * 0.7f
                        steer(b, goal, b.top * 1.15f, boost = 1.6f)
                        continue
                    }
                }
                if (b.engagedWith != null) {
                    engaged(b, scene, t)
                    continue
                }
                if (b.offense) moveOffense(b, scene, t, carrierNow, byKeyO, defBodies)
                else moveDefense(b, scene, t, carrierNow, byKeyO, react[b]!!)
            }

            // Lock up blockers with the defenders they reach.
            for (o in offBodies) {
                val d = o.blockTarget ?: continue
                if (o.engagedWith != null || d.engagedWith != null || d.released || whistle) continue
                if (scene.fixed[o.key]?.let { t <= it.validUntil } == true) continue
                if (o.pos.dist(d.pos) < 1.15f) {
                    o.engagedWith = d; d.engagedWith = o
                    o.engagedAt = t; d.engagedAt = t
                    d.shedAt = t + shedTime(o, d, scene)
                }
            }
            // Keep bodies from overlapping.
            separate(all, scene, t)
            // Nobody outruns physics: cap every free body at 11.5 yards per second.
            for (b in all) {
                if (b.offense && scene.fixed[b.key]?.let { t <= it.validUntil } == true) continue
                val p0 = prev[b]!!
                val mv = b.pos - p0
                val l = Motion.len(mv)
                val cap = 11.5f * Motion.DT
                if (l > cap) { b.pos = p0 + mv * (cap / l); b.vel = b.vel * (cap / l) }
                // The back of the end zone is a wall: pull up a step inside it.
                val back = endLine - 0.4f
                if (b.pos.y > back) { b.pos = Pt(b.pos.x, back); if (b.vel.y > 0f) b.vel = Pt(b.vel.x, 0f) }
                // So is the sideline for anyone not carrying the ball: a receiver whose route is over pulls up at it.
                if (abs(b.pos.x) > SIDELINE_STOP) {
                    b.pos = Pt(SIDELINE_STOP * (if (b.pos.x > 0f) 1f else -1f), b.pos.y)
                    if (b.vel.x * b.pos.x > 0f) b.vel = Pt(0f, b.vel.y)
                }
            }

            if (step % 2 == 0) {
                for (b in all) tracks[b]!!.add(b.pos)
                ballPts += scene.ball(t)
            }
            t += Motion.DT
            step++
        }

        val highlight = scene.highlightKey
        val trackList = all.map { b ->
            Track(b.label, b.offense, tracks[b]!!, highlight != null && b.offense && b.key == highlight)
        }
        val late = if (tackler == null || scene.tContact == null) 0f else (arrived.coerceAtMost(scene.tWhistle + 0.6f) - (scene.tContact ?: 0f)).coerceAtLeast(0f)
        return PlayAnim(0.1f, trackList, ballPts, firstDownY) to late
    }

    // ---------- behaviours ----------

    /**
     * Pursuit to the tackle: he runs a pursuit angle to the spot where he meets the ball carrier and gets there as the
     * carrier does (a man with time to spare breaks down in front of him instead), then wraps him up and rides him to
     * the ground. On a push out of bounds he comes from the field side and drives him out.
     */
    private fun tackle(b: Body, scene: Scene, t: Float, carrierPath: (Float) -> Pt, tContact: Float) {
        val now = carrierPath(t)
        val sideSign = if (scene.endPt.x >= 0f) 1f else -1f
        if (b.glue == null && t >= tContact - 0.03f && b.pos.dist(now) > 1.4f) {
            // Late to the spot: he closes flat out and wraps up as soon as he gets there (never snaps onto him).
            if (b.engagedWith != null) release(b)
            steer(b, now, 11.2f, boost = 2f, arrive = false)
            return
        }
        if (t >= tContact - 0.03f || b.glue != null) {
            if (b.engagedWith != null) release(b)
            if (b.glue == null) {
                val off = b.pos - now
                val l = Motion.len(off)
                b.glue = when {
                    scene.pushOut -> Pt(-sideSign * 0.75f, -0.15f)
                    l < 0.3f -> Motion.norm(now - carrierPath(t - 0.1f)).let { if (Motion.len(it) < 0.5f) Pt(0f, 0.7f) else it * 0.7f }
                    else -> off * (min(l, 0.9f).coerceAtLeast(0.6f) / l)
                }
            }
            val p = now + b.glue!!
            b.vel = (p - b.pos) * (1f / Motion.DT)
            b.pos = p
            return
        }
        val hit = carrierPath(tContact)
        val aim = if (scene.pushOut) hit + Pt(-sideSign * 0.75f, -0.15f) else hit + Motion.norm(b.pos - hit) * 0.6f
        val tLeft = (tContact - t).coerceAtLeast(0.05f)
        if (b.engagedWith != null) {
            if (eta(b, aim) + 0.3f < tLeft) { engaged(b, scene, t); return }
            release(b)
        }
        val need = b.pos.dist(aim) / tLeft
        if (need < b.top * 0.55f) {
            // Time to spare: he squares up on the spot and mirrors the carrier's angle, ready to hit.
            val lean = Motion.norm(now - aim) * min(0.8f, now.dist(aim) * 0.1f)
            steer(b, aim + lean, b.top * 0.6f, boost = 1.4f)
        } else {
            // Flat out on the angle: he gets there at speed, not slowing to wait.
            steer(b, aim, need.coerceAtMost(11.2f), boost = 1.8f, arrive = false)
        }
    }

    /** A missed tackle: he keeps going the way he was, slowing as he goes to the turf or gathers himself. */
    private fun overrun(b: Body) {
        val v = Motion.len(b.vel)
        val nv = max(0f, v - 7f * Motion.DT)
        b.vel = if (v > 0f) b.vel * (nv / v) else b.vel
        b.pos = b.pos + b.vel * Motion.DT
        b.engagedWith = null
    }

    /** Seconds for [b] to get to [p] flat out, counting the time to get up to speed from how he's moving now. */
    private fun eta(b: Body, p: Pt): Float {
        val dir = Motion.norm(p - b.pos)
        val along = b.vel.x * dir.x + b.vel.y * dir.y
        return b.pos.dist(p) / b.top + (b.top - along.coerceAtLeast(0f)) / (2f * b.acc)
    }

    private fun assignBlocks(scene: Scene, off: List<Body>, def: List<Body>) {
        val blockers = off.filter { (scene.fixed[it.key]?.validUntil ?: 0f) < 2f && it.key != Slots.QB && it.key != scene.passerKey }
        val line = blockers.filter { it.label == "OL" }.sortedBy { it.pos.x }
        val others = blockers.filter { it.label != "OL" }
        if (scene.isRun) {
            // Linemen take the nearest front defender, stepping toward the play side.
            val front = def.filter { it.label == "DL" || it.label == "LB" || (it.pos.y < 5f && it.label != "CB") }.toMutableList()
            for (o in line) {
                val pick = front.minByOrNull { abs(it.pos.x - (o.pos.x + scene.holeX.sign() * 1.2f)) + it.pos.y * 0.6f } ?: break
                o.blockTarget = pick
                if (pick.label == "DL") front.remove(pick) else front.remove(pick)
            }
            for (o in others) {
                // Tight ends and fullbacks take the next box defender; receivers stalk the nearest DB.
                val pool = if (o.label == "WR") def.filter { it.label == "CB" || it.label == "S" } else front.ifEmpty { def }
                o.blockTarget = pool.minByOrNull { it.pos.dist(o.pos) }
                if (o.label != "WR") o.blockTarget?.let { front.remove(it) }
            }
        } else {
            val rushers = def.filter { it.key in scene.rushers }.sortedBy { it.pos.x }.toMutableList()
            for (o in line) {
                val pick = rushers.minByOrNull { abs(it.pos.x - o.pos.x) } ?: def.filter { it.label == "DL" }.minByOrNull { abs(it.pos.x - o.pos.x) }
                o.blockTarget = pick
                pick?.let { rushers.remove(it) }
            }
            for (o in others) {
                o.blockTarget = rushers.minByOrNull { it.pos.dist(o.pos) } ?: def.filter { it.key in scene.rushers }.minByOrNull { it.pos.dist(o.pos) }
                o.blockTarget?.let { rushers.remove(it) }
            }
        }
    }

    private fun Float.sign() = if (this > 0f) 1f else if (this < 0f) -1f else 0f

    private fun shedTime(o: Body, d: Body, scene: Scene): Float {
        val block = if (scene.isRun) (if (o.label == "OL") o.r.runBlock else o.r.blocking) else (if (o.label == "OL") o.r.passBlock else o.r.blocking)
        val beat = if (scene.isRun) (d.r.blockShedding + d.r.runStop) / 2 else (d.r.passRush + d.r.blockShedding) / 2
        val base = 1.6f + (block - beat) / 30f
        return (base * (0.6f + dice.nextFloat() * 0.9f)).coerceIn(0.5f, 4.5f)
    }

    private fun release(b: Body) {
        b.engagedWith?.let { it.engagedWith = null; it.released = true }
        b.engagedWith = null
        b.released = true
    }

    private fun engaged(b: Body, scene: Scene, t: Float) {
        val other = b.engagedWith ?: return
        if (!b.offense && t >= b.shedAt) {
            // Defender wins: slips off and continues.
            release(b)
            b.vel = b.vel * 0.3f
            return
        }
        // The pair drifts together: defenders push toward the ball, blockers drive them away.
        val dPush = if (b.offense) other.r.strength else b.r.strength
        val oPush = if (b.offense) b.r.strength else other.r.strength
        val dir = if (scene.isRun) Pt(scene.holeX.sign() * -0.4f, 1f) else Pt(0f, -1f)
        val drift = Motion.norm(dir) * ((if (scene.isRun) oPush - dPush else dPush - oPush) / 60f + 0.35f)
        val pairCenter = lerp(b.pos, other.pos, 0.5f)
        val want = pairCenter + Motion.norm(b.pos - other.pos) * 0.5f + drift * Motion.DT * 2f
        val shuffle = Pt((dice.nextFloat() - 0.5f) * 0.4f, (dice.nextFloat() - 0.5f) * 0.2f)
        steer(b, want + shuffle, 2.2f)
    }

    private fun moveOffense(b: Body, scene: Scene, t: Float, carrier: Pt?, byKey: Map<String, Body>, def: List<Body>) {
        val target = b.blockTarget
        val ballAt = carrier ?: byKey[scene.passerKey]!!.pos
        if (scene.interceptorKey != null && scene.tCatch != null && t >= scene.tCatch && carrier != null) {
            // Turnover: everyone chases the interceptor.
            pursue(b, carrier, scene, t, b.top * 0.95f)
            return
        }
        if (scene.isRun) {
            if (target != null && !target.released) {
                // Fit between the defender and the ball.
                val fit = target.pos + Motion.norm(ballAt - target.pos) * 0.9f
                val zoneStep = if (t < 0.4f) Pt(scene.holeX.sign() * 1.2f, 0.4f) else Pt(0f, 0f)
                steer(b, fit + zoneStep, b.top * (if (b.label == "WR") 0.8f else 0.7f))
            } else {
                // Climb to the next level or lead the way.
                val lead = (carrier ?: Pt(scene.holeX, 2f)) + Pt(0f, 3f)
                val next = def.filter { it.engagedWith == null && it.pos.y > b.pos.y }.minByOrNull { it.pos.dist(b.pos) }
                if (next != null && next.pos.dist(b.pos) < 7f) { b.blockTarget = next; b.released = false }
                steer(b, next?.pos ?: lead, b.top * 0.65f)
            }
        } else {
            val afterCatch = scene.tCatch != null && t >= scene.tCatch && scene.carrierKey != null
            if (afterCatch && b.label != "OL") {
                // Turn into blockers for the catcher.
                val threat = def.filter { it.engagedWith == null }.minByOrNull { it.pos.dist(carrier ?: b.pos) }
                if (threat != null && threat.pos.dist(b.pos) < 9f) { b.blockTarget = threat; b.released = false; steer(b, threat.pos, b.top * 0.8f) }
                else steer(b, b.pos + b.vel * 0.2f, b.top * 0.4f)
                return
            }
            val qb = byKey[scene.passerKey]!!.pos
            if (b.label != "OL" && target == null) {
                if (carrier != null) {
                    // Scramble drill: work back toward the QB's side to give him a target.
                    steer(b, Pt(lerp(b.pos, carrier, 0.3f).x, max(carrier.y + 6f, b.pos.y - 3f)), b.top * 0.6f)
                } else {
                    workOpen(b, scene, t, qb, def)
                }
                return
            }
            if (target != null && !target.released && target.engagedWith == null) {
                // Pass set: drop back and meet the rusher between him and the QB.
                val set = lerp(target.pos, qb, 0.35f)
                steer(b, Pt(set.x, min(set.y, b.slot.start.y - 0.3f)), b.top * 0.6f)
            } else {
                // Help: slide to the nearest free rusher or hold the pocket.
                val free = def.filter { it.key in scene.rushers && it.engagedWith == null }.minByOrNull { it.pos.dist(b.pos) }
                if (free != null && free.pos.dist(b.pos) < 4f) { b.blockTarget = free; b.released = false }
                steer(b, free?.pos?.let { lerp(it, qb, 0.3f) } ?: Pt(b.slot.start.x * 0.9f, qb.y + 2.5f), b.top * 0.5f)
            }
        }
    }

    /**
     * A receiver whose route is run but who isn't getting the ball keeps working like a real one: he throttles down in
     * a hole in the zone and drifts away from the nearest defender, or turns and works back toward the ball once it's
     * thrown, instead of standing still.
     */
    private fun workOpen(b: Body, scene: Scene, t: Float, qb: Pt, def: List<Body>) {
        val thrown = scene.tThrow != null && t >= scene.tThrow
        if (thrown && scene.catchPt != null) {
            // Ball's up to someone else: drift toward it to block or recover.
            val toward = scene.catchPt + Motion.norm(b.pos - scene.catchPt) * 4f
            steer(b, toward, b.top * 0.5f)
            return
        }
        val near = def.minByOrNull { it.pos.dist(b.pos) }
        val away = near?.let { Motion.norm(b.pos - it.pos) } ?: Pt(0f, 0f)
        // Mostly across the field, a little back toward the quarterback; never out of bounds or past the end line.
        var dir = Pt(away.x * 1.0f + (if (abs(b.pos.x) > 22f) -b.pos.x.sign() else 0f), away.y * 0.3f - 0.25f)
        if (Motion.len(dir) < 0.2f) dir = Pt(if (b.pos.x > qb.x) -1f else 1f, -0.3f)
        steer(b, b.pos + Motion.norm(dir) * 3f, b.top * 0.38f, boost = 0.8f)
    }

    private fun moveDefense(b: Body, scene: Scene, t: Float, carrier: Pt?, byKey: Map<String, Body>, react: Float) {
        val qb = byKey[scene.passerKey]!!.pos
        val tThrow = scene.tThrow
        val tCatch = scene.tCatch
        // The man in coverage on the target: closes to the separation the result says he has when the ball arrives.
        val sep = scene.coverSep
        if (b.key == scene.coverKey && sep != null && tThrow != null && tCatch != null && scene.catchPt != null &&
            t < tCatch + 0.05f && b.key != scene.interceptorKey &&
            (t >= tThrow - 0.5f || b.pos.dist(scene.catchPt) - sep > (tCatch - t) * b.top * 0.85f)
        ) {
            // (A man far from the play starts closing as soon as he'd have to, like a safety rotating over.)
            val tLeft = (tCatch - t).coerceAtLeast(0.1f)
            val c = scene.catchPt
            val dir = Motion.norm(b.pos - c).let { if (Motion.len(it) < 0.5f) Pt(0f, -1f) else it }
            val goal = c + dir * sep
            val need = b.pos.dist(goal) / tLeft
            steer(b, goal, max(b.top * 0.9f, need).coerceAtMost(11.2f), boost = 1.8f)
            return
        }
        // Ball in the air: break on it.
        if (tThrow != null && tCatch != null && scene.catchPt != null && t >= tThrow + react * 0.6f && t < tCatch) {
            val d = b.pos.dist(scene.catchPt)
            if (d < 14f && b.key !in scene.rushers) {
                val aim = if (b.key == scene.coverKey) scene.catchPt + Pt(0.6f, 0.7f) else scene.catchPt + Motion.norm(b.pos - scene.catchPt) * 1.2f
                steer(b, aim, if (b.key == scene.coverKey) b.top * 1.05f else b.top, boost = if (b.key == scene.coverKey) 1.4f else 1f)
                return
            }
        }
        // Ball is being carried: pursue with an angle.
        if (carrier != null && (scene.isRun && t >= react + scene.runReadDelay * 0.3f || !scene.isRun)) {
            val effort = if (b.pos.dist(carrier) > 25f) 0.8f else 1f
            pursue(b, carrier, scene, t, b.top * effort)
            return
        }
        if (scene.isRun && t >= scene.runReadDelay + react) {
            // Read run: come downhill toward the hole.
            val goal = Pt(scene.holeX * 1.2f, 1.5f)
            steer(b, lerp(b.pos, goal, 0.5f), b.top * 0.9f)
            return
        }
        if (b.key in scene.rushers) {
            val path = Pt(qb.x + (b.slot.start.x - qb.x) * 0.25f, qb.y + 0.8f)
            steer(b, path, b.top * 0.92f)
            return
        }
        val manKey = scene.man[b.key]
        if (manKey != null) {
            val recv = byKey[manKey]
            if (recv != null) {
                val lag = 0.12f + (100 - b.r.manCoverage) / 260f
                val fixed = scene.fixed[manKey]?.takeIf { t - lag <= it.validUntil }
                val seen = fixed?.at((t - lag).coerceAtLeast(0f)) ?: recv.pos
                val inside = if (seen.x > 0) -0.7f else 0.7f
                // A cover man runs with his receiver: a slower corner gives up a step, not ten yards.
                val pace = max(b.top * 0.98f, Motion.topSpeed(recv.slot.player) * (0.9f + b.r.manCoverage / 1000f))
                steer(b, seen + Pt(inside, 1.1f), pace)
                return
            }
        }
        val zone = scene.zones[b.key]
        if (zone != null) {
            // Drop to the landmark, then sit on the nearest threat in the area.
            val threat = scene.off.filter { scene.fixed.containsKey(it.key) && it.key != scene.passerKey }
                .mapNotNull { byKey[it.key]?.pos }
                .filter { it.dist(zone) < 8f }
                .minByOrNull { it.dist(zone) }
            var spot = if (threat != null && b.pos.dist(zone) < 4f) lerp(zone, threat + Pt(0f, 1f), 0.45f) else zone
            if (b.key in scene.deepZones) {
                // Deep zone: stay deeper than the deepest receiver in his area (carry the vertical).
                val vert = scene.off.filter { scene.fixed.containsKey(it.key) && it.key != scene.passerKey }
                    .mapNotNull { byKey[it.key]?.pos }
                    .filter { abs(it.x - zone.x) < 11f && it.y > zone.y - 5f }
                    .maxByOrNull { it.y }
                if (vert != null) spot = Pt(lerp(zone, vert, 0.55f).x, max(zone.y, vert.y + 2.5f))
                steer(b, spot, b.top * 0.97f)
                return
            }
            steer(b, spot, b.top * 0.9f)
            return
        }
        // Spy / hold.
        steer(b, Pt(b.slot.start.x * 0.6f + qb.x * 0.4f, max(4f, b.slot.start.y)), b.top * 0.5f)
    }

    private fun pursue(b: Body, carrier: Pt, scene: Scene, t: Float, speed: Float) {
        // Lead the carrier by the time it takes to get there (a pursuit angle).
        val carrierVel = when {
            scene.interceptorKey != null -> scene.interceptReturn?.let { p -> (p.at(t - (scene.tCatch ?: 0f) + 0.1f) - p.at(t - (scene.tCatch ?: 0f))) * 10f } ?: Pt(0f, 0f)
            scene.carrierKey != null -> scene.fixed[scene.carrierKey]?.let { p -> (p.at(t + 0.1f) - p.at(t)) * 10f } ?: Pt(0f, 0f)
            else -> Pt(0f, 0f)
        }
        val tti = (b.pos.dist(carrier) / max(speed, 1f)).coerceAtMost(1.6f)
        val aim = carrier + carrierVel * (tti * 0.8f)
        steer(b, aim, speed)
    }

    /** After the whistle: slow down; only nearby players drift in toward the pile and stop short of it. */
    private fun settle(b: Body, scene: Scene, t: Float) {
        val d = b.pos.dist(scene.endPt)
        b.engagedWith = null
        if (!scene.noTackle && d < 6f && d > 1.4f) {
            steer(b, scene.endPt + Motion.norm(b.pos - scene.endPt) * 1.3f, 2.4f)
        } else coast(b)
    }

    private fun coast(b: Body) {
        val v = Motion.len(b.vel)
        val nv = max(0f, v - 9f * Motion.DT)
        b.vel = if (v > 0f) b.vel * (nv / v) else b.vel
        b.pos = b.pos + b.vel * Motion.DT
    }

    /** Arrive-style steering with acceleration and speed limits. */
    private fun steer(b: Body, target: Pt, maxSpeed: Float, boost: Float = 1f, arrive: Boolean = true) {
        val to = target - b.pos
        val dist = Motion.len(to)
        val wantSpeed = if (arrive) min(maxSpeed, dist * 2.6f) else min(maxSpeed, dist / Motion.DT)
        val desired = Motion.norm(to) * wantSpeed
        var dv = desired - b.vel
        val dvl = Motion.len(dv)
        val maxDv = b.acc * boost * Motion.DT * (if (Motion.len(desired) < Motion.len(b.vel)) 1.5f else 1f)
        if (dvl > maxDv) dv = dv * (maxDv / dvl)
        b.vel = b.vel + dv
        b.pos = b.pos + b.vel * Motion.DT
    }

    private fun separate(all: List<Body>, scene: Scene, t: Float) {
        for (i in all.indices) for (j in i + 1 until all.size) {
            val a = all[i]; val c = all[j]
            val fa = a.offense && scene.fixed[a.key]?.let { t <= it.validUntil } == true
            val fc = c.offense && scene.fixed[c.key]?.let { t <= it.validUntil } == true
            if (fa && fc) continue
            val d = a.pos.dist(c.pos)
            val minD = if (a.engagedWith === c) 0.85f else 0.75f
            if (d < minD && d > 1e-4f) {
                val push = Motion.norm(a.pos - c.pos) * ((minD - d) / 2f)
                if (!fa) a.pos = a.pos + push
                if (!fc) c.pos = c.pos - push
            }
        }
    }

    private fun smooth(f: Float) = f * f * (3f - 2f * f)
}
