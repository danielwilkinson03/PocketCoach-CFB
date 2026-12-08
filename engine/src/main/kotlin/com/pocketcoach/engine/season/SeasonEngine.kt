package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.RosterGen
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Eligibility
import com.pocketcoach.engine.model.DataPack
import com.pocketcoach.engine.model.DevTrait
import com.pocketcoach.engine.model.Morale
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Ratings
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.model.TeamInfo
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.Clip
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
        Pros.seedHistory(c, teamId)
        Rivalries.state(c)
        Realignment.state(c)
        return c
    }

    /** The user's roster at a school: its real roster when the data pack has one, else generated. */
    fun userRoster(info: TeamInfo, rating: Int, season: Int, packSeason: Int, seed: Long, idBase: Int): List<Player> {
        val real = com.pocketcoach.engine.data.DataPackLoader.rosters()[info.id]
        return if (!real.isNullOrEmpty() && season >= packSeason) {
            RosterGen.realRoster(real, info.offOverall, info.defOverall, rating + (info.offOverall - info.overall), rating + (info.defOverall - info.overall),
                info.state, seed, idBase, season - packSeason).players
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
        // Spring grades, summer school and the NCAA's eligibility checks, before the season's ratings are set.
        Discipline.seasonStart(c)
        // Computer teams: this season's real rosters set their strength (and their team overall).
        League.ensure(c)
        for (t in c.teams) {
            if (t.id == c.userTeamId) continue
            val gt = League.gameTeam(c, t.id)
            t.offense = gt.offenseRating
            t.defense = gt.defenseRating
            t.rating = League.teamOverall(gt)
        }
        refreshUserRatings(c)
        c.teams.forEach { it.wins = 0; it.losses = 0; it.confWins = 0; it.confLosses = 0; it.pointsFor = 0; it.pointsAgainst = 0; it.confChampion = false }
        FutureSchedule.state(c, c.season)
        c.schedule = Schedule.forSeason(c, rng).toMutableList()
        c.week = 1
        c.phase = SeasonPhase.REGULAR
        c.playoffSeeds.clear()
        c.champion = null
        c.offers.clear()
        c.prep = WeekPrep()
        WeekPlanner.newSeasonChemistry(c)
        c.goals = Goals.forSeason(c).toMutableList()
        c.staffRating = TeamFactory.coachRating(c.info(c.userTeamId).prestige, c.worldSeed + c.season)
        Staff.ensureStaff(c)
        Contracts.state(c)
        Facilities.startOfSeason(c)
        AthleticDirectors.seasonStart(c)
        FutureSchedule.settle(c)
        Tickets.startOfSeason(c)
        RevenueShare.startSeason(c)?.let { c.news.add(0, it) }
        c.offseasonStep = OffseasonStep.NONE
        c.liveGame = null
        Recruiting.state(c).let { st -> st.hoursPerWeek = (if (c.role == Role.HC) 50 else 25) + Staff.recruitingHours(c); st.hoursLeft = st.hoursPerWeek }
        updateRankings(c)
        Captains.holdVote(c)
        News.seasonStart(c)
        Atmosphere.announce(c)
        Fans.seasonStart(c)
        Media.mediaDays(c)
        RivalryWeek.weekStart(c)
        c.news.add(0, "${c.season} season begins. ${c.userTeam.school} is ${rankText(c, c.userTeamId)} in the preseason poll.")
    }

    fun refreshUserRatings(c: Career) {
        val gt = userGameTeam(c, emptySet())
        c.userSeason.offense = gt.offenseRating
        c.userSeason.defense = gt.defenseRating
    }

    // ---------- game teams ----------

    fun userGameTeam(c: Career, plan: Set<com.pocketcoach.engine.sim.GamePlanPoint>, film: com.pocketcoach.engine.sim.FilmReads = com.pocketcoach.engine.sim.FilmReads.NONE): GameTeam {
        val info = c.userTeam
        val seed = TeamFactory.teamSeed(c.worldSeed, info.id, c.season)
        // Suspended and academically ineligible players don't dress, nor do bowl opt-outs.
        val out = BowlSeason.unavailable(c)
        val roster = Injuries.gameDayRoster(c).filter { !it.suspended && !it.academicHold && it.id !in out }.map { p ->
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
            offenseCoach = Staff.offenseCalling(c),
            defenseCoach = Staff.defenseCalling(c),
            defTendencies = TeamFactory.defTendencies(seed),
            offTendencies = TeamFactory.offTendencies(seed),
            gamePlan = plan,
            chemistry = chem,
            film = film,
            rotation = c.rotation,
        ).also { it.injuryFactor = Facilities.gameInjuryFactor(c) }
    }

    fun opponentGameTeam(c: Career, opponentId: String): GameTeam {
        if (opponentId == "fcs") {
            return preparedLikeYou(TeamFactory.aiTeam(Career.FCS_TEAM, c.worldSeed + c.week, c.season, 8))
        }
        val gt = computerTeam(c, opponentId)
        val report = opponentReport(c, opponentId, gt.players)
        return preparedLikeYou(GameTeam(gt.info, Injuries.applyReport(gt.players, report), TeamFactory.bestDepth(gt.players), gt.offenseCoach, gt.defenseCoach, gt.defTendencies, gt.offTendencies, gt.gamePlan, gt.chemistry), RivalCoaches.style(c, opponentId))
    }

    /** A computer team's availability report this week (empty for an FCS opponent). */
    fun opponentReport(c: Career, opponentId: String, players: List<com.pocketcoach.engine.model.Player>? = null): List<Injuries.ReportLine> {
        if (opponentId == "fcs" || c.ts(opponentId) == null) return emptyList()
        return Injuries.computerReport(c.worldSeed, opponentId, c.season, c.week, players ?: computerTeam(c, opponentId).players)
    }

    /** Game-day energy after the staff's standard practice week (the same week your staff would run). */
    val STANDARD_WEEK_ENERGY: Int = (106 - WeekPrep.defaultPractice().values.first().sumOf { it.load }).coerceIn(40, 100)

    /**
     * Your opponent practiced this week too: its players take the field at the energy of a standard week, the same
     * as yours would, so neither side gets a free edge from fatigue.
     */
    private fun preparedLikeYou(gt: GameTeam, style: com.pocketcoach.engine.sim.CoachStyle = gt.style): GameTeam {
        val players = gt.players.map { if (it.energy > STANDARD_WEEK_ENERGY) it.copy(energy = STANDARD_WEEK_ENERGY) else it }
        return GameTeam(gt.info, players, TeamFactory.bestDepth(players), gt.offenseCoach, gt.defenseCoach, gt.defTendencies, gt.offTendencies, gt.gamePlan, gt.chemistry, style)
    }

    /** A computer team as it stands this week, in-season development included. */
    fun computerTeam(c: Career, id: String): GameTeam {
        if (c.ts(id) == null) return TeamFactory.aiTeam(c.info(id), c.worldSeed, c.season)
        val gt = League.gameTeam(c, id, Development.weeksFor(c, id))
        // Players sitting out the bowl (opted out for the draft) aren't in the lineup.
        val out = BowlSeason.cpuUnavailable(c, id)
        if (out.isEmpty()) return gt
        val players = gt.players.filter { it.id !in out }
        return GameTeam(gt.info, players, TeamFactory.bestDepth(players), gt.offenseCoach, gt.defenseCoach, gt.defTendencies, gt.offTendencies, gt.gamePlan, gt.chemistry)
    }

    /** Re-rate computer teams after their in-season growth (used for the scores of games you don't play, and rankings). */
    fun refreshComputerRatings(c: Career) {
        for (t in c.teams) {
            if (t.id == c.userTeamId) continue
            val gt = computerTeam(c, t.id)
            t.offense = gt.offenseRating
            t.defense = gt.defenseRating
        }
    }

    /** Build the setup for this week's game for the user. */
    fun gameSetup(c: Career, mode: PlayMode, hcOffense: Boolean, hcDefense: Boolean, scouting: Boolean = true, playbook: com.pocketcoach.engine.sim.CustomPlaybook = c.customPlays, separateAnimRng: Boolean = true, rules: com.pocketcoach.engine.sim.GameRules = c.rulebook.rules, uniform: Int = -1, gate: Boolean = true): GameSetup {
        val game = c.userGameThisWeek() ?: error("No game this week")
        val userHome = game.homeId == c.userTeamId
        val me = userGameTeam(c, c.prep.gamePlan, OpponentFilm.reads(c))
        val opp = opponentGameTeam(c, game.opponentOf(c.userTeamId))
        // Bulletin-board material from your press conference fires them up.
        if (Media.opponentFiredUp(c)) opp.chemistry = (opp.chemistry + 1).coerceAtMost(1)
        me.matchups = WeekPlanner.gameMatchups(c, me, opp)
        // A feud with the other head coach: his team plays fired up, and yours does too if he won the last one.
        RivalCoaches.edge(c, game.opponentOf(c.userTeamId))?.let { e ->
            if (e.opponentFiredUp) opp.chemistry = (opp.chemistry + 1).coerceAtMost(1)
            if (e.revenge) me.chemistry = (me.chemistry + 1).coerceAtMost(1)
        }
        // Hate week: "Embrace the hate" sends your team out with extra fire (it can go one past the usual best).
        me.chemistry += RivalryWeek.gameFire(c)
        val callsOff = when (c.role) { Role.OC -> true; Role.DC -> false; Role.HC -> hcOffense }
        val callsDef = when (c.role) { Role.OC -> false; Role.DC -> true; Role.HC -> hcDefense }
        val wx = GameDay.conditions(c, game)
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
            adviceQuality = if (c.settings.advice) Staff.adviceQuality(c) else 0,
            ocTrust = (35 + c.reputation / 2).coerceIn(30, 85),
            conditions = wx,
            crowd = GameDay.crowd(c, game, wx, gate = gate),
            scouting = scouting,
            userFilm = if (scouting) c.userFilm else null,
            customPlays = playbook,
            separateAnimRng = separateAnimRng,
            uniforms = UniformDay.matchup(c, game, uniform),
            injuries = true,
            rules = rules,
        )
    }

    /**
     * Version of the rules that build the two teams for your game (computer rosters that age year to year,
     * opponents' game-day energy, big-game crowds and prime-time kickoffs, computer rosters from real classes and their
     * head coach's game-day rating, 5: opponents' injury report, 6: rival coaches' styles and feud edges). A game in progress from older rules would
     * replay differently, so it restarts.
     */
    const val TEAM_RULES = 6

    /** Start (or restart) this week's game and remember it so it can be resumed after the app closes. */
    fun startLiveGame(c: Career, mode: PlayMode, hcOffense: Boolean, hcDefense: Boolean, uniform: Int = -1): GameSim {
        val setup = gameSetup(c, mode, hcOffense, hcDefense, uniform = uniform)
        val sim = GameSim(setup)
        val game = c.userGameThisWeek()!!
        val mine = if (game.homeId == c.userTeamId) setup.uniforms!!.home else setup.uniforms!!.away
        UniformDay.recordWorn(c, game, mine)
        c.liveGame = LiveGameLog(c.season, c.week, mode, hcOffense, hcDefense, scouting = true, rules = GameSim.RULES_VERSION, playbook = c.customPlays, separateAnimRng = true, teams = TEAM_RULES, uniform = mine.index, gameRules = c.rulebook.rules, gate = true)
        return sim
    }

    /** Rebuild a saved game in progress, or null if there is none for this week. */
    fun resumeLiveGame(c: Career): GameSim? {
        val log = c.liveGame ?: return null
        if (log.season != c.season || log.week != c.week || c.userGameThisWeek() == null) { c.liveGame = null; return null }
        if (log.rules != GameSim.RULES_VERSION || log.teams != TEAM_RULES) { c.liveGame = null; return null }
        return runCatching { GameSim.replay(gameSetup(c, log.mode, log.hcOffense, log.hcDefense, log.scouting, log.playbook ?: c.customPlays, log.separateAnimRng, log.gameRules ?: com.pocketcoach.engine.sim.GameRules(), log.uniform, log.gate), log.actions) }
            // A saved game that can't be rebuilt is dropped, so the week doesn't stay stuck on it.
            .onFailure { c.liveGame = null }.getOrNull()
    }

    /** Copy the game's inputs into the save (call after each snap, before autosaving). */
    fun recordLiveGame(c: Career, sim: GameSim) {
        val log = c.liveGame ?: return
        log.actions.clear()
        log.actions += sim.actions
    }

    // ---------- week flow ----------

    /**
     * Called when the user taps Play Game: staff fill untouched tiles, practice is applied. Safe to call twice in a
     * week (a restarted game): the week's practice, its growth and its injury rolls happen only once.
     */
    fun prepareForGame(c: Career) {
        if (!c.prep.planSet) WeekPlanner.staffGamePlan(c)
        if (!c.prep.depthSet) WeekPlanner.bestLineup(c)
        if (!c.prep.lockerSet) c.event?.let { WeekPlanner.answerEvent(c, it.choices.size / 2) }
        if (c.discipline.case != null) Discipline.staffDecides(c)
        if (!c.prep.practiceApplied) {
            WeekPlanner.applyPractice(c)
            c.prep.practiceApplied = true
        }
        BowlSeason.beforeKickoff(c)
    }

    /** Record the user's finished game, simulate the rest of the week, and move on. */
    fun finishUserGame(c: Career, sim: GameSim, keyCalls: List<KeyCallGrade> = emptyList()) {
        // Only a finished game between this week's two teams counts, and only once: a second call (a double tap)
        // must not hand this result to next week's opponent.
        val thisWeek = c.userGameThisWeek() ?: return
        if (!sim.isOver || setOf(sim.setup.home.info.id, sim.setup.away.info.id) != setOf(thisWeek.homeId, thisWeek.awayId)) return
        c.liveGame = null
        // Rotation changes you made during the game carry into the next one (only for the groups you run).
        val mine = sim.team(sim.setup.userSide)
        for (pos in com.pocketcoach.engine.sim.Rotation.groups) if (sim.userControlsDepth(pos)) {
            val plan = mine.rotation(pos)
            if (plan == com.pocketcoach.engine.sim.Rotation.default(pos)) c.rotation.remove(pos) else c.rotation[pos] = plan
        }
        val game = c.userGameThisWeek() ?: return
        // Opponents get this game's film.
        if (sim.setup.scouting && sim.tendencies.snaps.isNotEmpty()) c.userFilm = sim.tendencies.mergedFilm(c.userFilm)
        // The odds before kickoff, for judging the result (a loss as a big favorite hurts more).
        val preChance = Analysis.winChance(c, game)
        val (prePf, prePa) = Analysis.projectedScore(c, game)
        // The report card, graded against the odds before kickoff.
        GameGrades.forCareer(c, sim, game, keyCalls, preChance, prePf, prePa)
        game.homeScore = sim.homeScore
        game.awayScore = sim.awayScore
        applyResult(c, game)
        NationalStats.recordUserGame(c, sim, game)
        FilmGrades.record(c, sim, game)
        Retirement.afterGame(c, game)
        c.news.addAll(0, Honors.recordWatch(c, game.week))
        val won = game.winnerId() == c.userTeamId
        val dressed = WeekTodo.starterIds(c)
        val hurtToday = WeekPlanner.afterGame(c, sim, won)
        val opp = c.info(game.opponentOf(c.userTeamId))
        val us = if (game.homeId == c.userTeamId) sim.homeScore else sim.awayScore
        val them = if (game.homeId == c.userTeamId) sim.awayScore else sim.homeScore
        c.news.add(0, "${if (won) "W" else "L"} $us-$them ${if (game.homeId == c.userTeamId) "vs" else "at"} ${opp.school}")
        c.hotSeat = (c.hotSeat + AthleticDirectors.scaleHotSeat(c, Goals.hotSeatAfterGame(c, won, us, them, preChance, prePf, prePa))).coerceIn(0, 100)
        AthleticDirectors.afterGame(c, game, won, preChance)
        val media = Media.context(c, game, sim)
        RivalCoaches.afterUserGame(c, game, sim, preChance, Media.opponentFiredUp(c)).forEach { c.news.add(0, it) }
        News.trimFeed(c)
        Media.afterGame(c, media)
        Fans.afterGame(c, game, media, preChance)
        // Rivalry games matter more to fans, boosters and the locker room.
        if (game.rivalry.isNotEmpty() || Rivalries.series(c, game.homeId, game.awayId)?.trophy?.isNotEmpty() == true) {
            // Your hate-week approach makes the swing bigger (embrace the hate) or softer (business as usual).
            val (heat, chem) = RivalryWeek.resultSwing(c, won)
            c.hotSeat = (c.hotSeat + (if (won) -2 else 4) + heat).coerceIn(0, 100)
            c.chemistry = (c.chemistry + Captains.softenDrop(c, (if (won) 3 else -2) + chem)).coerceIn(0, 100)
        }
        Atmosphere.afterUserGame(c, game, won).forEach { c.news.add(0, it) }
        val line = TopPlays.gameLine(c, game)
        Scrapbook.noteGame(c, sim, game) { clipId(c, it) }
        val userClips = sim.highlights(3).mapNotNull { r -> Clip.of(r, sim, c.season, c.week, line, userGame = true, id = clipId(c, r.index)) }
        endWeek(c, userClips, hurtToday)
        // A fight ejection: the conference's suspension starts with the next game.
        Discipline.afterGame(c, dressed)
        Media.pressAfterGame(c, media)
    }

    /** A stable id for a play of the user's game this week (so a play can't be starred twice). */
    fun clipId(c: Career, playIndex: Int) = c.season * 1_000_000L + c.week * 1000L + playIndex

    /** Star a play to keep it in the highlights reel. Returns false if it was already saved. */
    fun saveHighlight(c: Career, clip: Clip): Boolean {
        if (c.savedHighlights.any { it.id == clip.id }) return false
        c.savedHighlights.add(0, clip)
        while (c.savedHighlights.size > Career.MAX_SAVED_HIGHLIGHTS) c.savedHighlights.removeAt(c.savedHighlights.lastIndex)
        return true
    }

    /**
     * Advance a week where the user has no game (bye) or after their game. Returns false and changes nothing while
     * the user's own game this week is still unplayed (a double tap on "Next week" must never sim it).
     * [hurtInGame] = players injured in the user's game this week: their weeks out start counting next week.
     */
    fun endWeek(c: Career, userClips: List<Clip> = emptyList(), hurtInGame: Set<Int> = emptySet()): Boolean {
        if (c.userGameThisWeek() != null) return false
        if (c.phase == SeasonPhase.REVIEW || c.phase == SeasonPhase.OFFSEASON) return false
        val rng = Random(c.worldSeed + c.season * 977L + c.week * 13L)
        // A bye week: the practice plan still runs (development and injury risk), and players get extra rest.
        val bye = c.phase == SeasonPhase.REGULAR && c.schedule.none { it.week == c.week && it.involves(c.userTeamId) }
        if (bye && !c.prep.practiceApplied) {
            WeekPlanner.applyPractice(c)
            c.prep.practiceApplied = true
        }
        val summary = mutableListOf<String>()
        refreshComputerRatings(c)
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
        summary += c.legacy.pending.take(3)
        c.legacy.pending.clear()
        c.lastWeekSummary = summary.take(7).toMutableList()
        News.weekResults(c)
        if (c.phase == SeasonPhase.REGULAR || c.phase == SeasonPhase.CONF_CHAMP || userClips.isNotEmpty()) {
            c.topPlays = TopPlays.build(c, userClips).toMutableList()
            c.topPlaysLabel = TopPlays.weekLabel(c)
        }
        updateRankings(c)
        News.rankingsOut(c)
        Committee.weekly(c)
        WeekPlanner.recoverAndHeal(c, hurtInGame, bye)
        // Suspensions count games, not weeks: a bye doesn't shorten one.
        if (c.schedule.any { it.week == c.week && it.involves(c.userTeamId) && it.played }) Discipline.gamePlayed(c)
        if (c.phase == SeasonPhase.REGULAR || c.phase == SeasonPhase.CONF_CHAMP) Discipline.weekly(c)
        WeekPlanner.settleChemistry(c)
        Captains.weekly(c)
        if (c.phase == SeasonPhase.REGULAR || c.phase == SeasonPhase.CONF_CHAMP) {
            Recruiting.weekly(c)
            // Early signing period: the week of the conference title games (early December).
            if (c.phase == SeasonPhase.CONF_CHAMP) {
                val signed = Recruiting.earlySigning(c)
                SigningDay.show(c, national = false)?.let { show ->
                    val early = signed.count { Recruiting.isEarlyEnrollee(c, it) }
                    c.news.add(0, SigningDay.summary(c, show) + (if (early > 0) " $early will enroll in January for spring practice." else "") + " Watch the show from the week screen.")
                }
            }
        }
        // Booster wishes decided this week (a rivalry result, a win total reached, early signees).
        Boosters.check(c, Boosters.Moment.WEEK)
        Fans.weekEnd(c)
        c.week++
        c.prep = WeekPrep(practice = c.prep.practice, focus = c.prep.focus)
        WeekPlanner.maybeEvent(c, rng)
        Media.weekStart(c)
        RivalryWeek.weekStart(c)
        AthleticDirectors.weekStart(c)
        when {
            c.phase == SeasonPhase.REGULAR && c.week > c.regularWeeks -> {
                c.phase = SeasonPhase.CONF_CHAMP
                Postseason.scheduleConferenceChampionships(c)
                if (c.userGameThisWeek() == null) endWeek(c)
            }
            c.phase == SeasonPhase.CONF_CHAMP -> {
                // Fall semester ends: grades decide who is eligible for the bowl or playoff.
                Discipline.fallGrades(c)
                c.phase = SeasonPhase.POSTSEASON
                Postseason.selectPlayoffAndBowls(c)
                BowlSeason.open(c)
                Honors.announceAwards(c)
                if (c.userGameThisWeek() == null) Postseason.simRestOfPostseason(c)
            }
            c.phase == SeasonPhase.POSTSEASON -> {
                Postseason.advancePlayoff(c)
                if (c.phase == SeasonPhase.POSTSEASON && c.userGameThisWeek() == null) Postseason.simRestOfPostseason(c)
            }
        }
        Atmosphere.announce(c)
        BowlSeason.weekStart(c)
        return true
    }

    fun applyResult(c: Career, g: ScheduledGame) {
        // The gate is counted before the standings change (the crowd came in on the record before the game).
        Tickets.recordGame(c, g)
        if (g.involves(c.userTeamId)) CoachProfile.recordGame(c, g)
        val headlines = Rivalries.recordGame(c, g)
        if (headlines.isNotEmpty()) {
            if (g.involves(c.userTeamId)) headlines.forEach { c.news.add(0, it) } else c.legacy.pending += headlines
            headlines.forEach { News.rivalry(c, g, it) }
        }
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
        var hs = (28 + (hOff - aDef) * 0.9 + homeEdge + gauss(rng) * 9).roundToInt().coerceAtLeast(0)
        var asc = (28 + (aOff - hDef) * 0.9 - homeEdge + gauss(rng) * 9).roundToInt().coerceAtLeast(0)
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
        val scored = powerScores(c)
        c.teams.forEach { it.rank = 0 }
        scored.take(25).forEachIndexed { i, (t, _) -> t.rank = i + 1 }
    }

    /**
     * Every school's national power score, best first (record, strength, schedule, conference, titles). It drives
     * the poll and stands in for the computer metrics (SportSource Team Rating, SP+, SOR, KPI) that real
     * conferences use in their tiebreakers.
     */
    fun powerScores(c: Career): List<Pair<TeamSeason, Double>> {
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
        return scored
    }

    fun rankText(c: Career, id: String): String {
        val r = c.ts(id)?.rank ?: 0
        return if (r in 1..25) "No. $r" else "unranked"
    }

    fun top25(c: Career): List<TeamSeason> = c.teams.filter { it.rank in 1..25 }.sortedBy { it.rank }

    /** A conference's standings, ties broken by that conference's real tiebreaker procedure ([TieBreakers]). */
    fun standings(c: Career, conference: String): List<TeamSeason> = TieBreakers.standings(c, conference).table

    // ---------- season end and offseason ----------

    /** Grades the season: goals, hot seat, firing, job offers. */
    fun reviewSeason(c: Career) {
        // Only once the season is over (the last game is played and the phase moved to the review).
        if (c.phase != SeasonPhase.REVIEW) return
        if (c.history.any { it.season == c.season }) return
        c.phase = SeasonPhase.REVIEW
        Rivalries.closeSeason(c)
        Honors.closeSeason(c)
        Committee.closeSeason(c)
        Goals.evaluate(c)
        val met = c.goals.count { it.met == true }
        val total = c.goals.size
        val missedMajority = met * 2 < total
        if (missedMajority) c.missedGoalSeasons++ else c.missedGoalSeasons = 0
        c.hotSeat = (c.hotSeat + AthleticDirectors.scaleHotSeat(c, Goals.hotSeatAtSeasonEnd(c, met, total))).coerceIn(0, 100)
        // Boosters judge the season before the boss decides your future.
        Boosters.check(c, Boosters.Moment.SEASON_OVER)
        val us = c.userSeason
        val finish = when {
            c.champion == c.userTeamId -> "National champion"
            c.userTeamId in c.playoffSeeds -> "Playoff (seed ${c.playoffSeeds.indexOf(c.userTeamId) + 1})"
            us.confChampion -> "Conference champion"
            us.wins >= 6 -> "Bowl team"
            else -> "No postseason"
        }
        Fans.seasonEnd(c, finish)
        AthleticDirectors.closeSeason(c, met, total).forEach { c.news.add(0, it) }
        c.fired = AthleticDirectors.decideFiring(c, Goals.firedAtSeasonEnd(c))
        // Reputation follows your resume (graded seasons), not a running total.
        val grade = Reputation.seasonGrade(c, met, total)
        val before = c.reputation
        c.history += SeasonRecord(c.season, c.userTeamId, c.role, us.wins, us.losses, finish, met, total, grade, before, rank = us.rank, confChampion = us.confChampion)
        Reputation.closeSeason(c)
        c.history[c.history.lastIndex] = SeasonRecord(c.season, c.userTeamId, c.role, us.wins, us.losses, finish, met, total, grade, before, c.reputation, us.rank, us.confChampion)
        Honors.coachRing(c)
        // Paid for the season; a deal that ran out is renewed or not (which can put you on the market).
        Contracts.closeSeason(c, grade)
        // The AD's season review, once it's settled whether you're coming back (a deal not renewed means no meeting).
        AthleticDirectors.reviewMeeting(c)
        c.news.addAll(0, Realignment.announce(c))
        News.trimFeed(c)
        Scrapbook.writePage(c)
        // Every computer head coach's season goes on his record.
        RivalCoaches.reviewSeason(c)
        c.offers = Jobs.offers(c).toMutableList()
        c.offers.forEach { Contracts.terms(c, it) }
        Contracts.offerExtension(c, grade)
        // Players reveal their development traits at season end.
        c.roster = c.roster.map { it.copy(devTraitRevealed = true) }.toMutableList()
        // Your farewell season: nobody fires a coach on his way out, and nobody offers him a job.
        Retirement.closeFarewellSeason(c)
    }

    /** Accept a job (or stay), then run the whole offseason with staff decisions and start the next season. */
    fun runOffseason(c: Career, accept: JobOffer?) {
        beginOffseason(c, accept)
        while (c.offseasonStep != OffseasonStep.NONE) advanceOffseason(c)
    }

    /**
     * After the season review: take a job or stay. Program ratings drift, your coordinators may be hired away,
     * and the offseason calendar starts with the transfer portal's "keep your players" phase.
     */
    fun beginOffseason(c: Career, accept: JobOffer?, signExtension: Boolean = true) {
        // Only from the season review: mid-season (or a second call) it does nothing.
        if (c.phase != SeasonPhase.REVIEW) return
        val rng = Random(c.worldSeed + c.season * 31L)
        // The NFL season ends, then scouts grade every senior and junior (your juniors decide by January 15).
        c.news.addAll(0, Pros.openOffseason(c).filter { it.contains("your", ignoreCase = true) || it.startsWith("Super Bowl") })
        // Fired with offers on the table: staying is not an option, so the best offer is taken.
        // Only a real offer can be taken: a job you haven't interviewed for (or lost) is not one.
        @Suppress("NAME_SHADOWING") val accept = accept?.takeIf { it.status == OfferStatus.OFFERED } ?: if (c.fired) Interviews.takeable(c).firstOrNull()?.also {
            c.news.add(0, "You were fired by ${c.userTeam.school}.")
        } else null
        // A new school's roster is the one you saw on the field this season (same players, same ratings).
        val inherited = accept?.let { offer -> League.roster(c, offer.teamId, c.schedule.count { it.involves(offer.teamId) }).players }
        // Prestige drifts toward where each school finished and its long-term brand; next year's strength
        // drifts toward what the program can sustain.
        // Your coaching tree's careers move on, using this season's records (before any of your staff leaves).
        val treeNews = CoachingTree.endOfSeason(c)
        // Your staff are a year older (an old coordinator may retire).
        val staffAgeNews = Staff.ageStaff(c)
        Reputation.updatePrestige(c, rng)
        // Computer head coaches retire, get fired or get hired away (their teams' strength comes from their rosters).
        c.news.addAll(0, League.carousel(c, userLeaving = accept != null))
        for (t in c.teams) {
            if (t.id != c.userTeamId && c.league.programs[t.id]?.players?.isNotEmpty() == true) continue
            val info = c.info(t.id)
            val sustainable = 58 + (t.prestige * 0.6 + (if (info.brand > 0) info.brand else t.prestige) * 0.4) * 0.36
            val now = if (t.rating > 0) t.rating else info.overall
            t.rating = (now * 0.6 + sustainable * 0.4 + rng.nextInt(-2, 3)).toInt().coerceIn(55, 95)
        }
        if (accept != null) Contracts.takeJob(c, accept) else Contracts.stay(c, signExtension)
        if (accept != null) {
            val oldTeam = c.userTeamId
            val oldRole = c.role
            // Your coordinators stay behind at the old school and join your coaching tree.
            CoachingTree.leavingSchool(c)
            c.userTeamId = accept.teamId
            c.role = accept.role
            val info = c.info(accept.teamId)
            // The roster you built stays at your old school, which hires a new head coach.
            League.userLeft(c, oldTeam, c.roster, newHeadCoach = oldRole == Role.HC)
            League.userArrived(c, accept.teamId)
            // The new school's current roster: graduation and growth happen at the end of the offseason.
            c.roster = inherited!!.mapIndexed { i, p -> p.copy(id = c.nextPlayerId + i) }.toMutableList()
            c.nextPlayerId = c.roster.maxOf { it.id } + 1
            c.depth = TeamFactory.bestDepth(c.roster).mapValues { it.value.toMutableList() }.toMutableMap()
            c.hotSeat = Interviews.startingHotSeat(accept)
            c.missedGoalSeasons = 0
            c.chemistry = 55
            c.discipline = DisciplineState(log = c.discipline.log)
            c.staff.clear()
            c.positionCoaches.clear()
            c.positionPool.clear()
            CoachingTree.arrived(c)
            Staff.ensureStaff(c)
            RivalCoaches.syncBoss(c)
            // Your old school's NIL deals stay there; the new school's commits become yours.
            c.recruiting?.let { st ->
                st.deals.clear()
                st.board.clear()
                st.board += st.prospects.filter { it.committedTo == c.userTeamId }.map { it.id }
                st.boosters.clear()
                // The new school's NIL money and recruiting hours; your old offers stay with the old school.
                st.nilPoolK = Recruiting.nilPool(c)
                st.bonusNextK = 0
                st.hoursPerWeek = (if (c.role == Role.HC) 50 else 25) + Staff.recruitingHours(c)
                st.hoursLeft = st.hoursLeft.coerceAtMost(st.hoursPerWeek)
                st.prospects.forEach { it.userNil = 0; it.userRev = 0 }
            }
            // Old-school leftovers: ticket office, film room, storylines, captains and the pay sheet start over here.
            c.tickets.games.clear()
            c.tickets.lastSeasonRevenueK = 0
            c.tickets.lastSeasonAverage = 0
            c.tickets.seasonTickets = 0
            c.tickets.price = TicketPrice.NORMAL
            c.film.games.clear()
            c.media.storylines.clear()
            c.media.pinned.clear()
            c.media.press = null
            c.media.pledge = null
            c.captains.captains.clear()
            c.captains.votes.clear()
            RevenueShare.state(c)
            Pros.changedSchool(c, oldTeam)
            Fans.newJob(c, oldTeam)
            // The new school's existing commits are not fresh news for its fans.
            c.recruiting?.prospects?.filter { it.committedTo == c.userTeamId }?.forEach { c.fans.commits += it.id }
            c.news.add(0, "You are the new ${c.role.longLabel} at ${info.school} (leaving ${c.info(oldTeam).school}).")
        }
        if (accept == null) AthleticDirectors.offseason(c).reversed().forEach { c.news.add(0, it) }
        else AthleticDirectors.state(c).let { s -> c.news.add(0, "Your new boss: athletic director ${s.ad.name} (${s.ad.style.label.lowercase()}).") }
        c.fired = false
        // A locker-room event left over from the season does not carry into the offseason (or to a new school).
        c.event = null
        c.news.addAll(0, treeNews)
        if (accept == null) c.news.addAll(0, staffAgeNews)
        c.news.addAll(0, Staff.carousel(c))
        RivalCoaches.coolDown(c)
        c.news.addAll(0, RivalCoaches.afterCarousel(c))
        News.trimFeed(c)
        c.phase = SeasonPhase.OFFSEASON
        c.offseasonStep = OffseasonStep.PORTAL_KEEP
        Recruiting.openKeepPhase(c)
        // The rules committee meets in February: maybe a rule change for next season, which you can veto.
        RulesCommittee.meet(c)
        // A new school's roster gets its GPAs now, not when the save is next loaded.
        Discipline.ensure(c)
    }

    /** Move to the next offseason step, letting staff make any decision you skipped. */
    fun advanceOffseason(c: Career, springFocus: Focus? = null) {
        when (c.offseasonStep) {
            OffseasonStep.NONE -> {}
            OffseasonStep.PORTAL_KEEP -> {
                val st = Recruiting.state(c)
                st.raises.filter { it.answer == null }.forEach { r ->
                    val p = c.roster.firstOrNull { it.id == r.playerId }
                    // Staff pay a deserving player when the money is there.
                    val pay = p != null && Recruiting.raiseProblem(c, r) == null && p.overall >= League.userOverall(c) - 4
                    Recruiting.answerRaise(c, r, pay)
                }
                Pros.decideAll(c)
                val leaving = Recruiting.openPortal(c)
                if (leaving.isNotEmpty()) c.news.add(0, "${leaving.size} of your players entered the transfer portal.")
                c.offseasonStep = OffseasonStep.PORTAL
            }
            OffseasonStep.PORTAL -> {
                val st = Recruiting.state(c)
                while (st.portalStage == PortalStage.OPEN) {
                    if (st.staffHandlesRecruiting) portalStaffWork(c)
                    Recruiting.portalNextRound(c).forEach { c.news.add(0, it) }
                }
                Fans.recruitPosts(c)
                c.offseasonStep = OffseasonStep.SIGNING
            }
            OffseasonStep.SIGNING -> {
                val signed = Recruiting.signingDay(c)
                League.signClasses(c)
                League.topClasses(c, 1).firstOrNull()?.let { (id, prog) ->
                    val place = if (Recruiting.classRank(c) == 1) "No. 2" else "No. 1"
                    c.news.add(0, "${c.info(id).school} signed the $place class in the country (${prog.signeeStars.count { it >= 4 }} four- and five-star recruits).")
                }
                c.news.add(0, "Signing Day: your class has ${plural(Recruiting.incoming(c).count { !it.transfer }, "recruit")} (No. ${Recruiting.classRank(c)} nationally); ${SigningDay.show(c, national = true)?.yourSignees ?: signed.size} signed today.")
                Boosters.check(c, Boosters.Moment.SIGNING_DONE)
                Fans.recruitPosts(c)
                c.offseasonStep = OffseasonStep.SPRING
                SpringGame.state(c)
            }
            OffseasonStep.SPRING -> {
                finishSpring(c, springFocus ?: Focus.FUNDAMENTALS)
                c.offseasonStep = OffseasonStep.DRAFT
            }
            OffseasonStep.DRAFT -> c.offseasonStep = OffseasonStep.SUMMER
            OffseasonStep.SUMMER -> {
                Conditioning.runSummer(c)
                startNextSeason(c)
            }
        }
        // Players who just joined (signees, early enrollees, transfers, walk-ons) get their GPA now, so loading a
        // save never has to hand them out (a save must load unchanged).
        Discipline.ensure(c)
    }

    /** Staff chase the best transfers at open spots during the portal window. */
    fun portalStaffWork(c: Career) {
        val st = Recruiting.state(c)
        var guard = 0
        while (st.hoursLeft > 0 && guard++ < 20) {
            val target = Recruiting.portalPlayers(c).filter { it.committedTo == null && it.fromTeam != c.userTeamId && Recruiting.ownsPosition(c.role, it.position) }
                .filter { p -> needAt(c, p.position) > 0 || p.trueOverall >= League.userOverall(c) }
                .maxByOrNull { it.trueOverall + (it.interest[c.userTeamId] ?: 0) / 20 } ?: break
            val action = if (c.userTeamId !in target.offers) RecruitAction.OFFER else RecruitAction.CALL
            if (Recruiting.canAct(c, target, action) != null) break
            val money = if (action == RecruitAction.OFFER) Recruiting.staffNil(c, target) ?: break else null
            Recruiting.act(c, target, action, money?.second, revOfferK = money?.first)
        }
    }

    /** How many more players a position needs next season to reach the roster minimum. */
    fun needAt(c: Career, pos: Position): Int {
        val st = Recruiting.state(c)
        val turningPro = Pros.declaredJuniorIds(c)
        val gone = FifthYears.movingOn(c)
        val staying = c.roster.count { it.position == pos && FifthYears.hasYearLeft(it, gone) && it.id !in st.departing && it.id !in turningPro }
        val coming = Recruiting.incoming(c).count { it.position == pos }
        // Kickers and punters: two of each is plenty.
        val want = if (pos == Position.K || pos == Position.P) RosterGen.rosterShape[pos] ?: 2 else (RosterGen.rosterShape[pos] ?: 0) + RosterGen.startersAt(pos)
        return want - staying - coming
    }

    /** Spring practice ends the offseason: roster turnover, growth (extra for the spring focus), the draft, next season. */
    fun finishOffseason(c: Career, springFocus: Focus) {
        finishSpring(c, springFocus)
        startNextSeason(c)
    }

    /** Spring game, roster turnover and growth, then the NFL Draft (late April). */
    fun finishSpring(c: Career, springFocus: Focus) {
        val rng = Random(c.worldSeed + c.season * 37L)
        // Players who changed positions learn most of the new spot in spring ball.
        PositionChanges.springLearning(c, springFocus).take(4).forEach { c.news.add(0, it) }
        // The spring game settles the position battles (the staff run it if you didn't).
        // A spring game that cannot be played must never block the offseason: it is called off instead.
        try { SpringGame.simByStaff(c) } catch (e: Exception) { SpringGame.callOff(c) }
        SpringGame.applyBoosts(c)
        val early = advanceRoster(c, rng, springFocus)
        c.depth = TeamFactory.bestDepth(c.roster).mapValues { it.value.toMutableList() }.toMutableMap()
        SpringGame.honorBattles(c, c.depth)
        // Only early enrollees are on campus for the spring game; summer arrivals haven't shown up yet.
        val star = c.roster.filter { it.id in early }.maxByOrNull { it.overall }
        if (star != null) c.news.add(0, "Spring game: early enrollee ${star.position.label} ${star.name} (${star.overall}) turns heads.")
        Pros.runDraft(c).take(4).forEach { c.news.add(0, it) }
    }

    /** After draft night: the new season begins. */
    fun startNextSeason(c: Career) {
        // Every computer roster turns over: its signing class and transfers join, its departures leave.
        League.advance(c)
        Pros.finishDraft(c)
        // Last offseason's position changes can no longer be undone.
        c.positionMoves.clear()
        // New season, new roster: last year's film still counts, but less.
        c.userFilm = c.userFilm?.faded(0.5)
        // The committee's proposal becomes a rule (unless you vetoed it).
        RulesCommittee.enact(c)
        c.season++
        val moved = Realignment.applyDue(c)
        startSeason(c)
        c.news.addAll(0, moved)
        News.trimFeed(c)
    }

    /** Graduation, early NFL entries, portal departures, growth, then signees and transfers join. */
    /** Returns the new roster ids of high school early enrollees (they went through spring practice). */
    fun advanceRoster(c: Career, rng: Random, springFocus: Focus = Focus.FUNDAMENTALS): Set<Int> {
        val st = Recruiting.state(c)
        val leaving = mutableListOf<Player>()
        val staying = mutableListOf<Player>()
        val turningPro = Pros.declaredJuniorIds(c)
        val gone = FifthYears.movingOn(c)
        for (p in c.roster) {
            when {
                !FifthYears.hasYearLeft(p, gone) -> leaving += p
                p.id in turningPro -> leaving += p
                p.id in st.departing -> leaving += p
                else -> staying += p
            }
        }
        val dev = Staff.developmentBonus(c) + Facilities.offseasonGrowthBonus(c)
        // Mentoring rolls on its own seed so it never changes the rest of the offseason's dice.
        val mentored = Mentoring.offseasonBonus(c, Random(c.worldSeed + c.season * 53L + 7))
        val grown = staying.map {
            val extra = (if (it.position.group in springFocus.groups) (if (springFocus == Focus.FUNDAMENTALS) 1 else 3) else 0) + dev + (mentored[it.id] ?: 0) + PositionCoaches.offseasonBonus(c, it.position.group)
            val g = grow(it, rng)
            PositionChanges.shareGrowth(it, if (extra > 0) boostGrowth(g, it, extra) else g)
        }.toMutableList()
        // Signed recruits and incoming transfers.
        val newcomers = Recruiting.incoming(c)
        val earlyIds = mutableSetOf<Int>()
        val joinedPay = mutableMapOf<Int, Int>()
        for (p in newcomers) {
            val joined = p.player.copy(id = c.nextPlayerId++, devTraitRevealed = p.transfer)
            // January arrivals practice in the spring: early enrollees also get their first college winter of
            // lifting and learning the playbook; winter transfers get the spring work. Summer arrivals get neither.
            val early = Recruiting.isEarlyEnrollee(c, p)
            val focusExtra = if (joined.position.group in springFocus.groups) (if (springFocus == Focus.FUNDAMENTALS) 1 else 3) else 0
            val extra = when { early -> EARLY_ENROLLEE_GROWTH + focusExtra; p.transfer -> focusExtra; else -> 0 }
            grown += if (extra > 0) boostGrowth(joined, joined, extra) else joined
            if (early) earlyIds += joined.id
            joinedPay[joined.id] = p.userRev
        }
        // Walk-ons fill any position below the minimum.
        val prestige = c.userSeason.prestige
        var walkOns = 0
        for ((pos, count) in RosterGen.rosterShape) {
            val have = grown.count { it.position == pos }
            repeat(max(0, count - have)) {
                val talent = (RosterGen.starterTalent(prestige) - 20 + rng.nextInt(-6, 7)).coerceIn(35, 75)
                grown += RosterGen.recruit(c.nextPlayerId++, pos, talent, c.userTeam.state, rng)
                walkOns++
            }
        }
        // Preferred walk-ons bring the roster up to a normal size (about 85) where it is thin.
        while (grown.size < 85) {
            val pos = RosterGen.rosterTarget.keys.maxByOrNull { (RosterGen.rosterTarget[it]!! * 1.05) - grown.count { p -> p.position == it } } ?: break
            val talent = (RosterGen.starterTalent(prestige) - 20 + rng.nextInt(-6, 7)).coerceIn(35, 75)
            grown += RosterGen.recruit(c.nextPlayerId++, pos, talent, c.userTeam.state, rng)
            walkOns++
        }
        // 105-man limit: cut the lowest-rated extras, never below a position's minimum (and say so).
        val cuts = mutableListOf<Player>()
        while (grown.size > Recruiting.ROSTER_LIMIT) {
            val cut = grown.filter { p -> grown.count { it.position == p.position } > (RosterGen.rosterShape[p.position] ?: 0) }.minByOrNull { it.overall } ?: break
            grown.remove(cut)
            cuts += cut
        }
        if (cuts.isNotEmpty()) c.news.add(0, "Roster limit (${Recruiting.ROSTER_LIMIT}): ${cuts.size} player${if (cuts.size == 1) "" else "s"} released: " +
            cuts.take(4).joinToString { "${it.position.label} ${it.name} (${it.overall})" } + (if (cuts.size > 4) " and more." else "."))
        c.roster = grown.map { it.copy(morale = Morale.NEUTRAL, energy = 100, injuryWeeks = 0, injuryType = null, concussions = 0, knock = false, startStreak = 0) }.toMutableList()
        RevenueShare.afterRosterTurnover(c, joinedPay)
        val recruits = newcomers.count { !it.transfer }
        val transfers = newcomers.count { it.transfer }
        c.news.add(0, "${plural(leaving.size, "player")} left (graduation, the NFL, the portal). ${plural(recruits, "recruit")}, ${plural(transfers, "transfer")} and ${plural(walkOns, "walk-on")} joined.")
        if (earlyIds.isNotEmpty()) c.news.add(0, "${plural(earlyIds.size, "early enrollee")} went through spring practice and arrive ready to compete; the rest of the class reports in the summer.")
        return earlyIds.filter { id -> c.roster.any { it.id == id } }.toSet()
    }

    /** Extra overall an early enrollee gains from winter workouts and spring practice, on top of the spring focus. */
    const val EARLY_ENROLLEE_GROWTH = 2

    private fun boostGrowth(grown: Player, before: Player, extra: Int): Player {
        val room = (before.potential - grown.overall).coerceAtLeast(0)
        return grown.copy(ratings = boost(grown.ratings, grown.position, min(room, extra)))
    }

    private fun grow(p: Player, rng: Random): Player {
        val room = (p.potential - p.overall).coerceAtLeast(0)
        val base = when (p.devTrait) {
            DevTrait.NORMAL -> 3; DevTrait.FAST -> 5; DevTrait.ELITE -> 7
            DevTrait.LATE_BLOOMER -> if (p.year >= ClassYear.SO) 6 else 2
        }
        val gain = min(room, base + rng.nextInt(-1, 3))
        val r = boost(p.ratings, p.position, gain)
        return Eligibility.nextClass(p.copy(ratings = r))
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
