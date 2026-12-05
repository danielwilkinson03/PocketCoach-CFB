package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.RosterGen
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.DataPack
import com.pocketcoach.engine.model.DevTrait
import com.pocketcoach.engine.model.Morale
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Ratings
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.model.TeamInfo
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.GameTeam
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random


/** Season rules: creating a career, schedules, simulating weeks, rankings, postseason and the offseason. */
object SeasonEngine {

    // ---------- new career ----------

    fun newCareer(pack: DataPack, mode: CareerMode, teamId: String, role: Role, difficulty: Difficulty, seed: Long): Career {
        val teams = pack.teams.map { TeamSeason(it.id, it.prestige, rating = it.overall) }.toMutableList()
        val info = pack.teams.first { it.id == teamId }
        val roster = userRoster(info, info.overall, pack.season, pack.season, seed xor 0x5EED, 1).toMutableList()
        val c = Career(
            worldSeed = seed,
            mode = mode,
            season = pack.season,
            userTeamId = teamId,
            role = role,
            difficulty = difficulty,
            teamInfo = pack.teams,
            conferences = pack.conferences.filter { it.championshipGame }.map { it.name },
            teams = teams,
            schedule = mutableListOf(),
            roster = roster,
            depth = TeamFactory.bestDepth(roster).mapValues { it.value.toMutableList() }.toMutableMap(),
            nextPlayerId = roster.maxOf { it.id } + 1,
            reputation = if (mode == CareerMode.CAREER) 25 else info.prestige / 2 + 20,
        )
        c.settings.playoffSize = 0
        startSeason(c)
        return c
    }

    /** The user's roster at a school: its real roster when the data pack has one, else generated. */
    fun userRoster(info: TeamInfo, rating: Int, season: Int, packSeason: Int, seed: Long, idBase: Int): List<Player> {
        val real = com.pocketcoach.engine.data.DataPackLoader.rosters()[info.id]
        return if (!real.isNullOrEmpty() && season >= packSeason) {
            RosterGen.fromReal(real, rating + (info.offOverall - info.overall), rating + (info.defOverall - info.overall), info.state, seed, idBase, season - packSeason)
        } else RosterGen.generate(((rating - 58) / 0.36).toInt().coerceIn(5, 99), info.state, seed, idBase)
    }

    /** Low-prestige coordinator jobs offered at the start of career mode. */
    fun careerStartOptions(pack: DataPack, seed: Long): List<Pair<TeamInfo, Role>> {
        val rng = Random(seed)
        return pack.teams.filter { it.prestige <= 36 && it.conference != "Independent" }.shuffled(rng).take(4)
            .mapIndexed { i, t -> t to if (i % 2 == 0) Role.OC else Role.DC }
    }

    fun startSeason(c: Career) {
        val rng = Random(c.worldSeed + c.season * 101L)
        // Computer teams: generate this season's rosters to get their strength.
        for (t in c.teams) {
            if (t.id == c.userTeamId) continue
            val gt = TeamFactory.aiTeam(c.info(t.id), c.worldSeed, c.season, t.prestige, ratingNow = t.rating)
            t.offense = gt.offenseRating
            t.defense = gt.defenseRating
        }
        refreshUserRatings(c)
        c.teams.forEach { it.wins = 0; it.losses = 0; it.confWins = 0; it.confLosses = 0; it.pointsFor = 0; it.pointsAgainst = 0; it.confChampion = false }
        c.schedule = Schedule.forSeason(c, rng).toMutableList()
        c.week = 1
        c.phase = SeasonPhase.REGULAR
        c.playoffSeeds.clear()
        c.champion = null
        c.offers.clear()
        c.prep = WeekPrep()
        c.goals = Goals.forSeason(c).toMutableList()
        c.staffRating = TeamFactory.coachRating(c.info(c.userTeamId).prestige, c.worldSeed + c.season)
        updateRankings(c)
        c.news.add(0, "${c.season} season begins. ${c.userTeam.school} is ${rankText(c, c.userTeamId)} in the preseason poll.")
    }

    fun refreshUserRatings(c: Career) {
        val gt = userGameTeam(c, emptySet())
        c.userSeason.offense = gt.offenseRating
        c.userSeason.defense = gt.defenseRating
    }

    // ---------- game teams ----------

    fun userGameTeam(c: Career, plan: Set<com.pocketcoach.engine.sim.GamePlanPoint>): GameTeam {
        val info = c.userTeam
        val seed = TeamFactory.teamSeed(c.worldSeed, info.id, c.season)
        val roster = c.roster.map { p ->
            // Upset players play slightly worse; it shows up as lower energy.
            if (p.morale == Morale.UPSET) p.copy(energy = max(40, p.energy - 8)) else p
        }
        val chem = when {
            c.chemistry >= 70 -> 1
            c.chemistry <= 35 -> -1
            else -> 0
        }
        return GameTeam(
            info = info,
            players = roster,
            depth = c.depth,
            offenseCoach = c.staffRating,
            defenseCoach = c.staffRating,
            defTendencies = TeamFactory.defTendencies(seed),
            offTendencies = TeamFactory.offTendencies(seed),
            gamePlan = plan,
            chemistry = chem,
        )
    }

    fun opponentGameTeam(c: Career, opponentId: String): GameTeam {
        if (opponentId == "fcs") {
            return TeamFactory.aiTeam(Career.FCS_TEAM, c.worldSeed + c.week, c.season, 8)
        }
        val ts = c.ts(opponentId)!!
        return TeamFactory.aiTeam(c.info(opponentId), c.worldSeed, c.season, ts.prestige, ratingNow = ts.rating)
    }

    /** Build the setup for this week's game for the user. */
    fun gameSetup(c: Career, mode: PlayMode, hcOffense: Boolean, hcDefense: Boolean): GameSetup {
        val game = c.userGameThisWeek() ?: error("No game this week")
        val userHome = game.homeId == c.userTeamId
        val me = userGameTeam(c, c.prep.gamePlan)
        val opp = opponentGameTeam(c, game.opponentOf(c.userTeamId))
        val callsOff = when (c.role) { Role.OC -> true; Role.DC -> false; Role.HC -> hcOffense }
        val callsDef = when (c.role) { Role.OC -> false; Role.DC -> true; Role.HC -> hcDefense }
        return GameSetup(
            home = if (userHome) me else opp,
            away = if (userHome) opp else me,
            userSide = if (userHome) TeamSide.HOME else TeamSide.AWAY,
            userCallsOffense = callsOff,
            userCallsDefense = callsDef,
            userBigDecisions = c.role == Role.HC,
            mode = mode,
            seed = c.worldSeed * 7 + c.season * 1000L + c.week,
            neutralSite = game.neutral,
            adviceQuality = if (c.settings.advice) c.staffRating else 0,
        )
    }

    // ---------- week flow ----------

    /** Called when the user taps Play Game: staff fill untouched tiles, practice is applied. */
    fun prepareForGame(c: Career) {
        if (!c.prep.planSet) WeekPlanner.staffGamePlan(c)
        if (!c.prep.depthSet) WeekPlanner.bestLineup(c)
        if (!c.prep.lockerSet) c.event?.let { WeekPlanner.answerEvent(c, it.choices.size / 2) }
        WeekPlanner.applyPractice(c)
    }

    /** Record the user's finished game, simulate the rest of the week, and move on. */
    fun finishUserGame(c: Career, sim: GameSim) {
        val game = c.userGameThisWeek() ?: return
        game.homeScore = sim.homeScore
        game.awayScore = sim.awayScore
        applyResult(c, game)
        val won = game.winnerId() == c.userTeamId
        WeekPlanner.afterGame(c, sim, won)
        val opp = c.info(game.opponentOf(c.userTeamId))
        val us = if (game.homeId == c.userTeamId) sim.homeScore else sim.awayScore
        val them = if (game.homeId == c.userTeamId) sim.awayScore else sim.homeScore
        c.news.add(0, "${if (won) "W" else "L"} $us-$them ${if (game.homeId == c.userTeamId) "vs" else "at"} ${opp.school}")
        val oppRanked = (c.ts(opp.id)?.rank ?: 0) in 1..25
        c.hotSeat = (c.hotSeat + if (won) -3 else if (oppRanked) 2 else 5).coerceIn(0, 100)
        endWeek(c)
    }

    /** Advance a week where the user has no game (bye) or after their game. */
    fun endWeek(c: Career) {
        val rng = Random(c.worldSeed + c.season * 977L + c.week * 13L)
        val summary = mutableListOf<String>()
        for (g in c.schedule.filter { it.week == c.week && !it.played }) {
            simOther(c, g, rng)
            applyResult(c, g)
        }
        // Headlines: top-10 upsets.
        for (g in c.schedule.filter { it.week == c.week && it.played }) {
            val loser = if (g.winnerId() == g.homeId) g.awayId else g.homeId
            val lr = c.ts(loser)?.rank ?: 0
            if (lr in 1..10) summary += "Upset! No. $lr ${c.info(loser).school} falls to ${c.info(g.winnerId()!!).school}, ${max(g.homeScore!!, g.awayScore!!)}-${min(g.homeScore!!, g.awayScore!!)}."
        }
        c.lastWeekSummary = summary.take(5).toMutableList()
        updateRankings(c)
        WeekPlanner.recoverAndHeal(c)
        c.week++
        c.prep = WeekPrep(practice = c.prep.practice, focus = c.prep.focus)
        WeekPlanner.maybeEvent(c, rng)
        when {
            c.phase == SeasonPhase.REGULAR && c.week > c.regularWeeks -> {
                c.phase = SeasonPhase.CONF_CHAMP
                Postseason.scheduleConferenceChampionships(c)
                if (c.userGameThisWeek() == null) endWeek(c)
            }
            c.phase == SeasonPhase.CONF_CHAMP -> {
                c.phase = SeasonPhase.POSTSEASON
                Postseason.selectPlayoffAndBowls(c)
                if (c.userGameThisWeek() == null) Postseason.simRestOfPostseason(c)
            }
            c.phase == SeasonPhase.POSTSEASON -> {
                Postseason.advancePlayoff(c)
                if (c.phase == SeasonPhase.POSTSEASON && c.userGameThisWeek() == null) Postseason.simRestOfPostseason(c)
            }
        }
    }

    fun applyResult(c: Career, g: ScheduledGame) {
        val h = c.ts(g.homeId)
        val a = c.ts(g.awayId)
        val hs = g.homeScore!!
        val asc = g.awayScore!!
        val homeWon = hs > asc
        h?.let {
            it.pointsFor += hs; it.pointsAgainst += asc
            if (homeWon) it.wins++ else it.losses++
            if (g.conference) { if (homeWon) it.confWins++ else it.confLosses++ }
        }
        a?.let {
            it.pointsFor += asc; it.pointsAgainst += hs
            if (!homeWon) it.wins++ else it.losses++
            if (g.conference) { if (!homeWon) it.confWins++ else it.confLosses++ }
        }
    }

    private fun gauss(rng: Random): Double {
        val u1 = rng.nextDouble().coerceAtLeast(1e-9)
        return kotlin.math.sqrt(-2.0 * kotlin.math.ln(u1)) * kotlin.math.cos(2 * Math.PI * rng.nextDouble())
    }

    /** Fast score model for games the user isn't in. */
    fun simOther(c: Career, g: ScheduledGame, rng: Random) {
        val h = c.ts(g.homeId)
        val a = c.ts(g.awayId)
        val hOff = h?.offense ?: 50; val hDef = h?.defense ?: 50
        val aOff = a?.offense ?: 50; val aDef = a?.defense ?: 50
        val homeEdge = if (g.neutral) 0.0 else 1.5
        var hs = (27 + (hOff - aDef) * 0.9 + homeEdge + gauss(rng) * 9).roundToInt().coerceAtLeast(0)
        var asc = (27 + (aOff - hDef) * 0.9 - homeEdge + gauss(rng) * 9).roundToInt().coerceAtLeast(0)
        hs = snap(hs); asc = snap(asc)
        if (hs == asc) { if (rng.nextBoolean()) hs += 7 else asc += 7 }
        g.homeScore = hs
        g.awayScore = asc
    }

    /** Round to scores football actually produces. */
    private fun snap(p: Int): Int = when (p) {
        1 -> 0; 2 -> 3; 4, 5 -> 3; 8 -> 7; 11 -> 10; 12 -> 13; 15 -> 14; 18 -> 17; 19 -> 20; 22 -> 21; 25 -> 24; 26 -> 27; 29 -> 28
        else -> p
    }

    // ---------- rankings ----------

    fun updateRankings(c: Career) {
        val confStrength = c.teams.groupBy { c.info(it.id).conference }.mapValues { (_, v) -> v.map { it.strength }.average() }
        val scored = c.teams.map { t ->
            val played = t.wins + t.losses
            val oppStrength = c.schedule.filter { it.played && it.involves(t.id) }.map { c.ts(it.opponentOf(t.id))?.strength ?: 40 }.average().let { if (it.isNaN()) 55.0 else it }
            val conf = confStrength[c.info(t.id).conference] ?: 55.0
            val score = if (played == 0) t.strength * 1.0 + t.prestige * 0.4 + conf * 0.2
            else t.wins * 9.0 - t.losses * 12.0 + t.strength * 0.6 + t.prestige * 0.15 + oppStrength * 0.35 + conf * 0.2 +
                (t.pointsFor - t.pointsAgainst) / played.toDouble() * 0.15 + (if (t.confChampion) 6 else 0)
            t to score
        }.sortedByDescending { it.second }
        c.teams.forEach { it.rank = 0 }
        scored.take(25).forEachIndexed { i, (t, _) -> t.rank = i + 1 }
    }

    fun rankText(c: Career, id: String): String {
        val r = c.ts(id)?.rank ?: 0
        return if (r in 1..25) "No. $r" else "unranked"
    }

    fun top25(c: Career): List<TeamSeason> = c.teams.filter { it.rank in 1..25 }.sortedBy { it.rank }

    fun standings(c: Career, conference: String): List<TeamSeason> =
        c.teams.filter { c.info(it.id).conference == conference }
            .sortedWith(compareByDescending<TeamSeason> { it.confWins - it.confLosses }.thenByDescending { it.wins - it.losses }.thenBy { if (it.rank == 0) 99 else it.rank })

    // ---------- season end and offseason ----------

    /** Grades the season: goals, hot seat, firing, job offers. */
    fun reviewSeason(c: Career) {
        if (c.history.any { it.season == c.season }) return
        c.phase = SeasonPhase.REVIEW
        Goals.evaluate(c)
        val met = c.goals.count { it.met == true }
        val total = c.goals.size
        val missedMajority = met * 2 < total
        if (missedMajority) c.missedGoalSeasons++ else c.missedGoalSeasons = 0
        c.hotSeat = (c.hotSeat + (total - met) * 12 - met * 10).coerceIn(0, 100)
        val us = c.userSeason
        c.reputation = (c.reputation + (us.wins - 6) * 2 + met * 3 + (if (c.champion == c.userTeamId) 15 else 0) + (if (us.confChampion) 6 else 0)).coerceIn(0, 100)
        c.fired = when (c.difficulty) {
            Difficulty.NO_FIRING -> false
            Difficulty.RELAXED -> c.missedGoalSeasons >= 3
            Difficulty.NORMAL -> c.missedGoalSeasons >= 2 || c.hotSeat >= 90
            Difficulty.RUTHLESS -> c.missedGoalSeasons >= 1 || c.hotSeat >= 75
        }
        val finish = when {
            c.champion == c.userTeamId -> "National champion"
            c.userTeamId in c.playoffSeeds -> "Playoff (seed ${c.playoffSeeds.indexOf(c.userTeamId) + 1})"
            us.confChampion -> "Conference champion"
            us.wins >= 6 -> "Bowl team"
            else -> "No postseason"
        }
        c.history += SeasonRecord(c.season, c.userTeamId, c.role, us.wins, us.losses, finish, met, total)
        c.offers = Jobs.offers(c).toMutableList()
        // Players reveal their development traits at season end.
        c.roster = c.roster.map { it.copy(devTraitRevealed = true) }.toMutableList()
    }

    /** Accept a job (or stay), then run the simplified offseason and start the next season. */
    fun runOffseason(c: Career, accept: JobOffer?) {
        val rng = Random(c.worldSeed + c.season * 31L)
        // Prestige moves with results; next year's strength drifts toward what the program can sustain.
        for (t in c.teams) {
            val delta = (t.wins - 6) / 2 + (if (t.rank in 1..10) 2 else 0) + (if (c.champion == t.id) 3 else 0)
            t.prestige = (t.prestige + delta + rng.nextInt(-1, 2)).coerceIn(5, 99)
            val info = c.info(t.id)
            val sustainable = 58 + (t.prestige * 0.6 + (if (info.brand > 0) info.brand else t.prestige) * 0.4) * 0.36
            val now = if (t.rating > 0) t.rating else info.overall
            t.rating = (now * 0.6 + sustainable * 0.4 + rng.nextInt(-2, 3)).toInt().coerceIn(55, 95)
        }
        if (accept != null) {
            c.userTeamId = accept.teamId
            c.role = accept.role
            val info = c.info(accept.teamId)
            val packSeason = com.pocketcoach.engine.data.DataPackLoader.load().season
            val ts = c.ts(accept.teamId)!!
            c.roster = userRoster(info, TeamFactory.ratingFor(info, ts.prestige, ts.rating), c.season + 1, packSeason,
                c.worldSeed xor accept.teamId.hashCode().toLong() xor c.season.toLong(), c.nextPlayerId).toMutableList()
            c.nextPlayerId = c.roster.maxOf { it.id } + 1
            c.hotSeat = 15
            c.missedGoalSeasons = 0
            c.chemistry = 55
            c.news.add(0, "You are the new ${c.role.longLabel} at ${info.school}.")
        } else {
            advanceRoster(c, rng)
        }
        c.fired = false
        c.depth = TeamFactory.bestDepth(c.roster).mapValues { it.value.toMutableList() }.toMutableMap()
        c.season++
        startSeason(c)
    }

    /** Graduation, early departures, player growth and a staff-run recruiting class. */
    fun advanceRoster(c: Career, rng: Random) {
        val leaving = mutableListOf<Player>()
        val staying = mutableListOf<Player>()
        for (p in c.roster) {
            when {
                p.year == ClassYear.SR -> leaving += p
                p.year == ClassYear.JR && p.overall >= 82 && rng.nextDouble() < 0.4 -> leaving += p
                p.morale == Morale.UPSET && rng.nextDouble() < 0.35 -> leaving += p
                else -> staying += p
            }
        }
        val grown = staying.map { grow(it, rng) }.toMutableList()
        // Recruiting is run by staff in this version: fill each position back to full.
        val prestige = c.userSeason.prestige
        for ((pos, count) in RosterGen.rosterShape) {
            val have = grown.count { it.position == pos }
            repeat(max(0, count - have)) {
                val talent = (RosterGen.starterTalent(prestige) - 14 + rng.nextInt(-6, 9)).coerceIn(35, 85)
                grown += RosterGen.recruit(c.nextPlayerId++, pos, talent, c.userTeam.state, rng)
            }
        }
        c.roster = grown.map { it.copy(morale = Morale.NEUTRAL, energy = 100, injuryWeeks = 0, startStreak = 0) }.toMutableList()
        c.news.add(0, "${leaving.size} players left (graduation, the pros, transfers). Staff signed ${c.roster.count { it.year == ClassYear.FR }} freshmen.")
    }

    private fun grow(p: Player, rng: Random): Player {
        val room = (p.potential - p.overall).coerceAtLeast(0)
        val base = when (p.devTrait) {
            DevTrait.NORMAL -> 3; DevTrait.FAST -> 5; DevTrait.ELITE -> 7
            DevTrait.LATE_BLOOMER -> if (p.year >= ClassYear.SO) 6 else 2
        }
        val gain = min(room, base + rng.nextInt(-1, 3))
        val r = boost(p.ratings, p.position, gain)
        val next = when (p.year) { ClassYear.FR -> ClassYear.SO; ClassYear.SO -> ClassYear.JR; else -> ClassYear.SR }
        return p.copy(ratings = r, year = next)
    }

    /** Raise the ratings that matter for a position by about [gain] overall points. */
    fun boost(r: Ratings, pos: Position, gain: Int): Ratings {
        if (gain <= 0) return r
        fun b(v: Int) = (v + gain).coerceAtMost(99)
        val base = r.copy(awareness = b(r.awareness), stamina = b(r.stamina))
        return when (pos) {
            Position.QB -> base.copy(shortAccuracy = b(r.shortAccuracy), deepAccuracy = b(r.deepAccuracy), decisions = b(r.decisions), throwPower = b(r.throwPower))
            Position.RB -> base.copy(carrying = b(r.carrying), vision = b(r.vision), elusiveness = b(r.elusiveness), speed = b(r.speed), acceleration = b(r.acceleration), strength = b(r.strength), catching = b(r.catching))
            Position.WR -> base.copy(catching = b(r.catching), routeRunning = b(r.routeRunning), release = b(r.release), speed = b(r.speed), acceleration = b(r.acceleration), agility = b(r.agility))
            Position.TE -> base.copy(catching = b(r.catching), routeRunning = b(r.routeRunning), blocking = b(r.blocking), strength = b(r.strength), speed = b(r.speed))
            Position.OL -> base.copy(runBlock = b(r.runBlock), passBlock = b(r.passBlock), strength = b(r.strength))
            Position.DL -> base.copy(passRush = b(r.passRush), runStop = b(r.runStop), blockShedding = b(r.blockShedding), strength = b(r.strength), tackling = b(r.tackling))
            Position.LB -> base.copy(tackling = b(r.tackling), runStop = b(r.runStop), zoneCoverage = b(r.zoneCoverage), blockShedding = b(r.blockShedding), speed = b(r.speed))
            Position.CB -> base.copy(manCoverage = b(r.manCoverage), zoneCoverage = b(r.zoneCoverage), speed = b(r.speed), ballSkills = b(r.ballSkills), agility = b(r.agility), tackling = b(r.tackling))
            Position.S -> base.copy(zoneCoverage = b(r.zoneCoverage), manCoverage = b(r.manCoverage), tackling = b(r.tackling), speed = b(r.speed), ballSkills = b(r.ballSkills))
            Position.K, Position.P -> base.copy(kickPower = b(r.kickPower), kickAccuracy = b(r.kickAccuracy))
        }
    }
}
