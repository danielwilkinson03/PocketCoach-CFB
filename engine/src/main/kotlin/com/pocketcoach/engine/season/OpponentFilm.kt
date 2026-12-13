package com.pocketcoach.engine.season

import com.pocketcoach.engine.clinic.ClinicDot
import com.pocketcoach.engine.clinic.ClinicDrills
import com.pocketcoach.engine.clinic.ClinicField
import com.pocketcoach.engine.clinic.ClinicMatchups
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.model.TeamInfo
import com.pocketcoach.engine.sim.AiCoach
import com.pocketcoach.engine.sim.DefCall
import com.pocketcoach.engine.sim.DefLook
import com.pocketcoach.engine.sim.FilmReads
import com.pocketcoach.engine.sim.Formation
import com.pocketcoach.engine.sim.GameTeam
import com.pocketcoach.engine.sim.OffConcept
import com.pocketcoach.engine.sim.OffPlay
import com.pocketcoach.engine.sim.Playbook
import kotlin.random.Random

/** The kinds of film-room questions. All are pre-snap or play-art reads a fan can learn. */
enum class FilmQuestion { FORMATION, PLAY_TYPE, COVERAGE, SAFETIES }

/**
 * One clip of the opponent's film: a real call from their habits in a down and distance, shown as dots,
 * with one easy question about it.
 */
data class FilmClip(
    /** True: their offense against your defense. False: their defense against your offense. */
    val theirOffense: Boolean,
    /** Down and distance, like "3rd and 8". */
    val situation: String,
    val question: FilmQuestion,
    val prompt: String,
    val options: List<String>,
    val correct: Int,
    /** Shown after answering: what it was, the tell, and how to beat it. */
    val reveal: List<String>,
    /** How often they make this call in this situation, shown after answering. */
    val habit: String,
    /** The pre-snap picture (22 dots), offense and defense in their real spots. */
    val dots: List<ClinicDot>,
    val offenseInfo: TeamInfo,
    val defenseInfo: TeamInfo,
    /** The offense's play (theirs on offense clips, a stand-in on defense clips). */
    val play: OffPlay,
    /** Their defensive play on defense clips (for the coverage art after answering). */
    val defPlayId: String?,
    /** Show the play's routes before answering (play-type questions). */
    val showRoutes: Boolean,
    /** What a right answer teaches your players for Saturday. */
    val concept: OffConcept?,
    val call: DefCall?,
)

/** How the week's film session went. */
data class FilmQuizGrade(val right: Int, val answered: Int, val total: Int, val reads: FilmReads) {
    val done get() = answered >= total
    val letter get() = when {
        total == 0 -> "-"
        right * 100 >= total * 100 -> "A+"
        right * 100 >= total * 80 -> "A"
        right * 100 >= total * 60 -> "B"
        right * 100 >= total * 40 -> "C"
        else -> "D"
    }
}

/**
 * The film room before a game: six clips of this week's opponent from their real play-calling habits
 * ([AiCoach] picks the same way in the game). Each clip asks one easy question (formation, kind of play,
 * coverage, safeties). Every right answer means your players recognize that call on Saturday: a small
 * edge ([FilmReads.EDGE]) on snaps where the opponent uses it.
 *
 * Clips are rebuilt from the career's seeds (only the answers are saved, in [WeekPrep.filmQuiz]).
 */
object OpponentFilm {
    const val CLIPS = 6

    private data class Sit(val down: Int, val dist: Int) {
        val label get() = "${ordinal(down)} and $dist"
    }

    private fun ordinal(d: Int) = when (d) { 1 -> "1st"; 2 -> "2nd"; 3 -> "3rd"; else -> "${d}th" }

    // Most common situations first, so a head coach's three clips per side cover 1st down, 3rd and long, short yardage.
    private val sits = listOf(Sit(1, 10), Sit(3, 8), Sit(3, 2), Sit(2, 7), Sit(3, 5), Sit(2, 3))

    /** Film can be studied in a game week until kickoff of your game. */
    fun available(c: Career): Boolean {
        if (c.userGameThisWeek() == null) return false
        val live = c.liveGame
        return live == null || live.season != c.season || live.week != c.week
    }

    private var cacheKey: String? = null
    private var cache: List<FilmClip> = emptyList()

    /** This week's clips (empty with no game). Same clips every time for the same week. */
    fun clips(c: Career): List<FilmClip> {
        val game = c.userGameThisWeek() ?: return emptyList()
        val oppId = game.opponentOf(c.userTeamId)
        val key = "${c.worldSeed}/${c.season}/${c.week}/${c.userTeamId}/$oppId/${c.role}"
        synchronized(this) {
            if (key == cacheKey) return cache
        }
        val built = build(c, oppId)
        synchronized(this) { cacheKey = key; cache = built }
        return built
    }

    private fun build(c: Career, oppId: String): List<FilmClip> {
        val rng = Random(c.worldSeed * 31 + c.season * 977L + c.week * 13L + oppId.hashCode())
        val opp = SeasonEngine.opponentGameTeam(c, oppId)
        val me = SeasonEngine.userGameTeam(c, emptySet())
        val (offN, defN) = when (c.role) {
            Role.DC -> CLIPS to 0
            Role.OC -> 0 to CLIPS
            Role.HC -> CLIPS / 2 to CLIPS / 2
        }
        val out = mutableListOf<FilmClip>()
        val usedConcepts = mutableSetOf<OffConcept>()
        val usedCalls = mutableSetOf<DefCall>()
        for (i in 0 until maxOf(offN, defN)) {
            if (i < offN) out += offenseClip(opp, me, sits[i], i, rng, usedConcepts)
            if (i < defN) out += defenseClip(opp, me, sits[i], i, rng, usedCalls)
        }
        return out
    }

    /** Draw a call from the real weights, trying not to repeat one already on film. */
    private fun <T> draw(weights: Map<T, Double>, used: Set<T>, rng: Random): T {
        fun pick(): T {
            val total = weights.values.sumOf { it.coerceAtLeast(0.0) }
            var r = rng.nextDouble() * total
            for ((k, w) in weights) { r -= w.coerceAtLeast(0.0); if (r <= 0) return k }
            return weights.keys.last()
        }
        var v = pick()
        repeat(5) { if (v in used) v = pick() }
        return v
    }

    private fun pct(weights: Map<*, Double>, key: Any?): Int {
        val total = weights.values.sumOf { it.coerceAtLeast(0.0) }
        return if (total <= 0) 0 else ((weights[key] ?: 0.0) * 100 / total).toInt()
    }

    private val conceptFamilies = listOf(
        setOf(OffConcept.INSIDE_RUN, OffConcept.OUTSIDE_RUN, OffConcept.QB_OPTION),
        setOf(OffConcept.QUICK_PASS, OffConcept.MEDIUM_PASS),
        setOf(OffConcept.DEEP_SHOT, OffConcept.PLAY_ACTION),
        setOf(OffConcept.SCREEN),
    )


    private fun offenseClip(opp: GameTeam, me: GameTeam, s: Sit, i: Int, rng: Random, used: MutableSet<OffConcept>): FilmClip {
        val weights = AiCoach.baseConceptWeights(s.down, s.dist, opp.qb.ratings.speed >= 75).filterKeys { it != OffConcept.TRICK }
        val concept = draw(weights, used, rng)
        used += concept
        val play = AiCoach.playFor(concept, opp, rng, nearGoal = false, shortYardage = s.dist <= 1).play
        val dots = ClinicField.picture(DefLook.of(DefCall.BASE_ZONE, emptySet()), play, defenseTeam = me, offenseTeam = opp)
        val share = pct(weights, concept)
        val habit = "On ${s.label} they call ${concept.label.lowercase()} about $share% of the time."
        val best = ClinicMatchups.bestDefenseAgainst(concept).joinToString(" or ") { it.label.lowercase() }
        val routesFirst = i % 2 == 1
        return if (!routesFirst) {
            // Formation: three choices, never two that look alike.
            val f = play.formation
            val fam = Formation.entries.filter { it.family == f.family }.toSet()
            val other = Formation.entries.filter { it != Formation.GOAL_LINE && it !in fam }.shuffled(rng).take(1)
            val third = Formation.entries.filter { it != Formation.GOAL_LINE && it != f && it !in other }
                .filter { it !in fam || fam.size == 1 }.shuffled(rng).take(1)
            val options = (listOf(f) + other + third).shuffled(rng)
            FilmClip(
                theirOffense = true, situation = s.label, question = FilmQuestion.FORMATION,
                prompt = "${opp.info.school} on ${s.label}. What formation is this?",
                options = options.map { it.label }, correct = options.indexOf(f),
                reveal = listOf(
                    "${f.label}: ${formationTell(f)}",
                    ClinicDrills.formationRead(f),
                    "The play was ${play.name} (${concept.label.lowercase()}). Stop it with $best.",
                ),
                habit = habit, dots = dots, offenseInfo = opp.info, defenseInfo = me.info, play = play, defPlayId = null,
                showRoutes = false, concept = concept, call = null,
            )
        } else {
            val fam = conceptFamilies.first { concept in it }
            val wrong = conceptFamilies.filter { it != fam }.map { it.toList()[rng.nextInt(it.size)] }
            val options = (listOf(concept) + wrong).shuffled(rng)
            FilmClip(
                theirOffense = true, situation = s.label, question = FilmQuestion.PLAY_TYPE,
                prompt = "${opp.info.school} on ${s.label}. Read the routes: what kind of play is it?",
                options = options.map { it.label }, correct = options.indexOf(concept),
                reveal = listOf(
                    "${play.name}: ${concept.label.lowercase()}. ${conceptTell(concept)}",
                    "Stop it with $best.",
                ),
                habit = habit, dots = dots, offenseInfo = opp.info, defenseInfo = me.info, play = play, defPlayId = null,
                showRoutes = true, concept = concept, call = null,
            )
        }
    }

    private fun defenseClip(opp: GameTeam, me: GameTeam, s: Sit, i: Int, rng: Random, used: MutableSet<DefCall>): FilmClip {
        val weights = AiCoach.baseDefenseWeights(s.down, s.dist, com.pocketcoach.engine.sim.DefTendency.BLITZ_HAPPY_ON_3RD in opp.defTendencies)
            .filterKeys { it in ClinicMatchups.calls }
        val call = draw(weights, used, rng)
        used += call
        val defPlay = AiCoach.defPlayFor(call, opp, rng)
        // On film you see what they really played, so the look is the honest one (no disguise).
        val look = DefLook.of(call, opp.defTendencies)
        val stand = ClinicField.playFor(listOf(Formation.DOUBLES, Formation.SHOTGUN, Formation.SINGLEBACK)[rng.nextInt(3)])
        val dots = ClinicField.picture(look, stand, defenseTeam = opp, offenseTeam = me)
        val habit = "On ${s.label} they play ${call.label.lowercase()} about ${pct(weights, call)}% of the time."
        val beat = ClinicMatchups.bestAgainst(call).joinToString(" or ") { it.label.lowercase() }
        val reveal = listOf(
            "${ClinicDrills.callName(call)} (${defPlay.name}). ${ClinicDrills.tellFor(call)}",
            "Beat it with $beat. Stay away from ${ClinicMatchups.worstAgainst(call).label.lowercase()}.",
        )
        return if (i % 2 == 0) {
            val wrong = ClinicMatchups.calls.filter { it != call }.shuffled(rng).take(3)
            val options = (listOf(call) + wrong).shuffled(rng)
            FilmClip(
                theirOffense = false, situation = s.label, question = FilmQuestion.COVERAGE,
                prompt = "${opp.info.school}'s defense on ${s.label}. What are they playing?",
                options = options.map { ClinicDrills.callName(it) }, correct = options.indexOf(call),
                reveal = reveal, habit = habit, dots = dots, offenseInfo = me.info, defenseInfo = opp.info, play = stand,
                defPlayId = defPlay.id, showRoutes = false, concept = null, call = call,
            )
        } else {
            val options = listOf("None", "One", "Two")
            FilmClip(
                theirOffense = false, situation = s.label, question = FilmQuestion.SAFETIES,
                prompt = "${opp.info.school}'s defense on ${s.label}. How many safeties are deep?",
                options = options, correct = look.deepSafeties.coerceIn(0, 2),
                reveal = listOf(safetyLesson(look.deepSafeties)) + reveal, habit = habit, dots = dots,
                offenseInfo = me.info, defenseInfo = opp.info, play = stand,
                defPlayId = defPlay.id, showRoutes = false, concept = null, call = call,
            )
        }
    }

    private fun safetyLesson(n: Int) = when (n) {
        0 -> "No safety deep: nobody guards the middle of the field. Expect pressure, and throw hot."
        1 -> "One safety deep in the middle: Cover 1 or Cover 3. The seams and the sidelines are where to throw."
        else -> "Two safeties deep split the field: Cover 2 or Cover 4. Fewer men in the box, so run the ball."
    }

    fun formationTell(f: Formation): String = when (f) {
        Formation.SHOTGUN -> "QB 5 yards back, three receivers to one side."
        Formation.DOUBLES -> "QB 5 yards back, two receivers on each side."
        Formation.BUNCH -> "QB in the gun with three receivers packed tight together."
        Formation.EMPTY -> "Nobody in the backfield but the QB: five receivers spread out."
        Formation.PISTOL -> "QB 4 yards back with the running back right behind him."
        Formation.SINGLEBACK -> "QB under center, one back behind him, two tight ends."
        Formation.I_FORM -> "QB under center with a fullback and tailback lined up behind him."
        Formation.GOAL_LINE -> "Everyone packed in tight with extra tight ends and a fullback."
        Formation.GUN_TREY -> "QB 5 yards back, two tight ends and a receiver all to one side."
        Formation.GUN_SPLIT -> "QB 5 yards back with a back on each side of him."
        Formation.PISTOL_WING -> "QB 4 yards back, back behind him, a tight end set just off the tackle."
        Formation.SINGLEBACK_DOUBLES -> "QB under center, one back, two receivers on each side."
        Formation.SINGLEBACK_TRIPS -> "QB under center, one back, three receivers to one side."
        Formation.I_TWINS -> "I-formation with both wide receivers on the same side."
        Formation.STRONG_I -> "Under center, fullback offset toward the tight end."
        Formation.WEAK_I -> "Under center, fullback offset away from the tight end."
    }

    fun conceptTell(c: OffConcept): String = when (c) {
        OffConcept.INSIDE_RUN -> "The back runs between the tackles."
        OffConcept.OUTSIDE_RUN -> "The back heads for the edge."
        OffConcept.QB_OPTION -> "The quarterback keeps it or pitches: he is a runner."
        OffConcept.QUICK_PASS -> "Short routes for a fast throw, under 6 yards."
        OffConcept.MEDIUM_PASS -> "Routes break 10 to 15 yards down the field."
        OffConcept.DEEP_SHOT -> "Receivers run deep: the ball goes 20+ yards."
        OffConcept.PLAY_ACTION -> "A fake handoff first, then a throw over the linebackers."
        OffConcept.SCREEN -> "The ball goes behind the line with blockers in front."
        OffConcept.TRICK -> "A trick play."
    }

    // ---------- answers ----------

    /** Answer clip [index] with option [choice]. Answers are final. Returns true if it was right. */
    fun answer(c: Career, index: Int, choice: Int): Boolean {
        val clips = clips(c)
        val clip = clips.getOrNull(index) ?: return false
        if (!available(c) || choice !in clip.options.indices) return false
        val a = c.prep.filmQuiz
        while (a.size < clips.size) a += -1
        if (a[index] < 0) a[index] = choice
        return a[index] == clip.correct
    }

    /** The chosen option for clip [index], or -1. */
    fun answerOf(c: Career, index: Int): Int = c.prep.filmQuiz.getOrNull(index) ?: -1

    fun grade(c: Career): FilmQuizGrade {
        val clips = clips(c)
        var right = 0
        var answered = 0
        val concepts = mutableSetOf<OffConcept>()
        val calls = mutableSetOf<DefCall>()
        clips.forEachIndexed { i, clip ->
            val a = answerOf(c, i)
            if (a < 0) return@forEachIndexed
            answered++
            if (a == clip.correct) {
                right++
                clip.concept?.let { concepts += it }
                clip.call?.let { calls += it }
            }
        }
        return FilmQuizGrade(right, answered, clips.size, FilmReads(concepts, calls))
    }

    /** What your players learned from film this week (empty if no film was studied). */
    fun reads(c: Career): FilmReads = if (c.prep.filmQuiz.none { it >= 0 }) FilmReads.NONE else grade(c).reads

    /** One-line summary for the week hub. */
    fun summary(c: Career): String {
        val g = grade(c)
        return when {
            g.total == 0 -> "No film this week"
            g.answered == 0 -> "${g.total} clips of their favorite calls"
            !g.done -> "${g.answered} of ${g.total} clips watched"
            else -> "Grade ${g.letter}: ${g.right} of ${g.total} right"
        }
    }

    /** Plain-English list of what the edge covers, for the results card. */
    fun readsText(r: FilmReads): List<String> = buildList {
        if (r.theirConcepts.isNotEmpty()) add("Your defense will recognize their " + r.theirConcepts.joinToString(", ") { it.label.lowercase() } + ".")
        if (r.theirCalls.isNotEmpty()) add("Your offense will recognize their " + r.theirCalls.joinToString(", ") { it.label.lowercase() } + ".")
    }
}
