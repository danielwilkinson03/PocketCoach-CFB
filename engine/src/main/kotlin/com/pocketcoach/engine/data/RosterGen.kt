package com.pocketcoach.engine.data

import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Eligibility
import com.pocketcoach.engine.model.DevTrait
import com.pocketcoach.engine.model.Overall
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Ratings
import com.pocketcoach.engine.model.Side
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/** Builds generated rosters. Same seed in, same roster out. */
object RosterGen {
    /** Players per position on a full roster (the minimum a team carries; two kickers and two punters). */
    val rosterShape: Map<Position, Int> = linkedMapOf(
        Position.QB to 3, Position.RB to 4, Position.WR to 6, Position.TE to 3, Position.OL to 9,
        Position.DL to 8, Position.LB to 6, Position.CB to 5, Position.S to 4, Position.K to 2, Position.P to 2,
    )

    /**
     * Players per position a computer program carries (about 86 scholarship players). Each year's freshman
     * class fills every position back toward this, and walk-ons top up the user's roster toward it.
     */
    val rosterTarget: Map<Position, Int> = linkedMapOf(
        Position.QB to 4, Position.RB to 6, Position.WR to 10, Position.TE to 5, Position.OL to 16,
        Position.DL to 15, Position.LB to 10, Position.CB to 9, Position.S to 7, Position.K to 2, Position.P to 2,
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
     * Like [mapPosition], but a listed "DB" or "ATH" always gets the same position (picked from his name), so he
     * keeps one position, and one identity in stats and honors, every season. Rolls the same dice as
     * [mapPosition] so every other player comes out exactly as before.
     */
    fun mapPositionStable(pos: String, first: String, last: String, rng: Random): Position? = when (pos.uppercase()) {
        "DB" -> { rng.nextBoolean(); if (Math.floorMod("$first $last".hashCode(), 5) < 3) Position.CB else Position.S }
        "ATH" -> { rng.nextBoolean(); if (Math.floorMod("$first $last".hashCode(), 2) == 0) Position.WR else Position.S }
        else -> mapPosition(pos, rng)
    }

    /**
     * Build a team from its real roster as it is in the data pack's season. Names, positions, class years, sizes and
     * hometowns are real; ratings come from the team's real strength (offense and defense separately), class year
     * and depth. Later seasons come from [realRoster], which ages this roster one class at a time.
     */
    fun fromReal(
        entries: List<com.pocketcoach.engine.model.PackPlayer>, offRating: Int, defRating: Int, homeState: String,
        seed: Long, idBase: Int,
    ): List<Player> {
        val rng = Random(seed)
        data class Proto(val first: String, val last: String, val pos: Position, var year: ClassYear, val ht: Int, val wt: Int, val st: String, val no: Int, val bonus: Int)
        val protos = entries.mapNotNull { e ->
            val pos = mapPositionStable(e.pos, e.f, e.l, rng) ?: return@mapNotNull null
            Proto(e.f, e.l, pos, classOf(e.yr, rng), e.ht, e.wt, e.st.ifBlank { homeState }, e.no.toIntOrNull() ?: 0, rng.nextInt(-6, 7))
        }
        val players = mutableListOf<Player>()
        var nextId = idBase
        for ((pos, minCount) in rosterShape) {
            val side = if (pos.side == Side.DEFENSE) defRating else offRating
            val talent = talentForRating(side)
            val group = protos.filter { it.pos == pos }.toMutableList()
            // Fill thin position groups with generated freshmen.
            while (group.size < minCount) {
                val first = Names.first[rng.nextInt(Names.first.size)]
                group += Proto(first, Names.lastFor(first, rng), pos, ClassYear.FR, 0, 0, homeState, 0, rng.nextInt(-6, 7))
            }
            // Depth order: experience matters, plus individual talent.
            // Each player's sort key is rolled once: a fresh roll on every comparison broke the sort's rules and
            // could crash roster building ("Comparison method violates its general contract").
            val ordered = group.map { it to classWeight(it.year) + it.bonus + rng.nextInt(-3, 4) }.sortedByDescending { it.second }.map { it.first }
            val starters = startersAt(pos)
            ordered.forEachIndexed { depth, pr ->
                // An elite program's near-starter depth is its young blue-chips; an upperclassman still on the bench is a backup for a reason.
                val scale = depthScale(talent).let { if (it < 1.0 && pr.year > ClassYear.SO) 1.0 else it }
                val drop = if (depth < starters) 0 else ((5 + (depth - starters) * 2.2) * scale).toInt().coerceAtMost(28)
                // One in eight starters is a genuine star for his team.
                val star = if (depth < starters && rng.nextInt(8) == 0) rng.nextInt(3, 8) else 0
                val t = (talent - drop + star + rng.nextInt(-4, 5)).coerceIn(30, 97)
                val p = player(nextId++, pos, t, pr.year, pr.st, rng)
                val fifth = pr.year == ClassYear.SR && packFifthYear(pr.first, pr.last)
                players += p.copy(firstName = pr.first, lastName = pr.last, height = pr.ht, weight = pr.wt, jersey = pr.no,
                    fifthYear = fifth, potential = packPotential(p, fifth))
            }
        }
        return players
    }

    /**
     * How far a team's backups sit below its starters, by the team's talent level: an elite program's two-deep is
     * full of young four- and five-star recruits nearly as good as the starters (so losing juniors to the NFL draft
     * doesn't empty the lineup), while a weak program's backups are a big step down. Without it the best teams sagged for
     * three seasons after the career started while the weakest crept up, squeezing the country toward the middle.
     */
    fun depthScale(talent: Int): Double = (1.0 - (talent - 74) * 0.03).coerceIn(0.5, 1.4)

    /**
     * Share of a real-roster player's growth room still ahead of him, by class (fifth-year seniors last). The ratings
     * are made from his place on the depth chart, not his age, so an upperclassman has already used most of his
     * room: without this every listed junior and senior grew like a freshman, and with most starters coming back
     * (five seasons to play five) the whole country got better in the first offseason. Rolls no dice, so every
     * rating comes out exactly as before.
     */
    private val PACK_ROOM_LEFT = mapOf(ClassYear.FR to 1.0, ClassYear.SO to 0.5, ClassYear.JR to 0.25, ClassYear.SR to 0.05)

    private fun packPotential(p: Player, fifthYear: Boolean): Int {
        val share = if (fifthYear) 0.0 else PACK_ROOM_LEFT[p.year] ?: 1.0
        if (share >= 1.0 || p.potential <= p.overall) return p.potential
        return p.overall + ((p.potential - p.overall) * share).roundToInt()
    }

    /** Is this listed senior already in his fifth season? The free data doesn't say, so a stable share is (by name). */
    private fun packFifthYear(first: String, last: String) =
        Math.floorMod("$first $last|fifth".hashCode(), 100) < (Eligibility.PACK_FIFTH_YEAR_SHARE * 100).toInt()

    // ---------- real rosters in later seasons ----------

    /** A computer team's roster for one season, plus the juniors who will leave early for the NFL draft after it. */
    class AgedRoster(val players: List<Player>, val earlyEntrants: Set<Int>)

    /** One player while a roster is aged season by season. [key] stays the same for his whole career. */
    private class Aged(val p: Player, val key: Long)

    private val agedCache = object : LinkedHashMap<String, List<Aged>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Aged>>?) = size > 320
    }

    /**
     * A team's real roster [yearsLater] seasons after the data pack's season. Every year seniors graduate, juniors
     * projected high in the NFL draft leave early, a few backups transfer out, everyone else moves up a class and
     * develops, and a freshman class fills the roster back up. Each class is generated once from [seed] (stable for
     * the team, never the current season), so a freshman keeps his name, position and growth path all the way to
     * his senior year and the roster keeps a realistic class mix in every future season.
     *
     * [baseOff]/[baseDef] are the team's ratings in the data pack's season; [offRating]/[defRating] are this
     * season's. The whole side moves up or down with the difference, so team strength tracks the team's rating.
     */
    fun realRoster(
        entries: List<com.pocketcoach.engine.model.PackPlayer>, baseOff: Int, baseDef: Int, offRating: Int, defRating: Int,
        homeState: String, seed: Long, idBase: Int, yearsLater: Int,
    ): AgedRoster {
        val years = yearsLater.coerceAtLeast(0)
        val base = aged(entries, baseOff, baseDef, homeState, seed, 0)
        val now = aged(entries, baseOff, baseDef, homeState, seed, years)
        // Keep each side as strong, relative to the team's rating, as the real roster is in the pack's season.
        fun shiftFor(side: Side): Int {
            val target = sideRating(base, side) + talentForRating(if (side == Side.DEFENSE) defRating else offRating) -
                talentForRating(if (side == Side.DEFENSE) baseDef else baseOff)
            return (target - sideRating(now, side)).roundToInt()
        }
        val offShift = shiftFor(Side.OFFENSE)
        val defShift = shiftFor(Side.DEFENSE)
        val players = mutableListOf<Player>()
        val early = mutableSetOf<Int>()
        val tiers = depthTiers(now)
        var nextId = idBase
        for (pos in rosterShape.keys) {
            val shift = if (pos.side == Side.DEFENSE) defShift else offShift
            for (a in now.filter { it.p.position == pos }) {
                val p = shifted(a.p, shift).copy(id = nextId++)
                players += p
                if (leavesWithEligibility(a, years, tiers)) early += p.id
            }
        }
        return AgedRoster(players, early)
    }

    /** The unshifted roster [k] seasons after the pack's season (memoized: every season builds on the one before). */
    private fun aged(entries: List<com.pocketcoach.engine.model.PackPlayer>, baseOff: Int, baseDef: Int, homeState: String, seed: Long, k: Int): List<Aged> {
        val cacheKey = "$seed|$baseOff|$baseDef|${entries.size}|$k"
        synchronized(agedCache) { agedCache[cacheKey]?.let { return it } }
        val result = if (k == 0) {
            fromReal(entries, baseOff, baseDef, homeState, seed, 0).mapIndexed { i, p -> Aged(p, mix(seed, 7_001L + i)) }
        } else {
            nextSeason(aged(entries, baseOff, baseDef, homeState, seed, k - 1), baseOff, baseDef, homeState, seed, k)
        }
        synchronized(agedCache) { agedCache[cacheKey] = result }
        return result
    }

    /** From season k-1 to season k: departures, growth, and the new freshman class. */
    private fun nextSeason(last: List<Aged>, baseOff: Int, baseDef: Int, homeState: String, seed: Long, k: Int): List<Aged> {
        val tiers = depthTiers(last)
        val starters = tiers.filterValues { it == 0 }.keys
        val staying = last.filter { a ->
            when {
                Eligibility.finalSeason(a.p) -> false
                leavesWithEligibility(a, k - 1, tiers) -> false
                // A few young backups transfer out every year.
                a.p.year <= ClassYear.SO && a.key !in starters && Random(mix(a.key, k * 31L + 5)).nextDouble() < 0.08 -> false
                else -> true
            }
        }.map { a -> Aged(grow(a.p, Random(mix(a.key, k * 17L + 3))), a.key) }
        val rng = Random(mix(seed, 1_000_003L * k + 11))
        // How many freshmen each position signs: back toward the target, bigger groups at least a couple a year so
        // classes stay balanced, and never more than a real class (about 27), so an oversized class in the real
        // data evens out over a few years. A position below its minimum always gets filled.
        val counts = rosterTarget.mapValues { (pos, target) ->
            val have = staying.count { it.p.position == pos }
            val floor = if (target >= 9) 2 else if (target >= 5) 1 else 0
            maxOf(target - have, floor).coerceAtMost(target)
        }.toMutableMap()
        // A real class, unless the roster would get thin (an oversized senior class just left).
        val maxClass = maxOf(MAX_CLASS, MIN_ROSTER - staying.size)
        while (counts.values.sum() > maxClass) {
            val pos = counts.keys.filter { counts[it]!! > 0 && staying.count { a -> a.p.position == it } + counts[it]!! > (rosterShape[it] ?: 0) }
                .maxByOrNull { staying.count { a -> a.p.position == it } + counts[it]!! - rosterTarget[it]!! * 0.8 } ?: break
            counts[pos] = counts[pos]!! - 1
        }
        val newcomers = mutableListOf<Aged>()
        val taken = last.map { it.p.name }.toMutableSet()
        var j = 0
        for ((pos, count) in counts) {
            repeat(count) {
                val talent = talentForRating(if (pos.side == Side.DEFENSE) baseDef else baseOff)
                val t = (talent - 13 + (gauss(rng) * 4.5).roundToInt()).coerceIn(30, 90)
                val key = mix(seed, 50_000L * k + j++)
                val pr = Random(key)
                val base = player(0, pos, t, ClassYear.FR, homeState, pr)
                // A new name, never one already on this roster or just gone from it.
                var first = Names.first[pr.nextInt(Names.first.size)]
                var lastName = Names.lastFor(first, pr)
                var tries = 0
                while ("$first $lastName" in taken && tries++ < 20) { first = Names.first[pr.nextInt(Names.first.size)]; lastName = Names.lastFor(first, pr) }
                taken += "$first $lastName"
                val pot = (base.overall + pr.nextInt(8, 25) + if (base.devTrait == DevTrait.ELITE) 5 else 0).coerceIn(base.overall, 99)
                newcomers += Aged(base.copy(firstName = first, lastName = lastName, potential = pot,
                    height = heightFor(pos, pr), weight = weightFor(pos, pr), jersey = pr.nextInt(1, 100)), key)
            }
        }
        return staying + newcomers
    }

    /** Each player's depth tier at his position (0 = starter, 1 = second string, 2 = deeper), by overall. */
    private fun depthTiers(roster: List<Aged>): Map<Long, Int> {
        val tiers = HashMap<Long, Int>()
        for (pos in rosterShape.keys) {
            val n = startersAt(pos)
            roster.filter { it.p.position == pos }.sortedByDescending { it.p.overall }.forEachIndexed { i, a -> tiers[a.key] = if (i < n) 0 else if (i < 2 * n) 1 else 2 }
        }
        return tiers
    }

    /**
     * Does this player leave after the season [k] years past the pack's season with eligibility left? A junior or a
     * fourth-year senior turns pro by his draft grade ([leavesEarly]); a fourth-year senior who isn't drafted comes back
     * for his fifth season or moves on, by his place on the depth chart ([Eligibility.returnChance]).
     */
    private fun leavesWithEligibility(a: Aged, k: Int, tiers: Map<Long, Int>): Boolean {
        if (!Eligibility.draftChoice(a.p)) return false
        if (leavesEarly(a, k)) return true
        if (!Eligibility.fourthYearSenior(a.p)) return false
        return Random(mix(a.key, k * 29L + 401)).nextDouble() >= Eligibility.returnChance(tiers[a.key] ?: 2)
    }

    /**
     * Does this junior leave early for the NFL draft after the season [k] years past the pack's season? Decided by
     * how he grades against the usual draft bar at his position, with his own fixed dice, so the draft board and
     * next season's roster always agree.
     */
    private fun leavesEarly(a: Aged, baseSeasonOffset: Int): Boolean {
        val chance = earlyEntryChance(a.p)
        return chance > 0 && Random(mix(a.key, baseSeasonOffset * 13L + 977)).nextDouble() < chance
    }

    /** How likely a junior is to leave early for the NFL draft, from how he grades against the usual draft bar. */
    fun earlyEntryChance(p: Player): Double {
        val grade = p.overall + (p.potential - p.overall).coerceAtLeast(0) * 0.2 - (NFL_BAR[p.position] ?: 99)
        return when {
            grade >= 3 -> 0.95
            grade >= 1 -> 0.8
            grade >= -1 -> 0.5
            grade >= -3 -> 0.25
            grade >= -5 -> 0.08
            else -> 0.0
        }
    }

    /** Most freshmen a computer program signs in one class. */
    private const val MAX_CLASS = 27

    /** A computer roster never drops below this many players. */
    private const val MIN_ROSTER = 80

    /** Overall a junior needs (plus a little for upside) to be a likely draft pick, by position. */
    private val NFL_BAR = mapOf(
        Position.QB to 81, Position.RB to 83, Position.WR to 84, Position.TE to 83, Position.OL to 84, Position.DL to 83,
        Position.LB to 84, Position.CB to 84, Position.S to 84, Position.K to 99, Position.P to 99,
    )

    /** Offseason growth for a computer player: about 3-7 overall a year by development trait, never past his potential. */
    private fun grow(p: Player, rng: Random): Player {
        val room = (p.potential - p.overall).coerceAtLeast(0)
        val base = when (p.devTrait) {
            DevTrait.NORMAL -> 3; DevTrait.FAST -> 5; DevTrait.ELITE -> 7
            DevTrait.LATE_BLOOMER -> if (p.year >= ClassYear.SO) 6 else 2
        }
        val gain = minOf(room, base + rng.nextInt(-1, 3))
        return Eligibility.nextClass(p.copy(ratings = shift(p.ratings, p.position, gain)))
    }

    /** A side's rating the way a game team computes it (best players at each spot). */
    private fun sideRating(roster: List<Aged>, side: Side): Double {
        fun top(pos: Position, n: Int) = roster.filter { it.p.position == pos }.map { it.p.overall }.sortedDescending().take(n).let { it + List((n - it.size).coerceAtLeast(0)) { 40 } }
        return if (side == Side.DEFENSE) (top(Position.DL, 4).sum() + top(Position.LB, 3).sum() + top(Position.CB, 2).sum() + top(Position.S, 2).sum()) / 11.0
        else (top(Position.QB, 1).sum() * 3 + top(Position.RB, 1).sum() + top(Position.WR, 3).sum() + top(Position.TE, 1).sum() + top(Position.OL, 5).sum()) / 13.0
    }

    private fun shifted(p: Player, d: Int): Player {
        if (d == 0) return p
        val r = shift(p.ratings, p.position, d)
        val ovr = Overall.of(p.position, r)
        return p.copy(ratings = r, potential = (p.potential + d).coerceIn(ovr, 99))
    }

    /** Move the ratings that matter for a position by about [d] overall points (up or down). */
    fun shift(r: Ratings, pos: Position, d: Int): Ratings {
        if (d == 0) return r
        fun b(v: Int) = (v + d).coerceIn(15, 99)
        val base = r.copy(awareness = b(r.awareness), stamina = b(r.stamina))
        return when (pos) {
            Position.QB -> base.copy(shortAccuracy = b(r.shortAccuracy), deepAccuracy = b(r.deepAccuracy), decisions = b(r.decisions), throwPower = b(r.throwPower))
            Position.RB -> base.copy(carrying = b(r.carrying), vision = b(r.vision), elusiveness = b(r.elusiveness), speed = b(r.speed), acceleration = b(r.acceleration), strength = b(r.strength), catching = b(r.catching))
            Position.WR -> base.copy(catching = b(r.catching), routeRunning = b(r.routeRunning), release = b(r.release), speed = b(r.speed), acceleration = b(r.acceleration), agility = b(r.agility))
            Position.TE -> base.copy(catching = b(r.catching), routeRunning = b(r.routeRunning), blocking = b(r.blocking), strength = b(r.strength), speed = b(r.speed))
            Position.OL -> base.copy(runBlock = b(r.runBlock), passBlock = b(r.passBlock), strength = b(r.strength))
            Position.DL -> base.copy(passRush = b(r.passRush), runStop = b(r.runStop), blockShedding = b(r.blockShedding), strength = b(r.strength), tackling = b(r.tackling))
            Position.LB -> base.copy(tackling = b(r.tackling), runStop = b(r.runStop), zoneCoverage = b(r.zoneCoverage), blockShedding = b(r.blockShedding), speed = b(r.speed))
            Position.CB -> base.copy(manCoverage = b(r.manCoverage), zoneCoverage = b(r.zoneCoverage), speed = b(r.speed), ballSkills = b(r.ballSkills), agility = b(r.agility), tackling = b(r.tackling))
            Position.S -> base.copy(zoneCoverage = b(r.zoneCoverage), manCoverage = b(r.manCoverage), tackling = b(r.tackling), speed = b(r.speed), ballSkills = b(r.ballSkills))
            Position.K, Position.P -> base.copy(kickPower = b(r.kickPower), kickAccuracy = b(r.kickAccuracy))
        }
    }

    private fun mix(a: Long, b: Long): Long {
        var z = a * -0x61c8864680b583ebL + b
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    private fun gauss(rng: Random): Double {
        val u = rng.nextDouble().coerceAtLeast(1e-9)
        return sqrt(-2 * ln(u)) * kotlin.math.cos(2 * Math.PI * rng.nextDouble())
    }

    fun heightFor(pos: Position, rng: Random) = when (pos) {
        Position.OL, Position.DL -> rng.nextInt(74, 79); Position.QB, Position.TE -> rng.nextInt(73, 78)
        Position.WR, Position.LB, Position.S -> rng.nextInt(70, 76); else -> rng.nextInt(68, 74)
    }

    fun weightFor(pos: Position, rng: Random) = when (pos) {
        Position.OL -> rng.nextInt(290, 330); Position.DL -> rng.nextInt(250, 310); Position.TE -> rng.nextInt(230, 255)
        Position.LB -> rng.nextInt(215, 240); Position.QB -> rng.nextInt(195, 225); Position.RB -> rng.nextInt(195, 220)
        Position.K, Position.P -> rng.nextInt(175, 205); else -> rng.nextInt(175, 200)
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

    fun player(id: Int, pos: Position, t: Int, year: ClassYear, state: String, rng: Random): Player {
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
        val first = Names.first[rng.nextInt(Names.first.size)]
        return Player(
            id = id,
            firstName = first,
            lastName = Names.lastFor(first, rng),
            position = pos,
            year = year,
            homeState = state,
            ratings = ratings,
            potential = potential,
            devTrait = trait,
        )
    }
}
