package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.sim.CrowdSetup
import com.pocketcoach.engine.sim.GameConditions
import com.pocketcoach.engine.sim.KickoffSlot
import com.pocketcoach.engine.sim.Sky
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt
import kotlin.random.Random

/** Ticket prices the head coach (or the athletic director) sets for the season. */
enum class TicketPrice(val label: String, val blurb: String, val priceMult: Double, val demand: Double) {
    LOW("Fan friendly", "Cheaper seats: fuller and louder stadium, less money", 0.8, 0.07),
    NORMAL("Standard", "Market price", 1.0, 0.0),
    HIGH("Premium", "More money per seat, but more empty seats and a quieter crowd", 1.25, -0.09),
}

/** One of your home games at the gate. */
@Serializable
data class GateGame(
    val week: Int,
    val opponentId: String,
    val opponentName: String,
    val attendance: Int,
    val capacity: Int,
    /** Ticket money for the athletic department, $K. */
    val revenueK: Int,
    /** The part of it that went into the facilities fund, $K. */
    val toFundK: Int,
) {
    val sellout get() = attendance >= capacity
    val fill get() = if (capacity > 0) attendance.toDouble() / capacity else 0.0
}

/** Ticket office for the user's school (save version 13+). */
@Serializable
class TicketState(
    var season: Int = 0,
    var price: TicketPrice = TicketPrice.NORMAL,
    /** Season tickets sold this year (a floor on every home crowd). */
    var seasonTickets: Int = 0,
    val games: MutableList<GateGame> = mutableListOf(),
    /** Last season's totals, for comparison. */
    var lastSeasonRevenueK: Int = 0,
    var lastSeasonAverage: Int = 0,
)

/** A crowd estimate for one game. */
data class GateForecast(val attendance: Int, val capacity: Int, val reasons: List<String>) {
    val fill get() = if (capacity > 0) attendance.toDouble() / capacity else 1.0
    val sellout get() = capacity in 1..attendance
}

/**
 * Ticket sales and attendance. Every stadium's real size comes from the data pack (its biggest crowd).
 * Before the season fans buy season tickets based on the program's brand, last season's wins and your reputation;
 * each home game then sells walk-up tickets based on how the team is doing, the opponent, rivalries, kickoff time
 * and weather. Fuller stadiums are louder, and part of the ticket money goes into the facilities fund.
 */
object Tickets {
    /** Share of ticket money the athletic department puts into the football facilities fund. */
    const val FUND_SHARE = 0.15

    fun state(c: Career): TicketState {
        val t = c.tickets
        if (t.season != c.season) startOfSeason(c)
        return c.tickets
    }

    private fun brandOf(c: Career, id: String): Int = c.info(id).let { if (it.brand > 0) it.brand else it.prestige }

    /** Real stadium size for a school's home games (biggest crowd seen there), or an estimate from the brand. */
    fun capacityFor(c: Career, teamId: String): Int {
        val info = c.info(teamId)
        val real = com.pocketcoach.engine.data.DataPackLoader.venue(info.stadium, info.city)?.capacity ?: 0
        return if (real > 0) real else (22_000 + brandOf(c, teamId) * 650)
    }

    fun capacityFor(c: Career, g: ScheduledGame): Int {
        val real = GameDay.venueFor(c, g)?.capacity ?: 0
        return if (real > 0) real else capacityFor(c, g.homeId)
    }

    /** Average price of a ticket in dollars: bigger brands and Power 4 schools charge more. */
    fun ticketPrice(c: Career, teamId: String, price: TicketPrice = TicketPrice.NORMAL): Double {
        val p4 = c.info(teamId).conference in Postseason.POWER4
        return (22 + brandOf(c, teamId) * 0.7) * (if (p4) 1.0 else 0.6) * price.priceMult
    }

    /** Season-ticket share of the stadium for the user's school this year. */
    fun seasonTicketShare(c: Career, price: TicketPrice = c.tickets.price): Double {
        val brand = brandOf(c, c.userTeamId)
        val last = c.history.lastOrNull { it.teamId == c.userTeamId }
        val winBoost = if (last == null) 0.0 else ((last.wins - last.losses) * 0.012).coerceIn(-0.10, 0.12)
        val stadium = c.facilities?.areas?.firstOrNull { it.area == FacilityArea.STADIUM }?.level ?: 2
        val share = 0.40 + brand * 0.005 + winBoost + (c.reputation - 40) * 0.0015 + (stadium - 2) * 0.015 + price.demand
        return share.coerceIn(0.25, 0.92)
    }

    /** New season: archive last year and sell season tickets. Called from [SeasonEngine.startSeason]. */
    fun startOfSeason(c: Career) {
        val t = c.tickets
        if (t.season == c.season) return
        if (t.games.isNotEmpty()) {
            t.lastSeasonRevenueK = t.games.sumOf { it.revenueK }
            t.lastSeasonAverage = t.games.sumOf { it.attendance } / t.games.size
        }
        t.games.clear()
        t.season = c.season
        // The athletic director prices tickets for coordinators.
        if (c.role != Role.HC) t.price = TicketPrice.NORMAL
        t.seasonTickets = (capacityFor(c, c.userTeamId) * seasonTicketShare(c, t.price) / 10).roundToInt() * 10
    }

    /** Why the price can't change right now, or null. */
    fun canSetPrice(c: Career): String? = when {
        c.role != Role.HC -> "The athletic director sets ticket prices"
        c.liveGame != null -> "Finish the game in progress first"
        else -> null
    }

    /**
     * Change the price. Season tickets are already sold, but walk-up demand (and next year's renewals) follow the new price;
     * cheaper seats before the first home game also sell a few more season tickets.
     */
    fun setPrice(c: Career, p: TicketPrice): String? {
        canSetPrice(c)?.let { return it }
        val t = state(c)
        t.price = p
        if (t.games.isEmpty()) t.seasonTickets = (capacityFor(c, c.userTeamId) * seasonTicketShare(c, p) / 10).roundToInt() * 10
        return null
    }

    /** Expected crowd for a game. Deterministic, so the week hub forecast matches the game. */
    fun forecast(c: Career, g: ScheduledGame, wx: GameConditions): GateForecast {
        val cap = capacityFor(c, g)
        val reasons = mutableListOf<String>()
        val homeId = g.homeId
        val awayId = g.awayId
        val home = c.ts(homeId)
        val away = c.ts(awayId)
        val userHome = homeId == c.userTeamId && !g.neutral
        var demand: Double
        if (g.neutral) {
            // Bowls and neutral-site games: both fan bases travel.
            demand = 0.55 + (brandOf(c, homeId) + brandOf(c, awayId)) * 0.0035
            if (g.week >= c.firstPostseasonWeek) demand += 0.08
        } else {
            demand = 0.50 + brandOf(c, homeId) * 0.004
            val played = (home?.wins ?: 0) + (home?.losses ?: 0)
            if (played >= 2) {
                val form = ((home!!.wins - home.losses) * 0.025).coerceIn(-0.15, 0.15)
                demand += form
                if (form >= 0.1) reasons += "Fans are buying in"
                if (form <= -0.1) reasons += "Losing season keeps fans home"
            }
            if (userHome) demand += price(c).demand + (c.reputation - 40) * 0.001
        }
        val hr = home?.rank ?: 0
        val ar = away?.rank ?: 0
        if (hr in 1..10 && !g.neutral) demand += 0.08 else if (hr in 1..25 && !g.neutral) demand += 0.04
        if (ar in 1..25) { demand += 0.08; reasons += "Ranked visitor" }
        if (g.rivalry.isNotBlank()) { demand += 0.15; reasons += "Rivalry game" }
        demand += (brandOf(c, awayId) - 50) * 0.002
        val fcs = awayId == "fcs"
        if (fcs || ((home?.rating ?: 70) - (away?.rating ?: 70)) >= 15) { demand -= 0.08; reasons += "Weak opponent" }
        if (wx.kickoff == KickoffSlot.NIGHT) demand += 0.03
        // Big-game events sell tickets too.
        val big = Atmosphere.forGame(c, g)
        if (big.showOnCampus) demand += 0.06
        if (big.homecoming) { demand += 0.05; reasons += "Homecoming" }
        if (big.colorOut.isNotBlank()) demand += 0.04
        if (g.week >= 9 && !g.neutral) demand += 0.02
        if (!wx.indoor) {
            when (wx.sky) {
                Sky.DOWNPOUR -> { demand -= 0.08; reasons += "Downpour" }
                Sky.RAIN -> { demand -= 0.04; reasons += "Rain" }
                Sky.SNOW -> { demand -= 0.04; reasons += "Snow" }
                else -> {}
            }
            if (wx.tempF <= 30) { demand -= 0.05; reasons += "Bitter cold" }
            else if (wx.tempF >= 95) demand -= 0.03
        }
        val rng = Random(c.worldSeed * 13 + c.season * 211L + g.week * 7L + homeId.hashCode())
        demand += rng.nextDouble(-0.03, 0.03)
        val floor = if (userHome) state(c).seasonTickets.toDouble() / cap else 0.35 + brandOf(c, homeId) * 0.004
        val fill = maxOf(demand, floor).coerceIn(0.2, 1.0)
        val attendance = if (fill >= 0.985) cap else (cap * fill / 10).roundToInt() * 10
        if (attendance >= cap) reasons.add(0, "Sellout")
        return GateForecast(attendance, cap, reasons.distinct())
    }

    private fun price(c: Career) = c.tickets.price

    /**
     * The crowd changes how loud the stadium gets: a sellout keeps the full noise, empty seats take it down.
     * [setup] is the pulse from brand, stadium size and the matchup.
     */
    fun applyToCrowd(setup: CrowdSetup, gate: GateForecast): CrowdSetup {
        val fill = gate.fill
        var base = setup.base.toDouble()
        val reasons = setup.reasons.filterNot { it.startsWith("Crowd of") }.toMutableList()
        when {
            gate.sellout -> { base += 3; reasons.add(0, "Sellout crowd of ${"%,d".format(gate.attendance)}") }
            fill < 0.85 -> { base -= (0.85 - fill) * 40; reasons += "Empty seats (${(fill * 100).roundToInt()}% full)" }
            gate.attendance >= 85_000 -> reasons.add(0, "Crowd of ${"%,d".format(gate.attendance)}")
        }
        return setup.copy(base = base.roundToInt().coerceIn(10, 92), reasons = reasons)
    }

    /** Book a finished home game's gate (only the user's real home games earn the school ticket money). */
    fun recordGame(c: Career, g: ScheduledGame) {
        if (g.homeId != c.userTeamId || g.neutral) return
        val t = state(c)
        if (t.games.any { it.week == g.week }) return
        val gate = forecast(c, g, GameDay.conditions(c, g))
        val revenueK = (gate.attendance * ticketPrice(c, c.userTeamId, t.price) / 1000).roundToInt()
        // A non-conference home game you signed yourself already paid its gate share into the fund when the season began.
        val prepaid = FutureSchedule.state(c).games.any { it.season == c.season && it.kind != FutureKind.REAL && it.homeId == c.userTeamId && it.week == g.week }
        val toFund = if (prepaid) 0 else (revenueK * FUND_SHARE).roundToInt()
        Facilities.state(c).fundK += toFund
        val opp = c.info(g.awayId).let { if (g.awayId == "fcs" && g.fcsName.isNotBlank()) g.fcsName else it.school }
        t.games += GateGame(g.week, g.awayId, opp, gate.attendance, gate.capacity, revenueK, toFund)
        val crowd = "%,d".format(gate.attendance)
        val fund = if (toFund > 0) " ${Recruiting.money(toFund)} of ticket money went to the facilities fund." else ""
        c.news.add(0, if (gate.sellout) "Sellout: $crowd fans packed the stadium vs $opp.$fund"
            else "Crowd of $crowd vs $opp (${(gate.fill * 100).roundToInt()}% full).$fund")
    }

    fun seasonRevenueK(c: Career) = state(c).games.sumOf { it.revenueK }
    fun seasonToFundK(c: Career) = state(c).games.sumOf { it.toFundK }
    fun averageAttendance(c: Career): Int = state(c).games.let { if (it.isEmpty()) 0 else it.sumOf { g -> g.attendance } / it.size }
}
