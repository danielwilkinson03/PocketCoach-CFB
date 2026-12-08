package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.PositionGroup
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.model.TeamInfo
import com.pocketcoach.engine.sim.GamePlanPoint
import com.pocketcoach.engine.sim.MatchupAdjustment
import com.pocketcoach.engine.sim.PlayMode
import kotlinx.serialization.Serializable

@Serializable
enum class CareerMode(val label: String, val blurb: String) {
    CAREER("Career mode", "Start as a coordinator at a small program and earn better jobs by winning."),
    PICK_ANY("Pick any job", "Choose any team and role from day one."),
}

@Serializable
enum class Difficulty(val label: String) { RELAXED("Relaxed"), NORMAL("Normal"), RUTHLESS("Ruthless"), NO_FIRING("Firing off") }

@Serializable
enum class SeasonPhase { REGULAR, CONF_CHAMP, POSTSEASON, REVIEW, OFFSEASON }

/** Offseason calendar after the season review: portal (keep, then 3 days), signing day, spring practice. */
@Serializable
enum class OffseasonStep(val label: String) { NONE("Season"), PORTAL_KEEP("Keep your players"), PORTAL("Transfer portal"), SIGNING("Signing Day"), SPRING("Spring practice"), DRAFT("NFL Draft"), SUMMER("Summer conditioning") }

@Serializable
enum class Intensity(val label: String, val load: Int, val dev: Int, val injury: Double) {
    REST("Rest", 0, 0, 0.0), LIGHT("Light", 3, 1, 0.001), NORMAL("Normal", 6, 2, 0.004), HARD("Hard", 10, 4, 0.012);

    fun next() = entries[(ordinal + 1) % entries.size]
}

@Serializable
enum class Focus(val label: String, val groups: Set<PositionGroup>) {
    PASSING("Passing game", setOf(PositionGroup.QB, PositionGroup.WR, PositionGroup.TE)),
    RUNNING("Run game", setOf(PositionGroup.RB, PositionGroup.OL, PositionGroup.TE)),
    PASS_DEFENSE("Pass defense", setOf(PositionGroup.DB, PositionGroup.LB)),
    RUN_DEFENSE("Run defense", setOf(PositionGroup.DL, PositionGroup.LB)),
    FUNDAMENTALS("Fundamentals", PositionGroup.entries.toSet()),
}

@Serializable
class TeamSeason(
    val id: String,
    var prestige: Int,
    var offense: Int = 60,
    var defense: Int = 60,
    var wins: Int = 0,
    var losses: Int = 0,
    var confWins: Int = 0,
    var confLosses: Int = 0,
    var pointsFor: Int = 0,
    var pointsAgainst: Int = 0,
    var rank: Int = 0,
    var confChampion: Boolean = false,
    /** Team overall this season (0 = derive from prestige; older saves). */
    var rating: Int = 0,
) {
    val strength get() = (offense + defense) / 2
    val record get() = "$wins-$losses"
}

@Serializable
class ScheduledGame(
    val week: Int,
    val homeId: String,
    val awayId: String,
    val conference: Boolean,
    val label: String = "",
    val neutral: Boolean = false,
    var homeScore: Int? = null,
    var awayScore: Int? = null,
    /** Stadium and city ("Rose Bowl", "Pasadena"), when known. */
    val venue: String = "",
    val city: String = "",
    /** Real calendar date (yyyy-mm-dd) of the game, when known. */
    val date: String = "",
    /** Name of an FCS opponent (the game uses a generic FCS team for them). */
    val fcsName: String = "",
    /** Named rivalry trophy/game, if any. */
    val rivalry: String = "",
) {
    val played get() = homeScore != null
    fun involves(id: String) = homeId == id || awayId == id
    fun opponentOf(id: String) = if (homeId == id) awayId else homeId
    fun winnerId(): String? = if (!played) null else if (homeScore!! > awayScore!!) homeId else awayId
}

@Serializable
class WeekPrep(
    var practice: MutableMap<PositionGroup, MutableList<Intensity>> = defaultPractice(),
    var focus: Focus = Focus.FUNDAMENTALS,
    var gamePlan: MutableSet<GamePlanPoint> = mutableSetOf(),
    var rested: MutableSet<Int> = mutableSetOf(),
    var practiceSet: Boolean = false,
    var planSet: Boolean = false,
    var depthSet: Boolean = false,
    var lockerSet: Boolean = false,
    /** This week's practice has been run (growth and injury rolls happen once a week). New in save v12, defaults off. */
    var practiceApplied: Boolean = false,
    /** MatchupAdjustment adjustments you picked for your side(s) of the ball. Only used once [matchupsSet]. New field, defaults empty. */
    var matchups: MutableSet<MatchupAdjustment> = mutableSetOf(),
    /** You chose the matchup adjustments yourself; until then the staff picks them at kickoff. Defaults off. */
    var matchupsSet: Boolean = false,
    /** Play or sit questionable and doubtful players this week (missing = the trainers decide). New in save v22. */
    var injuryCalls: MutableMap<Int, com.pocketcoach.engine.model.InjuryCall> = mutableMapOf(),
    /** Film room answers this week, one per clip in [OpponentFilm.clips] order (-1 = skipped). New in save v33, defaults empty. */
    var filmQuiz: MutableList<Int> = mutableListOf(),
) {
    companion object {
        fun defaultPractice(): MutableMap<PositionGroup, MutableList<Intensity>> =
            PositionGroup.entries.associateWith { mutableListOf(Intensity.NORMAL, Intensity.HARD, Intensity.NORMAL, Intensity.LIGHT) }.toMutableMap()
    }
}

@Serializable
class ChemistryEvent(
    val title: String,
    val body: String,
    val choices: List<ChemistryChoice>,
    val playerId: Int? = null,
    /** Happens on the bowl trip (see [BowlSeason]). */
    val bowlTrip: Boolean = false,
)

@Serializable
class ChemistryChoice(
    val label: String,
    val effect: String,
    val teamChem: Int,
    val playerMorale: Int,
    /** The player misses the bowl game. */
    val suspend: Boolean = false,
    /** Extra effect handled by [BowlSeason.afterEvent]. */
    val tag: String = "",
)

@Serializable
class Goal(
    val text: String,
    val kind: GoalKind,
    val target: Int,
    var met: Boolean? = null,
    /** Why the boss set this target (the preseason projection behind it). */
    val note: String = "",
    /** The rival for [GoalKind.BEAT_RIVAL]. */
    val opponentId: String = "",
)

@Serializable
enum class GoalKind { WINS, POINTS_FOR_PER_GAME, POINTS_AGAINST_PER_GAME, BOWL_ELIGIBLE, MAKE_PLAYOFF, CONF_WINS, BEAT_RIVAL }

@Serializable
class JobOffer(
    val teamId: String,
    val role: Role,
    val pitch: String,
    /** Salary, years and buyout terms on the table (save version 13+; filled in by [Contracts.terms] when missing). */
    var terms: ContractTerms? = null,
    /** The result of contract talks, once you've negotiated (one try per offer). */
    var talks: String = "",
    /** Save version 24+: an interview comes before the offer ([Interviews]). Older offers were firm offers. */
    var status: OfferStatus = OfferStatus.OFFERED,
    var interview: InterviewResult? = null,
    /** A school above your usual range that will only hire you after a great interview. */
    val reach: Boolean = false,
)

@Serializable
class SeasonRecord(
    val season: Int,
    val teamId: String,
    val role: Role,
    val wins: Int,
    val losses: Int,
    val finish: String,
    val goalsMet: Int,
    val goalsTotal: Int,
    /** The season's coaching grade 0-100 that feeds reputation (-1 in saves before reputation grades). */
    val grade: Int = -1,
    /** Reputation before and after this season (-1 in older saves). */
    val reputationBefore: Int = -1,
    val reputationAfter: Int = -1,
    /** Final AP-style rank (0 = unranked, or a save from before save version 19). */
    val rank: Int = 0,
    /** Won the conference title (false in saves before version 19; [finish] still says so when it was the best result). */
    val confChampion: Boolean = false,
)

@Serializable
class Settings(
    /** 0 = the real format for the season year (12 teams through 2026, 24 from 2027); or 4, 12, 24. */
    var playoffSize: Int = 12,
    var defaultMode: PlayMode = PlayMode.FULL,
    var hcCallsOffense: Boolean = true,
    var hcCallsDefense: Boolean = false,
    /**
     * Vibration, crowd/band volume and sound: phone-wide in the app's AppPrefs since December 2026. Still saved
     * (so old saves load unchanged) and used once to seed AppPrefs on the first run after that update; not read otherwise.
     */
    var vibration: Boolean = true,
    var advice: Boolean = true,
    var playSpeedFast: Boolean = false,
    /** Crowd and band volume, 0..100. */
    var crowdVolume: Int = 80,
    var bandVolume: Int = 70,
    var sound: Boolean = true,
    /** What stops "sim ahead" (save version 48+). */
    var simStopInjury: Boolean = true,
    var simStopRecruit: Boolean = true,
    var simStopBigGame: Boolean = true,
    var simStopLocker: Boolean = true,
    /** Sim ahead stops for a discipline or academic decision (save version 48+). */
    var simStopDiscipline: Boolean = true,
    /** Conference realignment over the years (save version 48+): realistic, real moves only, or off. */
    var realignment: RealignMode = RealignMode.REALISTIC,
)

/** The whole saved game. Mutable; the app bumps a version counter after changes. */
@Serializable
class Career(
    var saveVersion: Int = CURRENT_SAVE_VERSION,
    val worldSeed: Long,
    val mode: CareerMode,
    var season: Int,
    var userTeamId: String,
    var role: Role,
    val difficulty: Difficulty,
    /** Copy of the data pack's teams, so later data updates never break a save. */
    /** Conference changes (realignment) update a school's entry here. */
    var teamInfo: List<TeamInfo>,
    val conferences: List<String>,
    var teams: MutableList<TeamSeason>,
    var schedule: MutableList<ScheduledGame>,
    var week: Int = 1,
    var phase: SeasonPhase = SeasonPhase.REGULAR,
    var roster: MutableList<Player>,
    var depth: MutableMap<Position, MutableList<Int>>,
    var prep: WeekPrep = WeekPrep(),
    var chemistry: Int = 55,
    var event: ChemistryEvent? = null,
    var goals: MutableList<Goal> = mutableListOf(),
    var hotSeat: Int = 20,
    var reputation: Int = 30,
    var missedGoalSeasons: Int = 0,
    /** The boss's preseason projection of regular-season wins (0 = not set; older saves). */
    var expectedWins: Double = 0.0,
    var history: MutableList<SeasonRecord> = mutableListOf(),
    var news: MutableList<String> = mutableListOf(),
    var offers: MutableList<JobOffer> = mutableListOf(),
    var fired: Boolean = false,
    var nextPlayerId: Int = 1,
    var settings: Settings = Settings(),
    /** Team ids in the playoff, by seed. */
    var playoffSeeds: MutableList<String> = mutableListOf(),
    var champion: String? = null,
    /** The user's own coordinators/head coach skill, used for advice and AI calls. */
    var staffRating: Int = 65,
    var lastWeekSummary: MutableList<String> = mutableListOf(),
    /** Regular-season weeks (12 in saves from version 1; 13 with the real calendar and bye weeks). */
    var regularWeeks: Int = 12,
    /** Recruiting, portal and NIL for the current cycle (save version 48+). */
    var recruiting: RecruitingState? = null,
    /** Recruiting pipelines, feeder high schools and the summer camp plan (save version 48+). Built on first use. */
    var trail: TrailState = TrailState(),
    var offseasonStep: OffseasonStep = OffseasonStep.NONE,
    /** Your coaching staff (save version 48+); empty in older saves until the next season starts. */
    var staff: MutableList<Coach> = mutableListOf(),
    /** Coaches available to hire this offseason. */
    var coachPool: MutableList<Coach> = mutableListOf(),
    /** Position coaches, one per practice group (save version 13+; filled in when an older save loads). */
    var positionCoaches: MutableList<PositionCoach> = mutableListOf(),
    /** Position coaches available to hire. */
    var positionPool: MutableList<PositionCoach> = mutableListOf(),
    /** A game in progress: the setup seed and every call made so far, replayed on load. */
    var liveGame: LiveGameLog? = null,
    /** Your personal call sheet: pinned plays per situation (save version 48+). */
    var callSheet: com.pocketcoach.engine.sim.CallSheet = com.pocketcoach.engine.sim.CallSheet(),
    /** Practice plans you saved to reuse (save version 48+). */
    var practicePlans: MutableList<PracticePlan> = mutableListOf(),
    /** NFL draft board, draft history and the pro careers of former players (save version 48+). */
    var pros: ProState = ProState(),
    /** Your school's facilities and facilities fund (save version 48+); built from the data pack when missing. */
    var facilities: FacilityState? = null,
    /** News section: stories, last poll and the preview show's pick records (save version 48+). */
    var desk: NewsDesk = NewsDesk(),
    /** Your play-calling tendencies from recent games, which opponents study (save version 48+). */
    var userFilm: com.pocketcoach.engine.sim.TendencyFilm? = null,
    /** Press conferences and player storylines (save version 48+). */
    var media: MediaState = MediaState(),
    /** Rivalry series, trophies, win streaks and program history (save version 8+; built from the data pack on first use). */
    var legacy: LegacyState = LegacyState(),
    /** Plays drawn in the play editor (save version 48+). */
    var customPlays: com.pocketcoach.engine.sim.CustomPlaybook = com.pocketcoach.engine.sim.CustomPlaybook(),
    /** Plays the user starred to keep (save version 48+), newest first. */
    var savedHighlights: MutableList<com.pocketcoach.engine.sim.Clip> = mutableListOf(),
    /** The national Top 5 plays of the latest week, best first. */
    var topPlays: MutableList<com.pocketcoach.engine.sim.Clip> = mutableListOf(),
    var topPlaysLabel: String = "",
    /** Awards, record books, Rings of Honor and the Hall of Fame (save version 48+). */
    var honors: HonorsState = HonorsState(),
    /** The rulebook games are played under, the rules committee's proposal and past changes. Older saves: the real 2026 rules. */
    var rulebook: Rulebook = Rulebook(),
    /** Your contract, career earnings and any extension on the table (save version 13+; built on first use). */
    var contracts: ContractState = ContractState(),
    /** Homecoming, color-out and pregame-show picks for this season (save version 48+). */
    var atmosphere: AtmosphereState = AtmosphereState(),
    /** Every computer team's roster, signing class and head coach (save version 48+); built from the data pack when empty. */
    var league: LeagueState = LeagueState(),
    /** Weekly 0-100 film grades for your players (save version 48+); starts empty. */
    var film: FilmRoom = FilmRoom(),
    /** The season you announced as your last (0 = none). Save version 19+. */
    var farewellSeason: Int = 0,
    /** Moments from the farewell tour, for the yearbook. */
    var farewellNotes: MutableList<String> = mutableListOf(),
    /** Set when you retire: the career is over and this save lives in the Retired section. */
    var retired: Yearbook? = null,
    /** Your hate-week approach for this week's rivalry game (save version 48+). */
    var rivalryWeek: RivalryWeekState = RivalryWeekState(),
    /** Your coaching tree: assistants who worked under you, their branches and your mentors (save version 48+). */
    var tree: CoachingTreeState = CoachingTreeState(),
    /** Discipline cases, suspensions and academics (save version 48+). */
    var discipline: DisciplineState = DisciplineState(),
    /** Team captains voted in before each season (save version 48+); the vote is held on first use. */
    var captains: CaptainState = CaptainState(),
    /** The playoff selection committee's weekly rankings this season (save version 48+). */
    var committee: CommitteeState = CommitteeState(),
    /** Mentors you picked for freshmen: freshman id to veteran id (save version 48+). The staff pairs everyone else. */
    var mentorPicks: MutableMap<Int, Int> = mutableMapOf(),
    /** Fan reactions feed and fan mood meter (save version 48+). */
    var fans: FanState = FanState(),
    /** Non-conference games signed for future seasons, real and your own (save version 48+). */
    var future: FutureState = FutureState(),
    /** Every game you've coached, for your coach profile (save version 31+; starts with the season in progress). */
    var coachLog: CoachLog = CoachLog(),
    /** Every computer school's head coach: personalities, careers and feuds with you (save version 32+; built on first use). */
    var coaches: CoachLeagueState = CoachLeagueState(),
    /** Revenue-share pay for your roster (save version 34+; built from the roster on first use). */
    var payroll: PayrollState = PayrollState(),
    /** Post-game report cards: grades for both sidelines' coaches and your key calls (save version 48+). */
    var grades: GradeBook = GradeBook(),
    /** Summer strength and conditioning plan per position group and last summer's results (save version 48+). */
    var summer: SummerState = SummerState(),
    /** This offseason's spring game and its position battles (save version 48+); last spring's winners start next season. */
    var spring: SpringGameState? = null,
    /** How hard each position group rotates in your games (save version 48+); missing groups use the staff's default. */
    var rotation: MutableMap<com.pocketcoach.engine.model.Position, com.pocketcoach.engine.sim.RotationPlan> = mutableMapOf(),
    /** Which uniform sets you wore in recent games (save version 48+). */
    var uniforms: UniformState = UniformState(),
    /** Your school's athletic director and your relationship with them (save version 41+; created on first use). */
    var ad: AdState? = null,
    /** Ticket office: season tickets, price and each home game's crowd (save version 48+). */
    var tickets: TicketState = TicketState(),
    /** Yearbook pages for every season and the season's signature play so far (save version 48+). */
    var yearbook: YearbookState = YearbookState(),
    /** Offseason position changes (save version 48+), kept so this offseason's moves can be undone. */
    var positionMoves: MutableList<PositionMove> = mutableListOf(),
    /** Bowl season: opt-outs, bowl practices and the bowl trip (save version 48+). */
    var bowl: BowlState? = null,
    /** Conference realignment: moves announced, done and vetoed (save version 48+). */
    var realignment: RealignmentState = RealignmentState(),
) {
    val confChampWeek get() = regularWeeks + 1
    val firstPostseasonWeek get() = regularWeeks + 2

    fun info(id: String): TeamInfo = teamInfo.firstOrNull { it.id == id } ?: FCS_TEAM
    fun ts(id: String): TeamSeason? = teams.firstOrNull { it.id == id }
    val userTeam get() = info(userTeamId)
    val userSeason get() = ts(userTeamId)!!

    fun gamesFor(id: String) = schedule.filter { it.involves(id) }.sortedBy { it.week }
    fun userGameThisWeek(): ScheduledGame? = schedule.firstOrNull { it.week == week && it.involves(userTeamId) && !it.played }

    companion object {
        const val CURRENT_SAVE_VERSION = 48
        /** Most starred highlights kept; the oldest drop off. */
        const val MAX_SAVED_HIGHLIGHTS = 40
        val FCS_TEAM = TeamInfo("fcs", "FCS Opponent", "Visitors", "FCS", "FCS", "#5A6274", "#C8D0E6", "", 8)
    }
}

/** A game in progress, saved so closing the app mid-game loses nothing. Rebuilt with [com.pocketcoach.engine.sim.GameSim.replay]. */
@Serializable
class LiveGameLog(
    val season: Int,
    val week: Int,
    val mode: com.pocketcoach.engine.sim.PlayMode,
    val hcOffense: Boolean,
    val hcDefense: Boolean,
    val actions: MutableList<com.pocketcoach.engine.sim.GameAction> = mutableListOf(),
    /** Computer coaches learn your tendencies. False for games started before save version 5, so they replay unchanged. */
    val scouting: Boolean = false,
    /**
     * Which version of the game-sim rules recorded these inputs ([com.pocketcoach.engine.sim.GameSim.RULES_VERSION]).
     * A rules change (like the realism rebalance) makes old inputs replay into a different game, so an
     * unfinished game from older rules is set aside and that week's game starts fresh. Old saves read as 1.
     */
    val rules: Int = 1,
    /** The custom playbook as it was at kickoff, so editing plays later never changes a saved game's replay. */
    val playbook: com.pocketcoach.engine.sim.CustomPlaybook? = null,
    /** Games started in save version 11+ draw plays with their own dice; older games replay the old way. */
    val separateAnimRng: Boolean = false,
    /**
     * Which version of the team-building rules (rosters, game-day energy) the game started with
     * ([com.pocketcoach.engine.season.SeasonEngine.TEAM_RULES]). Older games are set aside like a rules change. Old saves read as 1.
     */
    val teams: Int = 1,
    /** Your uniform set for this game (index into the school's sets; -1 = the usual one). Save version 40+. */
    val uniform: Int = -1,
    /** The rulebook at kickoff, so a rule change can never alter a saved game's replay. Null in older saves: the real 2026 rules. */
    val gameRules: com.pocketcoach.engine.sim.GameRules? = null,
    /** Games started in save version 42+ size the crowd from ticket sales; older games replay with the old crowd. */
    val gate: Boolean = false,
)
