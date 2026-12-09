package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.League
import com.pocketcoach.engine.season.OffseasonStep
import com.pocketcoach.engine.season.Pros
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode

/**
 * Runs a long career with the user at a small school and records how the rest of the country changes, to check
 * that computer programs rise and fall like real ones (see [LeagueTest]). Prints a summary when [verbose].
 */
object LeagueMeasure {
    class Season(val year: Int, val top25: List<String>, val champion: String?, val rating: Map<String, Int>, val prestige: Map<String, Int>, val classTop: List<String>,
        /** Players drafted from each school in the NFL draft after this season. */
        val draftPicks: Map<String, Int> = emptyMap())

    class Result(val seasons: List<Season>, val brand: Map<String, Int>) {
        /** Average number of last season's final top 25 who are in this season's final top 25. */
        val top25Overlap get() = seasons.zipWithNext { a, b -> a.top25.count { it in b.top25 } }.average()
        val champions get() = seasons.mapNotNull { it.champion }
        val topTenTeams get() = seasons.flatMap { it.top25.take(10) }.toSet().size
        fun finishes(id: String) = seasons.map { s -> s.top25.indexOf(id).let { if (it < 0) 30 else it + 1 } }
        fun ratingSpread(i: Int): Pair<Double, Double> {
            val r = seasons[i].rating.values.map { it.toDouble() }
            val m = r.average()
            return m to kotlin.math.sqrt(r.sumOf { (it - m) * (it - m) } / r.size)
        }
        fun summary(): String = buildString {
            appendLine("seasons=${seasons.size} top25 YoY overlap=${"%.1f".format(top25Overlap)} distinct champions=${champions.toSet().size} titles=${champions.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(6)}")
            appendLine("distinct top-10 teams=$topTenTeams")
            appendLine("rating mean/sd first=${ratingSpread(0)} last=${ratingSpread(seasons.size - 1)}  top5 last=${seasons.last().rating.entries.sortedByDescending { it.value }.take(8)}")
            val blue = brand.entries.sortedByDescending { it.value }.take(12).map { it.key }
            for (id in blue) appendLine("  %-18s ratings %s".format(id, seasons.map { it.rating[id] }.chunked(5).map { it.filterNotNull().average().toInt() }) + " finishes " + finishes(id).joinToString(",") { if (it == 30) "-" else "$it" })
            val first = seasons.first().rating; val last = seasons.last().rating
            val moves = first.keys.map { it to (last[it]!! - first[it]!!) }.sortedBy { it.second }
            appendLine("biggest falls ${moves.take(8)}")
            appendLine("biggest rises ${moves.takeLast(8).reversed()}")
            appendLine("top5 avg by year " + seasons.map { s -> s.rating.values.sortedDescending().take(5).average().toInt() } + " mean " + seasons.map { s -> s.rating.values.average().toInt() } + " bottom10 " + seasons.map { s -> s.rating.values.sorted().take(10).average().toInt() })
            appendLine("class No.1 by year ${seasons.map { it.classTop.firstOrNull() }}")
        }
    }

    fun run(years: Int, seed: Long = 21L, team: String = "kent-state"): Result {
        val pack = DataPackLoader.load()
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, Role.OC, Difficulty.NO_FIRING, seed)
        val out = mutableListOf<Season>()
        repeat(years) {
            val rating = c.teams.associate { it.id to it.rating }
            val prestige = c.teams.associate { it.id to it.prestige }
            playSeason(c)
            val top = SeasonEngine.powerScores(c).map { it.first.id }.take(25)
            val champ = c.champion
            SeasonEngine.beginOffseason(c, null)
            var guard = 0
            while (c.offseasonStep != OffseasonStep.DRAFT && guard++ < 20) SeasonEngine.advanceOffseason(c)
            val classes = League.topClasses(c, 5).map { it.first }
            while (c.offseasonStep != OffseasonStep.NONE && guard++ < 25) SeasonEngine.advanceOffseason(c) // summer, then the next season
            val draft = Pros.state(c).drafts.lastOrNull()?.picks.orEmpty().groupingBy { it.school }.eachCount()
            out += Season(c.season - 1, top, champ, rating, prestige, classes, draft)
        }
        return Result(out, pack.teams.associate { it.id to it.brand })
    }

    fun playSeason(c: Career) {
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 60) {
            if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); continue }
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
        SeasonEngine.reviewSeason(c)
    }
}
