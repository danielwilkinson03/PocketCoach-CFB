package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.data.RosterGen
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.model.Side
import com.pocketcoach.engine.model.TeamInfo
import com.pocketcoach.engine.sim.CrowdSetup
import com.pocketcoach.engine.sim.GameAction
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.GameTeam
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.StatLine
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import com.pocketcoach.engine.sim.Weather
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.max
import kotlin.random.Random

/** One spring position battle: the player holding the job against the one chasing it. */
@Serializable
data class SpringBattle(
    val position: Position,
    val incumbentId: Int,
    val challengerId: Int,
    /** Set after the spring game. */
    var winnerId: Int? = null,
    /** What decided it, in plain words ("Smith: 14 of 20, 212 yards, 2 TD"). */
    var note: String = "",
)

/** The spring game in progress: how it was started and every input, replayed on load like a season game. */
@Serializable
data class SpringLive(
    val mode: PlayMode,
    val callsOffense: Boolean,
    val callsDefense: Boolean,
    val actions: MutableList<GameAction> = mutableListOf(),
    val rules: Int = GameSim.RULES_VERSION,
)

/**
 * The spring game for the offseason of [season]: the returning roster split into two squads named for the school's
 * colors, the position battles to settle, and (once played) the result. Battles decide the starters for next season.
 */
@Serializable
data class SpringGameState(
    val season: Int,
    val seed: Long,
    val nameA: String,
    val nameB: String,
    /** Player ids on each squad (a few players can be on both when a position is thin). */
    val squadA: List<Int>,
    val squadB: List<Int>,
    val battles: MutableList<SpringBattle> = mutableListOf(),
    /** Which squad you coach: 0 = A, 1 = B. */
    var userSquad: Int = 0,
    var live: SpringLive? = null,
    var played: Boolean = false,
    /** Played by the staff (quick result) rather than called or watched by you. */
    var staffRan: Boolean = false,
    var scoreA: Int = 0,
    var scoreB: Int = 0,
    /** Standout lines from the game ("QB Smith: 14/20, 212 yds, 2 TD"). */
    var standouts: MutableList<String> = mutableListOf(),
    /** True once the winners' small boost has been given (it happens once, when spring ends). */
    var applied: Boolean = false,
)

object SpringGame {
    /** Ids of the second copy of a player who plays for both squads. */
    const val CLONE = 500_000_000
    /** Ids of spring-only walk-ons who fill out a thin position. */
    const val WALK_ON = 60_000_000
    /** Spring-only ids of early enrollees and winter transfers (they get roster ids when they join after spring). */
    const val NEWCOMER = 70_000_000

    /** Positions where the box score tells who played better (no linemen on offense, no kickers). */
    private val BATTLE_POSITIONS = listOf(Position.QB, Position.RB, Position.WR, Position.TE, Position.DL, Position.LB, Position.CB, Position.S)
    const val MAX_BATTLES = 4
    /** Biggest overall gap that still counts as a battle. */
    const val BATTLE_GAP = 5

    /** This offseason's spring game, set up the first time it is asked for. */
    fun state(c: Career): SpringGameState {
        val s = c.spring
        if (s != null && s.season == c.season) return s
        return create(c).also { c.spring = it }
    }

    /** Players who will be back next season (fifth-year seniors included) and are healthy enough to play in April. */
    fun returning(c: Career): List<Player> {
        val st = Recruiting.state(c)
        val pro = Pros.declaredJuniorIds(c)
        val gone = FifthYears.movingOn(c)
        return c.roster.filter { FifthYears.hasYearLeft(it, gone) && it.id !in st.departing && it.id !in pro }
    }

    /** Early enrollees and winter transfers: on campus in the spring, under spring-only ids. */
    fun newcomers(c: Career): List<Player> = Recruiting.incoming(c)
        .filter { it.transfer || Recruiting.isEarlyEnrollee(c, it) }
        .map { it.player.copy(id = NEWCOMER + it.id) }

    /** Everyone who can play in the spring game, by id. */
    fun pool(c: Career): Map<Int, Player> = (c.roster + newcomers(c)).associateBy { it.id }

    private fun create(c: Career): SpringGameState {
        val seed = c.worldSeed * 13 + c.season * 7919L + 4
        val rng = Random(seed)
        val vets = returning(c).filter { !it.injured }.ifEmpty { returning(c) }
        // Battles are for returning players; newcomers still play and can shine.
        val battles = findBattles(vets)
        val players = vets + newcomers(c)
        val a = mutableListOf<Int>()
        val b = mutableListOf<Int>()
        for (pos in Position.entries) {
            val list = players.filter { it.position == pos }.sortedByDescending { it.overall }.toMutableList()
            val battle = battles.firstOrNull { it.position == pos }
            // The two players in a battle start on opposite squads, the job holder on the first squad.
            if (battle != null) {
                a += battle.incumbentId; b += battle.challengerId
                list.removeAll { it.id == battle.incumbentId || it.id == battle.challengerId }
            }
            // Snake draft for the rest keeps the squads even: A, B, B, A, A, B...
            // A coin flip picks which squad drafts first at each position.
            val aFirst = rng.nextBoolean()
            list.forEachIndexed { i, p -> if ((i % 4 == 0 || i % 4 == 3) == aFirst) a += p.id else b += p.id }
            // Too few at a position: the best ones play for both squads, like a real spring game.
            val need = max(1, RosterGen.startersAt(pos))
            fun fill(mine: MutableList<Int>, other: List<Int>) {
                val have = players.filter { it.position == pos && it.id in mine }.size
                if (have >= need) return
                // Only players not already on this squad (a player lent the other way must not come back twice).
                players.filter { it.position == pos && it.id in other && it.id !in mine }.sortedByDescending { it.overall }.take(need - have).forEach { mine += it.id }
            }
            fill(a, b.toList()); fill(b, a.toList())
        }
        val (nameA, nameB) = squadNames(c.userTeam)
        return SpringGameState(c.season, seed, nameA, nameB, a, b, battles.toMutableList())
    }

    /** The closest battles for the last starting spot at each position (up to [MAX_BATTLES], quarterback first). */
    fun findBattles(players: List<Player>): List<SpringBattle> {
        val found = mutableListOf<Pair<Int, SpringBattle>>()
        for (pos in BATTLE_POSITIONS) {
            val list = players.filter { it.position == pos }.sortedByDescending { it.overall }
            val s = RosterGen.startersAt(pos)
            if (list.size <= s) continue
            val inc = list[s - 1]; val ch = list[s]
            val gap = inc.overall - ch.overall
            if (gap > BATTLE_GAP) continue
            found += (if (pos == Position.QB) -10 else gap) to SpringBattle(pos, inc.id, ch.id)
        }
        return found.sortedBy { it.first }.take(MAX_BATTLES).map { it.second }
    }

    // ---------- squad names and colors ----------

    /** Squads named for the school's colors, like "Crimson" and "White". */
    fun squadNames(info: TeamInfo): Pair<String, String> {
        val a = colorName(info.primaryColor)
        var b = colorName(info.secondaryColor)
        if (b == a) b = if (a == "White") "Gray" else "White"
        return a to b
    }

    /** A plain color name for a hex color. */
    fun colorName(hex: String): String {
        val h = hex.removePrefix("#")
        if (h.length < 6) return "White"
        val r = h.substring(0, 2).toInt(16) / 255.0
        val g = h.substring(2, 4).toInt(16) / 255.0
        val b = h.substring(4, 6).toInt(16) / 255.0
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
        val light = (mx + mn) / 2
        val d = mx - mn
        if (light > 0.88) return "White"
        if (light < 0.12) return "Black"
        val sat = if (d == 0.0) 0.0 else d / (1 - abs(2 * light - 1))
        if (sat < 0.18) return if (light > 0.6) "Silver" else "Gray"
        var hue = when (mx) {
            r -> 60 * (((g - b) / d) % 6)
            g -> 60 * ((b - r) / d + 2)
            else -> 60 * ((r - g) / d + 4)
        }
        if (hue < 0) hue += 360
        return when {
            hue < 12 || hue >= 340 -> if (light < 0.3) "Maroon" else if (light < 0.42) "Crimson" else "Red"
            hue < 40 -> if (light < 0.3) "Brown" else "Orange"
            hue < 68 -> if (light < 0.45) "Gold" else "Yellow"
            hue < 165 -> "Green"
            hue < 200 -> "Teal"
            hue < 255 -> if (light < 0.3) "Navy" else "Blue"
            hue < 300 -> "Purple"
            else -> if (light < 0.35) "Maroon" else "Pink"
        }
    }

    private fun squadInfo(info: TeamInfo, name: String, first: Boolean): TeamInfo = info.copy(
        id = info.id + if (first) "-spring1" else "-spring2",
        school = "Team $name",
        nickname = name,
        abbr = name.take(4).uppercase(),
        primaryColor = if (first) info.primaryColor else info.secondaryColor,
        secondaryColor = if (first) info.secondaryColor else info.primaryColor,
    )

    // ---------- the game ----------

    /** Who the user calls for in the spring game: the same chairs as in a season game. */
    fun calls(c: Career, watch: Boolean): Pair<Boolean, Boolean> = when {
        watch -> false to false
        c.role == Role.OC -> true to false
        c.role == Role.DC -> false to true
        else -> (c.settings.hcCallsOffense || !c.settings.hcCallsDefense) to c.settings.hcCallsDefense
    }

    fun setup(c: Career, s: SpringGameState, mode: PlayMode, callsOffense: Boolean, callsDefense: Boolean): GameSetup {
        val info = c.userTeam
        val byId = pool(c)
        fun squad(ids: List<Int>, other: List<Int>, first: Boolean): GameTeam {
            val otherSet = other.toSet()
            // A player on both squads plays for the second one under a separate id, so his stats stay apart.
            // Each player once per squad (older saves may list one twice).
            val players = ids.distinct().mapNotNull { byId[it] }.map { p ->
                val fresh = p.copy(energy = 100, injuryWeeks = 0)
                if (!first && p.id in otherSet) fresh.copy(id = p.id + CLONE) else fresh
            }.toMutableList()
            // A position too thin for both squads gets walk-ons (they never join the real roster).
            val rng = Random(s.seed + if (first) 501 else 502)
            for (pos in Position.entries) {
                val have = players.filter { it.position == pos }.distinctBy { it.id }.size
                for (k in have until max(1, RosterGen.startersAt(pos))) {
                    val talent = (RosterGen.starterTalent(c.userSeason.prestige) - 20).coerceIn(35, 75)
                    players += RosterGen.recruit(WALK_ON + (if (first) 0 else 1000) + pos.ordinal * 10 + k, pos, talent, info.state, rng)
                }
            }
            val depth = TeamFactory.bestDepth(players).mapValues { (pos, order) ->
                val b = s.battles.firstOrNull { it.position == pos } ?: return@mapValues order
                // The battle's player on this squad starts, so both get the same chance.
                val lead = if (first) b.incumbentId else b.challengerId
                if (lead in order) listOf(lead) + (order - lead) else order
            }
            val seed = TeamFactory.teamSeed(c.worldSeed, info.id, c.season)
            return GameTeam(
                info = squadInfo(info, if (first) s.nameA else s.nameB, first),
                players = players,
                depth = depth,
                offenseCoach = Staff.offenseCalling(c),
                defenseCoach = Staff.defenseCalling(c),
                defTendencies = TeamFactory.defTendencies(seed + if (first) 0 else 1),
                offTendencies = TeamFactory.offTendencies(seed + if (first) 0 else 1),
            )
        }
        val teamA = squad(s.squadA, s.squadB, true)
        val teamB = squad(s.squadB, s.squadA, false)
        val venue = DataPackLoader.venue(info.stadium, info.city)
        val wx = Weather.forGame(venue, info.state, "${c.season + 1}-04-12", "${c.season + 1}-04-12T17:00Z", s.seed, info.state, venue?.elevationFt ?: 0)
        return GameSetup(
            home = teamA,
            away = teamB,
            userSide = if (s.userSquad == 0) TeamSide.HOME else TeamSide.AWAY,
            userCallsOffense = callsOffense,
            userCallsDefense = callsDefense,
            userBigDecisions = c.role == Role.HC && (callsOffense || callsDefense),
            mode = mode,
            seed = s.seed,
            neutralSite = true,
            adviceQuality = if (c.settings.advice) Staff.adviceQuality(c) else 0,
            conditions = wx,
            crowd = CrowdSetup(base = 25),
            scouting = false,
            customPlays = c.customPlays,
        )
    }

    /** Kick off the spring game (or restart it) and remember it so it can be resumed after the app closes. */
    fun start(c: Career, mode: PlayMode, callsOffense: Boolean, callsDefense: Boolean): GameSim {
        val s = state(c)
        s.live = SpringLive(mode, callsOffense, callsDefense)
        return GameSim(setup(c, s, mode, callsOffense, callsDefense))
    }

    /** Rebuild the spring game in progress, or null if there is none. */
    fun resume(c: Career): GameSim? {
        if (c.phase != SeasonPhase.OFFSEASON || c.offseasonStep != OffseasonStep.SPRING) return null
        val s = c.spring?.takeIf { it.season == c.season && !it.played } ?: return null
        val live = s.live ?: return null
        if (live.rules != GameSim.RULES_VERSION) { s.live = null; return null }
        return runCatching { GameSim.replay(setup(c, s, live.mode, live.callsOffense, live.callsDefense), live.actions) }.getOrNull()
            ?: run { s.live = null; null }
    }

    fun record(c: Career, sim: GameSim) {
        val live = c.spring?.live ?: return
        live.actions.clear()
        live.actions += sim.actions
    }

    /** Leave the spring game unfinished: it can be played again or left to the staff. */
    fun abandon(c: Career) { c.spring?.live = null }

    /** The staff run the spring game (a quick result). */
    fun simByStaff(c: Career) {
        val s = state(c)
        if (s.played) return
        val sim = GameSim(setup(c, s, PlayMode.QUICK_SIM, false, false))
        sim.simToEnd()
        finish(c, sim, staffRan = true)
    }

    /**
     * No spring game this year (the staff's game could not be played): spring ends with no result, the battles stay
     * undecided and the depth chart is left as it is, so the offseason can always go on.
     */
    fun callOff(c: Career) {
        val s = c.spring?.takeIf { it.season == c.season && !it.played } ?: return
        s.live = null
        s.played = true
        s.staffRan = true
        s.battles.clear()
        s.standouts.clear()
        c.news.add(0, "Spring game: called off. The staff keep the depth chart as it is.")
    }

    /** Settle the battles from a finished spring game and write the story. */
    fun finish(c: Career, sim: GameSim, staffRan: Boolean = false) {
        val s = state(c)
        if (s.played) return
        s.live = null
        s.played = true
        s.staffRan = staffRan
        s.scoreA = sim.homeScore
        s.scoreB = sim.awayScore
        val byId = pool(c)
        val stats = merged(sim)
        val decided = judge(c, sim)
        s.battles.clear(); s.battles += decided
        // Standouts: the best performer on each side of the ball.
        s.standouts.clear()
        val ranked = stats.entries.mapNotNull { (id, l) -> byId[id]?.let { it to l } }
        ranked.filter { it.first.position.side == Side.OFFENSE }.maxByOrNull { performance(it.first.position, it.second) }
            ?.let { (p, l) -> s.standouts += "Offensive MVP: ${p.position.label} ${p.name} (${line(p.position, l)})" }
        ranked.filter { it.first.position.side == Side.DEFENSE }.maxByOrNull { performance(it.first.position, it.second) }
            ?.let { (p, l) -> s.standouts += "Defensive MVP: ${p.position.label} ${p.name} (${line(p.position, l)})" }
        val a = "Team ${s.nameA}"; val bName = "Team ${s.nameB}"
        val score = if (s.scoreA >= s.scoreB) "$a ${s.scoreA}, $bName ${s.scoreB}" else "$bName ${s.scoreB}, $a ${s.scoreA}"
        c.news.add(0, "Spring game: $score.")
        for (b in s.battles) {
            val w = byId[b.winnerId] ?: continue
            val other = byId[if (b.winnerId == b.incumbentId) b.challengerId else b.incumbentId] ?: continue
            c.news.add(0, if (w.id == b.challengerId) "Spring game: ${w.position.label} ${w.name} wins the job over ${other.lastName.removeSuffix(".")}."
                else "Spring game: ${w.position.label} ${w.name} holds off ${other.lastName} and keeps the job.")
        }
    }

    /**
     * Who wins each battle in a finished spring game (copies; the state is not changed). Mostly how they played,
     * a little what the staff saw all spring (overall), and a little luck.
     */
    fun judge(c: Career, sim: GameSim): List<SpringBattle> {
        val s = state(c)
        val rng = Random(s.seed + 99)
        val byId = c.roster.associateBy { it.id }
        val stats = merged(sim)
        return s.battles.map { b0 ->
            val b = b0.copy()
            val inc = byId[b.incumbentId] ?: return@map b
            val ch = byId[b.challengerId] ?: return@map b
            val pi = performance(inc.position, stats[inc.id]); val pc = performance(ch.position, stats[ch.id])
            val scale = if (inc.position.side == Side.DEFENSE) 2.0 else 4.0
            val edge = (pi - pc) / scale + (inc.overall - ch.overall) * 0.25 + rng.nextDouble(-0.6, 0.6)
            val winner = if (edge >= 0) inc else ch
            val loser = if (winner == inc) ch else inc
            b.winnerId = winner.id
            b.note = "${winner.lastName}: ${line(winner.position, stats[winner.id])}. ${loser.lastName}: ${line(loser.position, stats[loser.id])}."
            b
        }
    }

    /** Both copies of a two-squad player count as one line. */
    private fun merged(sim: GameSim): Map<Int, StatLine> {
        val out = mutableMapOf<Int, StatLine>()
        for ((id, l) in sim.playerStats) {
            val key = if (id >= CLONE) id - CLONE else id
            val t = out.getOrPut(key) { StatLine() }
            t.passAtt += l.passAtt; t.passComp += l.passComp; t.passYds += l.passYds; t.passTd += l.passTd; t.ints += l.ints
            t.rushAtt += l.rushAtt; t.rushYds += l.rushYds; t.rushTd += l.rushTd
            t.rec += l.rec; t.recYds += l.recYds; t.recTd += l.recTd
            t.tackles += l.tackles; t.sacks += l.sacks; t.defInts += l.defInts
        }
        return out
    }

    /** Points for a spring performance, by position (fantasy-style). */
    fun performance(pos: Position, l: StatLine?): Double {
        if (l == null) return 0.0
        return when (pos.side) {
            Side.DEFENSE -> l.tackles + l.sacks * 4.0 + l.defInts * 5.0
            else -> when (pos) {
                Position.QB -> l.passYds / 25.0 + l.passTd * 4 - l.ints * 3 + l.rushYds / 10.0 + l.rushTd * 6 + (l.passComp - l.passAtt * 0.6)
                else -> (l.rushYds + l.recYds) / 10.0 + (l.rushTd + l.recTd) * 6 + l.rec * 0.5
            }
        }
    }

    /** A short stat line for a player's spring game. */
    fun line(pos: Position, l: StatLine?): String {
        if (l == null) return "no stats"
        val parts = mutableListOf<String>()
        if (pos.side == Side.DEFENSE) {
            parts += plural(l.tackles, "tackle")
            if (l.sacks > 0) parts += plural(l.sacks, "sack")
            if (l.defInts > 0) parts += plural(l.defInts, "interception")
        } else {
            if (l.passAtt > 0 && (pos == Position.QB || l.passComp > 0)) parts += "${l.passComp} of ${l.passAtt}, ${l.passYds} yds" + (if (l.passTd > 0) ", ${l.passTd} TD" else "") + (if (l.ints > 0) ", ${l.ints} INT" else "")
            if (l.rushAtt > 0 && (pos != Position.QB || l.rushYds >= 20)) parts += "${plural(l.rushAtt, "rush", "rushes")}, ${l.rushYds} yds" + if (l.rushTd > 0) ", ${l.rushTd} TD" else ""
            if (l.rec > 0) parts += "${plural(l.rec, "catch", "catches")}, ${l.recYds} yds" + if (l.recTd > 0) ", ${l.recTd} TD" else ""
        }
        return parts.joinToString("; ").ifEmpty { "no stats" }
    }

    /**
     * When spring ends: battle winners get a small confidence boost (once). Call before the roster turns over.
     */
    fun applyBoosts(c: Career) {
        val s = c.spring?.takeIf { it.season == c.season && it.played && !it.applied } ?: return
        s.applied = true
        val winners = s.battles.mapNotNull { it.winnerId }.toSet()
        c.roster = c.roster.map { p ->
            if (p.id in winners) p.copy(ratings = SeasonEngine.boost(p.ratings, p.position, 1)) else p
        }.toMutableList()
    }

    /** Last spring's battles, for the season that follows it. */
    fun battlesFor(c: Career): List<SpringBattle> = c.spring?.takeIf { it.season == c.season - 1 || it.season == c.season }?.battles.orEmpty()

    /**
     * Battle winners start for the season that follows spring: the winner goes right ahead of the player he beat,
     * as long as both are healthy and the winner is not clearly worse now (3 points or less behind).
     */
    fun honorBattles(c: Career, depth: MutableMap<Position, MutableList<Int>>, onlyPositions: (Position) -> Boolean = { true }) {
        val byId = c.roster.associateBy { it.id }
        for (b in battlesFor(c)) {
            if (!onlyPositions(b.position)) continue
            val w = byId[b.winnerId ?: continue] ?: continue
            val l = byId[if (w.id == b.incumbentId) b.challengerId else b.incumbentId] ?: continue
            if (w.injured || l.injured || w.overall < l.overall - 3) continue
            val list = depth[b.position] ?: continue
            val wi = list.indexOf(w.id); val li = list.indexOf(l.id)
            if (wi < 0 || li < 0 || wi < li) continue
            list.removeAt(wi)
            list.add(li, w.id)
        }
    }
}
