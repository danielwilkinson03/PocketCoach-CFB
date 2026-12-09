package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.*
import kotlin.random.Random

/**
 * Averages per team per game over many random FBS matchups, simmed start to finish by the computer coaches,
 * for comparing with real FBS season totals (see [SimRealismTest.seasonAveragesMatchRealFbs]).
 * Run `SimRealismTest` with `-i` to print every number.
 */
object RealismMeasure {
    class Avg(val values: Map<String, Double>) {
        operator fun get(k: String) = values.getValue(k)
        override fun toString() = values.entries.joinToString("\n") { "  %-16s %.2f".format(it.key, it.value) }
    }

    fun measure(games: Int, seed: Long = 11L): Avg {
        val pack = DataPackLoader.load()
        val fbs = pack.teams
        val rng = Random(seed)
        val sum = linkedMapOf<String, Double>()
        fun add(k: String, v: Number) { sum[k] = (sum[k] ?: 0.0) + v.toDouble() }
        var teamGames = 0
        repeat(games) { i ->
            val h = fbs[rng.nextInt(fbs.size)]; var a = fbs[rng.nextInt(fbs.size)]
            while (a.id == h.id) a = fbs[rng.nextInt(fbs.size)]
            val home = TeamFactory.aiTeam(h, 1L + i, 2026, idBase = 100_000)
            val away = TeamFactory.aiTeam(a, 2L + i, 2026, idBase = 200_000)
            val g = GameSim(GameSetup(home, away, TeamSide.HOME, true, true, true, PlayMode.QUICK_SIM, seed * 1000 + i))
            g.simToEnd()
            for (side in TeamSide.entries) {
                teamGames++
                val s = g.stats(side)
                add("points", g.score(side))
                add("plays", s.plays); add("rushAtt", s.rushAtt); add("passAtt", s.passAtt); add("passComp", s.passComp)
                add("rushYds", s.rushYds); add("passYds", s.passYds); add("totalYds", s.totalYds)
                add("firstDowns", s.firstDowns); add("sacks", s.sacks); add("turnovers", s.turnovers)
                add("3rdAtt", s.thirdAtt); add("3rdConv", s.thirdConv); add("4thAtt", s.fourthAtt); add("4thConv", s.fourthConv)
                add("penalties", s.penalties); add("penaltyYds", s.penaltyYds)
                val mine = g.plays.filter { it.offense == side }
                add("punts", mine.count { it.kind == PlayKind.PUNT })
                val fgs = mine.filter { it.kind == PlayKind.FIELD_GOAL }
                for (f in fgs) { val d = 117 - f.ballOn; val bk = when { d < 30 -> "fg<30"; d < 40 -> "fg30s"; d < 50 -> "fg40s"; else -> "fg50+" }
                    add(bk + "Att", 1); if (GameEvent.FIELD_GOAL in f.events) add(bk + "Made", 1) }
                add("kPow", g.team(side).kicker.ratings.kickPower); add("kAcc", g.team(side).kicker.ratings.kickAccuracy)
                for (d in 1..3) { val sn = mine.filter { it.kind == PlayKind.SCRIMMAGE && it.down == d && it.quarterNumber <= 4 && it.overtime == 0 }
                    add("d${d}snaps", sn.size); add("d${d}runs", sn.count { it.type == PlayType.RUN || (it.type == PlayType.FUMBLE_LOST && it.text.contains("fumbles!") && !it.text.contains("catches")) }) }
                add("fgAtt", fgs.size); add("fgMade", fgs.count { GameEvent.FIELD_GOAL in it.events })
                // Kicked extra points only: two-point tries and re-snaps after a penalty are PAT plays too, but not kicks.
                val pats = mine.filter { it.kind == PlayKind.PAT && (GameEvent.PAT_GOOD in it.events || GameEvent.PAT_MISSED in it.events) }
                add("patAtt", pats.size); add("patMade", pats.count { GameEvent.PAT_GOOD in it.events })
                add("tds", mine.count { GameEvent.TOUCHDOWN in it.events })
                add("ints", mine.count { it.type == PlayType.INTERCEPTION })
                val myDrives = g.drives.filter { it.team == side }
                add("drives", myDrives.size)
                val rz = myDrives.filter { d -> mine.any { it.drive == d.index && it.kind == PlayKind.SCRIMMAGE && it.ballOn >= 80 } }
                add("rzTrips", rz.size); add("rzTd", rz.count { it.result == "Touchdown" })
                add("rzScore", rz.count { it.result == "Touchdown" || it.result == "Field goal" })
                add("topSeconds", g.possessionSeconds(side))
                add("kickoffs", g.plays.count { it.kind == PlayKind.KICKOFF && it.offense == side })
                add("twoPt", g.moments.count { it.kind == MomentKind.TRY && it.side == side && it.call == PatChoice.TWO.name })
            }
        }
        val per = sum.mapValues { it.value / teamGames }.toMutableMap()
        val raw = sum
        per["comp%"] = raw.getValue("passComp") * 100 / raw.getValue("passAtt")
        per["ypc"] = raw.getValue("rushYds") / raw.getValue("rushAtt")
        per["ypa"] = raw.getValue("passYds") / raw.getValue("passAtt")
        per["ypp"] = raw.getValue("totalYds") / raw.getValue("plays")
        per["3rd%"] = raw.getValue("3rdConv") * 100 / raw.getValue("3rdAtt")
        per["4th%"] = raw.getValue("4thConv") * 100 / raw.getValue("4thAtt").coerceAtLeast(1.0)
        per["fg%"] = raw.getValue("fgMade") * 100 / raw.getValue("fgAtt").coerceAtLeast(1.0)
        per["pat%"] = raw.getValue("patMade") * 100 / raw.getValue("patAtt").coerceAtLeast(1.0)
        per["rzScore%"] = raw.getValue("rzScore") * 100 / raw.getValue("rzTrips")
        per["rzTd%"] = raw.getValue("rzTd") * 100 / raw.getValue("rzTrips")
        for (d in 1..3) per["d${d}run%"] = raw.getValue("d${d}runs") * 100 / raw.getValue("d${d}snaps")
        for (bk in listOf("fg<30", "fg30s", "fg40s", "fg50+")) per[bk + "%"] = (raw[bk + "Made"] ?: 0.0) * 100 / (raw[bk + "Att"] ?: 1.0)
        return Avg(per)
    }
}
