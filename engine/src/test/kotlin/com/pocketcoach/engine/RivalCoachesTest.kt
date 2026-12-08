package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.CoachPersonality
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Honors
import com.pocketcoach.engine.season.JobOffer
import com.pocketcoach.engine.season.CoachingTree
import com.pocketcoach.engine.season.RivalCoaches
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.Staff
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RivalCoachesTest {
    private val pack = DataPackLoader.load()

    private fun career(team: String, role: Role, seed: Long = 11) =
        SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NORMAL, seed)

    private fun playSeason(c: Career) {
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 60) {
            if (c.userGameThisWeek() == null) {
                if (c.phase == SeasonPhase.POSTSEASON && c.champion != null) break
                SeasonEngine.endWeek(c); continue
            }
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
        SeasonEngine.reviewSeason(c)
    }

    /** Sim ahead to the first week with a game against an FBS school. */
    private fun toFbsGame(c: Career) {
        var guard = 0
        while (guard++ < 20) {
            val g = c.userGameThisWeek()
            if (g != null && g.opponentOf(c.userTeamId) != "fcs") return
            if (g != null) {
                SeasonEngine.prepareForGame(c)
                val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true)); sim.simToEnd(); SeasonEngine.finishUserGame(c, sim)
            } else SeasonEngine.endWeek(c)
        }
    }

    private fun assertOneCoachPerSchool(c: Career) {
        for (t in c.teams) {
            val here = c.coaches.coaches.filter { it.active && it.teamId == t.id }
            if (t.id == c.userTeamId && c.role == Role.HC) assertTrue(here.isEmpty(), "no computer coach at your own school")
            else assertEquals(1, here.size, "${t.id} should have exactly one head coach, has ${here.map { it.name }}")
        }
    }

    @Test
    fun everySchoolHasANamedCoachWithAPersonality() {
        val c = career("ohio-state", Role.HC)
        RivalCoaches.ensure(c)
        assertOneCoachPerSchool(c)
        val mich = RivalCoaches.coachAt(c, "michigan")!!
        // The same coach the computer program has, and the one awards name.
        assertEquals(c.league.programs["michigan"]!!.coachName, mich.name)
        assertEquals(mich.name, Honors.coachName(c, "michigan", Role.HC).first)
        assertTrue(mich.age in 38..66 && mich.stops.isNotEmpty())
        assertTrue(c.coaches.coaches.map { it.personality }.toSet().size >= 5, "a mix of personalities")
        assertTrue(RivalCoaches.styleLine(mich).isNotBlank())
    }

    @Test
    fun asACoordinatorYourBossIsTheSchoolsCoach() {
        val c = career("ohio-state", Role.OC)
        RivalCoaches.ensure(c)
        val boss = RivalCoaches.coachAt(c, "ohio-state")!!
        assertEquals(boss.name, Staff.coach(c, Role.HC)!!.name)
        assertOneCoachPerSchool(c)
    }

    @Test
    fun personalitiesChangeHowCoachesCallGames() {
        val c = career("ohio-state", Role.HC)
        RivalCoaches.ensure(c)
        val prof = c.coaches.coaches.filter { it.personality == CoachPersonality.PROFESSOR }
        val old = c.coaches.coaches.filter { it.personality == CoachPersonality.OLD_SCHOOL }
        assertTrue(prof.isNotEmpty() && old.isNotEmpty())
        assertTrue(prof.map { it.boldness }.average() > old.map { it.boldness }.average() + 0.15, "professors go for it more than old-school coaches")
        val showman = c.coaches.coaches.first { it.personality == CoachPersonality.SHOWMAN && it.teamId.isNotEmpty() }
        assertTrue(RivalCoaches.style(c, showman.teamId).trickiness > 1.5)
    }

    @Test
    fun aFeudGivesTheNextMeetingAnEdge() {
        val c = career("ohio-state", Role.HC)
        toFbsGame(c)
        SeasonEngine.prepareForGame(c)
        val game = c.userGameThisWeek()!!
        val oppId = game.opponentOf(c.userTeamId)
        val h = RivalCoaches.coachAt(c, oppId) ?: return
        val calm = SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true)
        val oppCalm = if (calm.home.info.id == oppId) calm.home else calm.away
        h.heat = 90
        h.wonLastMeeting = true
        h.lastMeeting = (c.season - 1) * 100 + 5
        val hot = SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true)
        val oppHot = if (hot.home.info.id == oppId) hot.home else hot.away
        val usHot = if (hot.home.info.id == oppId) hot.away else hot.home
        assertEquals(1, oppHot.chemistry, "he has this one circled")
        assertEquals(1, usHot.chemistry, "revenge game for your players")
        assertTrue(oppHot.style.boldness!! > oppCalm.style.boldness!!, "a bitter feud makes him bolder")
        assertNotNull(RivalCoaches.edge(c, oppId))
    }

    @Test
    fun gamesBuildAHeadToHeadRecordAndAHandshake() {
        val c = career("georgia", Role.HC)
        toFbsGame(c)
        val before = RivalCoaches.coachAt(c, c.userGameThisWeek()!!.opponentOf(c.userTeamId))!!.let { it.vsWins + it.vsLosses }
        val game = c.userGameThisWeek()!!
        val oppId = game.opponentOf(c.userTeamId)
        val h = RivalCoaches.coachAt(c, oppId)
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
        sim.simToEnd()
        SeasonEngine.finishUserGame(c, sim)
        if (h != null) {
            assertEquals(before + 1, h.vsWins + h.vsLosses)
            assertTrue(c.coaches.handshake.contains(h.name))
        }
    }

    @Test
    fun coachesFollowTheCarouselAndKeepTheirHistory() {
        val c = career("toledo", Role.HC, seed = 21)
        RivalCoaches.ensure(c)
        var moves = 0
        repeat(3) {
            playSeason(c)
            SeasonEngine.runOffseason(c, null)
            assertOneCoachPerSchool(c)
            // Every school's coach is the computer program's coach, or a head coach from your coaching tree there.
            for (t in c.teams) if (t.id != c.userTeamId) {
                val expected = CoachingTree.coachAt(c, t.id, Role.HC)?.name ?: c.league.programs[t.id]!!.coachName
                assertEquals(expected, RivalCoaches.coachAt(c, t.id)!!.name, t.id)
            }
            moves += c.coaches.carousel.size
        }
        assertTrue(moves > 10, "carousel moves $moves")
        assertTrue(c.coaches.coaches.any { !it.active && it.stops.lastOrNull()?.exit?.isNotEmpty() == true }, "coaches leave jobs")
        val again = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(c.coaches.coaches.size, again.coaches.coaches.size)
    }

    @Test
    fun takingAJobPushesOutTheCoachAndHeRemembers() {
        val c = career("toledo", Role.HC, seed = 3)
        RivalCoaches.ensure(c)
        playSeason(c)
        val target = c.teams.filter { it.id != c.userTeamId }.maxBy { it.prestige }
        SeasonEngine.runOffseason(c, JobOffer(target.id, Role.HC, "test"))
        assertEquals(target.id, c.userTeamId)
        assertNull(RivalCoaches.coachAt(c, target.id))
        val pushed = c.coaches.coaches.first { it.stops.any { s -> s.teamId == target.id && s.exit == "Replaced by you" } }
        assertTrue(pushed.heat >= 20, "heat ${pushed.heat}")
        assertTrue(pushed.notes.any { it.contains("took his job") })
        assertOneCoachPerSchool(c)
    }

    @Test
    fun olderSaveGetsCoachesOnFirstUse() {
        val text = javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertTrue(Career.CURRENT_SAVE_VERSION >= 32)
        assertTrue(c.coaches.coaches.isEmpty())
        assertOneCoachPerSchool(c.also { RivalCoaches.ensure(it) })
        val again = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(c.coaches.coaches.size, again.coaches.coaches.size)
    }
}
