package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.season.Award
import com.pocketcoach.engine.season.Postseason
import com.pocketcoach.engine.season.TieBreakers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Final QA data pass: the data pack's real-world facts hold up (signed future games, stadium places and sizes), and
 * real names the game shows (awards, conference short names, the power conferences, the game played after title
 * weekend) come from the data folder, not from code.
 */
class QaFinalDataRegressionTest {
    private val pack = DataPackLoader.load()

    /** UConn had 22 games listed for 2027: its table's cells sat behind HTML comments and all landed in one column. */
    @Test
    fun noSchoolHasMoreSignedFutureGamesThanASeasonHolds() {
        val independents = pack.teams.filter { it.conference == "Independent" }.map { it.id }.toSet()
        val count = mutableMapOf<Pair<String, Int>, Int>()
        for (g in DataPackLoader.future().games) for (t in listOf(g.home, g.away)) if (t != "fcs") {
            count.merge(t to g.season, 1, Int::plus)
        }
        val over = count.filter { (k, n) -> n > (if (k.first in independents) 12 else 5) }
        assertTrue(over.isEmpty(), "too many signed non-conference games: $over")
        val uconn2027 = count["uconn" to 2027] ?: 0
        assertTrue(uconn2027 in 6..12, "UConn 2027 has $uconn2027 signed games")
    }

    /** "Sep. 2nd" on its own line read as a game against "nd", Notre Dame's short name. */
    @Test
    fun futureGamesHaveRealOpponentsAndOneGameADay() {
        val games = DataPackLoader.future().games
        assertTrue(games.none { it.fcsName.length < 3 && (it.home == "fcs" || it.away == "fcs") }, "FCS names like 'th'")
        val notreDame2028 = games.count { it.season == 2028 && "notre-dame" in listOf(it.home, it.away) }
        assertTrue(notreDame2028 <= 12, "Notre Dame 2028 has $notreDame2028 games")
        val byDay = games.filter { it.date.length == 10 }
            .flatMap { g -> listOf(g.home, g.away).filter { it != "fcs" }.map { it to g.date } }
            .groupingBy { it }.eachCount().filter { it.value > 1 }
        assertTrue(byDay.isEmpty(), "two games on one day: $byDay")
    }

    @Test
    fun awardNamesComeFromTheDataPack() {
        assertEquals("Heisman Trophy", Award.HEISMAN.label)
        assertEquals("Heisman", Award.HEISMAN.short)
        assertEquals("Biletnikoff Award", Award.BILETNIKOFF.label)
        assertEquals("Paul \"Bear\" Bryant Award", Award.BRYANT.label)
        assertTrue(Award.entries.all { it.label.isNotBlank() && it.blurb.isNotBlank() })
        assertEquals(Award.entries.size, Award.entries.map { it.label }.toSet().size, "award names are unique")
    }

    @Test
    fun conferenceNamesComeFromTheDataPack() {
        assertEquals(setOf("SEC", "Big Ten", "Big 12", "ACC"), Postseason.POWER4)
        assertEquals("MWC", TieBreakers.shortName("Mountain West"))
        assertEquals("AAC", TieBreakers.shortName("American"))
        assertEquals("Sun Belt", TieBreakers.shortName("Sun Belt"))
    }

    /** Army-Navy is marked in the data as the game after title weekend, instead of the code matching its label. */
    @Test
    fun armyNavyIsMarkedAsTheGameAfterTitleWeekend() {
        val late = DataPackLoader.schedule()!!.games.filter { it.afterTitleGames }
        assertEquals(1, late.size)
        assertEquals(setOf("army", "navy"), setOf(late[0].home, late[0].away))
    }

    /** Capacity used to be the biggest crowd of one season (UTEP's Sun Bowl showed 24,580); now it's the real seats. */
    @Test
    fun stadiumsHaveRealCapacitiesAndPlaces() {
        val v = DataPackLoader.venues().associateBy { it.name }
        assertEquals(45_971, v.getValue("Sun Bowl").capacity)
        assertTrue(v.values.all { it.capacity >= 5_000 }, "no stadium without a capacity: ${v.values.filter { it.capacity < 5_000 }.map { it.name }}")
        val dublin = v.getValue("Aviva Stadium")
        assertTrue(dublin.lat > 53 && dublin.timezone == "Europe/Dublin", "Aviva Stadium is in Dublin, Ireland")
        assertEquals("Europe/London", v.getValue("Wembley Stadium").timezone)
        assertEquals("America/Puerto_Rico", v.getValue("Hiram Bithorn Stadium").timezone)
        assertTrue(v.values.all { it.lat != 0.0 && it.timezone.isNotBlank() }, "every stadium has a place")
        for (team in pack.teams) assertTrue(v.getValue(team.stadium).capacity >= 10_000, "${team.id} home stadium size")
    }

    @Test
    fun houstonsStadiumHasItsCurrentName() {
        assertTrue(DataPackLoader.venues().none { it.name == "Reliant Stadium" })
        assertTrue(DataPackLoader.bowls()!!.bowls.any { it.venue == "NRG Stadium" })
        assertTrue(DataPackLoader.venues().any { it.name == "NRG Stadium" })
    }
}
