package com.pocketcoach.engine.data

import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.DevTrait
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Ratings
import kotlin.random.Random

/** Builds generated rosters. Same seed in, same roster out. */
object RosterGen {
    /** Players per position on a full roster. */
    val rosterShape: Map<Position, Int> = linkedMapOf(
        Position.QB to 3, Position.RB to 4, Position.WR to 6, Position.TE to 3, Position.OL to 9,
        Position.DL to 8, Position.LB to 6, Position.CB to 5, Position.S to 4, Position.K to 1, Position.P to 1,
    )

    /** Average starter overall for a program of this prestige. */
    fun starterTalent(prestige: Int): Int = (50 + prestige * 0.36).toInt().coerceIn(45, 88)

    /** Average starter overall for an EA-style team rating (e.g. a 92 team starts ~87s). */
    fun talentForRating(rating: Int): Int = (rating - 5).coerceIn(45, 92)

    /** Map a real roster position (ESPN abbreviations) to the game's positions. */
    fun mapPosition(pos: String, rng: Random): Position? = when (pos.uppercase()) {
        "QB" -> Position.QB
        "RB", "FB", "HB" -> Position.RB
        "WR" -> Position.WR
        "TE" -> Position.TE
        "OL", "OT", "OG", "G", "T", "C", "IOL" -> Position.OL
        "DL", "DE", "DT", "NT", "EDGE" -> Position.DL
        "LB", "OLB", "ILB", "MLB" -> Position.LB
        "CB" -> Position.CB
        "S", "SAF", "FS", "SS" -> Position.S
        "DB" -> if (rng.nextBoolean()) Position.CB else Position.S
        "ATH" -> if (rng.nextBoolean()) Position.WR else Position.S
        "K", "PK" -> Position.K
        "P" -> Position.P
        else -> null // long snappers etc.
    }

    private fun classOf(yr: String?, rng: Random): ClassYear = when (yr?.uppercase()) {
        "FR" -> ClassYear.FR
        "SO" -> ClassYear.SO
        "JR" -> ClassYear.JR
        "SR", "GR", "5TH" -> ClassYear.SR
        else -> ClassYear.entries[rng.nextInt(4)]
    }

    /**
     * Build a team from its real roster. Names, positions, class years, sizes and hometowns are real;
     * ratings come from the team's real strength (offense and defense separately), class year and depth.
     * [yearsLater] > 0 rolls the roster forward: seniors leave, everyone moves up a class, and generated
     * freshmen fill the gaps, so computer teams stay believable in later seasons without being saved.
     */
    fun fromReal(
        entries: List<com.pocketcoach.engine.model.PackPlayer>, offRating: Int, defRating: Int, homeState: String,
        seed: Long, idBase: Int, yearsLater: Int = 0,
    ): List<Player> {
        val rng = Random(seed)
        data class Proto(val first: String, val last: String, val pos: Position, var year: ClassYear, val ht: Int, val wt: Int, val st: String, val no: Int, val bonus: Int)
        var protos = entries.mapNotNull { e ->
            val pos = mapPosition(e.pos, rng) ?: return@mapNotNull null
            Proto(e.f, e.l, pos, classOf(e.yr, rng), e.ht, e.wt, e.st.ifBlank { homeState }, e.no.toIntOrNull() ?: 0, rng.nextInt(-6, 7))
        }
        repeat(yearsLater) {
            protos = protos.filter { it.year != ClassYear.SR }.onEach { it.year = ClassYear.entries[it.year.ordinal + 1] }
        }
        val players = mutableListOf<Player>()
        var nextId = idBase
        for ((pos, minCount) in rosterShape) {
            val side = if (pos.side == com.pocketcoach.engine.model.Side.DEFENSE) defRating else offRating
            val talent = talentForRating(side)
            val group = protos.filter { it.pos == pos }.toMutableList()
            // Fill thin position groups (and later seasons' departures) with generated freshmen.
            while (group.size < minCount) {
                group += Proto(Names.first[rng.nextInt(Names.first.size)], Names.last[rng.nextInt(Names.last.size)], pos, ClassYear.FR, 0, 0, homeState, 0, rng.nextInt(-6, 7))
            }
            // Depth order: experience matters, plus individual talent.
            val ordered = group.sortedByDescending { classWeight(it.year) + it.bonus + rng.nextInt(-3, 4) }
            val starters = startersAt(pos)
            ordered.forEachIndexed { depth, pr ->
                val drop = if (depth < starters) 0 else (5 + (depth - starters) * 2.2).toInt().coerceAtMost(28)
                // One in eight starters is a genuine star for his team.
                val star = if (depth < starters && rng.nextInt(8) == 0) rng.nextInt(3, 8) else 0
                val t = (talent - drop + star + rng.nextInt(-4, 5)).coerceIn(30, 97)
                val p = player(nextId++, pos, t, pr.year, pr.st, rng)
                players += p.copy(firstName = pr.first, lastName = pr.last, height = pr.ht, weight = pr.wt, jersey = pr.no)
            }
        }
        return players
    }

    /** The same player re-rated around [talent] (a named star in a historic game). Keeps name, number and size. */
    fun rerate(p: Player, talent: Int, seed: Long): Player =
        player(p.id, p.position, talent.coerceIn(30, 99), p.year, p.homeState, Random(seed))
            .copy(firstName = p.firstName, lastName = p.lastName, height = p.height, weight = p.weight, jersey = p.jersey)

    private fun classWeight(y: ClassYear) = when (y) { ClassYear.FR -> -5; ClassYear.SO -> 0; ClassYear.JR -> 2; ClassYear.SR -> 3 }

    fun generate(prestige: Int, homeState: String, seed: Long, idBase: Int): List<Player> {
        val rng = Random(seed)
        val players = mutableListOf<Player>()
        var nextId = idBase
        val talent = starterTalent(prestige)
        for ((pos, count) in rosterShape) {
            repeat(count) { depth ->
                // starters near team talent, backups lower
                val starterSlots = startersAt(pos)
                val drop = if (depth < starterSlots) 0 else 6 + (depth - starterSlots) * 3
                val t = (talent - drop + rng.nextInt(-7, 8)).coerceIn(30, 95)
                val year = ClassYear.entries[rng.nextInt(4)]
                players += player(nextId++, pos, t, year, homeState, rng)
            }
        }
        return players
    }

    /** A freshman recruit (used by the simple offseason). */
    fun recruit(id: Int, pos: Position, talent: Int, homeState: String, rng: Random): Player =
        player(id, pos, talent, ClassYear.FR, homeState, rng)

    fun startersAt(pos: Position): Int = when (pos) {
        Position.QB, Position.RB, Position.TE, Position.K, Position.P -> 1
        Position.WR -> 3
        Position.OL -> 5
        Position.DL -> 4
        Position.LB -> 3
        Position.CB -> 3 // CB3 plays nickel
        Position.S -> 2
    }

    private fun player(id: Int, pos: Position, t: Int, year: ClassYear, state: String, rng: Random): Player {
        fun r(center: Int, spread: Int = 6) = (center + rng.nextInt(-spread, spread + 1)).coerceIn(15, 99)
        val hi = t + 4
        val mid = t - 2
        val lo = t - 22
        val ratings = when (pos) {
            Position.QB -> Ratings(
                speed = r(t - 12, 12), acceleration = r(t - 8), strength = r(lo + 10), agility = r(t - 8), stamina = r(t),
                injury = r(t), awareness = r(mid), throwPower = r(hi), shortAccuracy = r(hi), deepAccuracy = r(mid),
                decisions = r(t), carrying = r(lo + 15), vision = r(lo + 10),
            )
            Position.RB -> Ratings(
                speed = r(hi), acceleration = r(hi), strength = r(mid), agility = r(hi), stamina = r(t), injury = r(t),
                awareness = r(mid), carrying = r(t), vision = r(t), elusiveness = r(t), catching = r(mid - 4), blocking = r(lo + 10),
                routeRunning = r(lo + 12),
            )
            Position.WR -> Ratings(
                speed = r(hi + 2), acceleration = r(hi), strength = r(lo + 10), agility = r(hi), stamina = r(t), injury = r(t),
                awareness = r(mid), catching = r(t), routeRunning = r(t), release = r(mid), elusiveness = r(mid - 4),
                carrying = r(mid - 6), blocking = r(lo + 5), vision = r(mid - 6),
            )
            Position.TE -> Ratings(
                speed = r(mid - 6), acceleration = r(mid - 4), strength = r(hi), agility = r(mid - 6), stamina = r(t),
                injury = r(t), awareness = r(mid), catching = r(mid), routeRunning = r(mid - 4), release = r(mid - 6),
                blocking = r(t), carrying = r(lo + 10), runBlock = r(mid - 4), passBlock = r(mid - 6),
            )
            Position.OL -> Ratings(
                speed = r(lo), acceleration = r(lo + 6), strength = r(hi + 4), agility = r(lo + 6), stamina = r(t),
                injury = r(t), awareness = r(mid), runBlock = r(t), passBlock = r(t), blocking = r(t),
            )
            Position.DL -> Ratings(
                speed = r(mid - 10), acceleration = r(mid - 4), strength = r(hi + 2), agility = r(mid - 8), stamina = r(t),
                injury = r(t), awareness = r(mid), blockShedding = r(t), tackling = r(mid), passRush = r(t), runStop = r(t),
            )
            Position.LB -> Ratings(
                speed = r(mid), acceleration = r(mid), strength = r(mid), agility = r(mid), stamina = r(t), injury = r(t),
                awareness = r(t), blockShedding = r(mid), tackling = r(hi), passRush = r(mid - 6), runStop = r(t),
                zoneCoverage = r(mid - 4), manCoverage = r(lo + 10),
            )
            Position.CB -> Ratings(
                speed = r(hi + 2), acceleration = r(hi), strength = r(lo + 8), agility = r(hi), stamina = r(t), injury = r(t),
                awareness = r(mid), tackling = r(mid - 8), manCoverage = r(t), zoneCoverage = r(t), ballSkills = r(mid),
            )
            Position.S -> Ratings(
                speed = r(t), acceleration = r(t), strength = r(mid - 6), agility = r(mid), stamina = r(t), injury = r(t),
                awareness = r(t), tackling = r(t), manCoverage = r(mid - 4), zoneCoverage = r(t), ballSkills = r(mid),
                runStop = r(mid - 4),
            )
            Position.K, Position.P -> Ratings(
                speed = r(lo), acceleration = r(lo), strength = r(lo), agility = r(lo), stamina = r(t), injury = r(t + 10),
                awareness = r(mid), kickPower = r(t), kickAccuracy = r(t),
            )
        }
        val trait = when (rng.nextInt(100)) {
            in 0..59 -> DevTrait.NORMAL
            in 60..79 -> DevTrait.LATE_BLOOMER
            in 80..94 -> DevTrait.FAST
            else -> DevTrait.ELITE
        }
        val potential = (t + rng.nextInt(0, 18) + if (trait == DevTrait.ELITE) 8 else 0).coerceIn(t, 99)
        return Player(
            id = id,
            firstName = Names.first[rng.nextInt(Names.first.size)],
            lastName = Names.last[rng.nextInt(Names.last.size)],
            position = pos,
            year = year,
            homeState = state,
            ratings = ratings,
            potential = potential,
            devTrait = trait,
        )
    }
}
