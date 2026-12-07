package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.Uniform
import com.pocketcoach.engine.model.UniformMatchup
import com.pocketcoach.engine.model.Uniforms
import com.pocketcoach.engine.sim.KickoffSlot
import kotlinx.serialization.Serializable

/** One game's look for the user's team, kept so recruits (and the trophy case of looks) remember it. */
@Serializable
data class WornUniform(val season: Int, val week: Int, val set: Int, val home: Boolean)

/** Uniform history for the user's school (save version 13+). */
@Serializable
class UniformState(
    val worn: MutableList<WornUniform> = mutableListOf(),
)

/** A set the user can pick before a game, and why it might be off limits. */
data class UniformOption(val uniform: Uniform, val legal: Boolean, val reason: String = "")

/**
 * Choosing uniforms before a career game. The home team picks first (NCAA rule 1-4-3); the visitors must wear jerseys
 * that contrast. When you are the visitor you see the home team's choice and pick around it; when you are home the
 * visitors adapt to you.
 */
object UniformDay {
    /** How many recent games keep an alternate "fresh" for recruits. */
    private const val FRESH_GAMES = 3

    fun occasion(c: Career, g: ScheduledGame): Uniforms.Occasion {
        val wx = GameDay.conditions(c, g)
        val ranked = (c.ts(g.homeId)?.rank ?: 0) in 1..25 && (c.ts(g.awayId)?.rank ?: 0) in 1..25
        val big = Atmosphere.forGame(c, g)
        return Uniforms.Occasion(
            night = wx.kickoff == KickoffSlot.NIGHT || big.primeTime,
            rivalry = g.rivalry.isNotBlank(),
            bigGame = ranked || big.showOnCampus || big.homecoming,
            blackout = big.colorOut == "Blackout",
            postseason = g.week >= c.confChampWeek,
        )
    }

    private fun seed(c: Career, g: ScheduledGame): Long = c.worldSeed * 31 + c.season * 977L + g.week * 13L

    /** The opponent's look when they are the home team (null when you are home: they adapt to you). */
    fun homeOpponentPick(c: Career, g: ScheduledGame): Uniform? =
        if (g.homeId == c.userTeamId) null else Uniforms.homePick(c.info(g.homeId), seed(c, g), occasion(c, g))

    /** Every set of yours, with the ones that clash with the home team's choice marked. */
    fun options(c: Career, g: ScheduledGame): List<UniformOption> {
        val mine = Uniforms.forTeam(c.userTeam)
        val home = homeOpponentPick(c, g) ?: return mine.map { UniformOption(it, true) }
        val opp = c.info(g.homeId)
        return mine.map { u ->
            if (Uniforms.clash(u, home)) UniformOption(u, false, "Too close to ${opp.school}'s ${Uniforms.colorName(home.jersey)} jerseys")
            else UniformOption(u, true)
        }
    }

    /** What your equipment staff would lay out: the usual home or road set (or the first legal one). */
    fun defaultPick(c: Career, g: ScheduledGame): Uniform {
        val opts = options(c, g)
        val usual = opts.getOrNull(if (g.homeId == c.userTeamId) 0 else 1) ?: opts.first()
        return if (usual.legal) usual.uniform else opts.firstOrNull { it.legal && !it.uniform.alternate }?.uniform
            ?: opts.firstOrNull { it.legal }?.uniform ?: usual.uniform
    }

    /** Both teams' looks for this game, given your pick (a set index, or -1 for the default). */
    fun matchup(c: Career, g: ScheduledGame, userSet: Int): UniformMatchup {
        val opts = options(c, g)
        val mine = opts.getOrNull(userSet)?.takeIf { it.legal }?.uniform ?: defaultPick(c, g)
        return if (g.homeId == c.userTeamId) {
            UniformMatchup(mine, Uniforms.awayPick(c.info(g.awayId), mine))
        } else {
            UniformMatchup(homeOpponentPick(c, g)!!, mine)
        }
    }

    /** Remember what you wore this week (replacing an earlier pick if the game was restarted). */
    fun recordWorn(c: Career, g: ScheduledGame, u: Uniform) {
        c.uniforms.worn.removeAll { it.season == c.season && it.week == g.week }
        c.uniforms.worn += WornUniform(c.season, g.week, u.index, g.homeId == c.userTeamId)
        while (c.uniforms.worn.size > 60) c.uniforms.worn.removeAt(0)
    }

    /**
     * Recruits notice a fresh alternate worn at home: a small interest bump for prospects on your board (smaller for
     * the rest). Wearing the same alternate every week stops being news. Returns the bump, or 0.
     */
    fun recruitBuzz(c: Career): Pair<Int, String?> {
        val last = c.uniforms.worn.lastOrNull { it.season == c.season && it.week == c.week } ?: return 0 to null
        if (!last.home || last.set < 2) return 0 to null
        val u = Uniforms.forTeam(c.userTeam).getOrNull(last.set) ?: return 0 to null
        val earlier = c.uniforms.worn.dropLast(1).takeLast(FRESH_GAMES)
        if (earlier.any { it.set == last.set && it.season == c.season }) return 0 to null
        return 4 to "Recruits on campus loved the ${u.name} uniforms."
    }
}
