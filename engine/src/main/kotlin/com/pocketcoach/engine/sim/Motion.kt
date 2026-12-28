package com.pocketcoach.engine.sim

import com.pocketcoach.engine.model.Player
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** A path sampled at a fixed step. After [validUntil] the player is no longer scripted and moves on his own. */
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

/** Scripted footwork: the quarterback's drop and the ball handling on trick plays. Everything else is [SnapEngine]. */
object Motion {
    const val DT = 0.05f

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

    fun norm(p: Pt): Pt {
        val l = sqrt(p.x * p.x + p.y * p.y)
        return if (l < 1e-4f) Pt(0f, 0f) else Pt(p.x / l, p.y / l)
    }

    fun len(p: Pt) = sqrt(p.x * p.x + p.y * p.y)
}

