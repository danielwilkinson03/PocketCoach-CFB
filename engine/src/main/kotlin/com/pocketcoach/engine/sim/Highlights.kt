package com.pocketcoach.engine.sim

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/**
 * A play kept for later: the dots exactly as they moved, packed small enough to keep dozens in a save
 * (positions to a tenth of a yard). Field colors come from the team ids.
 */
@Serializable
class Clip(
    val id: Long,
    /** Short headline: "Texas: 62-yard TD pass". */
    val title: String,
    /** The play-by-play line. */
    val text: String,
    val season: Int,
    val week: Int,
    /** "No. 3 Texas 31, Oklahoma 24" style game line. */
    val game: String,
    val homeId: String,
    val offenseId: String,
    val defenseId: String,
    val offenseIsHome: Boolean,
    /** Yards from the offense's own goal line before the snap. */
    val ballOn: Int,
    val situation: String,
    val score: Int,
    /** True if the user's team played in it. */
    val userGame: Boolean,
    val dt: Float,
    val firstDownY: Float,
    val labels: List<String>,
    val offense: List<Boolean>,
    val highlightTrack: Int,
    /** Per track: x, y, then the change in x, y each frame, in tenths of a yard (small numbers keep saves small). */
    val paths: List<List<Int>>,
    val ball: List<Int>,
) {
    fun toAnim(): PlayAnim {
        fun unpack(v: List<Int>): List<Pt> {
            var x = 0; var y = 0
            return List(v.size / 2) { i -> x += v[2 * i]; y += v[2 * i + 1]; Pt(x / 10f, y / 10f) }
        }
        return PlayAnim(
            dt = dt,
            tracks = labels.indices.map { i -> Track(labels[i], offense[i], unpack(paths[i]), i == highlightTrack) },
            ball = unpack(ball),
            firstDownY = firstDownY,
        )
    }

    companion object {
        private fun pack(points: List<Pt>): List<Int> {
            var px = 0; var py = 0
            return points.flatMap {
                val x = (it.x * 10).roundToInt(); val y = (it.y * 10).roundToInt()
                listOf(x - px, y - py).also { px = x; py = y }
            }
        }

        fun of(
            r: PlayRecord, sim: GameSim, season: Int, week: Int, game: String, userGame: Boolean, id: Long,
        ): Clip? {
            val a = r.anim ?: return null
            val offTeam = sim.team(r.offense)
            val defTeam = sim.team(r.offense.other())
            return Clip(
                id = id, title = headline(r, offTeam.info.school, defTeam.info.school), text = r.text, season = season, week = week, game = game,
                homeId = sim.setup.home.info.id, offenseId = offTeam.info.id, defenseId = defTeam.info.id,
                offenseIsHome = r.offense == TeamSide.HOME, ballOn = r.ballOn, situation = "${r.period} ${GameSim.fmtClock(r.clock)} · ${r.situation}",
                score = r.highlightScore, userGame = userGame, dt = a.dt, firstDownY = a.firstDownY,
                labels = a.tracks.map { it.label }, offense = a.tracks.map { it.offense },
                highlightTrack = a.tracks.indexOfFirst { it.highlight }, paths = a.tracks.map { pack(it.points) }, ball = pack(a.ball),
            )
        }

        /** "Texas: 62-yard touchdown pass" from the play type and result. */
        fun headline(r: PlayRecord, offenseSchool: String, defenseSchool: String): String {
            val td = GameEvent.TOUCHDOWN in r.events
            val y = r.yards
            val what = when (r.type) {
                PlayType.INTERCEPTION -> if (td) "pick-six" else "interception"
                PlayType.FUMBLE_LOST -> if (td) "fumble return touchdown" else "forced fumble"
                PlayType.SACK -> "sack"
                PlayType.PASS_COMPLETE -> if (td) "$y-yard touchdown pass" else "$y-yard catch"
                PlayType.RUN -> if (td) "$y-yard touchdown run" else "$y-yard run"
                PlayType.SCRAMBLE -> if (td) "$y-yard touchdown scramble" else "$y-yard scramble"
                else -> "big play"
            }
            val defensive = r.type == PlayType.INTERCEPTION || r.type == PlayType.FUMBLE_LOST || r.type == PlayType.SACK
            return if (defensive) "$defenseSchool defense: $what" else "$offenseSchool: $what"
        }
    }
}
