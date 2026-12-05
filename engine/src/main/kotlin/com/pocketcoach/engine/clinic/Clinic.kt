package com.pocketcoach.engine.clinic

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.AiCoach
import com.pocketcoach.engine.sim.DefCall
import com.pocketcoach.engine.sim.DefLook
import com.pocketcoach.engine.sim.DefTendency
import com.pocketcoach.engine.sim.Formation
import com.pocketcoach.engine.sim.GameTeam
import com.pocketcoach.engine.sim.Matchups
import com.pocketcoach.engine.sim.OffConcept
import com.pocketcoach.engine.sim.OffPlay
import com.pocketcoach.engine.sim.OffenseCall
import com.pocketcoach.engine.sim.PlayContext
import com.pocketcoach.engine.sim.PlayResolver
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.Pt
import com.pocketcoach.engine.sim.TeamFactory
import kotlin.random.Random

/**
 * The coach's clinic: a tutorial that teaches the game's systems and how to read defenses.
 *
 * Lessons are plain data (see [ClinicLessons]). To teach a new feature, add a [ClinicLesson] to
 * [ClinicLessons.all] with a new id; the clinic screen shows it with a NEW tag until it is finished.
 * Visuals come from the real game rules (the same pre-snap looks, play art and matchup table the
 * game uses), so the clinic can't drift from how the game actually plays.
 */
data class ClinicLesson(
    /** Stable id, used to remember which lessons are finished. Never reuse or rename one. */
    val id: String,
    val chapter: ClinicChapter,
    val title: String,
    val summary: String,
    val pages: List<ClinicPage>,
    val quiz: List<ClinicQuestion> = emptyList(),
    /** Who it matters most to; shown as a small tag. Empty means everyone. */
    val forRole: String = "",
)

enum class ClinicChapter(val label: String) {
    BASICS("The basics"),
    GAME_DAY("Game day"),
    READING("Reading the defense"),
    DEFENSE("Calling the defense"),
    WEEK("Your week"),
    PROGRAM("Building a program"),
}

data class ClinicPage(
    val heading: String,
    val body: List<String>,
    val visual: ClinicVisual = ClinicVisual.None,
)

data class ClinicQuestion(
    val prompt: String,
    val options: List<String>,
    val correct: Int,
    val explain: String,
    val visual: ClinicVisual = ClinicVisual.None,
)

/** Pictures a clinic page can show. The app draws each with the same pieces the game screen uses. */
sealed interface ClinicVisual {
    data object None : ClinicVisual

    /** The field before the snap, with the defense showing [look] against [formation]. */
    data class Field(val look: DefLook, val formation: Formation = Formation.DOUBLES) : ClinicVisual

    /** Offensive play art from the playbook. */
    data class OffArt(val playId: String, val flipped: Boolean = false) : ClinicVisual

    /** Defensive play art from the playbook. */
    data class DefArt(val defId: String) : ClinicVisual

    /** The concept-vs-call cheat sheet, built from the game's real matchup table. */
    data object MatchupChart : ClinicVisual

    /** A simple labelled list, for things like costs or a calendar. */
    data class Table(val rows: List<Pair<String, String>>) : ClinicVisual
}

/** One dot on a clinic field picture: label, offense or not, where he lines up (yards from the ball). */
data class ClinicDot(val label: String, val offense: Boolean, val at: Pt)

/** Builds clinic field pictures with the real alignment rules from [PlayResolver]. */
object ClinicField {
    private val teams: Pair<GameTeam, GameTeam> by lazy {
        val pack = DataPackLoader.load()
        val sorted = pack.teams.sortedByDescending { it.overall }
        val off = TeamFactory.aiTeam(sorted[0], 7L, pack.season, idBase = 700_000)
        val def = TeamFactory.aiTeam(sorted[1], 7L, pack.season, idBase = 800_000)
        off to def
    }

    val offenseInfo get() = teams.first.info
    val defenseInfo get() = teams.second.info

    fun picture(look: DefLook, play: OffPlay, defenseTeam: GameTeam = teams.second, offenseTeam: GameTeam = teams.first): List<ClinicDot> {
        val ctx = PlayContext(
            offense = offenseTeam, defense = defenseTeam, call = OffenseCall(play),
            defPlay = Playbook.forCategory(look.shownCall).first(),
            ballOn = 35, down = 1, distance = 10, hostileCrowd = 0.0, offenseFatigue = 0.0, defenseFatigue = 0.0, withAnimation = false,
        )
        return PlayResolver(Random(1)).preSnapPicture(ctx, look).map { ClinicDot(it.first, it.second, it.third) }
    }

    fun picture(v: ClinicVisual.Field): List<ClinicDot> = picture(v.look, playFor(v.formation))

    fun playFor(f: Formation): OffPlay = Playbook.offense.firstOrNull { it.formation == f } ?: Playbook.offense.first()

    fun look(call: DefCall, vararg tendencies: DefTendency, hint: String? = null) = DefLook.of(call, tendencies.toSet(), hint)
}

/** Plain-English grades for the matchup table, shared by the cheat sheet and drill answers. */
object ClinicMatchups {
    val calls = listOf(DefCall.BASE_ZONE, DefCall.TWO_DEEP, DefCall.MAN_PRESS, DefCall.BLITZ, DefCall.RUN_STUFF, DefCall.PREVENT)

    fun grade(edge: Double): String = when {
        edge >= 1.5 -> "Great"
        edge >= 0.5 -> "Good"
        edge > -0.5 -> "Even"
        edge > -1.5 -> "Risky"
        else -> "Bad"
    }

    /** Best offensive concepts against a defensive call, best first. */
    fun bestAgainst(call: DefCall, n: Int = 2): List<OffConcept> =
        OffConcept.entries.filter { it != OffConcept.TRICK }.sortedByDescending { Matchups.edge(it, call) }.take(n)

    fun worstAgainst(call: DefCall): OffConcept = OffConcept.entries.filter { it != OffConcept.TRICK }.minBy { Matchups.edge(it, call) }

    /** Best defensive calls against an offensive concept (lower edge is better for the defense). */
    fun bestDefenseAgainst(concept: OffConcept, n: Int = 2): List<DefCall> = calls.sortedBy { Matchups.edge(concept, it) }.take(n)
}

/** Kinds of practice reps in the clinic's film room. */
enum class DrillKind(val title: String, val blurb: String) {
    READ_DEFENSE("Read the defense", "Real pre-snap looks at game rates. Name the coverage before the snap."),
    DISGUISE("Disguise school", "Half of these looks are fakes. Find the late tell, or learn when there isn't one."),
    READ_OFFENSE("Read the offense", "For defensive coordinators: see the formation, call run or pass."),
}

/** One rep in the film room. */
data class DrillRep(
    val kind: DrillKind,
    val dots: List<ClinicDot>,
    val look: DefLook?,
    val formation: Formation,
    val prompt: String,
    val options: List<String>,
    val correct: Int,
    /** Shown after the answer: what it really was and why. */
    val reveal: List<String>,
    /** The coach's-read line the game shows (hidden until asked for). */
    val coachRead: String,
    val disguised: Boolean,
)

/** Generates film-room reps from the real disguise rules ([AiCoach.disguise]) and real alignments. */
object ClinicDrills {
    private val teamCache = mutableMapOf<Int, GameTeam>()

    /** Defense with a coordinator of the given skill (better coordinators disguise more). */
    private fun defenseWith(coach: Int): GameTeam = teamCache.getOrPut(coach) {
        val base = TeamFactory.aiTeam(ClinicField.defenseInfo, 7L, DataPackLoader.load().season, idBase = 800_000)
        GameTeam(base.info, base.players, TeamFactory.bestDepth(base.players), base.offenseCoach, coach, emptySet(), emptySet())
    }

    private fun callName(c: DefCall) = when (c) {
        DefCall.BASE_ZONE -> "Base zone (one high)"
        DefCall.TWO_DEEP -> "Two-deep shell"
        DefCall.MAN_PRESS -> "Man press"
        DefCall.BLITZ -> "Blitz"
        DefCall.RUN_STUFF -> "Run stuff"
        DefCall.PREVENT -> "Prevent"
        DefCall.GOAL_LINE -> "Goal line"
    }

    fun next(kind: DrillKind, rng: Random): DrillRep = when (kind) {
        DrillKind.READ_OFFENSE -> offenseRep(rng)
        else -> defenseRep(kind, rng)
    }

    private fun defenseRep(kind: DrillKind, rng: Random): DrillRep {
        val real = ClinicMatchups.calls[rng.nextInt(ClinicMatchups.calls.size)]
        val coach = listOf(45, 65, 85, 99)[rng.nextInt(4)]
        val team = defenseWith(coach)
        var look = AiCoach.disguise(real, team, rng)
        if (kind == DrillKind.DISGUISE && look.shownCall == real && rng.nextBoolean()) {
            // Disguise school: keep drawing from the real disguise rules until a fake shows up.
            repeat(60) { if (look.shownCall == real) look = AiCoach.disguise(real, defenseWith(99), rng) }
        }
        val disguised = look.shownCall != real
        val formation = listOf(Formation.DOUBLES, Formation.SHOTGUN, Formation.SINGLEBACK, Formation.PISTOL, Formation.BUNCH)[rng.nextInt(5)]
        val dots = ClinicField.picture(look, ClinicField.playFor(formation), team)

        val wrong = ClinicMatchups.calls.filter { it != real }.shuffled(rng).toMutableList()
        // When it's a disguise, the look they showed is always one of the choices.
        if (disguised) { wrong.remove(look.shownCall); wrong.add(0, look.shownCall) }
        val choices = (listOf(real) + wrong.take(3)).shuffled(rng)
        val best = ClinicMatchups.bestAgainst(real)
        val reveal = buildList {
            add("It was ${callName(real)}.")
            if (disguised) {
                add("They showed ${callName(look.shownCall).lowercase()} and rotated at the snap: a disguise.")
                add(look.lateHint?.let { "The tell: \"$it\". When you see a late hint, trust it over the shell." }
                    ?: "No late tell this time. Good coordinators sometimes fool everyone, so tells are reliable, not perfect.")
            } else {
                add("No disguise: what they showed is what they played. " + tellFor(real))
            }
            add("Beat it with ${best.joinToString(" or ") { it.label.lowercase() }}. Avoid ${ClinicMatchups.worstAgainst(real).label.lowercase()}.")
        }
        return DrillRep(
            kind = kind, dots = dots, look = look, formation = formation,
            prompt = "What is the defense really playing?",
            options = choices.map { callName(it) }, correct = choices.indexOf(real), reveal = reveal,
            coachRead = look.describe().joinToString(" · "), disguised = disguised,
        )
    }

    /** The tell that gives each call away when it isn't disguised. */
    fun tellFor(c: DefCall): String = when (c) {
        DefCall.BASE_ZONE -> "One safety deep in the middle, corners off, seven in the box."
        DefCall.TWO_DEEP -> "Two safeties high splitting the field, six in the box."
        DefCall.MAN_PRESS -> "Corners pressed up on the receivers with one safety deep."
        DefCall.BLITZ -> "No deep safety, a linebacker walked up and the corners pressed."
        DefCall.RUN_STUFF -> "Eight in the box with a safety creeping down."
        DefCall.PREVENT -> "Only five in the box, two safeties very deep."
        DefCall.GOAL_LINE -> "Everyone packed in tight near the goal line."
    }

    private fun offenseRep(rng: Random): DrillRep {
        val pool = Playbook.offense.filter { it.formation != Formation.GOAL_LINE }
        val play = pool[rng.nextInt(pool.size)]
        val look = DefLook.of(DefCall.BASE_ZONE, emptySet())
        val dots = ClinicField.picture(look, play)
        val isPass = play.concept.isPass
        val reveal = listOf(
            "It was ${play.name}: ${play.concept.label.lowercase()}${if (isPass) " (a pass)" else " (a run)"}.",
            formationRead(play.formation),
            "Formations are a lean, not a promise. Scouting reports tell you which teams stick to their habits.",
        )
        return DrillRep(
            kind = DrillKind.READ_OFFENSE, dots = dots, look = null, formation = play.formation,
            prompt = "Offense shows ${play.formation.label}. Run or pass?",
            options = listOf("Run", "Pass"), correct = if (isPass) 1 else 0, reveal = reveal,
            coachRead = formationRead(play.formation), disguised = false,
        )
    }

    /** What each formation usually means, matching the playbook. */
    fun formationRead(f: Formation): String {
        val plays = Playbook.offense.filter { it.formation == f }
        val passShare = if (plays.isEmpty()) 50 else plays.count { it.concept.isPass } * 100 / plays.size
        val lean = when {
            passShare >= 70 -> "leans pass"
            passShare <= 35 -> "leans run"
            else -> "is balanced"
        }
        return "${f.label} $lean: about $passShare% of its plays are passes."
    }
}
