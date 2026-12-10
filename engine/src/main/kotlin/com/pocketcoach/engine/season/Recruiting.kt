@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.data.Names
import com.pocketcoach.engine.data.RosterGen
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.model.Side
import com.pocketcoach.engine.model.personality
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/** What a recruit cares about. Each prospect has 2 or 3. */
@Serializable
enum class Motive(val label: String, val short: String) {
    PLAYING_TIME("Playing time", "PT"),
    PROXIMITY("Close to home", "Home"),
    NIL("NIL money", "NIL"),
    CONTENDER("Title contender", "Win"),
    ACADEMICS("Academics", "Acad"),
    COACH("Coach relationship", "Coach"),
    FACILITIES("Facilities", "Fac"),
    CONFERENCE("Conference prestige", "Conf"),
    PRO_PIPELINE("NFL pipeline", "NFL"),
}

/** Where a recruit is coming from. Added in save v23; older prospects are high schoolers. */
@Serializable
enum class RecruitOrigin(val label: String) {
    HIGH_SCHOOL("High school"),
    /** Junior college: older, polished, ready to play now, two or three seasons left. */
    JUCO("Junior college"),
    /** From outside the US: raw prospects with upside, plus older Australian punters from a punting academy. */
    INTERNATIONAL("International"),
}

@Serializable
enum class RecruitAction(val label: String, val hours: Int) {
    CALL("Call", 1), SCOUT("Scout", 3), OFFER("Offer", 2), VISIT("Official visit", 8), IN_HOME("In-home visit", 6), RAISE_NIL("Raise NIL", 1)
}

/** A high school prospect or transfer. True ratings are in [player]; the user sees ranges until scouted. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
class Prospect(
    // Fields marked EncodeDefault NEVER are left out of the save while they hold their default (most of the 470
    // prospects are untouched), which keeps save files small; loading fills the defaults back in.
    val id: Int,
    val player: Player,
    val stars: Int,
    val motives: List<Motive>,
    /** 0..3 scouting depth. Transfers are fully visible. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) var scouted: Int = 0,
    /** Yearly NIL asking price in $K. */
    val nilAsk: Int,
    /** School id -> interest 0..1000. */
    val interest: MutableMap<String, Int> = mutableMapOf(),
    val offers: MutableSet<String> = mutableSetOf(),
    @EncodeDefault(EncodeDefault.Mode.NEVER) var committedTo: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) var signed: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER) var visited: Boolean = false,
    /** The user's yearly NIL offer in $K and the best rival offer. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) var userNil: Int = 0,
    /** Best rival total offer (school pay plus NIL) per year, in $K. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) var topRivalNil: Int = 0,
    /** The user's yearly revenue-share (school pay) offer in $K, on top of [userNil] (save version 34+). */
    @EncodeDefault(EncodeDefault.Mode.NEVER) var userRev: Int = 0,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val transfer: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val fromTeam: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) var calls: Int = 0,
    /** National ranking among all prospects (1 = best). */
    var nationalRank: Int = 0,
    /** Weekly interest (0..100) in the user's school and in the best rival, oldest first. Added in save v1 without a format change. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val trendYou: MutableList<Int> = mutableListOf(),
    @EncodeDefault(EncodeDefault.Mode.NEVER) val trendTop: MutableList<Int> = mutableListOf(),
    /** Week of the home game picked for his official visit (0 = none set). Save v18. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) var visitWeek: Int = 0,
    /** You visited his home during a contact period. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) var inHome: Boolean = false,
    /** He worked out at your summer camp. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) var campAttended: Boolean = false,
    /** Signed in the December early signing period (only December signees can enroll in January). Save v15. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) var signedEarly: Boolean = false,
    /** You asked him to enroll early: 0 not asked, 1 he said yes, 2 he said no. Save v15. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) var earlyAsk: Int = 0,
    /** Save v23: junior college or international recruits. Left out of the save when default (a high schooler) to keep saves small. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val origin: RecruitOrigin = RecruitOrigin.HIGH_SCHOOL,
    /** The junior college ("Hutchinson CC (KS)") or the pathway or academy ("ProKick Australia"). */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val fromSchool: String = "",
    /** Country for international recruits ("Australia"), else empty. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val country: String = "",
    /** Age when he would enroll, shown for older recruits (0 = a normal high school senior). */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val age: Int = 0,
    /** Rank among junior college prospects (JUCO only). */
    @EncodeDefault(EncodeDefault.Mode.NEVER) var originRank: Int = 0,
) {
    val position get() = player.position
    val name get() = player.name
    val state get() = player.homeState
    val trueOverall get() = player.overall

    /** What the user can see of his overall: a range that narrows with scouting. */
    fun overallRange(): IntRange {
        if (transfer || scouted >= 3) return trueOverall..trueOverall
        // International prospects have little film against good competition, so the guess is wider.
        val spread = if (international) when (scouted) { 0 -> 13; 1 -> 8; else -> 4 } else when (scouted) { 0 -> 9; 1 -> 5; else -> 2 }
        val center = trueOverall + ((id * 7919) % (spread * 2 + 1)) - spread // a fixed, honest offset
        return (center - spread).coerceAtLeast(30)..(center + spread).coerceAtMost(99)
    }

    fun potentialKnown() = transfer || scouted >= 3

    /** Your whole yearly offer: school pay plus booster NIL. */
    val userTotal get() = userRev + userNil

    val juco get() = origin == RecruitOrigin.JUCO
    val international get() = origin == RecruitOrigin.INTERNATIONAL

    /** A short tag for lists: "JUCO", the country code, or nothing for a high schooler. */
    fun originTag(): String = when (origin) {
        RecruitOrigin.JUCO -> "JUCO"
        RecruitOrigin.INTERNATIONAL -> player.homeState
        RecruitOrigin.HIGH_SCHOOL -> ""
    }

    /** Where he's from, in words. */
    fun fromText(): String = when (origin) {
        RecruitOrigin.JUCO -> "JUCO · $fromSchool"
        RecruitOrigin.INTERNATIONAL -> "$country · $fromSchool"
        RecruitOrigin.HIGH_SCHOOL -> state
    }

    /** A plain-English line on what kind of recruit he is, or null for a normal high schooler. */
    fun background(): String? {
        val seasons = when (seasonsLeft()) { 1 -> "one season"; 2 -> "two seasons"; 3 -> "three seasons"; 4 -> "four seasons"; else -> "five seasons" }
        return when {
            juco -> "Junior college ${if (player.year == ClassYear.JR) "junior" else "sophomore"} from $fromSchool, age $age. Ready to play now with up to $seasons left (his JUCO years count toward the five), but less room to grow than a high schooler. His college film means scouting starts one step in."
            international && (position == Position.P || position == Position.K) ->
                "From $country via $fromSchool, age $age. Years of Australian rules football make him polished right away, and he still has $seasons to play."
            international -> "From $country ($fromSchool), age $age. Raw today with big upside. There's little film against good competition, so his ratings are harder to scout."
            else -> null
        }
    }

    /** Sort key for lists: national rank for high schoolers, then JUCO rank, then everyone else. */
    fun listRank(): Int = when {
        nationalRank > 0 -> nationalRank
        juco -> 1000 + originRank
        else -> 2000 + (100 - stars * 10) * 10 + (99 - trueOverall).coerceAtLeast(0)
    }

    /** Seasons he can play once he arrives, under five-in-five (a junior college junior used two, so he has three). */
    fun seasonsLeft(): Int = com.pocketcoach.engine.model.Eligibility.seasonsLeftAfter(player) + 1

    /** How long a new NIL deal for him runs: transfers sign 1-year deals, everyone else up to 3 (never past his eligibility). */
    fun dealYears(): Int = if (transfer) 1 else min(3, seasonsLeft())

    fun leader(): String? = interest.maxByOrNull { it.value }?.key

    fun topSchools(n: Int = 3): List<Pair<String, Int>> = interest.entries.sortedByDescending { it.value }.take(n).map { it.key to it.value }
}

/**
 * A named donor to the NIL collective. Once pitched he stays on board year after year (see [Boosters]): each season
 * he names one wish, and meeting it or missing it moves his [mood], his yearly gift and the hot seat.
 */
@Serializable
class Booster(
    val name: String,
    val business: String,
    var yearlyK: Int,
    var wish: BoosterWish,
    var wishMet: Boolean = false,
    var pitched: Boolean = false,
    val proId: Int = 0,
    /** 0..100: how happy he is with the program. Below [Boosters.WALK_AWAY] after a missed wish, he pulls his money. */
    var mood: Int = 55,
    /** This season's wish: null until it is decided, then met (true) or missed (false). */
    var wishResult: Boolean? = null,
    /** Team id the wish is about (the rival for [BoosterWish.BEAT_RIVAL]). */
    var target: String = "",
    /** He pulled his money after a missed wish. Winning him back costs more hours. */
    var walkedAway: Boolean = false,
    /** Seasons he has given to the collective. */
    var yearsGiving: Int = 0,
)

@Serializable
enum class BoosterWish(val label: String) {
    IN_STATE_QB("Land an in-state quarterback"),
    FIVE_STAR("Sign a five-star recruit"),
    BEAT_RIVAL("Beat our rival"),
    NINE_WINS("Win at least nine games"),
    TOP_25_CLASS("Sign a top-25 class"),
    BOWL_GAME("Get bowl eligible (six wins)"),
    WIN_CONFERENCE("Win the conference title"),
    TOP_50_CLASS("Sign a top-50 class"),
    FOUR_STARS("Sign three four-star recruits"),
}

/** One NIL contract on the books: $K per year from [startSeason] for [years] seasons. */
@Serializable
class NilDeal(val playerName: String, val perYearK: Int, val startSeason: Int, val years: Int, val playerId: Int? = null) {
    fun covers(season: Int) = season >= startSeason && season < startSeason + years
}

/** A current player asking for more NIL money before the portal window. */
@Serializable
class RaiseRequest(val playerId: Int, val askK: Int, var answer: Boolean? = null)

@Serializable
enum class PortalStage { CLOSED, KEEP, OPEN, DONE }

@Serializable
class RecruitingState(
    val season: Int,
    val prospects: MutableList<Prospect> = mutableListOf(),
    val board: MutableList<Int> = mutableListOf(),
    var hoursLeft: Int = 0,
    var hoursPerWeek: Int = 50,
    /** This cycle's NIL money for new deals, in $K. */
    var nilPoolK: Int = 0,
    val deals: MutableList<NilDeal> = mutableListOf(),
    val boosters: MutableList<Booster> = mutableListOf(),
    /** Staff spend any hours you leave unused each week (on by default). */
    var staffHandlesRecruiting: Boolean = true,
    var staffHandlesNil: Boolean = true,
    /** Max yearly NIL the staff may offer one player, in $K. */
    var staffNilLimitK: Int = 400,
    val weekLog: MutableList<String> = mutableListOf(),
    var earlySigningDone: Boolean = false,
    var signingDayDone: Boolean = false,
    var portalStage: PortalStage = PortalStage.CLOSED,
    var portalRound: Int = 0,
    val raises: MutableList<RaiseRequest> = mutableListOf(),
    val departing: MutableList<Int> = mutableListOf(),
    var nextId: Int = 1,
    /** Fourth-year seniors who move on instead of using their fifth season, once decided in January ([FifthYears]). */
    val movingOn: MutableList<Int> = mutableListOf(),
    var fifthYearsDecided: Boolean = false,
    /** Save v23: this cycle's junior college and international prospects have been added. */
    var extrasAdded: Boolean = false,
    /** Booster bonuses won after signing day, added to next cycle's pool ($K). */
    var bonusNextK: Int = 0,
    /** This cycle's Signing Day shows (early period in December, National Signing Day in February). Added in save v45. */
    val shows: MutableList<SigningShow> = mutableListOf(),
)

/**
 * Recruiting, the transfer portal and NIL, following docs/design/recruiting.md.
 * Weekly hours, motives and interest; hidden ratings until scouted; offers and commitments that can flip;
 * multi-year NIL deals against a yearly pool plus boosters; early and late signing; a January portal window.
 */
object Recruiting {
    const val ROSTER_LIMIT = 105
    const val BOARD_LIMIT = 35
    private const val POOL_SIZE = 420
    private const val PORTAL_SIZE = 90
    const val COMMIT_LEVEL = 620
    private const val COMMIT_LEAD = 110

    fun state(c: Career): RecruitingState {
        val r = c.recruiting
        if (r != null && r.season == c.season) {
            // A save from before v23: add this cycle's JUCO and international prospects if the class is still open.
            if (!r.extrasAdded) {
                r.extrasAdded = true
                if (!r.earlySigningDone && r.portalStage == PortalStage.CLOSED) addExtras(c, r)
            }
            return r
        }
        val fresh = newCycle(c)
        c.recruiting = fresh
        return fresh
    }

    fun ownsPosition(role: Role, pos: Position) = when (role) {
        Role.HC -> true
        Role.OC -> pos.side == Side.OFFENSE
        Role.DC -> pos.side == Side.DEFENSE
    }

    // ---------- the yearly cycle ----------

    private fun newCycle(c: Career): RecruitingState {
        val rng = Random(c.worldSeed * 13 + c.season)
        val info = c.userTeam
        val st = RecruitingState(season = c.season, hoursPerWeek = if (c.role == Role.HC) 50 else 25)
        st.hoursLeft = st.hoursPerWeek
        st.nilPoolK = nilPool(c)
        val fresh = boosters(info.school, rng, c)
        val alumni = Pros.alumniBoosters(c, (c.userTeam.nilBudget.takeIf { it > 0 } ?: 3.0) * 1000 * 0.04, rng)
        // The same boosters stay with the program from year to year (a new school's list starts empty).
        val previous = c.recruiting?.takeIf { it.season < c.season }
        val kept = previous?.boosters.orEmpty()
        st.boosters += kept.ifEmpty { fresh }
        st.boosters += alumni.filter { a -> st.boosters.none { it.proId == a.proId || it.name == a.name } }
        // Last year's booster bonuses (or a gift cut after it was promised, taken out of this pool; never below zero).
        st.nilPoolK = (st.nilPoolK + (previous?.bonusNextK ?: 0)).coerceAtLeast(0)
        Boosters.newSeasonWishes(c, st)
        // Old deals carry over from the previous cycle.
        c.recruiting?.deals?.filter { it.covers(c.season) || it.startSeason > c.season }?.let { st.deals += it }
        generatePool(c, st, rng)
        addExtras(c, st)
        st.extrasAdded = true
        return st
    }

    /** NIL money available for new deals this cycle ($K): a share of the school's pool, more after winning. */
    fun nilPool(c: Career): Int {
        val info = c.userTeam
        val pool = if (info.nilBudget > 0) info.nilBudget else 2.0 + c.userSeason.prestige * 0.15
        val winBonus = 1.0 + ((c.history.lastOrNull()?.wins ?: 6) - 6) * 0.03
        return (pool * 1000 * 0.28 * winBonus).roundToInt()
    }

    fun committedK(st: RecruitingState, season: Int) = st.deals.filter { it.covers(season) }.sumOf { it.perYearK }

    /**
     * Money left for new deals this cycle: the pool plus pitched boosters, minus deals already signed for next
     * season and NIL promised in open offers that could still turn into commitments.
     */
    fun nilLeftK(c: Career): Int = nilLeftK(c, state(c))

    /** [nilLeftK] for a given cycle (does not start a new one). */
    internal fun nilLeftK(c: Career, st: RecruitingState): Int {
        val boosters = st.boosters.filter { it.pitched }.sumOf { it.yearlyK }
        val newThisCycle = st.deals.filter { it.startSeason == c.season + 1 }.sumOf { it.perYearK }
        return st.nilPoolK + boosters - newThisCycle - openOfferNilK(c, st)
    }

    /** NIL promised in your offers to players who haven't committed anywhere yet (or committed to you, deal not yet on the books). */
    private fun openOfferNilK(c: Career, st: RecruitingState): Int =
        st.prospects.filter { p -> c.userTeamId in p.offers && p.userNil > 0 && p.fromTeam != c.userTeamId && (p.committedTo == null || p.committedTo == c.userTeamId) && !hasDeal(c, st, p) && !(p.signed && p.committedTo != c.userTeamId) }
            .sumOf { it.userNil }

    private fun hasDeal(c: Career, st: RecruitingState, p: Prospect) = st.deals.any { it.playerId == null && it.playerName == p.name && it.startSeason == c.season + 1 }

    /**
     * Keep next season's NIL deals in step with the commitments: a deal for every player committed to you (at his
     * current NIL, so a later raise is on the books), and none for a recruit who flipped and isn't coming.
     */
    fun syncDeals(c: Career, st: RecruitingState = state(c)) {
        val next = c.season + 1
        val mine = st.prospects.filter { it.committedTo == c.userTeamId && it.fromTeam != c.userTeamId }
        val mineNames = mine.map { it.name }.toSet()
        st.deals.removeAll { it.playerId == null && it.startSeason == next && it.playerName !in mineNames && st.prospects.any { p -> p.name == it.playerName } }
        for (p in mine) {
            val i = st.deals.indexOfFirst { it.playerId == null && it.playerName == p.name && it.startSeason == next }
            if (p.userNil <= 0) { if (i >= 0) st.deals.removeAt(i); continue }
            val deal = NilDeal(p.name, p.userNil, next, p.dealYears())
            if (i < 0) st.deals += deal else if (st.deals[i].perYearK != p.userNil) st.deals[i] = deal
        }
    }

    private fun boosters(school: String, rng: Random, c: Career): List<Booster> {
        val biz = listOf("Auto Group", "Homes", "Energy", "Insurance", "Law Firm", "Steakhouse", "Construction", "Bank", "Logistics", "Dealerships")
        val base = (c.userTeam.nilBudget.takeIf { it > 0 } ?: 3.0) * 1000 * 0.04
        return List(3) {
            val last = Names.last[rng.nextInt(Names.last.size)]
            Booster("${Names.first[rng.nextInt(Names.first.size)]} $last", "$last ${biz[rng.nextInt(biz.size)]}",
                (base * (0.6 + rng.nextDouble())).roundToInt(), BoosterWish.entries[rng.nextInt(BoosterWish.entries.size)])
        }
    }

    /** States weighted by where real players come from (counted from the real rosters in the data pack). */
    private val stateWeights: List<Pair<String, Int>> by lazy {
        DataPackLoader.rosters().values.flatten().map { it.st }.filter { it.length == 2 }.groupingBy { it }.eachCount().toList()
            .ifEmpty { listOf("TX" to 10, "FL" to 9, "CA" to 8, "GA" to 7, "OH" to 4) }
    }

    private fun pickState(rng: Random): String {
        val total = stateWeights.sumOf { it.second }
        var r = rng.nextInt(total)
        for ((s, w) in stateWeights) { r -= w; if (r < 0) return s }
        return stateWeights.first().first
    }

    private val positionMix = listOf(
        Position.QB to 7, Position.RB to 8, Position.WR to 15, Position.TE to 6, Position.OL to 16,
        Position.DL to 15, Position.LB to 10, Position.CB to 11, Position.S to 8, Position.K to 1, Position.P to 1,
    )

    private fun pickPos(rng: Random): Position {
        var r = rng.nextInt(positionMix.sumOf { it.second })
        for ((p, w) in positionMix) { r -= w; if (r < 0) return p }
        return Position.WR
    }

    private fun generatePool(c: Career, st: RecruitingState, rng: Random) {
        val taken = st.prospects.mapTo(HashSet()) { it.name }
        repeat(POOL_SIZE) { i ->
            val stars = when {
                i < 32 -> 5
                i < 32 + 150 -> 4
                i < 32 + 150 + 190 -> 3
                else -> 2
            }
            st.prospects += makeProspect(c, st, rng, stars, transfer = false, taken = taken)
        }
        st.prospects.sortByDescending { it.stars * 100 + it.trueOverall }
        st.prospects.forEachIndexed { i, p -> p.nationalRank = i + 1 }
        // Computer schools show interest: elite prospects draw elite programs, everyone draws nearby schools.
        for (p in st.prospects) seedRivals(c, p, rng)
        // June: your summer camp, then the summer commitments it helps produce.
        RecruitingTrail.summerCamp(c, st)
        summerCommits(c, st, rng)
    }

    /** A name no other prospect this cycle has (NIL deals are kept by name): re-rolled with the same dice on a clash. */
    private fun freshName(rng: Random, first: List<String>, last: List<String>, taken: MutableSet<String>): Pair<String, String> {
        var f = first[rng.nextInt(first.size)]
        var l = last[rng.nextInt(last.size)]
        var guard = 0
        while ("$f $l" in taken && guard++ < 30) {
            f = first[rng.nextInt(first.size)]
            l = last[rng.nextInt(last.size)]
        }
        taken += "$f $l"
        return f to l
    }

    private fun makeProspect(c: Career, st: RecruitingState, rng: Random, stars: Int, transfer: Boolean, fromTeam: String = "", taken: MutableSet<String> = HashSet()): Prospect {
        val pos = pickPos(rng)
        val talent = when (stars) {
            5 -> rng.nextInt(70, 79); 4 -> rng.nextInt(63, 72); 3 -> rng.nextInt(55, 65); else -> rng.nextInt(47, 57)
        } + (if (transfer) rng.nextInt(4, 12) else 0)
        val state = pickState(rng)
        val base = RosterGen.recruit(0, pos, talent, state, rng)
        // Hidden gems and busts.
        val potential = when {
            stars <= 3 && rng.nextInt(100) < 6 -> (base.overall + rng.nextInt(22, 32)).coerceAtMost(99)
            stars >= 4 && rng.nextInt(100) < 8 -> (base.overall + rng.nextInt(2, 8)).coerceAtMost(99)
            else -> (base.overall + rng.nextInt(8, 24)).coerceAtMost(99)
        }
        val year = if (transfer) listOf(ClassYear.SO, ClassYear.JR, ClassYear.SR)[rng.nextInt(3)] else ClassYear.FR
        val id = st.nextId++
        val (fn, ln) = freshName(rng, Names.first, Names.last, taken)
        val player = base.copy(
            id = -id, firstName = fn, lastName = ln,
            potential = max(potential, base.overall), year = year,
            // Many senior transfers are graduate transfers in their fifth and last season.
            fifthYear = year == ClassYear.SR && id % 2 == 0,
            height = heightFor(pos, rng), weight = weightFor(pos, rng),
        )
        val motives = Motive.entries.shuffled(rng).take(2 + rng.nextInt(2))
        val nilCares = Motive.NIL in motives
        val ask = when (stars) {
            5 -> rng.nextInt(700, 1500); 4 -> rng.nextInt(220, 600); 3 -> rng.nextInt(40, 160); else -> rng.nextInt(8, 40)
        }.let { (it * (if (pos == Position.QB) 1.6 else 1.0) * (if (nilCares) 1.3 else 0.9) * (if (transfer) 1.2 else 1.0)).roundToInt() }
        return Prospect(id, player, stars, motives, scouted = if (transfer) 3 else 0, nilAsk = ask, transfer = transfer, fromTeam = fromTeam)
    }

    // ---------- junior college and international prospects ----------

    /**
     * Adds the cycle's junior college transfers, Australian punters and other international prospects
     * (counts and places from datapack/recruit_origins.json). Uses its own dice, so the high school class
     * is exactly the same as before this feature.
     */
    fun addExtras(c: Career, st: RecruitingState) {
        val pack = DataPackLoader.recruitOrigins()
        val rng = Random(c.worldSeed * 29 + c.season * 7 + 3)
        val made = mutableListOf<Prospect>()
        val taken = st.prospects.mapTo(HashSet()) { it.name }
        if (pack.jucos.isNotEmpty()) repeat(pack.jucoPerCycle) { made += makeJuco(st, rng, pack.jucos, taken) }
        pack.kickingAcademy?.let { a -> repeat(pack.kickingPerCycle) { made += makeKicker(st, rng, a, taken) } }
        if (pack.countries.isNotEmpty()) repeat(pack.internationalPerCycle) { made += makeInternational(st, rng, pack.countries, taken) }
        made.filter { it.juco }.sortedByDescending { it.stars * 100 + it.trueOverall }.forEachIndexed { i, p -> p.originRank = i + 1 }
        for (p in made) seedRivals(c, p, rng)
        st.prospects += made
    }

    private fun <T> weighted(rng: Random, items: List<T>, weight: (T) -> Int): T {
        var r = rng.nextInt(items.sumOf { weight(it).coerceAtLeast(1) })
        for (it in items) { r -= weight(it).coerceAtLeast(1); if (r < 0) return it }
        return items.last()
    }

    /** NIL asks for older recruits run lower than for high schoolers of the same stars (fewer bidders). */
    private fun askFor(stars: Int, pos: Position, motives: List<Motive>, rng: Random, factor: Double): Int =
        (when (stars) { 5 -> rng.nextInt(500, 1000); 4 -> rng.nextInt(150, 400); 3 -> rng.nextInt(30, 120); else -> rng.nextInt(6, 30) } *
            (if (pos == Position.QB) 1.5 else 1.0) * (if (Motive.NIL in motives) 1.3 else 0.9) * factor).roundToInt().coerceAtLeast(5)

    /**
     * A junior college player: two to four stars (a five-star is rare), already better than a high schooler of the same
     * stars, but with less growth left. Most arrive as juniors with two seasons to play; some as sophomores with three.
     * His college film means scouting starts one step in. He always wants to play right away.
     */
    private fun makeJuco(st: RecruitingState, rng: Random, jucos: List<com.pocketcoach.engine.model.PackJuco>, taken: MutableSet<String>): Prospect {
        val school = weighted(rng, jucos) { it.weight }
        val stars = when (rng.nextInt(100)) { in 0..1 -> 5; in 2..19 -> 4; in 20..69 -> 3; else -> 2 }
        val pos = pickPos(rng).let { if (it == Position.K || it == Position.P) Position.DL else it }
        val talent = when (stars) {
            5 -> rng.nextInt(74, 81); 4 -> rng.nextInt(68, 75); 3 -> rng.nextInt(62, 69); else -> rng.nextInt(55, 62)
        }
        // Many JUCO players are from the junior college's own region; the rest came from anywhere.
        val home = if (rng.nextInt(100) < 45) school.state else pickState(rng)
        val base = RosterGen.recruit(0, pos, talent, home, rng)
        val year = if (rng.nextInt(100) < 75) ClassYear.JR else ClassYear.SO
        val id = st.nextId++
        val (fn, ln) = freshName(rng, Names.first, Names.last, taken)
        val player = base.copy(
            id = -id, firstName = fn, lastName = ln,
            potential = (base.overall + rng.nextInt(2, 11)).coerceAtMost(99), year = year,
            height = heightFor(pos, rng), weight = weightFor(pos, rng),
        )
        val motives = (listOf(Motive.PLAYING_TIME) + Motive.entries.filter { it != Motive.PLAYING_TIME }.shuffled(rng).take(1 + rng.nextInt(2)))
        return Prospect(id, player, stars, motives, scouted = 1, nilAsk = askFor(stars, pos, motives, rng, 0.8),
            origin = RecruitOrigin.JUCO, fromSchool = "${school.name} (${school.state})", age = if (year == ClassYear.JR) rng.nextInt(20, 22) else rng.nextInt(19, 21))
    }

    /**
     * An Australian punter (sometimes a kicker) from a punting academy: older (21 to 26) and polished from years of
     * Australian rules football, so he can start right away, yet still a freshman with four seasons to play.
     * The academy sends film, so scouting starts two steps in.
     */
    private fun makeKicker(st: RecruitingState, rng: Random, a: com.pocketcoach.engine.model.PackCountry, taken: MutableSet<String>): Prospect {
        val pos = if (rng.nextInt(100) < 85) Position.P else Position.K
        val stars = if (rng.nextInt(100) < 25) 3 else 2
        val talent = rng.nextInt(64, 79)
        val base = RosterGen.recruit(0, pos, talent, a.code, rng)
        val id = st.nextId++
        val first = a.first.ifEmpty { Names.first }
        val last = a.last.ifEmpty { Names.last }
        val (fn, ln) = freshName(rng, first, last, taken)
        val player = base.copy(
            id = -id, firstName = fn, lastName = ln,
            potential = (base.overall + rng.nextInt(3, 11)).coerceAtMost(99), year = ClassYear.FR,
            height = rng.nextInt(72, 78), weight = rng.nextInt(195, 225),
        )
        val motives = Motive.entries.filter { it != Motive.PROXIMITY }.shuffled(rng).take(2 + rng.nextInt(2))
        return Prospect(id, player, stars, motives, scouted = 2, nilAsk = askFor(stars, pos, motives, rng, 0.7),
            origin = RecruitOrigin.INTERNATIONAL, fromSchool = a.name, country = a.country, age = rng.nextInt(21, 27))
    }

    /**
     * Other international prospects (Canada most often, then Europe's NFL academies, Nigeria and rugby converts):
     * mostly big linemen and tight ends, raw today with plenty of upside, and hard to scout.
     */
    private fun makeInternational(st: RecruitingState, rng: Random, countries: List<com.pocketcoach.engine.model.PackCountry>, taken: MutableSet<String>): Prospect {
        val country = weighted(rng, countries) { it.weight }
        val pos = country.positions.mapNotNull { n -> Position.entries.firstOrNull { it.name == n } }.ifEmpty { listOf(Position.OL) }
            .let { it[rng.nextInt(it.size)] }
        val stars = when (rng.nextInt(100)) { in 0..9 -> 4; in 10..54 -> 3; else -> 2 }
        val talent = when (stars) { 4 -> rng.nextInt(58, 66); 3 -> rng.nextInt(51, 59); else -> rng.nextInt(44, 52) }
        val base = RosterGen.recruit(0, pos, talent, country.code, rng)
        val id = st.nextId++
        val first = country.first.ifEmpty { Names.first }
        val last = country.last.ifEmpty { Names.last }
        val big = pos == Position.OL || pos == Position.DL || pos == Position.TE
        val (fn, ln) = freshName(rng, first, last, taken)
        val player = base.copy(
            id = -id, firstName = fn, lastName = ln,
            potential = (base.overall + rng.nextInt(16, 31)).coerceAtMost(99), year = ClassYear.FR,
            height = heightFor(pos, rng) + (if (big) rng.nextInt(0, 3) else 0), weight = weightFor(pos, rng) + (if (big) rng.nextInt(0, 15) else 0),
        )
        val motives = Motive.entries.filter { it != Motive.PROXIMITY }.shuffled(rng).take(2 + rng.nextInt(2))
        return Prospect(id, player, stars, motives, scouted = 0, nilAsk = askFor(stars, pos, motives, rng, 0.7),
            origin = RecruitOrigin.INTERNATIONAL, fromSchool = country.pathway, country = country.name, age = rng.nextInt(18, 21))
    }

    private fun heightFor(pos: Position, rng: Random) = when (pos) {
        Position.OL, Position.DL -> rng.nextInt(74, 79); Position.QB, Position.TE -> rng.nextInt(73, 78)
        Position.WR, Position.LB, Position.S -> rng.nextInt(70, 76); else -> rng.nextInt(68, 74)
    }

    private fun weightFor(pos: Position, rng: Random) = when (pos) {
        Position.OL -> rng.nextInt(290, 330); Position.DL -> rng.nextInt(250, 310); Position.TE -> rng.nextInt(230, 255)
        Position.LB -> rng.nextInt(215, 240); Position.QB -> rng.nextInt(195, 225); Position.RB -> rng.nextInt(195, 220)
        Position.K, Position.P -> rng.nextInt(175, 205); else -> rng.nextInt(175, 200)
    }

    private fun seedRivals(c: Career, p: Prospect, rng: Random) {
        val candidates = c.teams.filter { it.id != c.userTeamId }
        val n = 3 + rng.nextInt(3)
        val weights = candidates.map { t -> t.id to schoolWeight(c, t.id, p) }
        val picked = mutableSetOf<String>()
        repeat(n) {
            val total = weights.filter { it.first !in picked }.sumOf { it.second }
            var r = rng.nextDouble() * total
            for ((id, w) in weights) {
                if (id in picked) continue
                r -= w
                if (r <= 0) { picked += id; break }
            }
        }
        for (id in picked) {
            p.interest[id] = rng.nextInt(60, 260)
            if (rng.nextInt(100) < 55 + p.stars * 5) p.offers += id
        }
        p.interest.putIfAbsent(c.userTeamId, (if (c.info(c.userTeamId).state == p.state) rng.nextInt(80, 200) else rng.nextInt(0, 90)) + RecruitingTrail.startBonus(c, p))
    }

    /** How well a prospect's star level matches a school of this strength (team rating or recruiting pull). */
    fun tierFit(stars: Int, strength: Double): Double = when (stars) {
        5 -> ((strength - 80) / 4).coerceAtLeast(0.05)
        4 -> ((strength - 72) / 6).coerceAtLeast(0.1)
        3 -> 1.0 - abs(strength - 72) / 40
        else -> ((80 - strength) / 10).coerceAtLeast(0.1)
    }.coerceAtLeast(0.02)

    /** How likely a school is to chase a prospect: talent tier match, more for in-state kids. */
    private fun schoolWeight(c: Career, id: String, p: Prospect): Double {
        val info = c.info(id)
        val t = c.ts(id)
        // Computer schools recruit at their pull (prestige, current team, brand, recent finishes, head coach, NIL).
        val strength = if (id != c.userTeamId && t != null) League.recruitPull(c, id) else (t?.rating?.takeIf { it > 0 } ?: info.overall).toDouble()
        val tierFit = tierFit(p.stars, strength)
        val near = if (info.state == p.state) 3.0 else 1.0
        // Pipelines: where the school's real roster comes from (your own pipelines for your school).
        val pipe = if (id == c.userTeamId) 1.0 + RecruitingTrail.pipeline(c, p.state) / 100.0 else RecruitingTrail.aiPipelineFactor(id, p.state)
        return tierFit * near * pipe
    }

    /**
     * Summer commitments: by the time the season starts, about a third of real recruits have committed.
     * The user's school gets its share too (its staff recruited all summer).
     */
    private fun summerCommits(c: Career, st: RecruitingState, rng: Random) {
        val userCap = 7 + c.userSeason.prestige / 12
        var userCount = 0
        // The summer staff spend at most half of this cycle's NIL money, so the season starts in the black.
        var budget = st.nilPoolK / 2
        for (p in st.prospects) {
            if (rng.nextInt(100) >= 22 + p.stars * 4) continue
            val userW = schoolWeight(c, c.userTeamId, p) * 0.8 * (if (p.campAttended) 1.6 else 1.0)
            val affordable = (p.nilAsk * 0.9).roundToInt() <= budget && classRoom(c, st) > 0
            val options = p.interest.keys.filter { it in p.offers }.map { it to schoolWeight(c, it, p) } +
                (if (userCount < userCap && affordable) listOf(c.userTeamId to userW) else emptyList())
            val total = options.sumOf { it.second }
            if (total <= 0) continue
            var r = rng.nextDouble() * total
            val pick = options.firstOrNull { r -= it.second; r <= 0 }?.first ?: continue
            if (pick == c.userTeamId) {
                userCount++
                p.offers += pick
                p.userNil = (p.nilAsk * 0.9).roundToInt()
                budget -= p.userNil
                st.board += p.id
                if (st.deals.none { it.playerName == p.name }) st.deals += NilDeal(p.name, p.userNil, c.season + 1, p.dealYears())
            }
            p.committedTo = pick
            p.interest[pick] = 700
        }
    }

    // ---------- school grades on each motive (0..100) ----------

    fun grade(c: Career, schoolId: String, p: Prospect, m: Motive): Int {
        val info = c.info(schoolId)
        val ts = c.ts(schoolId)
        val rating = ts?.rating?.takeIf { it > 0 } ?: info.overall
        return when (m) {
            Motive.PLAYING_TIME -> if (schoolId == c.userTeamId) playingTimeGrade(c, p) else (100 - (rating - 60) * 2).coerceIn(25, 95)
            Motive.PROXIMITY -> when {
                info.state == p.state -> 100
                neighbors(info.state, p.state) -> 70
                else -> 30
            }
            Motive.NIL -> if (schoolId == c.userTeamId) nilGrade(p) else ((info.nilBudget.takeIf { it > 0 } ?: 3.0) * 4.5).toInt().coerceIn(15, 98)
            Motive.CONTENDER -> ((rating - 60) * 2.8).toInt().coerceIn(10, 99) + (if ((ts?.rank ?: 0) in 1..10) 5 else 0)
            Motive.ACADEMICS -> (40 + (abs(schoolId.hashCode()) % 45) + info.brand / 10).coerceIn(30, 99)
            Motive.COACH -> if (schoolId == c.userTeamId) (c.reputation / 2 + 25 + p.calls * 6).coerceIn(20, 99) else 55 + (abs((schoolId + p.id).hashCode()) % 30)
            Motive.FACILITIES -> if (schoolId == c.userTeamId) Facilities.grade(c) else info.facilities
            Motive.PRO_PIPELINE -> Pros.pipelineGrade(c, schoolId)
            Motive.CONFERENCE -> if (info.conference in Postseason.POWER4) 90 else if (info.conference == "Independent") 75 else 45
        }
    }

    private fun playingTimeGrade(c: Career, p: Prospect): Int {
        val atPos = c.roster.filter { it.position == p.position }.sortedByDescending { it.overall }
        val starters = RosterGen.startersAt(p.position)
        val bar = atPos.getOrNull(starters - 1)?.overall ?: 0
        val seniors = atPos.take(starters).count { it.year == ClassYear.SR }
        return (60 + (p.trueOverall + 6 - bar) * 3 + seniors * 12).coerceIn(10, 99)
    }

    private fun nilGrade(p: Prospect): Int {
        if (p.userTotal <= 0) return 15
        val best = max(p.topRivalNil, p.nilAsk)
        return (55 + (p.userTotal - best) * 100 / max(best, 1)).coerceIn(10, 99)
    }

    private val regions = listOf(
        setOf("TX", "OK", "LA", "AR", "NM"), setOf("FL", "GA", "AL", "SC"), setOf("CA", "AZ", "NV", "OR", "WA", "UT", "HI"),
        setOf("OH", "MI", "IN", "PA", "KY", "WV", "IL"), setOf("NC", "VA", "MD", "DC", "TN", "SC"), setOf("MS", "AL", "TN", "LA"),
        setOf("NY", "NJ", "CT", "MA", "PA", "DE"), setOf("IA", "NE", "KS", "MO", "MN", "WI", "ND", "SD"), setOf("CO", "WY", "ID", "MT", "UT"),
    )

    internal fun neighbors(a: String, b: String) = regions.any { a in it && b in it }

    /** How well a school fits a prospect overall (0.2..1.0). */
    fun fit(c: Career, schoolId: String, p: Prospect): Double =
        (p.motives.map { grade(c, schoolId, p, it) }.average() / 100.0).coerceIn(0.2, 1.0)

    // ---------- user actions ----------

    fun canAct(c: Career, p: Prospect, a: RecruitAction): String? {
        val st = state(c)
        if (p.signed) return "Already signed"
        if (p.fromTeam == c.userTeamId) return "He's leaving your program"
        if (p.committedTo != null && p.committedTo != c.userTeamId && a != RecruitAction.SCOUT && a != RecruitAction.CALL && a != RecruitAction.OFFER) return "Committed elsewhere"
        if (st.hoursLeft < RecruitingTrail.hoursFor(c, a)) return "Not enough hours"
        if (!ownsPosition(c.role, p.position)) return "Not your side of the ball"
        val period = RecruitingTrail.period(c)
        return when (a) {
            RecruitAction.SCOUT -> if (p.scouted >= 3) "Fully scouted" else null
            RecruitAction.OFFER -> if (c.userTeamId in p.offers) "Already offered" else if (openSpots(c) <= 0) "No roster spots left" else null
            RecruitAction.VISIT -> when {
                p.visited -> "Already visited"
                p.visitWeek > 0 -> "Visit set for week ${p.visitWeek}"
                c.userTeamId !in p.offers -> "Offer him first"
                period == RecruitPeriod.DEAD -> "Dead period: no visits"
                else -> null
            }
            RecruitAction.IN_HOME -> when {
                p.inHome -> "Already visited his home"
                p.transfer -> "Transfers don't get in-home visits"
                c.userTeamId !in p.offers -> "Offer him first"
                period != RecruitPeriod.CONTACT -> "Only in a contact period"
                else -> null
            }
            RecruitAction.RAISE_NIL -> if (c.userTeamId !in p.offers) "Offer him first" else if (nilLeftK(c) <= 0 && RevenueShare.nextRoomK(c) <= 0) "No money left" else null
            RecruitAction.CALL -> null
        }
    }

    /**
     * Roster spots left (105-man limit) after seniors, early NFL entries and departing transfers leave, counting
     * commits and signees and the open offers likely to turn into a commitment (where you lead the race). A recruit
     * can't commit to you once the class is full ([classRoom]), so a class never overfills.
     */
    fun openSpots(c: Career): Int {
        val st = state(c)
        val leading = st.prospects.count { p ->
            p.fromTeam != c.userTeamId && p.committedTo == null && !p.signed && c.userTeamId in p.offers &&
                (p.interest[c.userTeamId] ?: 0) >= (p.interest.filterKeys { it != c.userTeamId }.values.maxOrNull() ?: 0)
        }
        return classRoom(c) - leading
    }

    /** Scholarships left for new commitments: the 105 limit minus players staying and players already committed. */
    fun classRoom(c: Career, st: RecruitingState = state(c)): Int {
        val turningPro = Pros.declaredJuniorIds(c)
        val gone = FifthYears.movingOn(c)
        val staying = c.roster.count { FifthYears.hasYearLeft(it, gone) && it.id !in st.departing && it.id !in turningPro }
        val committed = st.prospects.count { it.fromTeam != c.userTeamId && it.committedTo == c.userTeamId }
        return ROSTER_LIMIT - staying - committed
    }

    /** Why a new NIL figure doesn't fit what's left, or null. [newNilK] replaces whatever he's already been offered. */
    fun nilProblem(c: Career, p: Prospect, newNilK: Int): String? {
        val already = if (c.userTeamId in p.offers) p.userNil else 0
        val left = nilLeftK(c)
        return if (newNilK - already > left) "Not enough NIL money left (${money(left.coerceAtLeast(0))} to offer)" else null
    }

    /** Why a revenue-share figure doesn't fit under next season's budget, or null. */
    fun revProblem(c: Career, p: Prospect, newRevK: Int): String? {
        if (newRevK > 0 && !RevenueShare.pays(c.userTeam)) return RevenueShare.rules.notPayingReason
        val already = if (c.userTeamId in p.offers) p.userRev else 0
        val left = RevenueShare.nextRoomK(c)
        return if (newRevK - already > left) "Not enough revenue-share room next season (${money(left.coerceAtLeast(0))} left)" else null
    }

    /** Why NIL Go would refuse a booster deal this big, or null. */
    fun nilGoProblem(c: Career, p: Prospect, newNilK: Int): String? {
        val limit = RevenueShare.nilGoLimitK(c, p)
        return if (newNilK > limit) "NIL Go won't clear booster money above ${money(limit)} a year for him. Put the rest in school pay." else null
    }

    /** Do an action. Returns a short result line for the screen. */
    /**
     * [visitWeek]: for an official visit during the season, the week of the home game he visits for (the boost comes
     * after that game, bigger after a big win). Null = a campus visit right now, with no game.
     * [revOfferK]: the school-pay (revenue share) part of an offer or raise, on top of [nilOfferK].
     */
    fun act(c: Career, p: Prospect, a: RecruitAction, nilOfferK: Int? = null, visitWeek: Int? = null, revOfferK: Int? = null): String {
        canAct(c, p, a)?.let { return it }
        val st = state(c)
        // The money has to be there: a new offer or a raise can't spend more than is left.
        val (newRev, newNil) = when (a) {
            RecruitAction.OFFER -> if (nilOfferK == null && revOfferK == null) {
                if (p.userTotal > 0) p.userRev to p.userNil else suggestedSplit(c, p, suggestedNil(p))
            } else (revOfferK ?: 0) to (nilOfferK ?: 0)
            RecruitAction.RAISE_NIL -> if (nilOfferK == null && revOfferK == null) {
                suggestedSplit(c, p, (p.userTotal * 1.2).roundToInt().coerceAtLeast(p.userTotal + 10))
            } else (revOfferK ?: p.userRev) to (nilOfferK ?: p.userNil)
            else -> null to null
        }
        if (newRev != null && newNil != null) {
            if (a == RecruitAction.RAISE_NIL && newRev + newNil <= p.userTotal) return "That isn't a raise: offer more than ${money(p.userTotal)} a year."
            revProblem(c, p, newRev.coerceAtLeast(0))?.let { return it }
            nilProblem(c, p, newNil.coerceAtLeast(0))?.let { return it }
            nilGoProblem(c, p, newNil.coerceAtLeast(0))?.let { return it }
        }
        // OC/DC: the head coach signs off on offers and money.
        if ((a == RecruitAction.OFFER || a == RecruitAction.RAISE_NIL) && c.role != Role.HC) {
            val approve = 70 + (c.reputation - 40) / 2 + (if (((newRev ?: 0) + (newNil ?: 0)) <= p.nilAsk * 1.2) 10 else -15)
            if (Random(c.worldSeed + p.id * 31L + c.week).nextInt(100) >= approve) {
                st.hoursLeft -= 1
                return "The head coach turned it down: not in the budget right now."
            }
        }
        st.hoursLeft -= RecruitingTrail.hoursFor(c, a)
        val fit = fit(c, c.userTeamId, p)
        val visitGame = if (a == RecruitAction.VISIT && visitWeek != null) RecruitingTrail.visitGames(c).firstOrNull { it.week == visitWeek } else null
        val add = when (a) {
            RecruitAction.CALL -> { p.calls++; 30 }
            RecruitAction.SCOUT -> { p.scouted++; 8 }
            RecruitAction.OFFER -> {
                p.offers += c.userTeamId
                if (st.board.size < BOARD_LIMIT && p.id !in st.board) st.board += p.id
                p.userNil = newNil!!.coerceAtLeast(0)
                p.userRev = newRev!!.coerceAtLeast(0)
                90
            }
            RecruitAction.VISIT -> if (visitGame != null) { p.visitWeek = visitGame.week; 15 } else {
                p.visited = true; (160 * Facilities.visitFactor(c, false)).roundToInt()
            }
            RecruitAction.IN_HOME -> { p.inHome = true; p.calls += 2; RecruitingTrail.inHomeGain(c, p) }
            RecruitAction.RAISE_NIL -> { p.userNil = newNil!!.coerceAtLeast(0); p.userRev = newRev!!.coerceAtLeast(0); 25 }
        }
        // Pipelines help, a good position coach for his spot sells the school better, and a coach on his way out
        // (farewell season) recruits with less pull.
        val gain = (add * (0.45 + fit) * RecruitingTrail.pipelineFactor(c, p) * PositionCoaches.recruitingFactor(c, p.position) * Retirement.recruitingFactor(c)).roundToInt()
        p.interest[c.userTeamId] = ((p.interest[c.userTeamId] ?: 0) + gain).coerceAtMost(1000)
        checkCommit(c, p)
        // A raise for a player who already committed changes his deal on the books.
        if (a == RecruitAction.RAISE_NIL && p.committedTo == c.userTeamId) syncDeals(c, st)
        return when (a) {
            RecruitAction.SCOUT -> "Scouted: overall ${rangeText(p)}${if (p.potentialKnown()) ", potential ${p.player.potential}" else ""}."
            RecruitAction.OFFER -> "Offer made: ${money(p.userTotal)} a year (${money(p.userRev)} school pay, ${money(p.userNil)} NIL). Interest +$gain."
            RecruitAction.VISIT -> if (visitGame != null) "Official visit set for week ${visitGame.week} vs ${c.info(visitGame.opponentOf(c.userTeamId)).school}. The big boost comes after the game." else "Campus visit done. Interest +$gain."
            RecruitAction.IN_HOME -> "You sat in his family's living room. Interest +$gain."
            else -> "Interest +$gain."
        } + (if (p.committedTo == c.userTeamId) " HE COMMITS!" else "")
    }

    /** A total yearly offer that should win the money race: a little over his ask or the best rival offer. */
    fun suggestedNil(p: Prospect) = (max(p.nilAsk, p.topRivalNil) * 1.05).roundToInt()

    /**
     * Split a total yearly offer into school pay (revenue share) and booster NIL. Booster money goes first, up to
     * what NIL Go clears and what's left in the pool; school pay covers the rest while there's room next season.
     * Returns (revenue share, NIL) in $K.
     */
    fun suggestedSplit(c: Career, p: Prospect, totalK: Int, reserveRevK: Int = 0, reserveNilK: Int = 0): Pair<Int, Int> {
        val nilRoom = (nilLeftK(c) - reserveNilK + (if (c.userTeamId in p.offers) p.userNil else 0)).coerceAtLeast(0)
        val nil = minOf(totalK, RevenueShare.nilGoLimitK(c, p), nilRoom).coerceAtLeast(0)
        val revRoom = if (RevenueShare.pays(c.userTeam)) (RevenueShare.nextRoomK(c) - reserveRevK + (if (c.userTeamId in p.offers) p.userRev else 0)).coerceAtLeast(0) else 0
        val rev = min(totalK - nil, revRoom).coerceAtLeast(0)
        return rev to nil
    }

    /**
     * The NIL your staff put in an offer: the suggested figure (within your per-player limit when they handle NIL),
     * never more than is left after keeping a reserve for raises and the portal. Null = they can't afford him
     * (a recruit who cares about NIL won't take a lowball).
     */
    fun staffNil(c: Career, p: Prospect): Pair<Int, Int>? {
        val st = state(c)
        val open = st.portalStage == PortalStage.OPEN
        val nilReserve = if (open) 0 else (st.nilPoolK * 0.15).roundToInt()
        val revReserve = if (open) 0 else (RevenueShare.budgetK(c, c.season + 1) * 0.06).roundToInt()
        val want = if (st.staffHandlesNil) min(suggestedNil(p), st.staffNilLimitK) else suggestedNil(p)
        val split = suggestedSplit(c, p, want, revReserve, nilReserve)
        if (Motive.NIL in p.motives && split.first + split.second < p.nilAsk * 0.8) return null
        return split
    }

    fun addToBoard(c: Career, p: Prospect): Boolean {
        val st = state(c)
        if (p.id in st.board || st.board.size >= BOARD_LIMIT) return false
        st.board += p.id
        return true
    }

    fun removeFromBoard(c: Career, p: Prospect) { state(c).board.remove(p.id) }

    fun pitchHours(b: Booster) = if (b.walkedAway) 10 else 5

    fun pitchBooster(c: Career, b: Booster): String {
        val st = state(c)
        if (b.pitched) return "Already on board"
        val hours = pitchHours(b)
        if (st.hoursLeft < hours) return "Not enough hours"
        st.hoursLeft -= hours
        b.pitched = true
        if (b.walkedAway) { b.walkedAway = false; b.mood = 40 }
        Pros.markReturned(c, b.proId, "Donor to the ${c.userTeam.abbr} NIL collective (${c.season})")
        return "${b.name} adds ${money(b.yearlyK)} a year to the NIL pool."
    }

    fun rangeText(p: Prospect): String = p.overallRange().let { if (it.first == it.last) "${it.first}" else "${it.first}-${it.last}" }

    fun money(k: Int): String = if (k >= 1000) "$" + String.format("%.1fM", k / 1000.0) else "$${k}K"

    // ---------- weekly progress ----------

    private fun checkCommit(c: Career, p: Prospect) {
        if (p.signed) return
        val ranked = p.interest.entries.filter { it.key in p.offers }.sortedByDescending { it.value }
        val top = ranked.firstOrNull() ?: return
        val second = ranked.getOrNull(1)?.value ?: 0
        // No scholarship left: he can't commit to you.
        if (top.key == c.userTeamId && p.committedTo != c.userTeamId && p.fromTeam != c.userTeamId && classRoom(c) <= 0) return
        if (p.committedTo == null && top.value >= COMMIT_LEVEL && top.value - second >= COMMIT_LEAD) {
            // NIL-driven recruits won't commit to a lowball.
            if (top.key == c.userTeamId && Motive.NIL in p.motives && p.userTotal < p.nilAsk * 0.8) return
            p.committedTo = top.key
        } else if (p.committedTo != null && p.committedTo != top.key && top.value - (p.interest[p.committedTo!!] ?: 0) > COMMIT_LEAD * 2) {
            // Flip!
            p.committedTo = top.key
        }
    }

    /** End of an in-season week: staff work (if handed off), rivals recruit, commits and flips, hours reset. */
    const val TREND_WEEKS = 16

    fun weekly(c: Career) {
        val st = state(c)
        val rng = Random(c.worldSeed + c.season * 53L + c.week)
        val log = mutableListOf<String>()
        // Official visits for this week's game happen first (the game was just played).
        RecruitingTrail.hostVisits(c, st, log)
        if (st.staffHandlesRecruiting) staffWork(c, st)
        val won = c.schedule.lastOrNull { it.played && it.involves(c.userTeamId) }?.winnerId() == c.userTeamId
        // A fresh alternate uniform at home gets recruits talking (a small bump, mostly for kids on your board).
        val (buzz, buzzNote) = UniformDay.recruitBuzz(c)
        buzzNote?.let { log += it }
        for (p in st.prospects) {
            if (p.signed) continue
            val before = p.committedTo
            for ((id, v) in p.interest.toMap()) {
                if (id == c.userTeamId) {
                    // Winning keeps recruits warm; neglect cools them off.
                    val drift = (if (p.committedTo == id) (if (won) 6 else -2) else (if (won) 6 else -8) + (if (p.id in st.board) 0 else -4)) +
                        (if (p.id in st.board) buzz else buzz / 2)
                    p.interest[id] = (v + drift).coerceIn(0, 1000)
                } else {
                    val f = fit(c, id, p)
                    // Schools keep recruiting a committed kid, but slower: flips happen, they are not the norm.
                    val pace = if (p.committedTo != null && p.committedTo != id) 0.25 else 1.0
                    p.interest[id] = (v + (rng.nextInt(20, 70) * (0.4 + f) * pace).roundToInt()).coerceAtMost(1000)
                    if (id !in p.offers && rng.nextInt(100) < 4 + p.stars) p.offers += id
                    val bid = (p.nilAsk * (0.8 + rng.nextDouble() * 0.6) * (if (Motive.NIL in p.motives) 1.1 else 0.9) * RevenueShare.rivalPayFactor(c, id)).roundToInt()
                    if (id in p.offers) p.topRivalNil = max(p.topRivalNil, bid)
                }
            }
            checkCommit(c, p)
            if (p.id in st.board) recordTrend(c, p)
            if (p.id in st.board && before != p.committedTo) {
                log += when {
                    p.committedTo == c.userTeamId -> "${p.stars}★ ${p.position.label} ${p.name} committed to you!"
                    before == c.userTeamId -> "${p.name} flipped to ${c.info(p.committedTo!!).school}."
                    else -> "${p.stars}★ ${p.position.label} ${p.name} committed to ${c.info(p.committedTo!!).school}."
                }
            }
        }
        // Deals for new commits go on the books; recruits who flipped away take theirs with them.
        syncDeals(c, st)
        st.weekLog.clear()
        st.weekLog += log.take(8)
        st.hoursLeft = st.hoursPerWeek
    }

    /** Keep the last weeks of interest so the prospect screen can chart the race. */
    fun recordTrend(c: Career, p: Prospect) {
        p.trendYou += (p.interest[c.userTeamId] ?: 0) / 10
        p.trendTop += (p.interest.filterKeys { it != c.userTeamId }.values.maxOrNull() ?: 0) / 10
        while (p.trendYou.size > TREND_WEEKS) p.trendYou.removeAt(0)
        while (p.trendTop.size > TREND_WEEKS) p.trendTop.removeAt(0)
    }

    /** Staff spend the week's hours on the best available targets. */
    fun staffWork(c: Career, st: RecruitingState = state(c)) {
        // Keep enough live targets to fill the open spots (a real class is 20-25 signees).
        val live = st.board.count { id -> st.prospects.firstOrNull { it.id == id }?.let { it.committedTo == null && !it.signed } == true }
        // Staff aim for a class of up to 25 high schoolers and leave some spots for the portal.
        val classLeft = min(openSpots(c) - 6, 25 - st.prospects.count { it.committedTo == c.userTeamId && !it.transfer })
        if (classLeft <= 0) return
        val want = (classLeft * 2).coerceIn(6, BOARD_LIMIT)
        if (live < want && st.board.size < BOARD_LIMIT) {
            st.prospects.filter { it.committedTo == null && !it.transfer && ownsPosition(c.role, it.position) && it.id !in st.board }
                .sortedByDescending { fit(c, c.userTeamId, it) * 100 + it.stars * 20 - abs(it.trueOverall - League.userOverall(c) + 15) }
                .take(min(want - live, BOARD_LIMIT - st.board.size)).forEach { st.board += it.id }
        }
        // Drop prospects who committed elsewhere so the board stays useful.
        st.board.removeAll { id -> st.prospects.firstOrNull { it.id == id }?.let { it.committedTo != null && it.committedTo != c.userTeamId } == true }
        val targets = st.board.mapNotNull { id -> st.prospects.firstOrNull { it.id == id } }
            .filter { it.committedTo == null && !it.signed && ownsPosition(c.role, it.position) }
            .sortedByDescending { (it.interest[c.userTeamId] ?: 0) + it.stars * 40 }
        // One step for each target in priority order, then extra calls to the hottest leads.
        for (t in targets) {
            if (st.hoursLeft <= 0) break
            val action = when {
                c.userTeamId !in t.offers -> RecruitAction.OFFER
                !t.visited && t.visitWeek == 0 && (t.interest[c.userTeamId] ?: 0) >= 200 -> RecruitAction.VISIT
                !t.inHome && (t.interest[c.userTeamId] ?: 0) >= 300 && RecruitingTrail.period(c) == RecruitPeriod.CONTACT -> RecruitAction.IN_HOME
                t.scouted < 1 -> RecruitAction.SCOUT
                else -> RecruitAction.CALL
            }
            if (canAct(c, t, action) != null) continue
            val money = if (action == RecruitAction.OFFER) staffNil(c, t) ?: continue else null
            // Staff book official visits for the biggest home game left.
            val week = if (action == RecruitAction.VISIT) RecruitingTrail.visitGames(c).maxByOrNull { RecruitingTrail.gameAppeal(c, it) - it.week * 0.01 }?.week else null
            act(c, t, action, money?.second, week, money?.first)
        }
        var guard = 0
        while (st.hoursLeft > 0 && guard++ < 30) {
            val t = targets.filter { it.committedTo == null && canAct(c, it, RecruitAction.CALL) == null }.getOrNull(guard % 10) ?: break
            act(c, t, RecruitAction.CALL)
        }
    }

    /** Class score for ranking: stars and overall of signees/commits. */
    fun classScore(c: Career, schoolId: String): Double {
        val st = state(c)
        // After Signing Day a computer school's whole class is known (its pool signees and the rest of its class).
        if (schoolId != c.userTeamId && c.league.classSeason == c.season) c.league.programs[schoolId]?.let { return it.classPoints }
        val mine = st.prospects.filter { it.committedTo == schoolId && !it.transfer }
        val baseline = if (schoolId == c.userTeamId) 0.0 else (c.ts(schoolId)?.prestige ?: 30) * 1.4
        return mine.sumOf { it.stars * it.stars * 4.0 + it.trueOverall * 0.3 } + baseline
    }

    fun classRank(c: Career): Int {
        val mine = classScore(c, c.userTeamId) + (c.userSeason.prestige * 0.4)
        return 1 + c.teams.count { it.id != c.userTeamId && classScore(c, it.id) > mine }
    }

    // ---------- signing ----------

    /**
     * Early signing period (first Wednesday of December): commits sign (a few flip on the day), recruits with a
     * clear favorite announce live, the rest wait for February. Returns the user's new signees.
     */
    fun earlySigning(c: Career): List<Prospect> {
        val st = state(c)
        if (st.earlySigningDone) return emptyList()
        st.earlySigningDone = true
        val before = st.prospects.filter { it.signed }.map { it.id }.toSet()
        SigningDay.run(c, national = false)
        val signed = st.prospects.filter { it.signed && it.id !in before && !it.transfer }
        signed.forEach { it.signedEarly = true }
        return signed.filter { it.committedTo == c.userTeamId }.also { RecruitingTrail.recordSignees(c, it) }
    }

    /**
     * Early enrollees. About half of a power program's high school signees finish high school in December and enroll
     * in January, so they go through winter workouts and spring practice; the rest arrive in the summer. Five-stars and
     * quarterbacks do it most, small schools' signees least. Whether a recruit plans to is fixed by a hash (no dice are
     * taken from the world's random stream), so it never changes between December and spring.
     */
    fun earlyPlanChance(c: Career, p: Prospect, schoolId: String): Int {
        if (p.transfer) return 0
        // Junior college players often finish their JUCO degree in December and arrive midyear; academy punters often
        // come in January too. Other international prospects usually finish school at home first.
        if (p.juco) return 65
        if (p.international && (p.position == Position.P || p.position == Position.K)) return 50
        val base = (if (p.international) 0.6 else 1.0) * when (p.stars) { 5 -> 72; 4 -> 58; 3 -> 38; else -> 18 } + (if (p.position == Position.QB) 20 else 0)
        val school = 0.55 + c.info(schoolId).prestige.coerceIn(0, 100) / 200.0
        return (base * school).roundToInt().coerceIn(5, 92)
    }

    private fun earlyRoll(c: Career, p: Prospect, salt: Int): Int =
        Random(c.worldSeed * 1_000_003L + (c.recruiting?.season ?: c.season) * 7919L + p.id * 31L + salt).nextInt(100)

    /** He plans to enroll in January with the school he's committed to. */
    fun plansEarly(c: Career, p: Prospect): Boolean {
        if (p.transfer) return false
        val school = p.committedTo ?: return false
        if (p.earlyAsk == 1 && school == c.userTeamId) return true
        return earlyRoll(c, p, 0) < earlyPlanChance(c, p, school)
    }

    /** A December signee who enrolls in January and goes through spring practice. */
    fun isEarlyEnrollee(c: Career, p: Prospect) = p.signed && p.signedEarly && plansEarly(c, p)

    /** Your signees who are on campus for spring practice. */
    fun earlyEnrollees(c: Career): List<Prospect> = incoming(c).filter { !it.transfer && isEarlyEnrollee(c, it) }

    /** Why you can't ask him to enroll early, or null. */
    fun askEarlyProblem(c: Career, p: Prospect): String? = when {
        p.transfer -> "Transfers enroll when the portal window closes."
        p.committedTo != c.userTeamId -> "Only recruits committed to you."
        p.signed -> "He already signed; it's too late to change his plans."
        !ownsPosition(c.role, p.position) -> "The other coordinator recruits that position."
        plansEarly(c, p) -> "He already plans to enroll in January."
        p.earlyAsk != 0 -> "You already asked. He's staying in high school until the summer."
        state(c).hoursLeft < ASK_EARLY_HOURS -> "Not enough hours left this week."
        else -> null
    }

    const val ASK_EARLY_HOURS = 1

    /** Ask a commit to graduate high school early and join you in January. Players who want early playing time say yes most. */
    fun askEarly(c: Career, p: Prospect): String {
        askEarlyProblem(c, p)?.let { return it }
        state(c).hoursLeft -= ASK_EARLY_HOURS
        val chance = 30 + (if (Motive.PLAYING_TIME in p.motives) 25 else 0) + (if (Motive.COACH in p.motives) 15 else 0) +
            (if (p.position == Position.QB) 10 else 0) - (if (Motive.PROXIMITY in p.motives) 10 else 0)
        val yes = earlyRoll(c, p, 1) < chance
        p.earlyAsk = if (yes) 1 else 2
        return if (yes) "${p.name} will finish high school in December and enroll in January, in time for spring practice."
        else "${p.name} wants to finish his senior year at home. He'll arrive in the summer."
    }

    /** National Signing Day (first Wednesday of February): everyone left decides. Returns the user's new signees. */
    fun signingDay(c: Career): List<Prospect> {
        val st = state(c)
        if (st.signingDayDone) return emptyList()
        st.signingDayDone = true
        if (st.staffHandlesRecruiting) staffWork(c, st)
        val before = st.prospects.filter { it.signed }.map { it.id }.toSet()
        SigningDay.run(c, national = true)
        return st.prospects.filter { it.signed && it.id !in before && it.committedTo == c.userTeamId && !it.transfer }
            .also { RecruitingTrail.recordSignees(c, it) }
    }

    // ---------- transfer portal (January window) ----------

    /** Before the window: who might leave, and raise requests from breakout players. */
    fun openKeepPhase(c: Career) {
        val st = state(c)
        if (st.portalStage != PortalStage.CLOSED) return
        st.portalStage = PortalStage.KEEP
        val rng = Random(c.worldSeed + c.season * 89L)
        val starters = c.depth.values.flatMap { it.take(3) }.toSet()
        FifthYears.decide(c).forEach { c.news.add(0, it) }
        val gone = FifthYears.movingOn(c)
        for (p in c.roster.filter { FifthYears.hasYearLeft(it, gone) }) {
            val good = p.overall >= League.userOverall(c) - 8
            if (good && p.year != ClassYear.FR && rng.nextInt(100) < 18) {
                // He asks for more toward his market value (a raise on top of his school pay).
                val gap = RevenueShare.marketK(p) - RevenueShare.payOf(c, p.id)
                val ask = (max(25, (gap * (0.4 + rng.nextDouble() * 0.5)).roundToInt()) / 5) * 5
                st.raises += RaiseRequest(p.id, ask)
            }
        }
        // The rest of the risk is decided when the window opens.
        @Suppress("UNUSED_VARIABLE") val unused = starters
    }

    /** Why a raise can't be paid, or null. School pay (revenue share) is used first, then booster NIL. */
    fun raiseProblem(c: Career, r: RaiseRequest): String? {
        if (RevenueShare.pays(c.userTeam) && RevenueShare.nextRoomK(c) >= r.askK) return null
        val p = c.roster.firstOrNull { it.id == r.playerId }
        val left = nilLeftK(c)
        if (r.askK <= left && (p == null || r.askK <= RevenueShare.nilGoLimitK(c, p))) return null
        return "Not enough money left (${money(RevenueShare.nextRoomK(c).coerceAtLeast(0))} revenue share, ${money(left.coerceAtLeast(0))} NIL)"
    }

    /** Pay or refuse a raise. Returns why paying isn't possible (nothing changes then), or null. */
    fun answerRaise(c: Career, r: RaiseRequest, pay: Boolean): String? {
        val st = state(c)
        if (r.answer != null) return "Already answered"
        if (pay) {
            raiseProblem(c, r)?.let { return it }
            val p = c.roster.firstOrNull { it.id == r.playerId } ?: return "He's no longer on the roster"
            if (RevenueShare.pays(c.userTeam) && RevenueShare.nextRoomK(c) >= r.askK) {
                val now = RevenueShare.state(c).nextPay[p.id] ?: RevenueShare.payOf(c, p.id)
                RevenueShare.agreeRaise(c, p.id, now + r.askK)
            } else st.deals += NilDeal(p.name, r.askK, c.season + 1, 1, p.id)
        }
        r.answer = pay
        return null
    }

    /** Open the window: some of your players enter, and the national portal fills with transfers. */
    fun openPortal(c: Career): List<Player> {
        val st = state(c)
        if (st.portalStage == PortalStage.CLOSED) openKeepPhase(c)
        if (st.portalStage != PortalStage.KEEP) return emptyList()
        st.portalStage = PortalStage.OPEN
        st.portalRound = 1
        val rng = Random(c.worldSeed + c.season * 97L)
        val starterIds = Position.entries.flatMap { pos -> (c.depth[pos] ?: emptyList()).take(RosterGen.startersAt(pos)) }.toSet()
        val leaving = mutableListOf<Player>()
        val turningPro = Pros.declaredJuniorIds(c)
        val gone = FifthYears.movingOn(c)
        for (p in c.roster.filter { FifthYears.hasYearLeft(it, gone) && it.id !in turningPro }) {
            val refused = st.raises.any { it.playerId == p.id && it.answer == false }
            val paid = st.raises.any { it.playerId == p.id && it.answer == true }
            var chance = 4
            if (p.id !in starterIds && p.overall >= League.userOverall(c) - 12) chance += 14 // wants to play
            if (p.morale == com.pocketcoach.engine.model.Morale.UPSET) chance += 25
            if (refused) chance += 45
            chance += RevenueShare.transferRisk(c, p)
            chance += p.personality.portalShift
            if (paid) chance = 2
            if (rng.nextInt(100) < chance) leaving += p
        }
        st.departing.clear()
        st.departing += leaving.map { it.id }
        // National portal: real players from other schools' rosters, fully visible. Wherever they sign is where they
        // play next season.
        for ((from, pl) in League.portalEntrants(c, PORTAL_SIZE)) {
            val moved = com.pocketcoach.engine.model.Eligibility.nextClass(pl)
            val next = moved.year
            val motives = (listOf(Motive.PLAYING_TIME) + Motive.entries.filter { it != Motive.PLAYING_TIME }.shuffled(rng).take(1 + rng.nextInt(2)))
            val p = Prospect(st.nextId++, pl.copy(id = -st.nextId, year = next, fifthYear = moved.fifthYear, energy = 100, injuryWeeks = 0), stars = starsFor(pl.overall), motives = motives,
                scouted = 3, nilAsk = ((pl.overall - 50).coerceAtLeast(5) * 12 * (if (pl.position == Position.QB) 1.6 else 1.0)).roundToInt(), transfer = true, fromTeam = from)
            seedRivals(c, p, rng)
            p.interest.remove(from)
            p.offers.remove(from)
            st.prospects += p
        }
        // Your own departures show up in the portal too (rivals chase them).
        for (pl in leaving) {
            val p = Prospect(st.nextId++, pl.copy(id = -(st.nextId)), stars = starsFor(pl.overall), motives = listOf(Motive.PLAYING_TIME, Motive.NIL),
                scouted = 3, nilAsk = (pl.overall - 50).coerceAtLeast(5) * 12, transfer = true, fromTeam = c.userTeamId)
            seedRivals(c, p, rng)
            p.interest[c.userTeamId] = 0
            st.prospects += p
        }
        st.hoursLeft = 40
        return leaving
    }

    fun starsFor(overall: Int) = when { overall >= 82 -> 5; overall >= 74 -> 4; overall >= 65 -> 3; else -> 2 }

    fun portalPlayers(c: Career) = state(c).prospects.filter { it.transfer }

    /** Advance the portal window by one "day" (3 in all). */
    fun portalNextRound(c: Career): List<String> {
        val st = state(c)
        if (st.portalStage != PortalStage.OPEN) return emptyList()
        val rng = Random(c.worldSeed + c.season * 101L + st.portalRound)
        val log = mutableListOf<String>()
        for (p in portalPlayers(c).filter { it.committedTo == null }) {
            for ((id, v) in p.interest.toMap()) {
                if (id == c.userTeamId) continue
                p.interest[id] = (v + (rng.nextInt(40, 140) * (0.4 + fit(c, id, p))).roundToInt()).coerceAtMost(1000)
                if (id in p.offers) p.topRivalNil = max(p.topRivalNil, (p.nilAsk * (0.9 + rng.nextDouble() * 0.5) * RevenueShare.rivalPayFactor(c, id)).roundToInt())
                else if (rng.nextInt(100) < 30) p.offers += id
            }
            checkCommit(c, p)
            // Last day: everyone picks.
            if (st.portalRound >= 3 && p.committedTo == null) {
                val full = classRoom(c) <= 0
                p.committedTo = p.interest.entries.filter { it.key in p.offers && !(full && it.key == c.userTeamId) }.maxByOrNull { it.value }?.key
            }
            if (p.committedTo != null) {
                p.signed = true
                if (p.committedTo == c.userTeamId) {
                    log += "${p.position.label} ${p.name} (${p.trueOverall}) transfers in from ${c.info(p.fromTeam).school}!"
                } else if (p.fromTeam == c.userTeamId) {
                    log += "${p.name} leaves for ${c.info(p.committedTo!!).school}."
                }
            }
        }
        syncDeals(c, st)
        st.portalRound++
        st.hoursLeft = 40
        if (st.portalRound > 3) st.portalStage = PortalStage.DONE
        return log
    }

    /** Players joining the roster next season: signed recruits and incoming transfers. */
    fun incoming(c: Career): List<Prospect> = state(c).prospects.filter { it.committedTo == c.userTeamId && it.signed && it.fromTeam != c.userTeamId }
}
