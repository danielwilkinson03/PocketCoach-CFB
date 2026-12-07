package com.pocketcoach.engine.sim

import com.pocketcoach.engine.model.Player
import kotlin.random.Random

/**
 * The return team's call for a punt or a kickoff. The head coach picks it before the kick (computer coaches pick
 * their own). Saved games store the position: keep new values at the end.
 */
enum class ReturnCall(val label: String, val blurb: String) {
    RETURN_LEFT("Return left", "Set the wall on the left sideline. Big return if the kick goes that way."),
    RETURN_MIDDLE("Return middle", "Wedge straight up the field. Steady, whatever side they kick to."),
    RETURN_RIGHT("Return right", "Set the wall on the right sideline. Big return if the kick goes that way."),
    FAIR_CATCH("Fair catch", "Play it safe: no return, no fumble. Your best guard against a fake punt."),
    BLOCK("Punt block", "Send ten after the punter. Blocks happen, but a fake or roughing the kicker can burn you."),
    HANDS_TEAM("Hands team", "Sure-handed players up front for an onside kick. A deep kick goes nowhere."),
    ;

    val direction: KickSide?
        get() = when (this) {
            RETURN_LEFT -> KickSide.LEFT
            RETURN_MIDDLE -> KickSide.MIDDLE
            RETURN_RIGHT -> KickSide.RIGHT
            else -> null
        }

    companion object {
        /** Choices against a punt. */
        val forPunt = listOf(RETURN_LEFT, RETURN_MIDDLE, RETURN_RIGHT, FAIR_CATCH, BLOCK)
        /** Choices against a kickoff (fair catch: the ball comes out to the 25). */
        val forKickoff = listOf(RETURN_LEFT, RETURN_MIDDLE, RETURN_RIGHT, FAIR_CATCH, HANDS_TEAM)
    }
}

/** Where a kick goes, from the return team's view (their left as they face the kicking team). */
enum class KickSide(val label: String) { LEFT("left"), MIDDLE("middle"), RIGHT("right") }

/** The kind of punt (on [FourthDownChoice]). */
enum class PuntKind { NORMAL, POOCH, COFFIN_CORNER }

/**
 * Special teams: where kicks go, how returns, blocks and icing work, and how computer coaches call them.
 *
 * Tuned to real FBS numbers: about 42 yards a punt (39 net), about 4 in 10 punts returned for 8 to 9 yards each,
 * fewer than 1 punt in 100 blocked, about 1 in 70 punt returns and 1 in 120 kickoff returns going the distance,
 * and kickoff returns reaching about the 25. Icing the kicker barely matters in real football (a couple of points
 * of make rate in studies), so it barely matters here.
 */
object SpecialTeams {
    /** Each school's punter and kicker favour one side (or none): fixed per school, so film study can find it. */
    fun lean(team: GameTeam): KickSide = when (((team.info.id.hashCode() ushr 5) and 0x7fffffff) % 3) {
        0 -> KickSide.LEFT
        1 -> KickSide.RIGHT
        else -> KickSide.MIDDLE
    }

    /** Where this kick goes (from the return team's view). A side-leaning team kicks to its side half the time. */
    fun aim(team: GameTeam, rng: Random): KickSide {
        val l = lean(team)
        val roll = rng.nextDouble()
        return when (l) {
            KickSide.MIDDLE -> if (roll < 0.36) KickSide.LEFT else if (roll < 0.64) KickSide.MIDDLE else KickSide.RIGHT
            else -> if (roll < 0.5) l else if (roll < 0.75) KickSide.MIDDLE else if (l == KickSide.LEFT) KickSide.RIGHT else KickSide.LEFT
        }
    }

    /** Extra return yards from guessing the side: the wall on the right side is a big gain, the wrong side a short one. */
    fun directionYards(call: ReturnCall, aim: KickSide): Int {
        val dir = call.direction ?: return 0
        return when {
            dir == KickSide.MIDDLE -> if (aim == KickSide.MIDDLE) 2 else 0
            dir == aim -> 4
            aim == KickSide.MIDDLE -> -1
            else -> -4
        }
    }

    /** How much likelier a long return is with this call against this kick. */
    fun bigReturnFactor(call: ReturnCall, aim: KickSide): Double {
        val dir = call.direction ?: return 0.25
        return when {
            dir == KickSide.MIDDLE -> 1.0
            dir == aim -> 1.8
            aim == KickSide.MIDDLE -> 0.9
            else -> 0.45
        }
    }

    /** The return man: the quickest of the starting receivers, corners and running back. */
    fun returner(team: GameTeam): Player =
        (team.wrs + team.cbs + listOf(team.rb)).maxBy { it.ratings.speed * 2 + it.ratings.acceleration + it.ratings.agility }

    /** The return man's edge over an average one, about -1..+1. */
    fun returnerEdge(team: GameTeam): Double = ((returner(team).ratings.speed - 82) / 12.0).coerceIn(-1.0, 1.0)

    /** Chance the rush gets a hand on the punt. Real FBS: under 1 in 100 normally; an all-out rush gets several times that. */
    fun blockChance(call: ReturnCall, punter: Player): Double {
        val base = if (call == ReturnCall.BLOCK) 0.045 else 0.004
        // A slow operation (weak punter) gets blocked more.
        return base * (1.0 + (70 - punter.ratings.kickPower) / 60.0).coerceIn(0.6, 1.6)
    }

    /** Chance the rush runs into or roughs the punter: an all-out rush hits him more often. */
    fun roughingChance(call: ReturnCall): Double = if (call == ReturnCall.BLOCK) 0.03 else 0.002

    /** How much a timeout to ice the kicker takes off his make chance (studies find a couple of points at most). */
    const val ICE_EFFECT = 0.025

    // ---------- computer coaches ----------

    /** A fake punt would make sense here: short yardage in no-man's land, or trailing late. */
    fun fakeLikely(g: GameSim): Boolean {
        val diff = g.score(g.possession) - g.score(g.possession.other())
        return (g.distance <= 3 && g.ballOn in 35..65) || (g.quarter == 4 && diff < 0 && g.clock < 480)
    }

    /** The return team's call against a punt. [g] is lined up with the punting team on offense. */
    fun aiPuntReturn(g: GameSim, rng: Random): ReturnCall {
        val roll = rng.nextDouble()
        val receiving = g.possession.other()
        val behind = g.score(receiving) - g.score(g.possession)
        if (fakeLikely(g) && roll < 0.65) return ReturnCall.FAIR_CATCH
        // Trailing late and needing the ball: go after the punt.
        if (g.quarter == 4 && behind < 0 && g.clock < 600 && roll < 0.45) return ReturnCall.BLOCK
        // A punt from near midfield will be fielded deep in our end: play safe.
        if (g.ballOn >= 55 && roll < 0.35) return ReturnCall.FAIR_CATCH
        if (roll < 0.07) return ReturnCall.BLOCK
        return returnDirection(g.defenseTeam, g.offenseTeam, rng)
    }

    /** The return team's call against a kickoff. */
    fun aiKickReturn(g: GameSim, rng: Random): ReturnCall {
        if (g.onsideExpected()) return ReturnCall.HANDS_TEAM
        val roll = rng.nextDouble()
        if (roll < 0.25) return ReturnCall.FAIR_CATCH
        return returnDirection(g.team(g.kickingSide.other()), g.team(g.kickingSide), rng)
    }

    /** A good special teams coach has seen the other team's kicks on film and sets the wall to their side. */
    private fun returnDirection(own: GameTeam, kicking: GameTeam, rng: Random): ReturnCall {
        val knows = rng.nextInt(100) < own.defenseCoach - 20
        val side = if (knows) lean(kicking) else KickSide.entries[rng.nextInt(3)]
        return when (side) {
            KickSide.LEFT -> ReturnCall.RETURN_LEFT
            KickSide.MIDDLE -> ReturnCall.RETURN_MIDDLE
            KickSide.RIGHT -> ReturnCall.RETURN_RIGHT
        }
    }

    /**
     * The kind of punt a coach calls from here: a pooch or coffin-corner kick from just past midfield, where a
     * full punt would sail into the end zone for a touchback.
     */
    fun aiPuntKind(g: GameSim, rng: Random): PuntKind {
        val roll = rng.nextDouble()
        return when {
            g.ballOn >= 58 -> if (roll < 0.7) PuntKind.POOCH else if (roll < 0.85) PuntKind.COFFIN_CORNER else PuntKind.NORMAL
            g.ballOn >= 52 -> if (roll < 0.4) PuntKind.POOCH else if (roll < 0.5) PuntKind.COFFIN_CORNER else PuntKind.NORMAL
            else -> PuntKind.NORMAL
        }
    }

    /** Is this a kick worth icing? A late kick that ties or wins (or any overtime kick) with a timeout to spare. */
    fun iceWorthy(g: GameSim): Boolean {
        val defense = g.possession.other()
        if (g.timeouts(defense) <= 0) return false
        if (g.overtime > 0) return true
        val diff = g.score(g.possession) - g.score(defense)
        return g.quarter == 4 && g.clock <= 120 && diff in -3..0
    }

    /** Does the computer head coach on defense ice the kicker? Most do in the big moment. */
    fun aiIces(g: GameSim, rng: Random): Boolean = iceWorthy(g) && rng.nextDouble() < 0.55

    /** Staff advice for the return call. */
    fun returnAdvice(g: GameSim, punt: Boolean, good: Boolean): String {
        val kicking = if (punt) g.offenseTeam else g.team(g.kickingSide)
        if (!punt && g.onsideExpected()) return "They have to try an onside kick here. Get the hands team out there."
        if (punt && fakeLikely(g)) return "Short yardage and they need it. Watch the fake: play it safe."
        if (!good) return "Let's get a good return here."
        val lean = lean(kicking)
        val who = if (punt) "Their punter" else "Their kicker"
        return when (lean) {
            KickSide.MIDDLE -> "$who doesn't favour a side on film. A middle return is the steady call."
            else -> "$who kicks to our ${lean.label} most of the time on film. Set the wall ${lean.label}."
        }
    }
}
