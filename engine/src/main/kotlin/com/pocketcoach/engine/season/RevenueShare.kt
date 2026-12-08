package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Morale
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.TeamInfo
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** The real revenue-sharing rules from the data pack (datapack/revenue_sharing.json). */
@Serializable
class RevenueRules(
    val firstSeason: Int = 2025,
    val firstCapK: Int = 20_500,
    val yearlyGrowth: Double = 0.04,
    val footballShare: Double = 0.75,
    val notPaying: List<String> = emptyList(),
    val notPayingReason: String = "",
)

/** Your roster's revenue-share pay (save version 34+). Built from the roster on first use. */
@Serializable
class PayrollState(
    var season: Int = 0,
    var schoolId: String = "",
    /** Player id -> school pay this season, in $K. Missing = unpaid (walk-ons, deep backups). */
    val pay: MutableMap<Int, Int> = mutableMapOf(),
    /** Player id -> raise already agreed for next season, in $K. */
    val nextPay: MutableMap<Int, Int> = mutableMapOf(),
    /** Staff hand out money left over at the start of each season to the most underpaid players. */
    var staffTopUp: Boolean = true,
)

enum class PayStatus(val label: String) { UNPAID("Unpaid"), UNDERPAID("Underpaid"), FAIR("Fair"), OVERPAID("Overpaid") }

/**
 * Revenue sharing (House settlement, from July 2025): each school may pay its athletes directly from a yearly pool
 * capped at about $20.5M, growing 4% a year. Most FBS schools give about 75% of it to football. Power conference
 * schools spend near the cap; smaller schools spend what they can afford. Booster NIL money is extra, but deals go
 * through the NIL Go clearinghouse, which only clears pay inside a fair range for the player.
 */
object RevenueShare {
    private val json = Json { ignoreUnknownKeys = true }
    val rules: RevenueRules by lazy { DataPackLoader.text("revenue_sharing.json")?.let { json.decodeFromString(RevenueRules.serializer(), it) } ?: RevenueRules() }

    /** The national cap (all sports) for the school year that starts in the fall of [season], in $K. */
    fun capK(season: Int): Int =
        (rules.firstCapK * (1 + rules.yearlyGrowth).pow((season - rules.firstSeason).coerceAtLeast(0))).roundToInt()

    fun pays(info: TeamInfo) = info.id !in rules.notPaying

    /** How much of the cap a school actually spends (0..1): power schools near all of it, smaller schools far less. */
    fun spendShare(info: TeamInfo): Double = when {
        !pays(info) -> 0.0
        info.conference in Postseason.POWER4 || (info.conference == "Independent" && info.brand >= 60) -> (0.80 + info.brand * 0.002).coerceIn(0.80, 1.0)
        else -> (0.10 + info.nilBudget * 0.035).coerceIn(0.12, 0.55)
    }

    /** Football's yearly revenue-share budget for a school, in $K. */
    fun budgetK(info: TeamInfo, season: Int): Int = (capK(season) * rules.footballShare * spendShare(info)).roundToInt()

    fun budgetK(c: Career, season: Int = c.season) = budgetK(c.userTeam, season)

    /** How much a computer school's total offers lean on its revenue-share money (rich schools bid more). */
    fun rivalPayFactor(c: Career, schoolId: String) = 0.75 + 0.4 * spendShare(c.info(schoolId))

    // ---------- what players are worth ----------

    /** A player's market value per year ($K): what a school with full money would pay him. */
    fun marketK(p: Player): Int {
        // Pay climbs steeply with talent: an elite starter earns many times what a solid backup does.
        val base = 12.0 * exp((p.overall - 60) / 7.0)
        val pos = when (p.position) {
            Position.QB -> 1.9; Position.DL -> 1.15; Position.OL, Position.WR, Position.CB -> 1.0
            Position.LB, Position.S -> 0.9; Position.RB, Position.TE -> 0.8; Position.K, Position.P -> 0.25
        }
        val year = when (p.year) { ClassYear.FR -> 0.8; ClassYear.SO -> 0.95; else -> 1.0 }
        return (base * pos * year / 5).roundToInt() * 5
    }

    /** What this school would pay him if it split its money by value: his fair share here. */
    fun fairK(c: Career, p: Player): Int {
        val total = c.roster.sumOf { marketK(it) }.coerceAtLeast(1)
        // A school with less talent than money still spends it (up to 2.5x a player's value); a loaded roster gets less each.
        val ratio = min(2.5, budgetK(c) * 0.92 / total)
        return (marketK(p) * ratio / 5).roundToInt() * 5
    }

    fun status(c: Career, p: Player): PayStatus {
        val pay = payOf(c, p.id)
        val fair = fairK(c, p)
        return when {
            fair < 15 -> if (pay > max(60, marketK(p) * 2)) PayStatus.OVERPAID else PayStatus.FAIR
            pay <= 0 -> PayStatus.UNPAID
            pay < fair * 0.7 -> PayStatus.UNDERPAID
            pay > fair * 1.5 -> PayStatus.OVERPAID
            else -> PayStatus.FAIR
        }
    }

    // ---------- the payroll ----------

    fun state(c: Career): PayrollState {
        val s = c.payroll
        if (s.schoolId == c.userTeamId && s.season != 0) {
            val ids = c.roster.map { it.id }.toSet()
            s.pay.keys.retainAll(ids)
            s.nextPay.keys.retainAll(ids)
            return s
        }
        // First use (older saves, new careers) or a new job: the staff split the money fairly.
        val fresh = PayrollState(season = c.season, schoolId = c.userTeamId, staffTopUp = s.staffTopUp)
        c.payroll = fresh
        staffSplit(c)
        return fresh
    }

    fun payOf(c: Career, id: Int) = c.payroll.pay[id] ?: 0

    fun spentK(c: Career) = state(c).pay.values.sum()
    fun roomK(c: Career) = budgetK(c) - spentK(c)

    /** Split the budget by value, keeping about 8% back for raises and surprises. */
    fun staffSplit(c: Career) {
        val s = c.payroll
        s.pay.clear()
        if (!pays(c.userTeam)) return
        for (p in c.roster) fairK(c, p).takeIf { it > 0 }?.let { s.pay[p.id] = it }
    }

    /** Change a player's pay this season. Returns a short result line. Cutting pay upsets him. */
    fun setPay(c: Career, playerId: Int, newK: Int): String {
        val s = state(c)
        val p = c.roster.firstOrNull { it.id == playerId } ?: return "He's no longer on the roster."
        if (!pays(c.userTeam)) return rules.notPayingReason
        val now = s.pay[playerId] ?: 0
        val target = newK.coerceAtLeast(0)
        if (target == now) return "No change."
        if (target - now > roomK(c)) return "Not enough room under your budget (${Recruiting.money(roomK(c).coerceAtLeast(0))} left)."
        if (target == 0) s.pay.remove(playerId) else s.pay[playerId] = target
        if (target < now) {
            val i = c.roster.indexOfFirst { it.id == playerId }
            val mood = if (p.morale == Morale.HAPPY) Morale.NEUTRAL else Morale.UPSET
            c.roster[i] = p.copy(morale = mood)
            return "${p.name} takes the pay cut badly (morale ${mood.name.lowercase()})."
        }
        if (target >= fairK(c, p) && p.morale == Morale.UPSET) {
            val i = c.roster.indexOfFirst { it.id == playerId }
            c.roster[i] = p.copy(morale = Morale.NEUTRAL)
        }
        return "${p.name} now earns ${Recruiting.money(target)} a year."
    }

    /** Give money still unspent to the most underpaid players, up to what's fair. */
    fun topUp(c: Career): Int {
        val s = state(c)
        var room = roomK(c) - (budgetK(c) * 0.03).roundToInt()
        var given = 0
        val needy = c.roster.map { it to (fairK(c, it) - payOf(c, it.id)) }.filter { it.second > 0 }.sortedByDescending { it.first.overall }
        for ((p, short) in needy) {
            if (room <= 0) break
            val add = min(short, room)
            s.pay[p.id] = payOf(c, p.id) + add
            room -= add
            given += add
        }
        return given
    }

    // ---------- next season (recruits, transfers and raises) ----------

    /** Pay already promised for next season to players who are staying. */
    fun returningK(c: Career): Int {
        val st = Recruiting.state(c)
        val turningPro = Pros.declaredJuniorIds(c)
        val s = state(c)
        val gone = FifthYears.movingOn(c)
        return c.roster.filter { FifthYears.hasYearLeft(it, gone) && it.id !in st.departing && it.id !in turningPro }
            .sumOf { s.nextPay[it.id] ?: s.pay[it.id] ?: 0 }
    }

    /** Revenue share promised to recruits and transfers who committed to you, or to your open offers. */
    fun promisedK(c: Career): Int = Recruiting.state(c).prospects
        .filter { p -> p.userRev > 0 && c.userTeamId in p.offers && p.fromTeam != c.userTeamId && (p.committedTo == null || p.committedTo == c.userTeamId) && !(p.signed && p.committedTo != c.userTeamId) }
        .sumOf { it.userRev }

    /** Room left under next season's budget for new offers and raises. */
    fun nextRoomK(c: Career): Int = budgetK(c, c.season + 1) - returningK(c) - promisedK(c)

    /**
     * The most booster NIL the NIL Go clearinghouse will clear for this player per year: deals must pay inside a
     * fair range for what he's worth to sponsors. Stars and quarterbacks at big-brand schools are worth the most.
     */
    fun nilGoLimitK(c: Career, p: Prospect): Int {
        val brand = c.userTeam.brand
        return ((p.nilAsk * (0.30 + brand / 200.0)) / 5).roundToInt() * 5
    }

    /** The same for a player on your roster (raises). */
    fun nilGoLimitK(c: Career, p: Player): Int = ((marketK(p) * (0.30 + c.userTeam.brand / 200.0)) / 5).roundToInt() * 5

    /** Pay a raise next season out of revenue share. */
    fun agreeRaise(c: Career, playerId: Int, newK: Int) { state(c).nextPay[playerId] = newK }

    /**
     * Extra transfer-portal risk (in percent) for a player who is paid less than this school can afford him,
     * plus a small market pull on stars who could earn far more elsewhere.
     */
    fun transferRisk(c: Career, p: Player): Int {
        if (!pays(c.userTeam)) return 0
        val pay = state(c).nextPay[p.id] ?: payOf(c, p.id)
        val fair = fairK(c, p)
        if (fair < 50) return 0
        val short = (1.0 - pay.toDouble() / fair).coerceIn(0.0, 1.0)
        val star = p.overall >= League.userOverall(c)
        var risk = (short * (if (star) 40 else 22)).roundToInt()
        if (star) risk += ((1.0 - pay.toDouble() / marketK(p).coerceAtLeast(1)).coerceIn(0.0, 1.0) * 8).roundToInt()
        return risk
    }

    /** After roster turnover: raises take effect, newcomers get what they were promised, leavers drop off. */
    fun afterRosterTurnover(c: Career, joined: Map<Int, Int>) {
        val s = state(c)
        for ((id, k) in s.nextPay) if (k > 0) s.pay[id] = k else s.pay.remove(id)
        s.nextPay.clear()
        for ((id, k) in joined) if (k > 0) s.pay[id] = k
        val ids = c.roster.map { it.id }.toSet()
        s.pay.keys.retainAll(ids)
    }

    /** A new season: next year's budget applies; staff hand out leftover money if allowed. Returns a news line or null. */
    fun startSeason(c: Career): String? {
        val s = state(c)
        if (s.season == c.season) return null
        s.season = c.season
        if (!pays(c.userTeam)) return null
        val given = if (s.staffTopUp) topUp(c) else 0
        val under = c.roster.count { it.overall >= League.userOverall(c) && status(c, it) == PayStatus.UNDERPAID }
        return "Revenue sharing: ${Recruiting.money(budgetK(c))} for football this year (national cap ${Recruiting.money(capK(c.season))}). " +
            "${Recruiting.money(spentK(c))} paid out" + (if (given > 0) ", including ${Recruiting.money(given)} your staff gave to underpaid players" else "") + "." +
            (if (under > 0) " $under of your best players feel underpaid." else "")
    }
}
