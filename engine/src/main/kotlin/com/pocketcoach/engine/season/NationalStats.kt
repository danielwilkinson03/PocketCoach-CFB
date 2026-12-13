package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.GameTeam
import com.pocketcoach.engine.sim.TeamFactory
import kotlinx.serialization.Serializable
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.random.Random

/** Player stat categories tracked for every FBS team. */
@Serializable
enum class Stat(val label: String, val short: String) {
    PASS_ATT("Pass attempts", "Att"),
    PASS_CMP("Completions", "Cmp"),
    PASS_YDS("Passing yards", "Pass yds"),
    PASS_TD("Passing TDs", "Pass TD"),
    INT_THROWN("Interceptions thrown", "INT thrown"),
    RUSH_ATT("Rushes", "Car"),
    RUSH_YDS("Rushing yards", "Rush yds"),
    RUSH_TD("Rushing TDs", "Rush TD"),
    REC("Receptions", "Rec"),
    REC_YDS("Receiving yards", "Rec yds"),
    REC_TD("Receiving TDs", "Rec TD"),
    TACKLES("Tackles", "Tkl"),
    SACKS("Sacks", "Sacks"),
    DEF_INT("Interceptions", "INT"),
    ;

    /** How an amount reads in a sentence: "1 sack", "212 rushing yards". */
    fun amount(n: Int): String = when (this) {
        PASS_ATT -> plural(n, "pass attempt")
        PASS_CMP -> plural(n, "completion")
        PASS_YDS -> plural(n, "passing yard")
        PASS_TD -> plural(n, "passing touchdown")
        INT_THROWN -> plural(n, "interception thrown", "interceptions thrown")
        RUSH_ATT -> plural(n, "rush", "rushes")
        RUSH_YDS -> plural(n, "rushing yard")
        RUSH_TD -> plural(n, "rushing touchdown")
        REC -> plural(n, "reception")
        REC_YDS -> plural(n, "receiving yard")
        REC_TD -> plural(n, "receiving touchdown")
        TACKLES -> plural(n, "tackle")
        SACKS -> plural(n, "sack")
        DEF_INT -> plural(n, "interception")
    }

    companion object {
        /** Categories that have record books and national leader boards. */
        val RECORDS = listOf(PASS_YDS, PASS_TD, RUSH_YDS, RUSH_TD, REC, REC_YDS, REC_TD, TACKLES, SACKS, DEF_INT)
    }
}

/** A count with the right noun: "1 touchdown", "3 touchdowns", "1,204 yards". */
fun plural(n: Int, one: String, many: String = one + "s"): String = "${"%,d".format(n)} ${if (n == 1) one else many}"

/** Ends a sentence without doubling a period after a name like "Jr." or an exclamation. */
fun endSentence(s: String): String = if (s.endsWith(".") || s.endsWith("!") || s.endsWith("?")) s else "$s."

/** One player's box score line from a game the user coached (real snap-by-snap stats), kept until the season closes. */
@Serializable
class GameLine(
    val week: Int,
    val key: String,
    val pos: Position,
    val year: ClassYear,
    val ovr: Int,
    val oppId: String,
    val v: IntArray,
)

/** A player's season so far. Key is "teamId|First Last|POS" so the same real player is recognised every season. */
class StatRow(val key: String, val pos: Position, var year: ClassYear, var ovr: Int) {
    val v = IntArray(Stat.entries.size)
    var games = 0
    val teamId get() = PlayerKeys.team(key)
    val name get() = PlayerKeys.name(key)
    operator fun get(s: Stat) = v[s.ordinal]
}

/** The best single game in a category by one player. */
class GameMark(val stat: Stat, val value: Int, val key: String, val week: Int, val oppId: String)

/** A team's single-game scoring mark. */
class TeamGameMark(val teamId: String, val points: Int, val margin: Int, val oppId: String, val week: Int)

/**
 * One FBS team's season totals for the league stats page: its own offense, what its defense allowed, sacks and
 * takeaways. Built with the season table (real box scores for the user's games, score-based ones for the rest).
 */
class TeamTotals(val teamId: String) {
    var games = 0
    var passYds = 0
    var rushYds = 0
    var passTd = 0
    var rushTd = 0
    var intsThrown = 0
    var oppPassYds = 0
    var oppRushYds = 0
    var sacks = 0
    /** Interceptions the defense made (the other side's interceptions thrown). */
    var takeaways = 0
    val yards get() = passYds + rushYds
    val oppYards get() = oppPassYds + oppRushYds
}

/** Every FBS player's stats this season, plus the best single games. */
class SeasonTable(
    val rows: Map<String, StatRow>,
    /** Best game per (team, stat). */
    val teamBests: Map<Pair<String, Stat>, GameMark>,
    /** Best scoring game and biggest win per team. */
    val teamPoints: Map<String, TeamGameMark>,
    val teamMargins: Map<String, TeamGameMark>,
    /** Each FBS team's season totals (offense, yards allowed, sacks, takeaways). */
    val teamTotals: Map<String, TeamTotals> = emptyMap(),
) {
    fun leaders(stat: Stat, n: Int = 10, minGames: Int = 0): List<StatRow> =
        rows.values.filter { it[stat] > 0 && it.games >= minGames }.sortedByDescending { it[stat] }.take(n)

    fun team(teamId: String): List<StatRow> = rows.values.filter { it.teamId == teamId }
}

object PlayerKeys {
    fun of(teamId: String, p: Player) = "$teamId|${p.firstName} ${p.lastName}|${p.position.name}"
    fun team(key: String) = key.substringBefore('|')
    fun name(key: String) = key.substringAfter('|').substringBeforeLast('|')
}

/**
 * Season stats for all of college football. Games the user coaches keep their real snap-by-snap box score;
 * every other game gets a box score built from its final score and the two rosters (better players, bigger numbers),
 * the same every time for the same game, so nothing extra has to be saved for them.
 */
object NationalStats {
    private var cacheKey = ""
    private var cacheTable: SeasonTable? = null
    private val sheetCache = HashMap<String, GameTeam>()

    /** A team's lineup this season: the user's real roster and depth chart, or the computer team's generated roster. */
    @Synchronized
    fun lineup(c: Career, teamId: String): GameTeam? {
        if (teamId == c.userTeamId) {
            return GameTeam(c.userTeam, c.roster, c.depth, 60, 60, emptySet(), emptySet())
        }
        val ts = c.ts(teamId) ?: return null
        val k = "${c.worldSeed}|${c.season}|$teamId|${ts.prestige}|${ts.rating}"
        return sheetCache.getOrPut(k) {
            if (sheetCache.size > 400) sheetCache.clear()
            League.gameTeam(c, teamId)
        }
    }

    /** Copy the user's finished game into the season's stats (both teams' players). */
    @Synchronized
    fun recordUserGame(c: Career, sim: GameSim, game: ScheduledGame) {
        val st = Honors.state(c)
        // Last season's lines stay readable through the review and offseason; the first game of a new season drops them.
        if (st.linesSeason != c.season) {
            if (st.linesSeason != 0) st.userLines.clear()
            st.linesSeason = c.season
        }
        st.userLines.removeAll { it.week == game.week }
        val homeIds = sim.setup.home.players.map { it.id }.toSet()
        val awayIds = sim.setup.away.players.map { it.id }.toSet()
        for ((id, line) in sim.playerStats) {
            val p = sim.playerOf(id) ?: continue
            val teamId = when (id) { in homeIds -> game.homeId; in awayIds -> game.awayId; else -> continue }
            if (c.ts(teamId) == null) continue // FCS opponents don't count toward FBS stats
            val opp = if (teamId == game.homeId) game.awayId else game.homeId
            val v = IntArray(Stat.entries.size)
            v[Stat.PASS_ATT.ordinal] = line.passAtt; v[Stat.PASS_CMP.ordinal] = line.passComp
            v[Stat.PASS_YDS.ordinal] = line.passYds; v[Stat.PASS_TD.ordinal] = line.passTd; v[Stat.INT_THROWN.ordinal] = line.ints
            v[Stat.RUSH_ATT.ordinal] = line.rushAtt; v[Stat.RUSH_YDS.ordinal] = line.rushYds; v[Stat.RUSH_TD.ordinal] = line.rushTd
            v[Stat.REC.ordinal] = line.rec; v[Stat.REC_YDS.ordinal] = line.recYds; v[Stat.REC_TD.ordinal] = line.recTd
            v[Stat.TACKLES.ordinal] = line.tackles; v[Stat.SACKS.ordinal] = line.sacks; v[Stat.DEF_INT.ordinal] = line.defInts
            st.userLines += GameLine(game.week, PlayerKeys.of(teamId, p), p.position, p.year, p.overall, opp, v)
        }
        cacheKey = ""
    }

    /** This season's table (cached until another game is played). */
    @Synchronized
    fun table(c: Career): SeasonTable {
        val played = c.schedule.count { it.played }
        val st = Honors.state(c)
        val key = "${c.worldSeed}|${c.season}|$played|${userLines(c).size}|${c.userTeamId}"
        cacheTable?.let { if (key == cacheKey) return it }
        val t = compute(c)
        cacheKey = key
        cacheTable = t
        return t
    }

    /** The real box-score lines of this season's user games (none once a new season has started). */
    fun userLines(c: Career): List<GameLine> {
        val st = Honors.state(c)
        return if (st.linesSeason == 0 || st.linesSeason == c.season) st.userLines else emptyList()
    }

    private fun compute(c: Career): SeasonTable {
        val rows = HashMap<String, StatRow>()
        val bests = HashMap<Pair<String, Stat>, GameMark>()
        val points = HashMap<String, TeamGameMark>()
        val margins = HashMap<String, TeamGameMark>()
        val lines = userLines(c)
        val userWeeks = lines.map { it.week }.toSet()
        val totals = HashMap<String, TeamTotals>()
        // A side of one game: [pass yds, rush yds, pass TD, rush TD, INT thrown, sacks made].
        val userSides = HashMap<Pair<Int, String>, IntArray>()
        fun addSide(week: Int, l: GameLine) {
            val a = userSides.getOrPut(week to PlayerKeys.team(l.key)) { IntArray(6) }
            a[0] += l.v[Stat.PASS_YDS.ordinal]; a[1] += l.v[Stat.RUSH_YDS.ordinal]; a[2] += l.v[Stat.PASS_TD.ordinal]
            a[3] += l.v[Stat.RUSH_TD.ordinal]; a[4] += l.v[Stat.INT_THROWN.ordinal]; a[5] += l.v[Stat.SACKS.ordinal]
        }
        fun boxSide(b: OffBox, sacks: Int) = intArrayOf(b.passYds, b.rushYds, b.passTd, b.rushTd, b.ints, sacks)
        fun tally(teamId: String, mine: IntArray, theirs: IntArray) {
            val t = totals.getOrPut(teamId) { TeamTotals(teamId) }
            t.games++
            t.passYds += mine[0]; t.rushYds += mine[1]; t.passTd += mine[2]; t.rushTd += mine[3]; t.intsThrown += mine[4]; t.sacks += mine[5]
            t.oppPassYds += theirs[0]; t.oppRushYds += theirs[1]; t.takeaways += theirs[4]
        }

        fun mark(key: String, gameStats: IntArray, week: Int, opp: String) {
            val team = PlayerKeys.team(key)
            for (s in Stat.RECORDS) {
                val v = gameStats[s.ordinal]
                if (v <= 0) continue
                val k = team to s
                val cur = bests[k]
                if (cur == null || v > cur.value) bests[k] = GameMark(s, v, key, week, opp)
            }
        }

        // The user's real games.
        for ((week, weekLines) in lines.groupBy { it.week }) {
            // Two players with the same name and position share a key: one game played, not two.
            val counted = HashSet<String>()
            for (l in weekLines) {
                val r = rows.getOrPut(l.key) { StatRow(l.key, l.pos, l.year, l.ovr) }
                if (counted.add(l.key)) r.games++
                for (i in l.v.indices) r.v[i] += l.v[i]
                addSide(week, l)
                mark(l.key, l.v, week, l.oppId)
            }
        }
        // Every other game.
        for (g in c.schedule) {
            if (!g.played) continue
            val hs = g.homeScore!!; val aw = g.awayScore!!
            for ((id, pf, pa, opp) in listOf(Quad(g.homeId, hs, aw, g.awayId), Quad(g.awayId, aw, hs, g.homeId))) {
                if (c.ts(id) == null) continue
                if (points[id]?.let { pf > it.points } != false) points[id] = TeamGameMark(id, pf, pf - pa, opp, g.week)
                if (pf > pa && margins[id]?.let { pf - pa > it.margin } != false) margins[id] = TeamGameMark(id, pf, pf - pa, opp, g.week)
            }
            if (g.involves(c.userTeamId) && g.week in userWeeks) {
                // FCS opponents have no box score lines: their side is estimated from the score.
                val h = userSides[g.week to g.homeId] ?: boxSide(fcsEstimate(hs), 0)
                val a = userSides[g.week to g.awayId] ?: boxSide(fcsEstimate(aw), 0)
                if (c.ts(g.homeId) != null) tally(g.homeId, h, a)
                if (c.ts(g.awayId) != null) tally(g.awayId, a, h)
                continue
            }
            val home = if (c.ts(g.homeId) != null) lineup(c, g.homeId) else null
            val away = if (c.ts(g.awayId) != null) lineup(c, g.awayId) else null
            val rng = Random(c.worldSeed xor (c.season * 7919L) xor (g.week * 104729L) xor (g.homeId.hashCode().toLong() shl 16))
            val gameStats = HashMap<String, IntArray>()
            val meta = HashMap<String, Player>()
            fun sink(teamId: String): (Player, Stat, Int) -> Unit = { p, s, n ->
                val k = PlayerKeys.of(teamId, p)
                meta[k] = p
                gameStats.getOrPut(k) { IntArray(Stat.entries.size) }[s.ordinal] += n
            }
            val homeBox = home?.let { offense(rng, it, hs, sink(g.homeId)) }
            val awayBox = away?.let { offense(rng, it, aw, sink(g.awayId)) }
            val awayFaced = awayBox ?: fcsBox(rng, aw)
            val homeFaced = homeBox ?: fcsBox(rng, hs)
            if (home != null) defense(rng, home, away, awayFaced, sink(g.homeId))
            if (away != null) defense(rng, away, home, homeFaced, sink(g.awayId))
            fun sacksBy(teamId: String) = gameStats.entries.sumOf { (k, v) -> if (PlayerKeys.team(k) == teamId) v[Stat.SACKS.ordinal] else 0 }
            val h = boxSide(homeFaced, sacksBy(g.homeId))
            val a = boxSide(awayFaced, sacksBy(g.awayId))
            if (home != null) tally(g.homeId, h, a)
            if (away != null) tally(g.awayId, a, h)
            // Every starter gets a game played, even without a stat.
            for ((teamId, team) in listOf(g.homeId to home, g.awayId to away)) {
                if (team == null) continue
                for (p in starters(team)) { val k = PlayerKeys.of(teamId, p); meta[k] = p; gameStats.getOrPut(k) { IntArray(Stat.entries.size) } }
            }
            for ((k, v) in gameStats) {
                val p = meta[k]!!
                val r = rows.getOrPut(k) { StatRow(k, p.position, p.year, p.overall) }
                r.games++
                for (i in v.indices) r.v[i] += v[i]
                val team = PlayerKeys.team(k)
                mark(k, v, g.week, if (team == g.homeId) g.awayId else g.homeId)
            }
        }
        return SeasonTable(rows, bests, points, margins, totals)
    }

    private data class Quad(val id: String, val pf: Int, val pa: Int, val opp: String)

    private fun starters(t: GameTeam): List<Player> =
        listOf(t.qb) + t.starters(Position.RB, 2) + t.wrs + t.tes.take(1) + t.dl + t.lbs + t.cbs.take(2) + t.safeties

    /** What an offense did in a game, for the other side's defensive stats. */
    internal class OffBox(
        val passAtt: Int, val rushAtt: Int, val ints: Int,
        val passYds: Int = 0, val rushYds: Int = 0, val passTd: Int = 0, val rushTd: Int = 0,
    )

    /** An FCS offense's day, for the FBS side's defensive stats. Yards come from the score alone (no dice), like a real FCS box. */
    private fun fcsBox(rng: Random, pts: Int): OffBox {
        val est = fcsEstimate(pts)
        return OffBox(28 + rng.nextInt(10), 30 + rng.nextInt(10), if (rng.nextDouble() < 0.6) 1 else 0, est.passYds, est.rushYds, est.passTd, est.rushTd)
    }

    private fun fcsEstimate(pts: Int): OffBox {
        val total = 190 + pts * 7
        val tds = (pts * 0.82 / 7).roundToInt()
        return OffBox(0, 0, 0, (total * 0.56).roundToInt(), total - (total * 0.56).roundToInt(), tds / 2, tds - tds / 2)
    }

    private fun gauss(rng: Random): Double {
        val u1 = rng.nextDouble().coerceAtLeast(1e-9)
        return kotlin.math.sqrt(-2.0 * kotlin.math.ln(u1)) * kotlin.math.cos(2 * Math.PI * rng.nextDouble())
    }

    private fun poisson(rng: Random, mean: Double): Int {
        val l = exp(-mean)
        var k = 0
        var p = 1.0
        do { k++; p *= rng.nextDouble() } while (p > l && k < 20)
        return k - 1
    }

    /** Split [total] between players by weight with some game-to-game noise. Weight on null = nobody tracked. */
    private fun splitAmount(rng: Random, total: Int, weights: List<Pair<Player?, Double>>, add: (Player, Int) -> Unit) {
        val noisy = weights.map { (p, w) -> p to w * (0.55 + rng.nextDouble() * 0.9) }
        val sum = noisy.sumOf { it.second }
        if (sum <= 0 || total == 0) return
        for ((p, w) in noisy) if (p != null) add(p, (total * w / sum).roundToInt())
    }

    /** Hand out [count] single events (touchdowns, sacks) one at a time by weight. */
    private fun splitEvents(rng: Random, count: Int, weights: List<Pair<Player?, Double>>, add: (Player) -> Unit) {
        val sum = weights.sumOf { it.second }
        if (sum <= 0) return
        repeat(count) {
            var roll = rng.nextDouble() * sum
            for ((p, w) in weights) {
                roll -= w
                if (roll <= 0) { if (p != null) add(p); break }
            }
        }
    }

    private fun talent(p: Player) = (p.overall / 75.0).let { it * it }

    private fun ypc(p: Player?) = when (p?.position) { Position.WR -> 13.5; Position.TE -> 11.0; null -> 11.0; else -> 7.5 }

    /**
     * Hand out [count] scoring events by weight, never more to one player than he has touches ([touches]):
     * nobody scores more touchdowns than he has catches or carries. Untracked players (null) take the rest.
     */
    private fun scoringEvents(rng: Random, count: Int, weights: List<Pair<Player?, Double>>, touches: Map<Player, Int>, add: (Player) -> Unit) {
        val given = HashMap<Player, Int>()
        repeat(count) {
            val open = weights.filter { (p, w) -> w > 0 && (p == null || (touches[p] ?: 0) > (given[p] ?: 0)) }
            val sum = open.sumOf { it.second }
            if (sum <= 0) return
            var roll = rng.nextDouble() * sum
            for ((p, w) in open) {
                roll -= w
                if (roll <= 0) { if (p != null) { given[p] = (given[p] ?: 0) + 1; add(p) }; break }
            }
        }
    }

    internal fun offense(rng: Random, t: GameTeam, pts: Int, add: (Player, Stat, Int) -> Unit): OffBox {
        val qb = t.qb
        // A team with no healthy back hands it to the quarterback; no tight end just means no tight end catches.
        val rbs = t.starters(Position.RB, 2).ifEmpty { listOf(qb) }
        val wrs = t.wrs
        val te = t.tes.firstOrNull()
        val tds = (pts * 0.82 / 7).roundToInt().coerceAtLeast(if (pts >= 6) 1 else 0)
        // Real FBS 2024 per team game: 387 yards (227 passing on 31 throws, 62% complete, 7.4 a throw; 36 carries) for 28 points.
        val total = (190 + pts * 7.0 + gauss(rng) * 45).coerceAtLeast(110.0)
        val passShare = (0.58 + (qb.overall - rbs.first().overall) / 160.0 + gauss(rng) * 0.06).coerceIn(0.3, 0.8)
        val passYds = (total * passShare).roundToInt()
        val rushYds = (total - passYds).roundToInt()
        val ypa = (7.4 + (qb.overall - 71) * 0.06 + gauss(rng) * 0.9).coerceIn(4.5, 12.0)
        val att = (passYds / ypa).roundToInt().coerceIn(12, 60)
        val cmpPct = (0.62 + (qb.ratings.shortAccuracy - 76) * 0.004 + gauss(rng) * 0.05).coerceIn(0.42, 0.8)
        val cmp = (att * cmpPct).roundToInt().coerceAtMost(att)
        // About 1 pass in 70 is picked off for a careful passer, 1 in 30 for a reckless one (FBS averages about 1 in 45).
        val intRate = (0.023 - (qb.ratings.decisions - 72) * 0.0005).coerceIn(0.012, 0.04)
        val ints = poisson(rng, att * intRate).coerceAtMost(att - cmp)
        var passTd = 0
        var rushTd = 0
        // Real FBS touchdowns split about evenly between passing and rushing.
        repeat(tds) { if (rng.nextDouble() < passShare - 0.08) passTd++ else rushTd++ }
        // A touchdown pass is a completion.
        if (passTd > cmp) { rushTd += passTd - cmp; passTd = cmp }
        add(qb, Stat.PASS_ATT, att); add(qb, Stat.PASS_CMP, cmp); add(qb, Stat.PASS_YDS, passYds)
        add(qb, Stat.PASS_TD, passTd); add(qb, Stat.INT_THROWN, ints)

        // Rushing: carries first, then yards by carries (faster backs gain more per carry), then touchdowns for ball carriers.
        val qbRun = when { qb.ratings.speed >= 80 -> 0.24; qb.ratings.speed >= 72 -> 0.13; else -> 0.05 }
        val rushW = listOf<Pair<Player?, Double>>(qb to qbRun, rbs[0] to 0.5 * talent(rbs[0]), rbs.getOrNull(1) to 0.26 * talent(rbs.getOrElse(1) { rbs[0] }), null to 0.14)
        val carries = (rushYds / 4.4).roundToInt().coerceIn(14, 55)
        val carriesBy = LinkedHashMap<Player, Int>()
        splitAmount(rng, carries, rushW) { p, n -> if (n > 0) carriesBy[p] = (carriesBy[p] ?: 0) + n }
        carriesBy.forEach { (p, n) -> add(p, Stat.RUSH_ATT, n) }
        val untrackedCarries = (carries - carriesBy.values.sum()).coerceAtLeast(0)
        splitAmount(rng, rushYds, carriesBy.map { (p, n) -> p as Player? to n * (0.8 + p.ratings.speed / 250.0) } + listOf(null to untrackedCarries * 1.0)) { p, n -> add(p, Stat.RUSH_YDS, n) }
        if (rushTd > 0) {
            val tdW = listOf<Pair<Player?, Double>>(qb to qbRun * 1.4, rbs[0] to 0.6, rbs.getOrNull(1) to 0.2, null to if (untrackedCarries > 0) 0.08 else 0.0)
            scoringEvents(rng, rushTd, tdW, carriesBy) { add(it, Stat.RUSH_TD, 1) }
        }

        // Receiving: catches first, then yards by catches (receivers gain more per catch than backs), then touchdowns for players who caught one.
        val recW = listOf<Pair<Player?, Double>>(
            wrs.getOrNull(0) to 0.3, wrs.getOrNull(1) to 0.2, wrs.getOrNull(2) to 0.13, te to 0.14, rbs[0] to 0.08, rbs.getOrNull(1) to 0.03,
        ).map { (p, w) -> p to if (p == null) 0.0 else w * talent(p) } + listOf(null to 0.12)
        val catchesBy = LinkedHashMap<Player, Int>()
        splitAmount(rng, cmp, recW) { p, n -> if (n > 0) catchesBy[p] = (catchesBy[p] ?: 0) + n }
        catchesBy.forEach { (p, n) -> add(p, Stat.REC, n) }
        val untrackedCatches = (cmp - catchesBy.values.sum()).coerceAtLeast(0)
        splitAmount(rng, passYds, catchesBy.map { (p, n) -> p as Player? to n * ypc(p) } + listOf(null to untrackedCatches * ypc(null))) { p, n -> add(p, Stat.REC_YDS, n) }
        if (passTd > 0) {
            val tdW = recW.map { (p, w) -> p to w * (if (p?.position == Position.TE) 1.25 else 1.0) }.map { (p, w) -> p to if (p == null) (if (untrackedCatches > 0) w else 0.0) else w }
            scoringEvents(rng, passTd, tdW, catchesBy) { add(it, Stat.REC_TD, 1) }
        }
        return OffBox(att, carries, ints, passYds, rushYds, passTd, rushTd)
    }

    internal fun defense(rng: Random, d: GameTeam, opp: GameTeam?, box: OffBox, add: (Player, Stat, Int) -> Unit) {
        val plays = box.passAtt + box.rushAtt
        val tackleW = buildList<Pair<Player?, Double>> {
            d.dl.forEachIndexed { i, p -> add(p to 0.05 * (1 - i * 0.12)) }
            d.lbs.forEachIndexed { i, p -> add(p to 0.13 * (1 - i * 0.2)) }
            d.safeties.forEachIndexed { i, p -> add(p to 0.09 * (1 - i * 0.1)) }
            d.cbs.take(2).forEachIndexed { i, p -> add(p to 0.06 * (1 - i * 0.1)) }
        }.map { (p, w) -> p to w * (0.6 + (p?.ratings?.tackling ?: 60) / 120.0) } + listOf(null to 0.12)
        splitAmount(rng, (plays * 0.9).roundToInt(), tackleW) { p, n -> add(p, Stat.TACKLES, n) }
        val oppOl = opp?.ol?.map { it.overall }?.average() ?: 60.0
        val rushers = d.dl.map { it.ratings.passRush }.average()
        val sacks = poisson(rng, (2.1 + (rushers - oppOl) / 14.0).coerceIn(0.5, 4.5))
        splitEvents(rng, sacks, d.dl.mapIndexed { i, p -> p as Player? to (p.ratings.passRush / 70.0).let { it * it } * (1 - i * 0.12) } +
            d.lbs.map { it as Player? to 0.35 } + listOf<Pair<Player?, Double>>(d.safeties.firstOrNull() to 0.1)) {
            add(it, Stat.SACKS, 1); add(it, Stat.TACKLES, 1)
        }
        splitEvents(rng, box.ints, d.cbs.take(2).map { it as Player? to it.ratings.ballSkills / 60.0 } +
            d.safeties.map { it as Player? to it.ratings.ballSkills / 65.0 } + d.lbs.map { it as Player? to 0.3 } + listOf(null to 0.15)) { add(it, Stat.DEF_INT, 1) }
    }
}
