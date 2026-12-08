package com.pocketcoach.engine.sim

import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Side

/**
 * MatchupAdjustment adjustments: a game-plan choice aimed at one opposing player, like real coaches make after watching film.
 * Each one helps against that player and costs something somewhere else (see [PlayResolver] for the exact effects).
 * The player is worked out at the snap (the starter who is actually on the field), so an injury moves it to the next man.
 */
enum class MatchupAdjustment(val side: Side, val label: String, val cost: String) {
    /** Defense: the best cover corner lines up over their best receiver wherever he goes (the man coverage matchup). */
    SHADOW_TOP_RECEIVER(Side.DEFENSE, "Shadow their best receiver with your top corner", "Your other corners face their other receivers"),
    /** Defense: a safety rolls over the top of their best receiver (corner under, safety over). */
    DOUBLE_TOP_RECEIVER(Side.DEFENSE, "Double their best receiver with a safety over the top", "Less help deep elsewhere and one fewer run defender"),
    /** Defense: a linebacker mirrors the quarterback instead of rushing or dropping into his zone. */
    SPY_QB(Side.DEFENSE, "Spy their quarterback with a linebacker", "One fewer pass rusher or zone defender"),
    /** Offense: the line slides toward their best pass rusher and a back or tight end chips him. */
    DOUBLE_TOP_RUSHER(Side.OFFENSE, "Slide protection and chip their best pass rusher", "Your back and tight end release late on their routes"),
    /** Offense: the quarterback looks to your best receiver first. */
    FEED_TOP_RECEIVER(Side.OFFENSE, "Feed your best receiver", "The defense sees it coming: he is a little less open"),
    ;

    companion object {
        /** At most this many matchup adjustments on each side of the ball. */
        const val MAX_PER_SIDE = 2

        fun forSide(side: Side): List<MatchupAdjustment> = entries.filter { it.side == side }

        /** Keep the first [MAX_PER_SIDE] picks on each side. */
        fun capped(picks: Collection<MatchupAdjustment>): Set<MatchupAdjustment> =
            picks.groupBy { it.side }.values.flatMap { it.distinct().take(MAX_PER_SIDE) }.toSet()

        /** The receiver an opponent game-plans against: the best starting wide receiver or tight end. */
        fun topReceiver(t: GameTeam): Player? = (t.starters(Position.WR, 3) + t.starters(Position.TE, 1))
            .filter { !it.injured }.maxByOrNull { it.overall }

        /** The pass rusher an opponent game-plans against: the best rusher among the starting linemen and linebackers. */
        fun topRusher(t: GameTeam): Player? = (t.starters(Position.DL, 4) + t.starters(Position.LB, 3))
            .filter { !it.injured }.maxByOrNull { it.ratings.passRush }

        /** The corner who travels with their best receiver: the best man-cover corner. */
        fun shadowCorner(t: GameTeam): Player? = t.starters(Position.CB, 3).filter { !it.injured }.maxByOrNull { it.ratings.manCoverage }

        /** How a quarterback's legs rate as a threat (speed and elusiveness). */
        fun qbThreat(qb: Player): Int = (qb.ratings.speed * 0.6 + qb.ratings.elusiveness * 0.4).toInt()

        /**
         * What a staff (computer coaches, or your own staff for a side you don't control) picks for [side] of [own]
         * against [opp]. Real coordinators only do these against a player good enough to worry about.
         */
        fun staffPicks(own: GameTeam, opp: GameTeam, side: Side): Set<MatchupAdjustment> {
            val out = mutableListOf<MatchupAdjustment>()
            when (side) {
                Side.DEFENSE -> {
                    val star = topReceiver(opp)
                    val corner = shadowCorner(own)
                    if (star != null && star.overall >= 84) {
                        if (corner != null && corner.ratings.manCoverage >= 80) out += SHADOW_TOP_RECEIVER
                        if (star.overall >= 90 || corner == null || corner.ratings.manCoverage < 80) out += DOUBLE_TOP_RECEIVER
                    }
                    if (qbThreat(opp.qb) >= 80) out.add(0, SPY_QB)
                }
                Side.OFFENSE -> {
                    val rusher = topRusher(opp)
                    if (rusher != null && rusher.ratings.passRush >= 90) out += DOUBLE_TOP_RUSHER
                    val mine = topReceiver(own)
                    if (mine != null && mine.overall >= 88) out += FEED_TOP_RECEIVER
                }
                Side.SPECIAL -> {}
            }
            return capped(out)
        }

        /** One line naming the player a matchup is aimed at, for the scouting report and halftime. */
        fun target(m: MatchupAdjustment, own: GameTeam, opp: GameTeam): String? = when (m) {
            SHADOW_TOP_RECEIVER -> topReceiver(opp)?.let { r -> shadowCorner(own)?.let { "${it.shortName} (CB ${it.overall}) on ${r.shortName} (${r.position.label} ${r.overall})" } }
            DOUBLE_TOP_RECEIVER -> topReceiver(opp)?.let { "${it.shortName} (${it.position.label} ${it.overall})" }
            SPY_QB -> opp.qb.let { "${it.shortName} (QB, speed ${it.ratings.speed})" }
            DOUBLE_TOP_RUSHER -> topRusher(opp)?.let { "${it.shortName} (${it.position.label}, pass rush ${it.ratings.passRush})" }
            FEED_TOP_RECEIVER -> topReceiver(own)?.let { "${it.shortName} (${it.position.label} ${it.overall})" }
        }

        /** Save and replay text: names joined by commas (unknown names are skipped when read back). */
        fun encode(ms: Collection<MatchupAdjustment>): String = ms.joinToString(",") { it.name }
        fun decode(s: String): Set<MatchupAdjustment> = s.split(",").mapNotNull { n -> entries.firstOrNull { it.name == n } }.toSet()
    }
}
