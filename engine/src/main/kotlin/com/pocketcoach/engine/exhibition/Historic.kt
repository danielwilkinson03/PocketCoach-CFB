package com.pocketcoach.engine.exhibition

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.data.RosterGen
import com.pocketcoach.engine.model.DataPack
import com.pocketcoach.engine.model.PackPlayer
import com.pocketcoach.engine.model.TeamInfo
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameStart
import com.pocketcoach.engine.sim.GameTeam
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The real situation at the start of a historic moment. [possession] is a team id; [ballOn] is from that team's own goal. */
@Serializable
data class HistoricStart(
    val quarter: Int,
    val clock: Int,
    val homeScore: Int,
    val awayScore: Int,
    val possession: String,
    val ballOn: Int,
    val down: Int = 1,
    val distance: Int = 10,
    val homeTimeouts: Int = 3,
    val awayTimeouts: Int = 3,
    val overtime: Boolean = false,
    val otSecond: Boolean = false,
)

/** A player who really played in the game. [pos] is an ESPN-style position; [star] lifts a named star's rating. */
@Serializable
data class HistoricPlayer(val f: String, val l: String, val pos: String, val no: String = "", val star: Int = 0)

@Serializable
data class RealPlay(val clock: String = "", val period: Int = 4, val text: String)

/** What really happened from the moment on, from ESPN's play-by-play. */
@Serializable
data class RealOutcome(
    val plays: List<RealPlay> = emptyList(),
    val finalHome: Int,
    val finalAway: Int,
    val drive: String = "",
    val result: String = "",
)

/** One famous game, built by tools/datapack/build_historic.py into datapack/historic.json. */
@Serializable
data class HistoricGame(
    val id: String,
    val title: String,
    val blurb: String,
    val season: Int,
    val date: String = "",
    val venue: String = "",
    val neutral: Boolean = false,
    val homeId: String,
    val awayId: String,
    val userId: String,
    /** Each team's overall that season. */
    val ratings: Map<String, Int> = emptyMap(),
    val start: HistoricStart,
    val players: Map<String, List<HistoricPlayer>> = emptyMap(),
    val real: RealOutcome,
) {
    val opponentId get() = if (userId == homeId) awayId else homeId
    /** "Jan 4, 2006"-style date, or the season. */
    val dateText: String get() {
        val parts = date.split("-")
        if (parts.size != 3) return "${season} season"
        val month = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec").getOrNull(parts[1].toInt() - 1) ?: ""
        return "$month ${parts[2].toInt()}, ${parts[0]}"
    }
    /** Did the user's team win in real life? */
    val userWonForReal: Boolean get() = if (userId == homeId) real.finalHome > real.finalAway else real.finalAway > real.finalHome
    val realScoreText: String get() = "${real.finalAway}-${real.finalHome}"
}

@Serializable
data class HistoricPack(val note: String = "", val games: List<HistoricGame> = emptyList())

/**
 * Historic Moments: start from the exact situation of a famous real game with the players who were on the
 * field, then see what really happened. All game data lives in the data pack (datapack/historic.json).
 */
object Historic {
    private val json = Json { ignoreUnknownKeys = true }

    val games: List<HistoricGame> by lazy {
        val text = DataPackLoader::class.java.classLoader!!.getResourceAsStream("datapack/historic.json")?.bufferedReader()?.use { it.readText() }
        text?.let { json.decodeFromString(HistoricPack.serializer(), it).games } ?: emptyList()
    }

    fun game(id: String?): HistoricGame? = games.firstOrNull { it.id == id }

    /** Today's moment: everyone gets the same one each day, cycling through the list. [epochDay] = days since 1970-01-01. */
    fun daily(epochDay: Long): HistoricGame? = if (games.isEmpty()) null else games[Math.floorMod(epochDay * 7 + 3, games.size.toLong()).toInt()]

    /** The team as it was that season: real players who played, the rest of the depth chart filled in around them. */
    fun team(pack: DataPack, g: HistoricGame, teamId: String, seed: Long, idBase: Int): GameTeam {
        val info: TeamInfo = pack.teams.first { it.id == teamId }
        val rating = g.ratings[teamId] ?: info.overall
        val real = g.players[teamId].orEmpty()
        // Real players are listed as seniors so they start ahead of the filled-in depth.
        val entries = real.map { PackPlayer(f = it.f, l = it.l, pos = it.pos, yr = "SR", no = it.no) }
        val teamSeed = seed xor teamId.hashCode().toLong()
        var players = RosterGen.fromReal(entries, rating, rating, info.state, teamSeed, idBase)
        // Named stars get their own rating.
        players = players.map { p ->
            val star = real.firstOrNull { it.f == p.firstName && it.l == p.lastName && it.star > 0 }
            if (star != null) RosterGen.rerate(p, star.star - 1, teamSeed + p.id) else p
        }
        return GameTeam(
            info = info,
            players = players,
            depth = realFirstDepth(players, real),
            offenseCoach = (rating - 10).coerceIn(50, 92),
            defenseCoach = (rating - 10).coerceIn(50, 92),
            defTendencies = TeamFactory.defTendencies(teamSeed),
            offTendencies = TeamFactory.offTendencies(teamSeed),
        )
    }

    /** Depth chart with the players who really played ahead of the filled-in ones, best first within each. */
    private fun realFirstDepth(players: List<com.pocketcoach.engine.model.Player>, real: List<HistoricPlayer>): Map<com.pocketcoach.engine.model.Position, List<Int>> {
        val names = real.map { it.f to it.l }.toSet()
        return com.pocketcoach.engine.model.Position.entries.associateWith { pos ->
            players.filter { it.position == pos }
                .sortedWith(compareByDescending<com.pocketcoach.engine.model.Player> { (it.firstName to it.lastName) in names }.thenByDescending { it.overall })
                .map { it.id }
        }
    }

    fun start(g: HistoricGame): GameStart {
        val s = g.start
        return GameStart(
            quarter = s.quarter, clock = s.clock, homeScore = s.homeScore, awayScore = s.awayScore,
            possession = if (s.possession == g.homeId) TeamSide.HOME else TeamSide.AWAY,
            ballOn = s.ballOn, down = s.down, distance = s.distance,
            homeTimeouts = s.homeTimeouts, awayTimeouts = s.awayTimeouts, overtime = s.overtime, otSecond = s.otSecond,
        )
    }

    fun setup(pack: DataPack, g: HistoricGame, seed: Long): GameSetup {
        val home = team(pack, g, g.homeId, seed, 600_000)
        val away = team(pack, g, g.awayId, seed, 700_000)
        val userRating = g.ratings[g.userId] ?: 80
        return GameSetup(
            home = home,
            away = away,
            userSide = if (g.userId == g.homeId) TeamSide.HOME else TeamSide.AWAY,
            userCallsOffense = true,
            userCallsDefense = true,
            userBigDecisions = true,
            mode = PlayMode.FULL,
            seed = seed,
            neutralSite = g.neutral,
            adviceQuality = (userRating - 15).coerceIn(50, 85),
            start = start(g),
            scouting = true,
        )
    }

    /** What the user faces, in plain words: "Down 5, 2:13 left in the 4th, ball at your 44, 1st and 10." */
    fun situationText(g: HistoricGame, pack: DataPack): String {
        val s = g.start
        val us = if (g.userId == g.homeId) s.homeScore else s.awayScore
        val them = if (g.userId == g.homeId) s.awayScore else s.homeScore
        val score = when {
            us > them -> "Up ${us - them}"
            us < them -> "Down ${them - us}"
            else -> "Tied $us-$us"
        }
        val clock = if (s.overtime) "in overtime" else "${com.pocketcoach.engine.sim.GameSim.fmtClock(s.clock)} left in the ${quarterName(s.quarter)}"
        val userBall = s.possession == g.userId
        val spot = when {
            s.ballOn == 50 -> "at midfield"
            userBall && s.ballOn < 50 -> "at your ${s.ballOn}"
            userBall -> "at their ${100 - s.ballOn}"
            s.ballOn < 50 -> "at their own ${s.ballOn}"
            else -> "at your ${100 - s.ballOn}"
        }
        val downText = "${listOf("1st", "2nd", "3rd", "4th")[s.down - 1]} and ${if (s.ballOn + s.distance >= 100) "goal" else s.distance}"
        val who = if (userBall) "You have the ball" else "${pack.teams.firstOrNull { it.id == g.opponentId }?.school ?: "The other team"} has the ball"
        return "$score, $clock. $who $spot, $downText."
    }

    private fun quarterName(q: Int) = when (q) { 1 -> "1st"; 2 -> "2nd"; 3 -> "3rd"; else -> "4th" }
}
