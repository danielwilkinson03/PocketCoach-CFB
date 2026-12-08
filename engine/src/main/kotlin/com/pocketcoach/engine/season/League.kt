package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.Names
import com.pocketcoach.engine.data.RosterGen
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.DevTrait
import com.pocketcoach.engine.model.Eligibility
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.save.CompactPlayers
import com.pocketcoach.engine.sim.GameTeam
import com.pocketcoach.engine.sim.TeamFactory
import kotlinx.serialization.Serializable
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/** One computer-run program: its real roster and the head coach who builds it. */
@Serializable
class Program(
    /** This season's roster (before in-season growth). Empty for the school you coach: yours is [Career.roster]. */
    @Serializable(with = CompactPlayers::class)
    var players: List<Player> = emptyList(),
    var coachName: String = "",
    /** Head coach skill 30..95: recruiting pull, player development and game-day calls. */
    var coach: Int = 60,
    /** Seasons the head coach has been at the school (0 = just hired). */
    var coachYears: Int = 0,
    /** Seasons in a row the program finished well below what the school expects. */
    var hotSeat: Int = 0,
    /** National finish (1 = best) of the last few seasons, oldest first. */
    val finishes: MutableList<Int> = mutableListOf(),
    /** The class signed this cycle (high schoolers), kept from Signing Day until it joins after the draft. */
    @Serializable(with = CompactPlayers::class)
    var signees: List<Player> = emptyList(),
    /** Stars of [signees], same order (2..5). */
    var signeeStars: List<Int> = emptyList(),
    /** National rank of the last class (0 = none yet) and its ranking points. */
    var classRank: Int = 0,
    var classPoints: Double = 0.0,
)

/** Every computer team's roster and program (save version 16+). Built from the data pack the first time it is needed. */
@Serializable
class LeagueState(
    /** The season the rosters are for (0 = not built yet). */
    var season: Int = 0,
    val programs: MutableMap<String, Program> = mutableMapOf(),
    var nextId: Int = 2_000_000,
    /** The season whose signing classes are in [Program.signees] (0 = none). */
    var classSeason: Int = 0,
)

/**
 * Computer-run programs build their rosters the way real ones do. Each team keeps its actual players from year to
 * year; the recruits it signs (from the same national pool you recruit against, plus the rest of its class) and the
 * transfers it lands become next season's players. How well a school recruits depends on its prestige, how it has
 * finished lately, its head coach and its NIL money, so winning feeds winning and dynasties can form. Programs fall
 * off too: great coaches retire or get hired away, weak hires get fired, stars leave early for the NFL and backups
 * leave in the portal, and every school's prestige drifts back toward its long-term brand.
 */
object League {
    /** Player ids in a computer team's game roster start here (they are renumbered each time it is built). */
    const val VIEW_ID_BASE = 900_000
    /** Most high schoolers a computer program signs in one class. */
    const val MAX_CLASS = 25
    /**
     * Every class signs at least this many, even after a year with few departures, so senior classes stay steady
     * (real programs sign about 20-25 a year). Without it a small class echoes into a thin senior class 3 years later.
     */
    const val MIN_CLASS = 19
    /** A computer roster stays between these sizes. */
    const val MIN_ROSTER = 80
    const val MAX_ROSTER = 100
    /**
     * A class's typical recruit starts this far below the school's starters (they grow into the lineup by year 3-4).
     * Set so a program recruiting at its own level stays at its level: with five seasons to play five, a recruit grows
     * for four or five years before he leaves, so he has to arrive further below the starters than in a four-year world.
     */
    const val FILL_BELOW = 18
    /**
     * Stronger schools also land relatively better classes than the plain scale gives (the national pool's 3-stars
     * lift weaker schools more than its 4-stars lift elite ones); without this the country slowly squeezes to the middle.
     */
    const val FILL_SPREAD = 0.27
    /**
     * Below the national middle the gap is wider: weak programs keep their starters (nobody drafts them early and few
     * get poached), so their rosters gain more experience each year than elite ones that lose juniors to the NFL, and
     * their unseen recruits come in further down to balance it. Without this the bottom of the country climbs.
     */
    const val FILL_SPREAD_LOW = 0.42

    // ---------- building and reading the league ----------

    /** The league for the current season, built from the data pack's rosters when missing (old saves, new careers). */
    fun ensure(c: Career): LeagueState {
        val lg = c.league
        val rebuild = lg.season != c.season
        if (!rebuild && c.teams.all { it.id == c.userTeamId || lg.programs[it.id]?.players?.isNotEmpty() == true }) return lg
        for (t in c.teams) {
            val prog = lg.programs.getOrPut(t.id) { newProgram(c, t.id) }
            if (t.id == c.userTeamId) continue
            if (rebuild || prog.players.isEmpty()) {
                val info = c.info(t.id)
                prog.players = TeamFactory.aiRoster(info, c.worldSeed, c.season, t.prestige, idBase = 0, ratingNow = t.rating).players
                    .map { it.copy(id = lg.nextId++) }
                prog.signees = emptyList()
                prog.signeeStars = emptyList()
            }
        }
        if (rebuild) lg.classSeason = 0
        lg.season = c.season
        return lg
    }

    fun program(c: Career, teamId: String): Program? = ensure(c).programs[teamId]

    /** The head coach's skill at a computer school (one place to read it, so a richer coach model can plug in here). */
    fun coachSkill(c: Career, teamId: String): Int =
        CoachingTree.coachAt(c, teamId, com.pocketcoach.engine.model.Role.HC)?.calling ?: program(c, teamId)?.coach ?: 60

    /**
     * A computer team's roster as it stands after [growthWeeks] game weeks of this season (see [Development]), with
     * the players who leave with eligibility left after the season (early NFL entries, fourth-year seniors moving on). Players are numbered from [idBase].
     */
    fun roster(c: Career, teamId: String, growthWeeks: Int = 0, idBase: Int = VIEW_ID_BASE): com.pocketcoach.engine.data.RosterGen.AgedRoster {
        val prog = program(c, teamId)
        if (prog == null || prog.players.isEmpty()) {
            val ts = c.ts(teamId)
            return TeamFactory.aiRoster(c.info(teamId), c.worldSeed, c.season, ts?.prestige ?: c.info(teamId).prestige, idBase, ts?.rating ?: 0, growthWeeks)
        }
        val seed = TeamFactory.teamSeed(c.worldSeed, teamId, c.season)
        val base = prog.players.mapIndexed { i, p -> p.copy(id = idBase + i) }
        // The school you just left: its roster is the one you coached, already grown through this season.
        val justLeft = teamId != c.userTeamId && c.history.lastOrNull()?.let { it.season == c.season && it.teamId == teamId } == true
        val grown = Development.growComputerRoster(base, seed, if (justLeft) 0 else growthWeeks)
        val tiers = HashMap<Int, Int>()
        for (pos in Position.entries) {
            val n = RosterGen.startersAt(pos)
            grown.filter { it.position == pos }.sortedByDescending { it.overall }.forEachIndexed { i, p -> tiers[p.id] = if (i < n) 0 else if (i < 2 * n) 1 else 2 }
        }
        val early = grown.filter { leavesWithEligibility(c, teamId, it, tiers[it.id] ?: 2) }.map { it.id }.toSet()
        return com.pocketcoach.engine.data.RosterGen.AgedRoster(grown, early)
    }

    /** A computer team ready for a game: its roster, depth chart and coaches. */
    fun gameTeam(c: Career, teamId: String, growthWeeks: Int = 0, idBase: Int = VIEW_ID_BASE): GameTeam {
        val info = c.info(teamId)
        val prestige = c.ts(teamId)?.prestige ?: info.prestige
        val seed = TeamFactory.teamSeed(c.worldSeed, teamId, c.season)
        val players = roster(c, teamId, growthWeeks, idBase).players
        val coach = coachSkill(c, teamId)
        // The head coach shapes the staff: half of each coordinator's game-day rating comes from him.
        fun blend(r: Int) = ((r + coach) / 2.0).roundToInt().coerceIn(30, 95)
        return GameTeam(
            info = info,
            players = players,
            depth = TeamFactory.bestDepth(players),
            offenseCoach = blend(TeamFactory.coachRating(prestige, seed + 1)),
            defenseCoach = blend(TeamFactory.coachRating(prestige, seed + 2)),
            defTendencies = TeamFactory.defTendencies(seed),
            offTendencies = TeamFactory.offTendencies(seed),
        )
    }

    /** A team overall (the data pack's EA-style scale) from a game team's offense and defense. */
    fun teamOverall(gt: GameTeam): Int = (0.16 + 1.062 * (gt.offenseRating + gt.defenseRating) / 2.0).roundToInt().coerceIn(40, 99)

    /**
     * How good your team is right now: the overall from its current offense and defense ratings (kept up to date
     * from the roster), not the data pack's 2026 rating.
     */
    fun userOverall(c: Career): Int {
        val ts = c.ts(c.userTeamId) ?: return c.userTeam.overall
        if (ts.offense <= 0 || ts.defense <= 0) return ts.rating.takeIf { it > 0 } ?: c.userTeam.overall
        return (0.16 + 1.062 * (ts.offense + ts.defense) / 2.0).roundToInt().coerceIn(40, 99)
    }

    /** Does this junior turn pro after the season? His own fixed dice, so the draft board and next year's roster agree. */
    fun leavesEarly(c: Career, teamId: String, p: Player): Boolean {
        val chance = RosterGen.earlyEntryChance(p)
        return chance > 0 && Random(mix(c.worldSeed xor teamId.hashCode().toLong(), (p.name + p.position.name).hashCode().toLong() * 31 + c.season)).nextDouble() < chance
    }

    /**
     * Does a player with eligibility left go after the season? A junior or fourth-year senior turns pro by his draft
     * grade; a fourth-year senior who isn't drafted uses his fifth season or moves on, by his depth tier (0 = starter).
     */
    fun leavesWithEligibility(c: Career, teamId: String, p: Player, tier: Int): Boolean {
        if (!Eligibility.draftChoice(p)) return false
        if (leavesEarly(c, teamId, p)) return true
        if (!Eligibility.fourthYearSenior(p)) return false
        val dice = Random(mix(c.worldSeed xor teamId.hashCode().toLong(), (p.name + p.position.name).hashCode().toLong() * 37 + c.season * 11L + 5))
        return dice.nextDouble() >= Eligibility.returnChance(tier)
    }

    // ---------- recruiting pull ----------

    /**
     * How strongly a computer school recruits, on the team-overall scale: mostly its prestige and how good the team is
     * now, plus its long-term brand, recent finishes, its head coach and its NIL money. A program recruiting at its
     * own level stays where it is; one that wins (or hires well) climbs, one that slides recruits worse and keeps sliding
     * until a hire or its brand turns it around.
     */
    fun recruitPull(c: Career, teamId: String): Double {
        val info = c.info(teamId)
        val ts = c.ts(teamId) ?: return info.overall.toDouble()
        val prestigeR = 58 + ts.prestige * 0.36
        val brandR = 58 + (if (info.brand > 0) info.brand else info.prestige) * 0.36
        val now = if (ts.rating > 0) ts.rating.toDouble() else info.overall.toDouble()
        val prog = c.league.programs[teamId]
        // Recent finishes, head coach and NIL money count against what's normal for a school of this prestige, so a
        // program recruiting at its own level stays put and only out- or under-performing it moves the needle.
        val finishes = prog?.finishes?.takeLast(3).orEmpty()
        val expected = expectedFinish(c, ts.prestige).toDouble()
        val success = if (finishes.isEmpty()) 0.0 else ((expected - finishes.average()) / 15.0).coerceIn(-2.5, 2.5)
        val coach = ((prog?.coach?.toDouble() ?: typicalCoach(ts.prestige)) - typicalCoach(ts.prestige)) * 0.15
        val nil = if (info.nilBudget > 0) (ln(info.nilBudget / typicalNil(ts.prestige)) * 0.5).coerceIn(-1.0, 1.0) else 0.0
        return 0.45 * prestigeR + 0.35 * now + 0.20 * brandR + success + coach + nil
    }

    /** Where a school of this prestige usually finishes nationally (1 = best), from today's prestige ladder. */
    fun expectedFinish(c: Career, prestige: Int): Int = 1 + c.teams.count { it.prestige > prestige }

    /** The usual head coach skill at a school of this prestige (new hires average this). */
    fun typicalCoach(prestige: Int): Double = 46 + prestige * 0.33

    /** Rough yearly NIL budget ($M) of a school of this prestige in the data pack (2 at the bottom, 21 at the top). */
    private fun typicalNil(prestige: Int): Double = (1.6 * kotlin.math.exp(prestige * 0.028)).coerceAtLeast(1.0)

    // ---------- coaching carousel ----------

    /**
     * After the season: every computer program's finish is recorded, and head coaches retire, get fired for missing
     * the school's expectations, or get hired away by bigger programs. Returns news about notable moves.
     */
    fun carousel(c: Career, userLeaving: Boolean = false): List<String> {
        val lg = ensure(c)
        val rng = Random(c.worldSeed * 41 + c.season * 7_919L)
        val order = SeasonEngine.powerScores(c).map { it.first.id }
        val finish = order.withIndex().associate { it.value to it.index + 1 }
        val expected = c.teams.sortedByDescending { it.prestige }.withIndex().associate { it.value.id to it.index + 1 }
        val openings = mutableListOf<String>()
        val news = mutableListOf<String>()
        fun notable(id: String) = (c.ts(id)?.prestige ?: 0) >= 70 || (finish[id] ?: 99) <= 15
        val bossNews = mutableListOf<String>()
        for (t in c.teams) {
            val prog = lg.programs[t.id] ?: continue
            val f = finish[t.id] ?: continue
            prog.finishes += f
            while (prog.finishes.size > 4) prog.finishes.removeAt(0)
            if (t.id == c.userTeamId) {
                // As a coordinator, the head coach you work for can retire or be fired too.
                if (c.role != com.pocketcoach.engine.model.Role.HC && !userLeaving) bossNews += bossCarousel(c, prog, f, expected[t.id] ?: 60)
                continue
            }
            prog.coachYears++
            val exp = expected[t.id] ?: 60
            val wellShort = f > exp + maxOf(15, (exp * 0.8).roundToInt())
            prog.hotSeat = when { wellShort -> prog.hotSeat + 1; f <= exp -> 0; else -> (prog.hotSeat - 1).coerceAtLeast(0) }
            // About 15-25 FBS head coaching changes a year, like the real carousel: firings for missing the school's
            // bar (faster at big programs), retirements that grow with tenure, and a few who simply move on.
            val fired = prog.coachYears >= 2 && (prog.hotSeat >= 2 || (prog.hotSeat >= 1 && (t.prestige >= 70 || prog.coachYears >= 4)))
            val retireChance = 0.04 + (if (prog.coachYears >= 8) 0.03 + (prog.coachYears - 8) * 0.02 else 0.0)
            when {
                fired -> { openings += t.id; if (notable(t.id)) news += "${c.info(t.id).school} fired head coach ${prog.coachName} after ${plural(prog.coachYears, "season")}." }
                rng.nextDouble() < retireChance -> { openings += t.id; if (notable(t.id)) news += "${c.info(t.id).school} head coach ${prog.coachName} retired after ${plural(prog.coachYears, "season")}." }
            }
        }
        // Fill openings, best jobs first. A hot coach at a smaller school is the first call; his old school then hires.
        var guard = 0
        while (openings.isNotEmpty() && guard++ < 200) {
            val id = openings.maxByOrNull { c.ts(it)?.prestige ?: 0 }!!
            openings.remove(id)
            val prog = lg.programs[id]!!
            val prestige = c.ts(id)?.prestige ?: 30
            val target = c.teams.filter { o ->
                val op = lg.programs[o.id]
                o.id != id && o.id != c.userTeamId && o.id !in openings && op != null && op.coachYears >= 2 && op.coach >= 64 &&
                    o.prestige <= prestige - 10 && (op.finishes.takeLast(2).minOrNull() ?: 99) <= 30
            }.maxByOrNull { o -> lg.programs[o.id]!!.coach - (lg.programs[o.id]!!.finishes.lastOrNull() ?: 60) * 0.2 }
            if (target != null && prestige >= 45 && rng.nextDouble() < 0.6) {
                val from = lg.programs[target.id]!!
                prog.coach = (from.coach + rng.nextInt(-2, 3)).coerceIn(30, 95)
                prog.coachName = from.coachName
                if (notable(id) || notable(target.id)) news += "${c.info(id).school} hired ${from.coachName} away from ${c.info(target.id).school}."
                openings += target.id
            } else {
                prog.coach = hireSkill(prestige, rng)
                prog.coachName = coachName(c, rng)
                if (notable(id)) news += "${c.info(id).school} hired ${prog.coachName} as head coach."
            }
            prog.coachYears = 0
            prog.hotSeat = 0
        }
        return bossNews + news.take(6)
    }

    /**
     * Your school's head coach when you are a coordinator: he retires (with age and tenure) or is fired for missing
     * the school's bar like any computer head coach. The school hires a new head coach and you keep your job.
     */
    private fun bossCarousel(c: Career, prog: Program, f: Int, exp: Int): List<String> {
        val boss = Staff.coach(c, com.pocketcoach.engine.model.Role.HC) ?: return emptyList()
        val rng = Random(c.worldSeed * 47 + c.season * 7_927L)
        prog.coachYears++
        val wellShort = f > exp + maxOf(15, (exp * 0.8).roundToInt())
        prog.hotSeat = when { wellShort -> prog.hotSeat + 1; f <= exp -> 0; else -> (prog.hotSeat - 1).coerceAtLeast(0) }
        val prestige = c.ts(c.userTeamId)?.prestige ?: 30
        val fired = prog.coachYears >= 2 && (prog.hotSeat >= 2 || (prog.hotSeat >= 1 && (prestige >= 70 || prog.coachYears >= 4)))
        val retireChance = 0.04 + (if (prog.coachYears >= 8) 0.03 + (prog.coachYears - 8) * 0.02 else 0.0) +
            (if (boss.age >= 64) 0.25 else 0.0)
        val retired = !fired && (boss.age >= 72 || rng.nextDouble() < retireChance)
        if (!fired && !retired) return emptyList()
        val school = c.userTeam.school
        val years = prog.coachYears
        CoachingTree.bossLeft(c, boss.name, retired)
        prog.coach = hireSkill(prestige, rng)
        prog.coachName = coachName(c, rng)
        prog.coachYears = 0
        prog.hotSeat = 0
        val offense = rng.nextBoolean()
        val schemes = Scheme.entries.filter { it.offense == offense }
        c.staff.remove(boss)
        c.staff += Coach(prog.coachName, com.pocketcoach.engine.model.Role.HC, prog.coach,
            (prog.coach + rng.nextInt(-10, 11)).coerceIn(30, 97), (prog.coach + rng.nextInt(-10, 11)).coerceIn(30, 97),
            schemes[rng.nextInt(schemes.size)], 0, rng.nextInt(38, 61), since = c.season + 1)
        val out = if (retired) "$school head coach ${boss.name} retired after ${plural(years, "season")}."
            else "$school fired head coach ${boss.name} after ${plural(years, "season")}."
        return listOf("$out ${prog.coachName} is the new head coach, and you stay on as ${c.role.longLabel.lowercase()}.")
    }

    /** A new head coach for the school you just left (or any opening): bigger jobs land better coaches on average. */
    fun hireCoach(c: Career, teamId: String) {
        val prog = ensure(c).programs.getOrPut(teamId) { newProgram(c, teamId) }
        val rng = Random(c.worldSeed * 43 + c.season * 31L + teamId.hashCode())
        prog.coach = hireSkill(c.ts(teamId)?.prestige ?: 30, rng)
        prog.coachName = coachName(c, rng)
        prog.coachYears = 0
        prog.hotSeat = 0
    }

    private fun hireSkill(prestige: Int, rng: Random) = (typicalCoach(prestige) + gauss(rng) * 8).roundToInt().coerceIn(35, 92)

    private fun newProgram(c: Career, teamId: String): Program {
        val rng = Random(c.worldSeed * 37 + teamId.hashCode())
        val prestige = c.ts(teamId)?.prestige ?: c.info(teamId).prestige
        return Program(coachName = coachName(c, rng), coach = hireSkill(prestige, rng), coachYears = rng.nextInt(0, 9))
    }

    private fun coachName(rng: Random): String {
        val first = Names.first[rng.nextInt(Names.first.size)]
        return "$first ${Names.lastFor(first, rng)}"
    }

    /** A new head coach's name that no active head coach, staff coach or tree coach already has (re-rolled, same dice). */
    fun coachName(c: Career, rng: Random): String {
        val taken = HashSet<String>()
        c.league.programs.values.forEach { taken += it.coachName }
        c.coaches.coaches.forEach { if (!it.retired) taken += it.name }
        c.tree.coaches.forEach { if (it.active) taken += it.name }
        c.staff.forEach { taken += it.name }
        var name = coachName(rng)
        var guard = 0
        while (name in taken && guard++ < 50) name = coachName(rng)
        return name
    }

    // ---------- signing classes ----------

    private fun departingKey(teamId: String, p: Player) = "$teamId|${p.name}|${p.position.name}"

    /** Players leaving each computer team after this season: seniors, early NFL entrants and portal transfers. */
    private fun portalLeavers(c: Career): Set<String> {
        val st = c.recruiting?.takeIf { it.season == c.season } ?: return emptySet()
        return st.prospects.filter { it.transfer && it.fromTeam.isNotEmpty() }.map { departingKey(it.fromTeam, it.player) }.toSet()
    }

    /**
     * Signing Day for every computer program: the recruits from the national pool who signed with it, then the rest
     * of its class from players you never saw on the national board, as good as the school's recruiting pull. Each
     * class is filled where the roster will be thin next season. Safe to call twice (the classes are kept).
     */
    fun signClasses(c: Career) {
        val lg = ensure(c)
        if (lg.classSeason == c.season) return
        val st = c.recruiting?.takeIf { it.season == c.season }
        val leavers = portalLeavers(c)
        data class Pending(val id: String, val pool: List<Prospect>, val fill: MutableList<Player>)
        val pending = mutableListOf<Pending>()
        // Names are unique across the whole country (not just one roster), so a transfer can never share a name and
        // position with someone at his new school, and the news and the draft never mix two players up.
        val nationalNames = (lg.programs.values.flatMap { pr -> pr.players.map { it.name } } + c.roster.map { it.name } +
            st?.prospects.orEmpty().map { it.name }).toMutableSet()
        for (t in c.teams) {
            if (t.id == c.userTeamId) continue
            val prog = lg.programs[t.id] ?: continue
            val rng = Random(mix(c.worldSeed xor t.id.hashCode().toLong(), c.season * 1_009L + 3))
            val pool = st?.prospects.orEmpty().filter { !it.transfer && it.committedTo == t.id }.sortedByDescending { it.trueOverall }.take(MAX_CLASS)
            val view = roster(c, t.id, c.schedule.count { it.involves(t.id) })
            val staying = view.players.filter { !Eligibility.finalSeason(it) && it.id !in view.earlyEntrants && departingKey(t.id, it) !in leavers }
            val incomingTransfers = st?.prospects.orEmpty().filter { it.transfer && it.committedTo == t.id }.map { it.player }
            val have = (staying + incomingTransfers).groupingBy { it.position }.eachCount()
            val poolAt = pool.groupingBy { it.position }.eachCount()
            val counts = RosterGen.rosterTarget.mapValues { (pos, target) ->
                val h = (have[pos] ?: 0) + (poolAt[pos] ?: 0)
                val floor = if (target >= 9) 2 else if (target >= 5) 1 else 0
                (maxOf(target - h, floor - (poolAt[pos] ?: 0))).coerceIn(0, target)
            }.toMutableMap()
            val roomInClass = maxOf(MAX_CLASS - pool.size, MIN_ROSTER - staying.size - incomingTransfers.size - pool.size)
            while (counts.values.sum() > roomInClass) {
                val pos = counts.keys.filter { counts[it]!! > 0 }.maxByOrNull { (have[it] ?: 0) + (poolAt[it] ?: 0) + counts[it]!! - RosterGen.rosterTarget[it]!! * 0.8 } ?: break
                counts[pos] = counts[pos]!! - 1
            }
            // Keep the class from shrinking below a normal size: add players where the roster is thinnest.
            while (counts.values.sum() + pool.size < MIN_CLASS) {
                val pos = RosterGen.rosterTarget.keys.filter { it != Position.K && it != Position.P }
                    .maxByOrNull { RosterGen.rosterTarget[it]!! * 1.1 - (have[it] ?: 0) - (poolAt[it] ?: 0) - counts[it]!! } ?: break
                counts[pos] = counts[pos]!! + 1
            }
            val pull = recruitPull(c, t.id)
            val taken = nationalNames.apply { addAll(view.players.map { it.name }); addAll(pool.map { it.name }) }
            val fill = mutableListOf<Player>()
            for ((pos, n) in counts) repeat(n) {
                val talent = (RosterGen.talentForRating(pull.roundToInt()) - FILL_BELOW + ((pull - 76) * (if (pull < 76) FILL_SPREAD_LOW else FILL_SPREAD) + gauss(rng) * 4.5).roundToInt()).coerceIn(30, 90)
                val home = if (rng.nextInt(100) < 55) c.info(t.id).state else c.info(c.teams[rng.nextInt(c.teams.size)].id).state
                val base = RosterGen.player(0, pos, talent, ClassYear.FR, home, rng)
                var first = base.firstName; var last = base.lastName; var tries = 0
                while ("$first $last" in taken && tries++ < 20) { first = Names.first[rng.nextInt(Names.first.size)]; last = Names.lastFor(first, rng) }
                taken += "$first $last"
                val pot = (base.overall + rng.nextInt(8, 25) + if (base.devTrait == DevTrait.ELITE) 5 else 0).coerceIn(base.overall, 99)
                fill += base.copy(firstName = first, lastName = last, potential = pot, height = RosterGen.heightFor(pos, rng),
                    weight = RosterGen.weightFor(pos, rng), jersey = rng.nextInt(1, 100))
            }
            pending += Pending(t.id, pool, fill)
        }
        // Stars for players outside the national pool: the pool already holds the country's 5-stars and a share of
        // its 4-stars, so the best of the rest are 4-stars, then 3-stars, then 2-stars.
        val allFill = pending.flatMap { it.fill }.sortedByDescending { grade(it) }
        val fillFours = (380 - (st?.prospects?.count { !it.transfer && it.origin == RecruitOrigin.HIGH_SCHOOL && it.stars == 4 } ?: 150)).coerceAtLeast(100)
        val starOf = java.util.IdentityHashMap<Player, Int>()
        allFill.forEachIndexed { i, p -> starOf[p] = when { i < fillFours -> 4; i < fillFours + 1100 -> 3; else -> 2 } }
        for (p in pending) {
            val prog = lg.programs[p.id]!!
            // Junior college signees keep their class (most arrive as juniors); everyone else starts as a freshman.
            val poolPlayers = p.pool.map { it.player.copy(year = if (it.juco) it.player.year else ClassYear.FR, id = lg.nextId++, devTraitRevealed = false) }
            val fillPlayers = p.fill.map { it.copy(id = lg.nextId++) }
            prog.signees = poolPlayers + fillPlayers
            prog.signeeStars = p.pool.map { it.stars } + p.fill.map { starOf[it] ?: 2 }
            prog.classPoints = prog.signees.zip(prog.signeeStars).sumOf { (pl, s) -> s * s * 4.0 + pl.overall * 0.3 }
        }
        lg.classSeason = c.season
        // National class rankings among the computer schools (yours is ranked against them in Recruiting.classRank).
        c.teams.filter { it.id != c.userTeamId }.mapNotNull { t -> lg.programs[t.id]?.let { t.id to it } }
            .sortedByDescending { it.second.classPoints }.forEachIndexed { i, (_, prog) -> prog.classRank = i + 1 }
    }

    private fun grade(p: Player) = p.overall + (p.potential - p.overall) * 0.3

    /** The top recruiting classes this cycle, best first (computer schools; empty before Signing Day). */
    fun topClasses(c: Career, n: Int = 10): List<Pair<String, Program>> {
        val lg = c.league
        if (lg.classSeason != c.season) return emptyList()
        return lg.programs.entries.filter { it.key != c.userTeamId && it.value.classRank > 0 }.sortedBy { it.value.classRank }.take(n).map { it.key to it.value }
    }

    // ---------- the transfer portal ----------

    /**
     * Computer players who enter the national transfer portal this January, best first: backups good enough to
     * start somewhere else, standouts at smaller schools moving up, and more of both where the head coach just changed.
     */
    fun portalEntrants(c: Career, max: Int): List<Pair<String, Player>> {
        val lg = ensure(c)
        val out = mutableListOf<Pair<String, Player>>()
        for (t in c.teams) {
            if (t.id == c.userTeamId) continue
            val prog = lg.programs[t.id] ?: continue
            val view = roster(c, t.id, c.schedule.count { it.involves(t.id) })
            val rating = TeamFactory.ratingFor(c.info(t.id), t.prestige, t.rating)
            val starters = Position.entries.flatMap { pos -> view.players.filter { it.position == pos }.sortedByDescending { it.overall }.take(RosterGen.startersAt(pos)) }.map { it.id }.toSet()
            val newCoach = if (prog.coachYears == 0) 0.06 else 0.0
            for (p in view.players) {
                if (Eligibility.finalSeason(p) || p.id in view.earlyEntrants || p.position == Position.K || p.position == Position.P) continue
                val chance = when {
                    p.id !in starters && p.overall >= rating - 12 -> 0.12
                    p.id in starters && t.prestige < 45 && p.overall >= 76 -> 0.22
                    p.id !in starters && p.overall >= rating - 20 -> 0.03
                    else -> 0.0
                } + if (p.id !in starters) newCoach else 0.0
                if (chance <= 0) continue
                if (Random(mix(c.worldSeed xor t.id.hashCode().toLong(), (p.name.hashCode() * 31L) + c.season * 7L)).nextDouble() < chance) out += t.id to p
            }
        }
        return out.sortedByDescending { it.second.overall }.take(max)
    }

    // ---------- the offseason ----------

    /**
     * After the draft: every computer roster turns over. Seniors, early entrants and portal transfers leave, a few
     * backups quietly transfer down, everyone else grows (more under a good head coach) and moves up a class, and the
     * signing class and incoming transfers join. Then the league is ready for next season.
     */
    fun advance(c: Career) {
        val lg = ensure(c)
        signClasses(c)
        val st = c.recruiting?.takeIf { it.season == c.season }
        val leavers = portalLeavers(c)
        val drafted = c.pros.board.filter { it.declared == true }.map { "${it.school}|${it.first} ${it.last}|${it.position.name}" }.toSet()
        for (t in c.teams) {
            if (t.id == c.userTeamId) continue
            val prog = lg.programs[t.id] ?: continue
            val rng = Random(mix(c.worldSeed xor t.id.hashCode().toLong(), c.season * 2_003L + 17))
            val view = roster(c, t.id, c.schedule.count { it.involves(t.id) })
            val starters = Position.entries.flatMap { pos -> view.players.filter { it.position == pos }.sortedByDescending { it.overall }.take(RosterGen.startersAt(pos)) }.map { it.id }.toSet()
            val quietExit = if (prog.coachYears == 0) 0.12 else 0.06
            val staying = view.players.filter { p ->
                when {
                    Eligibility.finalSeason(p) -> false
                    p.id in view.earlyEntrants -> false
                    departingKey(t.id, p) in leavers || departingKey(t.id, p) in drafted -> false
                    p.year <= ClassYear.SO && p.id !in starters && rng.nextDouble() < quietExit -> false
                    else -> true
                }
            }
            val dev = (prog.coach - 60) / 18.0
            val next = staying.map { grow(it, dev, rng) }.toMutableList()
            st?.prospects.orEmpty().filter { it.transfer && it.committedTo == t.id && it.fromTeam != t.id }.forEach { next += it.player.copy(devTraitRevealed = false) }
            next += prog.signees
            // Walk-ons fill any position below its minimum (two kickers, two punters).
            val walkOn = (RosterGen.talentForRating(recruitPull(c, t.id).roundToInt()) - 22).coerceIn(30, 70)
            // A walk-on never shares a name with anyone on the roster, or with a player who just left (so a departed
            // player can't seem to come back).
            val names = (lg.programs.values.flatMap { pr -> pr.players.map { it.name } } + view.players.map { it.name } + next.map { it.name }).toMutableSet()
            fun walkOnAt(pos: Position): Player {
                var p = RosterGen.recruit(0, pos, walkOn + rng.nextInt(-5, 6), c.info(t.id).state, rng)
                var tries = 0
                while (p.name in names && tries++ < 20) { val f = Names.first[rng.nextInt(Names.first.size)]; p = p.copy(firstName = f, lastName = Names.lastFor(f, rng)) }
                names += p.name
                return p
            }
            for ((pos, min) in RosterGen.rosterShape) repeat(maxOf(0, min - next.count { it.position == pos })) {
                next += walkOnAt(pos)
            }
            while (next.size < MIN_ROSTER) {
                val pos = RosterGen.rosterTarget.keys.maxByOrNull { RosterGen.rosterTarget[it]!! * 1.05 - next.count { p -> p.position == it } } ?: break
                next += walkOnAt(pos)
            }
            while (next.size > MAX_ROSTER) {
                val cut = next.filter { p -> next.count { it.position == p.position } > (RosterGen.rosterTarget[p.position] ?: 0) }.minByOrNull { it.overall }
                    ?: next.filter { p -> next.count { it.position == p.position } > (RosterGen.rosterShape[p.position] ?: 0) }.minByOrNull { it.overall } ?: break
                next.remove(cut)
            }
            prog.players = next.map { it.copy(id = lg.nextId++, energy = 100, injuryWeeks = 0, startStreak = 0, morale = com.pocketcoach.engine.model.Morale.NEUTRAL) }
            prog.signees = emptyList()
            prog.signeeStars = emptyList()
        }
        lg.season = c.season + 1
        lg.classSeason = 0
    }

    /** Offseason growth: 3-7 overall a year by development trait, a little more or less by the head coach, never past potential. */
    private fun grow(p: Player, coachDev: Double, rng: Random): Player {
        val room = (p.potential - p.overall).coerceAtLeast(0)
        val base = when (p.devTrait) {
            DevTrait.NORMAL -> 3; DevTrait.FAST -> 5; DevTrait.ELITE -> 7
            DevTrait.LATE_BLOOMER -> if (p.year >= ClassYear.SO) 6 else 2
        }
        val coach = coachDev.toInt() + if (rng.nextDouble() < kotlin.math.abs(coachDev % 1.0)) (if (coachDev > 0) 1 else -1) else 0
        val gain = minOf(room, (base + rng.nextInt(-1, 3) + coach).coerceAtLeast(0))
        return Eligibility.nextClass(p.copy(ratings = RosterGen.shift(p.ratings, p.position, gain)))
    }

    /** When you leave a school, the roster you built stays there and the school hires a new head coach. */
    fun userLeft(c: Career, teamId: String, roster: List<Player>, newHeadCoach: Boolean = true) {
        val lg = ensure(c)
        val prog = lg.programs.getOrPut(teamId) { newProgram(c, teamId) }
        prog.players = roster.map { it.copy(id = lg.nextId++, energy = 100, injuryWeeks = 0, startStreak = 0, morale = com.pocketcoach.engine.model.Morale.NEUTRAL) }
        // A coordinator leaving does not take the head coach's job with him.
        if (newHeadCoach) hireCoach(c, teamId)
    }

    /** When you take over a school, its roster becomes yours (see [Career.roster]). */
    fun userArrived(c: Career, teamId: String) {
        c.league.programs[teamId]?.let { it.players = emptyList(); it.signees = emptyList(); it.signeeStars = emptyList() }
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

}
