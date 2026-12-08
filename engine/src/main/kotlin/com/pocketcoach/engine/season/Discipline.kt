package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.RosterGen
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Morale
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Role
import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

/** What kind of trouble a [DisciplineCase] is. */
@Serializable
enum class CaseKind(val label: String) {
    TEAM_RULE("Team rules"),
    ARREST("Legal trouble"),
    ACADEMIC("Academics"),
}

/** One answer to a discipline case. */
@Serializable
class DisciplineChoice(
    val label: String,
    val effect: String,
    /** Games he sits; [Discipline.INDEFINITE] = until the legal case is settled. */
    val games: Int = 0,
    val dismiss: Boolean = false,
    /** Mandatory tutoring: he skips Thursday practice for the rest of the semester, his grades go up. */
    val tutoring: Boolean = false,
    /** Team chemistry change. */
    val chemistry: Int = 0,
    /** -1 upsets him, +1 makes him happy, 0 no change. */
    val morale: Int = 0,
    /** Hot seat change (fans, the AD and the media watching how you handle it). */
    val heat: Int = 0,
)

/** A decision waiting on the head coach (you, or the computer head coach when you're a coordinator). */
@Serializable
class DisciplineCase(
    val kind: CaseKind,
    val playerId: Int,
    val title: String,
    val body: String,
    val choices: List<DisciplineChoice>,
    /** Felony charge (legal cases): slower to settle, less likely dropped. */
    val serious: Boolean = false,
)

/** A line in the season's discipline and academics log. */
@Serializable
class DisciplineEntry(val season: Int, val week: Int, val text: String, val playerId: Int = 0)

/** A legal case waiting to be settled. */
@Serializable
class LegalCase(val playerId: Int, var weeksLeft: Int, val serious: Boolean)

/** Discipline and academics for your team (save version 25+). */
@Serializable
class DisciplineState(
    var case: DisciplineCase? = null,
    val log: MutableList<DisciplineEntry> = mutableListOf(),
    /** Team-rule strikes this season, by player id (repeat offenders get harsher choices). */
    val strikes: MutableMap<Int, Int> = mutableMapOf(),
    /** Classes missed this semester, by player id. */
    val missedClasses: MutableMap<Int, Int> = mutableMapOf(),
    /** Players in mandatory tutoring this semester (they skip Thursday practice). */
    val tutoring: MutableSet<Int> = mutableSetOf(),
    /** Players who passed fewer than 9 credit hours in the fall: they sit the first 4 games next season unless they catch up. */
    val nineHourRule: MutableSet<Int> = mutableSetOf(),
    val legal: MutableList<LegalCase> = mutableListOf(),
    /** Season of the last fall grades and midterm reports (so each happens once). */
    var fallGradesSeason: Int = 0,
    var midtermSeason: Int = 0,
)

/**
 * Discipline, suspensions and academics. Realistic frequencies for a roster of about 85: a few team-rule
 * problems a season, an arrest every couple of seasons, a conference suspension for fighting now and then, an
 * NCAA sports-betting case very rarely, and one to three players academically ineligible a year.
 *
 * Real rules used: the NCAA's progress-toward-degree GPA minimums (90% of the 2.0 needed to graduate after year
 * one = 1.8, 95% after year two = 1.9, 2.0 after that); football's 9-hour rule (pass fewer than 9 hours in the
 * fall and you miss the first 4 games of next season unless you catch up); the NCAA's ban on betting on any sport
 * it runs or any pro sport, with suspensions of 10-30% of a season; fighting ejections reviewed by the conference.
 * Suspended players still practice; they just don't dress on game day.
 */
object Discipline {
    const val INDEFINITE = 99

    /** Study hall is automatic (staff) for freshmen and anyone under this GPA, like at real schools. */
    const val STUDY_HALL_GPA = 250

    fun state(c: Career): DisciplineState = c.discipline

    // ---------- hidden traits (stable for a player, from the world seed) ----------

    private fun hash(c: Career, p: Player, salt: Long): Random = Random(c.worldSeed * 31 + p.id * 7_919L + salt)

    /** 1..99: how reliably he follows team rules (higher = fewer problems). Hidden. */
    fun character(c: Career, p: Player): Int {
        val r = hash(c, p, 17)
        return (62 + gauss(r) * 18).toInt().coerceIn(5, 99)
    }

    /** His natural GPA level, x100. Hidden. */
    fun aptitude(c: Career, p: Player): Int {
        val r = hash(c, p, 29)
        return (282 + gauss(r) * 48).toInt().coerceIn(150, 400)
    }

    /** NCAA progress-toward-degree minimum GPA for his class (x100). Freshmen have no minimum yet. */
    fun minimumGpa(year: ClassYear): Int = when (year) {
        ClassYear.FR -> 0
        ClassYear.SO -> 180
        ClassYear.JR -> 190
        ClassYear.SR -> 200
    }

    fun inStudyHall(c: Career, p: Player): Boolean =
        p.year == ClassYear.FR || (p.gpa in 1 until STUDY_HALL_GPA) || (state(c).missedClasses[p.id] ?: 0) >= 3 || p.id in state(c).tutoring

    fun gpaText(gpa: Int): String = if (gpa <= 0) "-" else "%d.%02d".format(gpa / 100, gpa % 100)

    /** Players flagged by the academic staff: below the study-hall line, missing classes, or ineligible. */
    fun academicWatch(c: Career): List<Player> {
        ensure(c)
        return c.roster.filter { it.academicHold || it.id in state(c).nineHourRule || it.gpa < STUDY_HALL_GPA || (state(c).missedClasses[it.id] ?: 0) >= 2 }
            .sortedBy { it.gpa }
    }

    fun unavailable(c: Career): List<Player> = c.roster.filter { it.suspended || it.academicHold }

    /** Give every player without a GPA one (new careers, recruits, a new school's roster). */
    fun ensure(c: Career) {
        if (c.roster.none { it.gpa <= 0 }) return
        c.roster = c.roster.map { p ->
            if (p.gpa > 0) p else {
                val r = hash(c, p, 41)
                val start = aptitude(c, p) + (gauss(r) * 20).toInt() + when (p.year) { ClassYear.FR -> 10; else -> 0 }
                // A returning player who is already on the roster has stayed eligible so far.
                val floor = minimumGpa(p.year) + if (p.year == ClassYear.FR) 0 else 8
                p.copy(gpa = max(start, floor).coerceIn(150, 400))
            }
        }.toMutableList()
    }

    private fun log(c: Career, text: String, playerId: Int = 0) {
        val st = state(c)
        st.log.add(0, DisciplineEntry(c.season, c.week, text, playerId))
        // This season and last only, at most 30 lines: the log stays small in the save file.
        st.log.removeAll { it.season < c.season - 1 }
        while (st.log.size > 30) st.log.removeAt(st.log.lastIndex)
    }

    private fun setPlayer(c: Career, id: Int, f: (Player) -> Player) {
        c.roster = c.roster.map { if (it.id == id) f(it) else it }.toMutableList()
    }

    // ---------- weekly ----------

    /** Between weeks of the season: class attendance, team rules, legal trouble, rare NCAA cases, midterms. */
    fun weekly(c: Career) {
        ensure(c)
        val st = state(c)
        val rng = Random(c.worldSeed + c.season * 4_441L + c.week * 37L)
        settleLegal(c)
        // Class attendance: each missed class drags the semester's grades.
        val warned = mutableListOf<Player>()
        for (p in c.roster) {
            val risk = 0.004 + (100 - character(c, p)) * 0.00012 + if (p.year == ClassYear.FR) 0.002 else 0.0
            if (rng.nextDouble() < risk) {
                val n = (st.missedClasses[p.id] ?: 0) + 1
                st.missedClasses[p.id] = n
                if (n == 3) warned += p
            }
        }
        for (p in warned) {
            log(c, "Class checker: ${p.name} (${p.position.label}) has missed 3 classes. He's now in mandatory study hall.", p.id)
        }
        if (c.phase == SeasonPhase.REGULAR && c.week == MIDTERM_WEEK && st.midtermSeason != c.season) midterms(c, rng)
        // One new case at a time; the staff (or the head coach) answers any you leave before kickoff.
        if (st.case == null) {
            val roll = rng.nextDouble()
            st.case = when {
                roll < ARREST_CHANCE -> arrestCase(c, rng)
                roll < ARREST_CHANCE + TEAM_RULE_CHANCE -> teamRuleCase(c, rng)
                else -> null
            }
            if (st.case != null && c.role != Role.HC) headCoachDecides(c)
        }
        if (rng.nextDouble() < BETTING_CHANCE) bettingCase(c, rng)
    }

    /** After your game: a fight can get a player ejected, and the conference adds a suspension. */
    fun afterGame(c: Career, starters: Set<Int>) {
        val rng = Random(c.worldSeed + c.season * 6_007L + c.week * 53L)
        if (rng.nextDouble() >= FIGHT_CHANCE) return
        val p = c.roster.filter { it.id in starters }.minByOrNull { character(c, it) + rng.nextInt(40) } ?: return
        setPlayer(c, p.id) { it.copy(suspendedGames = it.suspendedGames + 1) }
        val conf = c.userTeam.conference
        val text = "${p.name} (${p.position.label}) was ejected for fighting. After review, the ${if (conf.isBlank() || conf == "Independent") "NCAA" else conf} suspended him for the next game."
        log(c, text, p.id)
        c.news.add(0, text)
        News.yourTeam(c, "${p.lastName} suspended one game for fighting", text)
    }

    /** At the end of each week your team played: suspended players have served one more game. */
    fun gamePlayed(c: Career) {
        val back = mutableListOf<Player>()
        c.roster = c.roster.map { p ->
            if (p.suspendedGames in 1 until INDEFINITE) {
                val left = p.suspendedGames - 1
                if (left == 0) back += p
                p.copy(suspendedGames = left)
            } else p
        }.toMutableList()
        for (p in back) log(c, "${p.name} has served his suspension and is back with the team.", p.id)
    }

    // ---------- cases ----------

    private fun pickRisky(c: Career, rng: Random): Player? {
        val pool = c.roster.filter { it.available }
        if (pool.isEmpty()) return null
        // Weighted toward players with poor habits; underclassmen a little more.
        val weights = pool.map { p ->
            val risk = (100 - character(c, p)).toDouble()
            risk * risk * (if (p.year == ClassYear.FR || p.year == ClassYear.SO) 1.3 else 1.0)
        }
        var x = rng.nextDouble() * weights.sum()
        for ((i, w) in weights.withIndex()) { x -= w; if (x <= 0) return pool[i] }
        return pool.last()
    }

    private fun teamRuleCase(c: Career, rng: Random): DisciplineCase? {
        val p = pickRisky(c, rng) ?: return null
        val strikes = state(c).strikes[p.id] ?: 0
        val what = listOf(
            "missed curfew on the road trip", "skipped a team meeting", "was late to practice twice this week",
            "missed a morning workout", "skipped a study hall session", "got into a shoving match with a teammate in practice",
            "missed a team flight and had to be driven", "broke the team's social media rule",
        ).random(rng)
        val star = isStarter(c, p)
        val prior = if (strikes == 0) "It's his first problem." else "It's his ${ordinal(strikes + 1)} problem this season."
        val choices = mutableListOf(
            DisciplineChoice(
                "Handle it in-house", "Early-morning running. He plays Saturday." + if (strikes > 0) " Teammates notice he got another pass." else "",
                chemistry = if (strikes > 0) -3 else 0,
            ),
            DisciplineChoice("Suspend him one game", "He sits the next game. The team sees the rules apply to everyone.", games = 1, chemistry = if (star) 3 else 2, morale = -1),
        )
        if (strikes >= 1) choices += DisciplineChoice("Suspend him two games", "A stronger message for a repeat offender.", games = 2, chemistry = 3, morale = -1)
        if (strikes >= 2) choices += DisciplineChoice("Dismiss him from the team", "He's gone for good. The locker room knows where the line is.", dismiss = true, chemistry = 2, heat = -1)
        return DisciplineCase(
            CaseKind.TEAM_RULE, p.id,
            "${p.name} broke team rules",
            "The ${p.year.label} ${p.position.label} (${p.overall} overall${if (star) ", a starter" else ""}) $what. $prior",
            choices,
        )
    }

    private fun arrestCase(c: Career, rng: Random): DisciplineCase? {
        val p = pickRisky(c, rng) ?: return null
        val serious = rng.nextDouble() < 0.3
        val charge = if (serious) listOf("a felony assault charge", "a felony theft charge", "a felony charge after a fight downtown").random(rng)
        else listOf("a misdemeanor after a bar fight", "a misdemeanor for disorderly conduct", "reckless driving", "a misdemeanor marijuana possession charge", "driving with a suspended license").random(rng)
        val choices = mutableListOf(
            DisciplineChoice(
                "Suspend him indefinitely", "He sits until the legal case is settled (a few weeks). The usual move.",
                games = INDEFINITE, chemistry = 1, morale = -1,
            ),
        )
        if (!serious) choices += DisciplineChoice("Suspend him one game", "A quick, firm answer. Most fans accept it.", games = 1, chemistry = 1, morale = -1)
        choices += DisciplineChoice("Dismiss him from the team", "He's gone for good. The athletic director appreciates it.", dismiss = true, chemistry = if (serious) 2 else -1, heat = -2)
        choices += DisciplineChoice(
            "Let him play while it plays out", "He plays Saturday. Expect criticism from the media and the athletic director.",
            chemistry = -1, morale = 1, heat = if (serious) 10 else 4,
        )
        return DisciplineCase(
            CaseKind.ARREST, p.id,
            "${p.name} arrested",
            "The ${p.year.label} ${p.position.label} (${p.overall} overall) was arrested and faces $charge.",
            choices, serious = serious,
        )
    }

    private fun bettingCase(c: Career, rng: Random) {
        val p = c.roster.filter { it.available }.randomOrNull(rng) ?: return
        // NCAA reinstatement guidelines: the more wagered, the bigger share of the season.
        val share = listOf(10, 20, 30).random(rng)
        val games = max(1, (12 * share + 50) / 100)
        setPlayer(c, p.id) { it.copy(suspendedGames = it.suspendedGames + games) }
        val text = "The NCAA suspended ${p.name} (${p.position.label}) ${plural(games, "game")} ($share% of a season) for betting on pro sports, which NCAA rules ban."
        log(c, text, p.id)
        c.news.add(0, text)
        News.yourTeam(c, "NCAA suspends ${p.lastName} for sports betting", text, big = p.overall >= 75)
        WeekPlanner.bestLineupIfStarterHurt(c)
    }

    private fun isStarter(c: Career, p: Player): Boolean =
        WeekPlanner.ordered(c, p.position).filter { it.available }.take(RosterGen.startersAt(p.position)).any { it.id == p.id }

    /** As OC or DC, the computer head coach handles discipline the way most real coaches do. */
    private fun headCoachDecides(c: Career) {
        val case = state(c).case ?: return
        val idx = when (case.kind) {
            CaseKind.TEAM_RULE -> when (state(c).strikes[case.playerId] ?: 0) { 0 -> 0; 1 -> 1; else -> case.choices.indexOfFirst { it.dismiss } }
            CaseKind.ARREST -> if (case.serious) 0 else 1
            CaseKind.ACADEMIC -> 0
        }
        answer(c, idx.coerceAtLeast(0), byHeadCoach = true)
    }

    /** What your staff do with a case you didn't answer by kickoff. */
    fun staffDecides(c: Career) {
        val case = state(c).case ?: return
        val idx = when (case.kind) {
            CaseKind.TEAM_RULE -> if ((state(c).strikes[case.playerId] ?: 0) == 0) 0 else 1
            CaseKind.ARREST -> 0
            CaseKind.ACADEMIC -> 0
        }
        answer(c, idx, byHeadCoach = c.role != Role.HC)
    }

    /** Answer the current case. */
    fun answer(c: Career, choiceIndex: Int, byHeadCoach: Boolean = false) {
        val st = state(c)
        val case = st.case ?: return
        val ch = case.choices.getOrNull(choiceIndex) ?: return
        st.case = null
        val p = c.roster.firstOrNull { it.id == case.playerId } ?: return
        val who = if (byHeadCoach) "Head coach" else "You"
        if (case.kind == CaseKind.TEAM_RULE) st.strikes[p.id] = (st.strikes[p.id] ?: 0) + 1
        c.chemistry = (c.chemistry + ch.chemistry).coerceIn(0, 100)
        c.hotSeat = (c.hotSeat + ch.heat).coerceIn(0, 100)
        when {
            ch.dismiss -> {
                c.roster = c.roster.filter { it.id != p.id }.toMutableList()
                c.depth.values.forEach { it.remove(p.id) }
                val text = "$who dismissed ${p.name} (${p.position.label}) from the team."
                log(c, text, p.id)
                c.news.add(0, text)
                News.yourTeam(c, "${p.lastName} dismissed from the team", text, big = p.overall >= 75)
            }
            else -> {
                if (ch.tutoring) st.tutoring += p.id
                setPlayer(c, p.id) {
                    it.copy(
                        suspendedGames = if (ch.games >= INDEFINITE) INDEFINITE else it.suspendedGames + ch.games,
                        morale = when { ch.morale < 0 -> Morale.UPSET; ch.morale > 0 -> Morale.HAPPY; else -> it.morale },
                    )
                }
                if (case.kind == CaseKind.ARREST) st.legal += LegalCase(p.id, if (case.serious) 4 else 2, case.serious)
                val text = "${case.title}. $who: ${ch.label.replaceFirstChar { it.lowercase() }}."
                log(c, text, p.id)
                c.news.add(0, text)
                if (case.kind == CaseKind.ARREST || ch.games > 0) News.yourTeam(c, case.title, "${case.body} $who chose to ${ch.label.replaceFirstChar { it.lowercase() }}.", big = case.kind == CaseKind.ARREST && p.overall >= 75)
            }
        }
        if (case.kind != CaseKind.ACADEMIC) c.prep.lockerSet = true
        WeekPlanner.bestLineupIfStarterHurt(c)
        SeasonEngine.refreshUserRatings(c)
    }

    /** Legal cases settle after a few weeks: charges dropped (he's reinstated) or not (more games, or dismissal for a felony). */
    private fun settleLegal(c: Career) {
        val st = state(c)
        val rng = Random(c.worldSeed + c.season * 811L + c.week * 3L)
        for (lc in st.legal.toList()) {
            lc.weeksLeft--
            if (lc.weeksLeft > 0) continue
            st.legal.remove(lc)
            val p = c.roster.firstOrNull { it.id == lc.playerId } ?: continue
            val dropped = rng.nextDouble() < if (lc.serious) 0.45 else 0.65
            val indefinite = p.suspendedGames >= INDEFINITE
            when {
                dropped -> {
                    if (indefinite) setPlayer(c, p.id) { it.copy(suspendedGames = 0) }
                    log(c, "Charges against ${p.name} were dropped.${if (indefinite) " He's reinstated." else ""}", p.id)
                }
                lc.serious -> {
                    c.roster = c.roster.filter { it.id != p.id }.toMutableList()
                    c.depth.values.forEach { it.remove(p.id) }
                    val text = "${p.name} pleaded guilty to a felony and was dismissed from the team."
                    log(c, text, p.id)
                    c.news.add(0, text)
                }
                else -> {
                    if (indefinite) setPlayer(c, p.id) { it.copy(suspendedGames = 1) }
                    log(c, "${p.name} accepted a plea deal on a misdemeanor.${if (indefinite) " He'll sit one more game, then he's back." else ""}", p.id)
                }
            }
        }
    }

    // ---------- academics ----------

    /** A semester GPA this low means he passed fewer than 9 credit hours (about 1 player a season). */
    const val FAILED_SEMESTER = 140

    /** Week of midterm progress reports in the fall. */
    const val MIDTERM_WEEK = 7

    private fun semesterGpa(c: Career, p: Player, rng: Random, inSeason: Boolean): Int {
        val st = state(c)
        val missed = if (inSeason) st.missedClasses[p.id] ?: 0 else 0
        val support = (if (inStudyHall(c, p)) 10 else 0) + (if (p.id in st.tutoring) 25 else 0) + Facilities.academicBonus(c)
        return (aptitude(c, p) + gauss(rng) * 38 - missed * 9 + support - (if (inSeason) 8 else 0)).toInt().coerceIn(0, 400)
    }

    private fun midterms(c: Career, rng: Random) {
        val st = state(c)
        st.midtermSeason = c.season
        val probe = Random(rng.nextLong())
        val failing = c.roster.filter { p -> p.id !in st.tutoring && semesterGpa(c, p, Random(probe.nextLong()), true) < 170 }
        if (failing.isEmpty()) {
            log(c, "Midterm progress reports: nobody is failing a class.")
            return
        }
        log(c, "Midterm progress reports: ${failing.joinToString { it.name }} ${if (failing.size == 1) "is" else "are"} failing at least one class.")
        // The best of them becomes a decision; the staff put the rest in tutoring.
        val top = failing.maxByOrNull { it.overall }!!
        failing.filter { it.id != top.id }.forEach { st.tutoring += it.id }
        if (st.case == null) {
            st.case = DisciplineCase(
                CaseKind.ACADEMIC, top.id,
                "${top.name} is failing a class",
                "Midterm reports are in. The ${top.year.label} ${top.position.label} (${top.overall} overall, GPA ${gpaText(top.gpa)}) is failing a class. " +
                    "If his fall grades are bad he can miss the bowl, and passing under 9 hours costs him the first 4 games next season.",
                listOf(
                    DisciplineChoice("Mandatory tutoring", "He skips Thursday practice for the rest of the semester (a little less growth) and his grades should come up.", tutoring = true),
                    DisciplineChoice("Leave it to him", "He keeps practicing every day. His grades are his own business.", morale = 1),
                ),
            )
            if (c.role != Role.HC) headCoachDecides(c)
        } else st.tutoring += top.id
    }

    /** Players who skip Thursday practice for tutoring. */
    fun skipsThursday(c: Career, p: Player): Boolean = p.id in c.discipline.tutoring

    /**
     * Fall grades come out after the conference title games: semester GPAs post, anyone who failed most of his
     * classes is ruled ineligible for the bowl or playoff, and anyone under 9 hours is flagged for the 9-hour rule.
     */
    fun fallGrades(c: Career) {
        val st = state(c)
        if (st.fallGradesSeason == c.season) return
        st.fallGradesSeason = c.season
        ensure(c)
        val rng = Random(c.worldSeed + c.season * 9_173L)
        val out = mutableListOf<Player>()
        c.roster = c.roster.map { p ->
            val sem = semesterGpa(c, p, rng, true)
            val gpa = ((p.gpa * 3 + sem) / 4).coerceIn(0, 400)
            if (sem < FAILED_SEMESTER) {
                st.nineHourRule += p.id
                out += p
                p.copy(gpa = gpa, academicHold = true)
            } else p.copy(gpa = gpa)
        }.toMutableList()
        st.missedClasses.clear()
        st.tutoring.clear()
        if (out.isEmpty()) {
            log(c, "Fall grades are in. Everyone on the roster stays eligible.")
        } else {
            val names = out.joinToString { "${it.position.label} ${it.name}" }
            val text = "Fall grades: $names passed fewer than 9 credit hours and ${if (out.size == 1) "is" else "are"} academically ineligible for the postseason. " +
                "Under football's 9-hour rule ${if (out.size == 1) "he also misses" else "they also miss"} the first 4 games next season unless ${if (out.size == 1) "he catches" else "they catch"} up in spring and summer school."
            log(c, text)
            c.news.add(0, text)
            News.yourTeam(c, "${plural(out.size, "player")} academically ineligible for the postseason", text, big = out.any { it.overall >= 75 })
            WeekPlanner.bestLineupIfStarterHurt(c)
        }
    }

    /**
     * Start of a new season (after spring semester and summer school): spring grades post, the NCAA's
     * progress-toward-degree minimums are checked for each class, and the 9-hour rule's suspensions start.
     */
    fun seasonStart(c: Career) {
        val st = state(c)
        ensure(c)
        val rng = Random(c.worldSeed + c.season * 7_717L)
        val first = c.history.isEmpty() && st.fallGradesSeason == 0
        val ineligible = mutableListOf<Player>()
        val nineHour = mutableListOf<Player>()
        val caughtUp = mutableListOf<Player>()
        c.roster = c.roster.map { p ->
            if (first || p.year == ClassYear.FR) return@map p.copy(academicHold = false)
            val spring = semesterGpa(c, p, rng, false)
            var gpa = ((p.gpa * 3 + spring) / 4).coerceIn(0, 400)
            val min = minimumGpa(p.year)
            // Summer school saves most players who are close.
            if (gpa < min && min - gpa <= 15 && rng.nextDouble() < 0.6) gpa = min
            var games = p.suspendedGames
            if (p.id in st.nineHourRule) {
                // Real rule: passing 27 hours over the year (spring + summer) restores eligibility.
                if (spring >= 230 || rng.nextDouble() < 0.35) caughtUp += p else { nineHour += p; games = min(INDEFINITE - 1, games + 4) }
            }
            val hold = gpa < min
            if (hold) ineligible += p
            p.copy(gpa = gpa, academicHold = hold, suspendedGames = games)
        }.toMutableList()
        st.nineHourRule.clear()
        st.strikes.clear()
        st.missedClasses.clear()
        st.tutoring.clear()
        st.legal.clear()
        // Indefinite suspensions from last season's legal cases end with the new season.
        c.roster = c.roster.map { if (it.suspendedGames >= INDEFINITE) it.copy(suspendedGames = 2) else it }.toMutableList()
        st.case = null
        if (first) return
        for (p in caughtUp) log(c, "${p.name} caught up in summer school and is eligible from week 1.", p.id)
        for (p in nineHour) log(c, "9-hour rule: ${p.name} (${p.position.label}) sits the first 4 games.", p.id)
        if (ineligible.isNotEmpty()) {
            val text = "Academically ineligible for the ${c.season} season: " + ineligible.joinToString { "${it.position.label} ${it.name} (GPA ${gpaText(it.gpa)}, needs ${gpaText(minimumGpa(it.year))})" } + "."
            log(c, text)
            c.news.add(0, text)
            News.yourTeam(c, "${plural(ineligible.size, "player")} academically ineligible this season", text, big = ineligible.any { it.overall >= 78 })
        } else log(c, "Summer eligibility check: everyone meets the NCAA's progress-toward-degree rules.")
        c.depth = com.pocketcoach.engine.sim.TeamFactory.bestDepth(c.roster).mapValues { it.value.toMutableList() }.toMutableMap()
        // Spring game battle winners keep the job they won.
        SpringGame.honorBattles(c, c.depth)
    }

    // ---------- tuning (per week, team-wide) ----------

    /** About 2 team-rule problems a season. */
    const val TEAM_RULE_CHANCE = 0.15
    /** About one arrest every two seasons. */
    const val ARREST_CHANCE = 0.035
    /** Very rare: about once in 20 seasons. */
    const val BETTING_CHANCE = 0.004
    /** A fight ejection after about 1 game in 60. */
    const val FIGHT_CHANCE = 0.017

    private fun ordinal(n: Int) = when (n) { 2 -> "second"; 3 -> "third"; 4 -> "fourth"; else -> "${n}th" }

    private fun gauss(rng: Random): Double {
        var u = 0.0
        while (u == 0.0) u = rng.nextDouble()
        val v = rng.nextDouble()
        return sqrt(-2.0 * kotlin.math.ln(u)) * kotlin.math.cos(2 * Math.PI * v)
    }
}
