package com.pocketcoach.engine.sim

import kotlin.random.Random

/** Computer coaches: play calls, disguises, 4th downs, two-point tries, tempo and timeouts. */
object AiCoach {

    private fun <T> weighted(rng: Random, items: List<Pair<T, Double>>): T {
        val total = items.sumOf { it.second.coerceAtLeast(0.0) }
        var r = rng.nextDouble() * total
        for ((v, w) in items) {
            r -= w.coerceAtLeast(0.0)
            if (r <= 0) return v
        }
        return items.last().first
    }

    /**
     * Pick a real play for the concept. Teams lean on their favorite formations (scouting tendencies),
     * and the play is flipped half the time so it isn't predictable.
     */
    fun playFor(c: OffConcept, team: GameTeam, rng: Random, nearGoal: Boolean, shortYardage: Boolean = false): OffenseCall {
        var options = Playbook.forConcept(c, nearGoal)
        if (shortYardage) options.filter { it.id in setOf("qb_sneak", "fb_dive", "power_o", "duo", "inside_zone", "qb_power", "slants", "stick", "pa_flat") }
            .takeIf { it.isNotEmpty() }?.let { options = it }
        if (options.isEmpty()) options = Playbook.offense.filter { it.concept == c }
        val weights = options.map { play ->
            var w = 1.0
            if (OffTendency.RUNS_FROM_I_FORM in team.offTendencies && !c.isPass && play.formation == Formation.I_FORM) w += 3.0
            if (OffTendency.PASS_HEAVY_SHOTGUN in team.offTendencies && c.isPass && play.formation in setOf(Formation.SHOTGUN, Formation.DOUBLES, Formation.BUNCH, Formation.EMPTY)) w += 1.5
            if (play.formation == Formation.GOAL_LINE && !nearGoal) w = 0.0
            if (play.id == "qb_sneak" && !shortYardage) w = 0.05
            if (play.id == "fb_dive" && !shortYardage) w = 0.1
            play to w
        }
        val play = weighted(rng, weights)
        return OffenseCall(play, rng.nextBoolean())
    }

    /**
     * Situational concept weights before game score, clock and field position. Tuned to real FBS play calling
     * (2024: about 36 runs to 31 passes a game): run-first on 1st and 10 and short yardage, mostly passes on
     * 3rd and long, a mix in between.
     */
    private fun baseConceptWeights(down: Int, dist: Int, qbFast: Boolean): MutableMap<OffConcept, Double> {
        val w = mutableMapOf(
            OffConcept.INSIDE_RUN to 4.0, OffConcept.OUTSIDE_RUN to 2.5, OffConcept.QUICK_PASS to 1.2,
            OffConcept.MEDIUM_PASS to 1.0, OffConcept.DEEP_SHOT to 0.45, OffConcept.SCREEN to 0.35,
            OffConcept.PLAY_ACTION to 0.6, OffConcept.QB_OPTION to (if (qbFast) 0.6 else 0.2),
        )
        if (down >= 2 && dist in 3..7) {
            // 2nd and medium is still a running down; 3rd and medium leans pass.
            val runCut = if (down == 2) 1.0 else 0.4
            w[OffConcept.INSIDE_RUN] = 2.9 * runCut; w[OffConcept.OUTSIDE_RUN] = 1.6 * runCut
            w[OffConcept.QB_OPTION] = w.getValue(OffConcept.QB_OPTION) * (runCut + 0.2)
            if (down >= 3) { w[OffConcept.QUICK_PASS] = 1.8; w[OffConcept.MEDIUM_PASS] = 1.4; w[OffConcept.PLAY_ACTION] = 0.3 }
        }
        if (dist >= 8 && down >= 2) {
            val third = down >= 3
            w[OffConcept.INSIDE_RUN] = if (third) 0.35 else 1.8; w[OffConcept.OUTSIDE_RUN] = if (third) 0.2 else 1.0
            w[OffConcept.QB_OPTION] = w.getValue(OffConcept.QB_OPTION) * (if (third) 0.4 else 0.8)
            w[OffConcept.MEDIUM_PASS] = 1.8; w[OffConcept.DEEP_SHOT] = if (third) 0.7 else 0.8; w[OffConcept.SCREEN] = 0.6
            if (third) w[OffConcept.PLAY_ACTION] = 0.2
        }
        if (dist <= 2) { w[OffConcept.INSIDE_RUN] = 3.6; w[OffConcept.QB_OPTION] = (w[OffConcept.QB_OPTION] ?: 0.2) + 0.4; w[OffConcept.DEEP_SHOT] = 0.3 }
        return w
    }

    /** League-average odds of each concept in a situation: what a scout expects before seeing any film. */
    fun conceptPrior(sit: Situation): DoubleArray {
        val w = baseConceptWeights(sit.sampleDown, sit.sampleDistance, qbFast = false)
        val total = w.values.sum()
        return DoubleArray(OffConcept.entries.size) { (w[OffConcept.entries[it]] ?: 0.0) / total }
    }

    fun offenseCall(g: GameSim, rng: Random, lastBigGain: Boolean): OffenseCall {
        val team = g.offenseTeam
        val down = g.down
        val dist = g.distance
        val diff = g.score(g.possession) - g.score(g.possession.other())
        // Two scores down, the urgency starts earlier.
        val late = g.quarter >= 4 && (g.clock < 360 || (diff <= -9 && g.clock < 720))
        val w = baseConceptWeights(down, dist, team.qb.ratings.speed >= 75)
        val twoMinute = (g.quarter == 2 || g.quarter == 4) && g.clock <= 120
        if ((late && diff < 0) || (twoMinute && diff <= 0) || (g.quarter == 2 && g.clock <= 90 && g.ballOn >= 35)) {
            // Two-minute drill: chunk throws to the sideline, almost no runs, a shot when time is short and the field long.
            val desperate = g.clock <= 40 && g.ballOn < 60
            w[OffConcept.INSIDE_RUN] = if (dist <= 2) 0.6 else 0.12; w[OffConcept.OUTSIDE_RUN] = 0.12; w[OffConcept.QB_OPTION] = 0.05
            w[OffConcept.QUICK_PASS] = 1.6; w[OffConcept.MEDIUM_PASS] = 2.6; w[OffConcept.SCREEN] = 0.2; w[OffConcept.PLAY_ACTION] = 0.15
            w[OffConcept.DEEP_SHOT] = if (desperate) 2.5 else 0.9
        }
        // Protecting a lead: run the ball and keep the clock moving. A big second-half lead means vanilla football.
        val protect = (late && diff > 0) || (g.quarter >= 3 && diff >= 17) || (g.quarter == 2 && diff >= 28 && !twoMinute)
        if (protect) {
            val big = diff >= 24 || late
            w[OffConcept.INSIDE_RUN] = if (big) 3.4 else 2.6; w[OffConcept.OUTSIDE_RUN] = 1.4
            w[OffConcept.DEEP_SHOT] = 0.08; w[OffConcept.PLAY_ACTION] = if (big) 0.25 else 0.45
            if (dist < 8 || big) { w[OffConcept.MEDIUM_PASS] = 0.5; w[OffConcept.QUICK_PASS] = 0.8; w[OffConcept.SCREEN] = 0.25 }
        }
        // Already in easy field goal range late with the kick winning it: run the ball, keep it in bounds, burn the clock.
        if (playingForKick(g)) {
            w.keys.toList().forEach { w[it] = 0.05 }
            w[OffConcept.INSIDE_RUN] = 4.0; w[OffConcept.OUTSIDE_RUN] = 0.4; w[OffConcept.QB_OPTION] = 0.2
        }
        if (lastBigGain && OffTendency.LOVES_DEEP_SHOTS in team.offTendencies) w[OffConcept.DEEP_SHOT] = (w[OffConcept.DEEP_SHOT] ?: 0.5) + 1.5
        if (g.ballOn >= 90) { w[OffConcept.DEEP_SHOT] = 0.05; w[OffConcept.PLAY_ACTION] = 1.0 }
        // Weather: keep it on the ground in rain and snow, stay away from deep balls in the wind.
        val wx = g.conditions
        if (wx.wet && !wx.indoor) {
            w[OffConcept.INSIDE_RUN] = w.getValue(OffConcept.INSIDE_RUN) * 1.35
            w[OffConcept.OUTSIDE_RUN] = w.getValue(OffConcept.OUTSIDE_RUN) * 1.1
            w[OffConcept.DEEP_SHOT] = w.getValue(OffConcept.DEEP_SHOT) * 0.6
        }
        if (wx.windMph >= 15 && !wx.indoor) {
            val cut = (1.0 - (wx.windMph - 10) / 30.0).coerceIn(0.3, 1.0)
            w[OffConcept.DEEP_SHOT] = w.getValue(OffConcept.DEEP_SHOT) * cut
            w[OffConcept.PLAY_ACTION] = w.getValue(OffConcept.PLAY_ACTION) * (0.5 + cut / 2)
        }
        // Attack what the user's defense keeps calling in this situation.
        if (!g.userOnOffense && g.learningAgainstUser()) {
            val sit = Situation.of(down, dist)
            val m = TendencyLearning.offenseMultipliers(g.tendencies.defenseOdds(sit), defensePrior(sit), team.offenseCoach)
            for (c in OffConcept.entries) w[c] = (w[c] ?: 0.0) * m[c.ordinal]
        }
        val concept = weighted(rng, w.toList())
        return playFor(concept, team, rng, nearGoal = g.ballOn >= 92, shortYardage = dist <= 1)
    }

    /** A real defensive play for the chosen category. */
    fun defPlayFor(call: DefCall, team: GameTeam, rng: Random): DefPlay {
        val options = Playbook.forCategory(call)
        // Better coordinators mix their calls more.
        return if (rng.nextDouble() < 0.5 + team.defenseCoach / 250.0) options[rng.nextInt(options.size)] else options.first()
    }

    private fun baseDefenseWeights(down: Int, dist: Int, blitzHappy: Boolean): MutableMap<DefCall, Double> {
        val w = mutableMapOf(
            DefCall.BASE_ZONE to 1.6, DefCall.TWO_DEEP to 1.2, DefCall.MAN_PRESS to 0.9, DefCall.BLITZ to 0.5,
            DefCall.RUN_STUFF to 0.7, DefCall.PREVENT to 0.05,
        )
        if (down >= 3 && dist >= 7) {
            w[DefCall.BLITZ] = if (blitzHappy) 2.6 else 1.0
            w[DefCall.RUN_STUFF] = 0.15; w[DefCall.TWO_DEEP] = 1.6
        }
        if (dist <= 2) { w[DefCall.RUN_STUFF] = 2.2; w[DefCall.BLITZ] = 0.8 }
        return w
    }

    /** League-average odds of each defensive call in a situation. */
    fun defensePrior(sit: Situation): DoubleArray {
        val w = baseDefenseWeights(sit.sampleDown, sit.sampleDistance, blitzHappy = false)
        val total = w.values.sum()
        return DoubleArray(DefCall.entries.size) { (w[DefCall.entries[it]] ?: 0.0) / total }
    }

    fun defenseCall(g: GameSim, rng: Random): DefCall {
        val team = g.defenseTeam
        val down = g.down
        val dist = g.distance
        val diff = g.score(g.possession.other()) - g.score(g.possession) // defense's lead
        val w = baseDefenseWeights(down, dist, DefTendency.BLITZ_HAPPY_ON_3RD in team.defTendencies)
        if (g.ballOn >= 95) { w.clear(); w[DefCall.GOAL_LINE] = 2.0; w[DefCall.MAN_PRESS] = 1.0; w[DefCall.BLITZ] = 0.6 }
        if (g.quarter >= 4 && g.clock < 120 && diff in 1..8) w[DefCall.PREVENT] = 2.0
        // Way ahead in the second half: no exotic blitzes, keep everything in front.
        if (g.quarter >= 3 && diff >= 21) { w[DefCall.BLITZ] = 0.15; w[DefCall.MAN_PRESS] = 0.4; w[DefCall.BASE_ZONE] = 2.2; w[DefCall.TWO_DEEP] = 1.6 }
        if (g.userOnOffense && g.learningAgainstUser()) {
            // Lean on the user's own calls this game (and the film coming in).
            val sit = Situation.of(down, dist)
            val m = TendencyLearning.defenseMultipliers(g.tendencies.conceptOdds(sit), conceptPrior(sit), team.defenseCoach)
            for (d in w.keys.toList()) if (d != DefCall.GOAL_LINE && d != DefCall.PREVENT) w[d] = w[d]!! * m[d.ordinal]
        } else {
            // Smarter coordinators lean on what they've seen from the offense this game.
            val smart = team.defenseCoach / 100.0
            if (g.offenseTeam.offTendencies.contains(OffTendency.RUNS_FROM_I_FORM) && rng.nextDouble() < smart * 0.3) {
                w[DefCall.RUN_STUFF] = (w[DefCall.RUN_STUFF] ?: 0.5) + 0.8
            }
        }
        return weighted(rng, w.toList())
    }

    /** Better coordinators disguise more often. Tells stay reliable but not perfect. */
    fun disguise(real: DefCall, team: GameTeam, rng: Random): DefLook {
        val p = 0.08 + team.defenseCoach / 100.0 * 0.22
        if (real == DefCall.GOAL_LINE || rng.nextDouble() >= p) return DefLook.of(real, team.defTendencies)
        val fakes = when (real) {
            DefCall.BLITZ -> listOf(DefCall.TWO_DEEP, DefCall.BASE_ZONE)
            DefCall.TWO_DEEP -> listOf(DefCall.BASE_ZONE, DefCall.BLITZ)
            DefCall.BASE_ZONE -> listOf(DefCall.TWO_DEEP, DefCall.BLITZ, DefCall.MAN_PRESS)
            DefCall.MAN_PRESS -> listOf(DefCall.BASE_ZONE, DefCall.TWO_DEEP)
            DefCall.RUN_STUFF -> listOf(DefCall.BASE_ZONE)
            DefCall.PREVENT -> listOf(DefCall.TWO_DEEP)
            DefCall.GOAL_LINE -> listOf(DefCall.GOAL_LINE)
        }
        val shown = fakes[rng.nextInt(fakes.size)]
        val hint = if (rng.nextDouble() < 0.4) when (real) {
            DefCall.BLITZ -> "A linebacker is inching toward the line"
            DefCall.TWO_DEEP -> "A safety is drifting back as the count goes"
            DefCall.BASE_ZONE -> "One safety is sliding to the middle"
            DefCall.MAN_PRESS -> "Corners are eyeing their receivers, not the QB"
            DefCall.RUN_STUFF -> "Safety is creeping into the box late"
            else -> null
        } else null
        return DefLook.of(shown, team.defTendencies, hint)
    }

    fun fourthDown(g: GameSim): FourthDownChoice {
        val fg = g.fgDistance()
        val fgP = g.fgProbability(fg)
        val diff = g.score(g.possession) - g.score(g.possession.other())
        val late = g.quarter == 4 && g.clock < 300
        if (g.overtime > 0) return if (diff < 0 && fgP > 0.4 && diff >= -3) FourthDownChoice.FIELD_GOAL
            else if (diff < -3 || g.distance <= 2 || fgP < 0.4) FourthDownChoice.GO else FourthDownChoice.FIELD_GOAL
        if (late && diff < 0 && (diff < -3 || fgP < 0.3)) return FourthDownChoice.GO
        if (g.distance <= 1 && g.ballOn >= 30 && !(late && diff > 0)) return FourthDownChoice.GO
        // Modern college coaches go for it about twice a game (FBS 2024: 1.9 tries, 54% converted).
        if (g.distance <= 2 && g.ballOn >= 50 && !(late && diff > 0)) return FourthDownChoice.GO
        if (g.distance <= 4 && g.ballOn in 48..72 && fgP < 0.65) return FourthDownChoice.GO
        if (fgP >= 0.45) return FourthDownChoice.FIELD_GOAL
        return FourthDownChoice.PUNT
    }

    /**
     * Now and then a computer offense dials up a trick play: about once a game, more when trailing big, a
     * Philly Special at the goal line, a hook and ladder on the last snap. Teams rarely repeat one. [seen]
     * says how often this offense already ran a trick this game. Always rolls the same dice so games stay replayable.
     */
    fun maybeTrick(g: GameSim, rng: Random, twoPoint: Boolean = false, seen: (TrickPlay) -> Int): OffenseCall? {
        val roll = rng.nextDouble()
        val pickRoll = rng.nextDouble()
        val flip = rng.nextBoolean()
        val team = g.offenseTeam
        val diff = g.score(g.possession) - g.score(g.possession.other())
        val desperation = g.quarter == 4 && g.clock <= 15 && diff in -8..-1 && g.ballOn < 75
        var p = 0.011 + (team.offenseCoach - 60) / 4000.0
        if (twoPoint) p = 0.12
        if (g.quarter >= 3 && diff <= -9) p += 0.012
        if (desperation) p = 0.35
        if (!twoPoint && (g.down == 4 || g.ballOn < 15)) p *= 0.3
        if (roll >= p) return null
        val near = twoPoint || g.ballOn >= 90
        val options = Playbook.offense.filter { it.trick != null && (near || it.formation != Formation.GOAL_LINE) }
        val weights = options.map { play ->
            val t = play.trick!!
            var w = when (t) {
                TrickPlay.PHILLY_SPECIAL -> if (near) 3.0 else 0.1
                TrickPlay.STATUE_OF_LIBERTY -> if (near) 1.0 else 0.5
                TrickPlay.FLEA_FLICKER -> if (near) 0.0 else if (g.ballOn in 30..75) 2.0 else 0.6
                TrickPlay.HB_PASS, TrickPlay.WR_PASS, TrickPlay.DOUBLE_PASS -> if (near) 0.5 else 1.0
                TrickPlay.HOOK_AND_LADDER -> if (desperation) 6.0 else if (near) 0.1 else 0.3
                TrickPlay.REVERSE, TrickPlay.DOUBLE_REVERSE, TrickPlay.END_AROUND -> if (near) 0.3 else 1.0
            }
            repeat(seen(t)) { w *= 0.35 }
            play to w
        }
        val total = weights.sumOf { it.second }
        if (total <= 0.0) return null
        var r = pickRoll * total
        for ((play, w) in weights) {
            r -= w
            if (r <= 0) return OffenseCall(play, flip)
        }
        return OffenseCall(weights.last().first, flip)
    }

    /** Computer coach fakes a punt or field goal: rare, on short yardage, more often when desperate. [seen] = fakes already run. */
    fun wantsFake(g: GameSim, choice: FourthDownChoice, seen: Int, rng: Random): Boolean {
        val roll = rng.nextDouble()
        val diff = g.score(g.possession) - g.score(g.possession.other())
        var p = when {
            choice == FourthDownChoice.PUNT && g.distance <= 4 && g.ballOn in 25..65 -> 0.04
            choice == FourthDownChoice.FIELD_GOAL && g.distance <= 4 && g.ballOn >= 70 -> 0.015
            else -> 0.0
        }
        p *= 0.6 + g.offenseTeam.offenseCoach / 100.0
        if (g.quarter == 4 && diff < 0 && g.clock < 480) p *= 3.0
        repeat(seen) { p *= 0.4 }
        return roll < p
    }

    /** What a sensible head coach kicks: onside when he has to, squib at the end of a half, otherwise deep. */
    fun plannedKickoff(g: GameSim): KickoffChoice = when {
        g.onsideExpected() -> KickoffChoice.ONSIDE
        (g.quarter == 2 || g.quarter == 4) && g.clock in 1..25 -> KickoffChoice.SQUIB
        else -> KickoffChoice.DEEP
    }

    /** Computer kickoff: the planned kick, with a rare surprise onside. */
    fun kickoffChoice(g: GameSim, rng: Random): KickoffChoice {
        val roll = rng.nextDouble()
        val planned = plannedKickoff(g)
        val diff = g.score(g.kickingSide) - g.score(g.kickingSide.other())
        val surprise = if (diff <= 0) 0.006 else 0.002
        return if (planned == KickoffChoice.DEEP && g.overtime == 0 && roll < surprise) KickoffChoice.ONSIDE else planned
    }

    fun goForTwo(diffAfterTd: Int, quarter: Int, clock: Int): Boolean {
        if (quarter < 4) return false
        return diffAfterTd in listOf(-2, -5, -10, 1, 5) && clock < 600
    }

    fun tempo(g: GameSim): Tempo {
        val diff = g.score(g.possession) - g.score(g.possession.other())
        val twoMin = (g.quarter == 2 || g.quarter == 4) && g.clock <= 150
        return when {
            playingForKick(g) -> Tempo.MILK
            twoMin && (diff <= 0 || g.quarter == 2) -> Tempo.HURRY
            g.quarter == 4 && diff < 0 && g.clock < 420 -> Tempo.HURRY
            g.quarter == 4 && diff <= -9 && diff >= -24 && g.clock < 720 -> Tempo.HURRY
            g.quarter == 4 && diff > 0 && g.clock < 480 -> Tempo.MILK
            g.quarter >= 3 && diff >= 17 -> Tempo.MILK
            g.quarter == 2 && diff >= 28 -> Tempo.MILK
            else -> Tempo.NORMAL
        }
    }

    /** How a computer coach gets the field goal off on the last play of a half. */
    enum class LastPlayKick { KICK, TIMEOUT_THEN_KICK, RUSH_KICK_UNIT }

    /** Seconds the clock runs while the field goal team sprints on with no timeout left. */
    const val KICK_UNIT_RUSH_SECONDS = 8

    /**
     * End of a half on 1st to 3rd down: kick the field goal when only one play is left. Before halftime any
     * makeable kick is worth it; at the end of the game only one that ties or wins. With the clock running,
     * use a timeout first, or hurry the kicking team on if none are left.
     */
    fun endOfHalfKick(g: GameSim): LastPlayKick? {
        if (g.overtime > 0 || (g.quarter != 2 && g.quarter != 4) || g.down >= 4) return null
        val diff = g.score(g.possession) - g.score(g.possession.other())
        if (g.quarter == 4 && diff !in -3..0) return null
        val fgP = g.fgProbability()
        // A sure kick that wins it: no need to run another play once the clock can be run down to 0:03.
        val sure = g.quarter == 4 && diff in -2..0 && fgP >= SURE_KICK && g.clockRunning && g.timeouts(g.possession) > 0 &&
            g.aiOwnsTimeouts(g.possession)
        if (g.clock > (if (sure) GameSim.BLEED_TO + 39 else 25)) return null
        if (fgP < (if (g.quarter == 4) 0.2 else 0.3)) return null
        if (!g.clockRunning) return if (g.clock <= 6) LastPlayKick.KICK else null
        if (g.timeouts(g.possession) > 0 && g.aiOwnsTimeouts(g.possession)) return LastPlayKick.TIMEOUT_THEN_KICK
        return if (g.clock > KICK_UNIT_RUSH_SECONDS) LastPlayKick.RUSH_KICK_UNIT else null
    }

    /** Computer-controlled timeouts late in halves. */
    fun maybeTimeout(g: GameSim): TeamSide? {
        if (!g.clockRunning) return null
        val offense = g.possession
        val defense = offense.other()
        val diff = g.score(offense) - g.score(defense)
        val userOwnsTimeouts = g.setup.userBigDecisions
        fun aiOwns(side: TeamSide) = !(userOwnsTimeouts && side == g.userSide)
        if ((g.quarter == 2 || g.quarter == 4) && g.clock <= 90) {
            // Not when it's better to let the clock run down for the winning kick.
            if (diff <= 0 && g.timeouts(offense) > 0 && aiOwns(offense) && !playingForKick(g)) return offense
            if (g.quarter == 4 && diff > 0 && diff <= 16 && g.timeouts(defense) > 0 && aiOwns(defense)) return defense
        }
        return null
    }

    // ---------- clock management ----------

    /** Field goal chance at which a coach plays for the kick at the end of the game. */
    const val SURE_KICK = 0.8

    /**
     * Late in a game the kick wins (down 1 or 2, or tied) and the offense is already in easy range: run the ball,
     * let the clock run, and kick on the last play.
     */
    fun playingForKick(g: GameSim): Boolean {
        if (g.overtime > 0 || g.quarter != 4 || g.clock > 100 || g.down >= 4) return false
        val diff = g.score(g.possession) - g.score(g.possession.other())
        return diff in -2..0 && g.fgDistance() <= 42 && g.fgProbability() >= SURE_KICK
    }

    enum class ClockPlay { KNEEL, SPIKE }

    /**
     * Game clock that kneeling on every down left can burn: two seconds a kneel, plus the play clock running
     * before each snap ([firstGap] before this one, 0 when the clock is stopped) unless a clock stoppage takes it
     * away. [stops]: the defense's timeouts plus the two-minute timeout; assume they stop the longest waits.
     */
    fun kneelSeconds(down: Int, firstGap: Int, stops: Int): Int {
        val kneels = (5 - down).coerceAtLeast(0)
        if (kneels == 0) return 0
        val gaps = (listOf(firstGap).filter { it > 0 } + List(kneels - 1) { 39 }).sortedDescending()
        return kneels * GameSim.KNEEL_SECONDS + gaps.drop(stops).sum()
    }

    /** True when the offense can kneel out the half from here, whatever the defense does. */
    fun canKneelOut(g: GameSim): Boolean {
        val stops = g.timeouts(g.possession.other()) + (if (g.clockFloor() > 0) 1 else 0)
        return g.clock <= kneelSeconds(g.down, if (g.clockRunning) g.playClockSeconds - 1 else 0, stops)
    }

    /**
     * Victory formation or a spike for the computer offense. Kneel when the clock can be run out: with the lead at
     * the end of the game, tied deep in its own end, or before halftime when nothing is to be gained. Spike after a
     * late first down to stop the clock when chasing points, saving timeouts for later.
     */
    fun clockPlay(g: GameSim): ClockPlay? {
        if (g.overtime > 0 || (g.quarter != 2 && g.quarter != 4)) return null
        val diff = g.score(g.possession) - g.score(g.possession.other())
        if (canKneelOut(g)) {
            val kneel = when {
                g.quarter == 4 -> diff > 0 || (diff == 0 && g.ballOn < 30 && g.clock <= 30)
                else -> (g.ballOn < 50 && g.clock <= 45) || (g.ballOn < 25 && g.clock <= 75)
            }
            if (kneel) return ClockPlay.KNEEL
        }
        if (!g.clockRunning || g.clock !in 12..60 || g.down >= 3) return null
        val chasing = if (g.quarter == 4) diff <= 0 else g.ballOn >= 40
        if (!chasing || playingForKick(g)) return null
        val timeouts = if (g.aiOwnsTimeouts(g.possession)) g.timeouts(g.possession) else 0
        return when {
            g.down == 1 && (timeouts == 0 || g.clock <= 45) -> ClockPlay.SPIKE
            g.down == 2 && timeouts == 0 && g.clock <= 35 -> ClockPlay.SPIKE
            else -> null
        }
    }
}
