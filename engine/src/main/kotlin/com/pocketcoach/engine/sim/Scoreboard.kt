package com.pocketcoach.engine.sim

/**
 * What the game screen's score bar shows, frozen at one moment. The screen takes one just before each snap and keeps
 * showing it while the play animates, so the down and distance, ball spot, score, clock, timeouts and possession
 * don't give the result away before the dots finish moving. Display only: never changes a game.
 */
data class Scoreboard(
    val awayScore: Int,
    val homeScore: Int,
    val possession: TeamSide,
    val awayTimeouts: Int,
    val homeTimeouts: Int,
    val period: String,
    val situation: String,
    val clock: Int,
    val quarter: Int,
    val overtime: Int,
)

/** The score bar as it stands right now; [shownClock] is the clock the screen is showing (it ticks between snaps). */
fun GameSim.scoreboard(shownClock: Int = clock): Scoreboard = Scoreboard(
    awayScore = awayScore,
    homeScore = homeScore,
    possession = possession,
    awayTimeouts = awayTimeouts,
    homeTimeouts = homeTimeouts,
    period = periodText(),
    situation = situationText(),
    clock = shownClock,
    quarter = quarter,
    overtime = overtime,
)
