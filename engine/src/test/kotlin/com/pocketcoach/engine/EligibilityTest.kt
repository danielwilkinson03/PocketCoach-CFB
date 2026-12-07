package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Eligibility
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.FifthYears
import com.pocketcoach.engine.season.OffseasonStep
import com.pocketcoach.engine.season.Pros
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.TeamFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The NCAA's 2026 five-in-five eligibility rule, for your team and every computer team. */
class EligibilityTest {
    private val pack = DataPackLoader.load()

    @Test
    fun classesRunFiveSeasons() {
        val p = TeamFactory.aiTeam(pack.teams.first { it.id == "iowa" }, 1L, pack.season).players.first { it.year == ClassYear.FR }
        var q = p
        val seen = mutableListOf<Int>()
        while (true) {
            seen += Eligibility.seasonsLeftAfter(q)
            if (Eligibility.finalSeason(q)) break
            q = Eligibility.nextClass(q)
        }
        assertEquals(listOf(4, 3, 2, 1, 0), seen)
        assertEquals("5th", q.classLabel)
        assertTrue(Eligibility.draftChoice(Eligibility.nextClass(Eligibility.nextClass(p))), "a junior can choose the draft")
    }

    @Test
    fun computerRostersHaveFifthYearSeniorsWhoThenLeave() {
        for (id in listOf("alabama", "kent-state")) {
            val info = pack.teams.first { it.id == id }
            for (yr in 0..6) {
                val now = TeamFactory.aiRoster(info, 3L, pack.season + yr)
                val next = TeamFactory.aiTeam(info, 3L, pack.season + yr + 1).players.associateBy { it.name + "|" + it.position }
                val fifth = now.players.filter { it.fifthYear }
                assertTrue(fifth.size in 4..30, "$id ${pack.season + yr}: some fifth-year seniors (${fifth.size})")
                assertTrue(fifth.none { (it.name + "|" + it.position) in next }, "$id: fifth-years never play a sixth season")
                val fourth = now.players.filter { Eligibility.fourthYearSenior(it) }
                val back = fourth.count { (it.name + "|" + it.position) in next }
                assertTrue(back in 1 until fourth.size, "$id ${pack.season + yr}: some fourth-year seniors return, not all ($back of ${fourth.size})")
                // Every fourth-year senior who leaves is on the draft board's leaving list.
                for (p in fourth.filter { (it.name + "|" + it.position) !in next }) assertTrue(p.id in now.earlyEntrants, "$id ${p.name} leaves with a year left")
            }
        }
    }

    @Test
    fun yourSeniorsUseTheirFifthSeasonOrMoveOn() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "iowa", Role.HC, Difficulty.NO_FIRING, 11)
        assertTrue(c.roster.any { it.fifthYear } && c.roster.any { Eligibility.fourthYearSenior(it) }, "both kinds of senior on a real roster")
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 60) {
            if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); continue }
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
        SeasonEngine.reviewSeason(c)
        val before = c.roster.toList()
        SeasonEngine.beginOffseason(c, null)
        guard = 0
        while (c.offseasonStep != OffseasonStep.NONE && guard++ < 20) SeasonEngine.advanceOffseason(c)
        val after = c.roster.associateBy { it.firstName + it.lastName + it.position }
        val gone = FifthYears.movingOn(c)
        for (p in before) {
            val now = after[p.firstName + p.lastName + p.position]
            if (p.fifthYear) assertTrue(now == null, "${p.name} used his fifth season and is gone")
            if (Eligibility.fourthYearSenior(p) && now != null) assertTrue(now.fifthYear && now.year == ClassYear.SR, "${p.name} is back as a fifth-year")
        }
        val fourth = before.filter { Eligibility.fourthYearSenior(it) }
        val returned = fourth.count { after.containsKey(it.firstName + it.lastName + it.position) }
        assertTrue(returned in 1 until fourth.size, "some fourth-year seniors come back ($returned of ${fourth.size})")
        assertTrue(c.roster.size in 75..105, "roster ${c.roster.size}")
        assertFalse(gone.isEmpty() && returned == fourth.size, "somebody moved on")
        assertTrue(Pros.state(c).board.isNotEmpty())
    }

    @Test
    fun anOldSaveLoadsWithEveryoneAsFourthYearSeniorsOrYounger() {
        val text = javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertTrue(c.roster.none { it.fifthYear }, "no fifth-years in a save from before the rule")
        assertTrue(c.roster.all { FifthYears.eligibilityText(c, it).isNotBlank() })
    }
}
