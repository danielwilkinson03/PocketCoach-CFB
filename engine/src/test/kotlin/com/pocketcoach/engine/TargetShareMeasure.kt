package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.*
import kotlin.random.Random

/**
 * How catches and receiving yards spread across a team's players, over many computer-coached games:
 * the top receiver's share, how often one player has a monster game, and the rushing share of the top back.
 */
object TargetShareMeasure {
    class Result(val v: Map<String, Double>) {
        operator fun get(k: String) = v.getValue(k)
        override fun toString() = v.entries.joinToString("\n") { "  %-22s %.3f".format(it.key, it.value) }
    }

    fun measure(games: Int, seed: Long = 21L): Result {
        val pack = DataPackLoader.load()
        val fbs = pack.teams
        val rng = Random(seed)
        var teamGames = 0
        var topRecShare = 0.0; var topYdsShare = 0.0; var topRec = 0.0; var topYds = 0.0
        var rec10 = 0; var rec13 = 0; var yds200 = 0; var yds250 = 0; var maxRec = 0; var maxYds = 0
        val roleShare = linkedMapOf<String, Double>(); var receivers3 = 0.0; var topRushShare = 0.0; var rush200 = 0; var teRbShare = 0.0
        repeat(games) { i ->
            val h = fbs[rng.nextInt(fbs.size)]; var a = fbs[rng.nextInt(fbs.size)]
            while (a.id == h.id) a = fbs[rng.nextInt(fbs.size)]
            val home = TeamFactory.aiTeam(h, 1L + i, 2026, idBase = 100_000)
            val away = TeamFactory.aiTeam(a, 2L + i, 2026, idBase = 200_000)
            val g = GameSim(GameSetup(home, away, TeamSide.HOME, true, true, true, PlayMode.QUICK_SIM, seed * 1000 + i))
            g.simToEnd()
            for (side in TeamSide.entries) {
                val t = g.team(side)
                val players = t.players.associateBy { it.id }
                val lines = g.playerStats.filterKeys { it in players }
                val totRec = lines.values.sumOf { it.rec }; val totYds = lines.values.sumOf { it.recYds }
                if (totRec < 5) continue
                teamGames++
                val byRec = lines.values.maxBy { it.rec }; val byYds = lines.values.maxBy { it.recYds }
                topRecShare += byRec.rec.toDouble() / totRec; topYdsShare += byYds.recYds.toDouble() / totYds.coerceAtLeast(1)
                topRec += byRec.rec; topYds += byYds.recYds
                if (byRec.rec >= 10) rec10++; if (byRec.rec >= 13) rec13++
                if (byYds.recYds >= 200) yds200++; if (byYds.recYds >= 250) yds250++
                maxRec = maxOf(maxRec, byRec.rec); maxYds = maxOf(maxYds, byYds.recYds)
                receivers3 += lines.values.count { it.rec >= 3 }
                teRbShare += lines.filter { (id, _) -> players[id]!!.position.name in setOf("TE", "RB") }.values.sumOf { it.rec }.toDouble() / totRec
                val wrs = t.starters(com.pocketcoach.engine.model.Position.WR, 3)
                val roles = listOf("WR1" to wrs.getOrNull(0), "WR2" to wrs.getOrNull(1), "WR3" to wrs.getOrNull(2),
                    "TE1" to t.starters(com.pocketcoach.engine.model.Position.TE, 1).firstOrNull(), "RB1" to t.rb)
                for ((k, p) in roles) if (p != null) roleShare[k] = (roleShare[k] ?: 0.0) + (lines[p.id]?.rec ?: 0).toDouble() / totRec
                val rushers = lines.filter { (id, _) -> players[id]!!.position.name != "QB" }.values
                val totRush = rushers.sumOf { it.rushAtt }
                if (totRush > 0) topRushShare += rushers.maxOf { it.rushAtt }.toDouble() / totRush
                if (lines.values.any { it.rushYds >= 200 }) rush200++
            }
        }
        val n = teamGames.toDouble()
        return Result(linkedMapOf(
            "topRecShare" to topRecShare / n, "topYdsShare" to topYdsShare / n,
            "topRecPerGame" to topRec / n, "topYdsPerGame" to topYds / n,
            "rec10+%" to rec10 * 100 / n, "rec13+%" to rec13 * 100 / n,
            "yds200+%" to yds200 * 100 / n, "yds250+%" to yds250 * 100 / n,
            "maxRec" to maxRec.toDouble(), "maxYds" to maxYds.toDouble(),
            "playersWith3+rec" to receivers3 / n, "teRbRecShare" to teRbShare / n,
            *roleShare.map { "share" + it.key to it.value / n }.toTypedArray(),
            "topRbCarryShare" to topRushShare / n, "rush200+%" to rush200 * 100 / n,
        ))
    }
}
