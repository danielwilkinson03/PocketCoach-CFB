package com.pocketcoach.engine.model

/**
 * Every player has one personality. It is worked out from who he is (name and home state), not stored, so it never
 * changes, it is the same on the recruiting board and after he signs, and old saves get personalities with no
 * migration. Effects are modest on purpose: personalities color the locker room, they don't decide seasons.
 *
 * Where each effect lives: practice growth in [com.pocketcoach.engine.season.Development.weeklyChance], benching in
 * [com.pocketcoach.engine.season.WeekPlanner.afterGame], leaders in [com.pocketcoach.engine.season.Captains.leadership], press answers in
 * [com.pocketcoach.engine.season.Media], transfers in [com.pocketcoach.engine.season.Recruiting.openPortal].
 */
enum class Personality(
    val label: String,
    val blurb: String,
    /** Share of players with this personality, out of 100. */
    val weight: Int,
    /** In-season practice growth compared with a steady player. */
    val growth: Double,
    /** How much better than the starter (overall) he must be before sitting behind him upsets him. */
    val benchMargin: Int,
    /** Change to his chance (in points out of 100) of entering the transfer portal. */
    val portalShift: Int,
) {
    STEADY("Steady", "Does his job and keeps an even keel. No surprises.", 42, 1.0, 5, 0),
    FILM_JUNKIE("Film junkie", "Lives in the film room. Grows a little faster in practice.", 11, 1.14, 5, 0),
    TEAM_FIRST("Team first", "Puts the team ahead of his snaps. Rarely upset about playing time, shrugs off criticism, seldom transfers.", 12, 1.0, 10, -5),
    LEADER("Leader", "The locker room follows him. Teammates are much more likely to vote him a captain.", 8, 1.0, 5, -3),
    HOTHEAD("Hothead", "Plays with an edge and has a short fuse. Upset sooner when benched, and fires back when criticized in public.", 9, 1.0, 3, 5),
    DIVA("Diva", "Wants the spotlight. Upset by any benching, loves public praise, and the first to look at the portal.", 8, 1.0, 0, 12),
    COASTER("Coaster", "Gets by on talent. Grows a little slower in practice.", 10, 0.85, 5, 3),
    ;

    companion object {
        private val total = entries.sumOf { it.weight }

        /** The personality for a player: fixed by his name and home state. */
        fun of(p: Player): Personality = of(p.firstName, p.lastName, p.homeState)

        fun of(first: String, last: String, home: String): Personality {
            // A small stable mix of the name so neighbors in the alphabet don't share personalities.
            var h = 1_469_598_103L
            for (ch in "$first|$last|$home") h = (h xor ch.code.toLong()) * 1_099_511_628_211L
            var roll = Math.floorMod(h ushr 17, total.toLong()).toInt()
            for (pp in entries) {
                if (roll < pp.weight) return pp
                roll -= pp.weight
            }
            return STEADY
        }
    }
}

val Player.personality: Personality get() = Personality.of(this)
