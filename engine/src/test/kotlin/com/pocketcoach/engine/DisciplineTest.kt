package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.CaseKind
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Discipline
import com.pocketcoach.engine.season.DisciplineCase
import com.pocketcoach.engine.season.DisciplineChoice
import com.pocketcoach.engine.season.OffseasonStep
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.WeekTodo
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DisciplineTest {
    private val pack = DataPackLoader.load()

    private fun career(team: String = "tulane", seed: Long = 7, role: Role = Role.HC) =
        SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NORMAL, seed)

    private fun playWeek(c: Career) {
        if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); return }
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
        sim.simToEnd()
        SeasonEngine.finishUserGame(c, sim)
    }

    private fun nextSeason(c: Career) {
        SeasonEngine.reviewSeason(c)
        SeasonEngine.beginOffseason(c, null)
        var guard = 0
        while (c.offseasonStep != OffseasonStep.NONE && guard++ < 20) SeasonEngine.advanceOffseason(c)
    }

    @Test
    fun everyPlayerGetsARealisticGpa() {
        val c = career()
        assertTrue(c.roster.all { it.gpa in 150..400 })
        val avg = c.roster.map { it.gpa }.average()
        assertTrue(avg in 270.0..320.0, "average GPA $avg")
        // Returning players start out meeting their class's NCAA minimum.
        assertTrue(c.roster.filter { it.year != ClassYear.FR }.all { it.gpa >= Discipline.minimumGpa(it.year) })
        assertTrue(c.roster.none { it.suspended || it.academicHold })
    }

    @Test
    fun suspendedPlayersDontDressAndSuspensionsCountGamesNotByes() {
        val c = career()
        val qb = WeekTodo.starterIds(c).let { ids -> c.roster.first { it.id in ids && it.position == Position.QB } }
        c.discipline.case = DisciplineCase(CaseKind.TEAM_RULE, qb.id, "test", "test", listOf(DisciplineChoice("Suspend him one game", "", games = 1)))
        Discipline.answer(c, 0)
        assertNull(c.discipline.case)
        assertEquals(1, c.roster.first { it.id == qb.id }.suspendedGames)
        assertTrue(WeekTodo.unavailableStarters(c).isEmpty(), "the depth chart moved him down")
        // Play until the next game is done; a bye in between doesn't count.
        while (c.userGameThisWeek() == null) {
            SeasonEngine.endWeek(c)
            assertEquals(1, c.roster.first { it.id == qb.id }.suspendedGames, "a bye doesn't count")
        }
        val gt = SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true).let { if (it.home.info.id == c.userTeamId) it.home else it.away }
        assertFalse(gt.players.any { it.id == qb.id }, "suspended QB is not in uniform")
        // Keep any new case out of the way so it can't change this player's suspension.
        c.discipline.case = null
        playWeek(c)
        assertEquals(0, c.roster.first { it.id == qb.id }.suspendedGames)
    }

    @Test
    fun dismissingAPlayerTakesHimOffTheRosterAndDepthChart() {
        val c = career()
        val p = c.roster.first { it.position == Position.WR }
        c.discipline.case = DisciplineCase(CaseKind.TEAM_RULE, p.id, "t", "b", listOf(DisciplineChoice("Dismiss", "", dismiss = true)))
        Discipline.answer(c, 0)
        assertTrue(c.roster.none { it.id == p.id })
        assertTrue(c.depth.values.none { p.id in it })
    }

    @Test
    fun coordinatorsSeeTheHeadCoachDecide() {
        val c = career(role = Role.OC)
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 40) {
            playWeek(c)
            assertNull(c.discipline.case, "the head coach answers cases right away")
        }
    }

    /** Several seasons at several schools: frequencies stay realistic. */
    @Test
    fun frequenciesAreRealistic() {
        var seasons = 0
        var teamRule = 0; var arrests = 0; var ineligible = 0; var bowlOut = 0; var fights = 0; var gamesMissed = 0
        for ((team, seed) in listOf("tulane" to 3L, "georgia" to 11L, "iowa-state" to 19L)) {
            val c = career(team, seed)
            repeat(3) { yr ->
                var guard = 0
                while (c.phase != SeasonPhase.REVIEW && guard++ < 40) {
                    c.discipline.case?.let { case ->
                        if (case.kind == CaseKind.TEAM_RULE) teamRule++
                        if (case.kind == CaseKind.ARREST) arrests++
                    }
                    val before = c.roster.count { it.suspended || it.academicHold }
                    gamesMissed += if (c.userGameThisWeek() != null) before else 0
                    playWeek(c)
                }
                val log = c.discipline.log.filter { it.season == c.season }
                fights += log.count { it.text.contains("fighting") }
                bowlOut += c.roster.count { it.academicHold }
                seasons++
                if (yr < 2) {
                    nextSeason(c)
                    ineligible += c.roster.count { it.academicHold }
                }
            }
        }
        println("discipline over $seasons seasons: team-rule $teamRule, arrests $arrests, fights $fights, fall-ineligible $bowlOut, season-ineligible $ineligible, player-games missed $gamesMissed")
        // Nine seasons is a small sample: main measured about 3.3 a season here, and small changes elsewhere (how the
        // summer program shifts rosters) move it by a case or two either way.
        assertTrue(teamRule.toDouble() / seasons in 0.8..4.0, "team-rule cases per season ${teamRule.toDouble() / seasons}")
        assertTrue(arrests <= seasons, "arrests $arrests in $seasons seasons")
        assertTrue(ineligible.toDouble() / 6 <= 4.0, "season-ineligible per year ${ineligible / 6.0}")
        assertTrue(bowlOut.toDouble() / seasons <= 4.0, "fall-ineligible per season ${bowlOut.toDouble() / seasons}")
        assertTrue(gamesMissed.toDouble() / seasons in 1.0..25.0, "player-games missed per season ${gamesMissed.toDouble() / seasons}")
    }

    @Test
    fun versionTwelveSaveLoadsWithGpasAndNoSuspensions() {
        val text = javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText()
        assertTrue(text.contains("\"saveVersion\":12"))
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertTrue(c.roster.none { it.suspended || it.academicHold })
        assertNull(c.discipline.case)
        Discipline.ensure(c)
        assertTrue(c.roster.all { it.gpa > 0 })
        // Round trip keeps the new fields.
        val again = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(c.roster.map { it.gpa }, again.roster.map { it.gpa })
    }
}
