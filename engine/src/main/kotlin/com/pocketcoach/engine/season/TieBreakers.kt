package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.DataPackLoader
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.random.Random

/** One step of a conference tiebreaker procedure. */
enum class TieStep(val label: String) {
    /** Two teams: who won the meeting. More teams: record among them if all played each other, else a team that beat (or lost to) all the others. */
    HEAD_TO_HEAD("head-to-head result"),
    /** Record among the tied teams, only if every tied team played every other one (Pac-12). */
    ROUND_ROBIN("head-to-head record"),
    /** Record in games among the tied teams, if they all played the same number of them (Sun Belt, Conference USA). */
    GROUP_RECORD("record among the tied teams"),
    /** Win percentage against the conference opponents all tied teams played. */
    COMMON_OPPONENTS("record against common opponents"),
    /** Record against the highest-placed common opponent, then the next one down the standings. */
    COMMON_BY_PLACE("record against the top common opponents"),
    /** Combined conference win percentage of every conference opponent (strength of schedule). */
    OPPONENT_WIN_PCT("strength of conference schedule"),
    /** SEC: scoring margin with offense capped at 42 and defense at 48 a game, against opponents' averages. */
    CAPPED_MARGIN("capped scoring margin"),
    /** Big 12: most total wins in the regular season. */
    TOTAL_WINS("total wins"),
    /** SportSource Analytics Team Rating Score (the game's power rating stands in). */
    TEAM_RATING("team rating score"),
    /** Composite of computer rankings (SP+, SOR, KPI; the game's power rating stands in). */
    COMPUTER_AVG("computer rankings"),
    /** Higher College Football Playoff ranking (ranked teams only). */
    CFP_RANK("playoff ranking"),
    /** Higher playoff ranking for a ranked team that did not lose its last regular-season game. */
    CFP_RANK_WON_LAST("playoff ranking"),
    /** Overall win percentage against FBS teams (one FCS win counts). */
    OVERALL_FBS_PCT("overall record"),
    /** Sun Belt: record inside the division. */
    DIVISION_PCT("division record"),
    /** Sun Belt: record against the next-best division team, then down the division. */
    DIVISION_BY_PLACE("record against the top division teams"),
    /** Sun Belt: record against common opponents from the other division. */
    COMMON_NONDIVISION("record against common cross-division opponents"),
    /** Random draw (or coin toss) by the commissioner. */
    DRAW("random draw"),
}

@Serializable
class ConferenceRules(
    val conference: String,
    /** Short name for tight spaces ("MWC"); blank when the full name is already short. */
    val short: String = "",
    /** One of the power conferences (automatic playoff bid for its champion, bigger budgets and pull). */
    val power: Boolean = false,
    val source: String = "",
    val twoTeam: List<TieStep> = DEFAULT,
    val multiTeam: List<TieStep> = DEFAULT,
    /** ACC: a team with a different number of conference games joins a tie when its wins or losses match. */
    val unevenGamesJoinTie: Boolean = false,
    /** Division name to its schools (the two division champions play for the title). */
    val divisions: Map<String, List<String>> = emptyMap(),
) {
    companion object {
        val DEFAULT = listOf(TieStep.HEAD_TO_HEAD, TieStep.COMMON_OPPONENTS, TieStep.COMMON_BY_PLACE, TieStep.OPPONENT_WIN_PCT, TieStep.TEAM_RATING, TieStep.DRAW)
    }
}

@Serializable
class PlayoffRules(val note: String = "", val autoBidIfTop12: List<String> = emptyList())

@Serializable
class PackConferenceRules(
    val note: String = "",
    val season: Int = 0,
    val playoff: PlayoffRules = PlayoffRules(),
    val conferences: List<ConferenceRules> = emptyList(),
)

/** A conference table with how its ties were broken. */
class Standings(val table: List<TeamSeason>, private val splits: List<Split>, val divisionOf: Map<String, String>) {
    /** One tiebreaker decision: every team in [above] finished ahead of every team in [below] because of [step]. */
    class Split(val above: Set<String>, val below: Set<String>, val step: TieStep)

    /** The step that put [a] ahead of [b], or null when their records already did. */
    fun decidedBy(a: String, b: String): TieStep? = splits.firstOrNull { a in it.above && b in it.below }?.step
}

/**
 * Real conference standings: teams are ordered by conference win percentage, and ties are broken with each
 * conference's own published procedure (datapack/conference_rules.json). Multi-team ties follow the real
 * restart rule: once a step separates teams, the groups left start again at step 1, and two teams left use
 * the two-team procedure.
 */
object TieBreakers {
    private val json = Json { ignoreUnknownKeys = true }
    private val pack by lazy {
        DataPackLoader.text("conference_rules.json")?.let { json.decodeFromString(PackConferenceRules.serializer(), it) } ?: PackConferenceRules()
    }

    fun rules(conference: String): ConferenceRules = pack.conferences.firstOrNull { it.conference == conference } ?: ConferenceRules(conference)
    fun playoffRules(): PlayoffRules = pack.playoff

    /** The power conferences, as the data pack marks them. */
    fun powerConferences(): Set<String> = pack.conferences.filter { it.power }.map { it.conference }.toSet()

    /** A league's short name for tight spaces ("MWC"), from the data pack; the full name when it has none. */
    fun shortName(conference: String): String = rules(conference).short.ifBlank { conference }

    /** A league's rules with its divisions matched to this career's members (after realignment). */
    fun rules(c: Career, conference: String): ConferenceRules {
        val r = rules(conference)
        if (r.divisions.isEmpty()) return r
        return ConferenceRules(r.conference, r.short, r.power, r.source, r.twoTeam, r.multiTeam, r.unevenGamesJoinTie, Realignment.divisions(c, conference, r.divisions))
    }

    fun standings(c: Career, conference: String): Standings {
        val rules = rules(c, conference)
        val teams = c.teams.filter { c.info(it.id).conference == conference }
        val ctx = Ctx(c, rules, teams)
        if (rules.divisions.isEmpty()) return Standings(ctx.rank(teams), ctx.splits, emptyMap())
        // Divisions: each division is ranked on its own and the two champions meet in the title game.
        val divOf = rules.divisions.flatMap { (d, ids) -> ids.map { it to d } }.toMap()
        val byDiv = teams.groupBy { divOf[it.id] ?: "" }.mapValues { (_, list) -> ctx.rank(list) }
        val champs = ctx.rank(byDiv.values.mapNotNull { it.firstOrNull() })
        val rest = byDiv.values.flatMap { it.drop(1) }
        val restOrder = byDiv.values.flatMap { it.drop(1).withIndex().map { (i, t) -> t.id to i } }.toMap()
        val restSorted = rest.sortedWith(compareByDescending<TeamSeason> { ctx.pct(it) }.thenBy { restOrder[it.id] ?: 0 })
        return Standings(champs + restSorted, ctx.splits, divOf)
    }

    /** One line saying why [winner] got the spot over [loser], when a tiebreaker decided it. */
    fun explain(c: Career, conference: String, winner: String, loser: String): String? {
        val s = standings(c, conference)
        val step = s.decidedBy(winner, loser) ?: return null
        return "${c.info(winner).school} wins the tiebreaker over ${c.info(loser).school} (${step.label})."
    }

    private class Ctx(val c: Career, val rules: ConferenceRules, val confTeams: List<TeamSeason>) {
        val splits = mutableListOf<Standings.Split>()
        val ids = confTeams.map { it.id }.toSet()
        val confGames = c.schedule.filter { it.played && it.conference && it.homeId in ids && it.awayId in ids && !Postseason.isPostseasonGame(c, it) }
        val byId = confTeams.associateBy { it.id }
        val power by lazy { SeasonEngine.powerScores(c).associate { it.first.id to it.second } }

        fun games(id: String) = confGames.filter { it.involves(id) }
        fun pct(t: TeamSeason): Double {
            val g = t.confWins + t.confLosses
            return if (g == 0) 0.0 else t.confWins.toDouble() / g
        }

        /** Orders [list] by conference win percentage, breaking each tie with the rules. */
        fun rank(list: List<TeamSeason>): List<TeamSeason> {
            val left = list.sortedByDescending { pct(it) }.toMutableList()
            val out = mutableListOf<TeamSeason>()
            while (left.isNotEmpty()) {
                val top = pct(left[0])
                val group = left.filter { pct(it) == top }.toMutableList()
                if (rules.unevenGamesJoinTie) {
                    val n = group.map { it.confWins + it.confLosses }.toSet()
                    group += left.filter { t -> t !in group && (t.confWins + t.confLosses) !in n &&
                        group.any { it.confWins == t.confWins || it.confLosses == t.confLosses } && t.confWins + t.confLosses > 0 }
                }
                // Before anyone in the group has played a league game, the table is just the poll order.
                val ordered = if (group.all { it.confWins + it.confLosses == 0 }) group.sortedWith(preseason) else breakTie(group.map { it.id }).map { byId[it]!! }
                out += ordered
                left.removeAll(ordered.toSet())
            }
            return out
        }

        private val preseason = compareBy<TeamSeason> { if (it.rank == 0) 99 else it.rank }.thenByDescending { it.strength }

        fun breakTie(group: List<String>): List<String> {
            if (group.size <= 1) return group
            val steps = if (group.size == 2) rules.twoTeam else rules.multiTeam
            for (step in steps) {
                if (step == TieStep.DRAW) return draw(group)
                val v = values(step, group) ?: continue
                val best = group.maxOf { v[it] ?: 0.0 }
                val top = group.filter { (v[it] ?: 0.0) >= best - 1e-9 }
                if (top.size == group.size) continue
                val below = group - top.toSet()
                splits += Standings.Split(top.toSet(), below.toSet(), step)
                return breakTie(top) + breakTie(below)
            }
            return draw(group)
        }

        private fun draw(group: List<String>): List<String> {
            val seed = c.worldSeed + c.season * 7919L + rules.conference.hashCode() + group.sorted().hashCode()
            val order = group.sorted().shuffled(Random(seed))
            for (i in 0 until order.size - 1) splits += Standings.Split(setOf(order[i]), order.drop(i + 1).toSet(), TieStep.DRAW)
            return order
        }

        /** Wins and games for [id] against the teams in [opps] (conference games only). */
        private fun recordVs(id: String, opps: Set<String>): Pair<Int, Int> {
            val g = games(id).filter { it.opponentOf(id) in opps }
            return g.count { it.winnerId() == id } to g.size
        }

        private fun pctVs(id: String, opps: Set<String>): Double? {
            val (w, n) = recordVs(id, opps)
            return if (n == 0) null else w.toDouble() / n
        }

        private fun opponents(id: String) = games(id).map { it.opponentOf(id) }.toSet()

        private fun common(group: List<String>, filter: (String, String) -> Boolean = { _, _ -> true }): Set<String> =
            group.map { id -> opponents(id).filter { filter(id, it) }.toSet() }.reduce { a, b -> a intersect b } - group.toSet()

        /** Each team's score for [step] (higher is better), or null when the step cannot apply. */
        fun values(step: TieStep, group: List<String>): Map<String, Double>? = when (step) {
            TieStep.HEAD_TO_HEAD -> headToHead(group, allowSweep = true)
            TieStep.ROUND_ROBIN -> headToHead(group, allowSweep = false)
            TieStep.GROUP_RECORD -> {
                val recs = group.associateWith { recordVs(it, group.toSet() - it) }
                if (recs.values.any { it.second == 0 } || recs.values.map { it.second }.toSet().size > 1) null
                else recs.mapValues { it.value.first.toDouble() / it.value.second }
            }
            TieStep.COMMON_OPPONENTS -> common(group).takeIf { it.isNotEmpty() }?.let { opps -> group.associateWith { pctVs(it, opps) ?: 0.0 } }
            TieStep.COMMON_NONDIVISION -> {
                val div = rules.divisions.flatMap { (d, l) -> l.map { it to d } }.toMap()
                common(group) { me, opp -> div[me] != div[opp] }.takeIf { it.isNotEmpty() }?.let { opps -> group.associateWith { pctVs(it, opps) ?: 0.0 } }
            }
            TieStep.COMMON_BY_PLACE -> byPlace(group, common(group))
            TieStep.DIVISION_PCT -> {
                val div = rules.divisions.values.firstOrNull { group.first() in it }?.toSet() ?: emptySet()
                group.associateWith { pctVs(it, div - it) ?: 0.0 }
            }
            TieStep.DIVISION_BY_PLACE -> {
                val div = rules.divisions.values.firstOrNull { group.first() in it }?.toSet() ?: emptySet()
                byPlace(group, common(group) intersect div)
            }
            TieStep.OPPONENT_WIN_PCT -> group.associateWith { id ->
                val opp = games(id).map { byId[it.opponentOf(id)]!! }
                val w = opp.sumOf { it.confWins }; val n = opp.sumOf { it.confWins + it.confLosses }
                if (n == 0) 0.0 else w.toDouble() / n
            }
            TieStep.CAPPED_MARGIN -> cappedMargin(group)
            TieStep.TOTAL_WINS -> group.associateWith { id ->
                c.schedule.count { it.played && !Postseason.isPostseasonGame(c, it) && it.week <= c.regularWeeks && it.winnerId() == id }.toDouble()
            }
            TieStep.TEAM_RATING, TieStep.COMPUTER_AVG -> group.associateWith { power[it] ?: 0.0 }
            TieStep.CFP_RANK -> rankValues(group, needWin = false)
            TieStep.CFP_RANK_WON_LAST -> rankValues(group, needWin = true)
            TieStep.OVERALL_FBS_PCT -> group.associateWith { id ->
                val g = c.schedule.filter { it.played && !Postseason.isPostseasonGame(c, it) && it.involves(id) }
                val fbs = g.filter { it.fcsName.isEmpty() && c.ts(it.opponentOf(id)) != null }
                val fcsWin = if (g.any { (it.fcsName.isNotEmpty() || c.ts(it.opponentOf(id)) == null) && it.winnerId() == id }) 1 else 0
                val n = fbs.size + fcsWin
                if (n == 0) 0.0 else (fbs.count { it.winnerId() == id } + fcsWin).toDouble() / n
            }
            TieStep.DRAW -> null
        }

        private fun headToHead(group: List<String>, allowSweep: Boolean): Map<String, Double>? {
            val set = group.toSet()
            if (group.size == 2) {
                val (a, b) = group
                val (w, n) = recordVs(a, setOf(b))
                if (n == 0) return null
                return mapOf(a to (w - (n - w)).toDouble(), b to ((n - w) - w).toDouble())
            }
            val allMet = group.all { id -> (set - id).all { o -> games(id).any { it.opponentOf(id) == o } } }
            if (allMet) return group.associateWith { pctVs(it, set - it) ?: 0.0 }
            if (!allowSweep) return null
            // Not a round robin: a team that beat every other tied team advances; one that lost to all drops out.
            return group.associateWith { id ->
                val others = set - id
                val beatAll = others.all { o -> games(id).filter { it.opponentOf(id) == o }.let { g -> g.isNotEmpty() && g.all { it.winnerId() == id } } }
                val lostAll = others.all { o -> games(id).filter { it.opponentOf(id) == o }.let { g -> g.isNotEmpty() && g.all { it.winnerId() == o } } }
                if (beatAll) 1.0 else if (lostAll) -1.0 else 0.0
            }
        }

        /** Record against the best common opponent, then the next one down (teams tied in the table count together). */
        private fun byPlace(group: List<String>, opps: Set<String>): Map<String, Double>? {
            if (opps.isEmpty()) return null
            val tiers = opps.map { byId[it]!! }.groupBy { pct(it) }.toSortedMap(compareByDescending { it }).values
            for (tier in tiers) {
                val set = tier.map { it.id }.toSet()
                val v = group.associateWith { pctVs(it, set) ?: 0.0 }
                if (v.values.toSet().size > 1) return v
            }
            return group.associateWith { 0.0 }
        }

        private fun cappedMargin(group: List<String>): Map<String, Double> {
            fun scored(g: ScheduledGame, id: String) = if (g.homeId == id) g.homeScore!! else g.awayScore!!
            fun avgFor(id: String) = games(id).map { minOf(scored(it, id), 42) }.average().takeIf { !it.isNaN() } ?: 0.0
            fun avgAgainst(id: String) = games(id).map { minOf(scored(it, it.opponentOf(id)), 48) }.average().takeIf { !it.isNaN() } ?: 0.0
            return group.associateWith { id ->
                games(id).sumOf { g ->
                    val opp = g.opponentOf(id)
                    val off = minOf(scored(g, id), 42) - avgAgainst(opp)
                    val def = avgFor(opp) - minOf(scored(g, opp), 48)
                    off + def
                }
            }
        }

        private fun rankValues(group: List<String>, needWin: Boolean): Map<String, Double>? {
            val v = group.associateWith { id ->
                val t = byId[id]!!
                val last = c.schedule.filter { it.played && !Postseason.isPostseasonGame(c, it) && it.week <= c.regularWeeks && it.involves(id) }.maxByOrNull { it.week }
                // The committee's latest ranking once it is out; the poll before that.
                val rank = Committee.rankOf(c, id) ?: t.rank
                val ok = rank in 1..25 && (!needWin || last == null || last.winnerId() == id)
                if (ok) (100 - rank).toDouble() else 0.0
            }
            return v.takeIf { m -> m.values.any { it > 0 } }
        }
    }
}
