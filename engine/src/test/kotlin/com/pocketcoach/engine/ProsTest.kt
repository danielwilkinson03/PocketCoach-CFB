package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Motive
import com.pocketcoach.engine.season.OffseasonStep
import com.pocketcoach.engine.season.Pros
import com.pocketcoach.engine.season.Recruiting
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ProsTest {
    private val pack = DataPackLoader.load()

    private fun simSeason(c: Career) {
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 40) {
            if (c.userGameThisWeek() == null) {
                if (c.phase == SeasonPhase.POSTSEASON && c.champion != null) { SeasonEngine.reviewSeason(c); break }
                SeasonEngine.endWeek(c); continue
            }
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
        if (c.phase != SeasonPhase.REVIEW) SeasonEngine.reviewSeason(c)
    }

    private val verbose = System.getenv("PROS_VERBOSE") != null

    @Test
    fun draftNightIsRealistic() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "ohio-state", Role.HC, Difficulty.NO_FIRING, 77)
        assertTrue(Pros.alumni(c).isNotEmpty(), "the school starts with NFL history")
        assertTrue(Pros.alumni(c).any { it.active }, "and active pros")
        simSeason(c)
        SeasonEngine.beginOffseason(c, null)
        val st = Pros.state(c)
        assertNotNull(st.lastSeason, "the NFL season was played")
        assertTrue(st.board.size > 300)
        // Your juniors decide; ask one to stay.
        Pros.undecided(c).firstOrNull()?.let { d -> val msg = Pros.askToStay(c, d); assertTrue(msg.contains(d.name)); assertTrue(d.declared != null) }
        while (c.offseasonStep != OffseasonStep.DRAFT) SeasonEngine.advanceOffseason(c)
        val draft = st.drafts.last()
        assertEquals(c.season + 1, draft.year)
        val full = draft.picks
        assertEquals(Pros.TOTAL_PICKS, full.size, "257 picks")
        assertEquals(32, full.count { it.round == 1 })
        val bySchool = full.groupingBy { it.school }.eachCount().entries.sortedByDescending { it.value }
        val byPos = full.groupingBy { it.position }.eachCount()
        if (verbose) {
            println("Top schools: " + bySchool.take(15).joinToString { "${c.info(it.key).abbr} ${it.value}" })
            println("Positions: $byPos")
            println("Round 1: " + full.filter { it.round == 1 }.joinToString { "${it.pick}. ${it.team} ${it.position.label} ${it.name} (${c.info(it.school).abbr})" })
            println("OSU picks: " + full.filter { it.school == "ohio-state" }.joinToString { "R${it.round} ${it.position.label} ${it.name}" })
            println("Pipeline OSU ${Pros.pipelineGrade(c, "ohio-state")}, top G6 ${Pros.pipelineGrade(c, "boise-state")}")
        }
        assertTrue(bySchool.first().value in 6..20, "top school sends a realistic number (${bySchool.first().value})")
        assertTrue(byPos[Position.QB]!! in 5..25)
        assertTrue((byPos[Position.K] ?: 0) + (byPos[Position.P] ?: 0) <= 8)
        assertTrue(full.any { it.round == 1 && it.position == Position.QB }, "a quarterback goes in round 1")
        // The draft turned your drafted players into pros.
        val mine = full.filter { it.coached }
        assertTrue(mine.all { it.proId > 0 })
        SeasonEngine.advanceOffseason(c) // summer conditioning
        SeasonEngine.advanceOffseason(c)
        assertEquals(SeasonPhase.REGULAR, c.phase)
        assertTrue(st.board.isEmpty())
        // Drafted juniors are gone; nobody on the roster is in the pros list.
        val proNames = Pros.alumni(c).filter { it.coached }.map { it.name }.toSet()
        assertTrue(c.roster.none { it.name in proNames && it.year == ClassYear.SR })
        // Recruiting cares about it.
        assertTrue(Pros.pipelineGrade(c, "ohio-state") > Pros.pipelineGrade(c, "kent-state"))
        val back = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(Pros.state(c).players.size, back.pros.players.size)
        assertTrue(Motive.PRO_PIPELINE in Motive.entries)
    }

    @Test
    fun proCareersPlayOutAndAlumniComeHome() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "georgia", Role.HC, Difficulty.NO_FIRING, 5)
        repeat(6) {
            simSeason(c)
            SeasonEngine.runOffseason(c, null)
        }
        val alumni = Pros.alumni(c)
        val coached = alumni.filter { it.coached }
        assertTrue(coached.size >= 15, "six drafts of former players (${coached.size})")
        assertTrue(coached.any { it.seasons.isNotEmpty() }, "season lines are kept")
        assertTrue(alumni.any { !it.active }, "some have retired")
        assertTrue(alumni.any { it.proBowls > 0 }, "some made Pro Bowls")
        val qbs = coached.flatMap { p -> p.seasons.filter { p.position == Position.QB && it.starts >= 16 } }
        // Real full-time starters range from about 2,200 yards (a run-first or struggling QB, like Justin Fields in 2022)
        // to the 5,000s; the low end is a weak pro with a bad year, so it reaches below 2,500 now and then.
        qbs.forEach { s -> assertTrue(s.stats[0] in 2100..5800, "a starting QB throws for a realistic total (${s.stats[0]})") }
        if (verbose) {
            alumni.sortedByDescending { it.proBowls * 10 + it.games }.take(12).forEach { p ->
                println("${p.name} ${p.position} ${p.draftText} ${p.team} age ${p.age} r${p.rating} ${if (p.active) "active" else "retired ${p.retiredYear}"} g${p.games} ${Pros.honorSummary(p)} totals ${p.totals} returned='${p.returned}'")
            }
            println("Champions: " + c.pros.champions.joinToString { "${it.year} ${it.champion}" })
            println("Coach pool alumni: " + c.coachPool.filter { it.proId > 0 }.joinToString { "${it.name} ${it.alumNote}" })
            println("Boosters: " + Recruiting.state(c).boosters.joinToString { "${it.name}: ${it.business} ${it.yearlyK}" })
        }
        // Retired legends are offered as coaches or donors at some point.
        val returning = c.coachPool.count { it.proId > 0 } + Recruiting.state(c).boosters.count { it.proId > 0 }
        assertTrue(returning > 0 || alumni.none { !it.active && it.school == c.userTeamId && it.age <= 64 }, "alumni come home")
    }

    /** A save from before the NFL update (version 2) loads, plays on, and gets a full draft night. */
    @Test
    fun versionTwoSaveGetsTheNfl() {
        val text = javaClass.classLoader!!.getResource("saves/v2-before-pros.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertEquals("texas", c.userTeamId)
        assertTrue(c.pros.players.isEmpty())
        simSeason(c)
        SeasonEngine.beginOffseason(c, null)
        assertTrue(Pros.alumni(c).isNotEmpty(), "school history filled in at the first offseason")
        while (c.offseasonStep != OffseasonStep.DRAFT) SeasonEngine.advanceOffseason(c)
        assertEquals(Pros.TOTAL_PICKS, c.pros.drafts.last().picks.size)
        SeasonEngine.advanceOffseason(c) // summer conditioning
        SeasonEngine.advanceOffseason(c)
        assertEquals(SeasonPhase.REGULAR, c.phase)
    }
}
