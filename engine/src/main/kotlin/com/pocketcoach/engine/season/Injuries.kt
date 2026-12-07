package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.InjuryCall
import com.pocketcoach.engine.model.InjuryStatus
import com.pocketcoach.engine.model.InjuryType
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Ratings
import com.pocketcoach.engine.model.injuryStatus
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.InjuryDice
import kotlin.math.max
import kotlin.random.Random

/**
 * The injury report: what each injury is, the head trainer's estimate, the concussion protocol, questionable and
 * doubtful players you can play or sit (and what that risks), and the opponent's report before each game.
 */
object Injuries {

    // ---------- playing hurt ----------

    /** How close to full speed a player is when he plays through it. */
    fun playingShape(s: InjuryStatus): Double = when (s) {
        InjuryStatus.PROBABLE -> 0.97
        InjuryStatus.QUESTIONABLE -> 0.91
        InjuryStatus.DOUBTFUL -> 0.82
        else -> 1.0
    }

    /** Chance that playing hurt makes it worse (more weeks out), before his injury resistance. */
    fun aggravateChance(s: InjuryStatus): Double = when (s) {
        InjuryStatus.QUESTIONABLE -> 0.15
        InjuryStatus.DOUBTFUL -> 0.32
        else -> 0.0
    }

    /** Chance the trainers clear him at game time when you leave it to them. */
    fun trainersClearChance(s: InjuryStatus): Double = when (s) {
        InjuryStatus.QUESTIONABLE -> 0.6
        InjuryStatus.DOUBTFUL -> 0.2
        else -> 0.0
    }

    fun canPlayHurt(p: Player) = p.injuryStatus == InjuryStatus.QUESTIONABLE || p.injuryStatus == InjuryStatus.DOUBTFUL

    /** The player as he takes the field banged up: slower, weaker and a step behind, by [shape]. */
    fun hurtCopy(p: Player, shape: Double): Player {
        if (shape >= 1.0) return p.copy(injuryWeeks = 0)
        val r = p.ratings
        fun s(v: Int, k: Double = 1.0) = (v * (1 - (1 - shape) * k)).toInt().coerceIn(1, 99)
        val hurt: Ratings = r.copy(
            speed = s(r.speed), acceleration = s(r.acceleration), agility = s(r.agility), strength = s(r.strength),
            throwPower = s(r.throwPower, 0.8), shortAccuracy = s(r.shortAccuracy, 0.5), deepAccuracy = s(r.deepAccuracy, 0.7),
            elusiveness = s(r.elusiveness), routeRunning = s(r.routeRunning, 0.7), release = s(r.release, 0.7),
            runBlock = s(r.runBlock, 0.8), passBlock = s(r.passBlock, 0.8), blockShedding = s(r.blockShedding, 0.8),
            passRush = s(r.passRush, 0.8), tackling = s(r.tackling, 0.6), manCoverage = s(r.manCoverage, 0.8),
            kickPower = s(r.kickPower, 0.8),
        )
        return p.copy(injuryWeeks = 0, ratings = hurt)
    }

    /** Your call on a questionable or doubtful player this week (the trainers decide if you made none). */
    fun call(c: Career, p: Player): InjuryCall = c.prep.injuryCalls[p.id] ?: InjuryCall.TRAINERS

    fun setCall(c: Career, playerId: Int, call: InjuryCall) {
        val p = c.roster.firstOrNull { it.id == playerId } ?: return
        if (!canPlayHurt(p) || !WeekPlanner.controlsPosition(c.role, p.position)) return
        c.prep.injuryCalls[playerId] = call
    }

    /** Questionable or doubtful starters you control and haven't made a call on yet. */
    fun undecided(c: Career): List<Player> = WeekTodo.injuredStarters(c)
        .filter { canPlayHurt(it) && WeekPlanner.controlsPosition(c.role, it.position) && it.id !in c.prep.injuryCalls }

    /** Leave every open call to the trainers (the staff finishing your week). */
    fun leaveToTrainers(c: Career) {
        undecided(c).forEach { c.prep.injuryCalls[it.id] = InjuryCall.TRAINERS }
    }

    /** The trainers' game-time decision (fixed for the week, so asking twice gives the same answer). */
    fun trainersClear(c: Career, p: Player): Boolean =
        Random(c.worldSeed + c.season * 31L + c.week * 7L + p.id * 13L).nextDouble() < trainersClearChance(p.injuryStatus)

    /** Will this questionable or doubtful player suit up this week? */
    fun playsThisWeek(c: Career, p: Player): Boolean = canPlayHurt(p) && when (call(c, p)) {
        InjuryCall.PLAY -> true
        InjuryCall.SIT -> false
        InjuryCall.TRAINERS -> trainersClear(c, p)
    }

    /** Your roster as it suits up for this week's game: questionable players who play are a step slow. */
    fun gameDayRoster(c: Career): List<Player> = c.roster.map { p ->
        when {
            canPlayHurt(p) && playsThisWeek(c, p) -> hurtCopy(p, playingShape(p.injuryStatus))
            p.knock -> hurtCopy(p, playingShape(InjuryStatus.PROBABLE))
            else -> p
        }
    }

    // ---------- the head trainer ----------

    /**
     * The trainer's estimate of weeks out, as a range. A better training room reads injuries more accurately.
     * Fixed within a week; it firms up as the player gets closer to returning.
     */
    fun estimate(c: Career, p: Player): IntRange {
        val w = p.injuryWeeks
        if (w <= 0) return 0..0
        val level = Facilities.level(c, FacilityArea.MEDICAL).level
        val spread = when { w <= 1 -> 0; level >= 4 -> 1; level >= 2 -> if (w >= 3) 2 else 1; else -> 2 }
        // A thin training room can misread it by a week either way.
        val shift = if (spread >= 2) Random(c.worldSeed + c.season * 101L + c.week * 17L + p.id * 7L).nextInt(-1, 2) else 0
        val lo = max(1, w + shift - spread / 2)
        return lo..(lo + spread)
    }

    /** The concussion protocol's five steps: symptom-free rest, light exercise, football drills, non-contact practice, full contact. */
    val PROTOCOL_STEPS = listOf("Rest until symptom-free", "Light exercise", "Football drills", "Non-contact practice", "Full-contact practice")

    /** Step of the concussion protocol he is on (1..5), from weeks left. */
    fun protocolStep(p: Player): Int = when {
        p.injuryWeeks <= 1 -> 4
        p.injuryWeeks == 2 -> 2
        else -> 1
    }

    fun seasonEnding(p: Player): Boolean = p.injuryType?.seasonEnding == true || p.injuryWeeks >= InjuryType.SEASON

    /** "Ankle sprain", or "Undisclosed" for an injury from an older save. */
    fun typeLabel(p: Player): String = p.injuryType?.label ?: "Undisclosed injury"

    /** One line from the head trainer about this player. */
    fun trainerLine(c: Career, p: Player): String {
        if (!p.injured) return if (p.knock) "Banged up last game. Probable: he plays, a step short of 100%." else "Healthy."
        val t = p.injuryType
        return when {
            seasonEnding(p) -> "${typeLabel(p)}. Out for the season; he should be back for next season."
            t == InjuryType.CONCUSSION -> {
                val step = protocolStep(p)
                "Concussion protocol, step $step of 5 (${PROTOCOL_STEPS[step - 1].lowercase()}). Only the doctors can clear him." +
                    if (p.concussions >= 2) " His ${ordinal(p.concussions)} concussion this season, so the doctors are taking it slow." else ""
            }
            p.injuryStatus == InjuryStatus.QUESTIONABLE -> "${typeLabel(p)}. Game-time decision: he can play at about ${pct(InjuryStatus.QUESTIONABLE)}, with a small risk of making it worse."
            p.injuryStatus == InjuryStatus.DOUBTFUL -> "${typeLabel(p)}. Doubtful: he could gut it out at about ${pct(InjuryStatus.DOUBTFUL)}, but there is a real risk of setting him back."
            else -> {
                val e = estimate(c, p)
                "${typeLabel(p)}. Trainer's estimate: ${if (e.first == e.last) plural(e.first, "week") else "${e.first} to ${e.last} weeks"}."
            }
        }
    }

    private fun pct(s: InjuryStatus) = "${(playingShape(s) * 100).toInt()}%"
    private fun ordinal(n: Int) = when (n) { 1 -> "first"; 2 -> "second"; 3 -> "third"; else -> "${n}th" }

    /** Short tag for lists: "Q", "OUT 2-3 wk", "Concussion", "Season". */
    fun tag(c: Career, p: Player): String = when {
        !p.injured -> if (p.knock) "Probable" else ""
        seasonEnding(p) -> "Out for season"
        p.injuryType == InjuryType.CONCUSSION -> "Concussion protocol"
        p.injuryStatus == InjuryStatus.QUESTIONABLE -> "Questionable"
        p.injuryStatus == InjuryStatus.DOUBTFUL -> "Doubtful"
        else -> estimate(c, p).let { "Out ${if (it.first == it.last) "${it.first}" else "${it.first}-${it.last}"} wk" }
    }

    // ---------- new injuries ----------

    /** A new practice injury (always costs at least a week). */
    fun practiceInjury(p: Player, rng: Random): Player {
        val type = InjuryDice.type(p.position, rng, inGame = false, allowMinor = false)
        val weeks = max(1, InjuryDice.weeks(type, rng, p.concussions))
        return p.copy(injuryWeeks = weeks, injuryType = type, concussions = p.concussions + if (type == InjuryType.CONCUSSION) 1 else 0, knock = false)
    }

    /** News line for a new injury. */
    fun newsLine(p: Player, where: String): String = when {
        seasonEnding(p) -> "${p.name} (${p.position.label}) suffered a ${typeLabel(p).lowercase()} $where. He is out for the season."
        p.injuryType == InjuryType.CONCUSSION -> "${p.name} (${p.position.label}) suffered a concussion $where and has entered the concussion protocol."
        else -> "${p.name} (${p.position.label}) hurt $where: ${typeLabel(p).lowercase()}, out about ${plural(p.injuryWeeks, "week")}."
    }

    /**
     * After your game: everyone your team lost to injury in it, the knocks, and questionable players who played
     * through it (and maybe made it worse). Returns the ids of players newly out, whose weeks start counting next week.
     */
    fun afterGame(c: Career, sim: GameSim, playedHurt: Set<Int>): Set<Int> {
        val hurt = mutableSetOf<Int>()
        val news = mutableListOf<String>()
        val rng = Random(c.worldSeed + c.season * 61L + c.week * 5L)
        val mine = sim.injuries.filter { it.side == sim.userSide }.groupBy { it.playerId }.mapValues { (_, l) -> l.maxBy { it.weeks } }
        c.roster = c.roster.map { p0 ->
            var p = p0.copy(knock = false)
            val inj = mine[p.id]
            if (p.id in playedHurt && p.injured) {
                if (rng.nextDouble() < aggravateChance(p.injuryStatus) * (110 - p.ratings.injury) / 60.0) {
                    val extra = 1 + rng.nextInt(2)
                    p = p.copy(injuryWeeks = p.injuryWeeks + extra)
                    news += "${p.name} (${p.position.label}) aggravated his ${typeLabel(p).lowercase()} playing through it. He has a setback of ${plural(extra, "week")}."
                } else news += "${p.name} (${p.position.label}) played through his ${typeLabel(p).lowercase()}."
            }
            if (inj != null) {
                if (inj.weeks == 0) {
                    if (!p.injured) p = p.copy(knock = true)
                } else if (inj.weeks > p.injuryWeeks) {
                    p = p.copy(
                        injuryWeeks = inj.weeks, injuryType = inj.type,
                        concussions = p.concussions + if (inj.type == InjuryType.CONCUSSION) 1 else 0,
                    )
                    hurt += p.id
                    news += newsLine(p, "in the game")
                }
            }
            p
        }.toMutableList()
        c.news.addAll(0, news)
        return hurt
    }

    // ---------- the other team's report ----------

    data class ReportLine(val player: Player, val status: InjuryStatus, val plays: Boolean)

    /**
     * A computer team's availability report for this week: who has been hurt in its season so far and is still
     * out, questionable or doubtful. Built the same way every time from the save's seed, so it never changes
     * within a week, and long injuries carry over from week to week.
     */
    fun computerReport(worldSeed: Long, teamId: String, season: Int, week: Int, players: List<Player>): List<ReportLine> {
        val out = mutableListOf<ReportLine>()
        for (p in players) {
            if (p.position.side == com.pocketcoach.engine.model.Side.SPECIAL) continue
            val rng = Random(worldSeed xor (teamId.hashCode().toLong() shl 16) xor (season * 7_919L) xor p.id.toLong())
            var left = 0
            var type: InjuryType? = null
            var concussions = 0
            for (w in 0 until week) {
                if (left > 0) { left--; continue }
                type = null
                if (rng.nextDouble() < WEEKLY_AI_INJURY * (110 - p.ratings.injury) / 60.0) {
                    val t = InjuryDice.type(p.position, rng, inGame = true, allowMinor = false)
                    left = max(1, InjuryDice.weeks(t, rng, concussions))
                    if (t == InjuryType.CONCUSSION) concussions++
                    type = t
                }
            }
            if (left <= 0 || type == null) continue
            val hurt = p.copy(injuryWeeks = left, injuryType = type)
            val s = hurt.injuryStatus
            val plays = rng.nextDouble() < trainersClearChance(s)
            out += ReportLine(hurt, s, plays)
        }
        return out.sortedByDescending { it.player.overall }
    }

    /** A computer team's players as they suit up this week, given its [report]. */
    fun applyReport(players: List<Player>, report: List<ReportLine>): List<Player> {
        val byId = report.associateBy { it.player.id }
        return players.map { p ->
            val line = byId[p.id] ?: return@map p
            if (line.plays) hurtCopy(p, playingShape(line.status)) else line.player
        }
    }

    /** Chance a computer team's player gets hurt in a given week (game and practice), before injury resistance. */
    const val WEEKLY_AI_INJURY = 0.035
}
