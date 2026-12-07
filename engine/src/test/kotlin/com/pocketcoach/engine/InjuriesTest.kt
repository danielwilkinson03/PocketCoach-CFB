package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.InjuryCall
import com.pocketcoach.engine.model.InjuryStatus
import com.pocketcoach.engine.model.InjuryType
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.model.injuryStatus
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.FacilityArea
import com.pocketcoach.engine.season.Facilities
import com.pocketcoach.engine.season.Injuries
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.WeekPlanner
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Injury types, in-game injuries, the concussion protocol, playing questionable players, and the opponent's report. */
class InjuriesTest {
    private val pack = DataPackLoader.load()

    private fun quickGame(seed: Long, injuries: Boolean = true): GameSim {
        val home = TeamFactory.aiTeam(pack.teams.first { it.id == "ohio-state" }, seed, pack.season, idBase = 600_000)
        val away = TeamFactory.aiTeam(pack.teams.first { it.id == "michigan" }, seed, pack.season, idBase = 700_000)
        val sim = GameSim(GameSetup(home, away, TeamSide.HOME, false, false, false, PlayMode.QUICK_SIM, seed, injuries = injuries))
        sim.simToEnd()
        return sim
    }

    private fun career(role: Role = Role.HC): Career =
        SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", role, Difficulty.NORMAL, 7).also {
            while (it.userGameThisWeek() == null) SeasonEngine.endWeek(it)
        }

    @Test
    fun gamesHaveARealisticNumberOfInjuries() {
        val games = 80
        var all = 0; var missTime = 0; var concussions = 0
        for (seed in 1L..games) {
            val sim = quickGame(seed)
            all += sim.injuries.size
            missTime += sim.injuries.count { it.weeks > 0 }
            concussions += sim.injuries.count { it.type == InjuryType.CONCUSSION }
            // Nobody hurt for the day is back on the field, and every case is settled by the final whistle.
            for (inj in sim.injuries) {
                if (inj.type == InjuryType.CONCUSSION) assertFalse(inj.returned, "a concussed player never returns the same day")
                if (inj.settled && !inj.returned) assertTrue(inj.playerId in sim.team(inj.side).sidelined)
            }
        }
        val perTeamGame = all / (games * 2.0)
        val missPerTeamGame = missTime / (games * 2.0)
        val concPerTeamGame = concussions / (games * 2.0)
        println("injuries per team-game $perTeamGame, missing time $missPerTeamGame, concussions $concPerTeamGame")
        assertTrue(perTeamGame in 0.8..2.0, "players leaving hurt per team per game: $perTeamGame")
        assertTrue(missPerTeamGame in 0.35..1.1, "injuries that cost games per team per game: $missPerTeamGame")
        assertTrue(concPerTeamGame in 0.04..0.25, "concussions per team per game: $concPerTeamGame")
    }

    @Test
    fun injuriesAreOffWhenTheSetupSaysSoAndReplayTheSame() {
        assertTrue(quickGame(3, injuries = false).injuries.isEmpty())
        val c = career()
        SeasonEngine.prepareForGame(c)
        val sim = SeasonEngine.startLiveGame(c, PlayMode.QUICK_SIM, true, true)
        sim.simToEnd()
        val again = GameSim.replay(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true), sim.actions)
        assertEquals(sim.injuries.map { it.playerId to it.weeks }, again.injuries.map { it.playerId to it.weeks })
        assertEquals(sim.homeScore to sim.awayScore, again.homeScore to again.awayScore)
    }

    @Test
    fun aHurtPlayerSitsUntilTheTrainersClearHim() {
        for (seed in 1L..40L) {
            val sim = quickGame(seed)
            val inj = sim.injuries.firstOrNull { !it.comesBack } ?: continue
            val team = sim.team(inj.side)
            val pos = team.players.first { it.id == inj.playerId }.position
            assertFalse(team.starters(pos, com.pocketcoach.engine.data.RosterGen.startersAt(pos)).any { it.id == inj.playerId }, "an injured player is not in the lineup")
            assertTrue(sim.plays.any { it.text.contains("Injury:") })
            return
        }
        error("no injury in 40 games")
    }

    @Test
    fun questionablePlayersCanPlayOrSitWithATradeoff() {
        val c = career()
        val qb = WeekPlanner.ordered(c, Position.QB).first()
        c.roster = c.roster.map { if (it.id == qb.id) it.copy(injuryWeeks = 1, injuryType = InjuryType.ANKLE_SPRAIN) else it }.toMutableList()
        val hurt = c.roster.first { it.id == qb.id }
        assertEquals(InjuryStatus.QUESTIONABLE, hurt.injuryStatus)
        // A questionable starter keeps his spot on the depth chart.
        WeekPlanner.bestLineup(c)
        assertEquals(qb.id, WeekPlanner.ordered(c, Position.QB).first().id)

        Injuries.setCall(c, qb.id, InjuryCall.PLAY)
        val playing = SeasonEngine.userGameTeam(c, emptySet())
        assertEquals(qb.id, playing.qb.id, "cleared to play, he starts")
        assertTrue(playing.qb.ratings.speed < hurt.ratings.speed, "but a step slow")

        Injuries.setCall(c, qb.id, InjuryCall.SIT)
        assertTrue(SeasonEngine.userGameTeam(c, emptySet()).qb.id != qb.id, "sat, the backup starts")

        // Doubtful: the risk of making it worse is higher than questionable.
        assertTrue(Injuries.aggravateChance(InjuryStatus.DOUBTFUL) > Injuries.aggravateChance(InjuryStatus.QUESTIONABLE))
        assertTrue(Injuries.playingShape(InjuryStatus.DOUBTFUL) < Injuries.playingShape(InjuryStatus.QUESTIONABLE))
    }

    @Test
    fun concussionsFollowTheProtocolAndCannotBeOverruled() {
        val c = career()
        val wr = WeekPlanner.ordered(c, Position.WR).first()
        c.roster = c.roster.map { if (it.id == wr.id) it.copy(injuryWeeks = 1, injuryType = InjuryType.CONCUSSION, concussions = 1) else it }.toMutableList()
        val p = c.roster.first { it.id == wr.id }
        assertEquals(InjuryStatus.OUT, p.injuryStatus)
        Injuries.setCall(c, wr.id, InjuryCall.PLAY)
        assertNull(c.prep.injuryCalls[wr.id], "nobody can clear a concussed player but the doctors")
        assertTrue(Injuries.trainerLine(c, p).contains("step 4 of 5"))
        // A second concussion in a season keeps a player out longer on average.
        val rng = Random(1)
        val first = (1..400).map { com.pocketcoach.engine.sim.InjuryDice.weeks(InjuryType.CONCUSSION, rng, 0) }.average()
        val second = (1..400).map { com.pocketcoach.engine.sim.InjuryDice.weeks(InjuryType.CONCUSSION, rng, 1) }.average()
        assertTrue(second > first)
    }

    @Test
    fun theTrainersEstimateIsCloseAndABetterTrainingRoomIsSharper() {
        val c = career()
        val p0 = c.roster.first()
        var hits = 0; var total = 0
        for (w in 1..8) {
            val p = p0.copy(injuryWeeks = w, injuryType = InjuryType.KNEE_MCL)
            val e = Injuries.estimate(c, p)
            assertTrue(e.first >= 1 && e.last >= e.first)
            total++; if (w in e) hits++
        }
        assertTrue(hits >= total / 2, "the estimate usually holds the true number ($hits of $total)")
        Facilities.level(c, FacilityArea.MEDICAL).level = 5
        val sharp = Injuries.estimate(c, p0.copy(injuryWeeks = 5, injuryType = InjuryType.KNEE_MCL))
        assertTrue(5 in sharp && sharp.last - sharp.first <= 1)
    }

    @Test
    fun theOpponentHasAnInjuryReportThatCarriesOver() {
        val info = pack.teams.first { it.id == "georgia" }
        val players = TeamFactory.aiTeam(info, 5, pack.season).players
        var listed = 0
        for (week in 1..12) {
            val now = Injuries.computerReport(5, info.id, pack.season, week, players)
            assertEquals(now, Injuries.computerReport(5, info.id, pack.season, week, players), "the same every time")
            listed += now.size
            // A long injury is still there next week, one week shorter.
            val next = Injuries.computerReport(5, info.id, pack.season, week + 1, players).associateBy { it.player.id }
            for (line in now.filter { it.player.injuryWeeks >= 2 }) assertEquals(line.player.injuryWeeks - 1, next[line.player.id]?.player?.injuryWeeks)
        }
        val avg = listed / 12.0
        println("opponent players on the report per week: $avg")
        assertTrue(avg in 1.0..8.0, "players on a team's report each week: $avg")
    }

    @Test
    fun aSeasonOfInjuriesUsesTypesAndCountsDown() {
        val c = career()
        var guard = 0
        var seenTyped = false
        while (guard++ < 8) {
            if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); continue }
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
            if (c.roster.any { it.injured && it.injuryType != null }) seenTyped = true
            assertTrue(c.roster.none { !it.injured && it.injuryType != null }, "a healed player has no injury listed")
        }
        assertTrue(seenTyped, "injuries have a type")
    }

    /** Saves from before injury types load: old injuries show as undisclosed and keep counting down. */
    @Test
    fun versionTwelveSaveLoadsWithUndisclosedInjuries() {
        val text = javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertTrue(c.prep.injuryCalls.isEmpty())
        val hurt = c.roster.firstOrNull { it.injured }
        if (hurt != null) {
            assertNull(hurt.injuryType)
            assertEquals(InjuryStatus.OUT, hurt.injuryStatus)
            assertTrue(Injuries.trainerLine(c, hurt).startsWith("Undisclosed"))
        }
        SaveCodec.decode(SaveCodec.encode(c))
    }
}
