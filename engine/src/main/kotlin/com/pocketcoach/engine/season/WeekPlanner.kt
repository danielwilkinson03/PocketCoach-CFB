package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.RosterGen
import com.pocketcoach.engine.model.InjuryStatus
import com.pocketcoach.engine.model.Morale
import com.pocketcoach.engine.model.personality
import com.pocketcoach.engine.model.injuryStatus
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.PositionGroup
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.model.Side
import com.pocketcoach.engine.sim.DefTendency
import com.pocketcoach.engine.sim.GamePlanPoint
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.OffTendency
import com.pocketcoach.engine.sim.TeamFactory
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** The week between games: practice, game plan, depth chart and the locker room. */
object WeekPlanner {

    // ---------- role limits ----------

    fun controlsGroup(role: Role, g: PositionGroup): Boolean = when (role) {
        Role.HC -> true
        Role.OC -> g in setOf(PositionGroup.QB, PositionGroup.RB, PositionGroup.WR, PositionGroup.TE, PositionGroup.OL)
        Role.DC -> g in setOf(PositionGroup.DL, PositionGroup.LB, PositionGroup.DB)
    }

    fun controlsPosition(role: Role, p: Position): Boolean = when (role) {
        Role.HC -> true
        Role.OC -> p.side == Side.OFFENSE
        Role.DC -> p.side == Side.DEFENSE
    }

    /** As OC or DC, the computer head coach sets practice intensity. */
    fun canSetIntensity(role: Role) = role == Role.HC

    // ---------- practice ----------

    fun weekLoad(c: Career, g: PositionGroup): Int = c.prep.practice[g]?.sumOf { it.load } ?: 0

    /** Predicted game-day energy for a group with the current plan. */
    fun projectedEnergy(c: Career, g: PositionGroup): Int {
        val players = c.roster.filter { it.position.group == g && !it.injured }
        if (players.isEmpty()) return 100
        return players.map { projectedEnergy(c, it) }.average().toInt()
    }

    fun projectedEnergy(c: Career, p: Player): Int {
        val load = if (p.id in c.prep.rested) 0 else weekLoad(c, p.position.group)
        val carry = (100 - p.energy) * 0.3
        return (106 - load - carry).toInt().coerceIn(40, 100)
    }

    fun teamEnergy(c: Career): Int = PositionGroup.entries.map { projectedEnergy(c, it) }.average().toInt()

    fun applyPractice(c: Career) {
        val rng = Random(c.worldSeed + c.season * 211L + c.week)
        val injured = mutableListOf<String>()
        val growth = Facilities.practiceGrowthFactor(c)
        val injuryFactor = Facilities.practiceInjuryFactor(c)
        val mentoring = Mentoring.weeklyFactors(c)
        c.roster = c.roster.map { p ->
            if (p.injured) return@map p
            val days = (c.prep.practice[p.position.group] ?: emptyList()).let { if (Discipline.skipsThursday(c, p)) it.take(3) else it }
            val rested = p.id in c.prep.rested
            var hurtNow: Player? = null
            val practice = Development.practiceFactor(days, Development.focusCovers(c.prep.focus, p.position.group), rested)
            // A player new to his position keeps learning it in practice (and on game day, even when rested).
            val grown = PositionChanges.learn(Development.growWeek(p, practice * (mentoring[p.id] ?: 1.0), growth * PositionCoaches.developmentFactor(c, p.position.group), rng), if (rested) PositionChanges.WEEK_LEARN / 2 else PositionChanges.WEEK_LEARN)
            if (!rested) {
                val injuryRisk = days.sumOf { it.injury } * (110 - p.ratings.injury) / 60.0 * injuryFactor
                if (rng.nextDouble() < injuryRisk) {
                    hurtNow = Injuries.practiceInjury(p, rng)
                    injured += Injuries.newsLine(hurtNow, "in practice")
                }
            }
            (hurtNow ?: p).copy(ratings = grown.ratings, learning = grown.learning, energy = projectedEnergy(c, p))
        }.toMutableList()
        if (injured.isNotEmpty()) {
            c.news.addAll(0, injured)
            bestLineupIfStarterHurt(c)
        }
    }

    /** Players who are out (injured, suspended or ineligible) drop below the healthy ones (a questionable starter keeps his spot: he may play). */
    fun bestLineupIfStarterHurt(c: Career) {
        fun out(id: Int) = c.roster.firstOrNull { it.id == id }?.let { it.injuryStatus == InjuryStatus.OUT || it.suspended || it.academicHold } == true
        for ((pos, ids) in c.depth) {
            val first = ids.firstOrNull() ?: continue
            if (out(first)) {
                val healthy = ids.filter { id -> !out(id) }
                val hurt = ids - healthy.toSet()
                c.depth[pos] = (healthy + hurt).toMutableList()
            }
        }
    }

    fun staffPractice(c: Career) {
        c.prep.practice = WeekPrep.defaultPractice()
        c.prep.focus = Focus.FUNDAMENTALS
        c.prep.rested.clear()
        // Rest anyone who is worn down.
        c.roster.filter { it.energy < 70 && !it.injured }.forEach { c.prep.rested += it.id }
        c.prep.practiceSet = true
    }

    // ---------- game plan ----------

    data class ScoutLine(val text: String, val point: GamePlanPoint)

    fun scoutingReport(c: Career): List<ScoutLine> {
        val game = c.userGameThisWeek() ?: return emptyList()
        val oppId = game.opponentOf(c.userTeamId)
        val seed = TeamFactory.teamSeed(c.worldSeed, if (oppId == "fcs") "fcs" else oppId, c.season)
        val lines = mutableListOf<ScoutLine>()
        if (c.role != Role.DC) {
            for (t in TeamFactory.defTendencies(seed)) {
                val point = when (t) {
                    DefTendency.LEFT_CB_SHADES_INSIDE, DefTendency.RIGHT_CB_SHADES_INSIDE -> GamePlanPoint.ATTACK_SHADING_CORNER
                    DefTendency.SAFETY_BITES_RUN -> GamePlanPoint.PLAY_ACTION_SHOTS
                    DefTendency.BLITZ_HAPPY_ON_3RD -> GamePlanPoint.BEAT_THE_BLITZ
                    DefTendency.SOFT_VS_RUN -> GamePlanPoint.POUND_THE_RUN
                }
                lines += ScoutLine(t.scoutLine, point)
            }
        }
        if (c.role != Role.OC) {
            for (t in TeamFactory.offTendencies(seed)) {
                val point = when (t) {
                    OffTendency.RUNS_FROM_I_FORM -> GamePlanPoint.STOP_THE_I_FORM_RUN
                    OffTendency.PASS_HEAVY_SHOTGUN -> GamePlanPoint.SIT_ON_SHOTGUN_PASSES
                    OffTendency.LOVES_DEEP_SHOTS -> GamePlanPoint.BRACKET_DEEP_SHOTS
                    OffTendency.SCREENS_VS_PRESSURE -> GamePlanPoint.SNIFF_OUT_SCREENS
                }
                lines += ScoutLine(t.scoutLine, point)
            }
        }
        return lines
    }

    /** Plan points this role may choose from. */
    fun planOptions(role: Role): List<GamePlanPoint> {
        val off = listOf(GamePlanPoint.BEAT_THE_BLITZ, GamePlanPoint.ATTACK_SHADING_CORNER, GamePlanPoint.PLAY_ACTION_SHOTS, GamePlanPoint.POUND_THE_RUN)
        val def = listOf(GamePlanPoint.STOP_THE_I_FORM_RUN, GamePlanPoint.SIT_ON_SHOTGUN_PASSES, GamePlanPoint.BRACKET_DEEP_SHOTS, GamePlanPoint.SNIFF_OUT_SCREENS)
        return when (role) { Role.OC -> off; Role.DC -> def; Role.HC -> off + def }
    }

    const val MAX_PLAN_POINTS = 3

    fun staffGamePlan(c: Career) {
        val picks = scoutingReport(c).map { it.point }.distinct().take(BowlSeason.maxPlanPoints(c))
        c.prep.gamePlan = picks.ifEmpty { planOptions(c.role).take(2) }.toMutableSet()
        c.prep.planSet = true
    }

    // ---------- depth chart ----------

    fun bestLineup(c: Career) {
        val best = TeamFactory.bestDepth(c.roster).mapValues { it.value.toMutableList() }.toMutableMap()
        // Spring game battle winners keep the job they won.
        SpringGame.honorBattles(c, best)
        for ((pos, ids) in best) {
            if (controlsPosition(c.role, pos) || !c.prep.depthSet) c.depth[pos] = ids.toMutableList()
        }
        c.prep.depthSet = true
    }

    fun move(c: Career, pos: Position, playerId: Int, up: Boolean) {
        val list = c.depth.getOrPut(pos) { mutableListOf() }
        val i = list.indexOf(playerId)
        if (i < 0) return
        val j = if (up) i - 1 else i + 1
        if (j !in list.indices) return
        list[i] = list[j].also { list[j] = list[i] }
        c.prep.depthSet = true
    }

    /** Drag-and-drop: put a player at a new spot in the position's order. */
    fun moveTo(c: Career, pos: Position, playerId: Int, toIndex: Int) {
        val ids = ordered(c, pos).map { it.id }.toMutableList()
        val i = ids.indexOf(playerId)
        if (i < 0) return
        ids.removeAt(i)
        ids.add(toIndex.coerceIn(0, ids.size), playerId)
        c.depth[pos] = ids
        c.prep.depthSet = true
    }

    fun ordered(c: Career, pos: Position): List<Player> {
        val ids = c.depth[pos] ?: emptyList()
        val byId = c.roster.associateBy { it.id }
        val listed = ids.mapNotNull { byId[it] }
        return listed + c.roster.filter { it.plays(pos) && it.id !in ids }
    }

    fun warnings(c: Career): List<String> {
        val w = mutableListOf<String>()
        for (pos in Position.entries) {
            val n = RosterGen.startersAt(pos).let { if (pos == Position.CB) 2 else it }
            ordered(c, pos).take(n).forEach { p ->
                // A questionable starter is a call for the injury report, not a depth chart problem.
                if (p.injured && !Injuries.canPlayHurt(p)) w += "Starter ${p.shortName} (${pos.label}) is injured."
                else if (!p.injured && !p.available) w += "Starter ${p.shortName} (${pos.label}) can't play: ${p.outReason!!.lowercase()}."
                else if (projectedEnergy(c, p) < 65) w += "Starter ${p.shortName} (${pos.label}) is very tired."
            }
        }
        return w
    }

    /** Position-group chemistry, 0..100: grows when the same starters play together week after week. */
    fun groupChemistry(c: Career, g: PositionGroup): Int {
        val starters = Position.entries.filter { it.group == g }.flatMap { pos ->
            ordered(c, pos).take(RosterGen.startersAt(pos))
        }
        if (starters.isEmpty()) return 50
        return (40 + starters.map { min(it.startStreak, 6) }.average() * 10).toInt().coerceIn(0, 100)
    }

    // ---------- after the game ----------

    /** After the user's game: fatigue, game injuries, morale. Returns the players injured in this game. */
    fun afterGame(c: Career, sim: GameSim, won: Boolean): Set<Int> {
        val hurt = mutableSetOf<Int>()
        val rng = Random(c.worldSeed + c.season * 7L + c.week * 3L)
        // Who suited up: healthy players and the questionable ones cleared to play.
        val playedHurt = c.roster.filter { Injuries.canPlayHurt(it) && Injuries.playsThisWeek(c, it) }.map { it.id }.toSet()
        val starterIds = Position.entries.flatMap { pos -> ordered(c, pos).filter { (!it.injured || it.id in playedHurt) && !it.suspended && !it.academicHold }.take(RosterGen.startersAt(pos)) }.map { it.id }.toSet()
        // Games with in-game injuries: the injuries are the ones that happened on the field.
        val fieldInjuries = sim.setup.injuries
        val injuries = mutableListOf<String>()
        val injuryFactor = Facilities.gameInjuryFactor(c)
        c.roster = c.roster.map { p ->
            val starter = p.id in starterIds
            // A two-way player who starts on both sides plays twice the snaps: more wear, more injury risk.
            val bothWays = starter && p.twoWay != null && ordered(c, p.twoWay).filter { !it.injured }.take(RosterGen.startersAt(p.twoWay)).any { it.id == p.id } &&
                ordered(c, p.position).filter { !it.injured }.take(RosterGen.startersAt(p.position)).any { it.id == p.id }
            var energy = if (bothWays) max(35, p.energy - 42) else if (starter) max(40, p.energy - 30) else max(60, p.energy - 8)
            var injury = p.injuryWeeks
            if (!fieldInjuries && starter && injury == 0 && rng.nextDouble() < 0.018 * (if (bothWays) 1.5 else 1.0) * (110 - p.ratings.injury) / 50.0 * injuryFactor) {
                injury = 1 + rng.nextInt(4)
                hurt += p.id
                injuries += "${p.name} (${p.position.label}) injured in the game, out $injury week${if (injury > 1) "s" else ""}."
            }
            // Morale: playing time vs talent, and winning.
            // How far ahead he must be before sitting hurts depends on his personality (a diva minds any benching).
            val margin = p.personality.benchMargin
            val betterThanStarter = !starter && ordered(c, p.position).take(RosterGen.startersAt(p.position)).any { it.overall + margin < p.overall }
            val morale = when {
                betterThanStarter -> Morale.UPSET
                starter && won -> Morale.HAPPY
                !won && p.morale == Morale.HAPPY -> Morale.NEUTRAL
                else -> if (p.morale == Morale.UPSET && starter) Morale.NEUTRAL else p.morale
            }
            p.copy(energy = energy, injuryWeeks = injury, morale = morale, startStreak = if (starter) p.startStreak + 1 else 0)
        }.toMutableList()
        val upsetStars = c.roster.count { it.morale == Morale.UPSET && it.overall >= 75 }
        // Captains steady the room: a loss and unhappy stars cost less.
        c.chemistry = (c.chemistry + Captains.softenDrop(c, (if (won) 3 else -3) - upsetStars)).coerceIn(0, 100)
        c.news.addAll(0, injuries)
        if (fieldInjuries) hurt += Injuries.afterGame(c, sim, playedHurt)
        if (hurt.isNotEmpty()) bestLineupIfStarterHurt(c)
        SeasonEngine.refreshUserRatings(c)
        return hurt
    }

    /** Energy a player gets back between weeks (more in a bye week). */
    const val WEEKLY_RECOVERY = 25
    const val BYE_RECOVERY = 40

    /**
     * End of a week: energy comes back and injuries count down a week. Players hurt in this week's game
     * ([hurtThisWeek]) start counting next week, so "out 1 week" means he misses the next game.
     */
    fun recoverAndHeal(c: Career, hurtThisWeek: Set<Int> = emptySet(), bye: Boolean = false) {
        val rng = Random(c.worldSeed + c.season * 89L + c.week)
        val fastHeal = Facilities.fastHealChance(c)
        c.roster = c.roster.map { p ->
            val extra = if (p.injuryWeeks > 1 && rng.nextDouble() < fastHeal) 1 else 0
            val heal = if (p.id in hurtThisWeek) 0 else 1 + extra
            val weeks = max(0, p.injuryWeeks - heal)
            p.copy(energy = min(100, p.energy + if (bye) BYE_RECOVERY else WEEKLY_RECOVERY), injuryWeeks = weeks, injuryType = if (weeks == 0) null else p.injuryType)
        }.toMutableList()
    }

    // ---------- locker room ----------

    fun maybeEvent(c: Career, rng: Random) {
        c.event = null
        if (rng.nextDouble() > 0.45) return
        val upset = c.roster.filter { it.morale == Morale.UPSET }.maxByOrNull { it.overall }
        // A captain calls the meeting when there is one; otherwise a senior.
        val captain = Captains.captains(c).randomOrNull(rng)
        val senior = captain ?: c.roster.filter { it.year == com.pocketcoach.engine.model.ClassYear.SR }.randomOrNull(rng)
        val wr = c.roster.filter { it.position == Position.WR }.sortedByDescending { it.overall }
        val options = mutableListOf<ChemistryEvent>()
        if (upset != null) options += ChemistryEvent(
            "${upset.name} wants more snaps",
            "The ${upset.position.label} (${upset.overall} overall) is frustrated sitting behind a lower-rated starter.",
            listOf(
                ChemistryChoice("Promise him a bigger role", "He's happier. The starter may grumble.", 1, 2),
                ChemistryChoice("Tell him to earn it in practice", "No change, but he respects honesty.", 0, 0),
                ChemistryChoice("Shut it down", "Locker room sees discipline; he sulks.", 1, -2),
            ),
            upset.id,
        )
        if (senior != null) options += ChemistryEvent(
            "${senior.name} calls a players-only meeting",
            if (captain != null) "Your captain (${senior.position.label}) wants to rally the team." else "The senior ${senior.position.label} wants to rally the team.",
            listOf(
                ChemistryChoice("Back him publicly", "Team chemistry rises.", 4, 1),
                ChemistryChoice("Stay out of it", "Small boost if it goes well.", 2, 0),
            ),
            senior.id,
        )
        if (wr.size >= 2) options += ChemistryEvent(
            "Receivers arguing over targets",
            "${wr[0].shortName} and ${wr[1].shortName} both want the ball more.",
            listOf(
                ChemistryChoice("Feature ${wr[0].shortName}", "${wr[0].shortName} is happy, ${wr[1].shortName} less so.", 0, 2),
                ChemistryChoice("Spread it around", "Both are fine; chemistry steady.", 1, 0),
                ChemistryChoice("Tell them to cut it out", "Chemistry dips a little.", -1, 0),
            ),
            wr[0].id,
        )
        c.event = options.randomOrNull(rng)
    }

    fun answerEvent(c: Career, choiceIndex: Int) {
        val e = c.event ?: return
        val choice = e.choices.getOrNull(choiceIndex) ?: return
        c.chemistry = (c.chemistry + choice.teamChem * 2).coerceIn(0, 100)
        e.playerId?.let { id ->
            c.roster = c.roster.map { p ->
                if (p.id != id) p else p.copy(
                    morale = when {
                        choice.playerMorale > 0 -> Morale.HAPPY
                        choice.playerMorale < 0 -> Morale.UPSET
                        else -> p.morale
                    }
                )
            }.toMutableList()
        }
        c.news.add(0, "${if (e.bowlTrip) "Bowl trip" else "Locker room"}: ${e.title}. You chose: ${choice.label}.")
        c.event = null
        c.prep.lockerSet = true
        BowlSeason.afterEvent(c, e, choice)
    }

    fun chemistryLabel(v: Int) = when {
        v >= 70 -> "High"
        v <= 35 -> "Low"
        else -> "OK"
    }
}
