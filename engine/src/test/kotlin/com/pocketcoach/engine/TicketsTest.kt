package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Facilities
import com.pocketcoach.engine.season.GameDay
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.TicketPrice
import com.pocketcoach.engine.season.Tickets
import com.pocketcoach.engine.sim.CrowdSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TicketsTest {
    private val pack = DataPackLoader.load()

    private fun career(team: String, role: Role = Role.HC) = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NO_FIRING, 7)

    private fun playSeason(c: Career) {
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 40) {
            if (c.userGameThisWeek() == null) {
                if (c.phase == SeasonPhase.POSTSEASON && c.champion != null) break
                SeasonEngine.endWeek(c); continue
            }
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
    }

    @Test
    fun bigProgramsFillBigStadiums() {
        val osu = career("ohio-state")
        val kent = career("kent-state")
        assertTrue(Tickets.capacityFor(osu, "ohio-state") > 95_000, "Ohio Stadium ${Tickets.capacityFor(osu, "ohio-state")}")
        assertTrue(Tickets.state(osu).seasonTickets > 3 * Tickets.state(kent).seasonTickets)
        playSeason(osu)
        playSeason(kent)
        val o = Tickets.state(osu).games
        val k = Tickets.state(kent).games
        assertTrue(o.size >= 5 && k.size >= 4, "home games ${o.size} ${k.size}")
        println("OSU " + o.map { "${it.opponentName} ${it.attendance}/${it.capacity} ${it.revenueK}K" })
        println("Kent " + k.map { "${it.opponentName} ${it.attendance}/${it.capacity} ${it.revenueK}K" })
        assertTrue(o.count { it.sellout } >= o.size / 2, "Ohio State sells out most games")
        assertTrue(o.all { it.fill > 0.85 })
        assertTrue(k.map { it.fill }.average() < o.map { it.fill }.average())
        // Ohio State's real yearly ticket money is about $60M; Kent State's is a few million.
        val osuRev = o.sumOf { it.revenueK }
        assertTrue(osuRev in 35_000..90_000, "OSU gate $osuRev K")
        assertTrue(k.sumOf { it.revenueK } < osuRev / 5)
        // Every game put money in the facilities fund.
        assertTrue(o.all { it.toFundK > 0 })
    }

    @Test
    fun priceTradesMoneyForFans() {
        val c = career("kent-state")
        val game = c.schedule.first { it.homeId == c.userTeamId && !it.neutral }
        val wx = GameDay.conditions(c, game)
        Tickets.setPrice(c, TicketPrice.LOW)
        val low = Tickets.forecast(c, game, wx)
        val lowSeason = Tickets.state(c).seasonTickets
        Tickets.setPrice(c, TicketPrice.HIGH)
        val high = Tickets.forecast(c, game, wx)
        assertTrue(low.attendance >= high.attendance, "${low.attendance} vs ${high.attendance}")
        assertTrue(lowSeason > Tickets.state(c).seasonTickets)
        assertTrue(Tickets.ticketPrice(c, c.userTeamId, TicketPrice.HIGH) > Tickets.ticketPrice(c, c.userTeamId, TicketPrice.LOW))
        // Coordinators can't touch prices.
        val oc = career("kent-state", Role.OC)
        assertNotNull(Tickets.setPrice(oc, TicketPrice.LOW))
        assertEquals(TicketPrice.NORMAL, Tickets.state(oc).price)
    }

    @Test
    fun emptySeatsQuietTheCrowd() {
        val setup = CrowdSetup(base = 50, capacity = 50_000, reasons = listOf("Night game"))
        val full = Tickets.applyToCrowd(setup, com.pocketcoach.engine.season.GateForecast(50_000, 50_000, emptyList()))
        val half = Tickets.applyToCrowd(setup, com.pocketcoach.engine.season.GateForecast(25_000, 50_000, emptyList()))
        assertTrue(full.base > setup.base)
        assertTrue(half.base < setup.base - 10)
        assertTrue(full.reasons.first().startsWith("Sellout"))
        assertTrue(half.reasons.any { it.startsWith("Empty seats") })
    }

    @Test
    fun ticketMoneyGrowsTheFacilitiesFund() {
        val c = career("ohio-state")
        val before = Facilities.state(c).fundK
        playSeason(c)
        assertTrue(Tickets.seasonToFundK(c) > 0 && Facilities.state(c).fundK != before)
        // Next season the totals roll over.
        SeasonEngine.reviewSeason(c)
        SeasonEngine.runOffseason(c, null)
        val t = Tickets.state(c)
        assertEquals(c.season, t.season)
        assertTrue(t.games.isEmpty())
        assertTrue(t.lastSeasonRevenueK > 0 && t.lastSeasonAverage > 50_000)
    }

    @Test
    fun versionTwelveSaveGetsATicketOffice() {
        val text = javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        val t = Tickets.state(c)
        assertEquals(c.season, t.season)
        assertTrue(t.seasonTickets > 0)
        val round = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(t.seasonTickets, round.tickets.seasonTickets)
    }
}
