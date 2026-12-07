package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.Names
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.sim.CoachStyle
import com.pocketcoach.engine.sim.GameEvent
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayKind
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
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
    FIERY("Fiery", "Wears his heart on his sleeve. Takes losses personally and remembers every one.", 0.10, 1.0, 85, true),
    SHOWMAN("Showman", "Loves the spotlight, a good quote and a trick play on a big stage.", 0.12, 2.0, 60, true),
    OLD_SCHOOL("Old school", "Runs the ball, plays field position and punts on 4th down.", -0.18, 0.5, 50, false),
    PROFESSOR("Professor", "Calm and analytical. Trusts the numbers and goes for it on 4th down.", 0.18, 0.8, 20, false),
    CEO("CEO", "A polished program builder. Guarded with the media and rarely rattled.", 0.0, 0.8, 35, false),
    GRINDER("Grinder", "Blue-collar with a chip on his shoulder. Never forgets a slight.", -0.05, 0.7, 75, false),
    PLAYERS_COACH("Players' coach", "Upbeat and loyal to his guys. Hard to make an enemy of.", 0.05, 1.2, 15, false),
}

/** One head coaching job on a computer coach's resume. */
@Serializable
class CoachStop(
    val teamId: String,
    val from: Int,
    /** Last season of the job (0 = still there). */
    var to: Int = 0,
    var wins: Int = 0,
    var losses: Int = 0,
    /** How it ended: "Fired", "Left for Texas", "Retired" (empty while he's there). */
    var exit: String = "",
)

/**
 * A computer head coach (docs/design/season-and-career.md, "Rival coaches and feuds"). Every FBS school has one.
 * His personality sets how he calls a game (4th downs, trick plays, mercy), his career moves through the real-life
 * carousel every offseason (wins, firings, moving up, retiring), and he keeps a feud meter with you.
 */
@Serializable
class HeadCoach(
    val id: Int,
    val name: String,
    var age: Int,
    /** Current school ("" = out of coaching). */
    var teamId: String,
    val personality: CoachPersonality,
    /** His own 4th-down style, -0.3..0.3 (personality and his habits). */
    val boldness: Double,
    var stops: MutableList<CoachStop> = mutableListOf(),
    var confTitles: Int = 0,
    var playoffTrips: Int = 0,
    var natTitles: Int = 0,
    /** Job security pressure, 0..100: 70+ and he's likely fired at season end. */
    var seat: Int = 15,
    var retired: Boolean = false,
    /** Seasons out of coaching in a row. */
    var idleYears: Int = 0,
    /** The feud meter with you, 0..100. */
    var heat: Int = 0,
    /** Your record against him (any school, any role). */
    var vsWins: Int = 0,
    var vsLosses: Int = 0,
    /** Season*100+week of your last game against him, and whether he won it. */
    var lastMeeting: Int = 0,
    var wonLastMeeting: Boolean = false,
    /** What fed the feud, newest first ("2027: you went for it on 4th down up 31"). */
    var notes: MutableList<String> = mutableListOf(),
    /** Seasons already added to his record (so a season counts once). */
    var countedSeason: Int = 0,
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
    /** Last season whose results, firings and retirements were run. */
    var reviewedSeason: Int = 0,
    /** Last offseason whose openings were filled. */
    var filledSeason: Int = 0,
    /** Head coaching jobs open right now (filled during the offseason). */
    var openings: MutableList<String> = mutableListOf(),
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
    private const val MAX_IDLE = 80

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

    /** Make sure every school has a head coach (new careers and saves from before this feature). */
    fun ensure(c: Career) {
        val st = c.coaches
        val rngBase = c.worldSeed xor 0x5EED_C0AC
        for (t in c.teams) {
            if (t.id == c.userTeamId && c.role == Role.HC) continue
            if (st.coaches.any { it.active && it.teamId == t.id }) continue
            if (t.id in st.openings) continue
            val rng = Random(rngBase + t.id.hashCode() * 31L + c.season)
            // The same name the game already showed for this school's coach (awards, older saves).
            val nameRng = Random(c.worldSeed xor (t.id.hashCode().toLong() * 31 + Role.HC.ordinal))
            val name = if (t.id == c.userTeamId) Staff.coach(c, Role.HC)?.name ?: randomName(nameRng) else randomName(nameRng)
            st.coaches += newCoach(c, t.id, name, rng, veteran = true)
        }
        if (c.role != Role.HC) syncBoss(c)
    }

    private fun randomName(rng: Random) = "${Names.first[rng.nextInt(Names.first.size)]} ${Names.last[rng.nextInt(Names.last.size)]}"

    /** The school's old per-school 4th-down style (before coaches had names), so a school's coach keeps his habits. */
    private fun schoolStyle(teamId: String) = ((teamId.hashCode() ushr 3) % 1000) / 1000.0 - 0.5

    private fun newCoach(c: Career, teamId: String, name: String, rng: Random, veteran: Boolean): HeadCoach {
        val st = c.coaches
        val personality = CoachPersonality.entries[rng.nextInt(CoachPersonality.entries.size)]
        val habit = if (veteran) schoolStyle(teamId) * 0.25 else rng.nextDouble(-0.12, 0.12)
        val bold = (habit + personality.boldness * 0.8).coerceIn(-0.3, 0.3)
        val prestige = c.ts(teamId)?.prestige ?: 40
        val age = if (veteran) rng.nextInt(38, 67) else rng.nextInt(37, 53)
        val h = HeadCoach(st.nextId++, name, age, teamId, personality, (bold * 100).roundToInt() / 100.0)
        if (veteran) {
            // A believable resume: years at this school, and often an earlier head coaching job.
            val years = rng.nextInt(1, ((age - 36) / 2).coerceIn(2, 13))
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
            val g = (years - 1) * 12
            val w = (g * rate).roundToInt().coerceIn(0, g)
            h.stops += CoachStop(teamId, c.season - years + 1, 0, w, g - w)
            h.seat = rng.nextInt(5, 35)
        } else {
            h.stops += CoachStop(teamId, c.season + 1)
            h.seat = 5
        }
        h.countedSeason = c.season - 1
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
     * Season review: add the season to every coach's record, update job security, and fire or retire coaches.
     * Openings are filled during the offseason ([fillOpenings]). Runs once a season.
     */
    fun reviewSeason(c: Career): List<String> {
        val st = state(c)
        if (st.reviewedSeason >= c.season) return emptyList()
        st.reviewedSeason = c.season
        st.carousel.clear()
        val rng = Random(c.worldSeed + c.season * 7_331L)
        val out = mutableListOf<String>()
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
            if (h.teamId == c.userTeamId) continue // your boss's job follows your career, not the carousel
            val games = (ts.wins + ts.losses).coerceAtLeast(1)
            val gap = ts.wins.toDouble() / games - expectedRate(ts.prestige)
            val ten = c.season - stop.from + 1
            h.seat = (h.seat * 0.55 + 20 - gap * 120 + (if (ts.confChampion) -15 else 0) + (if (ten <= 1) -10 else 0)).roundToInt().coerceIn(0, 100)
            val school = c.info(h.teamId).school
            val fireChance = when {
                ten <= 1 -> 0
                h.seat >= 85 -> 90
                h.seat >= 70 -> if (ten <= 2) 35 else 70
                h.seat >= 60 -> 15
                else -> 0
            }
            val retireChance = when {
                h.age >= 72 -> 70
                h.age >= 67 -> 30
                h.age >= 63 -> 10
                else -> 0
            } + (if (c.champion == h.teamId && h.age >= 58) 25 else 0)
            when {
                rng.nextInt(100) < retireChance -> {
                    leave(c, h, "Retired"); h.retired = true
                    st.carousel += "$school: ${h.name} retires after ${plural(ten, "season")} (${h.record} career)."
                }
                rng.nextInt(100) < fireChance -> {
                    leave(c, h, "Fired")
                    st.carousel += "$school fires ${h.name} (${stop.wins}-${stop.losses} there)."
                    if (h.heat >= HEATED || h.vsWins + h.vsLosses >= 2) out += "${school} fired ${h.name}, one of your rivals on the sideline."
                }
            }
        }
        // Out-of-work coaches age; most retire after a few years away.
        for (h in st.coaches.filter { !it.retired && it.teamId.isEmpty() }) {
            h.idleYears++
            if (h.age >= 64 || h.idleYears >= 4 || (h.idleYears >= 2 && rng.nextInt(100) < 40)) h.retired = true
        }
        for (h in st.coaches.filter { !it.retired }) h.age++
        trimIdle(c)
        if (st.carousel.isNotEmpty()) {
            News.coaching(c, "The coaching carousel starts spinning", st.carousel.take(6).joinToString(" "), emptyList(), big = false)
        }
        return out
    }

    private fun leave(c: Career, h: HeadCoach, exit: String) {
        val stop = h.current
        if (stop != null) { stop.to = c.season; stop.exit = exit }
        if (h.teamId.isNotEmpty() && h.teamId !in c.coaches.openings && h.teamId != c.userTeamId) c.coaches.openings += h.teamId
        h.teamId = ""
        h.idleYears = 0
    }

    private fun trimIdle(c: Career) {
        val idle = c.coaches.coaches.filter { !it.active && it.heat < HEATED }.sortedBy { it.id }
        val extra = idle.size - MAX_IDLE
        if (extra > 0) c.coaches.coaches.removeAll(idle.take(extra).toSet())
    }

    /** Is [teamId]'s head coaching job open right now? */
    fun isOpen(c: Career, teamId: String) = teamId in state(c).openings

    /** You take a head coaching job: the coach there is pushed out (and won't forget it). */
    fun userTookJob(c: Career, teamId: String, role: Role, oldTeamId: String, oldRole: Role) {
        val st = state(c)
        // Your old school: as head coach you leave an opening; as a coordinator your boss stays.
        if (oldRole == Role.HC && oldTeamId !in st.openings) st.openings += oldTeamId
        st.openings.remove(teamId)
        if (role == Role.HC) {
            st.coaches.firstOrNull { it.active && it.teamId == teamId }?.let { h ->
                leave(c, h, "Replaced by you")
                st.openings.remove(teamId)
                addHeat(h, 30.0)
                note(h, "${c.season}: you took his job at ${c.info(teamId).school}")
                st.carousel += "${c.info(teamId).school} pushes out ${h.name} to hire you."
            }
        }
    }

    /** One of your coordinators leaves to become a head coach: he takes an open job (or [fallback]). Returns the school. */
    fun hireAssistant(c: Career, co: Coach, fallback: String?, rng: Random): String? {
        val st = state(c)
        val job = st.openings.filter { c.info(it).conference !in Postseason.POWER4 && it != c.userTeamId }.randomOrNull(rng)
            ?: fallback?.takeIf { it != c.userTeamId } ?: return null
        st.openings.remove(job)
        st.coaches.firstOrNull { it.active && it.teamId == job }?.let { leave(c, it, "Replaced"); st.openings.remove(job); st.carousel += "${c.info(job).school} lets ${it.name} go." }
        val personality = CoachPersonality.entries[rng.nextInt(CoachPersonality.entries.size)]
        val h = HeadCoach(st.nextId++, co.name, co.age, job, personality, (rng.nextDouble(-0.1, 0.1) + personality.boldness * 0.8).coerceIn(-0.3, 0.3),
            mutableListOf(CoachStop(job, c.season + 1)), seat = 5, heat = 0)
        h.countedSeason = c.season
        note(h, "${c.season}: left your staff to become a head coach")
        st.coaches += h
        st.carousel += "${c.info(job).school} hires your ${co.role.label} ${co.name}."
        return job
    }

    /**
     * Offseason: fill every open job, best jobs first. Successful head coaches at smaller schools move up (opening
     * their old job), out-of-work coaches get second chances, and hot coordinators get their first shot.
     */
    fun fillOpenings(c: Career): List<String> {
        val st = state(c)
        if (st.filledSeason >= c.season) return emptyList()
        st.filledSeason = c.season
        val rng = Random(c.worldSeed + c.season * 9_127L)
        val out = mutableListOf<String>()
        var guard = 0
        while (st.openings.isNotEmpty() && guard++ < 200) {
            val job = st.openings.maxByOrNull { c.ts(it)?.prestige ?: 0 }!!
            st.openings.remove(job)
            if (job == c.userTeamId && c.role == Role.HC) continue
            if (st.coaches.any { it.active && it.teamId == job }) continue
            val prestige = c.ts(job)?.prestige ?: 40
            val school = c.info(job).school
            // Sitting head coaches who are winning at a smaller school (not in their first year).
            val climbers = st.coaches.filter { h ->
                h.active && h.teamId != c.userTeamId && (c.ts(h.teamId)?.prestige ?: 99) <= prestige - 8 && tenure(c, h) >= 2 && h.seat <= 30 && h.age <= 62
            }.sortedByDescending { h -> resume(c, h) + rng.nextDouble(0.0, 0.15) }
            val pick = climbers.firstOrNull()?.takeIf { rng.nextInt(100) < 70 }
            if (pick != null) {
                val from = pick.teamId
                leave(c, pick, "Left for $school")
                hire(c, pick, job)
                st.carousel += "$school hires ${pick.name} away from ${c.info(from).school}."
                if (pick.heat >= HEATED || pick.vsWins + pick.vsLosses >= 2) out += "${pick.name} is the new head coach at $school."
                continue
            }
            val second = st.coaches.filter { !it.retired && it.teamId.isEmpty() && it.age <= 63 && (it.stops.lastOrNull()?.exit != "Replaced by you" || rng.nextBoolean()) }
                .filter { h -> h.stops.maxOfOrNull { c.ts(it.teamId)?.prestige ?: 0 }?.let { it >= prestige - 10 } ?: false }
                .randomOrNull(rng)?.takeIf { rng.nextInt(100) < 35 }
            if (second != null) {
                hire(c, second, job)
                st.carousel += "$school gives ${second.name} another shot."
                if (second.heat >= HEATED) out += "${second.name} is back: the new head coach at $school."
                continue
            }
            val fresh = newCoach(c, job, randomName(rng), rng, veteran = false)
            fresh.countedSeason = c.season
            st.coaches += fresh
            st.carousel += "$school promotes a coordinator: ${fresh.name} gets his first head coaching job."
        }
        st.openings.clear()
        ensure(c)
        if (out.isEmpty() && st.carousel.isNotEmpty()) out += "Coaching carousel: ${plural(st.carousel.size, "move")} around the country. See Rival coaches."
        return out
    }

    private fun resume(c: Career, h: HeadCoach): Double {
        val ts = c.ts(h.teamId) ?: return 0.0
        val rate = ts.wins.toDouble() / (ts.wins + ts.losses).coerceAtLeast(1)
        return rate - expectedRate(ts.prestige) + h.confTitles * 0.03 + h.playoffTrips * 0.04 + h.natTitles * 0.1
    }

    private fun hire(c: Career, h: HeadCoach, job: String) {
        h.teamId = job
        h.idleYears = 0
        h.seat = 5
        h.stops += CoachStop(job, c.season + 1)
        h.countedSeason = c.season
    }

    /** Offseason: feuds cool with time, slower for coaches who hold grudges. */
    fun coolDown(c: Career) {
        for (h in state(c).coaches) h.heat = (h.heat * (0.5 + h.personality.temper / 250.0)).toInt()
    }

    /** Coaches you have history with, hottest first. */
    fun feuds(c: Career): List<HeadCoach> =
        state(c).coaches.filter { !it.retired && (it.heat >= 20 || it.vsWins + it.vsLosses > 0) && it.teamId != c.userTeamId }
            .sortedWith(compareByDescending<HeadCoach> { it.heat }.thenByDescending { it.vsWins + it.vsLosses })

    /** Seed for a team's coach ratings (unchanged by this feature). */
    @Suppress("unused")
    private fun level(c: Career, teamId: String) = TeamFactory.coachRating(c.ts(teamId)?.prestige ?: 40, c.worldSeed + c.season)
}
