package com.pocketcoach.engine.exhibition

import com.pocketcoach.engine.model.UniformMatchup
import com.pocketcoach.engine.model.Uniforms

import com.pocketcoach.engine.model.DataPack
import com.pocketcoach.engine.model.TeamInfo
import com.pocketcoach.engine.sim.GameAction
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.GameStart
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.random.Random

/** Where a standalone game is played, from the user's side. */
@Serializable
enum class Venue(val label: String) { HOME("Home"), AWAY("Away"), NEUTRAL("Neutral site") }

/** Which matchup a scenario suggests when it opens (the player can change both teams). */
@Serializable
enum class Matchup { EVEN, UNDERDOG }

/**
 * A standalone game outside any career: two teams the player picks, played as head coach.
 * [scenarioId] starts from a scenario's situation instead of the opening kickoff.
 */
@Serializable
data class ExhibitionConfig(
    val userTeamId: String,
    val opponentId: String,
    val venue: Venue = Venue.HOME,
    val callsOffense: Boolean = true,
    val callsDefense: Boolean = true,
    val mode: PlayMode = PlayMode.FULL,
    val seed: Long = 1L,
    val scenarioId: String? = null,
    /** A Historic Moment (see [Historic]): teams, side and situation all come from the real game. */
    val historicId: String? = null,
    /** Started as the daily moment for this day (days since 1970); -1 otherwise. Only the first try of a day counts. */
    val daily: Long = -1,
    /** Your uniform set (index into your school's sets; -1 = the usual one). */
    val uniform: Int = -1,
    /** The opponent's set as shown on the setup screen (-1 = chosen at kickoff). */
    val opponentUniform: Int = -1,
)

/** An exhibition in progress (setup + every input), rebuilt with [GameSim.replay] like a career game. */
@Serializable
data class ExhibitionLive(
    val config: ExhibitionConfig,
    val actions: MutableList<GameAction> = mutableListOf(),
    /** Game-sim rules that recorded [actions]; a game from older rules can't be replayed exactly, so it is dropped. */
    val rules: Int = com.pocketcoach.engine.sim.GameSim.RULES_VERSION,
)

/** Everything kept for standalone play, in its own file so it never touches a career save. */
@Serializable
data class ExhibitionSave(
    val version: Int = 1,
    var live: ExhibitionLive? = null,
    /** Scenario id -> times beaten. */
    val scenarioWins: MutableMap<String, Int> = mutableMapOf(),
    /** Scenario id -> times tried. */
    val scenarioTries: MutableMap<String, Int> = mutableMapOf(),
    var lastUserTeamId: String? = null,
    var lastOpponentId: String? = null,
    /** Historic moment id -> times won / tried. */
    val historicWins: MutableMap<String, Int> = mutableMapOf(),
    val historicTries: MutableMap<String, Int> = mutableMapOf(),
    /** Daily moment: the last day played (days since 1970), whether it was won, and the winning streak. */
    var dailyLastDay: Long = -1,
    var dailyLastWon: Boolean = false,
    var dailyStreak: Int = 0,
    var dailyBestStreak: Int = 0,
    /** Call grades over all graded snaps: great, good, risky, costly. */
    val gradeCounts: MutableMap<String, Int> = mutableMapOf(),
)

/**
 * A late-game challenge. Scores and field position are from the user's side; [ballOn] is yards from the
 * offense's own goal line (so 25 = own 25 when the user has the ball, or the opponent's own 25 when they do).
 * Scenarios are situations only: no school is named, the player picks the teams.
 */
data class Scenario(
    val id: String,
    val title: String,
    val situation: String,
    val goal: String,
    val difficulty: Int,
    val venue: Venue,
    val matchup: Matchup,
    val userHasBall: Boolean,
    val quarter: Int,
    val clock: Int,
    val userScore: Int,
    val oppScore: Int,
    val ballOn: Int,
    val down: Int = 1,
    val distance: Int = 10,
    val userTimeouts: Int = 3,
    val oppTimeouts: Int = 3,
    val overtime: Boolean = false,
) {
    val difficultyLabel get() = when (difficulty) { 1 -> "Rookie"; 2 -> "Pro"; 3 -> "All-American"; else -> com.pocketcoach.engine.season.Award.HEISMAN.short }

    /** Where the ball is, in plain words. */
    val spotText: String get() = when {
        overtime -> "Overtime, ball at the opponent's 25"
        ballOn == 50 -> "Ball at midfield"
        userHasBall && ballOn < 50 -> "Ball at your own $ballOn"
        userHasBall -> "Ball at their ${100 - ballOn}"
        ballOn < 50 -> "They have it at their own $ballOn"
        else -> "They have it at your ${100 - ballOn}"
    }
}

object Exhibition {
    val scenarios: List<Scenario> = listOf(
        Scenario(
            "two_minute", "Two-minute drill",
            "Down 6 on the road with 1:30 left and one timeout. 75 yards to go.",
            "Score a touchdown and win.", 2, Venue.AWAY, Matchup.EVEN,
            userHasBall = true, quarter = 4, clock = 90, userScore = 21, oppScore = 27, ballOn = 25, userTimeouts = 1, oppTimeouts = 2,
        ),
        Scenario(
            "goal_line_stand", "Goal-line stand",
            "Up 4 with 58 seconds left. They have 1st and goal at your 6.",
            "Keep them out of the end zone and win.", 2, Venue.HOME, Matchup.EVEN,
            userHasBall = false, quarter = 4, clock = 58, userScore = 24, oppScore = 20, ballOn = 94, distance = 6, userTimeouts = 1, oppTimeouts = 2,
        ),
        Scenario(
            "fourth_and_season", "Fourth and the season",
            "Down 3, 4th and 3 at their 36 with 41 seconds left and no timeouts. Kick a 53-yarder or go for it?",
            "Win the game.", 3, Venue.AWAY, Matchup.EVEN,
            userHasBall = true, quarter = 4, clock = 41, userScore = 17, oppScore = 20, ballOn = 64, down = 4, distance = 3, userTimeouts = 0, oppTimeouts = 1,
        ),
        Scenario(
            "comeback", "The comeback",
            "Down 17 at home going into the 4th quarter. You get the ball at your 25.",
            "Erase a 17-point deficit and win.", 3, Venue.HOME, Matchup.EVEN,
            userHasBall = true, quarter = 4, clock = 900, userScore = 10, oppScore = 27, ballOn = 25,
        ),
        Scenario(
            "ice_it", "Ice it",
            "Up 3 on the road, 4:10 left, ball at your 28. They have all three timeouts.",
            "Keep the ball, burn the clock and win.", 2, Venue.AWAY, Matchup.EVEN,
            userHasBall = true, quarter = 4, clock = 250, userScore = 27, oppScore = 24, ballOn = 28, userTimeouts = 2, oppTimeouts = 3,
        ),
        Scenario(
            "hail_mary", "Last gasp",
            "Down 5 with 9 seconds left at your own 45. No timeouts. Only a touchdown wins it.",
            "Score a touchdown on the last play.", 4, Venue.AWAY, Matchup.EVEN,
            userHasBall = true, quarter = 4, clock = 9, userScore = 28, oppScore = 33, ballOn = 45, userTimeouts = 0, oppTimeouts = 1,
        ),
        Scenario(
            "defend_lead", "Hold the lead",
            "Up 3 in a loud road stadium against a better team. They get the ball at their 35 with 2:40 left and all three timeouts. You have none.",
            "A field goal sends it to overtime and a touchdown beats you. Win the game.", 3, Venue.AWAY, Matchup.UNDERDOG,
            userHasBall = false, quarter = 4, clock = 160, userScore = 27, oppScore = 24, ballOn = 35, userTimeouts = 0, oppTimeouts = 3,
        ),
        Scenario(
            "red_zone", "Red zone, last shot",
            "Down 4, 2nd and goal at their 7 with 24 seconds left and one timeout.",
            "Punch it in and win.", 2, Venue.HOME, Matchup.EVEN,
            userHasBall = true, quarter = 4, clock = 24, userScore = 20, oppScore = 24, ballOn = 93, down = 2, distance = 7, userTimeouts = 1, oppTimeouts = 1,
        ),
        Scenario(
            "overtime", "Overtime thriller",
            "Tied 24-24 after regulation on the road. You get the ball first at their 25.",
            "Win in overtime.", 2, Venue.AWAY, Matchup.EVEN,
            userHasBall = true, quarter = 4, clock = 0, userScore = 24, oppScore = 24, ballOn = 75, overtime = true,
        ),
        Scenario(
            "upset", "Giant killer",
            "Tied 17-17 on the road against a much better team. 6:00 left, ball at your 20.",
            "Pull off the upset.", 3, Venue.AWAY, Matchup.UNDERDOG,
            userHasBall = true, quarter = 4, clock = 360, userScore = 17, oppScore = 17, ballOn = 20, userTimeouts = 3, oppTimeouts = 3,
        ),
    )

    fun scenario(id: String?): Scenario? = scenarios.firstOrNull { it.id == id }

    /** Build the game for a standalone matchup. Both teams use their real ratings and rosters from the data pack. */
    fun setup(pack: DataPack, cfg: ExhibitionConfig): GameSetup {
        Historic.game(cfg.historicId)?.let { return Historic.setup(pack, it, cfg.seed) }
        val me = pack.teams.first { it.id == cfg.userTeamId }
        val opp = pack.teams.first { it.id == cfg.opponentId }
        val userHome = cfg.venue != Venue.AWAY
        val meTeam = TeamFactory.aiTeam(me, cfg.seed, pack.season, idBase = 600_000)
        val oppTeam = TeamFactory.aiTeam(opp, cfg.seed, pack.season, idBase = 700_000)
        val userSide = if (userHome) TeamSide.HOME else TeamSide.AWAY
        val sc = scenario(cfg.scenarioId)
        return GameSetup(
            home = if (userHome) meTeam else oppTeam,
            away = if (userHome) oppTeam else meTeam,
            userSide = userSide,
            userCallsOffense = if (sc != null) true else cfg.callsOffense,
            userCallsDefense = if (sc != null) true else cfg.callsDefense,
            userBigDecisions = true,
            mode = if (sc != null) PlayMode.FULL else cfg.mode,
            seed = cfg.seed,
            neutralSite = cfg.venue == Venue.NEUTRAL,
            adviceQuality = TeamFactory.coachRating(me.prestige, cfg.seed),
            start = sc?.let { startFor(it, userSide) },
            scouting = true,
            uniforms = uniformsFor(me, opp, userHome, cfg),
            injuries = sc == null,
        )
    }

    /** Both looks for an exhibition: the home team picks first and the visitors never clash. */
    fun uniformsFor(me: TeamInfo, opp: TeamInfo, userHome: Boolean, cfg: ExhibitionConfig): UniformMatchup {
        val mine = Uniforms.forTeam(me).getOrNull(cfg.uniform)
        val theirs = Uniforms.forTeam(opp).getOrNull(cfg.opponentUniform)
        return if (userHome) {
            val h = mine ?: Uniforms.forTeam(me)[0]
            UniformMatchup(h, Uniforms.replyToHome(opp, h, theirs))
        } else {
            val h = theirs ?: Uniforms.homePick(opp, cfg.seed)
            UniformMatchup(h, Uniforms.replyToHome(me, h, mine))
        }
    }

    fun startFor(sc: Scenario, userSide: TeamSide): GameStart {
        val opp = userSide.other()
        fun bySide(user: Int, other: Int) = if (userSide == TeamSide.HOME) user to other else other to user
        val (hs, aws) = bySide(sc.userScore, sc.oppScore)
        val (ht, at) = bySide(sc.userTimeouts, sc.oppTimeouts)
        return GameStart(
            quarter = sc.quarter, clock = sc.clock, homeScore = hs, awayScore = aws,
            possession = if (sc.userHasBall) userSide else opp,
            ballOn = sc.ballOn, down = sc.down, distance = sc.distance,
            homeTimeouts = ht, awayTimeouts = at, overtime = sc.overtime,
        )
    }

    fun start(pack: DataPack, cfg: ExhibitionConfig): GameSim = GameSim(setup(pack, cfg))

    fun resume(pack: DataPack, live: ExhibitionLive): GameSim? =
        if (live.rules != GameSim.RULES_VERSION) null else runCatching { GameSim.replay(setup(pack, live.config), live.actions) }.getOrNull()

    /** Record a finished daily moment: the streak grows on a win the day after the last one, otherwise restarts. */
    fun recordDaily(save: ExhibitionSave, epochDay: Long, won: Boolean) {
        // Only a new day counts: a phone clock set back (or a replay of an earlier day) never adds to the streak.
        if (save.dailyLastDay >= 0 && epochDay <= save.dailyLastDay) return
        save.dailyStreak = if (!won) 0 else if (save.dailyLastDay == epochDay - 1 && save.dailyLastWon) save.dailyStreak + 1 else 1
        save.dailyBestStreak = maxOf(save.dailyBestStreak, save.dailyStreak)
        save.dailyLastDay = epochDay
        save.dailyLastWon = won
    }

    /** True if the user won (a scenario counts as beaten). */
    fun userWon(sim: GameSim): Boolean = sim.isOver && sim.score(sim.userSide) > sim.score(sim.userSide.other())

    /**
     * A matchup for a scenario or the Random button: two good teams within a few points of each other,
     * or for [Matchup.UNDERDOG] the user's team about 8-14 points worse than a top team.
     */
    fun suggestMatchup(pack: DataPack, matchup: Matchup, seed: Long): Pair<TeamInfo, TeamInfo> {
        val rng = Random(seed)
        val byRating = pack.teams.sortedByDescending { it.overall }
        return when (matchup) {
            Matchup.EVEN -> {
                val a = byRating.take(40).random(rng)
                val b = byRating.filter { it.id != a.id && abs(it.overall - a.overall) <= 3 }.randomOrNull(rng)
                    ?: byRating.first { it.id != a.id }
                a to b
            }
            Matchup.UNDERDOG -> {
                val fav = byRating.take(15).random(rng)
                val dog = byRating.filter { fav.overall - it.overall in 8..14 }.randomOrNull(rng)
                    ?: byRating.last()
                dog to fav
            }
        }
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    fun encode(s: ExhibitionSave): String = json.encodeToString(ExhibitionSave.serializer(), s)
    fun decode(text: String): ExhibitionSave = json.decodeFromString(ExhibitionSave.serializer(), text)
}
