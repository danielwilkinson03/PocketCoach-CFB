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

    /** Situational concept weights before game score, clock and field position. */
    private fun baseConceptWeights(down: Int, dist: Int, qbFast: Boolean): MutableMap<OffConcept, Double> {
        val w = mutableMapOf(
            OffConcept.INSIDE_RUN to 1.6, OffConcept.OUTSIDE_RUN to 1.1, OffConcept.QUICK_PASS to 1.2,
            OffConcept.MEDIUM_PASS to 1.0, OffConcept.DEEP_SHOT to 0.45, OffConcept.SCREEN to 0.35,
            OffConcept.PLAY_ACTION to 0.55, OffConcept.QB_OPTION to (if (qbFast) 0.5 else 0.15),
        )
        if (dist >= 8 && down >= 2) {
            w[OffConcept.INSIDE_RUN] = 0.35; w[OffConcept.OUTSIDE_RUN] = 0.3
            w[OffConcept.MEDIUM_PASS] = 1.8; w[OffConcept.DEEP_SHOT] = 0.9; w[OffConcept.SCREEN] = 0.6
        }
        if (dist <= 2) { w[OffConcept.INSIDE_RUN] = 2.6; w[OffConcept.QB_OPTION] = (w[OffConcept.QB_OPTION] ?: 0.2) + 0.4; w[OffConcept.DEEP_SHOT] = 0.3 }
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
        if (g.distance <= 1 && g.ballOn >= 40) return FourthDownChoice.GO
        if (g.distance <= 3 && g.ballOn in 55..70 && fgP < 0.5) return FourthDownChoice.GO
        if (fgP >= 0.45) return FourthDownChoice.FIELD_GOAL
        return FourthDownChoice.PUNT
    }

    fun goForTwo(diffAfterTd: Int, quarter: Int, clock: Int): Boolean {
        if (quarter < 4) return false
        return diffAfterTd in listOf(-2, -5, -10, 1, 5) && clock < 600
    }

    fun tempo(g: GameSim): Tempo {
        val diff = g.score(g.possession) - g.score(g.possession.other())
        val twoMin = (g.quarter == 2 || g.quarter == 4) && g.clock <= 150
        return when {
            twoMin && (diff <= 0 || g.quarter == 2) -> Tempo.HURRY
            g.quarter == 4 && diff < 0 && g.clock < 420 -> Tempo.HURRY
            g.quarter == 4 && diff <= -9 && diff >= -24 && g.clock < 720 -> Tempo.HURRY
            g.quarter == 4 && diff > 0 && g.clock < 480 -> Tempo.MILK
            g.quarter >= 3 && diff >= 17 -> Tempo.MILK
            g.quarter == 2 && diff >= 28 -> Tempo.MILK
            else -> Tempo.NORMAL
        }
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
            if (diff <= 0 && g.timeouts(offense) > 0 && aiOwns(offense)) return offense
            if (g.quarter == 4 && diff > 0 && diff <= 16 && g.timeouts(defense) > 0 && aiOwns(defense)) return defense
        }
        return null
    }
}
