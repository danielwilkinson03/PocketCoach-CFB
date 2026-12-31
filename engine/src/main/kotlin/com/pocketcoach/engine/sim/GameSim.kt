package com.pocketcoach.engine.sim

import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Side
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

enum class PlayMode(val label: String, val blurb: String) {
    FULL("Full game", "Call every snap for your side. About 20 to 30 minutes."),
    KEY_MOMENTS("Key moments", "The sim plays routine drives. You take over when it matters. About 10 minutes."),
    QUICK_SIM("Quick sim", "Instant result with a box score."),
}

enum class FourthDownChoice(val label: String) {
    GO("Go for it"), PUNT("Punt"), FIELD_GOAL("Kick field goal"),
    // New choices go at the end: saved games store the position.
    FAKE_PUNT("Fake punt"), FAKE_FIELD_GOAL("Fake field goal"),
    POOCH_PUNT("Pooch punt"), COFFIN_CORNER("Coffin-corner punt");

    val isFake get() = this == FAKE_PUNT || this == FAKE_FIELD_GOAL
    /** Any kind of real punt. */
    val isPunt get() = this == PUNT || this == POOCH_PUNT || this == COFFIN_CORNER
    val puntKind get() = when (this) { POOCH_PUNT -> PuntKind.POOCH; COFFIN_CORNER -> PuntKind.COFFIN_CORNER; else -> PuntKind.NORMAL }
}
enum class PatChoice(val label: String) { KICK("Kick extra point"), TWO("Go for two") }

enum class GameEvent { FALSE_START, CROWD_SURGE, TOUCHDOWN, FIELD_GOAL, FIELD_GOAL_MISSED, TURNOVER, FIRST_DOWN, SACK, BIG_PLAY, BIG_HIT, SAFETY, PUNT, KICKOFF, END_QUARTER, HALFTIME, GAME_OVER, PENALTY, INCOMPLETE, TIMEOUT, TWO_POINT_GOOD, PAT_GOOD, PAT_MISSED, WEATHER, INJURY, REVIEW, OVERTURNED }

/** Who has the ball. */
enum class TeamSide { HOME, AWAY; fun other() = if (this == HOME) AWAY else HOME }

data class GameSetup(
    val home: GameTeam,
    val away: GameTeam,
    /** Null when the user isn't in this game (not used in a played game). */
    val userSide: TeamSide,
    val userCallsOffense: Boolean,
    val userCallsDefense: Boolean,
    /** Head coach owns 4th downs, two-point tries and timeouts. */
    val userBigDecisions: Boolean,
    val mode: PlayMode,
    val seed: Long,
    val neutralSite: Boolean = false,
    /** Head coach rating used for advice to a coordinator, or coordinator rating advising a head coach. */
    val adviceQuality: Int = 70,
    /** How often the computer head coach takes the OC's 4th-down suggestion (percent). */
    val ocTrust: Int = 60,
    /** Weather and setting for this game. */
    val conditions: GameConditions = GameConditions(),
    /** The home crowd before kickoff (stadium pulse). */
    val crowd: CrowdSetup = CrowdSetup(),
    /**
     * The computer coaches study the user's calls and adjust (and bring film from earlier games).
     * Off for games started before this existed, so a saved game in progress replays exactly as it was played.
     */
    val scouting: Boolean = false,
    /** The user's tendencies from earlier games this season, as the opponent's film room sees them. */
    val userFilm: TendencyFilm? = null,
    /** Plays the user drew in the play editor, callable by id like playbook plays. */
    val customPlays: CustomPlaybook = CustomPlaybook(),
    /**
     * Movement dice separate from the game's dice, reseeded per play. Then drawing a play never changes the game,
     * so every snap can be recorded for instant replay. False only for games saved mid-game before this existed.
     */
    val separateAnimRng: Boolean = true,
    /** Record the dots of every scrimmage play (for replays and highlights), not just the ones shown live. */
    val recordAnims: Boolean = true,
    /** With [recordAnims]: record the dots of only this play (by play-by-play index), or -1 for all. */
    val animateOnly: Int = -1,
    /** Start from a game situation instead of the opening kickoff (scenario challenges). */
    val start: GameStart? = null,
    /** What each team wears (looks only; never changes a play). Null = each school's usual home and road sets. */
    val uniforms: com.pocketcoach.engine.model.UniformMatchup? = null,
    /** Players can get hurt during the game (see [GameSim.injuries]). Off for scenarios, lessons and old saved games. */
    val injuries: Boolean = false,
    /** The rulebook this game is played under (a career's rules committee can change it; default: the real 2026 rules). */
    val rules: GameRules = GameRules(),
)

/**
 * A player hurt during a game. [weeks] is how long he will be out afterwards (0 = a knock he shakes off).
 * The sideline decides on him at play [decideAt]: back in ([comesBack]) or done for the day.
 */
class GameInjury(
    val playerId: Int,
    val side: TeamSide,
    val type: com.pocketcoach.engine.model.InjuryType,
    val weeks: Int,
    /** Play-by-play index of the play he got hurt on. */
    val playIndex: Int,
    val decideAt: Int,
    val comesBack: Boolean,
) {
    /** The decision has been made (and announced). True from the start when he is out for the game right away. */
    var settled: Boolean = false
    /** He came back into the game. */
    var returned: Boolean = false
    /** What the sideline says now: "Questionable to return", "Out for the game", "Returned". */
    val statusText: String get() = when {
        returned -> "Returned"
        !settled -> if (weeks == 0) "Being looked at" else "Questionable to return"
        type == com.pocketcoach.engine.model.InjuryType.CONCUSSION -> "Out (concussion protocol)"
        else -> "Out for the game"
    }
}

/**
 * A game situation to start from: score, clock, ball and timeouts.
 * [ballOn] is yards from the offense's own goal line. [overtime] starts at the first overtime period instead.
 */
@kotlinx.serialization.Serializable
data class GameStart(
    val quarter: Int,
    val clock: Int,
    val homeScore: Int,
    val awayScore: Int,
    val possession: TeamSide,
    val ballOn: Int,
    val down: Int = 1,
    val distance: Int = 10,
    val homeTimeouts: Int = 3,
    val awayTimeouts: Int = 3,
    val overtime: Boolean = false,
    /** In overtime: the other team already had its possession this period (scores already include it). */
    val otSecond: Boolean = false,
    /** The game clock is running at the start (no timeout or incompletion just stopped it). */
    val clockRunning: Boolean = false,
    /** Start at the try after a touchdown by [possession] (kick or go for two), instead of a scrimmage down. */
    val pat: Boolean = false,
    /** Who gets the second-half kickoff (null: the team without the ball, as in a first-half scenario). */
    val secondHalfReceiver: TeamSide? = null,
)

/** What a [CallMoment] decided. */
enum class MomentKind { SNAP, FOURTH, TRY }

/**
 * One call a team made at a moment that can swing the game: a 3rd or 4th down snap, a two-minute snap, a 4th-down
 * decision or a two-point decision. Kept (reading the game, never rolling dice) so the post-game report card can
 * replay the moment with every other choice ([com.pocketcoach.engine.exhibition.CallGrader.gradeMoment]).
 */
class CallMoment(
    val kind: MomentKind,
    /** The team that made the call. */
    val side: TeamSide,
    /** A [MomentKind.SNAP] play call: offense (true) or defense (false). Decisions are always the offense's. */
    val offense: Boolean,
    /** The situation, to start what-if games from (the clock already run down to the snap). */
    val start: GameStart,
    /** Play id ([MomentKind.SNAP]), [FourthDownChoice] name or [PatChoice] name. */
    val call: String,
    val flipped: Boolean,
    /** The user made this call (false: a computer coach did, for either team). */
    val byUser: Boolean,
    /** "Q4 1:12 · 3rd & 6 at ORE 35" */
    val situation: String,
    /** Play-by-play index of the snap that followed. */
    val playIndex: Int,
)

/** One input to a game, recorded so a game in progress can be saved and rebuilt. */
@kotlinx.serialization.Serializable
data class GameAction(val kind: Int, val id: String = "", val elapsed: Int = 0, val flag: Boolean = false, val n: Int = 0) {
    companion object {
        const val OFF = 1; const val DEF = 2; const val FOURTH = 3; const val PAT = 4; const val TIMEOUT = 5
        const val EXPIRE = 6; const val DELAY = 7; const val SIM = 8; const val END = 9; const val HALF = 10; const val MODE = 11
        const val SILENT = 12
        const val KICK = 13
        /** The user's field goal on 1st to 3rd down (see [GameSim.kickFieldGoalEarly]). */
        const val EARLY_FG = 14
        const val KNEEL = 15; const val SPIKE = 16; const val BLEED = 17
        /** In-game depth chart change: [id] is "POS:id,id,..." (the whole new order at that position). */
        const val DEPTH = 18
        /** Who plays: [id] is the side (OFFENSE/DEFENSE), [n] the [SubMode]. */
        const val SUBS = 19
        /** Let the play clock run to :03, then timeout; take a delay of game on purpose; fake spike. */
        const val LATE_TO = 20; const val BURN_DELAY = 21; const val FAKE_SPIKE = 22
        /** A coordinator asks the computer head coach for a timeout (see [GameSim.askForTimeout]). */
        const val ASK_TIMEOUT = 23
        /** Special teams (numbers kept apart from other features): the return call ([n] = [ReturnCall]), icing ([flag]). */
        const val RETURN = 40; const val ICE = 41
        /** Hard count on the user's next snap ([flag] on/off); a hard count bluff, then [n] = [HardCountThen]. */
        const val HARD_COUNT = 70; const val HARD_COUNT_THEN = 71
        /** The user's side lines up in its called play ([id], [flag] = flipped, [n] = tempo), before any changes at the line. */
        const val LINEUP = 30
        /** Hot routes or defensive changes made at the line, just before the snap ([id] = [PreSnap.encodeOffense] / [PreSnap.encodeDefense]). */
        const val PRESNAP = 31
        /** Rotation for one position group: [id] is the position, [n] the [RotationPlan]. */
        const val ROTATION = 35
        /** The user's head coach challenge of the last play: [n] is that snap's number (see [GameSim.challenge]). */
        const val CHALLENGE = 60
    }
}

/** What the game needs next from the screen. */
sealed interface Pending {
    /** [noise]: crowd noise against your offense, 0..1.15 (the screen shakes and the headset crackles when it's loud). */
    data class OffenseCall(val look: DefLook, val picture: List<Triple<String, Boolean, Pt>>, val advice: String?, val noise: Float = 0f) : Pending
    /**
     * [personnel]: who the offense sent out. [match]: the package your staff would send to match it.
     * [locked]: the offense is going no-huddle with the same players, so there's no time to sub: you stay in this package.
     */
    data class DefenseCall(
        val formation: Formation, val picture: List<Triple<String, Boolean, Pt>>, val advice: String?, val flipped: Boolean = false,
        val personnel: Personnel = Personnel.ELEVEN, val match: DefPackage = DefPackage.NICKEL, val locked: DefPackage? = null,
    ) : Pending
    /** [suggestOnly]: you are the OC; the head coach decides, but listens to you (more as your reputation grows). */
    data class FourthDown(val fieldGoalDistance: Int, val advice: String, val suggestOnly: Boolean = false) : Pending
    data class Pat(val advice: String) : Pending
    /** Head coach picks the kickoff: deep, squib or onside. */
    data class Kickoff(val advice: String) : Pending
    /** Head coach sets the punt return: a return side, fair catch (punt safe) or an all-out block. */
    data class PuntReturn(val advice: String) : Pending
    /** Head coach sets the kickoff return: a return side, fair catch (ball at the touchback spot) or the hands team. */
    data class KickReturn(val advice: String) : Pending
    /** The other team lines up for a big field goal: call timeout to ice the kicker, or let him kick. */
    data class IceKicker(val distance: Int, val chance: Double, val advice: String) : Pending
    /** Nothing for the user: call [GameSim.simNext]. */
    data object Auto : Pending
    data object Over : Pending
}

data class SnapOutcome(
    val text: String,
    val anim: PlayAnim?,
    val events: Set<GameEvent>,
    /** Field position before the play, from the offense's goal, for drawing [anim]. */
    val ballOnBefore: Int,
    val offenseBefore: TeamSide,
    val userWasInvolved: Boolean,
    /**
     * True when the input did nothing because the game wasn't waiting for it (a double tap, a call for the wrong
     * side, anything after the final whistle). Nothing was recorded; ask [GameSim.pending] again.
     */
    val ignored: Boolean = false,
    /** The replay booth or a coach's challenge reviewed this snap. */
    val review: ReviewNote? = null,
)

class StatLine {
    var passAtt = 0; var passComp = 0; var passYds = 0; var passTd = 0; var ints = 0
    var rushAtt = 0; var rushYds = 0; var rushTd = 0
    var rec = 0; var recYds = 0; var recTd = 0
    var tackles = 0; var sacks = 0; var defInts = 0
}

class TeamStats {
    var firstDowns = 0; var passYds = 0; var rushYds = 0; var turnovers = 0; var plays = 0; var sacks = 0
    var thirdAtt = 0; var thirdConv = 0; var fourthAtt = 0; var fourthConv = 0
    var penalties = 0; var penaltyYds = 0
    var passAtt = 0; var passComp = 0; var rushAtt = 0
    val totalYds get() = passYds + rushYds
}

/**
 * One football game: clock, downs, scoring, kicking, overtime and who calls what.
 * The screen asks [pending] what is needed, then submits calls; AI-controlled snaps go through [simNext].
 */
class GameSim(val setup: GameSetup) {
    object Replay {
        /** Rebuild a game from its setup and recorded inputs. Same seed + same inputs = the same game. */
        fun replay(setup: GameSetup, actions: List<GameAction>): GameSim {
            val g = GameSim(setup)
            // A challenge is settled during the snap it challenges, so the game needs to know about it beforehand.
            actions.filter { it.kind == GameAction.CHALLENGE }.forEach { g.challengedSnaps += it.n }
            for (a in actions) {
                g.pending()
                when (a.kind) {
                    GameAction.OFF -> g.submitOffense(a.id, a.flag, Tempo.entries[a.n % 10], a.elapsed, Sideline.entries[a.n / 10])
                    GameAction.DEF -> g.submitDefense(a.id, a.elapsed, if (a.n > 0) DefPackage.entries.getOrNull(a.n - 1) else null)
                    GameAction.FOURTH -> g.decideFourth(FourthDownChoice.entries[a.n])
                    GameAction.PAT -> g.decidePat(PatChoice.entries[a.n])
                    GameAction.TIMEOUT -> g.callTimeout(TeamSide.entries[a.n])
                    GameAction.EXPIRE -> g.expireClock()
                    GameAction.DELAY -> g.delayOfGame()
                    GameAction.SIM -> g.simNext(a.flag)
                    GameAction.END -> g.simToEnd()
                    GameAction.HALF -> {
                        // Old ids are "PLAN,..." then, after matchups, ",MATCHUPS,M,..."; after speeches ";speech;fix;off;def".
                        val head = a.id.substringBefore(";")
                        g.halftimeChanges(a.flag, a.n == 1, Halftime.decodePlan(a.id),
                            // Halftimes recorded before matchup adjustments have no marker: matchups stay as they were.
                            if (MATCHUP_MARK in head.split(",")) MatchupAdjustment.decode(head) else null,
                            Halftime.decodeChoices(a.id))
                    }
                    GameAction.MODE -> g.changeMode(PlayMode.entries[a.n])
                    GameAction.SILENT -> g.setSilentCount(a.flag)
                    GameAction.KICK -> g.decideKickoff(KickoffChoice.entries[a.n])
                    GameAction.EARLY_FG -> g.kickFieldGoalEarly(a.elapsed)
                    GameAction.KNEEL -> g.submitKneel(a.elapsed)
                    GameAction.SPIKE -> g.submitSpike(a.elapsed)
                    GameAction.BLEED -> g.bleedAndTimeout()
                    GameAction.DEPTH -> {
                        val pos = Position.entries.firstOrNull { it.name == a.id.substringBefore(":") }
                        if (pos != null) g.setDepthOrder(pos, a.id.substringAfter(":").split(",").mapNotNull { it.toIntOrNull() })
                    }
                    GameAction.SUBS -> Side.entries.firstOrNull { it.name == a.id }?.let { g.setSubs(it, SubMode.entries[a.n]) }
                    GameAction.LATE_TO -> g.timeoutAtThree()
                    GameAction.ASK_TIMEOUT -> g.askForTimeout()
                    GameAction.BURN_DELAY -> g.takeDelay()
                    GameAction.FAKE_SPIKE -> g.submitFakeSpike(a.elapsed)
                    GameAction.RETURN -> g.decideReturn(ReturnCall.entries[a.n])
                    GameAction.ICE -> g.decideIce(a.flag)
                    GameAction.HARD_COUNT -> g.setHardCount(a.flag)
                    GameAction.HARD_COUNT_THEN -> g.hardCountThen(HardCountThen.entries[a.n])
                    GameAction.LINEUP -> g.lineUp(a.id, a.flag, Tempo.entries[a.n])
                    GameAction.PRESNAP -> if (a.id.startsWith("O|")) g.adjustOffense(PreSnap.decodeOffense(a.id)) else g.adjustDefense(PreSnap.decodeDefense(a.id))
                    GameAction.ROTATION -> Position.entries.firstOrNull { it.name == a.id }?.let { g.setRotation(it, RotationPlan.entries[a.n]) }
                    GameAction.CHALLENGE -> g.actions += a
                }
            }
            g.clearWeatherNews()
            return g
        }
    }

    private val rng = SwappableRandom(Random(setup.seed))
    private val customOff: Map<String, OffPlay> = setup.customPlays.offensePlays().associateBy { it.id }
    private val customDef: Map<String, DefPlay> = setup.customPlays.defensePlays().associateBy { it.id }

    /** A playbook play or one of the user's own. */
    fun offPlay(id: String): OffPlay = customOff[id] ?: Playbook.off(id)
    fun defPlay(id: String): DefPlay = customDef[id] ?: Playbook.def(id)
    val customOffense: List<OffPlay> = customOff.values.toList()
    val customDefense: List<DefPlay> = customDef.values.toList()
    private val resolver = PlayResolver(rng)
    /** True while sim-to-end runs, so the instant result stays instant. */
    private var fastForward = false
    /** Advice has its own dice so asking for it never changes what happens on the field. */
    private val adviceRng = Random(setup.seed xor 0x5EED5EEDL)
    /** Trick plays, fakes and onside kicks roll their own dice, so adding them didn't change any other result. */
    private val trickRng = SwappableRandom(Random(setup.seed xor 0x7A1C4F00L))
    /** How often each team has run each trick (and fake) this game: defenses catch on. */
    private val tricksRun = mutableMapOf<Pair<TeamSide, TrickPlay>, Int>()
    private val fakesRun = mutableMapOf<TeamSide, Int>()
    /** Who gets credit for a tackle has its own dice too, so stats never change what happens on the field. */
    private val statRng = Random(setup.seed xor 0x7AC1EL)

    /** The coaches' film grades for every player, snap by snap (own dice, see [FilmGrader]). */
    val film = FilmGrader(setup.seed)

    /** Film grades for this game: everyone who played enough snaps (kickers and punters after one kick). */
    fun filmGrades(): Map<Int, FilmLine> =
        film.results(setOf(setup.home, setup.away).flatMap { t -> t.players.filter { it.position == com.pocketcoach.engine.model.Position.K || it.position == com.pocketcoach.engine.model.Position.P }.map { it.id } }.toSet())
    /** Dice for pre-snap checks, kept apart so they never shift the field dice. */
    private val scoutRng = SwappableRandom(Random(setup.seed xor 0x7E4DE4C1L))
    /** Dice for what happens at the line (a quarterback's check, a missed audible), kept apart from the field dice. */
    private val lineRng = SwappableRandom(Random(setup.seed xor 0x11E5CA7L))

    /**
     * A what-if game (the call grader) starts at the snap being graded, after any 4th-down call to go for it.
     * Returns what the game now waits for: the play call, unless this what-if can't reach it.
     */
    internal fun readyForWhatIfSnap(): Pending {
        val p = pending()
        if (p is Pending.OffenseCall || p is Pending.DefenseCall || phase != Phase.SCRIMMAGE) return p
        forcedGo = true
        return pending()
    }

    /**
     * New dice for the rest of a what-if game (the call grader). Every candidate call's what-if game then plays out
     * the rest of the game on the same dice, so the grades compare the calls, not the luck of each game.
     */
    internal fun reseedForWhatIf(seed: Long) {
        rng.inner = Random(seed)
        trickRng.inner = Random(seed xor 0x7A1C4F00L)
        scoutRng.inner = Random(seed xor 0x7E4DE4C1L)
        lineRng.inner = Random(seed xor 0x11E5CA7L)
    }

    /** The user's calls so far this game, as the other sideline sees them. */
    val tendencies: TendencyTracker = run {
        val opp = team(setup.userSide.other())
        TendencyTracker(setup.userFilm, filmWeight = 0.4 + 0.4 * (opp.offenseCoach + opp.defenseCoach) / 200.0)
    }

    /** Can switch from Key moments to Full game mid-game. */
    var mode: PlayMode = setup.mode

    /** The rulebook for this game. */
    val rules: GameRules get() = setup.rules

    var quarter = 1; private set
    var clock = 900; private set
    var possession = TeamSide.AWAY; private set
    var ballOn = 25; private set
    var down = 1; private set
    var distance = 10; private set
    var homeScore = 0; private set
    var awayScore = 0; private set
    var homeTimeouts = 3; private set
    var awayTimeouts = 3; private set
    var clockRunning = false
        private set(v) { field = v; readyClock = false }
    /**
     * The clock was stopped for an administrative reason (moving the chains after a first down in the last two
     * minutes, a 10-second runoff) and starts again on the ready-for-play signal: it is running, but the offense
     * gets a 25-second play clock.
     */
    private var readyClock = false

    /** Seconds on the play clock for the coming snap: 40 when the clock kept running after the last play, else 25. */
    val playClockSeconds get() = if (clockRunning && !readyClock) 40 else 25

    /**
     * Where the running game clock stops on its own before the snap: 2:00 for the two-minute timeout (college
     * football since 2024), else 0. The screen's live clock stops here too.
     */
    fun clockFloor(): Int = if (overtime == 0 && (quarter == 2 || quarter == 4) && clock > TWO_MINUTE_MARK) TWO_MINUTE_MARK else 0
    var overtime = 0; private set
    val log = mutableListOf<String>()
    /** Every input so far, so a game in progress can be saved and rebuilt exactly (see [replay]). */
    val actions = mutableListOf<GameAction>()
    /** Who the user calls for: can change at halftime (head coach only). */
    var callsOffense = setup.userCallsOffense; private set
    var callsDefense = setup.userCallsDefense; private set
    /** True between the end of the 2nd quarter and the second-half kickoff. */
    var atHalftime = false; private set
    val playerStats = mutableMapOf<Int, StatLine>()
    val homeStats = TeamStats()
    val awayStats = TeamStats()
    val scoringSummary = mutableListOf<String>()
    /** The whole play-by-play, oldest first. */
    val plays = mutableListOf<PlayRecord>()
    /** The home team's chance of winning before each play in [plays] (same order). Rebuilt on replay, never saved. */
    private val homeWinBefore = mutableListOf<Double>()
    /** Everyone hurt in this game so far, both teams, oldest first. */
    val injuries = mutableListOf<GameInjury>()
    /** Every possession, oldest first (for the drive chart). */
    val drives = mutableListOf<DriveRecord>()
    /** Calls at moments that can swing the game, both teams, oldest first (for the report card). */
    val moments = mutableListOf<CallMoment>()

    /** The situation right now as a what-if start, with the clock stopped (any pre-snap runoff already happened). */
    private fun momentStart(pat: Boolean = false) = GameStart(
        quarter = quarter, clock = clock.coerceAtLeast(1), homeScore = homeScore, awayScore = awayScore, possession = possession,
        ballOn = ballOn, down = down, distance = distance, homeTimeouts = homeTimeouts, awayTimeouts = awayTimeouts,
        clockRunning = false, pat = pat, secondHalfReceiver = openingReceiver.other(),
    )

    private fun moment(kind: MomentKind, side: TeamSide, offense: Boolean, call: String, byUser: Boolean, flipped: Boolean = false) {
        if (overtime > 0 || clock <= 0) return
        val pat = phase == Phase.PAT
        val sit = if (pat) "try after a touchdown" else snapshot().situation
        moments += CallMoment(kind, side, offense, momentStart(pat), call, flipped, byUser, "${periodText()} ${fmtClock(clock)} · $sit", plays.size)
    }

    /** The user (as head coach) answered the 4th-down card for the coming snap; cleared once it's recorded. */
    private var fourthByUser = false

    /** A 4th-down decision about to be carried out. */
    private fun fourthMoment(choice: FourthDownChoice) {
        if (down == 4 && phase == Phase.SCRIMMAGE) moment(MomentKind.FOURTH, possession, true, choice.name, fourthByUser)
        fourthByUser = false
    }
    private var drive: DriveRecord? = null
    /** Points per quarter: index 0..3 = Q1..Q4, 4 = all overtimes. */
    private val periodPoints = Array(5) { IntArray(2) }
    fun pointsByPeriod(side: TeamSide): List<Int> = periodPoints.map { it[side.ordinal] }
    fun possessionSeconds(side: TeamSide) = drives.filter { it.team == side }.sumOf { it.seconds }
    /** Home crowd energy (stadium pulse). */
    val pulse = StadiumPulse(setup.crowd, setup.neutralSite)
    /** The weather right now: kickoff weather plus every change so far ([GameConditions.shifts]). */
    var conditions: GameConditions = setup.conditions; private set
    private var weatherShiftsSeen = 0
    private val weatherNews = ArrayDeque<String>()
    private var recordingWeather = false
    /** The newest weather change the screen hasn't shown yet ("Rain starting to fall."), or null. */
    fun takeWeatherNews(): String? = weatherNews.removeFirstOrNull()
    /** Forget weather news from before a saved game was resumed. */
    fun clearWeatherNews() = weatherNews.clear()
    /** The user's offense snaps on a silent count (matters on the road). */
    var silentCount = false; private set
    /** The quarterback uses a hard count on the user's next snap (then it switches off by itself). */
    var hardCountNext = false; private set
    /** Hard counts each offense has used this game: defenses catch on. */
    private val hardCountsUsed = mutableMapOf<TeamSide, Int>()
    /** [plays] size right after the last hard count bluff (one a down). */
    internal var hardCountKey = -1; private set
    /** Penalties the crowd caused, by team (false starts and delays). */
    var homeCrowdPenalties = 0; private set
    var awayCrowdPenalties = 0; private set

    private enum class Phase { KICKOFF, SCRIMMAGE, PAT, OVER }
    private var phase = Phase.KICKOFF
    /** In [Phase.PAT]: the two-point try is set up (ball at the 3) and waits for its snap. */
    private var twoPointTry = false
    /**
     * What the last [pending] asked the screen for. An input only counts when it answers that question, so a
     * double tap or a stray button can never play an extra snap. Cleared by every input that changes the game.
     */
    private var awaiting: Pending? = null
    private var kickingTeam = TeamSide.HOME
    private var openingReceiver = TeamSide.AWAY
    /** Both teams may substitute before the next snap (always, unless the offense just went hurry-up mid-drive). */
    private var subWindow = true
    private var driveStartQuarterFirst = true
    private var drivePlays = 0
    private var otPossessionsThisPeriod = 0
    private var otFirstPossession = TeamSide.AWAY
    /** In overtime: the other team already had its possession this period, so this drive answers it. */
    val otAnswering get() = overtime > 0 && otPossessionsThisPeriod == 1

    // Pre-decided calls for the coming snap.
    private var aiDefCall: DefPlay? = null
    private var shownLook: DefLook? = null
    private var aiOffCall: OffenseCall? = null
    private var lastBigGain = false
    private val playerNames: Map<Int, Player> = (setup.home.players + setup.away.players).associateBy { it.id }

    val offenseTeam get() = team(possession)
    val defenseTeam get() = team(possession.other())
    fun team(side: TeamSide) = if (side == TeamSide.HOME) setup.home else setup.away
    fun score(side: TeamSide) = if (side == TeamSide.HOME) homeScore else awayScore
    fun timeouts(side: TeamSide) = if (side == TeamSide.HOME) homeTimeouts else awayTimeouts
    fun stats(side: TeamSide) = if (side == TeamSide.HOME) homeStats else awayStats
    fun nameOf(id: Int) = playerNames[id]?.shortName ?: "?"
    fun playerOf(id: Int) = playerNames[id]
    val isOver get() = phase == Phase.OVER
    val userSide get() = setup.userSide
    val userOnOffense get() = possession == setup.userSide
    val userCallsCurrentSide get() = if (userOnOffense) callsOffense else callsDefense
    val isRedZone get() = ballOn >= 80
    /** True between snaps of a scrimmage down (not a kickoff, extra point or the end). */
    val atScrimmage get() = phase == Phase.SCRIMMAGE
    val goalToGo get() = ballOn + distance >= 100

    init {
        // Teams can be reused (a replay builds the game again from the same setup): everyone starts in.
        setup.home.resetForNewGame()
        setup.away.resetForNewGame()
        // Each team's form today. A what-if from the middle of a game keeps the form its teams were copied with.
        if (setup.start == null || setup.home.dayForm == null || setup.away.dayForm == null) {
            val (h, a) = DayForm.roll(setup.seed)
            setup.home.dayForm = h; setup.away.dayForm = a
        }
        // MatchupAdjustment adjustments: the user's (or staff's) choices from the week, or the computer staff's picks.
        for ((t, opp) in listOf(setup.home to setup.away, setup.away to setup.home)) {
            t.liveMatchups = t.matchups?.let { MatchupAdjustment.capped(it) }
                ?: (MatchupAdjustment.staffPicks(t, opp, Side.OFFENSE) + MatchupAdjustment.staffPicks(t, opp, Side.DEFENSE))
        }
        // Coin toss: the away team receives first.
        kickingTeam = TeamSide.HOME
        openingReceiver = TeamSide.AWAY
        possession = TeamSide.AWAY
        setup.start?.let { applyStart(it) }
    }

    private fun applyStart(st: GameStart) {
        homeScore = st.homeScore
        awayScore = st.awayScore
        if (st.overtime) {
            quarter = 4; clock = 0
            startOvertime()
            otFirstPossession = if (st.otSecond) st.possession.other() else st.possession
            otPossessionsThisPeriod = if (st.otSecond) 1 else 0
            possession = st.possession
            ballOn = st.ballOn.coerceIn(1, 99)
            homeTimeouts = st.homeTimeouts.coerceIn(0, 1)
            awayTimeouts = st.awayTimeouts.coerceIn(0, 1)
            driveStartQuarterFirst = false
            log += if (st.otSecond) "Overtime. ${team(possession).info.abbr} answers, ball at the ${rules.otStartFrom}." else "Overtime. ${team(possession).info.abbr} has the ball first."
            return
        }
        quarter = st.quarter.coerceIn(1, 4)
        clock = st.clock.coerceIn(1, 900)
        possession = st.possession
        ballOn = st.ballOn.coerceIn(1, 99)
        down = st.down.coerceIn(1, 4)
        distance = st.distance.coerceIn(1, 100 - ballOn)
        homeTimeouts = st.homeTimeouts.coerceIn(0, 3)
        awayTimeouts = st.awayTimeouts.coerceIn(0, 3)
        // A first-half scenario: the team with the ball now receives the second-half kickoff.
        openingReceiver = possession.other()
        kickingTeam = possession
        driveStartQuarterFirst = false
        clockRunning = st.clockRunning
        phase = Phase.SCRIMMAGE
        st.secondHalfReceiver?.let { openingReceiver = it.other() }
        if (st.pat) {
            phase = Phase.PAT
            ballOn = 97; down = 1; distance = 3
            clockRunning = false
            log += "${team(possession).info.abbr} lines up for the try."
            return
        }
        log += "${team(possession).info.abbr} ball, ${situationText()}."
    }

    // ---------- play-by-play and drives ----------

    private class Before(
        val period: String, val clock: Int, val offense: TeamSide, val down: Int, val distance: Int, val ballOn: Int,
        val situation: String, val margin: Int, val quarter: Int, val overtime: Int, val drive: Int,
        /** The home team's win chance before this play (see [WinProbability]). */
        val homeWin: Double,
    )

    private fun snapshot(situational: Boolean = true): Before {
        val d = when (down) { 1 -> "1st"; 2 -> "2nd"; 3 -> "3rd"; else -> "4th" }
        val dist = if (ballOn + distance >= 100) "goal" else distance.toString()
        return Before(periodText(), clock, possession, down, distance, ballOn,
            if (situational) "$d & $dist at ${yardText(ballOn)}" else "",
            score(possession) - score(possession.other()), quarter, overtime, (drive ?: drives.lastOrNull())?.index ?: -1,
            homeWinChance())
    }

    private fun record(b: Before, kind: PlayKind, text: String, events: Set<GameEvent>, type: PlayType? = null, yards: Int = 0, anim: PlayAnim? = null, user: Boolean = false, driveIdx: Int = b.drive, who: PlayResult? = null) {
        plays += PlayRecord(
            index = plays.size, period = b.period, clock = b.clock, offense = b.offense, down = b.down, distance = b.distance,
            ballOn = b.ballOn, situation = b.situation, text = text, kind = kind, type = type, yards = yards, events = events,
            drive = driveIdx, anim = anim, userInvolved = user, marginBefore = b.margin,
            quarterNumber = b.quarter, overtime = b.overtime,
            carrierId = who?.ballCarrierId, passerId = who?.passerId, defenderId = who?.defenderId,
        )
        homeWinBefore += b.homeWin
        updateWeather()
    }

    /** Apply the weather changes whose time has come, and log the ones a coach would notice. */
    private fun updateWeather() {
        if (recordingWeather) return
        val shifts = setup.conditions.shifts
        if (weatherShiftsSeen >= shifts.size) return
        val now = gameSeconds()
        val notes = mutableListOf<String>()
        while (weatherShiftsSeen < shifts.size && shifts[weatherShiftsSeen].atSecond <= now) {
            shifts[weatherShiftsSeen].note.takeIf { it.isNotBlank() }?.let { notes += it }
            weatherShiftsSeen++
        }
        conditions = setup.conditions.at(now)
        if (notes.isEmpty()) return
        val text = "Weather: ${notes.joinToString(" ")}"
        log += text
        weatherNews.addLast(text)
        recordingWeather = true
        record(snapshot(false), PlayKind.PERIOD, text, setOf(GameEvent.WEATHER))
        recordingWeather = false
    }

    // ---------- win probability ----------

    /** The home team's expected margin before kickoff, fixed when the game starts. */
    private val pregameHomeMargin: Double by lazy { WinProbability.pregameHomeMargin(setup.home, setup.away, setup.neutralSite) }

    /** The home team's chance of winning right now, 0..1. */
    fun homeWinChance(): Double {
        val secondsLeft = if (overtime > 0) 0 else (3600 - gameSeconds()).coerceAtLeast(0)
        val (side, value) = when (phase) {
            Phase.KICKOFF -> kickingTeam.other() to WinProbability.kickoffValue()
            Phase.PAT -> possession to WinProbability.patValue()
            else -> possession to WinProbability.scrimmageValue(ballOn, down, distance)
        }
        val lead = score(side) - score(side.other())
        val kneel = phase == Phase.SCRIMMAGE && overtime == 0 && quarter == 4 &&
            WinProbability.canKneelOut(lead > 0, down, secondsLeft, timeouts(side.other()), clockRunning)
        return WinProbability.homeChance(WinProbability.State(
            homeScore, awayScore, secondsLeft, overtime, side, value, kneel, phase == Phase.OVER, pregameHomeMargin,
        ))
    }

    /** [side]'s chance of winning right now, in whole percent. */
    fun winPercent(side: TeamSide): Int = pct(homeWinChance(), side)

    private fun pct(home: Double, side: TeamSide): Int =
        Math.round((if (side == TeamSide.HOME) home else 1.0 - home) * 100).toInt()

    /** [side]'s chance before every play so far, then now: the points of the live chart. */
    fun winChart(side: TeamSide): List<Int> = homeWinBefore.map { pct(it, side) } + winPercent(side)

    /** [side]'s chance before kickoff (the first point of the chart). */
    fun pregameWinPercent(side: TeamSide): Int = winChart(side).first()

    /**
     * The plays that moved [side]'s win chance the most, biggest first: each play's change from its own snap to
     * the next one's. Timeouts and quarter breaks never count.
     */
    fun swingPlays(side: TeamSide, limit: Int = 5): List<WinProbability.Swing> {
        val chart = winChart(side)
        return plays.indices.filter { plays[it].kind != PlayKind.TIMEOUT && plays[it].kind != PlayKind.PERIOD }
            .map { WinProbability.Swing(plays[it], chart[it], chart[it + 1]) }
            .filter { it.size >= 1 }
            .sortedByDescending { it.size }
            .take(limit)
    }

    private fun gameSeconds() = if (overtime > 0) 3600 else (quarter - 1) * 900 + (900 - clock)

    private fun openDrive() {
        closeDrive("End of possession")
        if (phase == Phase.OVER) return
        drive = DriveRecord(drives.size, possession, periodText(), clock, ballOn.coerceIn(1, 99), gameSeconds()).also { drives += it }
    }

    private fun closeDrive(result: String, endBallOn: Int = ballOn) {
        val d = drive ?: return
        d.result = result
        d.endBallOn = endBallOn.coerceIn(0, 100)
        d.endElapsed = gameSeconds()
        drive = null
    }

    /** Plays worth showing again, best first. */
    fun highlights(limit: Int = 5): List<PlayRecord> =
        plays.filter { it.highlightScore >= 30 }.sortedByDescending { it.highlightScore }.take(limit)

    // ---------- control ----------

    private fun isKeyMoment(): Boolean {
        if (overtime > 0) return true
        if (quarter == 1 && driveStartQuarterFirst && log.size < 40) return true
        if (ballOn >= 80) return true
        val margin = abs(homeScore - awayScore)
        if (down >= 3 && margin <= 8) return true
        if ((quarter == 2 || quarter == 4) && clock <= 240) return true
        return false
    }

    /** True when the computer is calling against a snap the user calls, so it may use the user's tendencies. */
    fun learningAgainstUser(): Boolean = setup.scouting && phase == Phase.SCRIMMAGE && userControlsSnap()

    private fun userControlsSnap(): Boolean {
        if (mode == PlayMode.QUICK_SIM) return false
        val mine = if (userOnOffense) callsOffense else callsDefense
        if (!mine) return false
        return mode == PlayMode.FULL || isKeyMoment()
    }

    /** Crowd noise against the offense right now, 0..1.15. */
    fun crowdNoise(): Double = pulse.noiseAgainst(possession, down)

    /** Does the offense use a silent count this snap? The user decides for their team; road AI teams go silent when it's loud. */
    private fun offenseSilent(): Boolean =
        if (possession == setup.userSide && callsOffense && mode != PlayMode.QUICK_SIM) silentCount else crowdNoise() >= 0.45

    /** Toggle the silent count for your offense. */
    // ---------- in-game depth chart and subs ----------

    /**
     * Sides of the ball whose lineup the user runs in this game, as on the weekly depth chart: the head coach all of
     * it (kickers too), a coordinator only his own side. Changes last for this game only.
     */
    val userDepthSides: Set<Side>
        get() = when {
            setup.userBigDecisions -> Side.entries.toSet()
            else -> buildSet {
                if (setup.userCallsOffense) add(Side.OFFENSE)
                if (setup.userCallsDefense) add(Side.DEFENSE)
            }
        }

    fun userControlsDepth(pos: Position): Boolean = pos.side in userDepthSides

    /** Move [playerId] to spot [to] (0 = starter) at [pos] on your depth chart for the rest of this game. */
    fun moveInDepth(pos: Position, playerId: Int, to: Int) {
        val t = team(setup.userSide)
        val ids = t.depthOrder(pos).map { it.id }.toMutableList()
        if (!ids.remove(playerId)) return
        ids.add(to.coerceIn(0, ids.size), playerId)
        setDepthOrder(pos, ids)
    }

    /** Your depth chart at [pos] for the rest of this game (recorded, so a saved game replays with it). */
    fun setDepthOrder(pos: Position, ids: List<Int>) {
        if (!userControlsDepth(pos) || isOver) return
        val t = team(setup.userSide)
        if (t.depthOrder(pos).map { it.id } == ids) return
        actions += GameAction(GameAction.DEPTH, id = pos.name + ":" + ids.joinToString(","))
        t.setDepth(pos, ids)
    }

    /** Your call on who plays on one side of the ball: backups now, starters now, or let the staff decide. */
    fun setSubs(side: Side, mode: SubMode) {
        if (side == Side.SPECIAL || side !in userDepthSides || isOver) return
        val t = team(setup.userSide)
        if (t.subs(side) == mode) return
        actions += GameAction(GameAction.SUBS, id = side.name, n = mode.ordinal)
        val was = t.restingNow(side)
        t.setSubs(side, mode)
        val now = t.restingNow(side)
        val unit = if (side == Side.OFFENSE) "offense" else "defense"
        if (!was && now) log += "${t.info.abbr} sends in the backups on $unit."
        else if (was && !now) log += "${t.info.abbr} puts the $unit starters back in."
    }

    /** Your sides of the ball (offense, defense) whose backups are playing right now. */
    fun userRestingSides(): Set<Side> = userDepthSides.filter { it != Side.SPECIAL && team(setup.userSide).restingNow(it) }.toSet()

    /**
     * The game is out of hand (21+ in the second half, either way) and you run a lineup: the screen offers
     * a one-tap "sub in backups" (or "starters back in" once they're resting).
     */
    fun blowoutSubsOffered(): Boolean {
        if (isOver || overtime > 0 || userDepthSides.none { it != Side.SPECIAL }) return false
        val margin = abs(score(setup.userSide) - score(setup.userSide.other()))
        return (quarter >= 3 && margin >= 21) || userRestingSides().isNotEmpty()
    }

    /** One tap: backups in on every side you run, or (if any are resting) the starters back in. */
    fun toggleBackups() {
        val sides = userDepthSides.filter { it != Side.SPECIAL }
        val anyResting = userRestingSides().isNotEmpty()
        sides.forEach { setSubs(it, if (anyResting) SubMode.STARTERS else SubMode.BACKUPS) }
    }

    /** Your rotation for one position group, for the rest of this game (recorded, so a saved game replays with it). */
    fun setRotation(pos: Position, plan: RotationPlan) {
        if (!userControlsDepth(pos) || pos !in Rotation.groups || isOver) return
        val t = team(setup.userSide)
        if (t.rotation(pos) == plan) return
        actions += GameAction(GameAction.ROTATION, id = pos.name, n = plan.ordinal)
        t.setRotation(pos, plan)
    }

    fun setSilentCount(on: Boolean) {
        if (isOver) return
        actions += GameAction(GameAction.SILENT, flag = on)
        silentCount = on
    }

    /** Hard count on your next snap (see [HardCount]). It switches off after that snap. */
    fun setHardCount(on: Boolean) {
        if (isOver) return
        actions += GameAction(GameAction.HARD_COUNT, flag = on)
        hardCountNext = on
    }

    /** Field goal chance from [dist] yards right now: kicker, wind direction, cold, rain, altitude and crowd. */
    fun fgProbability(dist: Int = fgDistance()): Double {
        val k = offenseTeam.kicker.ratings
        val tail = conditions.tailwind(possession, quarter, overtime)
        val noise = if (possession == TeamSide.AWAY) crowdNoise() else 0.0
        return fgChance(dist, k.kickPower, k.kickAccuracy, conditions.kickRange(tail) - noise * 2.0, conditions.kickSpread + noise * 0.5)
    }

    fun pending(): Pending = pendingInner().also { awaiting = it }

    private fun pendingInner(): Pending {
        if (phase == Phase.OVER) return Pending.Over
        if (mode == PlayMode.QUICK_SIM) return Pending.Auto
        if (phase == Phase.PAT) {
            if (!twoPointTry) {
                return if (!rules.mustGoForTwo(overtime) && userOnOffense && setup.userBigDecisions) Pending.Pat(patAdvice()) else Pending.Auto
            }
            // The two-point try: whoever calls this side calls the snap, like any other down.
            if (!userCallsTry()) return Pending.Auto
            prepareTry()
            return callPending()
        }
        if (phase == Phase.KICKOFF && kickingTeam == setup.userSide && setup.userBigDecisions &&
            (mode == PlayMode.FULL || quarter >= 4 || overtime > 0)) {
            return Pending.Kickoff(kickoffAdvice())
        }
        if (phase == Phase.KICKOFF && kickingTeam != setup.userSide && userRunsSpecialTeams() && returnCall == null) {
            return Pending.KickReturn(SpecialTeams.returnAdvice(this, punt = false, good = adviceIsGood()))
        }
        if (phase != Phase.SCRIMMAGE) return Pending.Auto
        // The computer head coach sends out the field goal team for the last play of a half.
        if (aiKicksBeforeFourth()) return icePending() ?: Pending.Auto
        if (down == 4 && !forcedGo && !rules.shootout(overtime)) {
            if (userOnOffense && setup.userBigDecisions) return Pending.FourthDown(fgDistance(), fourthAdvice())
            if (userOnOffense && callsOffense && mode != PlayMode.QUICK_SIM && !fourthSuggested) {
                return Pending.FourthDown(fgDistance(), "Head coach: \"What do you want to do here?\"", suggestOnly = true)
            }
            // Computer head coach (or the opponent) decides: kicks run automatically, after the return call or icing.
            val aiChoice = AiCoach.fourthDown(this)
            if (aiChoice != FourthDownChoice.GO) {
                if (aiClockPlay() == null && !userOnOffense) {
                    if (aiChoice == FourthDownChoice.FIELD_GOAL) icePending()?.let { return it }
                    if (aiChoice.isPunt && userRunsSpecialTeams() && returnCall == null) {
                        return Pending.PuntReturn(SpecialTeams.returnAdvice(this, punt = true, good = adviceIsGood()))
                    }
                }
                return Pending.Auto
            }
            forcedGo = true
        }
        // A computer offense kneeling or spiking needs no defensive call.
        if (aiClockPlay() != null) return Pending.Auto
        if (!userControlsSnap()) return Pending.Auto
        prepareSnap()
        return callPending()
    }

    /** The head coach (you) runs special teams in this part of the game: every kick in a full game, else from the 4th quarter. */
    private fun userRunsSpecialTeams(): Boolean =
        setup.userBigDecisions && mode != PlayMode.QUICK_SIM && (mode == PlayMode.FULL || quarter >= 4 || overtime > 0)

    /** The icing question, when the other team lines up for a big kick and you (head coach) have a timeout. */
    private fun icePending(): Pending? {
        if (userOnOffense || !setup.userBigDecisions || iceAsked || !SpecialTeams.iceWorthy(this)) return null
        val dist = fgDistance()
        val p = fgProbability(dist)
        val advice = if (adviceIsGood()) "Icing barely changes a kicker's odds, but it can't hurt if we don't need the timeout."
            else "Make him think about it, coach. Ice him."
        return Pending.IceKicker(dist, p, advice)
    }

    /** The computer offense's kneel-down or spike for this snap, if it wants one (never on a snap the user calls). */
    private fun aiClockPlay(): AiCoach.ClockPlay? {
        if (phase != Phase.SCRIMMAGE || twoPointTry) return null
        if (userOnOffense && userControlsSnap()) return null
        return AiCoach.clockPlay(this)
    }

    /** The play-call screen for the prepared snap (scrimmage down or two-point try). */
    private fun callPending(): Pending {
        val lu = lineUp
        val userOff = lu?.takeIf { it.offense }?.let { OffenseCall(offPlay(it.playId), it.flipped) }
        val ctx = context(userOff ?: aiOffCall ?: OffenseCall(Playbook.off("inside_zone")), aiDefCall ?: Playbook.def("c3_sky"), false)
        return if (userOnOffense) {
            if (cachedAdvice == null) cachedAdvice = offenseAdvice(shownLook!!) ?: ""
            Pending.OffenseCall(shownLook!!, resolver.preSnapPicture(ctx, shownLook!!), cachedAdvice!!.ifEmpty { null }, crowdNoise().toFloat())
        } else {
            val f = aiOffCall!!.formation
            val shown = lu?.takeIf { !it.offense }?.let { DefLook.of(defPlay(it.playId).category, defenseTeam.defTendencies) }
            val picture = resolver.preSnapPicture(ctx.copy(call = aiOffCall!!), shown ?: DefLook.of(DefCall.BASE_ZONE, emptySet()))
            if (cachedAdvice == null) cachedAdvice = defenseAdvice(f) ?: ""
            val pers = aiOffCall!!.play.personnel
            val locked = stuckPackage(pers, AiCoach.tempo(this))
            val match = locked ?: DefPackage.match(pers, down, distance, ballOn, DefCall.BASE_ZONE)
            Pending.DefenseCall(f, picture, cachedAdvice!!.ifEmpty { null }, aiOffCall!!.flipped, pers, match, locked)
        }
    }

    /** Decide the AI side of the next snap once, so the look stays the same while the user thinks. */
    private fun prepareSnap() {
        updateResting()
        if (userOnOffense) {
            if (aiDefCall == null) {
                val cat = AiCoach.defenseCall(this, rng)
                aiDefCall = AiCoach.defPlayFor(cat, defenseTeam, rng)
                shownLook = AiCoach.disguise(cat, defenseTeam, rng)
            }
        } else {
            if (aiOffCall == null) aiOffCall = aiOffense()
        }
    }

    /** Computer offense call: now and then a trick play, otherwise its normal play calling. */
    private fun aiOffense(): OffenseCall =
        AiCoach.maybeTrick(this, trickRng) { t -> tricksRun[possession to t] ?: 0 } ?: AiCoach.offenseCall(this, rng, lastBigGain)

    /** Does the user call the side that's on the field for the two-point try? */
    private fun userCallsTry(): Boolean = mode != PlayMode.QUICK_SIM && (if (userOnOffense) callsOffense else callsDefense)

    /** Computer calls for a two-point try (goal-line looks on defense, the occasional trick on offense). */
    private fun tryOffense(): OffenseCall =
        AiCoach.maybeTrick(this, trickRng, twoPoint = true) { t -> tricksRun[possession to t] ?: 0 } ?: AiCoach.offenseCall(this, rng, false)

    private fun tryDefense(): DefPlay = Playbook.def(listOf("gl_62", "gl_zone", "c1_press", "c0_blitz")[rng.nextInt(4)])

    /** Decide the computer's side of the two-point try once, so it stays the same while the user thinks. */
    private fun prepareTry() {
        if (userOnOffense) {
            if (aiDefCall == null) {
                val d = tryDefense()
                aiDefCall = d
                shownLook = DefLook.of(d.category, defenseTeam.defTendencies)
            }
        } else if (aiOffCall == null) aiOffCall = tryOffense()
    }

    /** Line up for a two-point try from the 3. */
    private fun setUpTry() {
        twoPointTry = true
        ballOn = rules.twoPointBallOn; down = 1; distance = rules.twoPointFrom
        clearPrepared()
    }

    /** The computer head coach kicks a field goal on 1st to 3rd down when only one play is left in the half. */
    private fun aiKicksBeforeFourth(): Boolean {
        if (down == 4 || overtime > 0) return false
        if (userOnOffense && setup.userBigDecisions) return false // the user's own decision
        return AiCoach.endOfHalfKick(this) != null
    }

    /**
     * The computer's field goal on the last play of a half: run the clock down to 0:03 and stop it with a timeout
     * (or hurry the kick team on), then kick. [userIce]: the head coach's answer to the icing card (null: not asked);
     * an icing timeout comes once the kick team is set, right before the kick.
     */
    private fun lastPlayKick(plan: AiCoach.LastPlayKick, userIce: Boolean?): SnapOutcome {
        when (plan) {
            AiCoach.LastPlayKick.TIMEOUT_THEN_KICK -> bleed(possession)
            AiCoach.LastPlayKick.RUSH_KICK_UNIT -> runOffPreSnap(AiCoach.KICK_UNIT_RUSH_SECONDS)
            AiCoach.LastPlayKick.KICK -> {}
        }
        clearPrepared()
        expiredBeforeSnap()?.let { return it }
        if (userIce != null) {
            iceAsked = true
            if (userIce && timeouts(setup.userSide) > 0) {
                timeoutInner(setup.userSide)
                iced = true
            }
        }
        return fieldGoal()
    }

    private fun clearPrepared() {
        aiDefCall = null; shownLook = null; aiOffCall = null; cachedAdvice = null
        lineUp = null; offAdjust = emptyMap(); defAdjust = DefAdjust(); lineEdge = 0.0
        // An icing answer or a return call is for one kick only: anything else that happens first wipes it.
        iceAsked = false; iced = false; returnCall = null
    }

    fun fgDistance() = 100 - ballOn + 17

    // ---------- advice ----------

    private var cachedAdvice: String? = null

    private fun adviceIsGood() = adviceRng.nextInt(100) < setup.adviceQuality

    private fun offenseAdvice(look: DefLook): String? {
        val noise = crowdNoise()
        if (possession == TeamSide.AWAY && noise >= 0.5 && !silentCount) return "It's deafening in here. Go to the silent count."
        // Headset static: the louder it gets, the less of the call comes through.
        if (possession == TeamSide.AWAY && noise >= 0.75 && adviceRng.nextDouble() < noise - 0.55) {
            val heard = offenseAdviceText(look) ?: "Stay patient, coach."
            return "📻 " + heard.split(" ").joinToString(" ") { if (adviceRng.nextDouble() < 0.45) "…" else it }.replace(Regex("(… )+…"), "…") + " (static)"
        }
        return offenseAdviceText(look)
    }

    private fun offenseAdviceText(look: DefLook): String? {
        if (!adviceIsGood()) return listOf("Stay patient, coach. Take what they give us.", "Let's keep them guessing.", null).random(adviceRng)
        tendencyWarning()?.let { return it }
        return when (look.shownCall) {
            DefCall.BLITZ -> "They're showing blitz. A screen or a quick pass can punish it."
            DefCall.TWO_DEEP -> "Two deep safeties. The run game should be there."
            DefCall.RUN_STUFF -> "They've loaded the box. Play action could get behind them."
            DefCall.MAN_PRESS -> "Press man outside. A deep shot or QB run can beat it."
            DefCall.PREVENT -> "They're playing soft. Take the underneath stuff."
            DefCall.GOAL_LINE -> "Goal line look. Quick pass or play action."
            DefCall.BASE_ZONE -> if (look.leftCbInside || look.rightCbInside) "That corner is cheating inside again. Attack him outside." else "Base look. Pick your spot."
        }
    }

    /** A coordinator in your ear when the other side has clearly figured out this situation. */
    private fun tendencyWarning(): String? {
        if (!setup.scouting || overtime > 0) return null
        val sit = Situation.of(down, distance)
        val mine = tendencies.offenseSnaps().filter { it.situation == sit }
        if (mine.size < 4) return null
        val runs = mine.count { !it.concept.isPass }
        val share = runs.toDouble() / mine.size
        return when {
            share >= 0.8 -> "They know we run on ${sit.label}: $runs of our last ${mine.size} there. Play action could catch them."
            share <= 0.2 -> "We've thrown on ${mine.size - runs} of ${mine.size} on ${sit.label}. They're sitting on it. A run would surprise them."
            else -> null
        }
    }

    private fun defenseTendencyWarning(): String? {
        if (!setup.scouting || overtime > 0) return null
        val sit = Situation.of(down, distance)
        val mine = tendencies.defenseSnaps().filter { it.situation == sit }
        if (mine.size < 4) return null
        val top = mine.groupBy { it.defCall }.maxBy { it.value.size }
        if (top.value.size < mine.size * 0.7) return null
        return "We've called ${top.key.label.lowercase()} on ${top.value.size} of ${mine.size} on ${sit.label}. Their OC is ready for it. Mix it up."
    }

    private fun defenseAdvice(f: Formation): String? {
        if (!adviceIsGood()) return listOf("Make them earn it, coach.", null).random(adviceRng)
        defenseTendencyWarning()?.let { return it }
        return when (f) {
            Formation.I_FORM -> if (OffTendency.RUNS_FROM_I_FORM in offenseTeam.offTendencies) "I-formation: they run from this almost every time. Stuff it." else "I-formation. Expect a run, watch play action."
            Formation.SINGLEBACK -> "Two tight ends. Could be run or play action."
            Formation.SHOTGUN -> if (OffTendency.PASS_HEAVY_SHOTGUN in offenseTeam.offTendencies) "Shotgun: they love to throw here." else "Shotgun. Pass is likely."
            Formation.EMPTY -> "Empty set. Quick passes coming. Pressure or a screen alert."
            Formation.PISTOL -> "Pistol. Watch the QB keep."
            Formation.DOUBLES -> if (OffTendency.PASS_HEAVY_SHOTGUN in offenseTeam.offTendencies) "Gun doubles: they love to throw here." else "Two by two. Balanced: could be zone read or a quick pass."
            Formation.BUNCH -> "Bunch set. Watch for crossing routes and rub plays. Man coverage gets picked."
            Formation.GOAL_LINE -> "Heavy goal line set. Stuff the run, but watch the tight end leak out."
            Formation.GUN_TREY -> "Two tight ends to one side in the gun. Strong-side run or a flood that way."
            Formation.GUN_SPLIT -> "Split backs. Watch the back leak out, or a lead run with the extra blocker."
            Formation.PISTOL_WING -> "Pistol with a wing. Counter and play action off it."
            Formation.SINGLEBACK_DOUBLES -> "Under center, two by two. Play action or a quick throw."
            Formation.SINGLEBACK_TRIPS -> "Under center trips. Watch the boot and the flood to the trips side."
            Formation.I_TWINS, Formation.STRONG_I, Formation.WEAK_I ->
                if (OffTendency.RUNS_FROM_I_FORM in offenseTeam.offTendencies) "I-formation: they run from this almost every time. Stuff it." else "Fullback in the game. Lead run likely, watch play action."
        }
    }

    private fun fourthAdvice(): String {
        val p = fgProbability()
        val tail = conditions.tailwind(possession, quarter, overtime)
        if (fgDistance() in 35..60 && conditions.windMph >= 12 && tail != 0 && adviceIsGood()) {
            return if (tail > 0) "Wind's at our back. Kicker likes it: about ${(p * 100).toInt()}%." else "Kicking into a ${conditions.windMph} mph wind. About ${(p * 100).toInt()}%. Think about it."
        }
        val choice = AiCoach.fourthDown(this)
        val good = adviceIsGood()
        val pick = if (good) choice else listOf(FourthDownChoice.GO, FourthDownChoice.PUNT, FourthDownChoice.FIELD_GOAL).random(adviceRng)
        return when (pick) {
            FourthDownChoice.GO -> "I like going for it here, coach."
            FourthDownChoice.PUNT, FourthDownChoice.POOCH_PUNT, FourthDownChoice.COFFIN_CORNER ->
                if (ballOn >= 55) "Pooch it. A full punt from here just sails into the end zone." else "Let's flip the field and punt it."
            FourthDownChoice.FIELD_GOAL -> "Take the points. Kick it."
            FourthDownChoice.FAKE_PUNT -> "Their punt return team is selling out. We could fake it."
            FourthDownChoice.FAKE_FIELD_GOAL -> "They're rushing everybody on kicks. A fake field goal could catch them."
        }
    }

    private fun kickoffAdvice(): String {
        val good = adviceIsGood()
        return when (if (good) AiCoach.plannedKickoff(this) else KickoffChoice.DEEP) {
            KickoffChoice.ONSIDE -> "We need the ball back, coach. Onside."
            KickoffChoice.SQUIB -> "Squib it. Don't give them a return."
            KickoffChoice.DEEP -> "Kick it deep."
        }
    }

    private fun patAdvice(): String {
        return if (AiCoach.goForTwo(this) && adviceIsGood()) "The chart says go for two." else "Kick it, coach."
    }

    // ---------- user actions ----------

    /** User called an offensive play from the playbook. [elapsed] = real seconds spent choosing. */
    fun submitOffense(playId: String, flipped: Boolean, tempo: Tempo, elapsed: Int, sideline: Sideline = Sideline.AUTO): SnapOutcome {
        if (awaiting !is Pending.OffenseCall) return ignoredInput()
        awaiting = null
        actions += GameAction(GameAction.OFF, playId, elapsed, flipped, tempo.ordinal + 10 * sideline.ordinal)
        userSideline = sideline
        userTempo = tempo
        val lineNote = offenseLineCheck(playId, flipped)
        val call = OffenseCall(PreSnap.withHotRoutes(offPlay(playId), offAdjust), flipped)
        if (phase == Phase.PAT) {
            prepareTry()
            val out = twoPointSnap(call, aiDefCall!!, shownLook!!, user = true)
            return if (lineNote == null) out else out.copy(text = "$lineNote ${out.text}")
        }
        val checkedAtLine = lineUp?.formationChecked == true
        prepareSnap()
        // The other sideline (or your own computer head coach) can still stop the clock before the snap.
        AiCoach.maybeTimeout(this)?.let { side -> timeoutInner(side) }
        applyPreSnapRunoff(tempo, elapsed)
        var def = aiDefCall!!
        var note: String? = lineNote
        if (!checkedAtLine && learningAgainstUser()) {
            val roll = scoutRng.nextDouble()
            val sit = Situation.of(down, distance)
            TendencyLearning.formationCheck(tendencies, call.formation, def.category, sit, tempo, defenseTeam.defenseCoach, roll)?.let { newCall ->
                def = AiCoach.defPlayFor(newCall, defenseTeam, scoutRng)
                val (runs, passes) = tendencies.formationRunPass(call.formation)
                val what = if (runs >= passes) "run" else "throw"
                val checkNote = "They check to ${newCall.label.lowercase()} after seeing ${call.formation.label}: they know you $what from it."
                note = listOfNotNull(lineNote, checkNote).joinToString(" ")
                tendencies.checks++
                tendencies.checkQuarters += quarter
                tendencies.checkNotes += checkNote
                log += checkNote
            }
        }
        val out = runScrimmage(call, def, shownLook!!, true, tempo = tempo)
        userSideline = Sideline.AUTO
        return if (note == null) out else out.copy(text = "$note ${out.text}")
    }

    /** Head coach's kickoff choice. */
    fun decideKickoff(choice: KickoffChoice): SnapOutcome {
        if (awaiting !is Pending.Kickoff) return ignoredInput()
        awaiting = null
        actions += GameAction(GameAction.KICK, n = choice.ordinal)
        atHalftime = false
        return kickoff(choice)
    }

    /** Head coach's punt or kickoff return call; the kick happens right away. */
    fun decideReturn(call: ReturnCall): SnapOutcome {
        val p = awaiting
        val ok = (p is Pending.PuntReturn && call in ReturnCall.forPunt) || (p is Pending.KickReturn && call in ReturnCall.forKickoff)
        if (!ok) return ignoredInput()
        awaiting = null
        actions += GameAction(GameAction.RETURN, n = call.ordinal)
        returnCall = call
        atHalftime = false
        return simNextInner(true)
    }

    /** Head coach ices the kicker (a timeout right before the kick) or lets him kick; the kick happens right away. */
    fun decideIce(ice: Boolean): SnapOutcome {
        if (awaiting !is Pending.IceKicker) return ignoredInput()
        awaiting = null
        actions += GameAction(GameAction.ICE, flag = ice)
        // The last play of a half on 1st to 3rd down: the offense gets set for the kick first, then the timeout ices it.
        if (down < 4 && overtime == 0) AiCoach.endOfHalfKick(this)?.let { return lastPlayKick(it, userIce = ice) }
        iceAsked = true
        if (ice && timeouts(setup.userSide) > 0) {
            timeoutInner(setup.userSide)
            iced = true
        }
        return simNextInner(true)
    }

    /**
     * User called a defensive play from the playbook. [pkg]: the personnel to send out; null lets the staff
     * match the offense (or the play's own package, for a drawn defense).
     */
    fun submitDefense(defPlayId: String, elapsed: Int, pkg: DefPackage? = null): SnapOutcome {
        if (awaiting !is Pending.DefenseCall) return ignoredInput()
        awaiting = null
        actions += GameAction(GameAction.DEF, defPlayId, elapsed, n = pkg?.let { it.ordinal + 1 } ?: 0)
        userPackage = pkg
        val play = PreSnap.adjust(defPlay(defPlayId), defAdjust)
        // The offense reads the look the defense showed when it lined up; a later check is a disguise.
        val look = DefLook.of(lineUp?.takeIf { !it.offense }?.let { defPlay(it.playId).category } ?: play.category, defenseTeam.defTendencies)
        if (phase == Phase.PAT) prepareTry() else prepareSnap()
        val lineNote = defenseLineCheck(play)
        fun noted(o: SnapOutcome) = if (lineNote == null) o else o.copy(text = "$lineNote ${o.text}")
        if (phase == Phase.PAT) return noted(twoPointSnap(aiOffCall!!, play, look, user = true))
        AiCoach.maybeTimeout(this)?.let { side -> timeoutInner(side) }
        val tempo = AiCoach.tempo(this)
        applyPreSnapRunoff(tempo, elapsed)
        return noted(runScrimmage(aiOffCall!!, play, look, true, tempo = tempo))
    }

    // ---------- at the line ----------

    /** The user's side lined up in its call, waiting for the snap. Null until a play is called. */
    var lineUp: LineUp? = null
        private set
    /** Hot routes set at the line for the coming snap. */
    private var offAdjust: Map<String, HotRoute> = emptyMap()
    private var defAdjust = DefAdjust()
    /** Added to the offense's edge on the coming snap by what happened at the line. */
    private var lineEdge = 0.0

    /**
     * Line up in the called play: on offense [id] is the play, on defense the defensive call. Both teams then
     * stand in formation until the snap. The computer defense may shift against the formation (when it knows
     * your habits from it), and a computer quarterback may check to a better play against your look.
     * Returns false when the game isn't waiting for a call, or the user is already lined up.
     */
    fun lineUp(id: String, flipped: Boolean = false, tempo: Tempo = Tempo.NORMAL): Boolean {
        if (lineUp != null) return false
        val a = awaiting
        if (a !is Pending.OffenseCall && a !is Pending.DefenseCall) return false
        actions += GameAction(GameAction.LINEUP, id, flag = flipped, n = tempo.ordinal)
        if (phase == Phase.PAT) prepareTry() else prepareSnap()
        if (a is Pending.OffenseCall) {
            val play = offPlay(id)
            var note: String? = null
            var checked = false
            if (phase == Phase.SCRIMMAGE && !twoPointTry && learningAgainstUser()) {
                checked = true
                val sit = Situation.of(down, distance)
                TendencyLearning.formationCheck(tendencies, play.formation, aiDefCall!!.category, sit, tempo, defenseTeam.defenseCoach, scoutRng.nextDouble())?.let { newCall ->
                    aiDefCall = AiCoach.defPlayFor(newCall, defenseTeam, scoutRng)
                    shownLook = DefLook.of(newCall, defenseTeam.defTendencies)
                    cachedAdvice = null
                    val (runs, passes) = tendencies.formationRunPass(play.formation)
                    val what = if (runs >= passes) "run" else "throw"
                    note = "The defense shifts after seeing ${play.formation.label}: they know you $what from it."
                    tendencies.checks++
                    tendencies.checkQuarters += quarter
                    tendencies.checkNotes += note!!
                    log += note!!
                }
            }
            lineUp = LineUp(true, id, flipped, tempo, note, checked)
        } else {
            val shown = defPlay(id).category
            val before = aiOffCall
            aiOffCall = qbReads(shown, 1.0) ?: aiOffCall
            val note = if (aiOffCall !== before) "${offenseTeam.qb.shortName} sees your look and checks at the line!" else null
            note?.let { log += it }
            lineUp = LineUp(false, id, note = note)
        }
        return true
    }

    /** Hot routes for the coming snap (recorded just before it). Ignored unless lined up on offense. */
    fun adjustOffense(hot: Map<String, HotRoute>) {
        if (lineUp?.offense != true || hot.isEmpty()) return
        actions += GameAction(GameAction.PRESNAP, PreSnap.encodeOffense(hot))
        offAdjust = hot
    }

    /** Blitz changes for the coming snap (recorded just before it). Ignored unless lined up on defense. */
    fun adjustDefense(adj: DefAdjust) {
        if (lineUp?.offense != false || !adj.any) return
        actions += GameAction(GameAction.PRESNAP, PreSnap.encodeDefense(adj))
        defAdjust = adj
    }

    /** The field before the snap if the user's offense ran [play] ([flipped]) from here: both teams in their spots. */
    fun linePicture(play: OffPlay, flipped: Boolean): List<Triple<String, Boolean, Pt>> {
        val d = aiDefCall ?: Playbook.def("c3_sky")
        val look = shownLook ?: DefLook.of(d.category, emptySet())
        return resolver.preSnapPicture(context(OffenseCall(play, flipped), d, false), look)
    }

    /** The field before the snap with the user's defense in [play]. */
    fun linePicture(play: DefPlay): List<Triple<String, Boolean, Pt>> {
        val off = aiOffCall ?: return emptyList()
        return resolver.preSnapPicture(context(off, play, false), DefLook.of(play.category, defenseTeam.defTendencies))
    }

    /** Who stands in each skill spot of [play] for the user's offense: slot to "WR Smith". */
    fun lineNames(play: OffPlay, flipped: Boolean): Map<String, String> {
        val d = aiDefCall ?: Playbook.def("c3_sky")
        return resolver.offenseSlots(context(OffenseCall(play, flipped), d, false)).associate { it.key to "${it.label} ${it.player.shortName}" }
    }

    /** The computer offense's quarterback reads the user's defensive look. */
    private fun qbReads(shown: DefCall, scale: Double): OffenseCall? {
        val call = aiOffCall ?: return null
        val qb = offenseTeam.qb.ratings
        return PreSnap.qbCheck(call, shown, qb.decisions, offenseTeam.offenseCoach, ballOn >= 90, lineRng.nextDouble(), scale)
    }

    /** At the snap of a lined-up offense: did an audible or a hot route get lost in the noise? Sets [lineEdge]. */
    private fun offenseLineCheck(playId: String, flipped: Boolean): String? {
        val lu = lineUp?.takeIf { it.offense } ?: return null
        val audible = playId != lu.playId || flipped != lu.flipped
        val noise = if (possession == TeamSide.AWAY && !setup.neutralSite) crowdNoise() else 0.0
        val qb = offenseTeam.qb.ratings
        val p = PreSnap.bustChance(audible, offAdjust.size, noise, (qb.decisions + qb.awareness) / 2)
        if (p <= 0.0 || lineRng.nextDouble() >= p) return null
        lineEdge = -PreSnap.BUST_EDGE
        return if (audible) "Not everyone heard the audible!" else "A receiver missed the hot route!"
    }

    /**
     * At the snap of a lined-up defense: a check at the line can be missed by a defender, and the quarterback may
     * spot the new look and check again. Sets [lineEdge].
     */
    private fun defenseLineCheck(play: DefPlay): String? {
        val lu = lineUp?.takeIf { !it.offense } ?: return null
        val shown = defPlay(lu.playId)
        val changes = (if (play.id != shown.id) 1 else 0) + (if (defAdjust.blitz != BlitzAdjust.NONE) 1 else 0) + (if (defAdjust.flip) 1 else 0)
        if (changes == 0) return null
        val notes = mutableListOf<String>()
        if (play.category != shown.category) {
            val before = aiOffCall
            aiOffCall = qbReads(play.category, 0.5) ?: aiOffCall
            if (aiOffCall !== before) notes += "${offenseTeam.qb.shortName} sees the late shift and checks again!"
        }
        val smarts = (defenseTeam.defenseCoach + defenseTeam.lbs.first().ratings.awareness) / 2
        if (lineRng.nextDouble() < PreSnap.bustChance(false, changes, 0.0, smarts)) {
            lineEdge = PreSnap.BUST_EDGE
            notes += "Busted coverage: not everyone got the check!"
        }
        notes.forEach { log += it }
        return notes.joinToString(" ").ifEmpty { null }
    }

    // ---------- clock management ----------

    /** On a scrimmage down the user calls on offense (not a two-point try). */
    private fun userOffenseSnap() = awaiting is Pending.OffenseCall && phase == Phase.SCRIMMAGE && !twoPointTry

    /** Spiking is offered while the clock runs in regulation, before 4th down. */
    val canSpike get() = phase == Phase.SCRIMMAGE && !twoPointTry && clockRunning && overtime == 0 && down < 4 && clock > 1

    /**
     * Run the clock down to 0:03 and call timeout: head coach only, with a timeout left, the clock running and
     * close enough to 0:03 that the play clock gets it there.
     */
    val canBleed get() = phase == Phase.SCRIMMAGE && !twoPointTry && userOnOffense && setup.userBigDecisions && overtime == 0 &&
        clockRunning && clock > BLEED_TO + 1 && clock - BLEED_TO < playClockSeconds && timeouts(possession) > 0

    /** True when kneeling on every down left runs out the clock, whatever the defense does with its timeouts. */
    val kneelEndsIt get() = phase == Phase.SCRIMMAGE && !twoPointTry && overtime == 0 &&
        (quarter == 2 || quarter == 4) && AiCoach.canKneelOut(this)

    /** Victory formation: the quarterback takes a knee. With the clock running, the play clock runs all the way down first. */
    fun submitKneel(elapsed: Int): SnapOutcome {
        if (!userOffenseSnap()) return ignoredInput()
        awaiting = null
        actions += GameAction(GameAction.KNEEL, elapsed = elapsed)
        prepareSnap()
        // The other sideline can still stop the clock first.
        AiCoach.maybeTimeout(this)?.let { side -> timeoutInner(side) }
        runOffPreSnap(max(elapsed, playClockSeconds - 1))
        expiredBeforeSnap()?.let { return it }
        return kneel(user = true)
    }

    /** Spike the ball: a quick snap thrown into the ground. It costs a down and stops the clock. */
    fun submitSpike(elapsed: Int): SnapOutcome {
        if (!userOffenseSnap() || !canSpike) return ignoredInput()
        awaiting = null
        actions += GameAction(GameAction.SPIKE, elapsed = elapsed)
        runOffPreSnap(max(elapsed, SPIKE_SETUP_SECONDS))
        expiredBeforeSnap()?.let { return it }
        return spike(user = true)
    }

    /**
     * Let the clock run down to 0:03 (as far as the play clock allows), then call timeout, so there is time for one
     * last play or kick. Returns false when it isn't allowed now.
     */
    fun bleedAndTimeout(): Boolean {
        if (!userOffenseSnap() || !canBleed) return false
        actions += GameAction(GameAction.BLEED)
        awaiting = null
        bleed(possession)
        return true
    }

    /** Run the clock to 0:03 and call timeout (stops early at the two-minute timeout, which saves the timeout). */
    private fun bleed(side: TeamSide) {
        val from = clock
        runOffPreSnap(clock - BLEED_TO)
        val t = "${team(side).info.abbr} lets the clock run from ${fmtClock(from)} to ${fmtClock(clock)}."
        log += t
        if (clockRunning) timeoutInner(side)
    }

    /**
     * Let the play clock run down to :03, then call timeout: burns clock now and still leaves time to set up the
     * next play. Head coach only, with a timeout left and the clock running far enough from 0:00 (closer in, use
     * [bleedAndTimeout]). If the clock reaches the two-minute timeout first, that stops it and the timeout is saved.
     */
    val canTimeoutAtThree get() = userOffenseSnap() && setup.userBigDecisions && overtime == 0 && clockRunning &&
        timeouts(possession) > 0 && clock - clockFloor() > (if (clockFloor() > 0) 0 else playClockSeconds - SNAP_AT)

    fun timeoutAtThree(): Boolean {
        if (!canTimeoutAtThree) return false
        actions += GameAction(GameAction.LATE_TO)
        awaiting = null
        val from = clock
        runOffPreSnap(playClockSeconds - SNAP_AT)
        val t = "${offenseTeam.info.abbr} lets the play clock run to :03 (game clock ${fmtClock(from)} to ${fmtClock(clock)})."
        log += t
        if (clockRunning) timeoutInner(possession)
        return true
    }

    /**
     * Fake spike: the quarterback signals the spike, the offense hurries to the line, and he throws instead. If the
     * defense relaxes it's a big edge; the second time in a game they rarely fall for it. Offered whenever a spike is.
     */
    fun submitFakeSpike(elapsed: Int): SnapOutcome {
        if (!userOffenseSnap() || !canSpike) return ignoredInput()
        awaiting = null
        actions += GameAction(GameAction.FAKE_SPIKE, elapsed = elapsed)
        prepareSnap()
        runOffPreSnap(max(elapsed, SPIKE_SETUP_SECONDS))
        expiredBeforeSnap()?.let { return it }
        return fakeSpike(user = true, def = aiDefCall!!, look = shownLook!!)
    }

    private val fakeSpikesRun = mutableMapOf<TeamSide, Int>()
    /** Added to the next snap's familiarity (negative helps the offense): set by a fake spike. */
    private var familiarityShift = 0.0
    /** Put in front of the next snap's play-by-play line (a fake spike). */
    private var playNote: String? = null

    /** The quick throw off a fake spike: a fade near the goal line, quick outs to the sideline elsewhere. */
    private fun fakeSpikePlay(): OffPlay = Playbook.off(if (ballOn >= 80) "fades" else "quick_outs")

    private fun fakeSpike(user: Boolean, def: DefPlay, look: DefLook, withAnimation: Boolean = true): SnapOutcome {
        val side = possession
        val seen = fakeSpikesRun[side] ?: 0
        val fooled = trickRng.nextDouble() < (0.7 - 0.35 * seen).coerceAtLeast(0.1)
        familiarityShift = if (fooled) -FAKE_SPIKE_EDGE else 0.3
        val lead = if (fooled) "Fake spike! The defense relaxes." else "Fake spike, but the defense doesn't bite."
        playNote = lead
        val before = plays.size
        val out = runScrimmage(OffenseCall(fakeSpikePlay(), false), def, look, user, withAnimation, Tempo.HURRY)
        // A flag before the snap (a false start) means the defense never saw the fake.
        val snapped = plays.drop(before).any { it.kind == PlayKind.SCRIMMAGE }
        playNote = null
        familiarityShift = 0.0
        if (!snapped) return out
        fakeSpikesRun[side] = seen + 1
        return if (out.text.startsWith("Fake spike")) out else out.copy(text = "$lead ${out.text}")
    }

    // ---------- hard count ----------

    /** Where the user can run a hard count bluff: their offense's play call or the head coach's 4th-down card, once a down. */
    private fun userBluffSpot(): Boolean {
        if (phase != Phase.SCRIMMAGE || twoPointTry || !userOnOffense || plays.size == hardCountKey) return false
        val a = awaiting
        return a is Pending.OffenseCall || (a is Pending.FourthDown && !a.suggestOnly)
    }

    /** Hard count, then timeout if nobody jumps: head coach only, with a timeout left. */
    val canHardCountTimeout get() = userBluffSpot() && setup.userBigDecisions && timeouts(possession) > 0

    /** Hard count, then take the delay of game if nobody jumps (5 yards back: room for the punter). */
    val canHardCountDelay get() = userBluffSpot()

    /** The chance the defense jumps at a hard count bluff right now (for the screen). */
    fun hardCountOdds(): Double = HardCount.bluffJump(offenseTeam.qb, defenseTeam, crowdNoise(), hardCountsUsed[possession] ?: 0, distance)

    /**
     * Line up as if going for it and try to draw the defense offside with a hard count, with no plan to snap. If
     * nobody bites, call timeout or take the delay of game. Afterwards the down is decided again (4th-down card or
     * play call). Ignored (nothing recorded) when it isn't allowed now.
     */
    fun hardCountThen(then: HardCountThen): SnapOutcome {
        val ok = if (then == HardCountThen.TIMEOUT) canHardCountTimeout else canHardCountDelay
        if (!ok) return ignoredInput()
        awaiting = null
        actions += GameAction(GameAction.HARD_COUNT_THEN, n = then.ordinal)
        return hardCountBluff(then, user = true)
    }

    private fun hardCountBluff(then: HardCountThen, user: Boolean): SnapOutcome {
        if (drive == null) openDrive()
        clearPrepared()
        val side = possession
        val abbr = offenseTeam.info.abbr
        val wasRunning = clockRunning
        val noise = crowdNoise()
        val used = hardCountsUsed[side] ?: 0
        hardCountsUsed[side] = used + 1
        // The quarterback barks until the play clock is nearly out.
        val bark = playClockSeconds - 3
        runOffPreSnap(bark)
        expiredBeforeSnap()?.let { return it }
        val jump = HardCount.bluffJump(offenseTeam.qb, defenseTeam, noise, used, distance)
        val flinch = HardCount.flinch(offenseTeam, noise, bluff = true)
        val roll = trickRng.nextDouble()
        val downBefore = down
        if (roll >= jump + flinch) {
            val lead = HardCount.nobodyBites(abbr)
            val out = if (then == HardCountThen.TIMEOUT && timeouts(side) > 0) {
                timeoutInner(side, lead)
                SnapOutcome("$lead Timeout, $abbr.", null, setOf(GameEvent.TIMEOUT), ballOn, side, user)
            } else {
                delayPenalty(deliberate = true, lead = lead, preRun = 3, wasRunning = wasRunning)
            }
            hardCountKey = plays.size
            return out
        }
        val b = snapshot()
        val before = ballOn
        val events = mutableSetOf(GameEvent.PENALTY)
        var text: String
        val flinched = roll >= jump
        if (!flinched) {
            ballOn = halfTheDistance(5)
            val gained = ballOn - before
            stats(side.other()).let { it.penalties++; it.penaltyYds += gained }
            text = "$abbr goes to the hard count and the defense jumps! ${HardCount.jumpText(trickRng.nextInt(3))}, 5 yards."
            if (gained >= distance) { newFirstDown(events); text += " First down." } else distance -= gained
            clockRunning = false
        } else {
            ballOn = halfTheDistance(-5)
            distance += before - ballOn
            stats(side).let { it.penalties++; it.penaltyYds += before - ballOn }
            text = "$abbr goes to the hard count, but its own line flinches. False start, 5 yards."
            events += GameEvent.FALSE_START
            clockRunning = false
            if (wasRunning) tenSecondRunoff()?.let { text += " $it" }
            if (noise >= 0.4) { if (side == TeamSide.HOME) homeCrowdPenalties++ else awayCrowdPenalties++ }
        }
        if (pulse.react(events, side, downBefore, flinched, quarter, homeScore, awayScore)) events += GameEvent.CROWD_SURGE
        log += text
        record(b, PlayKind.PENALTY, text, events, user = user)
        hardCountKey = plays.size
        val end = endOfPeriodIfNeeded(null)
        if (end != null) clearPrepared()
        return SnapOutcome(listOfNotNull(text, end?.text).joinToString(" "), null, events + (end?.events ?: emptySet()), before, side, user)
    }

    /**
     * Does the offense use a hard count on this snap? The user's flag for their own offense (used up by the snap);
     * otherwise the computer's choice. Never on a silent count's loud road snaps or a fake spike.
     */
    private fun snapHardCount(): Boolean {
        if (playNote != null) return false
        if (possession == setup.userSide && callsOffense && mode != PlayMode.QUICK_SIM) {
            val on = hardCountNext
            hardCountNext = false
            return on
        }
        return AiCoach.wantsHardCount(this, trickRng)
    }

    /** The ball carrier's sideline plan for this snap: the user's own call, else what a smart player does. */
    private var userSideline = Sideline.AUTO
    private fun sidelineNow(): Sideline =
        if (userOnOffense && userSideline != Sideline.AUTO) userSideline else AiCoach.sideline(this)

    /** One snap that isn't a called play (kneel or spike): the shared bookkeeping. */
    private fun clockSnap(user: Boolean, kneel: Boolean): SnapOutcome {
        if (drive == null) openDrive()
        val b = snapshot()
        val beforeBall = ballOn
        val beforePoss = possession
        val clockBefore = clock
        val wasDown = down
        clearPrepared()
        forcedGo = false
        fourthSuggested = false
        drive?.let { it.plays++ }
        val ts = stats(possession)
        ts.plays++
        drivePlays++
        val qb = offenseTeam.qb
        val line = playerStats.getOrPut(qb.id) { StatLine() }
        val events = mutableSetOf<GameEvent>()
        var text: String
        val yards: Int
        if (kneel) {
            yards = if (ballOn > 1) -1 else 0
            clock = max(0, clock - KNEEL_SECONDS)
            line.rushAtt++; line.rushYds += yards
            ts.rushAtt++; ts.rushYds += yards
            ballOn += yards
            distance -= yards
            text = "${qb.shortName} takes a knee."
            clockRunning = overtime == 0
        } else {
            yards = 0
            clock = max(0, clock - 1)
            line.passAtt++
            ts.passAtt++
            events += GameEvent.INCOMPLETE
            text = "${qb.shortName} spikes it to stop the clock at ${fmtClock(clock)}."
            clockRunning = false
        }
        down++
        if (wasDown == 3) ts.thirdAtt++
        if (wasDown == 4) ts.fourthAtt++
        if (down > 4) {
            text += " Turnover on downs."
            events += GameEvent.TURNOVER
            closeDrive("Downs")
            changePossession(100 - ballOn)
            clockRunning = false
        } else text += twoMinuteNote(clockBefore)
        log += text
        record(b, PlayKind.SCRIMMAGE, text, events, if (kneel) PlayType.RUN else PlayType.INCOMPLETE, yards, null, user)
        val end = endOfPeriodIfNeeded(null)
        return SnapOutcome(listOfNotNull(text, end?.text).joinToString(" "), null, events + (end?.events ?: emptySet()), beforeBall, beforePoss, user)
    }

    private fun kneel(user: Boolean) = clockSnap(user, kneel = true)
    private fun spike(user: Boolean) = clockSnap(user, kneel = false)

    /** What an input returns when the game wasn't waiting for it: nothing happened and nothing was recorded. */
    private fun ignoredInput() = SnapOutcome("", null, emptySet(), ballOn, possession, false, ignored = true)

    /** The user's 4th-down call. Returns null when going for it (then call the play) or when no 4th-down call was asked for. */
    fun decideFourth(choice: FourthDownChoice): SnapOutcome? {
        if (awaiting !is Pending.FourthDown) return null
        awaiting = null
        actions += GameAction(GameAction.FOURTH, n = choice.ordinal)
        fourthByUser = setup.userBigDecisions
        return decideFourthInner(choice)
    }

    /**
     * Can the user kick a field goal now, before 4th down? Only at the play-call screen on 1st to 3rd down, when
     * the user calls this offense and makes the head coach's big decisions (as on 4th down), from no farther
     * than the 4th-down card allows ([MAX_FIELD_GOAL]).
     */
    fun canKickFieldGoalEarly(): Boolean =
        awaiting is Pending.OffenseCall && phase == Phase.SCRIMMAGE && down < 4 && userOnOffense && callsOffense &&
            setup.userBigDecisions && fgDistance() <= MAX_FIELD_GOAL

    /** When the screen offers the early field goal: in range with under [EARLY_FG_SECONDS] left in a half, or in overtime. */
    fun earlyFieldGoalOffered(): Boolean =
        canKickFieldGoalEarly() && (overtime > 0 || ((quarter == 2 || quarter == 4) && clock <= EARLY_FG_SECONDS))

    /**
     * The user sends out the field goal team on 1st to 3rd down (the last play of a half, or a kick in overtime).
     * With the clock running, the [elapsed] real seconds spent deciding run off, and the kick team needs at least
     * [AiCoach.KICK_UNIT_RUSH_SECONDS] to hurry on; if the half runs out first, there is no kick.
     * Ignored (nothing recorded) unless [canKickFieldGoalEarly].
     */
    fun kickFieldGoalEarly(elapsed: Int = 0): SnapOutcome {
        if (!canKickFieldGoalEarly()) return ignoredInput()
        awaiting = null
        actions += GameAction(GameAction.EARLY_FG, elapsed = elapsed)
        clearPrepared()
        if (clockRunning && overtime == 0) {
            val runoff = max(elapsed, AiCoach.KICK_UNIT_RUSH_SECONDS)
            if (clock <= runoff) {
                clock = 0
                clockRunning = false
                val t = "The field goal team can't get set before time runs out."
                log += t
                return endOfPeriodIfNeeded(t) ?: SnapOutcome(t, null, emptySet(), ballOn, possession, true)
            }
            clock -= runoff
        }
        return fieldGoal()
    }

    private var fourthSuggested = false
    /** Last OC suggestion result, for the screen. */
    var lastSuggestion: String? = null; private set

    private fun decideFourthInner(pick: FourthDownChoice): SnapOutcome? {
        var choice = pick
        if (!setup.userBigDecisions) {
            // OC suggestion: the head coach makes the call.
            val own = AiCoach.fourthDown(this)
            // Head coaches are slower to sign off on a fake.
            val listens = choice == own || (choice.isPunt && own.isPunt) || rng.nextInt(100) < (if (choice.isFake) setup.ocTrust * 6 / 10 else setup.ocTrust)
            choice = if (listens) choice else own
            lastSuggestion = if (listens) "Head coach agrees: ${choice.label.lowercase()}." else "Head coach overrules you: ${choice.label.lowercase()}."
            log += lastSuggestion!!
            fourthSuggested = true
        }
        return decideFourthApply(choice)
    }

    private fun decideFourthApply(choice: FourthDownChoice): SnapOutcome? = when (choice) {
        FourthDownChoice.GO -> { forcedGo = true; null }
        FourthDownChoice.PUNT, FourthDownChoice.POOCH_PUNT, FourthDownChoice.COFFIN_CORNER -> punt(choice.puntKind)
        FourthDownChoice.FIELD_GOAL -> fieldGoal()
        FourthDownChoice.FAKE_PUNT -> fakeKick(punt = true)
        FourthDownChoice.FAKE_FIELD_GOAL -> fakeKick(punt = false)
    }

    private var forcedGo = false
    private var overAnnounced = false
    /** The user's return call for the coming kick (null: the staff calls it). */
    private var returnCall: ReturnCall? = null
    /** The user has answered the icing question for the coming kick. */
    private var iceAsked = false
    /** A timeout was just called to ice the kicker. */
    private var iced = false

    /**
     * Kick or go for two. Going for two sets up the try; if the user calls the offense the next [pending] asks for
     * the play (otherwise the staff calls it on [simNext]).
     */
    fun decidePat(choice: PatChoice): SnapOutcome {
        if (awaiting !is Pending.Pat) return ignoredInput()
        awaiting = null
        actions += GameAction(GameAction.PAT, n = choice.ordinal)
        if (overtime == 0) moment(MomentKind.TRY, possession, true, choice.name, byUser = true)
        if (choice == PatChoice.KICK) return pat()
        setUpTry()
        val t = "${offenseTeam.info.abbr} goes for two."
        log += t
        return SnapOutcome(t, null, emptySet(), ballOn, possession, true)
    }

    /**
     * Halftime: the head coach can change who calls offense/defense; everyone can adjust the game plan, give a
     * speech and set how the staff calls their side(s) in the second half ([halftimeScope]). [choices] null keeps
     * the staff's halftime defaults (games recorded before speeches existed); [matchups] (when given) replaces the
     * matchup adjustments for the second half.
     */
    fun halftimeChanges(callOffense: Boolean, callDefense: Boolean, plan: Set<GamePlanPoint>,
                        matchups: Set<MatchupAdjustment>? = null, choices: HalftimeChoices? = null) {
        // Only at halftime, and once: it ends the halftime break (nothing is recorded otherwise).
        if (!atHalftime || isOver) return
        val plan3 = plan.take(3).toSet()
        val head = (plan3.map { it.name } + (if (matchups != null) listOf(MATCHUP_MARK) + matchups.map { it.name } else emptyList())).joinToString(",")
        val id = if (choices == null) head else Halftime.encode(head, choices)
        actions += GameAction(GameAction.HALF, id, flag = callOffense, n = if (callDefense) 1 else 0)
        if (setup.userBigDecisions) { callsOffense = callOffense; callsDefense = callDefense }
        val me = team(setup.userSide)
        me.gamePlan = plan3
        if (matchups != null) me.liveMatchups = MatchupAdjustment.capped(matchups)
        if (choices != null) {
            val scope = halftimeScope()
            if (Side.OFFENSE in scope) me.offStyle = choices.offStyle
            if (Side.DEFENSE in scope) me.defStyle = choices.defStyle
            val diff = score(setup.userSide) - score(setup.userSide.other())
            val r = Halftime.speak(choices.speech, choices.fix?.takeIf { it.side in scope }, diff, me.chemistry, halftimeRng)
            if (Side.OFFENSE in scope) me.liftOff = r.lift
            if (Side.DEFENSE in scope) me.liftDef = r.lift
            if (r.fix != null) { me.fix = r.fix; me.fixLift = r.fixLift } else if (me.fix?.side in scope) { me.fix = null; me.fixLift = 0.0 }
            userSpeech = r
            if (choices.speech != HalftimeSpeech.NONE) log += "Halftime: ${me.info.abbr} - ${r.text}"
        }
        atHalftime = false
    }

    /**
     * The sides of the ball the user's halftime speech and styles reach: a head coach (or anyone calling both or
     * neither side) talks to the whole team; a coordinator to his own side.
     */
    fun halftimeScope(): Set<Side> = when {
        setup.userBigDecisions -> setOf(Side.OFFENSE, Side.DEFENSE)
        setup.userCallsOffense && !setup.userCallsDefense -> setOf(Side.OFFENSE)
        setup.userCallsDefense && !setup.userCallsOffense -> setOf(Side.DEFENSE)
        else -> setOf(Side.OFFENSE, Side.DEFENSE)
    }

    /** Halftime speeches roll their own dice, so they never shift what happens on the field. */
    private val halftimeRng = Random(setup.seed xor 0x4A1F71L)

    /** What the user's halftime speech did (null before one is given). */
    var userSpeech: SpeechResult? = null; private set

    /** What the computer staffs did at halftime, per team: speech result and second-half styles (for the press box note). */
    val staffHalftime = mutableMapOf<TeamSide, SpeechResult>()

    /** Both staffs' halftime adjustments as the half ends. The user's own choices (if any) come after and replace them. */
    private fun staffAdjustAtHalf() {
        for (side in TeamSide.entries) {
            val t = team(side)
            val diff = score(side) - score(side.other())
            val (speech, fix) = Halftime.aiSpeech(diff, t.chemistry, stats(side), stats(side.other()))
            val r = Halftime.speak(speech, fix, diff, t.chemistry, halftimeRng)
            t.liftOff = r.lift; t.liftDef = r.lift; t.fix = r.fix; t.fixLift = r.fixLift
            t.offStyle = Halftime.aiOffStyle(diff)
            t.defStyle = Halftime.aiDefStyle(diff, stats(side.other()))
            staffHalftime[side] = r
        }
    }

    /** Switch between Full game and Key moments (or Quick sim the rest). */
    fun changeMode(m: PlayMode) {
        // A replay asks [pending] before every input, and asking has side effects (the computer's prepared call, a
        // 4th-down decision): ask here too, so the live game and its replay stay the same.
        pending()
        actions += GameAction(GameAction.MODE, n = m.ordinal)
        mode = m
        awaiting = null
    }

    /**
     * Timeout for the user's team. Returns false (nothing recorded) if none are left, the game is over, or the
     * computer manages that side's timeouts (the user isn't its head coach).
     */
    fun callTimeout(side: TeamSide): Boolean {
        if (timeouts(side) <= 0 || phase == Phase.OVER || aiOwnsTimeouts(side)) return false
        actions += GameAction(GameAction.TIMEOUT, n = side.ordinal)
        // A timeout sends everyone back to the huddle: the next call lines up again.
        lineUp = null
        return timeoutInner(side)
    }

    /** True when the user is a coordinator who can ask the computer head coach for a timeout right now. */
    val canAskForTimeout: Boolean
        get() = phase != Phase.OVER && mode != PlayMode.QUICK_SIM && aiOwnsTimeouts(setup.userSide) && timeouts(setup.userSide) > 0

    /**
     * A coordinator asks the head coach for a timeout over the headset, the way real coordinators do. The computer
     * head coach says yes unless it hurts the team ([AiCoach.grantsTimeout]). Returns the head coach's answer for the
     * screen (the clock stops if he agreed), or null if the user can't ask now (nothing is recorded).
     */
    fun askForTimeout(): String? {
        if (!canAskForTimeout) return null
        val side = setup.userSide
        actions += GameAction(GameAction.ASK_TIMEOUT)
        val no = AiCoach.refuseTimeout(this, side)
        if (no != null) {
            val t = "HC: \"$no\""
            log += t
            return t
        }
        lineUp = null
        timeoutInner(side, "Coordinator asks for time.")
        return "HC: \"Take it.\" Timeout, ${team(side).info.abbr}. Clock stopped."
    }

    private fun timeoutInner(side: TeamSide, lead: String? = null): Boolean {
        if (side == TeamSide.HOME) homeTimeouts-- else awayTimeouts--
        clockRunning = false
        setup.home.rest(Rotation.TIMEOUT_RECOVERY); setup.away.rest(Rotation.TIMEOUT_RECOVERY)
        subWindow = true
        val t = listOfNotNull(lead, "Timeout, ${team(side).info.abbr}.").joinToString(" ")
        log += t
        record(snapshot(false), PlayKind.TIMEOUT, t, setOf(GameEvent.TIMEOUT))
        return true
    }

    /** Real-time clock ran out while choosing. */
    fun expireClock(): SnapOutcome {
        if (!awaitingCall() || !clockRunning || overtime > 0) return ignoredInput()
        awaiting = null
        actions += GameAction(GameAction.EXPIRE)
        clock = 0
        clockRunning = false
        clearPrepared()
        return endOfPeriodIfNeeded("Time runs out.") ?: SnapOutcome("Time runs out.", null, emptySet(), ballOn, possession, true)
    }

    private fun awaitingCall() = awaiting is Pending.OffenseCall || awaiting is Pending.DefenseCall

    /** Play clock hit zero: delay of game. */
    fun delayOfGame(): SnapOutcome {
        if (!awaitingCall()) return ignoredInput()
        awaiting = null
        actions += GameAction(GameAction.DELAY)
        return delayPenalty(deliberate = false)
    }

    /**
     * Take a delay of game on purpose: the whole play clock runs off and the offense backs up 5 yards. Real coaches
     * do it to burn clock when ahead, or on 4th down to give the punter room. Offered on the play-call screen and
     * on the head coach's 4th-down card while the clock is running, once a down.
     */
    val canTakeDelay: Boolean get() {
        if (phase != Phase.SCRIMMAGE || twoPointTry || overtime > 0 || !clockRunning || !userOnOffense || plays.size == delayKey) return false
        val a = awaiting
        return a is Pending.OffenseCall || (a is Pending.FourthDown && !a.suggestOnly)
    }

    fun takeDelay(): SnapOutcome {
        if (!canTakeDelay) return ignoredInput()
        awaiting = null
        actions += GameAction(GameAction.BURN_DELAY)
        return delayPenalty(deliberate = true)
    }

    /** [plays] size right after the last delay taken on purpose (one a down). */
    internal var delayKey = -1; private set

    /**
     * Delay of game, with the real college clock rules. The play clock runs off the game clock first (stopping at
     * the two-minute timeout). Then, if the clock was running: after the two-minute timeout the defense may take a
     * 10-second runoff (if it doesn't, the clock starts on the snap); before it, the clock starts again when the
     * ball is ready, except from punt formation on 4th down, where it starts on the snap.
     */
    private fun delayPenalty(deliberate: Boolean, lead: String? = null, preRun: Int = playClockSeconds, wasRunning: Boolean = clockRunning): SnapOutcome {
        val puntFormation = down == 4
        runOffPreSnap(preRun)
        expiredBeforeSnap()?.let { return it }
        val running = wasRunning && clockRunning
        val b = snapshot()
        val before = ballOn
        // Five yards, or half the distance to the goal when that's less.
        ballOn = if (ballOn - 5 < 1) max(1, ballOn / 2) else ballOn - 5
        distance += before - ballOn
        clockRunning = false
        var t = if (lead != null) "$lead Delay of game on purpose, 5 yards."
            else if (deliberate) "${offenseTeam.info.abbr} takes a delay of game on purpose to burn the play clock. 5 yards." else "Delay of game, 5 yards."
        stats(possession).let { it.penalties++; it.penaltyYds += before - ballOn }
        if (running) {
            if (inTwoMinute()) tenSecondRunoff()?.let { t += " $it" }
            else if (!puntFormation) { clockRunning = true; readyClock = true }
        }
        log += t
        record(b, PlayKind.PENALTY, t, setOf(GameEvent.PENALTY))
        if (deliberate) delayKey = plays.size
        val end = endOfPeriodIfNeeded(null)
        if (end != null) clearPrepared()
        return SnapOutcome(listOfNotNull(t, end?.text).joinToString(" "), null, setOf(GameEvent.PENALTY) + (end?.events ?: emptySet()), before, possession, true)
    }

    private fun applyPreSnapRunoff(tempo: Tempo, elapsed: Int) {
        val min = when (tempo) { Tempo.HURRY -> 6; Tempo.NORMAL -> 12; Tempo.MILK -> playClockSeconds - SNAP_AT }
        runOffPreSnap(max(elapsed, min))
    }

    /**
     * The game clock runs while the offense gets set: at most what the play clock allows, and it stops at the
     * two-minute timeout. Does nothing while the clock is stopped.
     */
    private fun runOffPreSnap(seconds: Int) {
        if (!clockRunning || overtime > 0) return
        val floor = clockFloor()
        clock -= seconds.coerceIn(0, playClockSeconds - 1).coerceAtMost(clock - floor)
        if (floor > 0 && clock == floor) twoMinuteTimeout()
    }

    /** College football's two-minute timeout: the clock stops at 2:00 of each half. */
    private fun twoMinuteTimeout() {
        clockRunning = false
        val t = "Two-minute timeout."
        log += t
        record(snapshot(false), PlayKind.TIMEOUT, t, emptySet())
    }

    /** A play that ran the clock across 2:00 of a half: the clock stops after it for the two-minute timeout. */
    private fun crossedTwoMinutes(clockBefore: Int): Boolean =
        overtime == 0 && (quarter == 2 || quarter == 4) && clockBefore > TWO_MINUTE_MARK && clock in 1..TWO_MINUTE_MARK

    /** After a play (or kick) that ran across 2:00 of a half: the clock stops and the play-by-play notes the two-minute timeout. */
    private fun twoMinuteNote(clockBefore: Int): String {
        if (!crossedTwoMinutes(clockBefore)) return ""
        clockRunning = false
        return " Two-minute timeout."
    }

    /** The clock ran out while the offense got set (the play clock was longer than the game clock). */
    private fun expiredBeforeSnap(): SnapOutcome? {
        if (clock > 0 || overtime > 0) return null
        clockRunning = false
        clearPrepared()
        return endOfPeriodIfNeeded("Time runs out.") ?: SnapOutcome("Time runs out.", null, emptySet(), ballOn, possession, true)
    }

    /** Whether the computer makes this team's timeout calls (it doesn't when the user is the head coach). */
    /** The computer manages this side's timeouts unless the user's head coach does (in a quick sim nobody can, so the computer does). */
    internal fun aiOwnsTimeouts(side: TeamSide) = !(setup.userBigDecisions && side == setup.userSide && mode != PlayMode.QUICK_SIM)

    /**
     * The college 10-second runoff: an offensive foul that stops a running clock in the last minute of a half lets
     * the defense take 10 seconds off. The defense declines when the clock is on the offense's side (late in the
     * game while trailing); a computer offense saves the time with a timeout when it needs it. Afterwards the clock
     * starts on the ready signal. Returns the line for the play-by-play, or null when the rule didn't apply.
     */
    private fun tenSecondRunoff(): String? {
        if (overtime > 0 || !inTwoMinute() || clock <= 0) return null
        val offense = possession
        val lead = score(offense) - score(offense.other())
        if (quarter == 4 && lead > 0) return null
        if (timeouts(offense) > 0 && aiOwnsTimeouts(offense) && (quarter == 2 || lead <= 0) && clock > 10) {
            timeoutInner(offense)
            return "${team(offense).info.abbr} uses a timeout to avoid the 10-second runoff."
        }
        clock -= min(10, clock)
        clockRunning = true
        readyClock = true
        return if (clock == 0) "10-second runoff, and that's time." else "10-second runoff."
    }

    // ---------- AI-driven steps ----------

    /** Advance one step that needs nothing from the user (AI snap, kick, PAT). */
    fun simNext(withAnimation: Boolean = true): SnapOutcome {
        awaiting = null
        actions += GameAction(GameAction.SIM, flag = withAnimation)
        atHalftime = false
        return simNextInner(withAnimation)
    }

    private fun simNextInner(withAnimation: Boolean): SnapOutcome {
        return when (phase) {
            Phase.OVER -> SnapOutcome("Final.", null, setOf(GameEvent.GAME_OVER), ballOn, possession, false)
            Phase.KICKOFF -> kickoff(null)
            Phase.PAT -> {
                if (!twoPointTry) {
                    val two = rules.mustGoForTwo(overtime) || AiCoach.goForTwo(this)
                    moment(MomentKind.TRY, possession, true, (if (two) PatChoice.TWO else PatChoice.KICK).name, byUser = false)
                    if (!two) return pat()
                    setUpTry()
                    // The user calls this side of the try: hand it to the play-call screen.
                    if (userCallsTry() && !fastForward) {
                        val t = "${offenseTeam.info.abbr} goes for two."
                        log += t
                        return SnapOutcome(t, null, emptySet(), ballOn, possession, false)
                    }
                }
                val off = aiOffCall ?: tryOffense()
                val def = aiDefCall ?: tryDefense()
                twoPointSnap(off, def, shownLook ?: DefLook.of(def.category, defenseTeam.defTendencies), user = false, withAnimation = withAnimation)
            }
            Phase.SCRIMMAGE -> {
                if (down < 4 && overtime == 0) AiCoach.endOfHalfKick(this)?.let { plan -> return lastPlayKick(plan, userIce = null) }
                if (down == 4 && !forcedGo && !rules.shootout(overtime) && aiClockPlay() == null) {
                    val choice = AiCoach.fourthDown(this)
                    if (choice != FourthDownChoice.GO && AiCoach.wantsFake(this, choice, fakesRun[possession] ?: 0, trickRng)) {
                        return fakeKick(punt = choice == FourthDownChoice.PUNT)
                    }
                    // 4th and short: line up, try to draw them offside, then kick if nobody bites.
                    if (plays.size != hardCountKey) AiCoach.hardCountBluff(this, choice, trickRng)?.let { return hardCountBluff(it, user = false) }
                    if (choice == FourthDownChoice.PUNT) {
                        // Ahead late: take a delay on purpose first, to burn the play clock and give the punter room.
                        if (plays.size != delayKey && AiCoach.delayBeforePunt(this)) return delayPenalty(deliberate = true)
                        return punt(SpecialTeams.aiPuntKind(this, trickRng))
                    }
                    if (choice == FourthDownChoice.FIELD_GOAL) return fieldGoal()
                }
                forcedGo = false
                // Victory formation or a spike.
                aiClockPlay()?.let { play ->
                    if (play == AiCoach.ClockPlay.SPIKE && AiCoach.wantsFakeSpike(this, fakeSpikesRun[possession] ?: 0, trickRng)) {
                        runOffPreSnap(AI_SPIKE_SECONDS)
                        expiredBeforeSnap()?.let { return it }
                        prepareSnap()
                        val def = aiDefCall ?: AiCoach.defPlayFor(AiCoach.defenseCall(this, rng), defenseTeam, rng)
                        val look = shownLook ?: AiCoach.disguise(def.category, defenseTeam, rng)
                        return fakeSpike(user = false, def = def, look = look, withAnimation = withAnimation)
                    }
                    if (play == AiCoach.ClockPlay.KNEEL) {
                        AiCoach.maybeTimeout(this)?.let { side -> timeoutInner(side) }
                        runOffPreSnap(playClockSeconds - 1)
                    } else runOffPreSnap(AI_SPIKE_SECONDS)
                    expiredBeforeSnap()?.let { return it }
                    return if (play == AiCoach.ClockPlay.KNEEL) kneel(user = false) else spike(user = false)
                }
                // AI clock management at the end of halves.
                AiCoach.maybeTimeout(this)?.let { side -> timeoutInner(side) }
                prepareSnap()
                val tempo = AiCoach.tempo(this)
                if (clockRunning && overtime == 0) {
                    runOffPreSnap(when (tempo) { Tempo.HURRY -> 13; Tempo.NORMAL -> 31; Tempo.MILK -> playClockSeconds - SNAP_AT })
                    if (clock <= 0) {
                        clockRunning = false
                        clearPrepared()
                        endOfPeriodIfNeeded("Time expires.")?.let { return it }
                    }
                }
                val off = aiOffCall ?: aiOffense()
                val def = aiDefCall ?: AiCoach.defPlayFor(AiCoach.defenseCall(this, rng), defenseTeam, rng)
                val look = shownLook ?: AiCoach.disguise(def.category, defenseTeam, rng)
                runScrimmage(off, def, look, false, withAnimation, tempo)
            }
        }
    }

    /** Play out the rest of the game with no user input. */
    fun simToEnd() {
        actions += GameAction(GameAction.END)
        simToEndInner()
    }

    private fun simToEndInner() {
        fastForward = true
        var guard = 0
        while (!isOver && guard++ < 2000) {
            if (phase == Phase.SCRIMMAGE && down == 4) forcedGo = false
            simNextInner(false)
        }
        if (!isOver) phase = Phase.OVER
        closeDrive("End of game")
        fastForward = false
    }

    // ---------- scrimmage ----------

    // ---------- personnel ----------

    /** The user's own pick of defensive personnel for the next snap (null = match the offense). */
    private var userPackage: DefPackage? = null
    /** The tempo the user picked for the next snap on offense. */
    private var userTempo: Tempo? = null
    /** The last scrimmage snap: who had the ball, the offense's personnel and the defense's package, and its play number. */
    private var lastSnap: Triple<TeamSide, Personnel, DefPackage>? = null
    private var lastSnapAt = -1

    /**
     * No-huddle: when the offense snaps again right away with the same players, the defense has no time to
     * sub (in college the defense only gets to match when the offense subs). Returns the package it is stuck in.
     */
    private fun stuckPackage(p: Personnel, tempo: Tempo): DefPackage? {
        val last = lastSnap ?: return null
        if (tempo != Tempo.HURRY || lastSnapAt != plays.size || phase != Phase.SCRIMMAGE || twoPointTry) return null
        return if (last.first == possession && last.second == p) last.third else null
    }

    /** What the defense will most likely send out if your offense calls a play from [p] at [tempo] (for the play picker). */
    fun expectedPackage(p: Personnel, tempo: Tempo): DefPackage =
        stuckPackage(p, tempo) ?: DefPackage.match(p, down, distance, ballOn, DefCall.BASE_ZONE)

    /** Who the defense sends out for this snap. */
    private fun packageFor(off: OffenseCall, def: DefPlay, user: Boolean): DefPackage {
        val userDefends = user && possession != setup.userSide
        val tempo = if (user && possession == setup.userSide) userTempo ?: Tempo.NORMAL else AiCoach.tempo(this)
        val p = off.play.personnel
        return stuckPackage(p, tempo)
            ?: (if (userDefends) userPackage else null)
            ?: def.pkg
            ?: DefPackage.match(p, down, distance, ballOn, def.category)
    }

    private fun context(off: OffenseCall, def: DefPlay, anim: Boolean) = PlayContext(
        offense = offenseTeam, defense = defenseTeam, call = off, defPlay = def, ballOn = ballOn, down = down,
        distance = distance, hostileCrowd = crowdNoise(),
        hurryUp = sidelineNow() == Sideline.GET_OUT,
        stayInBounds = sidelineNow() == Sideline.STAY_IN,
        withAnimation = anim,
        trickSeen = off.play.trick?.let { tricksRun[possession to it] } ?: 0,
        conditions = conditions,
        offenseIsAway = possession == TeamSide.AWAY && !setup.neutralSite,
        silentCount = offenseSilent(),
        preSnapEdge = lineEdge,
        catchesSoFar = { id -> playerStats[id]?.rec ?: 0 },
    )

    /**
     * Coaches pull their starters once a game is out of reach (and send them back if it tightens up),
     * so a blowout ends with backups on the field, like a real Saturday.
     */
    private fun updateResting() {
        for (side in TeamSide.entries) {
            val t = team(side)
            val lead = score(side) - score(side.other())
            val margin = abs(lead)
            val q = if (overtime > 0) 0 else quarter
            val pull = (q == 3 && margin >= 35) || (q == 3 && clock <= 300 && margin >= 28) || (q == 4 && margin >= 24) ||
                (q == 4 && clock <= 420 && margin >= 21)
            val back = margin < 17 || q < 3
            // The user's own sub calls win over the staff's rule; then the staff's change isn't announced.
            val announce = t.subs(Side.OFFENSE) == SubMode.AUTO && t.subs(Side.DEFENSE) == SubMode.AUTO
            // A coach in a bitter feud keeps his starters in and keeps scoring (until it's truly silly).
            val noMercy = t.style.noMercy && side != setup.userSide && lead > 0 && margin < 45
            if (!t.resting && pull && (lead > 0 || margin >= 28) && !noMercy) {
                t.resting = true
                if (announce) log += "${t.info.abbr} sends in the backups."
            } else if (t.resting && back) {
                t.resting = false
                if (announce) log += "${t.info.abbr} puts the starters back in."
            }
        }
    }

    /**
     * Substitutions and the breather between snaps. Hurry-up mid-drive: nobody subs (the defense only gets to when
     * the offense does), and the huddle's short rest is all anyone on the field gets. Returns who is on the field.
     */
    private fun beforeSnapRotation(ctx: PlayContext, look: DefLook, tempo: Tempo): Pair<List<Player>, List<Player>> {
        val allowed = tempo != Tempo.HURRY || subWindow
        subWindow = false
        offenseTeam.rotateBeforeSnap(allowed)
        defenseTeam.rotateBeforeSnap(allowed)
        val off = resolver.offenseSlots(ctx)
        val def = resolver.defenseSlots(ctx, look, off)
        val o = off.map { it.player }
        val d = def.map { it.player }
        offenseTeam.recoverBeforeSnap(o.map { it.id }.toSet(), tempo)
        defenseTeam.recoverBeforeSnap(d.map { it.id }.toSet(), tempo)
        return o to d
    }

    private fun runScrimmage(off: OffenseCall, def: DefPlay, look: DefLook, user: Boolean, withAnimation: Boolean = true, tempo: Tempo = Tempo.NORMAL): SnapOutcome {
        val beforeBall = ballOn
        val beforePoss = possession
        if (drive == null) openDrive()
        val b = snapshot()
        if (down == 4) fourthMoment(FourthDownChoice.GO)
        if (down >= 3 || inTwoMinute()) {
            moment(MomentKind.SNAP, possession, true, off.play.id, user && possession == setup.userSide, off.flipped)
            moment(MomentKind.SNAP, possession.other(), false, def.id, user && possession != setup.userSide)
        }
        val makeAnim = withAnimation || (setup.recordAnims && setup.separateAnimRng && !fastForward && (setup.animateOnly < 0 || setup.animateOnly == plays.size))
        val beforeDown = down
        val beforeDistance = distance
        val clockBefore = clock
        val wasRunning = clockRunning
        val pkg = packageFor(off, def, user)
        userPackage = null; userTempo = null
        var ctx = context(off, def, makeAnim).copy(defPackage = pkg)
        if (snapHardCount()) {
            val used = hardCountsUsed[possession] ?: 0
            hardCountsUsed[possession] = used + 1
            ctx = ctx.copy(
                hardCount = true, silentCount = false,
                hardCountJump = HardCount.snapJump(offenseTeam.qb, defenseTeam, ctx.hostileCrowd, used),
                hardCountFlinch = HardCount.flinch(offenseTeam, ctx.hostileCrowd, bluff = false),
            )
        }
        val onField = beforeSnapRotation(ctx, look, tempo)
        if (user && setup.scouting) {
            val onOffense = possession == setup.userSide
            ctx = ctx.copy(familiarity = if (onOffense)
                tendencies.repetitionPenalty(true, off.play.id, off.concept, defenseTeam.defenseCoach)
                else -tendencies.repetitionPenalty(false, def.id, null, offenseTeam.offenseCoach))
        }
        if (familiarityShift != 0.0) {
            ctx = ctx.copy(familiarity = ctx.familiarity + familiarityShift)
            familiarityShift = 0.0
        }
        val truth = resolver.resolve(ctx, look)
        val snapNo = plays.size
        lastOffer = null
        val reviewed = reviewSnap(truth, snapNo, user, withAnimation)
        val r = reviewed.result
        lastSnap = Triple(possession, off.play.personnel, pkg)
        lastSnapAt = plays.size + 1
        // A pre-snap flag means the defense never saw the trick.
        off.play.trick?.let { t -> if (r.durationSeconds > 0) tricksRun[possession to t] = (tricksRun[possession to t] ?: 0) + 1 }
        if (user) {
            val turnover = r.type == PlayType.INTERCEPTION || r.type == PlayType.FUMBLE_LOST
            val yards = if (r.type == PlayType.PENALTY || r.type == PlayType.INTERCEPTION) 0 else r.yards
            if (r.type != PlayType.PENALTY) tendencies.record(
                CalledSnap(
                    userOnOffense = possession == setup.userSide,
                    playId = if (possession == setup.userSide) off.play.id else def.id,
                    situation = Situation.of(beforeDown, beforeDistance),
                    quarter = quarter,
                    concept = off.concept,
                    formation = off.formation,
                    aim = off.aim,
                    defCall = def.category,
                    yards = yards,
                    success = TendencyTracker.success(beforeDown, beforeDistance, yards, turnover),
                )
            )
        }
        val wasDown = down
        drive?.let { it.plays++ }
        clearPrepared()
        forcedGo = false
        fourthSuggested = false
        val events = mutableSetOf<GameEvent>()
        val offStats = stats(possession)
        // Like real box scores, a flag that wipes out the snap isn't a play.
        if (r.type != PlayType.PENALTY) offStats.plays++
        drivePlays++
        // Everyone on the field pays for the snap (a flag before the snap costs nothing).
        if (r.durationSeconds > 0) {
            offenseTeam.playedSnap(onField.first, r.durationSeconds, r.ballCarrierId, conditions.fatigueMult(defenseIsAway = possession == TeamSide.AWAY))
            defenseTeam.playedSnap(onField.second, r.durationSeconds, null, conditions.fatigueMult(defenseIsAway = possession == TeamSide.HOME))
        }

        clock = max(0, clock - r.durationSeconds)
        // A fake spike that got the snap off says so in the play-by-play.
        var text = playNote?.takeIf { r.durationSeconds > 0 }?.let { "$it ${r.text}" } ?: r.text
        playNote = null
        val tackler = recordStats(r, offStats)
        film.snap(r, offenseTeam, defenseTeam, ::playerOf, ballOn, beforeDown, beforeDistance, tackler)

        when (r.type) {
            PlayType.PENALTY -> {
                events += GameEvent.PENALTY
                val p = r.penalty!!
                stats(if (p.onOffense) possession else possession.other()).let { it.penalties++; it.penaltyYds += abs(p.yards) }
                val newBall = halfTheDistance(p.yards)
                val gained = newBall - ballOn
                ballOn = newBall
                if (p.automaticFirst || gained >= distance) newFirstDown(events) else distance -= gained
                clockRunning = false
                // A false start or delay with the clock running in the last minute: the 10-second runoff.
                if (p.onOffense && r.durationSeconds == 0 && wasRunning) tenSecondRunoff()?.let { text += " $it" }
            }
            PlayType.INTERCEPTION, PlayType.FUMBLE_LOST -> {
                events += GameEvent.TURNOVER
                offStats.turnovers++
                // Where the defense has the ball: [spot] is where it changed hands (100 = in the defense's end zone).
                val spot = (ballOn + r.yards).coerceIn(0, 100)
                val returned = 100 - spot + r.turnoverReturn
                // Caught or recovered in their own end zone and not brought out: touchback.
                val touchback = r.touchback || (spot >= 100 && returned < TOUCHBACK_SPOT)
                val defenseBallOn = if (touchback) TOUCHBACK_SPOT else returned.coerceIn(1, 100)
                if (touchback) { if (!text.contains("ouchback")) text += " Touchback." }
                closeDrive(if (r.type == PlayType.INTERCEPTION) "Interception" else "Fumble", spot.coerceIn(1, 99))
                if (overtime > 0 && defenseBallOn >= 100) {
                    // A defensive touchdown in overtime ends the game.
                    overtimeDefensiveTouchdown(events)
                } else {
                    changePossession(defenseBallOn)
                    if (ballOn >= 100) {
                        touchdown(events)
                        drives.lastOrNull()?.result = "Defensive touchdown"
                    }
                }
                clockRunning = false
            }
            else -> {
                if (r.type == PlayType.SACK) events += GameEvent.SACK
                if (r.type == PlayType.INCOMPLETE) events += GameEvent.INCOMPLETE
                if (r.yards >= 20) events += GameEvent.BIG_PLAY
                if (r.bigHit) events += GameEvent.BIG_HIT
                ballOn += r.yards
                lastBigGain = r.yards >= 15
                if (ballOn >= 100) {
                    touchdown(events)
                } else if (ballOn <= 0) {
                    safety(events)
                    text += " SAFETY!"
                } else if (r.yards >= distance) {
                    newFirstDown(events)
                    clockRunning = !r.clockStops
                    // Last two minutes of a half: the clock stops to move the chains and starts again on the ready signal.
                    if (clockRunning && inTwoMinute() && rules.lateFirstDownStop) readyClock = true
                } else {
                    distance -= r.yards
                    down++
                    clockRunning = !r.clockStops
                    if (down > 4) {
                        text += " Turnover on downs."
                        events += GameEvent.TURNOVER
                        closeDrive("Downs")
                        changePossession(100 - ballOn)
                        clockRunning = false
                    }
                }
                // College rule: out-of-bounds restarts on the ready signal outside the last 2 minutes of a half.
                if (r.clockStops && r.type != PlayType.INCOMPLETE && !inTwoMinute() && phase == Phase.SCRIMMAGE && GameEvent.TOUCHDOWN !in events) {
                    clockRunning = true
                }
            }
        }
        reviewed.text?.let { text += " $it" }
        reviewed.note?.let { events += GameEvent.REVIEW; if (it.overturned) events += GameEvent.OVERTURNED }
        // A lost challenge costs the timeout it was made with.
        reviewed.charge?.let { side ->
            if (side == TeamSide.HOME) homeTimeouts-- else awayTimeouts--
            clockRunning = false
        }
        // Any play that ran across 2:00 brings the two-minute timeout, even one that stopped the clock anyway.
        text += twoMinuteNote(clockBefore)
        if (r.type != PlayType.PENALTY) {
            val converted = GameEvent.FIRST_DOWN in events || (GameEvent.TOUCHDOWN in events && GameEvent.TURNOVER !in events)
            if (wasDown == 3) { offStats.thirdAtt++; if (converted) offStats.thirdConv++ }
            if (wasDown == 4) { offStats.fourthAtt++; if (converted) offStats.fourthConv++ }
        }
        val crowdFlag = r.penalty?.let { it.onOffense && (it.text == "False start" || it.text == "Delay of game") } == true
        if (crowdFlag) {
            events += GameEvent.FALSE_START
            if (ctx.hostileCrowd >= 0.4) { if (beforePoss == TeamSide.HOME) homeCrowdPenalties++ else awayCrowdPenalties++ }
        }
        if (pulse.react(events, beforePoss, beforeDown, crowdFlag, quarter, homeScore, awayScore)) events += GameEvent.CROWD_SURGE
        if (setup.injuries) {
            sidelineUpdates()?.let { text += " $it" }
            injuryOnPlay(r, beforePoss)?.let { text += " $it"; events += GameEvent.INJURY }
        }
        log += text
        record(b, if (r.type == PlayType.PENALTY) PlayKind.PENALTY else PlayKind.SCRIMMAGE, text, events, r.type, r.yards, r.anim, user, who = r)
        val end = endOfPeriodIfNeeded(null)
        val allEvents = events + (end?.events ?: emptySet())
        val fullText = if (end != null) "$text ${end.text}" else text
        if (reviewed.offer != null && !isOver && !atHalftime) { lastOffer = reviewed.offer; offerAt = actions.size }
        return SnapOutcome(fullText, if (withAnimation) r.anim else null, allEvents, beforeBall, beforePoss, user, review = reviewed.note)
    }

    // ---------- replay review and challenges ----------

    /** Snaps the user challenged (filled in by [Replay.replay] before the game is rebuilt). */
    internal val challengedSnaps = mutableSetOf<Int>()
    private val challengesUsed = IntArray(2)
    private val challengesWon = IntArray(2)
    private var lastOffer: ChallengeOffer? = null
    private var offerAt = -1

    /** Challenges this head coach has left: two a game, a third after winning one of the first two. */
    fun challengesLeft(side: TeamSide): Int =
        ((if (challengesWon[side.ordinal] > 0) ReplayReview.MAX_CHALLENGES else ReplayReview.CHALLENGES) - challengesUsed[side.ordinal]).coerceAtLeast(0)
    fun challengesWon(side: TeamSide): Int = challengesWon[side.ordinal]

    private fun canChallenge(side: TeamSide) = phase == Phase.SCRIMMAGE && timeouts(side) > 0 && challengesLeft(side) > 0

    /**
     * A close call on the last snap that went against the user, which the booth didn't stop for: the user (head
     * coach) can challenge it until the next snap. Null otherwise.
     */
    fun challengeOffer(): ChallengeOffer? = lastOffer?.takeIf { offerAt == actions.size && !isOver && !atHalftime }

    /**
     * Throw the challenge flag on the last play. Returns the game rebuilt with the challenge (the review is settled
     * on the challenged snap itself, so the replayed game is exactly this one plus the review), or null if there's
     * nothing to challenge. The caller swaps its game for the returned one.
     */
    fun challenge(): GameSim? {
        val o = challengeOffer() ?: return null
        return Replay.replay(setup, actions + GameAction(GameAction.CHALLENGE, n = o.snapNo))
    }

    private class Reviewed(val result: PlayResult, val note: ReviewNote? = null, val text: String? = null, val charge: TeamSide? = null, val offer: ChallengeOffer? = null)

    /** The ruling that counts for one snap: the booth, a challenge, or the call on the field. */
    private fun reviewSnap(truth: PlayResult, snapNo: Int, user: Boolean, shown: Boolean): Reviewed {
        if (truth.type == PlayType.PENALTY || phase != Phase.SCRIMMAGE) return Reviewed(truth)
        val dice = ReplayReview.dice(setup.seed, snapNo)
        val cc = ReplayReview.closeCall(truth, ballOn, down, distance, dice, (defenseTeam.cbs.take(2) + defenseTeam.safeties.take(2)).map { it.id }) { id -> id?.let { nameOf(it) } ?: "The ball carrier" } ?: return Reviewed(truth)
        val ruled = "Ruled ${cc.fieldShort} on the field"
        if (ReplayReview.boothStops(cc, dice)) {
            return if (cc.overturns) Reviewed(cc.other, ReviewNote(false, null, true, cc.kind),
                "REPLAY REVIEW: $ruled. After review, the ruling is overturned: ${cc.otherShort}.")
            else Reviewed(cc.field, ReviewNote(false, null, false, cc.kind), "REPLAY REVIEW: $ruled. After review, the ruling on the field is upheld.")
        }
        val challenger = if (cc.againstOffense) possession else possession.other()
        if (!canChallenge(challenger)) return Reviewed(cc.field)
        val userDecides = challenger == setup.userSide && setup.userBigDecisions && mode != PlayMode.QUICK_SIM && !fastForward && (user || shown)
        val challenged = if (userDecides) snapNo in challengedSnaps
            else ReplayReview.aiChallenges(cc, dice, timeouts(challenger), quarter >= 4 && abs(homeScore - awayScore) <= 8)
        if (!challenged) {
            if (!userDecides) return Reviewed(cc.field)
            return Reviewed(cc.field, offer = ChallengeOffer(snapNo, cc.kind, cc.fieldShort, cc.otherShort, ReplayReview.hint(cc, dice),
                challengesLeft(challenger), timeouts(challenger)))
        }
        challengesUsed[challenger.ordinal]++
        val who = "${team(challenger).info.abbr} challenges"
        return if (cc.overturns) {
            challengesWon[challenger.ordinal]++
            Reviewed(cc.other, ReviewNote(true, challenger, true, cc.kind),
                "CHALLENGE: $who. $ruled. After review, the ruling is overturned: ${cc.otherShort}. No timeout charged.")
        } else Reviewed(cc.field, ReviewNote(true, challenger, false, cc.kind),
            "CHALLENGE: $who. $ruled. After review, the ruling on the field is upheld. Timeout charged to ${team(challenger).info.abbr}.", charge = challenger)
    }

    // ---------- injuries ----------

    /**
     * Did anyone get hurt on this snap? Roughly 2 to 3 players a game leave the field hurt (both teams together),
     * about half of them only for a few plays; big hits, sacks and runs are riskier than an incompletion. Its own
     * dice, picked by play number, so injuries never change anything else on the field.
     */
    private fun injuryOnPlay(r: PlayResult, offSide: TeamSide): String? {
        if (r.type == PlayType.PENALTY && r.durationSeconds == 0) return null
        val dice = Random(setup.seed * 53 + plays.size * 104_729L + 11)
        val risk = when {
            r.bigHit -> 2.4
            r.type == PlayType.SACK -> 1.8
            r.type == PlayType.RUN || r.type == PlayType.SCRAMBLE -> 1.25
            r.type == PlayType.PASS_COMPLETE -> 1.1
            r.type == PlayType.INCOMPLETE -> 0.55
            else -> 1.0
        }
        val off = team(offSide)
        val def = team(offSide.other())
        val chance = BASE_INJURY_CHANCE * risk * (off.injuryFactor + def.injuryFactor) / 2.0
        if (dice.nextDouble() >= chance) return null
        // Who: the ball carrier and the men around the ball most often.
        val pool = mutableListOf<Triple<Player, TeamSide, Double>>()
        fun add(ps: List<Player>, side: TeamSide, w: Double) = ps.forEach { p -> pool += Triple(p, side, w) }
        add(listOf(off.qb), offSide, if (r.type == PlayType.SACK) 5.0 else 1.0)
        add(listOf(off.rb), offSide, 1.0)
        add(off.wrs, offSide, 0.8); add(off.tes.take(1), offSide, 0.8); add(off.ol, offSide, 1.0)
        add(def.dl, offSide.other(), 1.0); add(def.lbs, offSide.other(), 1.0); add(def.cbs.take(2), offSide.other(), 0.8); add(def.safeties, offSide.other(), 0.9)
        val boosted = pool.map { (p, side, w) ->
            val focus = when (p.id) { r.ballCarrierId -> if (r.bigHit) 7.0 else 4.5; r.defenderId -> 2.5; else -> 1.0 }
            val tired = 1.0 + (100.0 - team(side).energy(p.id)) / 100.0 * 0.4 // tired players get hurt more
            Triple(p, side, w * focus * tired * (110 - p.ratings.injury) / 60.0)
        }.filter { (p, side, _) -> p.id !in team(side).sidelined && !p.injured }
        if (boosted.isEmpty()) return null
        var roll = dice.nextDouble() * boosted.sumOf { it.third }
        val (who, side, _) = boosted.firstOrNull { roll -= it.third; roll <= 0 } ?: boosted.last()
        val type = InjuryDice.type(who.position, dice, inGame = true)
        val weeks = InjuryDice.weeks(type, dice, who.concussions)
        val now = plays.size
        val inj = when {
            weeks == 0 -> GameInjury(who.id, side, type, 0, now, now + dice.nextInt(3, 9), comesBack = true)
            type == com.pocketcoach.engine.model.InjuryType.CONCUSSION -> GameInjury(who.id, side, type, weeks, now, now, comesBack = false).also { it.settled = true }
            type.canPlayHurt && weeks <= 2 -> GameInjury(who.id, side, type, weeks, now, now + dice.nextInt(8, 21), comesBack = dice.nextDouble() < 0.4)
            else -> GameInjury(who.id, side, type, weeks, now, now, comesBack = false).also { it.settled = true }
        }
        injuries += inj
        team(side).sidelined += who.id
        // The clock stops for the injury and starts again on the referee's ready signal.
        if (clockRunning) readyClock = true
        val name = "${team(side).info.abbr} ${who.position.label} ${who.shortName}"
        return when {
            weeks == 0 && type == com.pocketcoach.engine.model.InjuryType.SHAKEN_UP -> "Injury: $name is shaken up and heads to the sideline."
            weeks == 0 && type == com.pocketcoach.engine.model.InjuryType.CRAMPS -> "Injury: $name is down with cramps and comes off."
            weeks == 0 -> "Injury: $name comes off with a ${type.label.lowercase()}."
            type == com.pocketcoach.engine.model.InjuryType.CONCUSSION -> "Injury: $name is down after the hit. He goes into the concussion protocol and will not return."
            !inj.settled -> "Injury: $name is hurt (${type.label.lowercase()}). Questionable to return."
            type.seasonEnding || weeks >= 6 -> "Injury: $name is carted off the field (${type.label.lowercase()}). He will not return."
            else -> "Injury: $name is helped off the field (${type.label.lowercase()}) and is out for the game."
        }
    }

    /** The sideline's news on players being looked at: back in, or ruled out. */
    private fun sidelineUpdates(): String? {
        val news = mutableListOf<String>()
        for (inj in injuries) {
            if (inj.settled || plays.size < inj.decideAt) continue
            inj.settled = true
            val t = team(inj.side)
            val p = t.players.firstOrNull { it.id == inj.playerId } ?: continue
            val name = "${t.info.abbr} ${p.position.label} ${p.shortName}"
            if (inj.comesBack) {
                inj.returned = true
                t.sidelined -= inj.playerId
                // A knock he shook off: no announcement, he just jogs back on.
                if (inj.weeks > 0) news += "$name is back in the game."
            } else news += "$name has been ruled out for the rest of the game."
        }
        return news.takeIf { it.isNotEmpty() }?.joinToString(" ")
    }

    /**
     * Box score for one snap, team and players together so they always add up. A fumble counts as the play it
     * was (the run, the catch, the sack) and then the turnover: no touchdown, and no tackle credit.
     */
    /** Returns who was credited with the tackle on a run or catch, if anyone. */
    private fun recordStats(r: PlayResult, ts: TeamStats): Int? {
        fun line(id: Int) = playerStats.getOrPut(id) { StatLine() }
        val fumbled = r.type == PlayType.FUMBLE_LOST
        val play = if (fumbled) r.fumbledPlay ?: PlayType.RUN else r.type
        val td = !fumbled && ballOn + r.yards >= 100
        if (play == PlayType.SACK) {
            stats(possession.other()).sacks++
            r.defenderId?.let { d -> line(d).sacks++; line(d).tackles++ }
        }
        if (r.type == PlayType.INTERCEPTION) r.defenderId?.let { line(it).defInts++ }
        // Tackles on runs and catches: credited to a likely defender (linebackers and safeties most often).
        var tackler: Int? = null
        if (!fumbled && (r.type == PlayType.RUN || r.type == PlayType.SCRAMBLE || r.type == PlayType.PASS_COMPLETE) && !td) {
            // Whoever made it on the field; nobody did when he stepped out untouched, so the nearest type of man gets it.
            tackler = r.tacklerId ?: creditTackle(r.type == PlayType.PASS_COMPLETE, r.yards)
            tackler?.let { line(it).tackles++ }
        }
        when (play) {
            PlayType.RUN, PlayType.SCRAMBLE -> {
                r.ballCarrierId?.let { val l = line(it); l.rushAtt++; l.rushYds += r.yards; if (td) l.rushTd++ }
                ts.rushYds += r.yards
                ts.rushAtt++
            }
            PlayType.PASS_COMPLETE -> {
                ts.passAtt++; ts.passComp++
                r.passerId?.let { val l = line(it); l.passAtt++; l.passComp++; l.passYds += r.yards; if (td) l.passTd++ }
                r.ballCarrierId?.let { val l = line(it); l.rec++; l.recYds += r.yards; if (td) l.recTd++ }
                ts.passYds += r.yards
            }
            PlayType.INCOMPLETE -> { ts.passAtt++; r.passerId?.let { line(it).passAtt++ } }
            PlayType.INTERCEPTION -> { ts.passAtt++; r.passerId?.let { val l = line(it); l.passAtt++; l.ints++ } }
            // College box scores count a sack as a quarterback run for a loss (NCAA scoring rules).
            PlayType.SACK -> {
                ts.rushYds += r.yards
                ts.rushAtt++
                r.passerId?.let { val l = line(it); l.rushAtt++; l.rushYds += r.yards }
            }
            PlayType.FUMBLE_LOST, PlayType.PENALTY -> {}
        }
        return tackler
    }

    private fun creditTackle(pass: Boolean, yards: Int): Int? {
        val d = defenseTeam
        val pool = buildList {
            d.dl.forEachIndexed { i, p -> add(p to (if (pass) 0.5 else if (yards <= 2) 2.2 else 1.2) * (1.0 - i * 0.1)) }
            d.lbs.forEachIndexed { i, p -> add(p to (if (pass) 1.6 else 3.0) * (1.0 - i * 0.18)) }
            d.safeties.forEachIndexed { i, p -> add(p to (if (pass) 2.0 else if (yards >= 8) 2.6 else 1.0) * (1.0 - i * 0.1)) }
            d.cbs.take(2).forEachIndexed { i, p -> add(p to (if (pass) 2.0 else 0.6) * (1.0 - i * 0.1)) }
        }.map { (p, w) -> p to w * (0.6 + p.ratings.tackling / 120.0) }
        val total = pool.sumOf { it.second }
        if (total <= 0) return null
        var roll = statRng.nextDouble() * total
        for ((p, w) in pool) { roll -= w; if (roll <= 0) return p.id }
        return pool.last().first.id
    }

    private fun inTwoMinute() = (quarter == 2 || quarter == 4) && clock <= 120

    private fun newFirstDown(events: MutableSet<GameEvent>) {
        down = 1
        distance = min(10, 100 - ballOn)
        events += GameEvent.FIRST_DOWN
        stats(possession).firstDowns++
    }

    private fun changePossession(newBallOn: Int) {
        possession = possession.other()
        ballOn = newBallOn
        down = 1
        distance = min(10, 100 - ballOn)
        drivePlays = 0
        driveStartQuarterFirst = false
        lastBigGain = false
        subWindow = true
        if (overtime > 0) otPossessionEnded()
        openDrive()
    }

    private fun addScore(side: TeamSide, pts: Int) {
        if (side == TeamSide.HOME) homeScore += pts else awayScore += pts
        periodPoints[if (overtime > 0) 4 else (quarter - 1).coerceIn(0, 3)][side.ordinal] += pts
    }

    private fun scoreLine(what: String, side: TeamSide) {
        val q = if (overtime > 0) "OT$overtime" else "Q$quarter"
        scoringSummary += "$q ${fmtClock(clock)} ${team(side).info.abbr} $what (${setup.away.info.abbr} $awayScore, ${setup.home.info.abbr} $homeScore)"
    }

    private fun touchdown(events: MutableSet<GameEvent>) {
        addScore(possession, 6)
        events += GameEvent.TOUCHDOWN
        scoreLine("touchdown", possession)
        closeDrive("Touchdown", 100)
        phase = Phase.PAT
        clockRunning = false
    }

    private fun safety(events: MutableSet<GameEvent>) {
        addScore(possession.other(), 2)
        events += GameEvent.SAFETY
        closeDrive("Safety", 0)
        scoreLine("safety", possession.other())
        clockRunning = false
        if (overtime > 0) {
            // Overtime has no kickoffs: the possession is over and the period goes on.
            changePossession(rules.otStartBallOn)
            return
        }
        kickingTeam = possession
        phase = Phase.KICKOFF
    }

    /** The defense returns a turnover for a touchdown in overtime: no try, the game is over. */
    private fun overtimeDefensiveTouchdown(events: MutableSet<GameEvent>) {
        val scorer = possession.other()
        addScore(scorer, 6)
        events += GameEvent.TOUCHDOWN
        scoreLine("defensive touchdown", scorer)
        possession = scorer
        ballOn = 100
        phase = Phase.OVER
        twoPointTry = false
        clearPrepared()
        log += "Final in overtime."
    }

    /**
     * Where a penalty leaves the ball: the full yardage, or half the distance to the goal when the yardage would
     * reach the goal line (either goal).
     */
    private fun halfTheDistance(yards: Int): Int {
        val raw = ballOn + yards
        return when {
            yards > 0 && raw >= 100 -> (ballOn + (100 - ballOn) / 2).coerceAtMost(99)
            yards < 0 && raw < 1 -> max(1, ballOn / 2)
            else -> raw.coerceIn(1, 99)
        }
    }

    // ---------- kicking ----------

    /** The kicked extra point. (Two-point tries go through [setUpTry] and [twoPointSnap].) */
    private fun pat(): SnapOutcome {
        hardCountNext = false
        val side = possession
        val b = snapshot(false)
        val events = mutableSetOf<GameEvent>()
        val k = team(side).kicker.ratings
        // FBS kickers make about 98% of extra points.
        var chance = (0.965 + (k.kickAccuracy - 60) / 600.0).coerceIn(0.93, 0.995) - conditions.kickSpread * 0.012
        if (rules.patDistance != GameRules.REAL_2026.patDistance) {
            // A longer (or shorter) try: scale by how much harder a kick from there is than the 20-yarder.
            val tail = conditions.tailwind(side, quarter, overtime)
            // The field-goal curve without its 96% cap, which would hide the difference between short kicks.
            val range = 47.5 + (k.kickPower - 70) / 3.0 + (k.kickAccuracy - 70) / 6.0 + conditions.kickRange(tail)
            fun fg(d: Int) = 1.0 / (1.0 + exp((d - range) / (7.0 + conditions.kickSpread)))
            chance = (chance * fg(rules.patDistance) / fg(GameRules.REAL_2026.patDistance)).coerceIn(0.05, 0.995)
        }
        val good = rng.nextDouble() < chance
        if (good) { addScore(side, 1); events += GameEvent.PAT_GOOD } else events += GameEvent.PAT_MISSED
        film.pat(team(side).kicker.id, good)
        val text = if (good) "Extra point is good." else "Extra point is NO GOOD!"
        log += text
        record(b, PlayKind.PAT, text, events)
        return afterTry(text, events, side, null, false, 100 - rules.patSnapFrom)
    }

    /**
     * One snap of a two-point try from the 3 (also every overtime possession from the 3rd overtime on).
     * A defensive foul gives half the distance and the try is snapped again. An offensive foul (false start,
     * holding) is walked off the other way and the try is snapped again from farther back.
     */
    private fun twoPointSnap(off: OffenseCall, def: DefPlay, look: DefLook, user: Boolean, withAnimation: Boolean = true): SnapOutcome {
        val side = possession
        val beforeBall = ballOn
        val b = snapshot(false)
        val makeAnim = withAnimation || (setup.recordAnims && setup.separateAnimRng && !fastForward && (setup.animateOnly < 0 || setup.animateOnly == plays.size))
        val pkg = packageFor(off, def, user)
        userPackage = null; userTempo = null
        // The try is a snap: a hard count set for it is used up here, not carried to the next drive.
        hardCountNext = false
        val r = resolver.resolve(context(off, def, makeAnim).copy(defPackage = pkg), look)
        if (r.durationSeconds > 0) off.play.trick?.let { t -> tricksRun[side to t] = (tricksRun[side to t] ?: 0) + 1 }
        clearPrepared()
        val events = mutableSetOf<GameEvent>()
        val anim = if (withAnimation) r.anim else null
        if (r.type == PlayType.PENALTY && r.penalty?.onOffense == false) {
            // Defensive foul on the try: half the distance, and the try is replayed.
            events += GameEvent.PENALTY
            stats(side.other()).let { it.penalties++; it.penaltyYds += abs(r.penalty.yards) }
            ballOn = halfTheDistance(max(1, r.penalty.yards))
            distance = 100 - ballOn
            val text = "${r.penalty.text} on the defense. Half the distance: the try is snapped again from the ${100 - ballOn}."
            log += text
            record(b, PlayKind.PAT, text, events, r.type, 0, r.anim, user)
            return SnapOutcome(text, anim, events, beforeBall, side, user)
        }
        if (r.type == PlayType.PENALTY && r.penalty?.onOffense == true) {
            // Offensive foul on the try: walked off from the spot (false start 5, holding 10), and the try is replayed.
            events += GameEvent.PENALTY
            val back = abs(r.penalty.yards)
            ballOn = halfTheDistance(-back)
            distance = 100 - ballOn
            stats(side).let { it.penalties++; it.penaltyYds += beforeBall - ballOn }
            val text = "${r.penalty.text} on the offense, $back yards. The try is snapped again from the ${100 - ballOn}."
            log += text
            record(b, PlayKind.PAT, text, events, r.type, 0, r.anim, user)
            return SnapOutcome(text, anim, events, beforeBall, side, user)
        }
        val good = r.type != PlayType.PENALTY && r.type != PlayType.INTERCEPTION && r.type != PlayType.FUMBLE_LOST && ballOn + r.yards >= 100
        if (good) { addScore(side, 2); events += GameEvent.TWO_POINT_GOOD; scoreLine("2-pt conversion", side) }
        if (r.type == PlayType.PENALTY) events += GameEvent.PENALTY
        val text = (if (r.type == PlayType.PENALTY) "${r.text} " else "") + (if (good) "Two-point try is GOOD!" else "Two-point try fails.")
        log += text
        record(b, PlayKind.PAT, text, events, r.type, if (good) 100 - beforeBall else 0, r.anim, user)
        if (rules.shootout(overtime)) closeDrive(if (good) "2-pt conversion" else "Failed 2-pt", if (good) 100 else rules.twoPointBallOn)
        twoPointTry = false
        return afterTry(text, events, side, anim, user, beforeBall)
    }

    /** After the try: kickoff, or the other team's overtime possession. */
    private fun afterTry(text: String, events: MutableSet<GameEvent>, side: TeamSide, anim: PlayAnim?, user: Boolean, ballOnBefore: Int): SnapOutcome {
        twoPointTry = false
        if (overtime > 0) {
            phase = Phase.SCRIMMAGE
            changePossession(rules.otStartBallOn)
        } else {
            kickingTeam = side
            phase = Phase.KICKOFF
        }
        val end = endOfPeriodIfNeeded(null)
        return SnapOutcome(listOfNotNull(text, end?.text).joinToString(" "), anim, events + (end?.events ?: emptySet()), ballOnBefore, side, user)
    }

    /** [choice] null = the computer coach decides. */
    private fun kickoff(choice: KickoffChoice?): SnapOutcome {
        val pick = choice ?: AiCoach.kickoffChoice(this, trickRng)
        // The return team set up before the kick: the user's call, or the computer's.
        kickReturnCall = returnCall ?: SpecialTeams.aiKickReturn(this, trickRng)
        returnCall = null
        if (pick != KickoffChoice.DEEP) return specialKickoff(pick)
        val call = kickReturnCall
        val b = snapshot(false)
        val receiving = kickingTeam.other()
        val k = team(kickingTeam).kicker.ratings
        val events = mutableSetOf(GameEvent.KICKOFF)
        val text: String
        possession = receiving
        val kickTail = conditions.tailwind(kickingTeam, quarter, overtime)
        val touchback = rng.nextDouble() < 0.55 + (k.kickPower - 70) / 200.0 + kickTail * conditions.windMph * 0.012 + conditions.elevationFt / 40000.0 -
            (if (conditions.cold) 0.08 else 0.0)
        val aim = SpecialTeams.aim(team(kickingTeam), rng)
        val recTeam = team(receiving)
        if (touchback) {
            ballOn = rules.kickoffTouchback
            text = "Kickoff, touchback. ${recTeam.info.abbr} ball at the ${rules.kickoffTouchback}."
            clockRunning = false
        } else if (call == ReturnCall.FAIR_CATCH) {
            // College rule since 2023: a fair catch inside the touchback line comes out to the touchback spot.
            ballOn = rules.kickoffTouchback
            text = "Kickoff to the ${aim.label}, fair catch. ${recTeam.info.abbr} ball at the ${rules.kickoffTouchback}."
            clockRunning = false
        } else {
            val returner = SpecialTeams.returner(recTeam)
            val edge = SpecialTeams.returnerEdge(recTeam)
            val factor = SpecialTeams.bigReturnFactor(call, aim) * (1.0 + edge * 0.3)
            var spot = 18 + rng.nextInt(16) + SpecialTeams.directionYards(call, aim) + edge.toInt() * 2 - (if (call == ReturnCall.HANDS_TEAM) 4 else 0)
            val big = rng.nextDouble()
            if (big < 0.0045 * factor) spot = 100
            else if (big < 0.04 * factor) spot += 20 + rng.nextInt(30)
            ballOn = spot.coerceIn(5, 100)
            val clockBefore = clock
            clock = max(0, clock - 6)
            val side = if (call.direction != null && call.direction != KickSide.MIDDLE && aim == call.direction) " behind the wall" else ""
            text = (if (ballOn >= 100) "${returner.shortName} takes the kickoff$side... ALL THE WAY for a touchdown!"
                else "Kickoff to the ${aim.label}, ${returner.shortName} returns it$side to the ${yardText(ballOn)}.") + twoMinuteNote(clockBefore)
            if (ballOn in 45..99) events += GameEvent.BIG_PLAY
            // College rule: after a free kick the clock starts on the next snap.
            clockRunning = false
        }
        down = 1; distance = 10; drivePlays = 0
        phase = Phase.SCRIMMAGE
        openDrive()
        if (ballOn >= 100) { touchdown(events); pulse.react(events, receiving, 1, false, quarter, homeScore, awayScore) }
        log += text
        record(b, PlayKind.KICKOFF, text, events, driveIdx = drives.lastOrNull()?.index ?: -1)
        val end = endOfPeriodIfNeeded(null)
        return SnapOutcome(listOfNotNull(text, end?.text).joinToString(" "), null, events + (end?.events ?: emptySet()), ballOn, receiving, false)
    }

    /** The return team's call on the kickoff being kicked now. */
    private var kickReturnCall = ReturnCall.RETURN_MIDDLE

    /** Who kicks off next (meaningful while a kickoff is pending). */
    val kickingSide get() = kickingTeam

    /**
     * True when the trailing team has to try an onside kick: too little time left (for its timeouts) to kick deep,
     * stop them and still get the ball back. The receiving team expects it then.
     */
    fun onsideExpected(): Boolean {
        if (overtime > 0 || quarter != 4) return false
        val diff = score(kickingTeam) - score(kickingTeam.other())
        if (diff >= 0) return false
        // Two scores down: no time to trade possessions. (Three or more scores down, the game is gone: kick it deep.)
        if (diff in -16..-9 && clock <= 300) return true
        if (diff < -16) return false
        // One score: about two minutes with all three timeouts, a little more for each one already used.
        return clock <= ONSIDE_CLOCK + 15 * (3 - timeouts(kickingTeam).coerceIn(0, 3))
    }

    /** Squib and onside kicks. Kickoffs are from the 35. */
    private fun specialKickoff(pick: KickoffChoice): SnapOutcome {
        val b = snapshot(false)
        val kicking = kickingTeam
        val receiving = kicking.other()
        val k = team(kicking).kicker.ratings
        val events = mutableSetOf(GameEvent.KICKOFF)
        var text: String
        val clockBefore = clock
        clock = max(0, clock - (if (pick == KickoffChoice.ONSIDE) 3 else 5))
        if (pick == KickoffChoice.ONSIDE) {
            // Real rates: about 1 in 8 when they know it's coming, about half when it's a surprise.
            val expected = kickReturnCall == ReturnCall.HANDS_TEAM
            val p = ((if (expected) 0.12 else 0.5) + (k.kickAccuracy - 70) / 400.0).coerceIn(0.05, 0.65)
            val spot = 45 + trickRng.nextInt(0, 6) // from the kicking team's goal
            if (trickRng.nextDouble() < p) {
                possession = kicking
                ballOn = spot
                text = "ONSIDE KICK... ${team(kicking).info.abbr} RECOVERS! Ball at the ${yardText(ballOn)}."
                events += GameEvent.TURNOVER
            } else {
                possession = receiving
                ballOn = 100 - spot
                text = if (expected) "Onside kick, but ${team(receiving).info.abbr}'s hands team is ready. Ball at the ${yardText(ballOn)}."
                else "Surprise onside kick... ${team(receiving).info.abbr} smothers it. Great field position at the ${yardText(ballOn)}."
            }
            clockRunning = false
        } else {
            // Squib: no touchback, no long return, but a shorter field for them.
            possession = receiving
            ballOn = 26 + trickRng.nextInt(0, 13)
            text = "Squib kick, ${team(receiving).info.abbr} ball at the ${yardText(ballOn)}."
            clockRunning = false // starts on the snap, like every free kick
        }
        text += twoMinuteNote(clockBefore)
        down = 1; distance = 10; drivePlays = 0
        phase = Phase.SCRIMMAGE
        lastBigGain = false
        openDrive()
        log += text
        record(b, PlayKind.KICKOFF, text, events, driveIdx = drives.lastOrNull()?.index ?: -1)
        val end = endOfPeriodIfNeeded(null)
        return SnapOutcome(listOfNotNull(text, end?.text).joinToString(" "), null, events + (end?.events ?: emptySet()), ballOn, possession, false)
    }

    /**
     * Fake punt or fake field goal. A surprised return team gets burned often (most fakes on short yardage work);
     * an alert one blows it up. The more often a team fakes, the more alert everyone is.
     */
    private fun fakeKick(punt: Boolean): SnapOutcome {
        fourthMoment(if (punt) FourthDownChoice.FAKE_PUNT else FourthDownChoice.FAKE_FIELD_GOAL)
        fourthSuggested = false
        val b = snapshot()
        drive?.let { it.plays++ }
        val side = possession
        val before = ballOn
        val off = offenseTeam
        val events = mutableSetOf<GameEvent>()
        val diff = score(side) - score(side.other())
        val obvious = (distance <= 2 && ballOn in 35..65) || (quarter == 4 && diff < 0 && clock < 480)
        val seen = fakesRun[side] ?: 0
        fakesRun[side] = seen + 1
        // On a punt, the return team's call matters most: punt safe stays home, an all-out block rush leaves nobody back.
        val call = if (punt) returnCall ?: SpecialTeams.aiPuntReturn(this, trickRng) else null
        returnCall = null
        iceAsked = false; iced = false
        val callAlert = when (call) {
            ReturnCall.FAIR_CATCH -> 0.4
            ReturnCall.BLOCK -> -0.1
            null -> if (obvious) 0.18 else 0.0
            else -> 0.0
        }
        val alertP = (0.12 + callAlert + (defenseTeam.defenseCoach - 60) / 300.0 + 0.25 * seen).coerceIn(0.03, 0.85)
        val alert = trickRng.nextDouble() < alertP
        // Who carries or throws it.
        val roll = trickRng.nextDouble()
        val isPass = if (punt) roll < 0.35 else roll < 0.6
        val upback = !isPass && punt && roll < 0.75
        val ballHandler = when {
            punt && upback -> off.rb // the up-back takes a direct snap
            punt -> off.punter
            else -> off.starters(com.pocketcoach.engine.model.Position.QB, 2).getOrNull(1) ?: off.punter // holder: backup QB
        }
        val target = off.tes.first()
        var p = (if (punt) 0.64 else 0.55) - 0.055 * (distance - 1) - (if (ballOn >= 90) 0.05 else 0.0)
        if (alert) p *= 0.4
        if (call == ReturnCall.BLOCK) p += 0.12 // ten rushers and nobody covering
        val success = trickRng.nextDouble() < p.coerceIn(0.03, 0.85)
        val what = if (punt) "FAKE PUNT!" else "FAKE FIELD GOAL!"
        val who = if (isPass) "${ballHandler.shortName} throws to ${target.shortName}" else "${ballHandler.shortName} takes off"
        var text: String
        val ts = stats(side)
        ts.plays++
        ts.fourthAtt++
        fun line(id: Int) = playerStats.getOrPut(id) { StatLine() }
        val clockBefore = clock
        clock = max(0, clock - 6)
        if (success) {
            var gain = distance + (trickRng.nextDouble() * trickRng.nextDouble() * 30).toInt()
            if (trickRng.nextDouble() < 0.07) gain = 100 - ballOn
            gain = gain.coerceAtMost(100 - ballOn)
            ballOn += gain
            val td = ballOn >= 100
            ts.fourthConv++
            if (isPass) {
                ts.passYds += gain; ts.passAtt++; ts.passComp++
                line(ballHandler.id).let { it.passAtt++; it.passComp++; it.passYds += gain; if (td) it.passTd++ }
                line(target.id).let { it.rec++; it.recYds += gain; if (td) it.recTd++ }
            } else {
                ts.rushYds += gain; ts.rushAtt++
                line(ballHandler.id).let { it.rushAtt++; it.rushYds += gain; if (td) it.rushTd++ }
            }
            if (ballOn >= 100) {
                text = "$what $who... TOUCHDOWN!"
                touchdown(events)
            } else {
                text = "$what $who for $gain yards. First down!"
                newFirstDown(events)
                if (gain >= 20) events += GameEvent.BIG_PLAY
                clockRunning = true
                if (inTwoMinute()) readyClock = true
            }
        } else {
            val intercepted = isPass && trickRng.nextDouble() < 0.12
            val loss = if (isPass) 0 else (distance - 1 - trickRng.nextInt(0, 6)).coerceAtLeast(-6).coerceAtMost(distance - 1)
            val spot = (ballOn + loss).coerceIn(1, 99)
            events += GameEvent.TURNOVER
            if (isPass) {
                ts.passAtt++
                line(ballHandler.id).let { it.passAtt++; if (intercepted) it.ints++ }
                if (intercepted) {
                    ts.turnovers++
                    defenseTeam.safeties.firstOrNull()?.let { line(it.id).defInts++ }
                }
            } else {
                ts.rushAtt++; ts.rushYds += spot - ballOn
                line(ballHandler.id).let { it.rushAtt++; it.rushYds += spot - ballOn }
            }
            text = when {
                intercepted -> "$what $who... INTERCEPTED. ${if (alert) "They were waiting for it." else ""}".trim()
                isPass -> "$what $who, incomplete. ${if (alert) "The return team stayed home." else ""} Turnover on downs.".replace("  ", " ")
                else -> "$what $who but he's stopped short${if (alert) ", they saw it coming" else ""}. Turnover on downs."
            }
            closeDrive(if (intercepted) "Interception" else "Downs", spot)
            changePossession(100 - (if (intercepted) (spot + 12).coerceAtMost(99) else spot))
            clockRunning = false
        }
        text += twoMinuteNote(clockBefore)
        log += text
        record(b, PlayKind.SCRIMMAGE, text, events, yards = if (GameEvent.TURNOVER in events) 0 else ballOn - before, user = true)
        val end = endOfPeriodIfNeeded(null)
        return SnapOutcome(listOfNotNull(text, end?.text).joinToString(" "), null, events + (end?.events ?: emptySet()), before, side, true)
    }

    /** A bell-shaped roll centred on 0 with a spread of about 1. */
    private fun bell(r: Random): Double = (r.nextDouble() + r.nextDouble() + r.nextDouble() + r.nextDouble() - 2.0) * 1.7

    /**
     * A punt: the return team's call (return side, fair catch or block) against the kind of punt (normal, pooch or
     * coffin corner). Can be blocked, roughed, muffed or returned; see [SpecialTeams] for the real numbers.
     */
    private fun punt(kind: PuntKind = PuntKind.NORMAL): SnapOutcome {
        fourthMoment(when (kind) { PuntKind.NORMAL -> FourthDownChoice.PUNT; PuntKind.POOCH -> FourthDownChoice.POOCH_PUNT; PuntKind.COFFIN_CORNER -> FourthDownChoice.COFFIN_CORNER })
        fourthSuggested = false
        val call = returnCall ?: SpecialTeams.aiPuntReturn(this, trickRng)
        returnCall = null
        iceAsked = false; iced = false
        hardCountNext = false
        val kicking = possession
        val receiving = kicking.other()
        val punter = offenseTeam.punter
        val p = punter.ratings
        val events = mutableSetOf(GameEvent.PUNT)
        val before = ballOn
        val b = snapshot()
        val kickAbbr = offenseTeam.info.abbr
        val retAbbr = defenseTeam.info.abbr
        val callNote = when (call) {
            ReturnCall.BLOCK -> "$retAbbr sends ten after the punter. "
            ReturnCall.FAIR_CATCH -> "$retAbbr stays home in punt safe. "
            else -> ""
        }
        val clockBefore = clock
        clock = max(0, clock - 7)
        clockRunning = false
        val twoMin = twoMinuteNote(clockBefore)

        // Contact with the punter: running into him (5 yards) or roughing him (15 yards and a first down).
        if (rng.nextDouble() < SpecialTeams.roughingChance(call)) {
            val roughing = rng.nextDouble() < 0.4
            val yds = if (roughing) 15 else 5
            if (roughing || yds >= distance) {
                val newBall = halfTheDistance(yds)
                stats(receiving).let { it.penalties++; it.penaltyYds += newBall - ballOn }
                ballOn = newBall
                newFirstDown(events)
                events.remove(GameEvent.PUNT)
                events += GameEvent.PENALTY
                drive?.let { it.plays++ }
                val text = "$callNote${if (roughing) "ROUGHING THE KICKER" else "Running into the kicker"}, $yds yards. $kickAbbr keeps the ball: 1st down at the ${yardText(ballOn)}.$twoMin"
                log += text
                record(b, PlayKind.PENALTY, text, events)
                val end = endOfPeriodIfNeeded(null)
                return SnapOutcome(listOfNotNull(text, end?.text).joinToString(" "), null, events + (end?.events ?: emptySet()), before, kicking, true)
            }
        }

        // Blocked.
        if (rng.nextDouble() < SpecialTeams.blockChance(call, punter)) {
            events += GameEvent.TURNOVER
            val spot = ballOn - (5 + rng.nextInt(0, 9))
            val scoop = spot <= 0 || rng.nextDouble() < 0.22
            closeDrive("Blocked punt", spot.coerceIn(0, 99))
            var text = "${callNote}BLOCKED PUNT!"
            if (scoop) {
                changePossession(99)
                text += " $retAbbr scoops it up... TOUCHDOWN!"
                if (overtime > 0) overtimeDefensiveTouchdown(events) else {
                    touchdown(events)
                    drives.lastOrNull()?.result = "Defensive touchdown"
                }
            } else {
                changePossession(100 - spot)
                text += " $retAbbr takes over at the ${yardText(ballOn)}."
            }
            pulse.react(events, kicking, 4, false, quarter, homeScore, awayScore)
            text += twoMin
            log += text
            record(b, PlayKind.PUNT, text, events)
            val end = endOfPeriodIfNeeded(null)
            return SnapOutcome(listOfNotNull(text, end?.text).joinToString(" "), null, events + (end?.events ?: emptySet()), before, kicking, false)
        }

        closeDrive("Punt")
        val puntTail = conditions.tailwind(possession, quarter, overtime)
        val full = 42 + (p.kickPower - 70) / 3.0 + conditions.puntYards(puntTail)
        val aim = SpecialTeams.aim(offenseTeam, rng)
        // Where the ball comes down, from the kicking team's goal line.
        var landing = when (kind) {
            PuntKind.NORMAL -> ballOn + (full + rng.nextDouble() * 12 - 6).toInt().coerceAtLeast(18)
            // Aim to drop it at their 8 (a pooch) or kick it out at their 6 (coffin corner); better punters get closer.
            PuntKind.POOCH -> ballOn + minOf(full + 6, 92.0 - ballOn + bell(rng) * (5.5 - (p.kickAccuracy - 70) / 12.0)).toInt()
            PuntKind.COFFIN_CORNER -> {
                val shank = rng.nextDouble() < 0.1
                ballOn + minOf(full + 4, 93.0 - ballOn + bell(rng) * (6.0 - (p.kickAccuracy - 70) / 10.0) - (if (shank) 12 + rng.nextInt(0, 9) else 0)).toInt()
            }
        }.coerceAtLeast(ballOn + 15)
        var text: String
        // Whose play it was for the crowd: the kicking team's, unless the return team ran it back (or muffed it).
        var pulseSide = kicking
        // A ball that lands inside the 5 often bounces into the end zone.
        val bounceIn = landing in 95..99 && rng.nextDouble() < (if (kind == PuntKind.NORMAL) 0.4 else 0.3)
        if (landing >= 100 || bounceIn) {
            changePossession(TOUCHBACK_SPOT)
            text = "${callNote}Punt into the end zone, touchback."
        } else if (kind == PuntKind.COFFIN_CORNER) {
            changePossession(100 - landing)
            text = "${callNote}Coffin-corner punt, out of bounds at the ${yardText(ballOn)}."
        } else {
            val fairP = when {
                kind == PuntKind.POOCH -> 0.55
                call == ReturnCall.FAIR_CATCH -> 0.88
                call == ReturnCall.BLOCK -> 0.5
                else -> 0.34
            } + (if (landing >= 85 && kind == PuntKind.NORMAL) 0.12 else 0.0)
            // Not fielded: it bounces and is downed (a high pooch checks up; a normal punt rolls).
            val downedP = if (kind == PuntKind.POOCH) 0.42 else if (call == ReturnCall.FAIR_CATCH) 0.12 else 0.16
            val roll = rng.nextDouble()
            val returner = SpecialTeams.returner(defenseTeam)
            when {
                roll < fairP -> {
                    changePossession(100 - landing)
                    text = "${callNote}${if (kind == PuntKind.POOCH) "Pooch punt, f" else "Punt of ${landing - before} yards, f"}air catch at the ${yardText(ballOn)}."
                }
                roll < fairP + downedP -> {
                    val spot = (landing + (if (kind == PuntKind.POOCH) rng.nextInt(-2, 5) else rng.nextInt(0, 9))).coerceAtMost(99)
                    if (spot >= 99 && rng.nextBoolean()) {
                        changePossession(TOUCHBACK_SPOT)
                        text = "${callNote}The punt rolls into the end zone. Touchback."
                    } else {
                        changePossession(100 - spot)
                        text = "${callNote}${if (kind == PuntKind.POOCH) "Pooch punt" else "Punt"} downed at the ${yardText(ballOn)}."
                    }
                }
                rng.nextDouble() < 0.012 -> {
                    // Muffed: the kicking team falls on it.
                    events += GameEvent.TURNOVER
                    pulseSide = receiving
                    ballOn = landing; down = 1; distance = min(10, 100 - ballOn); drivePlays = 0
                    openDrive()
                    text = "${callNote}MUFFED PUNT! ${returner.shortName} can't hold on and $kickAbbr recovers at the ${yardText(ballOn)}."
                }
                else -> {
                    val edge = SpecialTeams.returnerEdge(defenseTeam)
                    var ret = 1 + rng.nextInt(0, 12) + SpecialTeams.directionYards(call, aim) + (edge * 2).toInt()
                    if (call == ReturnCall.BLOCK) ret /= 2
                    val factor = SpecialTeams.bigReturnFactor(call, aim) * (1.0 + edge * 0.3)
                    val big = rng.nextDouble()
                    val catchAt = 100 - landing // from the return team's goal line
                    if (kind == PuntKind.NORMAL && big < 0.011 * factor) ret = 100 - catchAt
                    else if (kind == PuntKind.NORMAL && big < 0.055 * factor) ret += 14 + rng.nextInt(0, 30)
                    if (kind == PuntKind.POOCH) ret = ret.coerceAtMost(5)
                    ret = ret.coerceAtLeast(-3)
                    val spot = (catchAt + ret).coerceIn(1, 100)
                    pulseSide = receiving
                    changePossession(spot.coerceAtMost(99))
                    val side = if (call.direction != null && call.direction != KickSide.MIDDLE && aim == call.direction) " behind the wall" else ""
                    if (spot >= 100) {
                        text = "${callNote}${returner.shortName} takes the punt$side... ALL THE WAY! TOUCHDOWN!"
                        ballOn = 100
                        touchdown(events)
                    } else {
                        text = "${callNote}Punt to the ${aim.label}, ${returner.shortName} returns it $ret yards$side to the ${yardText(ballOn)}."
                        if (ret >= 20) events += GameEvent.BIG_PLAY
                    }
                }
            }
        }
        // Film grade for the punter: net yards (the return team's start against the line of scrimmage).
        film.punt(punter.id, when {
            possession == kicking -> landing - before // muffed: the punt itself was fine
            GameEvent.TOUCHDOWN in events -> 0
            else -> (100 - before) - ballOn
        })
        if (pulse.react(events, pulseSide, 4, false, quarter, homeScore, awayScore)) events += GameEvent.CROWD_SURGE
        text += twoMin
        log += text
        record(b, PlayKind.PUNT, text, events)
        val end = endOfPeriodIfNeeded(null)
        return SnapOutcome(listOfNotNull(text, end?.text).joinToString(" "), null, events + (end?.events ?: emptySet()), before, kicking, false)
    }

    private fun fieldGoal(): SnapOutcome {
        hardCountNext = false
        fourthMoment(FourthDownChoice.FIELD_GOAL)
        fourthSuggested = false
        val dist = fgDistance()
        val side = possession
        // Icing: a timeout right before the kick. The user decides for his own team; computer coaches ice big kicks.
        var iceNote = ""
        if (!iced && !iceAsked && aiOwnsTimeouts(side.other()) && SpecialTeams.aiIces(this, trickRng)) {
            timeoutInner(side.other())
            iced = true
        }
        if (iced) iceNote = "${team(side.other()).info.abbr} calls timeout to ice the kicker. "
        val p = (fgProbability(dist) - if (iced) SpecialTeams.ICE_EFFECT else 0.0).coerceAtLeast(0.01)
        iced = false; iceAsked = false
        val good = rng.nextDouble() < p
        val before = ballOn
        val b = snapshot()
        closeDrive(if (good) "Field goal" else "Missed FG")
        film.fieldGoal(team(side).kicker.id, dist, good)
        val events = mutableSetOf<GameEvent>()
        var text: String
        val clockBefore = clock
        clock = max(0, clock - 5)
        clockRunning = false
        if (good) {
            addScore(possession, 3)
            events += GameEvent.FIELD_GOAL
            text = "$iceNote$dist-yard field goal is GOOD."
            scoreLine("$dist-yd field goal", side)
            if (overtime > 0) {
                changePossession(rules.otStartBallOn)
            } else {
                kickingTeam = side
                phase = Phase.KICKOFF
            }
        } else {
            events += GameEvent.FIELD_GOAL_MISSED
            text = "$iceNote$dist-yard field goal is NO GOOD."
            // College rule: the other team takes over at the line of scrimmage, or at its own 20 if the snap was inside the 20.
            if (overtime > 0) changePossession(rules.otStartBallOn) else changePossession((100 - before).coerceIn(20, 99))
        }
        if (pulse.react(events, side, 4, false, quarter, homeScore, awayScore)) events += GameEvent.CROWD_SURGE
        text += twoMinuteNote(clockBefore)
        log += text
        record(b, PlayKind.FIELD_GOAL, text, events)
        val end = endOfPeriodIfNeeded(null)
        return SnapOutcome(listOfNotNull(text, end?.text).joinToString(" "), null, events + (end?.events ?: emptySet()), before, side, false)
    }

    // ---------- quarters, halves, overtime ----------

    private fun endOfPeriodIfNeeded(prefix: String?): SnapOutcome? {
        if (phase == Phase.OVER) {
            if (overAnnounced) return null
            overAnnounced = true
            return SnapOutcome("Final.", null, setOf(GameEvent.GAME_OVER), ballOn, possession, false)
        }
        if (overtime > 0) return null
        if (clock > 0 || phase == Phase.PAT) return null
        val b = snapshot(false)
        val events = mutableSetOf(GameEvent.END_QUARTER)
        val text: String
        when (quarter) {
            1, 3 -> {
                quarter++
                if (quarter == 4) { setup.home.fadeHalftime(0.5); setup.away.fadeHalftime(0.5) }
                clock = 900
                setup.home.rest(Rotation.QUARTER_RECOVERY); setup.away.rest(Rotation.QUARTER_RECOVERY)
                subWindow = true
                text = "End of the ${if (quarter == 2) "1st" else "3rd"} quarter."
            }
            2 -> {
                closeDrive("End of half")
                quarter = 3
                clock = 900
                homeTimeouts = 3; awayTimeouts = 3
                kickingTeam = openingReceiver
                phase = Phase.KICKOFF
                setup.home.halftime(); setup.away.halftime()
                events += GameEvent.HALFTIME
                atHalftime = true
                staffAdjustAtHalf()
                text = "Halftime."
            }
            else -> {
                if (homeScore != awayScore) {
                    closeDrive("End of game")
                    phase = Phase.OVER
                    overAnnounced = true
                    events += GameEvent.GAME_OVER
                    text = "Final."
                } else {
                    closeDrive("End of regulation")
                    startOvertime()
                    text = "Tied at the end of regulation. Overtime!"
                }
            }
        }
        clockRunning = false
        log += text
        record(b, PlayKind.PERIOD, text, events)
        return SnapOutcome(listOfNotNull(prefix, text).joinToString(" "), null, events, ballOn, possession, false)
    }

    private fun startOvertime() {
        setup.home.fadeHalftime(0.0); setup.away.fadeHalftime(0.0)
        overtime = 1
        otPossessionsThisPeriod = 0
        otFirstPossession = TeamSide.AWAY
        possession = otFirstPossession
        phase = Phase.SCRIMMAGE
        ballOn = rules.otStartBallOn; down = 1; distance = 10
        homeTimeouts = 1; awayTimeouts = 1
        setup.home.rest(Rotation.QUARTER_RECOVERY); setup.away.rest(Rotation.QUARTER_RECOVERY)
        subWindow = true
        openDrive()
    }

    private fun otPossessionEnded() {
        otPossessionsThisPeriod++
        if (otPossessionsThisPeriod >= 2) {
            if (homeScore != awayScore) {
                phase = Phase.OVER
                log += "Final in overtime."
                closeDrive("End of game")
                return
            }
            overtime++
            otPossessionsThisPeriod = 0
            // Each overtime period brings one new timeout per team.
            homeTimeouts = 1; awayTimeouts = 1
            otFirstPossession = otFirstPossession.other()
            possession = otFirstPossession
            ballOn = if (rules.shootout(overtime)) rules.twoPointBallOn else rules.otStartBallOn
            down = 1; distance = if (rules.shootout(overtime)) rules.twoPointFrom else 10
            if (overtime > 12) { // safety valve
                if (rng.nextBoolean()) homeScore += 2 else awayScore += 2
                phase = Phase.OVER
            }
        } else {
            ballOn = if (rules.shootout(overtime)) rules.twoPointBallOn else rules.otStartBallOn
            down = 1; distance = if (rules.shootout(overtime)) rules.twoPointFrom else 10
        }
        if (rules.shootout(overtime) && phase != Phase.OVER) {
            // From the 3rd overtime on (in the real 2026 rules), each possession is a single two-point play.
            phase = Phase.PAT
            setUpTry()
        }
    }

    // ---------- display helpers ----------

    fun situationText(): String {
        if (phase == Phase.OVER) return "FINAL"
        if (phase == Phase.KICKOFF) return "KICKOFF"
        if (phase == Phase.PAT) return if (twoPointTry || rules.shootout(overtime)) "2-PT TRY" else "PAT"
        val d = when (down) { 1 -> "1ST"; 2 -> "2ND"; 3 -> "3RD"; else -> "4TH" }
        val dist = if (goalToGo) "GOAL" else distance.toString()
        return "$d & $dist · ${yardText(ballOn).uppercase()}"
    }

    fun yardText(b: Int): String {
        val offAbbr = offenseTeam.info.abbr
        val defAbbr = defenseTeam.info.abbr
        return when {
            b == 50 -> "50"
            b < 50 -> "$offAbbr $b"
            else -> "$defAbbr ${100 - b}"
        }
    }

    fun periodText(): String = when {
        phase == Phase.OVER -> "FINAL"
        overtime > 0 -> "OT$overtime"
        else -> "Q$quarter"
    }

    companion object {
        /** Rebuild a game from its setup and recorded inputs. */
        fun replay(setup: GameSetup, actions: List<GameAction>): GameSim = Replay.replay(setup, actions)

        /**
         * Bump when a change makes the same inputs play out differently (play results, clock, AI calls).
         * 2: realism rebalance (talent gaps, resting starters, clock and two-minute calls).
         * 3: game-day weather and stadium pulse (crowd noise, silent count, weather effects on plays and kicks).
         * 4: computer teams develop during the season (opponent rosters change week to week).
         * 5: trick plays, fakes and kickoff choices (computer coaches call them).
         * 6: QA fixes: input guards, end-zone touchbacks, overtime fixes, two-point tries called by the user,
         *    computer timeouts and last-play field goals, later onside kicks, fewer and better-spread sacks.
         * 7: an offensive foul on a two-point try is walked off and the try replayed (it used to end the try).
         * 8: clock management: kneel-downs, spikes, run-down-and-timeout, the two-minute timeout, the clock
         *    restarting on the ready signal after late first downs, the 10-second runoff, delay of game running the
         *    play clock off; computer coaches use all of these and play for a sure winning kick.
         * 9: realism tuning to real FBS averages: more runs, more penalties (more kinds), harder field goals,
         *    surer extra points, more 4th-down tries, sacks count as rushes in the box score.
         * 10: smarter computer coaches (4th downs by expected points and the scoreboard, the two-point chart,
         *    timeouts to get the ball back, running out the half, situational play calls and defenses).
         * 11: a caught pass only goes out of bounds when the receiver can reach the sideline from the catch.
         * 12: more clock tools: snap at :03 on the play clock, timeout at :03, fake spike, a delay of game on purpose,
         *    ball carriers told to get out of or stay in bounds; real college delay rules (clock starts on the ready
         *    signal before the two-minute timeout, on the snap from punt formation; 10-second runoff after 2:00).
         * 13: the rulebook is a setting of the game ([GameRules]); the real rule that a touchdown in the 2nd
         *    overtime must be followed by a two-point try (it used to allow a kick).
         * 14: the weather can change during a game.
         * 15: players get hurt during games (when [GameSetup.injuries] is on), and opponents bring their injury report.
         * 16: lining up before the snap: audibles, hot routes and defensive checks at the line.
         * 17: the quarterback's hard count (on a snap, and the bluff before a timeout or delay); computer offenses use it.
         * 18: instant replay: close calls can be ruled wrong on the field; the booth reviews them and head coaches
         *    challenge (two a game, a third after a win; a lost challenge costs a timeout).
         * 19: personnel packages: plays carry their personnel (10, 11, 12, 21, 22), a fourth receiver or extra tight
         *    end fills the flexible spots, defenses sub base/nickel/dime/rush/goal line to match (or stay put
         *    against no-huddle), and the user's defense can pick its own package.
         * 20: player-by-player energy and position-group rotation replace the team-wide fatigue; no subs at hurry-up.
         * 21: matchup adjustments (shadow or double their best receiver, spy the quarterback, chip their best
         *    pass rusher, feed your best receiver); computer staffs pick them too.
         * 22: halftime locker room: speeches (calm, fiery, fix one thing) and second-half styles; computer staffs adjust at half.
         * 23: special teams calls: return side, fair catch, punt block, hands team, pooch and coffin-corner punts,
         *    icing the kicker; blocked and muffed punts, roughing the kicker, return touchdowns by call and returner.
         * 24: final QA pass fixes.
         * 25: the red zone squeezes the field (deep zones stop at the end line, tighter throws, stuffed runs near the
         *    goal line) and completions between the 20s are a touch easier.
         * 26: computer coaches use the full two-point chart through the second half (down 8 included), bold ones
         *    early too, like real FBS teams (about one try every four games).
         * 27: routes near the goal line stop a yard inside the end line instead of running out the back of the end
         *    zone, so the catch spot (and how deep the throw counts) fits the field that's left.
         * 28: the ball spreads around: a defense keys on a receiver who keeps catching passes, quarterbacks lean
         *    toward their better receivers, and a back's carries tire him faster, so the backup gets his share.
         * 29: each team rolls a game-day form at kickoff ([DayForm]), so upsets happen as often as in real games.
         * 30: the bigger playbook: 8 more formations, new designs and formation versions of old ones, which the
         *    computer coaches call too.
         * 31: plays are decided by the 22 players moving ([SnapEngine]): blocks, reads, throws and tackles happen on
         *    the field instead of being rolled first and drawn afterwards. Corners play their own side against
         *    left-handed formations.
         * 32: on a speed option the defender with the pitch runs with the back, so fewer of them break long;
         *    a scramble longer than 14 seconds keeps its yards instead of being ruled a throwaway.
         */
        const val RULES_VERSION = 32
        /** Marks a halftime input that carries matchup adjustments (see [halftimeChanges]). */
        const val MATCHUP_MARK = "MATCHUPS"

        /** Chance per snap that someone gets hurt, before the kind of play (see [injuryOnPlay]). */
        const val BASE_INJURY_CHANCE = 0.015
        /** Longest field goal the user can try (the 4th-down card's limit). */
        const val MAX_FIELD_GOAL = 65
        /** The early field goal button shows with this many seconds or fewer left in a half. */
        const val EARLY_FG_SECONDS = 40

        /** College football's two-minute timeout (since 2024) stops the clock at 2:00 of each half. */
        const val TWO_MINUTE_MARK = 120

        /** Run-down-and-timeout stops the clock with this many seconds left: time for one last play. */
        const val BLEED_TO = 3

        /** Game clock a kneel-down takes. */
        const val KNEEL_SECONDS = 2

        /** Least time a spike takes to set up when the clock is running (the user's own thinking time counts too). */
        const val SPIKE_SETUP_SECONDS = 5

        /** Snap at :03 and timeout at :03: seconds left on the play clock. */
        const val SNAP_AT = 3

        /** How much a fake spike that fools the defense helps the throw (taken off the defense's familiarity). */
        const val FAKE_SPIKE_EDGE = 0.8

        /** Time a computer offense takes to line up and spike. */
        const val AI_SPIKE_SECONDS = 7

        /** Touchbacks on punts and turnovers (kickoffs come out to the 25). */
        const val TOUCHBACK_SPOT = 20

        /** Seconds left at which a one-score team with all three timeouts has to try an onside kick. */
        const val ONSIDE_CLOCK = 120

        fun fmtClock(s: Int) = "%d:%02d".format(s / 60, s % 60)

        /** [rangeAdj]: extra yards of range (wind, altitude, cold); [spread]: extra miss chance from wind and rain. */
        fun fgChance(dist: Int, power: Int, accuracy: Int, rangeAdj: Double = 0.0, spread: Double = 0.0): Double {
            // Tuned to real FBS kicking (about 76% overall: nearly automatic inside 30, coin flip past 50).
            val range = 47.5 + (power - 70) / 3.0 + (accuracy - 70) / 6.0 + rangeAdj
            return (1.0 / (1.0 + exp((dist - range) / (7.0 + spread)))).coerceIn(0.02, 0.96)
        }
    }
}
