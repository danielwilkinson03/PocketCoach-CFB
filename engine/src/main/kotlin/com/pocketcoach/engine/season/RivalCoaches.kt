package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.sim.CoachStyle
import com.pocketcoach.engine.sim.GameEvent
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayKind
import com.pocketcoach.engine.sim.TeamSide
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/** A head coach's personality: how he calls a game, how he talks and how long he holds a grudge. */
@Serializable
enum class CoachPersonality(
    val label: String,
    val blurb: String,
    /** Added to his 4th-down boldness (-0.2 punts a lot, +0.2 goes for it a lot). */
    val boldness: Double,
    /** How often he dials up trick plays and fakes (1.0 = a normal coach). */
    val trickiness: Double,
    /** 0..100: how easily he takes things personally and how long it lasts. */
    val temper: Int,
    /** Keeps his starters in and keeps scoring when he's way ahead of someone he's feuding with. */
    val noMercy: Boolean,
) {
    @SerialName("FI") FIERY("Fiery", "Wears his heart on his sleeve. Takes losses personally and remembers every one.", 0.10, 1.0, 85, true),
    @SerialName("SH") SHOWMAN("Showman", "Loves the spotlight, a good quote and a trick play on a big stage.", 0.12, 2.0, 60, true),
    @SerialName("OS") OLD_SCHOOL("Old school", "Runs the ball, plays field position and punts on 4th down.", -0.18, 0.5, 50, false),
    @SerialName("PR") PROFESSOR("Professor", "Calm and analytical. Trusts the numbers and goes for it on 4th down.", 0.18, 0.8, 20, false),
    @SerialName("CE") CEO("CEO", "A polished program builder. Guarded with the media and rarely rattled.", 0.0, 0.8, 35, false),
    @SerialName("GR") GRINDER("Grinder", "Blue-collar with a chip on his shoulder. Never forgets a slight.", -0.05, 0.7, 75, false),
    @SerialName("PC") PLAYERS_COACH("Players' coach", "Upbeat and loyal to his guys. Hard to make an enemy of.", 0.05, 1.2, 15, false),
}

/** One head coaching job on a computer coach's resume. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
class CoachStop(
    @SerialName("t") val teamId: String,
    @SerialName("f") val from: Int,
    /** Last season of the job (0 = still there). */
    @SerialName("o") @EncodeDefault(EncodeDefault.Mode.NEVER) var to: Int = 0,
    @SerialName("w") @EncodeDefault(EncodeDefault.Mode.NEVER) var wins: Int = 0,
    @SerialName("l") @EncodeDefault(EncodeDefault.Mode.NEVER) var losses: Int = 0,
    /** How it ended: "Fired", "Left for Texas", "Retired" (empty while he's there). */
    @SerialName("x") @EncodeDefault(EncodeDefault.Mode.NEVER) var exit: String = "",
)

/**
 * A computer head coach (docs/design/season-and-career.md, "Rival coaches and feuds"). Every FBS school has one.
 * His personality sets how he calls a game (4th downs, trick plays, mercy), his career moves through the real-life
 * carousel every offseason (wins, firings, moving up, retiring), and he keeps a feud meter with you.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
class HeadCoach(
    @SerialName("i") val id: Int,
    @SerialName("n") val name: String,
    @SerialName("a") var age: Int,
    /** Current school ("" = out of coaching). */
    @SerialName("t") var teamId: String,
    @SerialName("p") val personality: CoachPersonality,
    /** His own 4th-down style, -0.3..0.3 (personality and his habits). */
    @SerialName("b") val boldness: Double,
    @SerialName("s") var stops: MutableList<CoachStop> = mutableListOf(),
    @SerialName("ct") @EncodeDefault(EncodeDefault.Mode.NEVER) var confTitles: Int = 0,
    @SerialName("pt") @EncodeDefault(EncodeDefault.Mode.NEVER) var playoffTrips: Int = 0,
    @SerialName("nt") @EncodeDefault(EncodeDefault.Mode.NEVER) var natTitles: Int = 0,
    /** Job security pressure, 0..100: 70+ and he's likely fired at season end. */
    @SerialName("h") var seat: Int = 15,
    @SerialName("r") @EncodeDefault(EncodeDefault.Mode.NEVER) var retired: Boolean = false,
    /** Seasons out of coaching in a row. */
    @SerialName("iy") @EncodeDefault(EncodeDefault.Mode.NEVER) var idleYears: Int = 0,
    /** The feud meter with you, 0..100. */
    @SerialName("e") @EncodeDefault(EncodeDefault.Mode.NEVER) var heat: Int = 0,
    /** Your record against him (any school, any role). */
    @SerialName("vw") @EncodeDefault(EncodeDefault.Mode.NEVER) var vsWins: Int = 0,
    @SerialName("vl") @EncodeDefault(EncodeDefault.Mode.NEVER) var vsLosses: Int = 0,
    /** Season*100+week of your last game against him, and whether he won it. */
    @SerialName("lm") @EncodeDefault(EncodeDefault.Mode.NEVER) var lastMeeting: Int = 0,
    @SerialName("wl") @EncodeDefault(EncodeDefault.Mode.NEVER) var wonLastMeeting: Boolean = false,
    /** What fed the feud, newest first ("2027: you went for it on 4th down up 31"). */
    @SerialName("no") @EncodeDefault(EncodeDefault.Mode.NEVER) var notes: MutableList<String> = mutableListOf(),
    /** Seasons already added to his record (so a season counts once). */
    @SerialName("c") var countedSeason: Int = 0,
) {
    val wins get() = stops.sumOf { it.wins }
    val losses get() = stops.sumOf { it.losses }
    val record get() = "$wins-$losses"
    val current get() = stops.lastOrNull()?.takeIf { it.to == 0 && teamId.isNotEmpty() }
    val active get() = !retired && teamId.isNotEmpty()
    val vsRecord get() = "$vsWins-$vsLosses"
}

@Serializable
class CoachLeagueState(
    val coaches: MutableList<HeadCoach> = mutableListOf(),
    var nextId: Int = 1,
    /** Last season added to every coach's record. */
    var reviewedSeason: Int = 0,
    /** The latest coaching carousel: every firing, retirement and hire, newest first. */
    var carousel: MutableList<String> = mutableListOf(),
    /** The handshake after your latest game (shown on the postgame screen). */
    var handshake: String = "",
    var handshakeGame: Int = 0,
)

/**
 * Rival head coaches and feuds. Every computer school has a named head coach with a personality and a career; he
 * calls games in his own style, and how your games against him go (running up the score, upsets, trash talk at your
 * press conference, taking his job) builds a feud meter that gives the next meeting an edge.
 */
object RivalCoaches {
    /** Feud meter levels. */
    const val HEATED = 40
    const val BITTER = 65
    /** Most out-of-work and retired coaches kept (the oldest drop off). */
    private const val MAX_IDLE = 25

    fun state(c: Career): CoachLeagueState {
        ensure(c)
        return c.coaches
    }

    fun byId(c: Career, id: Int) = state(c).coaches.firstOrNull { it.id == id }

    /** The head coach at [teamId] (for your own school: your boss, when you're a coordinator). */
    fun coachAt(c: Career, teamId: String): HeadCoach? =
        if (teamId == "fcs") null else state(c).coaches.firstOrNull { it.active && it.teamId == teamId }

    /** The head coach on the other sideline this week. */
    fun opponentCoach(c: Career): HeadCoach? = c.userGameThisWeek()?.let { coachAt(c, it.opponentOf(c.userTeamId)) }

    fun heatLabel(heat: Int) = when {
        heat >= BITTER -> "Bitter feud"
        heat >= HEATED -> "Heated"
        heat >= 20 -> "Cool"
        else -> "Friendly"
    }

    /** "Safe", "Warm" or "Hot" seat. */
    fun seatLabel(h: HeadCoach) = when {
        h.seat >= 60 -> "Hot seat"
        h.seat >= 35 -> "Warm seat"
        else -> "Safe"
    }

    fun tenure(c: Career, h: HeadCoach) = h.current?.let { c.season - it.from + 1 } ?: 0

    /** A one-line style report: what to expect from him on game day. */
    fun styleLine(h: HeadCoach): String {
        val fourth = when {
            h.boldness >= 0.15 -> "goes for it on 4th down a lot"
            h.boldness <= -0.12 -> "punts and kicks on 4th down"
            else -> "middle of the road on 4th down"
        }
        val tricks = when {
            h.personality.trickiness >= 1.5 -> "loves trick plays and fakes"
            h.personality.trickiness <= 0.6 -> "almost never runs a trick play"
            else -> "runs a trick play now and then"
        }
        return "${fourth.replaceFirstChar { it.uppercase() }}, $tricks."
    }

    // ---------- building the league ----------

    /**
     * Who coaches where comes from the computer programs ([League]: hiring, firing and skill). This keeps a [HeadCoach]
     * (personality, resume, feud) for each of them: a new name at a school means the old coach left (fired, retired,
     * hired away or replaced by you) and the new one either moved from another school or is new to head coaching.
     */
    fun ensure(c: Career) {
        val st = c.coaches
        val lg = League.ensure(c)
        val first = st.coaches.isEmpty()
        val rngBase = c.worldSeed xor 0x5EED_C0AC
        val offseason = c.phase == SeasonPhase.OFFSEASON || c.phase == SeasonPhase.REVIEW
        // A head coach from your coaching tree is the coach at his school (the tree moves its own coaches).
        fun programName(teamId: String): String =
            if (teamId == c.userTeamId && c.role == Role.HC) ""
            else CoachingTree.coachAt(c, teamId, Role.HC)?.name ?: lg.programs[teamId]?.coachName.orEmpty()
        val start = nextSeason(c, offseason)
        // 1. Coaches whose school has someone else now: hired away (his name is now another school's coach), or out.
        for (h in st.coaches.filter { it.active && programName(it.teamId) != it.name }) {
            val school = c.info(h.teamId).school
            val dest = c.teams.firstOrNull { t -> t.id != h.teamId && programName(t.id) == h.name && st.coaches.none { it.active && it.teamId == t.id && it.name == h.name } }
            when {
                h.teamId == c.userTeamId && c.role == Role.HC -> {
                    leave(c, h, "Replaced by you")
                    addHeat(h, 30.0)
                    note(h, "${c.season}: you took his job at $school")
                    st.carousel += "$school pushes out ${h.name} to hire you."
                }
                dest != null -> {
                    val to = c.info(dest.id).school
                    leave(c, h, "Left for $to")
                    st.carousel += "$to hires ${h.name} away from $school."
                    // A coach who walked into a sitting coach's job: that man is out (handled when his own turn comes).
                    st.coaches.firstOrNull { it.active && it.teamId == dest.id }?.let { other ->
                        if (other.age >= 63) { leave(c, other, "Retired"); other.retired = true } else leave(c, other, "Fired")
                        st.carousel += "${c.info(dest.id).school} moves on from ${other.name}."
                    }
                    h.teamId = dest.id
                    h.idleYears = 0
                    h.stops += CoachStop(dest.id, start)
                    h.countedSeason = maxOf(h.countedSeason, start - 1)
                }
                h.age >= 63 -> { leave(c, h, "Retired"); h.retired = true; st.carousel += "$school: ${h.name} retires (${h.record} career)." }
                else -> { leave(c, h, "Fired"); st.carousel += "$school moves on from ${h.name}." }
            }
        }
        // 2. Schools without a coach: an old name back in the game, or someone new to head coaching.
        for (t in c.teams) {
            val name = programName(t.id).takeIf { it.isNotBlank() } ?: continue
            if (st.coaches.any { it.active && it.teamId == t.id }) continue
            val school = c.info(t.id).school
            val back = st.coaches.firstOrNull { !it.retired && it.teamId.isEmpty() && it.name == name }
            if (back != null) {
                st.carousel += "$school gives ${back.name} another shot."
                back.teamId = t.id
                back.idleYears = 0
                back.stops += CoachStop(t.id, start)
                back.countedSeason = maxOf(back.countedSeason, start - 1)
                continue
            }
            val rng = Random(rngBase + t.id.hashCode() * 31L + c.season)
            val years = lg.programs[t.id]?.coachYears ?: 0
            val h = newCoach(c, t.id, name, rng, veteran = first && years > 0, years = years, from = start)
            st.coaches += h
            if (!first) st.carousel += "$school hires ${h.name}, a first-time head coach."
        }
        if (c.role != Role.HC) syncBoss(c)
    }

    /** First season a coach hired now coaches: next season during the review and offseason. */
    private fun nextSeason(c: Career, offseason: Boolean) = if (offseason) c.season + 1 else c.season

    /** The school's old per-school 4th-down style (before coaches had names), so a school's coach keeps his habits. */
    private fun schoolStyle(teamId: String) = ((teamId.hashCode() ushr 3) % 1000) / 1000.0 - 0.5

    private fun newCoach(c: Career, teamId: String, name: String, rng: Random, veteran: Boolean, years: Int, from: Int): HeadCoach {
        val st = c.coaches
        val personality = CoachPersonality.entries[rng.nextInt(CoachPersonality.entries.size)]
        val habit = if (veteran) schoolStyle(teamId) * 0.25 else rng.nextDouble(-0.12, 0.12)
        val bold = (habit + personality.boldness * 0.8).coerceIn(-0.3, 0.3)
        val prestige = c.ts(teamId)?.prestige ?: 40
        val age = if (veteran) (38 + years + rng.nextInt(0, 22)).coerceAtMost(68) else rng.nextInt(37, 53)
        val h = HeadCoach(st.nextId++, name, age, teamId, personality, (bold * 100).roundToInt() / 100.0)
        if (veteran) {
            // A believable resume: his years at this school, and often an earlier head coaching job.
            val rate = (0.32 + prestige / 220.0 + rng.nextDouble(-0.1, 0.1)).coerceIn(0.25, 0.85)
            if (age >= 50 && rng.nextInt(100) < 55) {
                val earlier = rng.nextInt(3, 8)
                val small = c.teams.filter { it.id != teamId && it.prestige < prestige }.randomOrNull(rng)
                if (small != null) {
                    val g = earlier * 12
                    val w = (g * (rate + 0.05)).roundToInt().coerceIn(0, g)
                    h.stops += CoachStop(small.id, c.season - years - earlier, c.season - years - 1, w, g - w, "Left for ${c.info(teamId).school}")
                }
            }
            val g = years * 12
            val w = (g * rate).roundToInt().coerceIn(0, g)
            h.stops += CoachStop(teamId, c.season - years, 0, w, g - w)
            h.seat = rng.nextInt(5, 35)
        } else {
            h.stops += CoachStop(teamId, from)
            h.seat = 5
        }
        h.countedSeason = from - 1
        return h
    }
    /** As a coordinator, your head coach on the staff list is the league's coach at your school. */
    fun syncBoss(c: Career) {
        if (c.role == Role.HC) return
        val boss = c.coaches.coaches.firstOrNull { it.active && it.teamId == c.userTeamId } ?: return
        val staffHc = Staff.coach(c, Role.HC) ?: return
        if (staffHc.name == boss.name) return
        c.staff.remove(staffHc)
        c.staff += Coach(boss.name, Role.HC, staffHc.calling, staffHc.recruiting, staffHc.development, staffHc.scheme, 0, boss.age)
    }

    // ---------- game day ----------

    /** How the computer coach at [teamId] calls today's game against you (his habits plus the feud). */
    fun style(c: Career, teamId: String): CoachStyle {
        val h = coachAt(c, teamId) ?: return CoachStyle.DEFAULT
        if (teamId == c.userTeamId) return CoachStyle.DEFAULT
        val bitter = h.heat >= BITTER
        return CoachStyle(
            boldness = (h.boldness + if (bitter) 0.08 else 0.0).coerceIn(-0.35, 0.4),
            trickiness = h.personality.trickiness * (if (bitter) 1.5 else 1.0),
            noMercy = bitter && (h.personality.noMercy || h.heat >= 80),
        )
    }

    /** The extra edge in a meeting with a coach you're feuding with. */
    class Edge(val coach: HeadCoach, val opponentFiredUp: Boolean, val revenge: Boolean, val noMercy: Boolean, val line: String)

    fun edge(c: Career, opponentId: String): Edge? {
        val h = coachAt(c, opponentId) ?: return null
        if (h.heat < HEATED) return null
        val revenge = h.wonLastMeeting && h.lastMeeting > 0
        val noMercy = style(c, opponentId).noMercy
        val line = buildString {
            append("${h.name} has had this one circled. His team plays fired up.")
            if (revenge) append(" Your players haven't forgotten the last meeting either: they're fired up too.")
            if (noMercy) append(" Don't expect him to call off the dogs if he gets ahead.")
        }
        return Edge(h, true, revenge, noMercy, line)
    }

    /** A short line for the opponent card: "Coach Ray Holt (Fiery) · Heated · you're 2-1". */
    fun matchupLine(c: Career, opponentId: String): String? {
        val h = coachAt(c, opponentId) ?: return null
        val vs = if (h.vsWins + h.vsLosses > 0) " · you're ${h.vsRecord} vs him" else ""
        val feud = if (h.heat >= 20) " · ${heatLabel(h.heat)}" else ""
        return "Coach ${h.name} (${h.personality.label})$feud$vs"
    }

    private fun note(h: HeadCoach, text: String) {
        h.notes.add(0, text)
        while (h.notes.size > 8) h.notes.removeAt(h.notes.lastIndex)
    }

    private fun addHeat(h: HeadCoach, base: Double) {
        val scaled = if (base > 0) base * (0.5 + h.personality.temper / 100.0) else base
        h.heat = (h.heat + scaled.roundToInt()).coerceIn(0, 100)
    }

    /**
     * After your game: the handshake, the feud meter and your record against him. [preChance] is your win chance
     * before kickoff. Returns news lines (also writes a story for a heated game).
     */
    fun afterUserGame(c: Career, game: ScheduledGame, sim: GameSim, preChance: Double, firedUp: Boolean): List<String> {
        val oppId = game.opponentOf(c.userTeamId)
        val h = coachAt(c, oppId) ?: return emptyList()
        val userSide = if (game.homeId == c.userTeamId) TeamSide.HOME else TeamSide.AWAY
        val us = sim.score(userSide)
        val them = sim.score(userSide.other())
        val won = us > them
        val margin = abs(us - them)
        val before = h.heat
        val yr = c.season
        val reasons = mutableListOf<String>()
        val rivalry = game.rivalry.isNotEmpty() || Rivalries.series(c, game.homeId, game.awayId) != null
        val mult = if (rivalry) 1.4 else 1.0
        // Scoring or going for it late in a blowout reads as running it up (both ways).
        var ranUp = 0
        var ranOnUs = 0
        var calledOff = false
        for (p in sim.plays) {
            if (p.kind != PlayKind.SCRIMMAGE || p.quarterNumber < 4 || p.overtime > 0) continue
            val td = GameEvent.TOUCHDOWN in p.events && p.type != com.pocketcoach.engine.sim.PlayType.INTERCEPTION && p.type != com.pocketcoach.engine.sim.PlayType.FUMBLE_LOST
            val lateFourth = p.down == 4 && p.marginBefore >= 21
            if (p.offense == userSide && p.marginBefore >= 21 && (td || lateFourth)) ranUp++
            if (p.offense != userSide && p.marginBefore >= 21 && (td || lateFourth)) ranOnUs++
        }
        if (won && margin >= 21 && ranUp == 0) calledOff = true
        if (ranUp > 0) {
            addHeat(h, (10.0 + 6 * (ranUp - 1).coerceAtMost(2)) * mult)
            reasons += "$yr: you kept scoring up big on him"
        }
        if (ranOnUs > 0) {
            addHeat(h, 8.0 * mult)
            reasons += "$yr: he kept his foot on the gas up big on you"
        }
        if (won && preChance < 0.35) { addHeat(h, 9.0 * mult); reasons += "$yr: your upset win over him" }
        if (won && margin <= 3) { addHeat(h, 5.0 * mult); reasons += "$yr: a last-minute loss to you" }
        if (!won && margin <= 3) addHeat(h, 3.0 * mult)
        if (won && margin >= 28) addHeat(h, 4.0 * mult)
        if (firedUp) { addHeat(h, 10.0); reasons += "$yr: bulletin-board quotes from your press conference" }
        if (rivalry && won) addHeat(h, 4.0)
        if (calledOff) { addHeat(h, -6.0); reasons += "$yr: you called off the dogs, and he noticed" }
        // A win settles him down a little (unless he holds grudges).
        if (!won && h.personality.temper < 70) addHeat(h, -4.0)
        reasons.forEach { note(h, it) }
        if (won) h.vsWins++ else h.vsLosses++
        h.lastMeeting = c.season * 100 + c.week
        h.wonLastMeeting = !won
        // The handshake at midfield.
        val shake = when {
            h.heat >= BITTER && won -> "${h.name} gave you the quickest handshake you've ever had and didn't look you in the eye."
            h.heat >= BITTER -> "${h.name} held the handshake a second too long and said something you won't repeat. This one is personal."
            h.heat >= HEATED && won -> "A cold handshake from ${h.name}. He walked off without a word."
            h.heat >= HEATED -> "${h.name} shook your hand with a smirk: \"See you next year.\""
            calledOff -> "${h.name} thanked you at midfield for calling off the dogs."
            won -> "${h.name} shook your hand: \"Good game, Coach. Your guys played hard.\""
            else -> "A respectful handshake with ${h.name}: \"You've got a good team, Coach.\""
        }
        c.coaches.handshake = shake
        c.coaches.handshakeGame = c.season * 100 + c.week
        val out = mutableListOf<String>()
        if (h.heat >= HEATED && before < HEATED) out += "Feud alert: ${h.name} of ${c.info(oppId).school} is not happy with you."
        if (h.heat >= BITTER && before < BITTER) out += "It's a full-blown feud between you and ${h.name}."
        if (h.heat >= HEATED) {
            News.coaching(c, "Handshake watch: ${c.userTeam.school} vs ${c.info(oppId).school}", "$shake ${reasons.firstOrNull()?.substringAfter(": ")?.let { "The talk afterward was all about $it." } ?: ""}".trim(),
                listOf(c.userTeamId, oppId), big = h.heat >= BITTER)
        }
        return out
    }

    // ---------- the carousel ----------

    /** Expected win share for a school's prestige. */
    private fun expectedRate(prestige: Int) = (0.3 + prestige / 160.0).coerceIn(0.3, 0.85)

    /**
     * Season review: add the season to every coach's record and update his job security (shown on his page; the
     * firings themselves happen in [League.carousel]). Runs once a season.
     */
    fun reviewSeason(c: Career) {
        val st = state(c)
        if (st.reviewedSeason >= c.season) return
        st.reviewedSeason = c.season
        st.carousel.clear()
        for (h in st.coaches.filter { it.active }) {
            val stop = h.current ?: continue
            val ts = c.ts(h.teamId) ?: continue
            if (h.countedSeason < c.season && stop.from <= c.season) {
                stop.wins += ts.wins; stop.losses += ts.losses
                if (ts.confChampion) h.confTitles++
                if (h.teamId in c.playoffSeeds) h.playoffTrips++
                if (c.champion == h.teamId) h.natTitles++
                h.countedSeason = c.season
            }
            val games = (ts.wins + ts.losses).coerceAtLeast(1)
            val gap = ts.wins.toDouble() / games - expectedRate(ts.prestige)
            h.seat = (h.seat * 0.55 + 20 - gap * 120 + (if (ts.confChampion) -15 else 0) + (if (tenure(c, h) <= 1) -10 else 0)).roundToInt().coerceIn(0, 100)
        }
    }

    /**
     * Offseason, after the computer programs' carousel and your move: bring every coach's resume up to date, age
     * everyone a year, and return news about coaches you have history with.
     */
    fun afterCarousel(c: Career): List<String> {
        val st = c.coaches
        ensure(c)
        val out = mutableListOf<String>()
        for (line in st.carousel) {
            val h = st.coaches.firstOrNull { line.contains(it.name) && (it.heat >= HEATED || it.vsWins + it.vsLosses >= 2) } ?: continue
            out += "Coaching carousel: $line"
            if (out.size >= 3) break
            }
        for (h in st.coaches.filter { !it.retired && it.teamId.isEmpty() }) {
            h.idleYears++
            if (h.age >= 64 || h.idleYears >= 4) h.retired = true
        }
        for (h in st.coaches.filter { !it.retired }) h.age++
        trimIdle(c)
        if (st.carousel.isNotEmpty()) {
            News.coaching(c, "The coaching carousel", st.carousel.take(6).joinToString(" "), emptyList())
        }
        return out
    }

    private fun leave(c: Career, h: HeadCoach, exit: String) {
        val stop = h.current
        if (stop != null) { stop.to = c.season; stop.exit = exit }
        h.teamId = ""
        h.idleYears = 0
    }

    private fun trimIdle(c: Career) {
        val idle = c.coaches.coaches.filter { !it.active && it.heat < HEATED }.sortedBy { it.id }
        val extra = idle.size - MAX_IDLE
        if (extra > 0) c.coaches.coaches.removeAll(idle.take(extra).toSet())
    }

    /**
     * One of your coordinators leaves to become head coach at [teamId] (a smaller school): he replaces the coach
     * there and becomes a rival you may face. Returns the school.
     */
    fun hireAssistant(c: Career, co: Coach, teamId: String?): String? {
        if (teamId == null || teamId == c.userTeamId) return null
        val prog = League.ensure(c).programs[teamId] ?: return null
        prog.coachName = co.name
        // A first-time head coach rates about like any new hire at a school this size; a sharp play caller a bit better.
        prog.coach = (League.typicalCoach(c.ts(teamId)?.prestige ?: 30) + ((co.calling - 70) * 0.15).coerceIn(-3.0, 3.0)).roundToInt().coerceIn(35, 92)
        prog.coachYears = 0
        prog.hotSeat = 0
        ensure(c)
        c.coaches.coaches.firstOrNull { it.active && it.teamId == teamId && it.name == co.name }?.let { note(it, "${c.season}: left your staff to become a head coach") }
        return teamId
    }

    /** Offseason: feuds cool with time, slower for coaches who hold grudges. */
    fun coolDown(c: Career) {
        for (h in state(c).coaches) h.heat = (h.heat * (0.5 + h.personality.temper / 250.0)).toInt()
    }

    /** Coaches you have history with, hottest first. */
    fun feuds(c: Career): List<HeadCoach> =
        state(c).coaches.filter { !it.retired && (it.heat >= 20 || it.vsWins + it.vsLosses > 0) && it.teamId != c.userTeamId }
            .sortedWith(compareByDescending<HeadCoach> { it.heat }.thenByDescending { it.vsWins + it.vsLosses })

}
