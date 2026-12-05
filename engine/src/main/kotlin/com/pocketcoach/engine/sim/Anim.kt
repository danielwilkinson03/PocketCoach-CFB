package com.pocketcoach.engine.sim

import kotlinx.serialization.Serializable

@Serializable
data class Pt(val x: Float, val y: Float) {
    operator fun plus(o: Pt) = Pt(x + o.x, y + o.y)
    operator fun minus(o: Pt) = Pt(x - o.x, y - o.y)
    operator fun times(f: Float) = Pt(x * f, y * f)
    fun dist(o: Pt) = kotlin.math.sqrt((x - o.x) * (x - o.x) + (y - o.y) * (y - o.y))
}

fun lerp(a: Pt, b: Pt, f: Float): Pt = Pt(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f)

/** A dot on the field: one player's sampled path. Coordinates are yards: x across (0 = ball), y downfield from the line of scrimmage. */
@Serializable
data class Track(val label: String, val offense: Boolean, val points: List<Pt>, val highlight: Boolean = false)

/**
 * The play exactly as the simulation resolved it. [frames] samples are [dt] seconds apart.
 * The ball has its own track. The UI only draws this; it invents nothing.
 */
@Serializable
data class PlayAnim(
    val dt: Float,
    val tracks: List<Track>,
    val ball: List<Pt>,
    /** Offense moves toward +y in these coordinates. */
    val firstDownY: Float,
) {
    val frameCount get() = ball.size
    val durationSeconds get() = dt * (frameCount - 1)

    /** Pre-snap picture: first frame of each track. */
    fun preSnap(): List<Pair<Track, Pt>> = tracks.map { it to it.points.first() }

    companion object {
        /** Build tracks by sampling motion functions. */
        fun sample(
            duration: Float,
            actors: List<Triple<String, Boolean, (Float) -> Pt>>,
            ball: (Float) -> Pt,
            highlightIndex: Int,
            firstDownY: Float,
            dt: Float = 0.1f,
        ): PlayAnim {
            val n = (duration / dt).toInt() + 1
            val tracks = actors.mapIndexed { idx, (label, off, f) ->
                Track(label, off, List(n) { i -> f(i * dt) }, idx == highlightIndex)
            }
            return PlayAnim(dt, tracks, List(n) { i -> ball(i * dt) }, firstDownY)
        }
    }
}

/** A path made of straight legs, walked at a fixed speed from time [start]. */
class Path(private val points: List<Pt>, private val speed: Float, private val start: Float = 0f) {
    fun at(t: Float): Pt {
        var remaining = (t - start).coerceAtLeast(0f) * speed
        for (i in 0 until points.size - 1) {
            val leg = points[i].dist(points[i + 1])
            if (remaining <= leg) return lerp(points[i], points[i + 1], if (leg == 0f) 1f else remaining / leg)
            remaining -= leg
        }
        return points.last()
    }

    val end get() = points.last()
}
