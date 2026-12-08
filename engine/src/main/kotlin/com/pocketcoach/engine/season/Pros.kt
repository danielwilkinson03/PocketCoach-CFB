package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.data.Names
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Eligibility
import com.pocketcoach.engine.model.DevTrait
import com.pocketcoach.engine.model.Morale
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.ProTeamInfo
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.model.Side
import com.pocketcoach.engine.sim.TeamFactory
import kotlinx.serialization.Serializable
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/** One player on the national draft board (built in January, drafted in late April). */
@Serializable
class DraftProspect(
    val id: Int,
    val first: String,
    val last: String,
    val position: Position,
    val school: String,
    val year: ClassYear,
    val overall: Int,
    val potential: Int,
    val speed: Int,
    val devTrait: DevTrait,
    /** Draft value: how highly NFL teams grade him (higher = earlier). */
    val value: Double,
    var projPick: Int,
    /** True = in the draft. Null = a junior on your team still deciding. */
    var declared: Boolean?,
    /** Your roster id when he played for you this season (null for other schools). */
    val playerId: Int? = null,
    /** You asked him to come back for his senior year. */
    var askedToStay: Boolean = false,
    val height: Int = 0,
    val weight: Int = 0,
    /** College honors (Heisman, All-America...), from the awards system. */
    val honors: String = "",
) {
    val name get() = "$first $last"
    val projRound get() = Pros.roundOf(projPick)
}

/** A pick on draft night. [proId] links to a tracked pro career. */
@Serializable
class DraftPick(
    val round: Int,
    val pick: Int,
    val team: String,
    val name: String,
    val position: Position,
    val school: String,
    val coached: Boolean = false,
    val proId: Int = 0,
)

/** One year's draft. The latest is kept whole; older drafts keep round 1 and picks from schools you coached. */
@Serializable
class DraftClass(val year: Int, val picks: MutableList<DraftPick> = mutableListOf(), val undrafted: MutableList<String> = mutableListOf())

/** One pro season. Stats are position-specific, see [Pros.statLabels]. */
@Serializable
class ProSeason(
    val year: Int,
    val team: String,
    val games: Int,
    val starts: Int,
    val stats: List<Int>,
    val rating: Int,
    /** Bit flags, see [Pros.HONOR_LABELS]. */
    val honors: Int = 0,
)

/** A former college player in the NFL (drafted or signed as an undrafted free agent). */
@Serializable
class ProPlayer(
    val id: Int,
    val first: String,
    val last: String,
    val position: Position,
    /** College team id. */
    val school: String,
    /** Played for you in college. */
    val coached: Boolean,
    val draftYear: Int,
    /** 0 = undrafted free agent. */
    val round: Int,
    val pick: Int,
    var team: String,
    var age: Int,
    var rating: Int,
    /** The best rating he can reach. */
    val ceiling: Int,
    var active: Boolean = true,
    var retiredYear: Int = 0,
    var contractYearsLeft: Int = 4,
    var salaryK: Int = 1000,
    var earningsK: Long = 0,
    var games: Int = 0,
    var starts: Int = 0,
    var proBowls: Int = 0,
    var allPro: Int = 0,
    var allPro2: Int = 0,
    var mvps: Int = 0,
    var poy: Int = 0,
    var roy: Boolean = false,
    var rings: Int = 0,
    /** Year inducted into the Pro Football Hall of Fame (0 = not). */
    var hallOfFame: Int = 0,
    /** Career totals in the same order as [Pros.statLabels]. */
    var totals: MutableList<Int> = MutableList(4) { 0 },
    /** Season-by-season lines (kept for players from schools you coached). */
    var seasons: MutableList<ProSeason> = mutableListOf(),
    /** What he did after football at his old school: "" or e.g. "Hired as your OC (2034)". */
    var returned: String = "",
    /** Generated as part of the school's history before your career started. */
    val legacy: Boolean = false,
    /** College honors he brought into the league. */
    val collegeHonors: String = "",
) {
    val name get() = "$first $last"
    val draftText get() = if (round == 0) "Undrafted ($draftYear)" else "$draftYear: round $round, pick $pick"
    val yearsInLeague get() = max(seasons.size, (games + 8) / 16)
}

@Serializable
class NflSeasonResult(
    val year: Int,
    val wins: Map<String, Int>,
    val champion: String,
    val runnerUp: String,
    val score: String,
    /** Order of next spring's draft (worst record first, Super Bowl champion last). */
    val draftOrder: List<String>,
    val playoffTeams: List<String> = emptyList(),
)

@Serializable
class ProChampion(val year: Int, val champion: String, val runnerUp: String, val score: String)

/** Everything about the NFL in a career save. */
@Serializable
class ProState(
    var strength: MutableMap<String, Int> = mutableMapOf(),
    var lastSeason: NflSeasonResult? = null,
    var champions: MutableList<ProChampion> = mutableListOf(),
    /** This cycle's draft board, January to draft night. */
    var board: MutableList<DraftProspect> = mutableListOf(),
    var boardSeason: Int = 0,
    @Serializable(with = com.pocketcoach.engine.save.PackedDrafts::class)
    var drafts: MutableList<DraftClass> = mutableListOf(),
    @Serializable(with = com.pocketcoach.engine.save.PackedProPlayers::class)
    var players: MutableList<ProPlayer> = mutableListOf(),
    /** Players drafted from each school in recent drafts (oldest first, up to 4). */
    var schoolPicks: MutableMap<String, MutableList<Int>> = mutableMapOf(),
    /** Draft value of the last player each position usually gets drafted at, from the latest board. */
    var cutoffs: MutableMap<Position, Double> = mutableMapOf(),
    var seededSchools: MutableSet<String> = mutableSetOf(),
    var nextId: Int = 1,
    /** Headlines from the latest NFL season and draft. */
    var recap: MutableList<String> = mutableListOf(),
    /** No longer used (every team now grows in season by the same rules); kept so older saves still load. */
    var userBoost: Double = 0.0,
)

/**
 * The NFL side of a career: the draft board and juniors deciding to turn pro (January), draft night (late April),
 * simulated NFL seasons with realistic stats, Pro Bowls, All-Pro teams, awards, Super Bowls, retirements and the
 * Pro Football Hall of Fame, and retired alumni coming back to their old school as coaches or donors.
 * Draft results also feed recruiting: an "NFL pipeline" motive grades schools on recent picks.
 */
object Pros {
    /** Picks per round: 32 in rounds 1-2, then compensatory picks (257 in all, like the real draft). */
    val ROUND_SIZES = listOf(32, 32, 36, 38, 40, 40, 39)
    val TOTAL_PICKS = ROUND_SIZES.sum()

    /** How many players each position usually has drafted. */
    private val QUOTA = mapOf(
        Position.QB to 13, Position.RB to 20, Position.WR to 36, Position.TE to 15, Position.OL to 44, Position.DL to 46,
        Position.LB to 26, Position.CB to 34, Position.S to 20, Position.K to 2, Position.P to 2,
    )

    /** NFL teams value some positions more (quarterbacks and pass rushers go early; running backs and specialists late). */
    private val PREMIUM = mapOf(
        Position.QB to 1.2, Position.DL to 0.0, Position.OL to 0.6, Position.CB to 0.6, Position.WR to 0.6, Position.LB to -0.3,
        Position.S to -0.4, Position.TE to 0.3, Position.RB to -0.3, Position.K to -5.0, Position.P to -5.5,
    )

    val HONOR_LABELS = listOf("Pro Bowl", "First-team All-Pro", "Second-team All-Pro", "NFL MVP", "Player of the Year", "Rookie of the Year", "Super Bowl champion")
    const val PRO_BOWL = 1
    const val ALL_PRO = 2
    const val ALL_PRO_2 = 4
    const val MVP = 8
    const val POY = 16
    const val ROY = 32
    const val RING = 64

    fun state(c: Career): ProState = c.pros

    fun teams(): List<ProTeamInfo> = DataPackLoader.proLeague().teams
    fun team(id: String): ProTeamInfo? = teams().firstOrNull { it.id == id }
    fun teamName(id: String): String = team(id)?.fullName ?: id

    fun roundOf(pick: Int): Int {
        var left = pick
        ROUND_SIZES.forEachIndexed { i, n -> if (left <= n) return i + 1; left -= n }
        return 8 // undrafted
    }

    fun roundText(pick: Int): String = when (val r = roundOf(pick)) {
        8 -> "undrafted free agent"
        1 -> if (pick <= 10) "top-10 pick" else "1st round"
        2 -> "2nd round"
        3 -> "3rd round"
        else -> "${r}th round"
    }

    fun statLabels(pos: Position): List<String> = when (pos) {
        Position.QB -> listOf("Yds", "TD", "INT", "Cmp%")
        Position.RB -> listOf("Rush yds", "Rush TD", "Rec", "Rec yds")
        Position.WR, Position.TE -> listOf("Rec", "Yds", "TD", "Long")
        Position.OL -> listOf("Starts", "Sacks allowed", "", "")
        Position.DL, Position.LB -> listOf("Tackles", "Sacks", "TFL", "FF")
        Position.CB, Position.S -> listOf("Tackles", "INT", "PD", "TD")
        Position.K -> listOf("FGM", "FGA", "XPM", "Long")
        Position.P -> listOf("Punts", "Avg", "Inside 20", "Long")
    }

    /** One stat for display; sacks are stored in halves, averages stored x10. */
    fun statText(pos: Position, i: Int, v: Int, attempts: Int = 0): String = when {
        pos == Position.QB && i == 3 -> if (v == 0) "-" else String.format("%.1f", v / 10.0)
        (pos == Position.DL || pos == Position.LB) && i == 1 -> if (v % 2 == 0) "${v / 2}" else String.format("%.1f", v / 2.0)
        pos == Position.P && i == 1 -> String.format("%.1f", v / 10.0)
        else -> "$v"
    }

    // ---------- league ----------

    fun ensureLeague(c: Career) {
        val st = state(c)
        if (st.strength.size == teams().size) return
        val rng = Random(c.worldSeed + 7001)
        teams().forEach { t -> st.strength.getOrPut(t.id) { 72 + rng.nextInt(0, 18) } }
    }

    private fun winProb(a: Int, b: Int) = 1.0 / (1.0 + exp(-(a - b) / 5.0))

    private fun gauss(rng: Random): Double {
        val u = rng.nextDouble().coerceAtLeast(1e-9)
        return sqrt(-2 * ln(u)) * kotlin.math.cos(2 * Math.PI * rng.nextDouble())
    }

    /**
     * Simulates the NFL season [year] (September to the Super Bowl in February): standings, playoffs (7 teams per
     * conference, division winners seeded first, top seed gets a bye), the Super Bowl, next spring's draft order,
     * then every tracked pro's season. Returns headlines.
     */
    fun simNflSeason(c: Career, year: Int): List<String> {
        ensureLeague(c)
        val st = state(c)
        if (st.lastSeason?.year == year) return emptyList()
        val rng = Random(c.worldSeed + year * 7919L)
        // Teams change between seasons (free agency, injuries, a new quarterback).
        for (k in st.strength.keys.toList()) st.strength[k] = (st.strength[k]!! * 0.75 + 80 * 0.25 + gauss(rng) * 4).roundToInt().coerceIn(66, 94)
        val ts = teams()
        val wins = ts.associate { t ->
            val s = st.strength[t.id]!!
            t.id to (0 until 17).count { rng.nextDouble() < winProb(s, 80 + rng.nextInt(-6, 7)) }
        }
        fun seedConf(conf: String): List<String> {
            val confTeams = ts.filter { it.conference == conf }
            val key = { id: String -> wins[id]!! * 100 + st.strength[id]!! }
            val divWinners = confTeams.groupBy { it.division }.values.map { d -> d.maxBy { key(it.id) }.id }.sortedByDescending(key)
            val wild = confTeams.map { it.id }.filter { it !in divWinners }.sortedByDescending(key).take(3)
            return divWinners + wild
        }
        val elimination = mutableMapOf<String, Int>() // team -> round lost (1 wild card .. 4 Super Bowl)
        fun game(a: String, b: String): String = if (rng.nextDouble() < winProb(st.strength[a]!! + 2, st.strength[b]!!)) a else b
        fun playConf(seeds: List<String>): String {
            var alive = seeds.toMutableList()
            // Wild card: 2v7, 3v6, 4v5; 1 has a bye.
            val wc = listOf(1 to 6, 2 to 5, 3 to 4).map { (h, a) -> val w = game(seeds[h], seeds[a]); elimination[if (w == seeds[h]) seeds[a] else seeds[h]] = 1; w }
            alive = (listOf(seeds[0]) + wc).sortedBy { seeds.indexOf(it) }.toMutableList()
            val div = listOf(game(alive[0], alive[3]), game(alive[1], alive[2]))
            alive.filter { it !in div }.forEach { elimination[it] = 2 }
            val sorted = div.sortedBy { seeds.indexOf(it) }
            val champ = game(sorted[0], sorted[1])
            elimination[sorted.first { it != champ }] = 3
            return champ
        }
        val afc = seedConf("AFC")
        val nfc = seedConf("NFC")
        val a = playConf(afc)
        val n = playConf(nfc)
        val champion = if (rng.nextDouble() < winProb(st.strength[a]!!, st.strength[n]!!)) a else n
        val runnerUp = if (champion == a) n else a
        elimination[runnerUp] = 4
        val wScore = listOf(20, 23, 24, 27, 28, 31, 34, 35, 38)[rng.nextInt(9)]
        val score = "$wScore-${(wScore - rng.nextInt(1, 15)).coerceAtLeast(3)}"
        val playoff = afc + nfc
        val order = ts.map { it.id }.filter { it !in playoff }.sortedWith(compareBy<String> { wins[it]!! }.thenBy { st.strength[it]!! }) +
            playoff.sortedWith(compareBy<String> { elimination[it] ?: 5 }.thenBy { wins[it]!! }).filter { it != champion } + champion
        st.lastSeason = NflSeasonResult(year, wins, champion, runnerUp, score, order, playoff)
        st.champions += ProChampion(year, champion, runnerUp, score)
        val news = mutableListOf("Super Bowl: the ${teamName(champion)} beat the ${teamName(runnerUp)} $score to finish the $year NFL season.")
        news += simProSeasons(c, year, champion, rng)
        return news
    }

    private fun declineAge(pos: Position) = when (pos) {
        Position.RB -> 28; Position.WR, Position.CB, Position.LB, Position.S -> 30; Position.TE, Position.DL, Position.OL -> 31
        Position.QB -> 34; Position.K, Position.P -> 36
    }

    /** Every active tracked pro plays [year]. Returns headlines about your former players. */
    private fun simProSeasons(c: Career, year: Int, champion: String, rng: Random): List<String> {
        val st = state(c)
        val news = mutableListOf<String>()
        val tracked = trackedSchools(c)
        data class Line(val p: ProPlayer, val gp: Int, val gs: Int, val stats: List<Int>, val perf: Double, var honors: Int)
        val lines = mutableListOf<Line>()
        for (p in st.players.filter { it.active && it.draftYear <= year }) {
            val rookie = p.draftYear == year
            if (!rookie) {
                p.age++
                p.rating = develop(p, rng)
            }
            val gp: Int
            val gs: Int
            when {
                p.rating >= 64 -> {
                    var missed = 0
                    val inj = if (p.position == Position.RB) 1.5 else 1.0
                    val roll = rng.nextDouble()
                    if (roll < 0.08 * inj) missed = rng.nextInt(5, 18) else if (roll < 0.32 * inj) missed = rng.nextInt(1, 5)
                    gp = 17 - missed
                    val share = ((p.rating - 68) / 10.0).coerceIn(0.0, 1.0)
                    gs = (gp * share).roundToInt()
                }
                p.rating >= 60 -> { gp = rng.nextInt(0, 5); gs = 0 }
                else -> { gp = 0; gs = 0 }
            }
            val stats = statLine(p, gp, gs, rng)
            val perf = p.rating + gauss(rng) * 2.5 - (if (gs < 12) 6 else 0)
            lines += Line(p, gp, gs, stats, perf, 0)
        }
        // Honors: per-player chances, and at most one MVP / Player of the Year / Rookie of the Year among your alumni.
        for (l in lines) {
            if (l.gs < 10) continue
            val pf = l.perf
            val pb = when { pf >= 88 -> 0.8; pf >= 85 -> 0.45; pf >= 82 -> 0.18; pf >= 79 -> 0.05; else -> 0.0 }
            if (rng.nextDouble() < pb) l.honors = l.honors or PRO_BOWL
            val ap = when { pf >= 92 -> 0.5; pf >= 89 -> 0.18; pf >= 86 -> 0.04; else -> 0.0 }
            if (rng.nextDouble() < ap) l.honors = l.honors or ALL_PRO or PRO_BOWL
            else if (pf >= 86 && rng.nextDouble() < 0.3) l.honors = l.honors or ALL_PRO_2
        }
        lines.filter { it.p.position == Position.QB && it.gs >= 15 && it.perf >= 93 }.maxByOrNull { it.perf }?.let { if (rng.nextDouble() < 0.25) it.honors = it.honors or MVP or POY }
        lines.filter { it.gs >= 15 && it.perf >= 92 && it.honors and MVP == 0 }.maxByOrNull { it.perf }?.let { if (rng.nextDouble() < 0.15) it.honors = it.honors or POY }
        lines.filter { it.p.draftYear == year && it.gs >= 10 && it.perf >= 78 }.maxByOrNull { it.perf }?.let { if (rng.nextDouble() < 0.25) it.honors = it.honors or ROY }
        for (l in lines) {
            val p = l.p
            if (p.team == champion && l.gp > 0) l.honors = l.honors or RING
            p.games += l.gp
            p.starts += l.gs
            l.stats.forEachIndexed { i, v -> if (p.totals.size <= i) p.totals.add(0); p.totals[i] = combine(p.position, i, p.totals[i], v, l.stats) }
            if (l.honors and PRO_BOWL != 0) p.proBowls++
            if (l.honors and ALL_PRO != 0) p.allPro++
            if (l.honors and ALL_PRO_2 != 0) p.allPro2++
            if (l.honors and MVP != 0) p.mvps++
            if (l.honors and POY != 0) p.poy++
            if (l.honors and ROY != 0) p.roy = true
            if (l.honors and RING != 0) p.rings++
            p.earningsK += p.salaryK
            if (p.school in tracked || p.coached) p.seasons += ProSeason(year, p.team, l.gp, l.gs, l.stats, p.rating, l.honors)
            val yours = p.coached
            if (yours) {
                val tag = "former ${c.info(p.school).abbr} ${p.position.label} ${p.name}"
                if (l.honors and MVP != 0) news += "NFL MVP: your $tag (${teamName(p.team)})."
                else if (l.honors and POY != 0) news += endSentence("${if (p.position.side == Side.DEFENSE) "Defensive" else "Offensive"} Player of the Year: your $tag")
                if (l.honors and ROY != 0) news += endSentence("Rookie of the Year: your $tag")
                if (l.honors and ALL_PRO != 0) news += endSentence("First-team All-Pro: your $tag")
                else if (l.honors and PRO_BOWL != 0) news += endSentence("Pro Bowl: your $tag")
                if (l.honors and RING != 0) news += endSentence("Super Bowl ring for your $tag")
            }
            // Contracts: rookie deals run 4 years (5 for first-rounders); then free agency.
            p.contractYearsLeft--
            if (p.contractYearsLeft <= 0) {
                p.salaryK = secondContract(p)
                p.contractYearsLeft = rng.nextInt(2, 6)
                if (rng.nextDouble() < 0.4 || p.rating < 66) {
                    val old = p.team
                    p.team = teams()[rng.nextInt(teams().size)].id
                    if (yours && p.team != old && p.rating >= 75) news += "Free agency: your former ${p.position.label} ${p.name} signs with the ${teamName(p.team)} (${Recruiting.money(p.salaryK)} a year)."
                }
            }
            // Retirement.
            val limit = declineAge(p.position)
            val retire = when {
                p.rating < 62 && (p.age >= 24 || l.gp == 0 && p.draftYear < year) -> true // cut, and nobody signs him
                p.rating < 68 && l.gs == 0 && p.draftYear < year -> rng.nextDouble() < 0.3
                p.age >= limit + 6 -> true
                p.age >= limit + 3 -> rng.nextDouble() < 0.45
                p.age >= limit -> rng.nextDouble() < 0.15
                else -> rng.nextDouble() < 0.015 // career-ending injury
            }
            if (retire) {
                p.active = false
                p.retiredYear = year
                if (yours && (p.proBowls > 0 || p.games >= 100)) news += "Your former ${p.position.label} ${p.name} retires after ${p.yearsInLeague} NFL seasons (${honorSummary(p).ifBlank { "${p.games} games" }})."
            }
        }
        // Pro Football Hall of Fame: eligible five years after retiring.
        for (p in st.players.filter { !it.active && it.hallOfFame == 0 && year - it.retiredYear >= 5 && year - it.retiredYear <= 25 }) {
            val score = p.allPro * 4 + p.allPro2 * 1.5 + p.proBowls * 1.2 + p.mvps * 6 + p.poy * 3 + p.rings + p.games / 40.0
            val inducted = when {
                score >= 22 -> year - p.retiredYear == 5 || rng.nextDouble() < 0.7
                score >= 16 -> rng.nextDouble() < 0.25
                else -> false
            }
            if (inducted) {
                p.hallOfFame = year + 1
                if (p.coached || p.school == c.userTeamId) news += "Pro Football Hall of Fame: ${c.info(p.school).school}'s ${p.name} (${p.position.label}) is inducted."
            }
        }
        return news
    }

    private fun combine(pos: Position, i: Int, total: Int, v: Int, line: List<Int>): Int = when {
        (pos == Position.WR || pos == Position.TE || pos == Position.K || pos == Position.P) && i == 3 -> max(total, v) // longest
        pos == Position.QB && i == 3 -> v.takeIf { it > 0 && total == 0 } ?: if (v == 0) total else (total + v) / 2 // completion % (rough career average)
        pos == Position.P && i == 1 -> if (total == 0) v else if (v == 0) total else (total + v) / 2
        else -> total + v
    }

    private fun develop(p: ProPlayer, rng: Random): Int {
        val limit = declineAge(p.position)
        val change = when {
            p.age <= 25 -> rng.nextInt(1, 5)
            p.age < limit -> rng.nextInt(-1, 3)
            else -> -rng.nextInt(1, 3 + (p.age - limit))
        }
        return (p.rating + change).coerceAtMost(max(p.ceiling, p.rating)).coerceIn(40, 99)
    }

    private fun secondContract(p: ProPlayer): Int {
        val qb = p.position == Position.QB
        val k = p.position == Position.K || p.position == Position.P
        return when {
            p.rating >= 90 -> if (qb) 55000 else if (k) 6000 else 30000
            p.rating >= 85 -> if (qb) 40000 else if (k) 4500 else 18000
            p.rating >= 80 -> if (qb) 25000 else if (k) 3500 else 10000
            p.rating >= 75 -> if (qb) 8000 else 5000
            p.rating >= 70 -> 2500
            else -> 1200
        }
    }

    private fun rookieSalary(pick: Int): Int = when (roundOf(pick)) {
        1 -> 10500 - (pick - 1) * 230
        2 -> 2000
        3 -> 1400
        8 -> 900
        else -> 1050
    }

    /** A season stat line for the position (see [statLabels]). */
    private fun statLine(p: ProPlayer, gp: Int, gs: Int, rng: Random): List<Int> {
        if (gp == 0) return List(4) { 0 }
        val q = ((p.rating - 70) / 20.0).coerceIn(-0.6, 1.3)
        val share = (gs / 17.0).coerceIn(0.0, 1.0)
        val part = if (gs == 0) 0.06 * gp / 17.0 else share
        fun n(x: Double) = max(0, (x * (1 + gauss(rng) * 0.12)).roundToInt())
        return when (p.position) {
            Position.QB -> {
                // Attempts and yards per attempt vary less than other stats, so even a career year stays near the NFL
                // record (5,477 yards): about 660 attempts at most, and 8.3 yards an attempt.
                val att = ((part * 560 + 4) * (1 + (gauss(rng) * 0.07).coerceIn(-0.18, 0.16))).roundToInt().coerceAtLeast(0)
                val pct = (0.60 + 0.06 * q + gauss(rng) * 0.015).coerceIn(0.5, 0.74)
                val ypa = (6.5 + 1.3 * q + gauss(rng) * 0.35).coerceIn(4.8, 8.3)
                // Attempts and yards per attempt already vary, so yards don't get a second dose of noise.
                listOf((att * ypa).roundToInt(), n(att * (0.034 + 0.02 * q)), n(att * (0.028 - 0.01 * q).coerceAtLeast(0.012)), if (att > 0) (pct * 1000).roundToInt() else 0)
            }
            Position.RB -> {
                val car = part * 270 + 6
                listOf(n(car * (4.0 + 0.6 * q)), n(car * (0.025 + 0.015 * q)), n(part * 42), n(part * 42 * 7.8))
            }
            Position.WR, Position.TE -> {
                val te = p.position == Position.TE
                val rec = n(part * (if (te) 62 else 88) * (1 + 0.25 * q))
                val ypr = (if (te) 10.5 else 12.8) + 1.4 * q
                listOf(rec, n(rec * ypr), n(rec * (0.065 + 0.02 * q)), if (rec > 0) (25 + rng.nextInt(0, 45) + (10 * q).roundToInt()).coerceAtMost(99) else 0)
            }
            Position.OL -> listOf(gs, n(part * (4.5 - 2.5 * q).coerceAtLeast(0.5)), 0, 0)
            Position.DL -> listOf(n(part * 40 + gp), n(part * 2 * (4.5 + 7 * q)), n(part * (7 + 6 * q)), n(part * (1 + 2 * q)))
            Position.LB -> listOf(n(part * 105 + gp * 1.5), n(part * 2 * (1.5 + 3 * q)), n(part * (6 + 4 * q)), n(part * (0.8 + 1.2 * q)))
            Position.CB -> listOf(n(part * 58 + gp), n(part * (1.6 + 3 * q)), n(part * (10 + 8 * q)), if (rng.nextDouble() < 0.12 * part) 1 else 0)
            Position.S -> listOf(n(part * 80 + gp), n(part * (1.8 + 2.2 * q)), n(part * (7 + 4 * q)), if (rng.nextDouble() < 0.1 * part) 1 else 0)
            Position.K -> {
                val fga = if (gs > 0) n(32.0) else 0
                // He can't make more field goals than he tries.
                listOf(n(fga * (0.82 + 0.08 * q).coerceAtMost(0.97)).coerceAtMost(fga), fga, if (gs > 0) n(38.0) else 0, if (fga > 0) (48 + rng.nextInt(0, 9) + (4 * q).roundToInt()) else 0)
            }
            Position.P -> {
                val punts = if (gs > 0) n(66.0) else 0
                listOf(punts, if (punts > 0) ((45 + 3 * q + gauss(rng)) * 10).roundToInt() else 0, n(punts * (0.38 + 0.06 * q)), if (punts > 0) 60 + rng.nextInt(0, 18) else 0)
            }
        }.map { it.coerceAtLeast(0) }
    }

    fun honorSummary(p: ProPlayer): String = listOfNotNull(
        if (p.hallOfFame > 0) "Hall of Fame" else null,
        if (p.mvps > 0) "${if (p.mvps > 1) "${p.mvps}x " else ""}MVP" else null,
        if (p.poy > 0) "${if (p.poy > 1) "${p.poy}x " else ""}Player of the Year" else null,
        if (p.allPro > 0) "${p.allPro}x All-Pro" else null,
        if (p.proBowls > 0) "${p.proBowls}x Pro Bowl" else null,
        if (p.rings > 0) "${p.rings}x Super Bowl champion" else null,
        if (p.roy) "Rookie of the Year" else null,
    ).joinToString(", ")

    // ---------- draft board and early entries ----------

    /** Schools whose pros we follow season by season: every school you've coached. */
    fun trackedSchools(c: Career): Set<String> = (c.history.map { it.teamId } + c.userTeamId).toSet()

    private fun baseGrade(p: Player, rng: Random): Double {
        val upside = (p.potential - p.overall).coerceAtLeast(0) * 0.2
        val youth = if (p.year == ClassYear.JR) 1.0 else 0.0
        val athletic = when (p.position) {
            Position.WR, Position.CB, Position.RB, Position.S -> (p.ratings.speed - 88) * 0.12
            Position.DL, Position.LB -> (p.ratings.speed - 72) * 0.06
            else -> 0.0
        }
        val trait = when (p.devTrait) { DevTrait.ELITE -> 1.5; DevTrait.FAST -> 0.6; else -> 0.0 }
        return p.overall + upside + youth + athletic + trait + gauss(rng) * 4.0 // the combine, pro days and interviews
    }

    /**
     * January (after the bowls): NFL scouts grade every senior and junior in the country. Computer schools' juniors
     * decide right away by where they're projected; yours wait for you (deadline January 15).
     */
    fun buildBoard(c: Career) {
        val st = state(c)
        if (st.boardSeason == c.season && st.board.isNotEmpty()) return
        val rng = Random(c.worldSeed + c.season * 6151L)
        data class Cand(val p: Player, val school: String, val mine: Boolean, val base: Double, val honors: String)
        val cands = mutableListOf<Cand>()
        val legacies = Honors.state(c).legacies.associateBy { it.key }
        fun add(p: Player, school: String, mine: Boolean, starters: Set<Int>) {
            if (p.year != ClassYear.SR && p.year != ClassYear.JR) return
            val leg = legacies[PlayerKeys.of(school, p)]
            val tape = if (p.id in starters) 0.0 else -BACKUP_TAPE
            cands += Cand(p, school, mine, baseGrade(p, rng) + honorBonus(leg) + tape, leg?.honors?.takeLast(3)?.joinToString(", ") ?: "")
        }
        st.userBoost = 0.0
        // Computer juniors who turn pro: decided with their school's roster, so they are gone from it next season.
        val earlyEntrants = mutableSetOf<Pair<String, Int>>()
        for (t in c.teams) {
            if (t.id == c.userTeamId) continue
            // The same players you saw on the field all season, grown by the same rules as yours (see Development),
            // so scouts grade everyone on one yardstick and your good development shows on the board.
            val roster = League.roster(c, t.id, Development.seasonWeeks(c, t.id))
            val starters = startersOf(roster.players)
            roster.players.forEach { add(it, t.id, false, starters) }
            roster.earlyEntrants.forEach { earlyEntrants += t.id to it }
        }
        val mineStart = startersOf(c.roster)
        c.roster.forEach { add(it, c.userTeamId, true, mineStart) }
        // Normalize each position by the player at its usual draft count, then add positional value.
        val thresholds = QUOTA.mapValues { (pos, q) ->
            val sorted = cands.filter { it.p.position == pos }.map { it.base }.sortedDescending()
            // Never below the usual national bar, so a thin class can't make backups look like draft picks.
            max(sorted.getOrElse(q - 1) { sorted.lastOrNull() ?: 70.0 }, CUTOFF_FLOOR[pos] ?: 80.0)
        }
        fun raw(cd: Cand) = cd.base - thresholds[cd.p.position]!! + PREMIUM[cd.p.position]!!
        // A loaded roster's depth splits the snaps and the stats, so scouts see less of its lesser draft prospects:
        // past a school's first [DEEP_ROOM] prospects, each one grades a little lower than the one before.
        val crowd = java.util.IdentityHashMap<Cand, Double>()
        cands.filter { it.mine || Eligibility.finalSeason(it.p) || (it.school to it.p.id) in earlyEntrants }.groupBy { it.school }.values.forEach { list ->
            list.sortedByDescending { raw(it) }.forEachIndexed { i, cd -> if (i >= DEEP_ROOM) crowd[cd] = (i - DEEP_ROOM + 1) * DEEP_STEP }
        }
        fun value(cd: Cand) = raw(cd) - (crowd[cd] ?: 0.0)
        // Computer players coming back to school (juniors, and fourth-year seniors using a fifth season) aren't in the
        // draft, so the board's places go to players who are: the draft fills all 257 picks.
        val ranked = cands.filter { it.mine || Eligibility.finalSeason(it.p) || (it.school to it.p.id) in earlyEntrants }
            .sortedByDescending { value(it) }.take(BOARD_SIZE)
        st.board = ranked.mapIndexed { i, cd ->
            val pick = i + 1
            val declared: Boolean? = when {
                Eligibility.finalSeason(cd.p) -> true
                cd.mine -> if (effectiveRound(pick, value(cd)) <= 5) null else false
                else -> (cd.school to cd.p.id) in earlyEntrants
            }
            prospect(i + 1, cd.p, cd.school, value(cd), pick, declared, cd.mine, cd.honors)
        }.toMutableList()
        st.boardSeason = c.season
        st.cutoffs = thresholds.toMutableMap()
        rerank(st)
    }

    private const val BOARD_SIZE = 560

    /**
     * Grade taken off a player who was a backup on his own team: less game tape for scouts. Real loaded programs
     * send 10-15 players to a draft, not 18-20, because their deep backups rarely get drafted.
     */
    private const val BACKUP_TAPE = 1.5

    /**
     * A school's first [DEEP_ROOM] draft prospects are graded on their own; each one after that grades [DEEP_STEP]
     * lower than the one before. Keeps the top school near the real 12-15 picks a year (the record is 15).
     */
    private const val DEEP_ROOM = 9
    private const val DEEP_STEP = 0.9

    /** Each team's starters by overall at every position (the players with game tape). */
    fun startersOf(players: List<Player>): Set<Int> = Position.entries.flatMap { pos ->
        players.filter { it.position == pos }.sortedByDescending { it.overall }.take(com.pocketcoach.engine.data.RosterGen.startersAt(pos))
    }.map { it.id }.toSet()

    /** A little below the grade of the last player usually drafted at each position on a full national board. */
    private val CUTOFF_FLOOR = mapOf(
        Position.QB to 81.0, Position.RB to 80.0, Position.WR to 84.0, Position.TE to 80.0, Position.OL to 85.0, Position.DL to 84.0,
        Position.LB to 83.0, Position.CB to 83.0, Position.S to 83.0, Position.K to 87.0, Position.P to 87.0,
    )

    private fun prospect(id: Int, p: Player, school: String, value: Double, pick: Int, declared: Boolean?, mine: Boolean, honors: String = "") =
        DraftProspect(id, p.firstName, p.lastName, p.position, school, p.year, p.overall, p.potential, p.ratings.speed, p.devTrait,
            value, pick, declared, if (mine) p.id else null, height = p.height, weight = p.weight, honors = honors)

    /** Award winners and All-Americans rise on draft boards (a Heisman is worth a lot, but tape still rules). */
    private fun honorBonus(l: Legacy?): Double {
        if (l == null) return 0.0
        return (l.heismans * 2.5 + l.allAmericaFirst * 1.5 + (l.allAmerica - l.allAmericaFirst).coerceAtLeast(0) * 0.7 + l.nationalAwards * 0.8).coerceAtMost(4.0)
    }

    /**
     * After a job change: the board's entries for your new school are replaced by the roster you inherited,
     * so the players you see are the ones who get drafted. Its juniors are yours to talk to.
     */
    private fun putRosterOnBoard(c: Career) {
        val st = state(c)
        if (st.board.isEmpty()) return
        val rng = Random(c.worldSeed + c.season * 6163L)
        st.board.removeAll { it.school == c.userTeamId }
        val floor = st.board.minOf { it.value }
        var nextId = (st.board.maxOf { it.id }) + 1
        val starters = startersOf(c.roster)
        for (p in c.roster.filter { it.year == ClassYear.SR || it.year == ClassYear.JR }) {
            val leg = Honors.honorsFor(c, c.userTeamId, p)
            val tape = if (p.id in starters) 0.0 else -BACKUP_TAPE
            val v = baseGrade(p, rng) + honorBonus(leg) + tape - (st.cutoffs[p.position] ?: 84.0) + PREMIUM[p.position]!!
            if (v < floor) continue
            val pick = st.board.count { it.declared != false && it.value > v } + 1
            st.board += prospect(nextId++, p, c.userTeamId, v, pick, if (Eligibility.finalSeason(p)) true else if (effectiveRound(pick, v) <= 5) null else false, true,
                leg?.honors?.takeLast(3)?.joinToString(", ") ?: "")
        }
        rerank(st)
    }

    /** Chance a junior turns pro, by the round he's projected in. */
    private fun declareChance(round: Int) = when (round) { 1 -> 0.95; 2 -> 0.8; 3 -> 0.55; 4 -> 0.3; 5 -> 0.15; 6, 7 -> 0.08; else -> 0.02 }

    /**
     * The round a prospect is really projected in: his spot on the board, but never better than his grade says
     * (a thin board can't turn a backup into a first-rounder). [value] is his board value (0 = the usual last
     * player drafted at his position).
     */
    fun effectiveRound(pick: Int, value: Double): Int {
        val byGrade = when {
            value >= VALUE_ROUND[0] -> 1
            value >= VALUE_ROUND[1] -> 2
            value >= VALUE_ROUND[2] -> 3
            value >= VALUE_ROUND[3] -> 4
            value >= VALUE_ROUND[4] -> 5
            value >= VALUE_ROUND[5] -> 6
            value >= VALUE_ROUND[6] -> 7
            else -> 8
        }
        return max(roundOf(pick), byGrade)
    }

    /** Lowest board value usually seen in each round on a full national board (a little below it, to be safe). */
    private val VALUE_ROUND = listOf(3.0, 1.5, 0.5, -0.5, -1.5, -2.5, -4.0)

    /** Projections only count players who are in the draft (or might be). */
    private fun rerank(st: ProState) {
        st.board.filter { it.declared != false }.sortedByDescending { it.value }.forEachIndexed { i, d -> d.projPick = i + 1 }
    }

    /** Your juniors with a draft grade who haven't decided yet. */
    fun undecided(c: Career): List<DraftProspect> = state(c).board.filter { it.declared == null }

    /** Your players with eligibility left (juniors and fourth-year seniors) who are turning pro. */
    fun declaredJuniorIds(c: Career): Set<Int> {
        val canStay = c.roster.filter { Eligibility.draftChoice(it) }.map { it.id }.toSet()
        return state(c).board.filter { it.declared == true && it.school == c.userTeamId && it.playerId in canStay }.mapNotNull { it.playerId }.toSet()
    }

    /** Your players on the board who could come back (juniors and fourth-year seniors): deciding, staying or leaving. */
    fun yourJuniors(c: Career): List<DraftProspect> {
        val canStay = c.roster.filter { Eligibility.draftChoice(it) }.map { it.id }.toSet()
        return state(c).board.filter { it.playerId != null && it.school == c.userTeamId && it.playerId in canStay }
    }

    /** Ask a junior to come back for his senior year. Returns what he said. */
    fun askToStay(c: Career, d: DraftProspect): String {
        if (d.declared != null || d.askedToStay) return "${d.name} has already decided."
        d.askedToStay = true
        val p = c.roster.firstOrNull { it.id == d.playerId }
        var chance = when (effectiveRound(d.projPick, d.value)) { 1 -> 0.06; 2 -> 0.22; 3 -> 0.45; 4 -> 0.6; else -> 0.75 }
        chance += (c.chemistry - 55) / 200.0 + (c.reputation - 50) / 250.0
        if (c.role != Role.HC) chance -= 0.08
        when (p?.morale) { Morale.HAPPY -> chance += 0.1; Morale.UPSET -> chance -= 0.2; else -> {} }
        val rng = Random(c.worldSeed + d.id * 31L + c.season)
        val stays = rng.nextDouble() < chance.coerceIn(0.02, 0.95)
        d.declared = !stays
        rerank(state(c))
        val next = if (d.year == ClassYear.JR) "his senior year" else "a fifth season"
        return if (stays) "${d.name} is coming back for $next!" else "${d.name} thanked you, but he's entering the NFL Draft."
    }

    /** Let a junior go without a pitch (he decides on his own). */
    fun decideOnHisOwn(c: Career, d: DraftProspect) {
        if (d.declared != null) return
        val rng = Random(c.worldSeed + d.id * 37L + c.season)
        d.declared = rng.nextDouble() < declareChance(effectiveRound(d.projPick, d.value))
        rerank(state(c))
    }

    /** The January 15 deadline: anyone still undecided makes up his own mind. */
    fun decideAll(c: Career) { undecided(c).forEach { decideOnHisOwn(c, it) } }

    /** In-season scouting buzz for a junior or senior on your roster. */
    fun projection(c: Career, p: Player): String? {
        if (p.year != ClassYear.SR && p.year != ClassYear.JR) return null
        state(c).board.firstOrNull { it.playerId == p.id && it.school == c.userTeamId }?.let { return "Projected ${roundText(it.projPick)} (No. ${it.projPick} on the board)" }
        val g = scoutGrade(c, p)
        return when {
            g >= 6 -> "NFL scouts: first-round talent"
            g >= 3 -> "NFL scouts: day-two pick (rounds 2-3)"
            g >= 0 -> "NFL scouts: late-round pick"
            g >= -3 -> "NFL scouts: priority free agent"
            else -> null
        }
    }

    /**
     * In-season NFL scouting grade for a junior or senior (0 = the usual last player drafted at his position).
     * Used before the January board exists, for scouting buzz and bowl opt-outs.
     */
    fun scoutGrade(c: Career, p: Player): Double {
        val cut = state(c).cutoffs[p.position] ?: 84.0
        return p.overall + (p.potential - p.overall).coerceAtLeast(0) * 0.2 + (if (p.year == ClassYear.JR) 1 else 0) - cut + PREMIUM[p.position]!!
    }

    /** The round a [scoutGrade] points to (8 = likely undrafted). */
    fun gradeRound(g: Double): Int = when {
        g >= 6 -> 1
        g >= 4.5 -> 2
        g >= 3 -> 3
        g >= 1.5 -> 4
        g >= 0 -> 6
        else -> 8
    }

    // ---------- draft night ----------

    /** Late April: the 7-round draft. Builds pro careers for picks from your schools and every first-rounder. */
    fun runDraft(c: Career): List<String> {
        val st = state(c)
        val draftYear = c.season + 1
        if (st.drafts.any { it.year == draftYear }) return emptyList()
        ensureLeague(c)
        if (st.board.isEmpty() || st.boardSeason != c.season) buildBoard(c)
        decideAll(c)
        val rng = Random(c.worldSeed + draftYear * 4243L)
        val order = st.lastSeason?.draftOrder?.takeIf { it.size == teams().size } ?: teams().map { it.id }.shuffled(rng)
        val pool = st.board.filter { it.declared == true }.toMutableList()
        val tracked = trackedSchools(c) + st.board.filter { it.playerId != null }.map { it.school }
        val taken = mutableMapOf<String, MutableList<Position>>()
        val cls = DraftClass(draftYear)
        var overall = 0
        val news = mutableListOf<String>()
        val tally = mutableMapOf<String, Int>()
        ROUND_SIZES.forEachIndexed { ri, size ->
            val round = ri + 1
            // Compensatory picks (rounds 3-7) go to teams that lost free agents.
            val roundOrder = order + List(size - order.size) { order[rng.nextInt(order.size)] }
            for (teamId in roundOrder) {
                if (pool.isEmpty()) return@forEachIndexed
                overall++
                val mine = taken.getOrPut(teamId) { mutableListOf() }
                // Quarterback-needy teams reach for one early (one per team), hardest in round 1: even a thin
                // quarterback class almost always has a first-rounder.
                val qbReach = when (round) { 1 -> 4.0; 2 -> 2.5; else -> 0.0 }
                val pickIt = pool.sortedByDescending { it.value + if (it.position == Position.QB) qbReach else 0.0 }.take(12).maxBy { d ->
                    val repeats = mine.count { it == d.position }
                    d.value + (if (d.position == Position.QB && repeats == 0) qbReach else 0.0) + gauss(rng) * 1.0 - repeats * 1.5 - (if (d.position == Position.QB && repeats > 0) 5.0 else 0.0) - (if (d.position == Position.K || d.position == Position.P) (if (repeats > 0) 9.0 else 0.0) else 0.0)
                }
                pool.remove(pickIt)
                mine += pickIt.position
                val coached = pickIt.playerId != null
                val follow = pickIt.school in tracked || round == 1
                val proId = if (follow) addPro(c, pickIt, draftYear, round, overall, teamId, coached, rng).id else 0
                if (follow || coached) cls.picks += DraftPick(round, overall, teamId, pickIt.name, pickIt.position, pickIt.school, coached, proId)
                else cls.picks += DraftPick(round, overall, teamId, pickIt.name, pickIt.position, pickIt.school)
                tally[pickIt.school] = (tally[pickIt.school] ?: 0) + 1
                if (coached) news += endSentence("Round $round, pick $overall: the ${teamName(teamId)} take your ${pickIt.position.label} ${pickIt.name}")
            }
        }
        // Undrafted free agents from your schools: the best of them sign right after the draft.
        for (d in pool.filter { it.school in tracked }.sortedByDescending { it.value }) {
            val signs = rng.nextDouble() < (if (d.projPick <= 300) 0.6 else 0.3)
            if (signs) {
                val team = teams()[rng.nextInt(teams().size)].id
                addPro(c, d, draftYear, 0, 0, team, d.playerId != null, rng)
                cls.undrafted += "${d.position.label} ${d.name} (${c.info(d.school).abbr}) signs with the ${teamName(team)}"
            }
        }
        // School pick counts for the recruiting "NFL pipeline" grade.
        for (t in c.teams) {
            val list = st.schoolPicks.getOrPut(t.id) { mutableListOf() }
            list += tally[t.id] ?: 0
            while (list.size > 4) list.removeAt(0)
        }
        // Older drafts keep only round 1 and your schools' picks.
        st.drafts.forEach { old -> old.picks.retainAll { it.round == 1 || it.school in tracked } }
        st.drafts += cls
        val yours = cls.picks.count { it.school == c.userTeamId }
        val first = cls.picks.firstOrNull()
        news.add(0, "$draftYear NFL Draft: ${c.userTeam.school} had $yours player${if (yours == 1) "" else "s"} drafted." +
            (first?.let { " No. 1 overall: ${it.name}, ${it.position.label}, ${c.info(it.school).school} (${teamName(it.team)})." } ?: ""))
        st.recap.addAll(0, news)
        while (st.recap.size > 30) st.recap.removeAt(st.recap.lastIndex)
        val top10 = cls.picks.filter { it.pick <= 10 }.joinToString("; ") { "${it.pick}. ${teamName(it.team)}: ${it.position.label} ${it.name}, ${c.info(it.school).school}" }
        News.nflStory(c, "draft", "$draftYear NFL Draft: ${first?.let { "${it.name} goes No. 1" } ?: "the picks are in"}",
            "Top 10: $top10." + (if (yours > 0) " ${c.userTeam.school} had $yours player${if (yours == 1) "" else "s"} drafted." else ""), listOfNotNull(first?.school, c.userTeamId), big = true)
        return news
    }

    private fun addPro(c: Career, d: DraftProspect, year: Int, round: Int, pick: Int, team: String, coached: Boolean, rng: Random, legacy: Boolean = false): ProPlayer {
        val st = state(c)
        val n = if (round == 0) 300 else pick
        val rating = (76 - 14 * ln(n.toDouble()) / ln(257.0) + gauss(rng) * 2.5).roundToInt().coerceIn(52, 84)
        val room = when (d.devTrait) { DevTrait.ELITE -> rng.nextInt(10, 20); DevTrait.FAST -> rng.nextInt(7, 15); DevTrait.LATE_BLOOMER -> rng.nextInt(6, 16); else -> rng.nextInt(2, 12) } +
            ((d.potential - d.overall) / 3).coerceIn(0, 6)
        val p = ProPlayer(
            st.nextId++, d.first, d.last, d.position, d.school, coached, year, round, pick, team,
            age = if (d.year == ClassYear.JR) 21 + rng.nextInt(0, 2) else 22 + rng.nextInt(0, 2),
            rating = rating, ceiling = (rating + room).coerceAtMost(99), contractYearsLeft = if (round == 1) 5 else 4,
            salaryK = rookieSalary(if (round == 0) 999 else pick), legacy = legacy, collegeHonors = d.honors,
        )
        st.players += p
        return p
    }

    /** After draft night: clear the board. */
    fun finishDraft(c: Career) {
        state(c).board.clear()
    }

    /** Your former players (and your current school's alumni) in the NFL. */
    fun alumni(c: Career, schoolOnly: String? = null): List<ProPlayer> =
        state(c).players.filter { if (schoolOnly != null) it.school == schoolOnly else (it.coached || it.school in trackedSchools(c)) }

    // ---------- program history before your career ----------

    /**
     * When you take over a school, its recent NFL history is filled in (about 12 drafts back), so the program has
     * active pros, retired legends who can come back as coaches or donors, and a draft record from day one.
     */
    fun seedHistory(c: Career, schoolId: String) {
        val st = state(c)
        if (schoolId in st.seededSchools) return
        st.seededSchools += schoolId
        ensureLeague(c)
        val info = c.info(schoolId)
        val rating = c.ts(schoolId)?.let { TeamFactory.ratingFor(info, it.prestige, it.rating) } ?: info.overall
        val perYear = expectedPicks(rating)
        val rng = Random(c.worldSeed xor schoolId.hashCode().toLong() xor 0x4E464CL)
        val years = 14
        val start = c.season - years
        val made = mutableListOf<ProPlayer>()
        for (y in start until c.season) {
            val count = poisson(perYear, rng)
            repeat(count) {
                val pos = weightedPos(rng)
                val pick = (rng.nextDouble().let { u -> u * u } * TOTAL_PICKS).toInt().coerceIn(1, TOTAL_PICKS).let { if (rating >= 88) (it * 0.8).toInt().coerceAtLeast(1) else it }
                val first = Names.first[rng.nextInt(Names.first.size)]
                val d = DraftProspect(0, first, Names.lastFor(first, rng), pos, schoolId, ClassYear.SR,
                    80, 85, 80, if (rng.nextInt(10) == 0) DevTrait.ELITE else DevTrait.NORMAL, 0.0, pick, true)
                made += addPro(c, d, y + 1, roundOf(pick), pick, teams()[rng.nextInt(teams().size)].id, false, rng, legacy = true)
            }
        }
        // Play out their careers to today (stats kept as totals only), through the last NFL season already played
        // (a school taken over in January also gets the season that just ended).
        val ids = made.map { it.id }.toSet()
        val lastPlayed = max(c.season - 1, st.lastSeason?.year ?: 0)
        for (y in start + 1..lastPlayed) {
            val champ = st.lastSeason?.takeIf { it.year == y }?.champion ?: teams()[rng.nextInt(teams().size)].id
            val keep = st.players
            st.players = keep.filter { it.id in ids }.toMutableList()
            simProSeasons(c, y, champ, rng)
            st.players = (keep.filter { it.id !in ids } + st.players).toMutableList()
        }
        made.forEach { it.seasons.clear() }
        // Recent pick counts for the pipeline grade.
        if (st.schoolPicks[schoolId].isNullOrEmpty()) st.schoolPicks[schoolId] = made.groupBy { it.draftYear }.let { g -> (c.season - 3..c.season).map { g[it]?.size ?: 0 } }.toMutableList()
    }

    private fun poisson(lambda: Double, rng: Random): Int {
        val l = exp(-lambda)
        var k = 0
        var p = 1.0
        do { k++; p *= rng.nextDouble() } while (p > l)
        return k - 1
    }

    private fun weightedPos(rng: Random): Position {
        val total = QUOTA.values.sum()
        var r = rng.nextInt(total)
        for ((pos, q) in QUOTA) { if (r < q) return pos; r -= q }
        return Position.WR
    }

    /** About how many players a team of this rating sends to the draft each year (blue bloods 8-13, Group of 6 under 1). */
    fun expectedPicks(rating: Int): Double = (exp((rating - 70) / 7.5) * 0.55).coerceIn(0.15, 13.0)

    // ---------- recruiting impact ----------

    /** Picks per year over the last few drafts (estimated from team strength until there are real drafts). */
    fun picksPerYear(c: Career, schoolId: String): Double {
        val list = state(c).schoolPicks[schoolId]
        val info = c.info(schoolId)
        val est = expectedPicks(c.ts(schoolId)?.rating?.takeIf { it > 0 } ?: info.overall)
        if (list.isNullOrEmpty()) return est
        val real = list.average()
        return (real * list.size + est * (4 - list.size).coerceAtLeast(0)) / max(4, list.size)
    }

    /** Recruiting grade (10..99) for the "NFL pipeline" motive. */
    fun pipelineGrade(c: Career, schoolId: String): Int = (18 + picksPerYear(c, schoolId) * 7.5).roundToInt().coerceIn(10, 99)

    fun pipelineText(c: Career, schoolId: String): String {
        val list = state(c).schoolPicks[schoolId]
        return if (list.isNullOrEmpty()) "about ${picksPerYear(c, schoolId).roundToInt()} NFL picks a year"
        else "${list.sum()} NFL picks in the last ${list.size} draft${if (list.size == 1) "" else "s"}"
    }

    // ---------- alumni coming home ----------

    /** His age today: a retired player keeps getting older after his last season. */
    fun ageNow(c: Career, p: ProPlayer): Int = if (p.active) p.age else p.age + (c.season - p.retiredYear).coerceAtLeast(0)

    private fun eligibleToReturn(c: Career, p: ProPlayer) = !p.active && p.returned.isBlank() && p.school == c.userTeamId && ageNow(c, p) <= 64 && c.season - p.retiredYear >= 1

    /** Retired alumni of your school who want to coach there (added to the coordinator hiring pool). */
    fun alumniCoaches(c: Career, role: Role, rng: Random): List<Coach> {
        val offense = role == Role.OC
        return state(c).players.filter { eligibleToReturn(c, it) && (it.position.side == Side.OFFENSE) == offense && it.position.side != Side.SPECIAL }
            .filter { rng.nextDouble() < 0.35 }.sortedByDescending { it.proBowls * 3 + it.games / 20 }.take(2).map { p ->
                val years = max(1, p.games / 15)
                val sinceRetire = c.season - p.retiredYear
                val iq = if (p.position == Position.QB || p.position == Position.LB || p.position == Position.S) 6 else 0
                val calling = (44 + years + iq + min(sinceRetire, 15) * 2 + rng.nextInt(-5, 6)).coerceIn(35, 88)
                val fame = p.proBowls * 3 + p.allPro * 4 + p.mvps * 8 + (if (p.hallOfFame > 0) 10 else 0)
                val schemes = Scheme.entries.filter { it.offense == offense }
                Coach(
                    p.name, role, calling, (58 + fame + rng.nextInt(-4, 5)).coerceIn(45, 97), (48 + years * 2 + rng.nextInt(-5, 6)).coerceIn(35, 92),
                    schemes[rng.nextInt(schemes.size)], ((calling - 40) * (if (c.userTeam.conference in Postseason.POWER4) 40 else 11) + 200).coerceAtLeast(150),
                    ageNow(c, p), proId = p.id, alumNote = "Former ${c.userTeam.abbr} and NFL ${p.position.label}${honorSummary(p).takeIf { it.isNotBlank() }?.let { " ($it)" } ?: " ($years NFL seasons)"}",
                )
            }
    }

    /** Wealthy former players who give back to your school's NIL collective. */
    fun alumniBoosters(c: Career, base: Double, rng: Random): List<Booster> =
        state(c).players.filter { (eligibleToReturn(c, it) || it.active && it.earningsK >= 60_000 && it.school == c.userTeamId && it.returned.isBlank()) && it.earningsK >= 6_000 }
            .filter { rng.nextDouble() < 0.4 }.sortedByDescending { it.earningsK }.take(2).map { p ->
                val gift = (base * (1.2 + p.earningsK / 30_000.0)).roundToInt().coerceAtMost((base * 3).roundToInt())
                Booster(p.name, "Former NFL ${p.position.label}${honorSummary(p).takeIf { it.isNotBlank() }?.let { ", $it" } ?: ""}", gift,
                    BoosterWish.entries[rng.nextInt(BoosterWish.entries.size)], proId = p.id)
            }

    fun markReturned(c: Career, proId: Int, what: String) {
        if (proId == 0) return
        state(c).players.firstOrNull { it.id == proId }?.let { if (it.returned.isBlank()) it.returned = what }
    }

    // ---------- the offseason hooks ----------

    /** Called when the offseason starts (January): the NFL season ends, then the draft board and early entries. */
    fun openOffseason(c: Career): List<String> {
        seedHistory(c, c.userTeamId)
        val news = simNflSeason(c, c.season)
        buildBoard(c)
        val st = state(c)
        // Juniors who sat out the bowl to get ready for the draft have already made up their minds.
        val optedOut = BowlSeason.optedOutIds(c)
        st.board.filter { it.declared != true && it.playerId in optedOut && it.school == c.userTeamId }.forEach { it.declared = true }
        rerank(st)
        st.recap = news.toMutableList()
        st.lastSeason?.takeIf { it.year == c.season }?.let { r ->
            News.nflStory(c, "superbowl", "${teamName(r.champion)} win the Super Bowl", "The ${teamName(r.champion)} beat the ${teamName(r.runnerUp)} ${r.score}. " +
                news.drop(1).take(4).joinToString(" "), listOf(c.userTeamId))
        }
        val mine = yourJuniors(c)
        if (mine.isNotEmpty()) st.recap += "${mine.size} of your players with eligibility left have NFL draft grades. They decide by January 15."
        return news
    }

    /** When you change jobs: your old school's juniors decide on their own, and the new school's history is filled in. */
    fun changedSchool(c: Career, oldTeam: String) {
        state(c).board.filter { it.school == oldTeam && it.declared == null }.forEach { decideOnHisOwn(c, it) }
        putRosterOnBoard(c)
        seedHistory(c, c.userTeamId)
    }

}
