package com.pocketcoach.engine.season

import kotlinx.serialization.Serializable
import kotlin.math.abs

/** One team in a committee release. */
@Serializable
class CommitteeEntry(
    val teamId: String,
    val rank: Int,
    /** Rank in the previous release (0 = not ranked then, or this is the first release). */
    val prev: Int,
    val record: String,
    /** Record against teams in this release's top 25, like "2-1". */
    val vsRanked: String,
    /** Strength of schedule, 1 = toughest in FBS. */
    val sos: Int,
    /** The committee's short reason for this spot. */
    val reason: String,
)

/** One weekly College Football Playoff ranking (25 teams) with the chair's comments. */
@Serializable
class CommitteeRelease(
    val season: Int,
    /** The game week just played when this ranking came out. */
    val week: Int,
    /** "Tue, Nov 3" or "Selection Sunday, Dec 6". */
    val label: String,
    /** 1 for the first release of the year. */
    val number: Int,
    val final: Boolean,
    val entries: List<CommitteeEntry>,
    /** What the committee chair said on the reveal show. */
    val chair: List<String>,
    /** "If the season ended today": the projected field by seed (final release: the real field). */
    val field: List<String>,
    /** Why each team in [field] is in: "SEC champion", "Group of 6 bid", "Notre Dame" or "" for an at-large pick. */
    val bids: List<String>,
    /** The first four teams left out. */
    val out: List<String>,
)

/** Every committee ranking of the current season (save version 13+). */
@Serializable
class CommitteeState(
    var season: Int = 0,
    val releases: MutableList<CommitteeRelease> = mutableListOf(),
    /** The newest release has not been opened yet. */
    var unseen: Boolean = false,
)

/**
 * The College Football Playoff selection committee: its own weekly top 25 from early November, separate from
 * the poll, and the final ranking on Selection Sunday that sets the playoff field and seeds.
 *
 * Like the real committee, it starts fresh every week (no preseason inertia, no prestige) and follows the
 * committee protocol: conference championships, strength of schedule, head-to-head results and results against
 * common opponents, then the eye test (how good the team really is). Wins over good teams count most and wins over
 * weak ones barely count, a loss to a strong team on the road costs much less than a loss to a weak one, the
 * schedule and the league a team plays in matter, and a team that beat a close rival on the field stays ahead of
 * it. So a one-loss Group of 6 champion usually lands around 8-20 and gets in on its automatic bid, behind
 * Power 4 teams with tougher schedules.
 */
object Committee {
    /** Rankings come out after the last five regular-season weeks (Nov 3 to Dec 1 in 2026), then on Selection Sunday. */
    const val WEEKLY_RELEASES = 5

    fun firstReleaseWeek(c: Career) = c.regularWeeks - WEEKLY_RELEASES + 1

    fun releases(c: Career): List<CommitteeRelease> =
        if (c.committee.season == c.season) c.committee.releases else emptyList()

    fun latest(c: Career): CommitteeRelease? = releases(c).lastOrNull()

    /** The latest committee rank this season (0 = unranked), or null before the first release. */
    fun rankOf(c: Career, id: String): Int? = latest(c)?.let { r -> r.entries.firstOrNull { it.teamId == id }?.rank ?: 0 }

    /** "No. 7 in the CFP rankings" style text for a team, or null before the first release or when unranked. */
    fun rankText(c: Career, id: String): String? = rankOf(c, id)?.takeIf { it > 0 }?.let { "No. $it" }

    /** The season is over: keep only the Selection Sunday ranking (the weekly ones are history; saves stay small). */
    fun closeSeason(c: Career) {
        val st = c.committee
        if (st.releases.size > 1) {
            val last = st.releases.last()
            st.releases.clear()
            st.releases += last
        }
        st.unseen = false
    }

    /** After each game week: publish this week's ranking when it's a release week. */
    fun weekly(c: Career) {
        if (c.phase != SeasonPhase.REGULAR) return
        if (c.week !in firstReleaseWeek(c)..c.regularWeeks) return
        publish(c, final = false)
    }

    /**
     * Selection Sunday, after the title games and [Postseason.markChampions]: the final ranking. Returns every team
     * in committee order (ranked teams first), which the playoff and the bowls are picked from.
     */
    fun selectionSunday(c: Career): List<TeamSeason> {
        val order = order(c)
        publish(c, final = true, order = order)
        return order
    }

    private fun publish(c: Career, final: Boolean, order: List<TeamSeason> = order(c)) {
        val st = c.committee
        if (st.season != c.season) { st.season = c.season; st.releases.clear() }
        // Selection Sunday runs after the calendar has moved on to bowl week; it belongs to title-game week.
        val week = if (final) c.week - 1 else c.week
        if (st.releases.any { it.week == week && it.final == final }) return
        val prev = st.releases.lastOrNull()
        val top = order.take(25)
        val rankOfId = top.withIndex().associate { (i, t) -> t.id to i + 1 }
        val sos = scheduleRanks(c, order)
        val entries = top.mapIndexed { i, t ->
            CommitteeEntry(
                t.id, i + 1, prev?.entries?.firstOrNull { it.teamId == t.id }?.rank ?: 0, t.record,
                vsRanked(c, t.id, rankOfId), sos[t.id] ?: 0, reason(c, t, i + 1, order, rankOfId, sos, final),
            )
        }
        val size = Postseason.playoffSize(c)
        val picked = pickField(c, order, size, final)
        val fieldIds = picked.map { it.first.id }
        val out = order.filter { it.id !in fieldIds }.take(4).map { it.id }
        val release = CommitteeRelease(
            c.season, week, dateLabel(c, week, final), st.releases.size + 1, final, entries,
            chair(c, entries, prev, picked, out, final), fieldIds, picked.map { it.second }, out,
        )
        st.releases += release
        // Keep the save small: releases older than the last two keep their ranking but drop the written reasons.
        for (i in 0 until st.releases.size - 2) {
            val old = st.releases[i]
            if (old.chair.isEmpty() && old.entries.all { it.reason.isEmpty() }) continue
            st.releases[i] = CommitteeRelease(old.season, old.week, old.label, old.number, old.final,
                old.entries.map { CommitteeEntry(it.teamId, it.rank, it.prev, it.record, it.vsRanked, it.sos, "") },
                emptyList(), old.field, old.bids, old.out)
        }
        st.unseen = true
        News.committeeOut(c, release)
    }

    // ---------- the ranking ----------

    /** Every FBS team in committee order: résumé score, then head-to-head between close teams. */
    fun order(c: Career): List<TeamSeason> {
        // Pass 1 judges opponents by the power rating; pass 2 judges them by the committee's own first pass.
        val first = scores(c, quality(c, SeasonEngine.powerScores(c).map { it.first }))
        val second = scores(c, quality(c, first.map { it.first }))
        return headToHead(c, second)
    }

    /** Each team's opponent quality, 1.0 for the best team in the country down to 0 for the worst. */
    private fun quality(c: Career, order: List<TeamSeason>): Map<String, Double> {
        val n = (order.size - 1).coerceAtLeast(1)
        return order.withIndex().associate { (i, t) -> t.id to 1.0 - i.toDouble() / n }
    }

    private fun scores(c: Career, q: Map<String, Double>): List<Pair<TeamSeason, Double>> {
        val confStrength = c.teams.groupBy { c.info(it.id).conference }.mapValues { (_, v) -> v.map { it.strength }.average() }
        return c.teams.map { t ->
            var s = 0.0
            val gs = games(c, t.id)
            for (g in gs) {
                val opp = g.opponentOf(t.id)
                val oq = q[opp] ?: 0.0 // FCS opponents count for almost nothing
                val fcs = c.ts(opp) == null
                val won = g.winnerId() == t.id
                val away = !g.neutral && g.awayId == t.id
                val margin = if (g.homeId == t.id) g.homeScore!! - g.awayScore!! else g.awayScore!! - g.homeScore!!
                // Who you beat: a win over a top-10 team is worth about ten over teams in the bottom half, so a
                // long run of empty wins can't match a résumé of real ones. A loss to a strong team costs far less
                // than a loss to a weak one.
                s += if (won) {
                    (if (fcs) 0.3 else 0.5 + 24.0 * oq * oq * oq) + (if (away) 0.8 else 0.0)
                } else {
                    -(20.0 - 12.0 * oq) + (if (away) 1.0 else 0.0) + (if (margin >= -7) 1.5 else 0.0)
                }
                s += margin.coerceIn(-21, 21) * 0.04 // game control, capped so running up the score earns nothing
            }
            // Strength of schedule: the average opponent, win or lose.
            if (gs.isNotEmpty()) s += 14.0 * gs.map { q[it.opponentOf(t.id)] ?: 0.0 }.average()
            // A Power 4 title is worth more than a Group of 6 one: the committee weighs who you beat to win it.
            val p4 = c.info(t.id).conference in Postseason.POWER4
            // The eye test (how good the team really is) and how strong its league is week to week.
            s += (if (t.confChampion) (if (p4) 6.0 else 2.5) else 0.0) + t.strength * 0.5 + (confStrength[c.info(t.id).conference] ?: 55.0) * 0.4
            t to s
        }.sortedByDescending { it.second }
    }

    /**
     * Head-to-head: when a team sits just behind a team it beat, with no more losses than that team plus one, the
     * committee puts it ahead. A few passes so a chain settles; each pair is only swapped once.
     */
    private fun headToHead(c: Career, scored: List<Pair<TeamSeason, Double>>): List<TeamSeason> {
        val list = scored.toMutableList()
        val swapped = mutableSetOf<Pair<String, String>>()
        repeat(3) {
            for (i in 1 until minOf(list.size, 40)) {
                val (above, sa) = list[i - 1]
                val (below, sb) = list[i]
                if (sa - sb > 10.0) continue
                if (beat(c, below.id, above.id) && !beat(c, above.id, below.id) && below.losses <= above.losses + 1) {
                    val key = below.id to above.id
                    if (key in swapped || (above.id to below.id) in swapped) continue
                    swapped += key
                    list[i - 1] = below to sa
                    list[i] = above to sb
                }
            }
        }
        return list.map { it.first }
    }

    private fun games(c: Career, id: String) = c.schedule.filter { it.played && it.involves(id) && !it.label.startsWith("Playoff") && it.label != "National Championship" && !isBowl(c, it) }

    private fun isBowl(c: Career, g: ScheduledGame) = g.week >= c.firstPostseasonWeek && g.label.isNotEmpty() && !g.label.endsWith("Championship")

    private fun beat(c: Career, a: String, b: String) = games(c, a).any { it.involves(b) && it.winnerId() == a }

    /** Strength of schedule ranks: average opponent quality by committee order, 1 = toughest. */
    private fun scheduleRanks(c: Career, order: List<TeamSeason>): Map<String, Int> {
        val q = quality(c, order)
        return c.teams.map { t ->
            val opps = games(c, t.id).map { q[it.opponentOf(t.id)] ?: 0.0 }
            t.id to (if (opps.isEmpty()) 0.0 else opps.average())
        }.sortedByDescending { it.second }.withIndex().associate { (i, p) -> p.first to i + 1 }
    }

    private fun vsRanked(c: Career, id: String, rankOf: Map<String, Int>): String {
        val g = games(c, id).filter { it.opponentOf(id) in rankOf }
        val w = g.count { it.winnerId() == id }
        return "$w-${g.size - w}"
    }

    // ---------- the field ----------

    /**
     * The playoff field from a committee order, by seed, with why each team is in. During the season the
     * highest-ranked team in each league stands in as its champion ("projected"). 2026 rules: the four Power 4
     * champions, the highest-ranked team from the other six leagues, Notre Dame if top 12, then at-large; seeded
     * straight by ranking. From 2027 (24 teams) the Power 4 champions and the best Group of 6 team; before 2026
     * the five best champions.
     */
    fun pickField(c: Career, order: List<TeamSeason>, size: Int, final: Boolean): List<Pair<TeamSeason, String>> {
        val conf = { t: TeamSeason -> c.info(t.id).conference }
        fun champ(t: TeamSeason) = if (final) t.confChampion else order.firstOrNull { conf(it) == conf(t) } === t
        val p4 = order.filter { champ(it) && conf(it) in Postseason.POWER4 }.distinctBy { conf(it) }.take(4)
            .map { it to "${conf(it)} champion" }
        val g6 = order.firstOrNull { conf(it) !in Postseason.POWER4 && conf(it) != "Independent" && conf(it) != "FCS" }
            ?.let { it to "Group of 6 bid" }
        val auto: List<Pair<TeamSeason, String>> = when (size) {
            24 -> p4 + listOfNotNull(g6)
            12 -> if (c.season < 2026) order.filter { champ(it) }.distinctBy { conf(it) }.take(5).map { it to "${conf(it)} champion" }
            else p4 + listOfNotNull(g6) + order.take(12).filter { it.id in TieBreakers.playoffRules().autoBidIfTop12 }.map { it to "Independent in top 12" }
            else -> emptyList()
        }.distinctBy { it.first.id }
        val autoIds = auto.map { it.first.id }.toSet()
        val atLarge = order.filter { it.id !in autoIds }.take((size - auto.size).coerceAtLeast(0)).map { it to "" }
        return (auto + atLarge).sortedBy { order.indexOf(it.first) }
    }

    // ---------- words ----------

    private fun school(c: Career, id: String) = c.info(id).school

    private fun named(c: Career, id: String, rankOf: Map<String, Int>) = rankOf[id]?.let { "No. $it ${school(c, id)}" } ?: school(c, id)

    private fun reason(c: Career, t: TeamSeason, rank: Int, order: List<TeamSeason>, rankOf: Map<String, Int>, sos: Map<String, Int>, final: Boolean): String {
        val gs = games(c, t.id)
        val wins = gs.filter { it.winnerId() == t.id }
        val losses = gs.filter { it.winnerId() != t.id }
        val parts = mutableListOf<String>()
        if (t.confChampion) parts += "${c.info(t.id).conference} champion"
        val bigWins = wins.filter { it.opponentOf(t.id) in rankOf }.sortedBy { rankOf[it.opponentOf(t.id)] }
        when {
            bigWins.size >= 2 -> parts += "${bigWins.size} wins over ranked teams, best vs ${named(c, bigWins[0].opponentOf(t.id), rankOf)}"
            bigWins.size == 1 -> parts += "beat ${named(c, bigWins[0].opponentOf(t.id), rankOf)}"
            rank <= 15 -> parts += "no wins over ranked teams yet"
            // Who you beat counts most, so a team without a ranked win is judged by its best one.
            else -> wins.filter { c.ts(it.opponentOf(t.id)) != null }.minByOrNull { g -> order.indexOfFirst { it.id == g.opponentOf(t.id) }.let { if (it < 0) 999 else it } }
                ?.let { parts += "best win over ${school(c, it.opponentOf(t.id))}" }
        }
        if (losses.isEmpty()) {
            if (gs.isNotEmpty()) parts += "unbeaten"
        } else {
            val worst = losses.maxByOrNull { rankOf[it.opponentOf(t.id)] ?: 99 }!!
            val opp = worst.opponentOf(t.id)
            val margin = abs(worst.homeScore!! - worst.awayScore!!)
            val bad = opp !in rankOf && (order.indexOfFirst { it.id == opp }.let { it < 0 || it >= 40 })
            parts += when {
                losses.size == 1 && opp in rankOf -> "only loss to ${named(c, opp, rankOf)}" + (if (margin <= 7) " by $margin" else "")
                bad -> "loss to unranked ${school(c, opp)} hurts"
                losses.size == 1 -> "only loss to ${school(c, opp)}"
                else -> "${losses.size} losses"
            }
        }
        // Head-to-head over a team right behind it, or below it despite beating it.
        val above = order.getOrNull(rank - 2)
        val below = order.getOrNull(rank)
        when {
            below != null && beat(c, t.id, below.id) && below.losses <= t.losses -> parts += "ahead of ${school(c, below.id)} on head-to-head"
            above != null && beat(c, t.id, above.id) -> parts += "beat ${school(c, above.id)} but has the weaker résumé"
        }
        val s = sos[t.id] ?: 0
        if (s in 1..20) parts += "schedule No. $s in strength"
        else if (s > 90 && rank <= 25) parts += "soft schedule (No. $s)"
        if (!final && parts.size < 2) parts += "eye test: ${if (t.strength >= 80) "elite" else if (t.strength >= 70) "very good" else "solid"} on both sides"
        return parts.take(3).joinToString("; ").replaceFirstChar { it.uppercase() } + "."
    }

    private fun chair(
        c: Career, e: List<CommitteeEntry>, prev: CommitteeRelease?, field: List<Pair<TeamSeason, String>>, out: List<String>, final: Boolean,
    ): List<String> {
        if (e.isEmpty()) return emptyList()
        val lines = mutableListOf<String>()
        val one = e[0]
        val stays = prev != null && prev.entries.firstOrNull()?.teamId == one.teamId
        lines += "${school(c, one.teamId)} ${if (stays) "stays at" else "is"} No. 1. ${one.reason.removeSuffix(".")}, and the committee saw " +
            (if (one.sos <= 20) "one of the toughest schedules in the country." else "a team in control of almost every game.")
        val size = field.size
        if (size in 4..e.size) {
            val last = e[size - 1]
            val firstOut = e.getOrNull(size)
            if (firstOut != null) lines += "The hardest call was No. $size: ${school(c, last.teamId)} (${last.record}) over ${school(c, firstOut.teamId)} (${firstOut.record}). " +
                "${last.reason.removeSuffix(".")}."
        }
        if (prev != null) {
            val moves = e.filter { it.prev > 0 }.map { it to it.prev - it.rank }
            moves.maxByOrNull { it.second }?.takeIf { it.second >= 4 }?.let { (m, d) -> lines += "${school(c, m.teamId)} climbs $d spots to No. ${m.rank}. ${m.reason}" }
            moves.minByOrNull { it.second }?.takeIf { it.second <= -4 }?.let { (m, d) -> lines += "${school(c, m.teamId)} falls ${-d} spots to No. ${m.rank}. ${m.reason}" }
            val dropped = prev.entries.filter { p -> e.none { it.teamId == p.teamId } }.take(3)
            if (dropped.isNotEmpty()) lines += "Out this week: " + dropped.joinToString(", ") { school(c, it.teamId) } + "."
        }
        val g6 = field.firstOrNull { it.second == "Group of 6 bid" }
        if (g6 != null) lines += "${school(c, g6.first.id)} ${if (final) "takes" else "holds"} the Group of 6 bid" +
            (e.firstOrNull { it.teamId == g6.first.id }?.let { " at No. ${it.rank}." } ?: " from outside the top 25.")
        val mine = e.firstOrNull { it.teamId == c.userTeamId }
        if (mine != null && mine.rank > 1) lines += "On ${school(c, c.userTeamId)} at No. ${mine.rank}: ${mine.reason}"
        if (final) lines += "Seeds go straight by this ranking. The top ${Postseason.byeCount(size)} get first-round byes."
        else if (out.isNotEmpty()) lines += "First teams out: " + out.joinToString(", ") { school(c, it) } + "."
        return lines
    }

    /** The real reveal day: the Tuesday after the week's games, or the Sunday after title games. */
    private fun dateLabel(c: Career, week: Int, final: Boolean): String {
        // The latest dated game up to this week, moved on a week for each undated week after it (title games).
        val dated = c.schedule.filter { it.week <= week && it.date.length >= 10 }.maxByOrNull { it.date.substring(0, 10) }
            ?: return if (final) "Selection Sunday" else "Release ${c.committee.releases.size + 1}"
        return try {
            val gap = (week - dated.week).coerceAtLeast(0)
            var d = java.time.LocalDate.parse(dated.date.substring(0, 10))
            if (d.dayOfWeek == java.time.DayOfWeek.SUNDAY) d = d.minusDays(1) // count from that weekend's Saturday
            d = d.plusDays(7L * gap)
            val target = if (final) java.time.DayOfWeek.SUNDAY else java.time.DayOfWeek.TUESDAY
            do d = d.plusDays(1) while (d.dayOfWeek != target)
            val day = "${d.month.name.take(3).lowercase().replaceFirstChar { it.uppercase() }} ${d.dayOfMonth}"
            if (final) "Selection Sunday, $day" else "Tue, $day"
        } catch (e: Exception) {
            if (final) "Selection Sunday" else "Release ${c.committee.releases.size + 1}"
        }
    }

    /** Movement text for a row: "▲3", "▼2", "–" or "NEW". */
    fun move(e: CommitteeEntry, first: Boolean): String = when {
        first -> ""
        e.prev == 0 -> "NEW"
        e.prev > e.rank -> "▲${e.prev - e.rank}"
        e.prev < e.rank -> "▼${e.rank - e.prev}"
        else -> "–"
    }
}
