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
    internal fun baseConceptWeights(down: Int, dist: Int, qbFast: Boolean): MutableMap<OffConcept, Double> {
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
        Halftime.applyOffStyle(team.offStyle, w)
        val twoMinute = (g.quarter == 2 || g.quarter == 4) && g.clock <= 120
        val driving = drivingForPoints(g)
        if ((late && diff < 0) || (twoMinute && driving) || (g.quarter == 2 && g.clock <= 90 && g.ballOn >= 35)) {
            // Two-minute drill: chunk throws to the sideline, almost no runs, a shot when time is short and the field long.
            val desperate = g.clock <= 40 && g.ballOn < 60
            w[OffConcept.INSIDE_RUN] = if (dist <= 2) 0.6 else 0.12; w[OffConcept.OUTSIDE_RUN] = 0.12; w[OffConcept.QB_OPTION] = 0.05
            w[OffConcept.QUICK_PASS] = 1.6; w[OffConcept.MEDIUM_PASS] = 2.6; w[OffConcept.SCREEN] = 0.2; w[OffConcept.PLAY_ACTION] = 0.15
            w[OffConcept.DEEP_SHOT] = if (desperate) 2.5 else 0.9
            // Last snap from just out of range: throw it up.
            if (g.clock <= 8 && g.ballOn >= 45 && g.fgProbability() < 0.2) { w.keys.forEach { w[it] = 0.02 }; w[OffConcept.DEEP_SHOT] = 1.0 }
        }
        // Backed up with the half (or a tied game) running out: run the ball, don't risk a turnover.
        val runOut = twoMinute && !driving && diff >= 0
        // Protecting a lead: run the ball and keep the clock moving. A big second-half lead means vanilla football.
        val protect = runOut || (late && diff > 0) || (g.quarter >= 3 && diff >= 17) || (g.quarter == 2 && diff >= 28 && !twoMinute)
        if (protect) {
            val big = diff >= 24 || late || runOut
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

    internal fun baseDefenseWeights(down: Int, dist: Int, blitzHappy: Boolean): MutableMap<DefCall, Double> {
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
        Halftime.applyDefStyle(team.defStyle, w)
        if (g.ballOn >= 95) { w.clear(); w[DefCall.GOAL_LINE] = 2.0; w[DefCall.MAN_PRESS] = 1.0; w[DefCall.BLITZ] = 0.6 }
        if (g.quarter >= 4 && g.clock < 120 && diff in 1..8) w[DefCall.PREVENT] = 2.0
        // Behind late while they milk the clock: sell out to stop the run and get the ball back.
        if (g.quarter == 4 && g.overtime == 0 && g.clock < 360 && diff < 0 && dist <= 6) {
            w[DefCall.RUN_STUFF] = (w[DefCall.RUN_STUFF] ?: 0.7) + 1.4; w[DefCall.BLITZ] = (w[DefCall.BLITZ] ?: 0.5) + 0.4
            w[DefCall.PREVENT] = 0.0
        }
        // End of the first half with them out of range: keep everything in front.
        if (g.quarter == 2 && g.clock <= 40 && g.ballOn < 60) {
            w[DefCall.TWO_DEEP] = (w[DefCall.TWO_DEEP] ?: 1.2) + 1.2; w[DefCall.PREVENT] = 0.5; w[DefCall.BLITZ] = 0.2
        }
        // Hail Mary coming: everybody deep.
        val needsTd = g.quarter == 2 || diff in 1..8
        if ((g.quarter == 2 || g.quarter == 4) && g.overtime == 0 && g.clock <= 10 && g.ballOn in 40..85 && needsTd && g.fgProbability() < 0.25) {
            w.clear(); w[DefCall.PREVENT] = 4.0; w[DefCall.TWO_DEEP] = 1.0
        }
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

    // ---------- the head coach's big decisions ----------

    /**
     * What a first down at [ballOn] (yards from the offense's own goal) is worth in points, on average, in
     * college football: about 1 point at your own 25, 2.8 at midfield, 4.2 at their 30 and 6 at their 1.
     */
    fun expectedPoints(ballOn: Int): Double {
        val x = ballOn.coerceIn(1, 99)
        return if (x <= 70) -0.6 + 0.068 * x else 4.16 + 0.06 * (x - 70)
    }

    /** What the other team's drive after a kickoff is worth (they usually start near their 25). */
    private const val AFTER_KICKOFF = 1.1

    /** [AFTER_KICKOFF] under this game's rules: a touchback moved farther out makes the other team's drive worth more. */
    private fun afterKickoff(g: GameSim): Double =
        if (g.rules.kickoffTouchback == GameRules.REAL_2026.kickoffTouchback) AFTER_KICKOFF else expectedPoints(g.rules.kickoffTouchback)

    /** Chance to pick up a 4th and [dist] here: real college rates (about 70% on 4th and 1, 30% on 4th and 10), then the matchup. */
    fun conversionChance(g: GameSim, dist: Int = g.distance): Double {
        val base = if (dist <= 7) 0.70 - 0.05 * (dist - 1) else 0.40 - 0.035 * (dist - 7)
        val edge = (g.offenseTeam.offenseRating - g.defenseTeam.defenseRating) / 100.0 * 0.8
        // The field shrinks near the goal line: less room to get open.
        val tight = if (g.ballOn >= 75 && dist >= 3) 0.04 else 0.0
        return (base + edge - tight).coerceIn(0.08, 0.9)
    }

    /**
     * How bold this head coach is on 4th down, from -0.35 (old-school punter) to +0.35 (analytics gambler).
     * Every school's coach has his own fixed style; better play callers trust their offense a little more.
     */
    fun aggressiveness(team: GameTeam): Double {
        // The head coach's own habit (see RivalCoaches), or the school's fixed style when he has none.
        val style = team.style.boldness ?: ((((team.info.id.hashCode() ushr 3) % 1000) / 1000.0 - 0.5) * 0.5)
        return style + (team.offenseCoach - 60) / 100.0 * 0.25 + Halftime.styleAggressiveness(team.offStyle)
    }

    /** Where the other team should start after our punt from [ballOn]: about 36 yards net, pinned inside the 20 from near midfield. */
    private fun puntStart(ballOn: Int): Int = maxOf(100 - ballOn - 36, if (ballOn >= 62) 18 else 12)

    /** Expected points of each 4th-down choice: go, kick the field goal, punt. */
    class FourthDownValues(val go: Double, val fieldGoal: Double, val punt: Double, val convert: Double)

    fun fourthDownValues(g: GameSim): FourthDownValues {
        val dist = g.distance
        val p = conversionChance(g, dist)
        val success = if (g.ballOn + dist >= 100) 7.0 - afterKickoff(g) else expectedPoints((g.ballOn + dist + 2).coerceAtMost(99))
        val go = p * success - (1 - p) * expectedPoints(100 - g.ballOn)
        val fgP = g.fgProbability()
        val fg = fgP * (3.0 - afterKickoff(g)) - (1 - fgP) * expectedPoints((100 - (g.ballOn - 7)).coerceAtLeast(20))
        val punt = -expectedPoints(puntStart(g.ballOn))
        return FourthDownValues(go, fg, punt, p)
    }

    /**
     * The computer head coach on 4th down, like a real one: weigh what each choice is worth in points (field
     * position, distance, kicker, the matchup), lean conservative the way real coaches do (more so in his own
     * territory or protecting a lead), then let the scoreboard and the clock overrule it late in the game.
     */
    fun fourthDown(g: GameSim): FourthDownChoice {
        val fgP = g.fgProbability()
        val diff = g.score(g.possession) - g.score(g.possession.other())
        val dist = g.distance
        val q = g.quarter
        val clock = g.clock
        if (g.overtime > 0) return overtimeFourth(g, diff, fgP)
        // Last snap of a half: points if the kick has a chance, otherwise a heave beats a punt near midfield.
        if ((q == 2 || q == 4) && clock <= 12) {
            val heave = if (g.ballOn >= 50) FourthDownChoice.GO else FourthDownChoice.PUNT
            return when {
                q == 2 || diff == 0 -> if (fgP >= 0.2) FourthDownChoice.FIELD_GOAL else heave
                diff < 0 -> if (diff >= -3 && fgP >= 0.2) FourthDownChoice.FIELD_GOAL else FourthDownChoice.GO
                else -> if (fgP >= 0.5) FourthDownChoice.FIELD_GOAL else FourthDownChoice.PUNT
            }
        }
        // Time to punt, stop them and still get the ball back: about 2:30 with three timeouts.
        val needBack = 150 + 35 * (3 - g.timeouts(g.possession).coerceIn(0, 3))
        if (q == 4 && diff < 0) {
            if (diff >= -3) {
                // A field goal ties or wins: kick a makeable one, unless it's 4th and goal at the 1 with time to spare.
                val goalLineGamble = dist <= 1 && g.ballOn >= 97 && clock > 90
                if (!goalLineGamble && fgP >= (if (clock <= 120) 0.3 else 0.55)) return FourthDownChoice.FIELD_GOAL
            }
            if (clock <= needBack) return FourthDownChoice.GO
            if (diff <= -9 && clock <= needBack + 120 && (g.ballOn >= 30 || dist <= 4)) {
                // Two scores down: a kick that makes it a one-score game is worth taking, otherwise keep the ball.
                return if (diff >= -11 && fgP >= 0.6 && dist >= 4) FourthDownChoice.FIELD_GOAL else FourthDownChoice.GO
            }
            if (diff in -8..-4 && clock <= needBack + 60) return FourthDownChoice.GO
            if (diff < -16 && clock <= 480 && (g.ballOn >= 45 || clock <= 300)) return FourthDownChoice.GO
        }
        if (q == 4 && diff == 0 && clock <= 120 && fgP >= 0.35) return FourthDownChoice.FIELD_GOAL
        val v = fourthDownValues(g)
        // Real coaches go for it less than the math says, most of all backed up in their own end.
        // Longer yardage scares them more than the math says, and a near-sure field goal is hard to pass up.
        var margin = 0.6 + 0.12 * (dist - 1) + maxOf(0, 50 - g.ballOn) * 0.08 - aggressiveness(g.offenseTeam)
        if (fgP >= 0.75) margin += 0.6 else if (fgP >= 0.55) margin += 0.35
        if (q == 4 && diff > 0 && clock <= 360) margin += 0.6 // protect the lead: make them go the length of the field
        if (q >= 3 && diff <= -9) margin -= if (q == 4) 0.6 else 0.3 // chasing: more aggressive
        if (q >= 3 && diff >= 17) margin += 0.4 // way ahead: no need to gamble
        margin = margin.coerceAtLeast(0.15)
        if (dist >= 15 && !(q == 4 && diff < 0)) margin += 1.0
        val kick = if (v.fieldGoal >= v.punt && fgP >= 0.25) FourthDownChoice.FIELD_GOAL else FourthDownChoice.PUNT
        val kickValue = if (kick == FourthDownChoice.FIELD_GOAL) v.fieldGoal else v.punt
        // Leading late: points that make it a two-score game beat a coin flip on 4th down.
        if (q == 4 && diff > 0 && clock <= 360 && fgP >= 0.5 && diff + 3 >= 9 && diff < 9) return FourthDownChoice.FIELD_GOAL
        return if (v.go - margin > kickValue) FourthDownChoice.GO else kick
    }

    private fun overtimeFourth(g: GameSim, diff: Int, fgP: Double): FourthDownChoice {
        val dist = g.distance
        return when {
            // Answering: a field goal ties (down 3) or wins (tied); down more than 3 the drive must score a touchdown.
            g.otAnswering && diff == 0 -> if (fgP >= 0.25) FourthDownChoice.FIELD_GOAL else FourthDownChoice.GO
            g.otAnswering && diff == -3 -> if (fgP >= 0.35 && !(dist <= 1 && g.ballOn >= 97)) FourthDownChoice.FIELD_GOAL else FourthDownChoice.GO
            diff < 0 -> FourthDownChoice.GO
            // Going first: take the points unless it's 4th and goal from right there.
            dist <= 1 && g.ballOn >= 95 -> FourthDownChoice.GO
            fgP >= 0.45 -> FourthDownChoice.FIELD_GOAL
            else -> FourthDownChoice.GO // nobody punts in overtime
        }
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
        if (!twoPoint && !desperation) p *= team.style.trickiness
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
        p *= (0.6 + g.offenseTeam.offenseCoach / 100.0) * g.offenseTeam.style.trickiness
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

    /**
     * The two-point chart real coaches carry. [g] is lined up for the try, so the score already includes the
     * touchdown. Down 2: tie it. Down 5: make it a field goal game. Down 8: the analytics call (make it, and the next
     * touchdown and kick wins; miss, and a touchdown and two still ties). Down 10, 13 or 16: save a possession. Up 1,
     * 5, 12 or 15: stretch the lead to a field goal, a touchdown, two or three scores. Everyone uses it in the second
     * half; bold coaches also go when down 2 or 5 or up 1 in the first half. Down 1 in the last minute: kick and tie.
     * In overtime only a try that ties the game is worth it, until the rules force two.
     * Real FBS teams went for two about 0.25 times a game in regulation in 2024 (416 tries).
     */
    fun goForTwo(g: GameSim): Boolean {
        val diff = g.score(g.possession) - g.score(g.possession.other())
        if (g.overtime > 0) return diff == -2
        if (diff !in TWO_POINT_BEHIND && diff !in TWO_POINT_AHEAD) return false
        val bold = aggressiveness(g.team(g.possession))
        return when (g.quarter) {
            3, 4 -> true
            else -> bold >= TWO_EARLY_BOLDNESS && diff in TWO_POINT_EARLY
        }
    }

    private val TWO_POINT_BEHIND = setOf(-2, -5, -8, -10, -13, -16)
    private val TWO_POINT_AHEAD = setOf(1, 5, 12, 15)
    /** Before the second half, only the tries that are right whatever happens next. */
    private val TWO_POINT_EARLY = setOf(-2, -5, 1)
    /** How bold (see [aggressiveness]) a coach must be to use the early chart in the first half. */
    private const val TWO_EARLY_BOLDNESS = 0.1

    /**
     * Should the offense try to score before the half (or at the end of a tied game)? Only with enough clock
     * for the field it has to cover; backed up with little time, a smart coach runs out the clock.
     */
    fun drivingForPoints(g: GameSim): Boolean {
        val diff = g.score(g.possession) - g.score(g.possession.other())
        if (g.quarter == 4 && diff < 0) return true
        if (g.quarter == 4 && diff > 0) return false
        if (g.quarter != 2 && g.quarter != 4) return false
        return g.ballOn + g.clock * 0.6 + g.timeouts(g.possession) * 8 >= 75
    }

    fun tempo(g: GameSim): Tempo {
        val diff = g.score(g.possession) - g.score(g.possession.other())
        val q = g.quarter
        val twoMin = (q == 2 || q == 4) && g.clock <= 150
        return when {
            playingForKick(g) -> Tempo.MILK
            g.overtime > 0 -> Tempo.NORMAL
            twoMin && (q == 2 || diff <= 0) -> if (drivingForPoints(g)) Tempo.HURRY else Tempo.MILK
            q == 4 && diff < 0 && g.clock < 420 -> Tempo.HURRY
            q == 4 && diff <= -9 && diff >= -24 && g.clock < 720 -> Tempo.HURRY
            q == 4 && diff > 0 && g.clock < 480 -> Tempo.MILK
            q >= 3 && diff >= 17 -> Tempo.MILK
            q == 2 && diff >= 28 -> Tempo.MILK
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

    /**
     * Computer-controlled timeouts late in halves, the way real coaches use them: the offense stops the clock
     * on a drive that needs points (holding the last one for the field goal unit when a kick would do), and a
     * defense that's behind late stops the clock so it can get the ball back. Before the half, a defense calls
     * timeouts to force a backed-up offense to punt with time left. Leaders never waste them.
     */
    fun maybeTimeout(g: GameSim): TeamSide? {
        if (!g.clockRunning || g.overtime > 0) return null
        val q = g.quarter
        if (q != 2 && q != 4) return null
        val offense = g.possession
        val defense = offense.other()
        val diff = g.score(offense) - g.score(defense)
        val clock = g.clock
        fun aiOwns(side: TeamSide) = g.aiOwnsTimeouts(side)
        val offTo = g.timeouts(offense)
        if (offTo > 0 && aiOwns(offense) && drivingForPoints(g) && !playingForKick(g)) {
            val window = if (q == 4 && diff <= -9) 150 else 90
            // Keep the last one for the field goal team when a kick is all this drive needs.
            val kickWouldDo = q == 2 || diff in -3..0
            val holdLast = offTo == 1 && kickWouldDo && clock > 30
            if (clock <= window && !holdLast) return offense
        }
        val defTo = g.timeouts(defense)
        if (defTo > 0 && aiOwns(defense)) {
            if (q == 4 && diff in 1..16) {
                // Behind late: stop the clock after their plays so there's time left for our own drive.
                val start = 110 + 40 * defTo + (if (diff >= 9) 60 else 0)
                if (clock <= start) return defense
            }
            if (q == 2 && clock in 31..75 && g.down >= 2 && g.ballOn <= 35 && !drivingForPoints(g)) return defense
        }
        return null
    }

    /**
     * A coordinator asked the computer head coach for a timeout. He agrees unless it hurts the team: he keeps the
     * last second-half timeout for the final two minutes, and he won't stop the clock for an opponent that's behind
     * late in the game. Returns his reason for saying no, or null when he agrees.
     */
    fun refuseTimeout(g: GameSim, side: TeamSide): String? {
        if (g.overtime > 0) return null
        val q = g.quarter
        val lead = g.score(side) - g.score(side.other())
        val theirBall = g.possession != side
        if (q == 4 && g.clock <= 300 && lead > 0 && theirBall && g.clockRunning) return "No. The clock is our friend, let it run."
        if (q >= 3 && g.timeouts(side) == 1 && !(q == 4 && g.clock <= 120)) return "No. We're saving our last one for the end."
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
     * What the offense's ball carriers do at the sideline: get out of bounds when behind (or tied) in the last two
     * minutes of a half, or driving for points before halftime; stay in bounds to keep the clock running when
     * ahead in the last five minutes of the game. [Sideline.AUTO] (neither) otherwise.
     */
    fun sideline(g: GameSim): Sideline {
        if (g.overtime > 0) return Sideline.AUTO
        val diff = g.score(g.possession) - g.score(g.possession.other())
        val twoMin = (g.quarter == 2 || g.quarter == 4) && g.clock <= GameSim.TWO_MINUTE_MARK
        return when {
            twoMin && (diff <= 0 || (g.quarter == 2 && drivingForPoints(g))) -> Sideline.GET_OUT
            g.quarter == 4 && diff > 0 && g.clock <= 300 -> Sideline.STAY_IN
            else -> Sideline.AUTO
        }
    }

    /**
     * Does a computer offense use a hard count on this snap? Now and then on any down, more on 3rd or 4th and short,
     * and more with a smart quarterback. Never when it's loud enough that the road offense has gone to a silent count.
     */
    fun wantsHardCount(g: GameSim, rng: Random): Boolean {
        if (g.crowdNoise() >= 0.45) return false
        val base = if (g.down >= 3 && g.distance <= 2) 0.3 else 0.05
        return rng.nextDouble() < base * HardCount.qbFactor(g.offenseTeam.qb)
    }

    /**
     * 4th and short, and the computer head coach plans to kick: sometimes line up first and try to draw the defense
     * offside with a hard count. Before a punt it takes the delay if nobody bites (backing up 5 yards hardly hurts a
     * punt); before a field goal it uses a timeout instead, when it has timeouts to spare.
     */
    fun hardCountBluff(g: GameSim, choice: FourthDownChoice, rng: Random): HardCountThen? {
        if (g.down != 4 || g.distance > 2 || g.overtime > 0 || g.crowdNoise() >= 0.45) return null
        val diff = g.score(g.possession) - g.score(g.possession.other())
        val lateHalf = (g.quarter == 2 || g.quarter == 4) && g.clock <= 120
        return when (choice) {
            FourthDownChoice.PUNT -> if (g.ballOn in 30..65 && !(g.quarter == 4 && diff < 0) && rng.nextDouble() < 0.35) HardCountThen.DELAY else null
            FourthDownChoice.FIELD_GOAL -> if (!lateHalf && g.aiOwnsTimeouts(g.possession) && g.timeouts(g.possession) >= 2 &&
                g.fgDistance() <= 45 && rng.nextDouble() < 0.2) HardCountThen.TIMEOUT else null
            else -> null
        }
    }

    /** A computer offense about to spike sometimes fakes it and throws instead: rarely, and only once a game. */
    fun wantsFakeSpike(g: GameSim, seen: Int, rng: kotlin.random.Random): Boolean =
        seen == 0 && g.down == 1 && rng.nextDouble() < 0.12

    /**
     * Ahead in the 4th quarter and punting from near midfield with the clock running: take a delay of game on
     * purpose. It runs off the play clock and backs the punter up 5 yards, so the punt is less likely to reach
     * the end zone for a touchback.
     */
    fun delayBeforePunt(g: GameSim): Boolean {
        if (g.overtime > 0 || g.quarter != 4 || !g.clockRunning || g.down != 4) return false
        val diff = g.score(g.possession) - g.score(g.possession.other())
        return diff > 0 && g.ballOn in 45..70 && g.clock > 30
    }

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
