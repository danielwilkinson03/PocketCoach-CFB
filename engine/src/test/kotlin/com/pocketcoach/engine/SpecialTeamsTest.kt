package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.GameEvent
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.GameStart
import com.pocketcoach.engine.sim.KickSide
import com.pocketcoach.engine.sim.KickoffChoice
import com.pocketcoach.engine.sim.PatChoice
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayKind
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.ReturnCall
import com.pocketcoach.engine.sim.SpecialTeams
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import com.pocketcoach.engine.sim.Tempo
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpecialTeamsTest {
    private val pack = DataPackLoader.load()

    private fun game(seed: Long, mode: PlayMode = PlayMode.QUICK_SIM, hc: Boolean = true, homeId: String? = null, awayId: String? = null, start: GameStart? = null): GameSim {
        val rng = Random(seed)
        val h = homeId?.let { id -> pack.teams.first { it.id == id } } ?: pack.teams[rng.nextInt(pack.teams.size)]
        var a = awayId?.let { id -> pack.teams.first { it.id == id } } ?: pack.teams[rng.nextInt(pack.teams.size)]
        while (a.id == h.id) a = pack.teams[rng.nextInt(pack.teams.size)]
        val home = TeamFactory.aiTeam(h, 1L + seed, 2026, idBase = 100_000)
        val away = TeamFactory.aiTeam(a, 2L + seed, 2026, idBase = 200_000)
        return GameSim(GameSetup(home, away, TeamSide.HOME, hc, hc, hc, mode, seed, start = start))
    }

    /** Punting and returns across hundreds of computer games land on real FBS numbers. */
    @Test
    fun puntsAndReturnsMatchRealCollegeFootball() {
        var punts = 0; var blocked = 0; var returned = 0; var retYds = 0; var retTd = 0; var net = 0; var netN = 0
        var kickReturns = 0; var krSpot = 0; var krTd = 0; var teamGames = 0
        repeat(400) { i ->
            val g = game(9000L + i)
            g.simToEnd()
            teamGames += 2
            for ((idx, p) in g.plays.withIndex()) {
                if (p.kind == PlayKind.PUNT) {
                    punts++
                    if (p.text.contains("BLOCKED")) { blocked++; continue }
                    if (p.text.contains("punt", ignoreCase = true) && (p.text.contains(" returns it ") || p.text.contains("ALL THE WAY"))) {
                        returned++
                        Regex("returns it (-?\\d+) yards").find(p.text)?.let { retYds += it.groupValues[1].toInt() }
                        if (GameEvent.TOUCHDOWN in p.events) { retTd++; retYds += 100 - (100 - p.ballOn - 40).coerceAtLeast(0) }
                    }
                    val next = g.drives.getOrNull(p.drive + 1)
                    if (next != null && next.team != p.offense && GameEvent.TOUCHDOWN !in p.events && GameEvent.TURNOVER !in p.events) {
                        net += (100 - p.ballOn) - next.startBallOn; netN++
                    }
                }
                if (p.kind == PlayKind.KICKOFF && (p.text.contains("returns it") || p.text.contains("ALL THE WAY"))) {
                    kickReturns++
                    val nextPlay = g.plays.getOrNull(idx + 1)
                    if (GameEvent.TOUCHDOWN in p.events) krTd++ else if (nextPlay != null) krSpot += nextPlay.ballOn
                }
            }
        }
        val perGame = punts.toDouble() / teamGames
        val blockRate = blocked.toDouble() / punts
        val returnShare = returned.toDouble() / punts
        val avgNet = net.toDouble() / netN
        val krAvg = krSpot.toDouble() / (kickReturns - krTd).coerceAtLeast(1)
        println("punts/game %.2f, blocked %.2f%%, returned %.0f%%, return TDs %d of %d, net %.1f, kick returns %d to the %.1f, KR TDs %d"
            .format(perGame, blockRate * 100, returnShare * 100, retTd, returned, avgNet, kickReturns, krAvg, krTd))
        assertTrue(perGame in 3.3..4.9, "punts per game $perGame")
        assertTrue(blockRate in 0.002..0.03, "block rate $blockRate")
        assertTrue(returnShare in 0.25..0.55, "returned share $returnShare")
        assertTrue(avgNet in 34.0..43.0, "net punt $avgNet")
        assertTrue(retTd.toDouble() / returned < 0.04, "punt return TDs $retTd of $returned")
        assertTrue(krAvg in 21.0..31.0, "kick return spot $krAvg")
    }

    /** Guessing the kick's side gets a longer return than guessing wrong. */
    @Test
    fun returnSideMatters() {
        assertTrue(SpecialTeams.directionYards(ReturnCall.RETURN_LEFT, KickSide.LEFT) > SpecialTeams.directionYards(ReturnCall.RETURN_LEFT, KickSide.RIGHT))
        assertTrue(SpecialTeams.bigReturnFactor(ReturnCall.RETURN_RIGHT, KickSide.RIGHT) > SpecialTeams.bigReturnFactor(ReturnCall.RETURN_RIGHT, KickSide.LEFT))
        // A block rush gets far more blocks than a normal return.
        val punter = game(1L).setup.home.punter
        assertTrue(SpecialTeams.blockChance(ReturnCall.BLOCK, punter) > 5 * SpecialTeams.blockChance(ReturnCall.RETURN_MIDDLE, punter))
    }

    /** A pooch punt from their 40 pins them deeper than a full punt, which mostly sails into the end zone. */
    @Test
    fun poochPuntPinsThemDeep() {
        fun avgStart(choice: FourthDownChoice): Double {
            var sum = 0; var n = 0
            repeat(300) { i ->
                val g = game(4000L + i, PlayMode.FULL, start = GameStart(1, 600, 0, 0, TeamSide.HOME, 60, down = 4, distance = 8))
                val p = g.pending()
                if (p !is Pending.FourthDown) return@repeat
                g.decideFourth(choice)
                if (g.possession == TeamSide.AWAY && !g.isOver) { sum += g.ballOn; n++ }
            }
            return sum.toDouble() / n
        }
        val normal = avgStart(FourthDownChoice.PUNT)
        val pooch = avgStart(FourthDownChoice.POOCH_PUNT)
        val coffin = avgStart(FourthDownChoice.COFFIN_CORNER)
        println("from their 40: normal punt -> their %.1f, pooch -> %.1f, coffin corner -> %.1f".format(normal, pooch, coffin))
        assertTrue(pooch < normal - 3, "pooch $pooch vs normal $normal")
        assertTrue(coffin < normal - 1.5, "coffin $coffin vs normal $normal")
    }

    /** The head coach gets the return call and the icing question, and both replay exactly from the saved inputs. */
    @Test
    fun headCoachCallsReturnsAndIcesTheKickerAndItReplays() {
        var puntCalls = 0; var kickCalls = 0; var ices = 0
        repeat(12) { i ->
            val g = game(700L + i, PlayMode.FULL)
            val rng = Random(i)
            var steps = 0
            while (!g.isOver && steps++ < 5000) {
                when (val p = g.pending()) {
                    is Pending.OffenseCall -> g.submitOffense("inside_zone", false, Tempo.NORMAL, 10)
                    is Pending.DefenseCall -> g.submitDefense("c3_sky", 10)
                    is Pending.FourthDown -> g.decideFourth(FourthDownChoice.entries.filter { !it.isFake && it != FourthDownChoice.GO }.random(rng))
                    is Pending.Pat -> g.decidePat(PatChoice.KICK)
                    is Pending.Kickoff -> g.decideKickoff(KickoffChoice.DEEP)
                    is Pending.PuntReturn -> { puntCalls++; g.decideReturn(ReturnCall.forPunt.random(rng)) }
                    is Pending.KickReturn -> { kickCalls++; g.decideReturn(ReturnCall.forKickoff.random(rng)) }
                    is Pending.IceKicker -> { ices++; g.decideIce(rng.nextBoolean()) }
                    else -> g.simNext(false)
                }
            }
            assertTrue(g.isOver)
            val again = GameSim.replay(g.setup, g.actions)
            assertEquals(g.log, again.log, "replay of game $i")
            assertEquals(g.homeScore to g.awayScore, again.homeScore to again.awayScore)
        }
        println("punt return calls $puntCalls, kick return calls $kickCalls, icing questions $ices")
        assertTrue(puntCalls > 12, "punt return calls $puntCalls")
        assertTrue(kickCalls > 12, "kick return calls $kickCalls")
    }

    /** With a game-winning kick coming at the end of a tie game, the head coach is asked about icing; a wrong-type answer is ignored. */
    @Test
    fun icingQuestionComesUpForABigKick() {
        var asked = 0
        repeat(40) { i ->
            // The away team (computer) has the ball at the user's 25, 4th and 9, tied with 0:30 left.
            val g = game(300L + i, PlayMode.FULL, start = GameStart(4, 30, 21, 21, TeamSide.AWAY, 75, down = 4, distance = 9))
            val p = g.pending()
            if (p is Pending.IceKicker) {
                asked++
                assertTrue(g.decideReturn(ReturnCall.FAIR_CATCH).ignored)
                val before = g.timeouts(TeamSide.HOME)
                val out = g.decideIce(true)
                assertTrue(out.text.contains("ice the kicker"), out.text)
                assertEquals(before - 1, g.timeouts(TeamSide.HOME))
            }
        }
        assertTrue(asked > 20, "asked $asked of 40")
    }

    /** A surprise onside kick (no hands team out) works about half the time, like real ones. */
    @Test
    fun surpriseOnsideWorksAboutHalfTheTime() {
        var tries = 0; var recovered = 0
        repeat(400) { i ->
            val g = game(5000L + i, PlayMode.FULL)
            if (g.pending() !is Pending.Kickoff) return@repeat
            tries++
            g.decideKickoff(KickoffChoice.ONSIDE)
            if (g.possession == TeamSide.HOME) recovered++
        }
        println("surprise onside recovered $recovered of $tries")
        assertTrue(recovered.toDouble() / tries in 0.35..0.65, "surprise onside recoveries $recovered of $tries")
    }

    /** Receiving the opening kickoff, the head coach picks the return; a fair catch puts the ball at the 25 or better. */
    @Test
    fun kickReturnCallComesUpAndFairCatchIsTheTwentyFive() {
        repeat(30) { i ->
            val rng = Random(70L + i)
            val h = pack.teams[rng.nextInt(pack.teams.size)]
            var a = pack.teams[rng.nextInt(pack.teams.size)]
            while (a.id == h.id) a = pack.teams[rng.nextInt(pack.teams.size)]
            val g = GameSim(GameSetup(TeamFactory.aiTeam(h, 1L, 2026, idBase = 100_000), TeamFactory.aiTeam(a, 2L, 2026, idBase = 200_000),
                TeamSide.AWAY, true, true, true, PlayMode.FULL, 70L + i))
            val p = g.pending()
            assertTrue(p is Pending.KickReturn, "pending $p")
            assertTrue(g.decideReturn(ReturnCall.BLOCK).ignored, "a punt block is not a kickoff call")
            g.decideReturn(ReturnCall.FAIR_CATCH)
            assertEquals(TeamSide.AWAY, g.possession)
            if (!g.plays.last().text.contains("ONSIDE", ignoreCase = true)) assertTrue(g.ballOn >= 25 || g.plays.last().text.contains("quib"), g.plays.last().text)
        }
    }
}
