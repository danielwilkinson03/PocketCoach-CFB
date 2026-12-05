package com.pocketcoach.engine.sim

import com.pocketcoach.engine.data.RosterGen
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.TeamInfo
import kotlin.random.Random

/** Builds [GameTeam]s for games, including computer teams generated on the fly from a seed. */
object TeamFactory {
    fun bestDepth(players: List<Player>): Map<Position, List<Int>> =
        Position.entries.associateWith { pos ->
            players.filter { it.position == pos }
                .sortedWith(compareBy<Player> { it.injured }.thenByDescending { it.overall })
                .map { it.id }
        }

    fun defTendencies(seed: Long): Set<DefTendency> {
        val rng = Random(seed * 31 + 7)
        val all = DefTendency.entries.shuffled(rng)
        val set = all.take(1 + rng.nextInt(2)).toMutableSet()
        // A defense can't have both corners shading inside in this version: keep one.
        if (DefTendency.LEFT_CB_SHADES_INSIDE in set && DefTendency.RIGHT_CB_SHADES_INSIDE in set) set -= DefTendency.RIGHT_CB_SHADES_INSIDE
        return set
    }

    fun offTendencies(seed: Long): Set<OffTendency> {
        val rng = Random(seed * 17 + 3)
        return OffTendency.entries.shuffled(rng).take(1 + rng.nextInt(2)).toSet()
    }

    fun coachRating(prestige: Int, seed: Long): Int = (40 + prestige / 2 + Random(seed).nextInt(-8, 9)).coerceIn(30, 95)

    /** Seed for a computer team in a given season, so its roster is the same every time it is generated. */
    fun teamSeed(worldSeed: Long, teamId: String, season: Int): Long = worldSeed xor (teamId.hashCode().toLong() shl 20) xor season.toLong()

    /** Team overall for a computer team this season (its saved rating, else the pack's real rating). */
    fun ratingFor(info: TeamInfo, prestigeNow: Int, ratingNow: Int): Int = when {
        ratingNow > 0 -> ratingNow
        prestigeNow != info.prestige -> (58 + prestigeNow * 0.36).toInt()
        else -> info.overall
    }

    /** A computer team's game roster. [growthWeeks] = game weeks of in-season development so far (see [com.pocketcoach.engine.season.Development]). */
    fun aiTeam(info: TeamInfo, worldSeed: Long, season: Int, prestigeNow: Int = info.prestige, idBase: Int = 900_000, ratingNow: Int = 0, growthWeeks: Int = 0): GameTeam {
        val seed = teamSeed(worldSeed, info.id, season)
        val rating = ratingFor(info, prestigeNow, ratingNow)
        val real = com.pocketcoach.engine.data.DataPackLoader.rosters()[info.id]
        val baseSeason = com.pocketcoach.engine.data.DataPackLoader.load().season
        val fresh = if (!real.isNullOrEmpty() && season >= baseSeason) {
            RosterGen.fromReal(real, rating + (info.offOverall - info.overall), rating + (info.defOverall - info.overall), info.state, seed, idBase, season - baseSeason)
        } else RosterGen.generate(prestigeNow, info.state, seed, idBase)
        val players = com.pocketcoach.engine.season.Development.growComputerRoster(fresh, seed, growthWeeks)
        return GameTeam(
            info = info,
            players = players,
            depth = bestDepth(players),
            offenseCoach = coachRating(prestigeNow, seed + 1),
            defenseCoach = coachRating(prestigeNow, seed + 2),
            defTendencies = defTendencies(seed),
            offTendencies = offTendencies(seed),
        )
    }
}
