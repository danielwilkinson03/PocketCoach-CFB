package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Morale
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt
import kotlin.random.Random

/** Where a draft prospect stands on playing in the bowl. */
@Serializable
enum class OptOutStatus { CONSIDERING, OPTED_OUT, PLAYING }

/** How you try to talk a player into playing in the bowl. */
@Serializable
enum class OptOutPitch(val label: String, val blurb: String) {
    TEAM("Play for your teammates", "A one-on-one talk about the seniors, the team and finishing what you started."),
    INSURANCE("Buy him draft insurance", "NIL money pays for a policy that protects his draft value if he gets hurt."),
}

/** One of your players with an NFL grade deciding whether to sit out the postseason. */
@Serializable
class OptOutCase(
    val playerId: Int,
    val name: String,
    val position: Position,
    val year: ClassYear,
    /** Projected draft round (8 = likely undrafted). */
    val round: Int,
    /** Chance (0-100) he sits out if nobody talks to him. */
    val chance: Int,
    var status: OptOutStatus = OptOutStatus.CONSIDERING,
    var pitched: OptOutPitch? = null,
    var note: String = "",
)

/** How you spend the bowl practices. */
@Serializable
enum class BowlPlan(val label: String, val blurb: String) {
    YOUNG("Develop the young players", "Most reps go to freshmen and sophomores: a big head start on next season. Only 2 game-plan keys."),
    BALANCED("Balanced", "The usual split: everyone grows a little and you prepare as normal."),
    GAME_PREP("Game-plan the opponent", "Short, sharp practices: fresh legs on game day and 4 game-plan keys. Little development."),
}

/**
 * December between the title games and the bowls: NFL-bound players opting out (and your pitch to keep them),
 * the extra bowl practices, and the bowl trip. Also each computer bowl team's opt-outs. Saved in [Career.bowl].
 */
@Serializable
class BowlState(
    val season: Int,
    /** Your bowl or first playoff game's name ("" = no postseason for you). */
    val gameLabel: String = "",
    val playoff: Boolean = false,
    val cases: MutableList<OptOutCase> = mutableListOf(),
    /** Opt-outs have been settled (at your first postseason kickoff). */
    var decided: Boolean = false,
    var plan: BowlPlan? = null,
    var practiceNotes: MutableList<String> = mutableListOf(),
    /** The week the bowl practices ran (their game-plan effect lasts that week). */
    var practiceWeek: Int = 0,
    /** Bowl trip events still waiting their turn in the locker room. */
    val tripQueue: MutableList<ChemistryEvent> = mutableListOf(),
    var tripStarted: Boolean = false,
    /** Players sent home from the trip: they miss the game. */
    val suspended: MutableSet<Int> = mutableSetOf(),
    /** Computer teams' players sitting out, by team id, and a line about each for scouting. */
    val cpuOptOuts: MutableMap<String, MutableList<Int>> = mutableMapOf(),
    val cpuNotes: MutableMap<String, MutableList<String>> = mutableMapOf(),
)

object BowlSeason {

    fun state(c: Career): BowlState? = c.bowl?.takeIf { it.season == c.season }

    /** Your players who won't play in this postseason (opted out or sent home). */
    fun unavailable(c: Career): Set<Int> {
        val st = state(c) ?: return emptySet()
        if (c.phase != SeasonPhase.POSTSEASON || !teamInBowlGame(c, c.userTeamId)) return emptySet()
        return st.cases.filter { it.status == OptOutStatus.OPTED_OUT }.map { it.playerId }.toSet() + st.suspended
    }

    /** Players (yours) who opted out this season. Juniors among them have declared for the draft. */
    fun optedOutIds(c: Career): Set<Int> = state(c)?.cases?.filter { it.status == OptOutStatus.OPTED_OUT }?.map { it.playerId }?.toSet() ?: emptySet()

    /** A computer team's players sitting out its postseason game. */
    fun cpuUnavailable(c: Career, teamId: String): Set<Int> {
        if (c.phase != SeasonPhase.POSTSEASON || !teamInBowlGame(c, teamId)) return emptySet()
        return state(c)?.cpuOptOuts?.get(teamId)?.toSet() ?: emptySet()
    }

    /**
     * The team's game this week, if it has one, is a bowl or playoff game. A regular-season game played in the
     * postseason weeks (Army-Navy, the week after the title games) is not: opt-outs and bowl prep wait for the bowl.
     */
    private fun teamInBowlGame(c: Career, teamId: String): Boolean {
        val g = c.schedule.firstOrNull { it.week == c.week && it.involves(teamId) && !it.played } ?: return true
        return Postseason.isBowlOrPlayoffGame(c, g)
    }

    /** Is [g] a playoff game (as opposed to a bowl)? */
    fun isPlayoff(g: ScheduledGame) = g.label.startsWith("Playoff") || g.label == "National Championship"

    // ---------- opening the bowl season ----------

    /** Selection day: called right after the playoff field and the bowls are set. */
    fun open(c: Career) {
        val seed = c.playoffSeeds.indexOf(c.userTeamId)
        val userGame = c.schedule.filter { it.involves(c.userTeamId) && it.week >= c.firstPostseasonWeek && it.label.isNotEmpty() && !it.played }.minByOrNull { it.week }
        val playoff = seed >= 0
        val label = when {
            userGame != null -> userGame.label
            playoff -> "the playoff"
            else -> ""
        }
        val st = BowlState(c.season, label, playoff)
        c.bowl = st
        val games = c.schedule.filter { it.week >= c.firstPostseasonWeek && it.label.isNotEmpty() && !it.played }
        val rounds = projectedRounds(c, games)
        if (label.isNotEmpty()) {
            val bigGame = userGame?.let { bowlTier(it) } ?: 2
            for (p in c.roster) {
                if (p.year != ClassYear.SR && p.year != ClassYear.JR) continue
                if (p.injuryWeeks >= 3) continue // already out for the bowl
                val round = rounds[c.userTeamId to p.id] ?: 8
                val chance = optOutChance(round, p.year, playoff, bigGame, c.userSeason.rank in 1..25) * moraleFactor(c, p)
                if (chance < 0.04) continue
                st.cases += OptOutCase(p.id, p.name, p.position, p.year, round, (chance * 100).roundToInt().coerceIn(1, 97))
            }
            st.cases.sortBy { -it.chance }
            if (st.cases.isNotEmpty()) {
                val likely = st.cases.count { it.chance >= 60 }
                c.news.add(0, "Bowl season: ${plural(st.cases.size, "player")} with NFL grades ${if (st.cases.size == 1) "is" else "are"} weighing whether to play" +
                    (if (likely > 0) ", $likely likely to sit out." else "."))
            }
        }
        cpuOptOuts(c, st, games, rounds)
    }

    /**
     * NFL scouts' December projections for every senior and junior on a postseason team: ranked nationally, so
     * about 32 players a year project in the first round, like real life. Postseason teams hold most of the
     * country's draft talent, so their N-th best prospect is projected around pick N / 0.85.
     */
    private fun projectedRounds(c: Career, games: List<ScheduledGame>): Map<Pair<String, Int>, Int> {
        val cands = mutableListOf<Triple<String, Int, Double>>()
        val teams = games.flatMap { listOf(it.homeId, it.awayId) }.filter { it != "fcs" }.toSet() + c.userTeamId
        for (id in teams) {
            val players = if (id == c.userTeamId) c.roster else if (c.ts(id) != null) SeasonEngine.computerTeam(c, id).players else continue
            for (p in players) if (p.year == ClassYear.SR || p.year == ClassYear.JR) cands += Triple(id, p.id, Pros.scoutGrade(c, p))
        }
        return cands.sortedByDescending { it.third }.withIndex().associate { (i, t) ->
            val pick = ((i + 1) / 0.85).roundToInt()
            (t.first to t.second) to if (pick > 257) 8 else Pros.roundOf(pick).coerceAtMost(8)
        }
    }

    /**
     * Chance a player sits out, from recent bowl seasons: most projected first-rounders skip non-playoff bowls, about
     * half of day-two picks do, few day-three picks and almost no one else (they play to help their stock). Hardly
     * anyone opts out of the playoff. Juniors only sit out if they're turning pro.
     */
    fun optOutChance(round: Int, year: ClassYear, playoff: Boolean, bowlTier: Int, ranked: Boolean): Double {
        var p = when (round) { 1 -> 0.80; 2 -> 0.55; 3 -> 0.40; 4, 5 -> 0.15; 6, 7 -> 0.06; else -> 0.02 }
        if (year == ClassYear.JR) p *= when (round) { 1 -> 0.95; 2 -> 0.8; 3 -> 0.55; 4, 5 -> 0.3; else -> 0.1 }
        if (playoff) p *= 0.05
        if (bowlTier >= 2) p *= 0.8 else if (bowlTier == 1) p *= 0.9
        if (ranked) p *= 0.9
        return p
    }

    private fun moraleFactor(c: Career, p: Player): Double {
        var f = when (p.morale) { Morale.HAPPY -> 0.85; Morale.UPSET -> 1.25; else -> 1.0 }
        if (c.chemistry >= 70) f *= 0.9 else if (c.chemistry <= 35) f *= 1.15
        return f
    }

    /** 2 = one of the top bowls, 1 = a good bowl, 0 = the rest. */
    private fun bowlTier(g: ScheduledGame): Int {
        if (isPlayoff(g)) return 2
        val i = Postseason.bowlLineup().indexOfFirst { it.name == g.label }
        return when { i in 0..3 -> 2; i in 4..11 -> 1; else -> 0 }
    }

    /** Every computer postseason team's opt-outs, rolled once on selection day. */
    private fun cpuOptOuts(c: Career, st: BowlState, games: List<ScheduledGame>, rounds: Map<Pair<String, Int>, Int>) {
        for (g in games) for (id in listOf(g.homeId, g.awayId)) {
            if (id == c.userTeamId || id == "fcs" || id in st.cpuOptOuts) continue
            val ts = c.ts(id) ?: continue
            val playoff = id in c.playoffSeeds
            val rng = Random(c.worldSeed + c.season * 7_717L + id.hashCode() * 31L)
            val out = mutableListOf<Int>()
            val notes = mutableListOf<String>()
            for (p in SeasonEngine.computerTeam(c, id).players) {
                val round = rounds[id to p.id] ?: continue
                if (round > 7) continue
                if (rng.nextDouble() < optOutChance(round, p.year, playoff, bowlTier(g), ts.rank in 1..25)) {
                    out += p.id
                    notes += "${p.position.label} ${p.name} (${roundWords(round)})"
                }
            }
            if (out.isNotEmpty()) { st.cpuOptOuts[id] = out; st.cpuNotes[id] = notes }
        }
    }

    fun roundWords(round: Int) = when (round) {
        1 -> "projected 1st round"; 2 -> "projected 2nd round"; 3 -> "projected 3rd round"
        4, 5 -> "projected day 3"; 6, 7 -> "late-round pick"; else -> "undrafted free agent"
    }

    fun leanText(case: OptOutCase) = when {
        case.chance >= 60 -> "Expected to sit out"
        case.chance >= 30 -> "Undecided"
        else -> "Leaning toward playing"
    }

    // ---------- talking a player into playing ----------

    /** What draft insurance costs from your NIL money ($K), by projected round. */
    fun insuranceCostK(case: OptOutCase) = when (case.round) { 1 -> 150; 2 -> 90; 3 -> 60; else -> 30 }

    /** Is the pitch possible right now? Null = yes, otherwise why not. */
    fun pitchProblem(c: Career, case: OptOutCase, pitch: OptOutPitch): String? = when {
        case.status != OptOutStatus.CONSIDERING -> "${case.name} has already decided."
        case.pitched != null -> "You've already made your pitch."
        c.liveGame != null -> "The game has started."
        pitch == OptOutPitch.INSURANCE && c.role != Role.HC -> "Only the head coach can spend NIL money."
        pitch == OptOutPitch.INSURANCE && Recruiting.nilLeftK(c) < insuranceCostK(case) -> "Not enough NIL money left (${Recruiting.money(insuranceCostK(case))} needed)."
        else -> null
    }

    /**
     * Chance (0-1) your pitch keeps him in the lineup. Realistic: a projected first-rounder rarely changes his mind
     * for a speech, insurance helps the high picks most, and a coach players trust does better.
     */
    fun pitchChance(c: Career, case: OptOutCase, pitch: OptOutPitch): Double {
        val p = c.roster.firstOrNull { it.id == case.playerId }
        var chance = when (pitch) {
            OptOutPitch.TEAM -> when (case.round) { 1 -> 0.12; 2 -> 0.25; 3 -> 0.38; 4, 5 -> 0.55; else -> 0.7 }
            OptOutPitch.INSURANCE -> when (case.round) { 1 -> 0.35; 2 -> 0.5; 3 -> 0.55; 4, 5 -> 0.62; else -> 0.72 }
        }
        chance += (c.chemistry - 55) / 200.0 + (c.reputation - 50) / 250.0
        if (c.role != Role.HC) chance -= 0.08
        if (case.year == ClassYear.SR && pitch == OptOutPitch.TEAM) chance += 0.05
        when (p?.morale) { Morale.HAPPY -> chance += 0.1; Morale.UPSET -> chance -= 0.2; else -> {} }
        // Someone already leaning toward playing is easier to keep.
        chance += (50 - case.chance) / 250.0
        return chance.coerceIn(0.03, 0.92)
    }

    fun chanceWords(p: Double) = when {
        p >= 0.7 -> "Good chance"
        p >= 0.45 -> "Toss-up"
        p >= 0.25 -> "Long shot"
        else -> "Very unlikely"
    }

    /** Make your one pitch. Returns what happened. */
    fun pitch(c: Career, case: OptOutCase, pitch: OptOutPitch): String {
        pitchProblem(c, case, pitch)?.let { return it }
        val chance = pitchChance(c, case, pitch)
        case.pitched = pitch
        val rng = Random(c.worldSeed + case.playerId * 53L + c.season * 3L + pitch.ordinal)
        val stays = rng.nextDouble() < chance
        if (pitch == OptOutPitch.INSURANCE && stays) {
            val cost = insuranceCostK(case)
            c.recruiting?.let { it.nilPoolK -= cost }
            case.note = "Insured (${Recruiting.money(cost)} of NIL money)"
        }
        case.status = if (stays) OptOutStatus.PLAYING else OptOutStatus.OPTED_OUT
        val msg = if (stays) "${case.name} is in: he'll play in ${state(c)?.gameLabel ?: "the bowl"}."
        else "${case.name} appreciated the talk, but he's sitting out to get ready for the NFL Draft."
        c.news.add(0, msg)
        if (!stays) chemistryHit(c)
        return msg
    }

    private fun chemistryHit(c: Career) {
        val outs = state(c)?.cases?.count { it.status == OptOutStatus.OPTED_OUT } ?: 0
        // Each opt-out stings a little; teams get used to it after a few.
        if (outs <= 4) c.chemistry = (c.chemistry - 1).coerceIn(0, 100)
    }

    // ---------- bowl practices ----------

    fun choosePlan(c: Career, plan: BowlPlan) {
        val st = state(c) ?: return
        if (st.practiceNotes.isNotEmpty() || c.liveGame != null) return
        st.plan = plan
    }

    /** Game-plan keys allowed this week (bowl practice plans change it). */
    fun maxPlanPoints(c: Career): Int {
        val st = state(c) ?: return WeekPlanner.MAX_PLAN_POINTS
        if (!inBowlWeek(c)) return WeekPlanner.MAX_PLAN_POINTS
        return when (st.plan) { BowlPlan.YOUNG -> 2; BowlPlan.GAME_PREP -> 4; else -> WeekPlanner.MAX_PLAN_POINTS }
    }

    /** This week's game is your first postseason game (where the bowl practices, trip and opt-outs happen). */
    fun inBowlWeek(c: Career): Boolean {
        val st = state(c) ?: return false
        if (st.gameLabel.isEmpty() || c.phase != SeasonPhase.POSTSEASON) return false
        val g = c.userGameThisWeek() ?: return false
        if (!Postseason.isBowlOrPlayoffGame(c, g)) return false
        return st.practiceNotes.isEmpty() || st.practiceWeek == c.week
    }

    /** Run the bowl practices once: growth, by the plan you picked. */
    private fun runPractices(c: Career) {
        val st = state(c) ?: return
        if (st.practiceNotes.isNotEmpty()) return
        val plan = st.plan ?: BowlPlan.BALANCED
        st.plan = plan
        st.practiceWeek = c.week
        val rng = Random(c.worldSeed + c.season * 4_219L)
        val facility = Facilities.practiceGrowthFactor(c)
        var young = 0
        var vets = 0
        c.roster = c.roster.map { p ->
            if (p.injured) return@map p
            val youngster = p.year == ClassYear.FR || p.year == ClassYear.SO
            val (weeks, factor) = when (plan) {
                BowlPlan.YOUNG -> if (youngster) 3 to 1.4 else 1 to 1.0
                BowlPlan.BALANCED -> Development.BOWL_PRACTICE_WEEKS to 1.0
                BowlPlan.GAME_PREP -> 1 to 1.0
            }
            var cur = p
            repeat(weeks) { cur = Development.growWeek(cur, factor, facility, rng) }
            val gained = cur.overall - p.overall
            if (gained > 0) { if (youngster) young += gained else vets += gained }
            if (plan == BowlPlan.GAME_PREP) cur.copy(energy = 100) else cur
        }.toMutableList()
        st.practiceNotes = mutableListOf(
            "Bowl practices: ${plan.label.lowercase()}.",
            "Freshmen and sophomores gained ${plural(young, "overall point")} in all; juniors and seniors ${plural(vets, "point")}.",
        )
        if (plan == BowlPlan.GAME_PREP) st.practiceNotes += "Your players arrive fresh for the game."
        c.news.add(0, st.practiceNotes.joinToString(" "))
    }

    // ---------- the bowl trip ----------

    /** Start of each week: if your neutral-site postseason game is this week, the team travels. */
    fun weekStart(c: Career) {
        val st = state(c) ?: return
        if (st.tripStarted || c.phase != SeasonPhase.POSTSEASON) return
        val g = c.userGameThisWeek() ?: return
        if (!g.neutral || !Postseason.isBowlOrPlayoffGame(c, g)) return
        st.tripStarted = true
        val rng = Random(c.worldSeed + c.season * 3_331L)
        val city = g.city.ifBlank { "the bowl city" }
        val pool = mutableListOf(curfewEvent(city), outingEvent(city), trashTalkEvent(c, g))
        if (g.label.contains("Rose")) pool += feastEvent()
        pool.shuffle(rng)
        st.tripQueue.clear()
        st.tripQueue += pool.take(2)
        val first = st.tripQueue.removeAt(0)
        c.event = first
        c.prep.lockerSet = false
        c.news.add(0, "The team arrives in $city for ${g.label}.")
    }

    private fun curfewEvent(city: String) = ChemistryEvent(
        "Curfew on the bowl trip",
        "The players want to see $city. The seniors ask you to loosen curfew this week.",
        listOf(
            ChemistryChoice("Strict curfew every night", "Nobody gets in trouble, but the players grumble.", -1, 0),
            ChemistryChoice("Curfew the last two nights only", "A fair middle ground.", 1, 0, tag = TAG_MIDDLE),
            ChemistryChoice("Relax it, they earned this", "The team loves it. Someone may push it too far.", 2, 0, tag = TAG_RELAXED),
        ),
        bowlTrip = true,
    )

    private fun outingEvent(city: String) = ChemistryEvent(
        "Team outing in $city",
        "The bowl has set up an afternoon off for the team. What do you do with it?",
        listOf(
            ChemistryChoice("Visit the children's hospital", "A day the players remember. Good for the program's name.", 2, 0, tag = TAG_HOSPITAL),
            ChemistryChoice("Theme park day", "Pure fun. The team bonds.", 3, 0),
            ChemistryChoice("Skip it and watch more film", "Focused, but the players feel short-changed.", -1, 0),
        ),
        bowlTrip = true,
    )

    private fun trashTalkEvent(c: Career, g: ScheduledGame): ChemistryEvent {
        val opp = c.info(g.opponentOf(c.userTeamId))
        return ChemistryEvent(
            "${opp.school} talks trash at media day",
            "One of their starters said your team \"didn't want to be here.\" Your players saw the clip.",
            listOf(
                ChemistryChoice("Pin it on the locker room wall", "Fuel for game day.", 2, 0),
                ChemistryChoice("Say nothing, let the play talk", "Calm and steady.", 1, 0),
                ChemistryChoice("Fire back at the podium", "The players love it; the bowl folks don't.", 2, 0, tag = TAG_FIRE_BACK),
            ),
            bowlTrip = true,
        )
    }

    private fun feastEvent() = ChemistryEvent(
        "The bowl's steak-eating night",
        "A bowl tradition: both teams sit down to a giant steak dinner, and the linemen want to win the eating contest.",
        listOf(
            ChemistryChoice("Turn the linemen loose", "Bragging rights for the big guys.", 2, 0),
            ChemistryChoice("Keep it light, early night", "Sensible.", 1, 0),
        ),
        bowlTrip = true,
    )

    private fun missedCurfewEvent(p: Player) = ChemistryEvent(
        "${p.name} missed curfew",
        "The ${p.position.label} (${p.overall} overall) came in two hours late last night. The whole team knows.",
        listOf(
            ChemistryChoice("Send him home: he misses the game", "Discipline the locker room respects. You lose him for the game.", 2, -2, suspend = true),
            ChemistryChoice("Extra conditioning, he still plays", "He plays. Some teammates think it's favoritism.", -1, 0),
            ChemistryChoice("Handle it quietly", "Nothing changes.", 0, 0),
        ),
        playerId = p.id,
        bowlTrip = true,
    )

    /** After a trip event is answered: its side effects, and the next trip event if there is one. */
    fun afterEvent(c: Career, e: ChemistryEvent, choice: ChemistryChoice) {
        val st = state(c) ?: return
        if (!e.bowlTrip) return
        if (choice.suspend) e.playerId?.let { id ->
            st.suspended += id
            c.news.add(0, "${c.roster.firstOrNull { it.id == id }?.name ?: "A player"} was sent home from the bowl trip and will miss the game.")
        }
        when (choice.tag) {
            TAG_HOSPITAL -> c.reputation = (c.reputation + 1).coerceAtMost(100)
            TAG_FIRE_BACK -> c.hotSeat = (c.hotSeat + 1).coerceAtMost(100)
            TAG_RELAXED, TAG_MIDDLE -> {
                val rng = Random(c.worldSeed + c.season * 3_343L)
                val odds = if (choice.tag == TAG_RELAXED) 0.55 else 0.2
                val out = unavailable(c)
                val who = c.roster.filter { !it.injured && it.id !in out && (it.year == ClassYear.FR || it.year == ClassYear.SO || it.year == ClassYear.JR) }
                    .sortedByDescending { it.overall }.take(30)
                if (who.isNotEmpty() && rng.nextDouble() < odds) st.tripQueue.add(0, missedCurfewEvent(who[rng.nextInt(who.size)]))
            }
        }
        if (st.tripQueue.isNotEmpty()) {
            c.event = st.tripQueue.removeAt(0)
            c.prep.lockerSet = false
        }
    }

    // ---------- kickoff ----------

    /** Before your first postseason kickoff: undecided players make up their minds, practices run, the trip wraps up. */
    fun beforeKickoff(c: Career) {
        val st = state(c) ?: return
        val g = c.userGameThisWeek()
        if (c.phase != SeasonPhase.POSTSEASON || g == null || !Postseason.isBowlOrPlayoffGame(c, g)) return
        // Staff answer whatever's left of the trip.
        var guard = 0
        while (c.event?.bowlTrip == true && guard++ < 5) WeekPlanner.answerEvent(c, c.event!!.choices.size / 2)
        st.tripQueue.clear()
        if (!st.decided) {
            st.decided = true
            val left = mutableListOf<String>()
            for (case in st.cases.filter { it.status == OptOutStatus.CONSIDERING }) {
                val rng = Random(c.worldSeed + case.playerId * 59L + c.season * 5L)
                case.status = if (rng.nextDouble() * 100 < case.chance) OptOutStatus.OPTED_OUT else OptOutStatus.PLAYING
                if (case.status == OptOutStatus.OPTED_OUT) { left += "${case.position.label} ${case.name}"; chemistryHit(c) }
            }
            if (left.isNotEmpty()) c.news.add(0, "Opting out of ${st.gameLabel} to prepare for the NFL Draft: ${left.joinToString(", ")}.")
        }
        runPractices(c)
        val keys = maxPlanPoints(c)
        if (c.prep.gamePlan.size > keys) c.prep.gamePlan = c.prep.gamePlan.take(keys).toMutableSet()
        // Your depth chart skips anyone who isn't playing.
        val out = unavailable(c)
        if (out.isNotEmpty()) for ((pos, ids) in c.depth) {
            val keep = ids.filter { it !in out }
            c.depth[pos] = (keep + ids.filter { it in out }).toMutableList()
        }
    }

    private const val TAG_MIDDLE = "middle"
    private const val TAG_RELAXED = "relaxed"
    private const val TAG_HOSPITAL = "hospital"
    private const val TAG_FIRE_BACK = "fireback"
}
