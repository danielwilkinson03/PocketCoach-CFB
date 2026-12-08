package com.pocketcoach.engine.sim

import com.pocketcoach.engine.data.RosterGen
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.TeamInfo
import com.pocketcoach.engine.model.injuryStatus
import kotlin.random.Random

/** Builds [GameTeam]s for games, including computer teams generated on the fly from a seed. */
object TeamFactory {
    fun bestDepth(players: List<Player>): Map<Position, List<Int>> =
        Position.entries.associateWith { pos ->
            players.filter { it.plays(pos) }
                // Out players (hurt, suspended or ineligible) go to the bottom; a questionable starter keeps his spot (he plays if he suits up).
                .sortedWith(compareBy<Player> { it.injuryStatus == com.pocketcoach.engine.model.InjuryStatus.OUT || it.suspended || it.academicHold }.thenByDescending { it.overallAt(pos) })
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

    /**
     * A computer team's roster this season. Real rosters age one class a year from the data pack's season (see
     * [RosterGen.realRoster]): the same players come back older and better, with a new freshman class each year.
     * [growthWeeks] = game weeks of in-season development so far (see [com.pocketcoach.engine.season.Development]).
     * Also returns the juniors who will leave early for the NFL draft after this season.
     */
    fun aiRoster(info: TeamInfo, worldSeed: Long, season: Int, prestigeNow: Int = info.prestige, idBase: Int = 900_000, ratingNow: Int = 0, growthWeeks: Int = 0): RosterGen.AgedRoster {
        val seed = teamSeed(worldSeed, info.id, season)
        val rating = ratingFor(info, prestigeNow, ratingNow)
        val real = com.pocketcoach.engine.data.DataPackLoader.rosters()[info.id]
        val baseSeason = com.pocketcoach.engine.data.DataPackLoader.load().season
        val fresh = if (!real.isNullOrEmpty() && season >= baseSeason) {
            // The roster's players come from a seed that never changes for the team, so they carry over year to year.
            RosterGen.realRoster(real, info.offOverall, info.defOverall, rating + (info.offOverall - info.overall), rating + (info.defOverall - info.overall),
                info.state, teamSeed(worldSeed, info.id, baseSeason), idBase, season - baseSeason)
        } else RosterGen.AgedRoster(RosterGen.generate(prestigeNow, info.state, seed, idBase), emptySet())
        return RosterGen.AgedRoster(com.pocketcoach.engine.season.Development.growComputerRoster(fresh.players, seed, growthWeeks), fresh.earlyEntrants)
    }

    /** A computer team's game roster. [growthWeeks] = game weeks of in-season development so far (see [com.pocketcoach.engine.season.Development]). */
    fun aiTeam(info: TeamInfo, worldSeed: Long, season: Int, prestigeNow: Int = info.prestige, idBase: Int = 900_000, ratingNow: Int = 0, growthWeeks: Int = 0): GameTeam {
        val seed = teamSeed(worldSeed, info.id, season)
        val players = aiRoster(info, worldSeed, season, prestigeNow, idBase, ratingNow, growthWeeks).players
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
