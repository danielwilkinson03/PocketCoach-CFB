package com.pocketcoach.engine.season

import com.pocketcoach.engine.sim.Clip
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.PlayRecord
import com.pocketcoach.engine.sim.PlayType
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import kotlin.math.abs

/**
 * The national "Top 5 plays of the week". The week's biggest games are played out snap by snap with the real
 * play engine (rosters, ratings, play calling), and the best plays that fit each game's final score are kept.
 */
object TopPlays {
    /** Most games played out each week: the ones a highlight show would pick from. */
    private const val FEATURED_GAMES = 6

    fun weekLabel(c: Career): String = when (c.phase) {
        SeasonPhase.REGULAR -> "Week ${c.week}"
        SeasonPhase.CONF_CHAMP -> "Championship week"
        else -> "Bowl season"
    }

    /** "No. 4 Texas 31, Oklahoma 24": the game line, winner first, with ranks. */
    fun gameLine(c: Career, g: ScheduledGame): String {
        fun name(id: String) = (c.ts(id)?.rank?.takeIf { it in 1..25 }?.let { "No. $it " } ?: "") + (if (id == "fcs" && g.fcsName.isNotEmpty()) g.fcsName else c.info(id).school)
        val hs = g.homeScore ?: 0; val asc = g.awayScore ?: 0
        return if (hs >= asc) "${name(g.homeId)} $hs, ${name(g.awayId)} $asc" else "${name(g.awayId)} $asc, ${name(g.homeId)} $hs"
    }

    private fun interest(c: Career, g: ScheduledGame): Int {
        val hr = c.ts(g.homeId)?.rank ?: 0
        val ar = c.ts(g.awayId)?.rank ?: 0
        var s = 0
        if (hr in 1..25) s += 26 - hr
        if (ar in 1..25) s += 26 - ar
        val winner = g.winnerId()
        val loser = if (winner == g.homeId) g.awayId else g.homeId
        val lr = c.ts(loser)?.rank ?: 0
        val wr = c.ts(winner ?: "")?.rank ?: 0
        if (lr in 1..25 && (wr == 0 || wr > lr)) s += 30
        if (abs((g.homeScore ?: 0) - (g.awayScore ?: 0)) <= 7) s += 10
        if (g.rivalry.isNotEmpty()) s += 10
        return s
    }

    /** Pick this week's Top 5 from the featured games plus [userClips] from the user's own game. */
    fun build(c: Career, userClips: List<Clip>): List<Clip> {
        val featured = c.schedule
            .filter { it.week == c.week && it.played && !it.involves(c.userTeamId) && (c.ts(it.homeId) != null || c.ts(it.awayId) != null) }
            .sortedByDescending { interest(c, it) }
            .take(FEATURED_GAMES)
        val national = featured.mapIndexedNotNull { i, g -> runCatching { bestPlay(c, g, i) }.getOrNull() }
        return (national + userClips).sortedByDescending { it.score }.take(5)
    }

    private fun gameTeam(c: Career, id: String, idBase: Int) =
        if (id == "fcs") TeamFactory.aiTeam(Career.FCS_TEAM, c.worldSeed + c.week, c.season, 8, idBase = idBase)
        else TeamFactory.aiTeam(c.info(id), c.worldSeed, c.season, c.ts(id)?.prestige ?: c.info(id).prestige, idBase = idBase, ratingNow = c.ts(id)?.rating ?: 0)

    /** Play the game out quickly, choose the best play that fits the real final, then draw just that play. */
    private fun bestPlay(c: Career, g: ScheduledGame, i: Int): Clip? {
        val setup = GameSetup(
            home = gameTeam(c, g.homeId, 700_000), away = gameTeam(c, g.awayId, 800_000),
            userSide = TeamSide.HOME, userCallsOffense = false, userCallsDefense = false, userBigDecisions = false,
            mode = PlayMode.QUICK_SIM, seed = c.worldSeed * 13 + c.season * 1000L + c.week * 50L + i,
            neutralSite = g.neutral, recordAnims = false, rules = c.rulebook.rules,
        )
        val sim = GameSim(setup)
        var guard = 0
        while (!sim.isOver && guard++ < 400) sim.simNext(false)
        val homeScored = (g.homeScore ?: 0) > 0
        val awayScored = (g.awayScore ?: 0) > 0
        val winner = if ((g.homeScore ?: 0) >= (g.awayScore ?: 0)) TeamSide.HOME else TeamSide.AWAY
        fun fits(r: PlayRecord): Boolean {
            val turnover = r.type == PlayType.INTERCEPTION || r.type == PlayType.FUMBLE_LOST
            val scorer = if (turnover) r.offense.other() else r.offense
            val td = com.pocketcoach.engine.sim.GameEvent.TOUCHDOWN in r.events
            if (td && !(if (scorer == TeamSide.HOME) homeScored else awayScored)) return false
            return true
        }
        val pick = sim.plays.filter { it.kind == com.pocketcoach.engine.sim.PlayKind.SCRIMMAGE && fits(it) }
            .maxByOrNull { scoreOf(it) + (if ((if (it.type == PlayType.INTERCEPTION || it.type == PlayType.FUMBLE_LOST) it.offense.other() else it.offense) == winner) 8 else 0) }
            ?: return null
        if (scoreOf(pick) < 30) return null
        val drawn = GameSim.replay(setup.copy(recordAnims = true, animateOnly = pick.index), sim.actions)
        val r = drawn.plays.getOrNull(pick.index) ?: return null
        return Clip.of(r, drawn, c.season, c.week, gameLine(c, g), userGame = false, id = c.season * 1_000_000L + c.week * 1000L + 900 + i)
    }

    /** Highlight value without needing the dots (the same rule as [PlayRecord.highlightScore]). */
    private fun scoreOf(r: PlayRecord): Int = r.potentialScore
}
