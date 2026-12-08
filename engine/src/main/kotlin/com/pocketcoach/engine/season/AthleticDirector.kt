package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.Names
import com.pocketcoach.engine.model.Role
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * What kind of boss an athletic director is. The style sets what the AD asks of you each season, how hard bad
 * results land (patience) and how freely money flows (generosity); each AD also has their own numbers around it.
 */
@Serializable
enum class AdStyle(
    val label: String,
    val blurb: String,
    val cares: String,
    /** Typical patience and generosity (1..99) for this style. */
    val patience: Int,
    val generosity: Int,
) {
    WIN_NOW("Win-now", "Spent big to get here and wants trophies now, not in five years.", "Wins, rankings and the playoff", 25, 70),
    BUILDER("Program builder", "Thinks in five-year plans and backs coaches who build the right way.", "Recruiting classes and steady progress", 75, 55),
    BUDGET_HAWK("Budget hawk", "Came up through the business office. Every dollar has to earn its keep.", "Staying on budget and getting value for money", 50, 25),
    FUNDRAISER("Fundraiser", "Lives on the phone with donors and keeps the boosters happy.", "Rivalry wins and keeping donors excited", 45, 65),
    SPOTLIGHT("Spotlight seeker", "Wants the program on national TV and in every headline.", "National rankings and big-stage wins", 40, 55),
    OLD_SCHOOL("Old school", "A former coach. Loyal and patient, but hates drama.", "A close locker room and doing things the right way", 70, 45),
}

/** One school's athletic director. Names are generated (no real people). */
@Serializable
class AthleticDirector(
    val name: String,
    /** Birth year. */
    val born: Int,
    val style: AdStyle,
    /** 1..99: high = slow to blame the coach. */
    val patience: Int,
    /** 1..99: high = bigger staff budget and more facilities money. */
    val generosity: Int,
    /** First season on the job at this school. */
    val since: Int,
    /** Where they came from, for the profile. */
    val background: String,
) {
    fun age(season: Int) = season - born
}

/** Something the AD wants this season, on top of the season goals. */
@Serializable
enum class DemandKind { BEAT_RIVAL, FINISH_RANKED, TOP_CLASS, POSTSEASON_WIN, CHEMISTRY, UNDER_BUDGET }

@Serializable
class AdDemand(
    val kind: DemandKind,
    val text: String,
    val target: Int,
    val season: Int,
    val opponentId: String = "",
    /** You agreed to it at the preseason meeting (pushing back drops it). */
    var accepted: Boolean = true,
    var met: Boolean? = null,
)

/** What tapping a meeting answer does. Outcomes with a roll are settled when you tap. */
@Serializable
enum class AdAction {
    AGREE_DEMAND, PUSH_BACK, ASK_BUDGET, OFFER_SAVINGS, KEEP_BUDGET,
    ASK_PATIENCE, TAKE_BLAME, BLAME_INJURIES, THANK, ASK_FACILITIES,
    ASK_RESOURCES, COMMIT_PRIORITIES, NOTHING,
}

@Serializable
class AdChoice(val label: String, val effect: String, val action: AdAction, val enabled: Boolean = true, val why: String = "")

@Serializable
class AdTopic(val prompt: String, val choices: List<AdChoice>, var answered: Int? = null, var result: String = "")

@Serializable
enum class MeetingKind(val label: String) { PRESEASON("Preseason meeting"), MIDSEASON("Midseason check-in"), REVIEW("End-of-season review") }

@Serializable
class AdMeeting(val kind: MeetingKind, val season: Int, val intro: String, val topics: List<AdTopic>) {
    val done get() = topics.all { it.answered != null }
}

/** Your school's athletic director and your relationship with them. Belongs to the school, like facilities. */
@Serializable
class AdState(
    val teamId: String,
    var ad: AthleticDirector,
    /** 0..100: how much the AD trusts you. Low trust can cost you the job; high trust can save it once. */
    var confidence: Int = 55,
    var demand: AdDemand? = null,
    var meeting: AdMeeting? = null,
    /** Staff budget change agreed for this season, in percent (+10 after a granted ask, -5 after offering savings). */
    var budgetPct: Int = 0,
    var budgetSeason: Int = 0,
    /** Season the AD stood by you after the board wanted you out (once per AD). */
    var stoodBySeason: Int = 0,
    /** Season you went over the AD's head to the university president (once per job). */
    var presidentSeason: Int = 0,
    /** How many times the AD has changed at this school (picks the next AD). */
    var generation: Int = 0,
    /** Recent moments, newest first. */
    val log: MutableList<String> = mutableListOf(),
)

/**
 * The athletic director (approved December 2026): a boss with a personality who sets your staff budget and
 * facilities money, meets with you three times a season, makes one demand a season, decides with the hot seat
 * whether you keep your job, and can leave and be replaced. As OC or DC your boss is the head coach, so the AD's
 * meetings and demands go to them; you only see the AD's profile.
 */
object AthleticDirectors {
    const val MIDSEASON_WEEK = 7

    private val femaleFirst = listOf("Allison", "Andrea", "Beth", "Carla", "Dana", "Erin", "Gwen", "Heather", "Jill", "Karen",
        "Laura", "Lisa", "Megan", "Monica", "Nora", "Renee", "Sandra", "Tracy", "Valerie", "Wendy")
    private val backgrounds = listOf(
        "Former deputy AD at a Power 4 school", "Former college quarterback and fundraising chief", "Came from a pro team's front office",
        "Spent 20 years in the business office", "Former head coach of another sport here", "Ran a Group of Six athletic department",
        "Former conference office executive", "Alum and former booster club president",
    )

    fun state(c: Career): AdState {
        val s = c.ad
        if (s != null && s.teamId == c.userTeamId) return s
        val fresh = AdState(c.userTeamId, forSchool(c, c.userTeamId, c.season), confidence = startConfidence(c))
        c.ad = fresh
        return fresh
    }

    /** The AD at any school (same every time for a school and season, so job offers can show who you'd work for). */
    fun forSchool(c: Career, teamId: String, season: Int, generation: Int = 0, newHire: Boolean = false): AthleticDirector {
        val rng = Random(c.worldSeed + teamId.hashCode() * 131L + generation * 7919L)
        val style = AdStyle.entries[rng.nextInt(AdStyle.entries.size)]
        val first = if (rng.nextInt(100) < 18) femaleFirst[rng.nextInt(femaleFirst.size)] else Names.first[rng.nextInt(Names.first.size)]
        val name = "$first ${Names.lastFor(first, rng)}"
        val prestige = c.ts(teamId)?.prestige ?: 50
        // Big programs hire win-now ADs more often... and pay more, whoever it is.
        val gen = (style.generosity + rng.nextInt(-15, 16) + (prestige - 50) / 5).coerceIn(5, 95)
        val pat = (style.patience + rng.nextInt(-15, 16) - (prestige - 50) / 6).coerceIn(5, 95)
        val since = if (newHire) season else season - rng.nextInt(0, 9)
        return AthleticDirector(name, season - rng.nextInt(42, 66), style, pat, gen, since, backgrounds[rng.nextInt(backgrounds.size)])
    }

    private fun startConfidence(c: Career) = (45 + (c.reputation - 40) / 4).coerceIn(35, 65)

    // ---------- money ----------

    /** Multiplier on the coordinators' staff budget: the AD's generosity plus this season's budget meeting. */
    fun staffBudgetFactor(c: Career): Double {
        val s = state(c)
        val meeting = if (s.budgetSeason == c.season) s.budgetPct / 100.0 else 0.0
        return 0.85 + s.ad.generosity * 0.003 + meeting
    }

    /** Multiplier on yearly facilities donations (builders and fundraisers push more money into buildings). */
    fun facilitiesFactor(c: Career): Double {
        val s = state(c)
        val bonus = when (s.ad.style) { AdStyle.BUILDER, AdStyle.FUNDRAISER -> 0.08; AdStyle.BUDGET_HAWK -> -0.06; else -> 0.0 }
        return 0.88 + s.ad.generosity * 0.0024 + bonus
    }

    /** How hard results move the hot seat under this AD (head coaches only; a coordinator's boss is the head coach). */
    fun pressure(c: Career): Double {
        if (c.role != Role.HC) return 1.0
        return 1.3 - state(c).ad.patience * 0.006
    }

    fun scaleHotSeat(c: Career, delta: Int): Int = if (delta > 0) (delta * pressure(c)).roundToInt() else delta

    // ---------- the season ----------

    /** Season start: the AD sets this season's demand and calls you in (head coaches). */
    fun seasonStart(c: Career) {
        val s = state(c)
        if (c.role != Role.HC) { s.demand = null; s.meeting = null; return }
        val demand = makeDemand(c)
        s.demand = demand
        val lvl = Goals.level(c)
        val intro = "${s.ad.name} goes over the season. \"This is a ${lvl.label.lowercase()}. ${lvl.blurb}\"" +
            (demand?.let { " And one more thing: \"${it.text}.\"" } ?: "")
        val topics = mutableListOf<AdTopic>()
        if (demand != null) {
            val canPushBack = s.confidence >= 35
            topics += AdTopic("The AD wants you to ${demand.text.replaceFirstChar { it.lowercase() }}.", listOf(
                AdChoice("Agree", "Trust +3 now. Deliver for +10 trust and a cooler hot seat; miss it and both go the wrong way.", AdAction.AGREE_DEMAND),
                AdChoice("Push back", "Trust -6, and the demand is dropped.", AdAction.PUSH_BACK, enabled = canPushBack,
                    why = if (canPushBack) "" else "The AD isn't asking. You need more trust to push back."),
            ))
        }
        topics += AdTopic("Your staff budget is ${Recruiting.money(Staff.budgetK(c))} for the coordinators.", listOf(
            AdChoice("Ask for 10% more", "The AD may say yes (more trust and a generous AD help). A no costs a little trust.", AdAction.ASK_BUDGET),
            AdChoice("Offer to save 5%", "Smaller budget, more trust (a budget hawk loves it).", AdAction.OFFER_SAVINGS),
            AdChoice("Keep it as is", "No change.", AdAction.KEEP_BUDGET),
        ))
        s.meeting = AdMeeting(MeetingKind.PRESEASON, c.season, intro, topics)
        s.log.add(0, "${c.season} preseason: ${s.ad.name} called you in." + (demand?.let { " Demand: ${it.text}." } ?: ""))
        trimLog(s)
    }

    private fun makeDemand(c: Career): AdDemand? {
        val s = state(c)
        val lvl = Goals.level(c)
        val rival = c.schedule.filter { it.involves(c.userTeamId) && !Postseason.isPostseasonGame(c, it) && it.rivalry.isNotEmpty() }
            .maxByOrNull { c.ts(it.opponentOf(c.userTeamId))?.prestige ?: 0 }
        val rankTarget = when (lvl) { JobLevel.BLUE_BLOOD -> 10; JobLevel.CONTENDER -> 15; else -> 25 }
        val canRank = lvl != JobLevel.BUILDING || c.userSeason.prestige >= 40
        return when (s.ad.style) {
            AdStyle.FUNDRAISER -> rival?.let { g ->
                val opp = g.opponentOf(c.userTeamId)
                AdDemand(DemandKind.BEAT_RIVAL, "Beat ${c.info(opp).school} (${g.rivalry}). The donors live for it", 1, c.season, opp)
            } ?: AdDemand(DemandKind.POSTSEASON_WIN, "Win a bowl or playoff game. Donors want a trip worth taking", 1, c.season)
            AdStyle.SPOTLIGHT -> if (canRank) AdDemand(DemandKind.FINISH_RANKED, "Finish the season in the top $rankTarget", rankTarget, c.season)
                else AdDemand(DemandKind.POSTSEASON_WIN, "Win a bowl game on national TV", 1, c.season)
            AdStyle.WIN_NOW -> if (lvl == JobLevel.BLUE_BLOOD || lvl == JobLevel.CONTENDER) AdDemand(DemandKind.FINISH_RANKED, "Finish in the top $rankTarget", rankTarget, c.season)
                else AdDemand(DemandKind.POSTSEASON_WIN, "Win a postseason game this year", 1, c.season)
            AdStyle.BUILDER -> {
                val now = Recruiting.classRank(c)
                val target = (now * 0.8).roundToInt().coerceIn(5, 80)
                AdDemand(DemandKind.TOP_CLASS, "Sign a top-$target recruiting class", target, c.season)
            }
            AdStyle.OLD_SCHOOL -> {
                val target = (c.chemistry + 5).coerceIn(55, 80)
                AdDemand(DemandKind.CHEMISTRY, "Keep the locker room together (team chemistry $target or better at season end)", target, c.season)
            }
            AdStyle.BUDGET_HAWK -> {
                val budget = Staff.budgetK(c)
                AdDemand(DemandKind.UNDER_BUDGET, "Keep the coordinators' pay under 90% of the staff budget", (budget * 0.9).roundToInt(), c.season)
            }
        }
    }

    /** Week start: the midseason check-in (head coaches). A meeting left unanswered for a week is skipped quietly. */
    fun weekStart(c: Career) {
        val s = state(c)
        s.meeting?.let { m -> if (!m.done && (m.kind != MeetingKind.PRESEASON || c.week > 2)) skip(c) }
        if (c.role != Role.HC || c.phase != SeasonPhase.REGULAR || c.week != MIDSEASON_WEEK) return
        val t = c.userSeason
        val played = t.wins + t.losses
        if (played == 0) return
        val onPace = c.expectedWins * played / c.schedule.count { it.involves(c.userTeamId) && !Postseason.isPostseasonGame(c, it) }.coerceAtLeast(1)
        val good = t.wins >= onPace - 0.3
        val hurt = WeekTodo.injuredStarters(c).size
        val intro = if (good) "${s.ad.name} stops by your office. \"${t.record}. I like what I'm seeing. Keep it going.\""
            else "${s.ad.name} stops by your office. \"${t.record} isn't what we talked about in August. What's going on?\""
        val choices = if (good) listOf(
            AdChoice("Ask for facilities money", "With enough trust, the AD adds money to the facilities fund. Trust -3 either way.", AdAction.ASK_FACILITIES,
                enabled = s.confidence >= 55, why = if (s.confidence >= 55) "" else "You need more of the AD's trust first."),
            AdChoice("Thank the AD for the support", "Trust +3.", AdAction.THANK),
            AdChoice("Keep it short", "No change.", AdAction.NOTHING),
        ) else listOf(
            AdChoice("Ask for patience", "A patient AD gives it (trust up, hot seat down). An impatient one doesn't like hearing it.", AdAction.ASK_PATIENCE),
            AdChoice("Take the blame", "Trust +3. Owning it plays well with any boss.", AdAction.TAKE_BLAME),
            AdChoice("Point to the injuries", if (hurt >= 2) "You have $hurt starters hurt: a fair point. Trust +1." else "Few starters are hurt, so it sounds like an excuse. Trust -4.", AdAction.BLAME_INJURIES),
            AdChoice("Keep it short", "No change.", AdAction.NOTHING),
        )
        s.meeting = AdMeeting(MeetingKind.MIDSEASON, c.season, intro, listOf(AdTopic("How do you answer?", choices)))
        s.log.add(0, "${c.season} week $MIDSEASON_WEEK: midseason check-in at ${t.record}.")
        trimLog(s)
    }

    /** After each of your games: the AD's trust moves with the things this AD cares about. */
    fun afterGame(c: Career, g: ScheduledGame, won: Boolean, winChance: Double) {
        if (c.role != Role.HC) return
        val s = state(c)
        val opp = g.opponentOf(c.userTeamId)
        var d = if (won) (if (winChance < 0.4) 2 else 0) else (if (winChance > 0.7) -3 else -1)
        when (s.ad.style) {
            AdStyle.FUNDRAISER -> if (g.rivalry.isNotEmpty()) d += if (won) 4 else -4
            AdStyle.SPOTLIGHT -> if ((c.ts(opp)?.rank ?: 0) in 1..25) d += if (won) 4 else -1
            AdStyle.WIN_NOW -> d += if (won) 1 else -2
            else -> {}
        }
        s.confidence = (s.confidence + d).coerceIn(0, 100)
    }

    // ---------- meetings ----------

    /** Answer a meeting topic. Returns the result line. */
    fun answer(c: Career, topicIndex: Int, choiceIndex: Int): String? {
        val s = state(c)
        val m = s.meeting ?: return null
        val topic = m.topics.getOrNull(topicIndex) ?: return null
        if (topic.answered != null) return null
        val choice = topic.choices.getOrNull(choiceIndex) ?: return null
        if (!choice.enabled) return null
        val rng = Random(c.worldSeed + c.season * 409L + c.week * 31L + topicIndex)
        val r = apply(c, s, choice.action, rng)
        topic.answered = choiceIndex
        topic.result = r
        s.log.add(0, "${m.kind.label}: ${choice.label}. $r")
        trimLog(s)
        if (m.done) s.meeting = null.also { c.news.add(0, "You met with athletic director ${s.ad.name}. $r") }
        return r
    }

    /** Skip the rest of a meeting: nothing changes (a demand you didn't push back on stands). */
    fun skip(c: Career) {
        val s = state(c)
        val m = s.meeting ?: return
        if (m.topics.any { it.answered == null }) s.log.add(0, "${m.kind.label}: skipped.")
        trimLog(s)
        s.meeting = null
    }

    private fun bump(s: AdState, d: Int) { s.confidence = (s.confidence + d).coerceIn(0, 100) }

    private fun apply(c: Career, s: AdState, a: AdAction, rng: Random): String {
        val ad = s.ad
        return when (a) {
            AdAction.AGREE_DEMAND -> { s.demand?.accepted = true; bump(s, 3); "You agreed. The AD will hold you to it." }
            AdAction.PUSH_BACK -> { s.demand?.accepted = false; bump(s, -6); "The AD dropped it, but didn't love hearing no." }
            AdAction.ASK_BUDGET -> {
                val last = c.history.lastOrNull { it.teamId == c.userTeamId }?.grade ?: 50
                val chance = (ad.generosity * 0.5 + s.confidence * 0.5 + (last - 50) * 0.5 - 20).coerceIn(5.0, 90.0)
                if (rng.nextInt(100) < chance) { s.budgetPct = 10; s.budgetSeason = c.season; bump(s, -1); "Granted: the staff budget is now ${Recruiting.money(Staff.budgetK(c))}." }
                else { bump(s, -3); "Denied. \"We all have to live within our means.\"" }
            }
            AdAction.OFFER_SAVINGS -> {
                s.budgetPct = -5; s.budgetSeason = c.season
                bump(s, if (ad.style == AdStyle.BUDGET_HAWK) 7 else 3)
                "The staff budget drops to ${Recruiting.money(Staff.budgetK(c))}. The AD appreciated it."
            }
            AdAction.KEEP_BUDGET -> "No change to the budget."
            AdAction.ASK_PATIENCE -> if (ad.patience >= 55) { bump(s, 2); c.hotSeat = (c.hotSeat - 3).coerceAtLeast(0); "\"You'll get your time.\" Hot seat cools a little." }
                else { bump(s, -4); "\"Patience is for people who are winning.\"" }
            AdAction.TAKE_BLAME -> { bump(s, 3); "The AD respects that you owned it." }
            AdAction.BLAME_INJURIES -> if (WeekTodo.injuredStarters(c).size >= 2) { bump(s, 1); "The AD nods. It's been a rough run of injuries." }
                else { bump(s, -4); "\"Everybody has injuries.\"" }
            AdAction.THANK -> { bump(s, 3); "The AD is glad to hear it." }
            AdAction.ASK_FACILITIES -> {
                bump(s, -3)
                if (s.confidence + ad.generosity / 2 + rng.nextInt(0, 30) >= 75) {
                    val gift = (Facilities.yearlyIncomeK(c) * (0.15 + ad.generosity / 400.0)).roundToInt()
                    Facilities.state(c).fundK += gift
                    "The AD found ${Recruiting.money(gift)} for the facilities fund."
                } else "\"Not this year. Win and we'll talk.\""
            }
            AdAction.ASK_RESOURCES -> {
                if (s.confidence >= 60) { s.budgetPct = 8; s.budgetSeason = c.season + 1; bump(s, -2); "Next season's staff budget goes up 8%." }
                else { bump(s, -4); "\"Earn it first.\"" }
            }
            AdAction.COMMIT_PRIORITIES -> { bump(s, 4); "The AD likes hearing that: ${ad.style.cares.lowercase()}." }
            AdAction.NOTHING -> "Nothing changed."
        }
    }

    // ---------- season end ----------

    /** Settle the demand and the season with the AD. Returns news lines. Call after goals are evaluated. */
    fun closeSeason(c: Career, goalsMet: Int, goalsTotal: Int): List<String> {
        val s = state(c)
        if (c.role != Role.HC) return emptyList()
        skip(c)
        val out = mutableListOf<String>()
        bump(s, goalsMet * 5 - (goalsTotal - goalsMet) * 6)
        val d = s.demand
        if (d != null && d.season == c.season) {
            d.met = demandMet(c, d)
            if (d.accepted) {
                if (d.met == true) { bump(s, 10); c.hotSeat = (c.hotSeat - 6).coerceAtLeast(0); out += "You delivered on the AD's demand: ${d.text}." }
                else { bump(s, -10); c.hotSeat = (c.hotSeat + scaleHotSeat(c, 7)).coerceAtMost(100); out += "You fell short of the AD's demand: ${d.text}." }
            }
        }
        return out
    }

    fun demandMet(c: Career, d: AdDemand): Boolean = when (d.kind) {
        DemandKind.BEAT_RIVAL -> c.schedule.any { it.played && it.involves(c.userTeamId) && it.involves(d.opponentId) && it.winnerId() == c.userTeamId }
        DemandKind.FINISH_RANKED -> c.userSeason.rank in 1..d.target
        DemandKind.TOP_CLASS -> Recruiting.classRank(c) <= d.target
        DemandKind.POSTSEASON_WIN -> c.schedule.any { it.played && it.involves(c.userTeamId) && it.week >= c.firstPostseasonWeek && it.winnerId() == c.userTeamId }
        DemandKind.CHEMISTRY -> c.chemistry >= d.target
        DemandKind.UNDER_BUDGET -> Staff.payrollK(c) <= d.target
    }

    /** Progress line for the AD screen. */
    fun demandProgress(c: Career, d: AdDemand): String = when (d.kind) {
        DemandKind.BEAT_RIVAL -> {
            val g = c.schedule.filter { it.involves(c.userTeamId) && it.involves(d.opponentId) }
            if (g.none { it.played }) "Not played yet" else if (demandMet(c, d)) "Won" else "Lost"
        }
        DemandKind.FINISH_RANKED -> if (c.userSeason.rank in 1..25) "Ranked No. ${c.userSeason.rank} now" else "Unranked now"
        DemandKind.TOP_CLASS -> "Class ranked No. ${Recruiting.classRank(c)} now"
        DemandKind.POSTSEASON_WIN -> if (demandMet(c, d)) "Won" else "Decided in the postseason"
        DemandKind.CHEMISTRY -> "Chemistry ${c.chemistry} now"
        DemandKind.UNDER_BUDGET -> "Pay ${Recruiting.money(Staff.payrollK(c))} of ${Recruiting.money(d.target)} allowed"
    }

    /**
     * The AD has the final say on firing. Very low trust plus a hot seat costs you the job even when the goals
     * alone wouldn't; very high trust saves you once per AD (never on Ruthless). Never fires on "Firing off" or
     * in a first season here.
     */
    fun decideFiring(c: Career, firedByGoals: Boolean): Boolean {
        if (c.role != Role.HC || c.difficulty == Difficulty.NO_FIRING) return firedByGoals
        val s = state(c)
        if (firedByGoals) {
            if (c.difficulty != Difficulty.RUTHLESS && s.confidence >= 75 && s.stoodBySeason == 0) {
                s.stoodBySeason = c.season
                bump(s, -30)
                c.news.add(0, "Athletic director ${s.ad.name} stood by you against the boosters. You get one more year.")
                s.log.add(0, "${c.season}: the AD saved your job. That won't happen twice.")
                return false
            }
            return true
        }
        val honeymoon = Goals.seasonsInJob(c) == 0
        if (!honeymoon && s.confidence <= 10 && c.hotSeat >= 70) {
            c.news.add(0, "Athletic director ${s.ad.name} lost faith in you.")
            return true
        }
        return false
    }

    /** End-of-season review meeting (head coaches who keep the job). */
    fun reviewMeeting(c: Career) {
        val s = state(c)
        if (c.role != Role.HC || c.fired) return
        val d = s.demand?.takeIf { it.season == c.season && it.accepted }
        val verdict = when {
            s.confidence >= 70 -> "\"Good year. You have my full support.\""
            s.confidence >= 45 -> "\"Solid. Let's build on it.\""
            s.confidence >= 25 -> "\"We need more from you next year.\""
            else -> "\"I'll be honest: I'm running out of reasons to defend you.\""
        }
        val demandLine = d?.let { if (it.met == true) " You did what I asked." else " You didn't do what I asked." } ?: ""
        s.meeting = AdMeeting(MeetingKind.REVIEW, c.season, "${s.ad.name}: $verdict$demandLine", listOf(
            AdTopic("Anything you need for next season?", listOf(
                AdChoice("Ask for more resources", "With trust 60+, next season's staff budget goes up 8%. Otherwise trust -4.", AdAction.ASK_RESOURCES),
                AdChoice("Promise to focus on the AD's priorities", "Trust +4.", AdAction.COMMIT_PRIORITIES),
                AdChoice("Nothing for now", "No change.", AdAction.NOTHING),
            )),
        ))
    }

    // ---------- the AD changes ----------

    /**
     * Offseason (you stayed): the AD may retire, leave for a bigger job or be let go. A new AD starts fresh with
     * you, but if your seat is already hot, a new boss often wants their own coach. Returns news lines.
     */
    fun offseason(c: Career): List<String> {
        val s = state(c)
        // A coordinator's demand and meeting were never theirs; clear stale ones.
        if (c.role != Role.HC) { s.meeting = null; s.demand = null }
        val rng = Random(c.worldSeed + c.season * 61L + c.userTeamId.hashCode())
        val ad = s.ad
        val years = c.season - ad.since
        val age = ad.age(c.season)
        val wins = c.userSeason.wins
        val chance = 5 + (if (age >= 64) 18 else 0) + (if (years >= 10) 6 else 0) + (if (wins <= 4) 6 else 0) + (if (wins >= 10) 4 else 0)
        if (rng.nextInt(100) >= chance) return emptyList()
        val why = when {
            age >= 64 -> "retired"
            wins >= 10 -> "left for a bigger athletic director job"
            wins <= 4 -> "was let go by the university president"
            else -> listOf("retired", "left for another job", "stepped down")[rng.nextInt(3)]
        }
        return replace(c, s, "Athletic director ${ad.name} $why.")
    }

    private fun replace(c: Career, s: AdState, headline: String): List<String> {
        s.generation++
        val next = forSchool(c, c.userTeamId, c.season + 1, generation = s.generation, newHire = true)
        val out = mutableListOf(headline, "${c.userTeam.school} hired ${next.name} (${next.style.label.lowercase()}) as athletic director.")
        s.ad = next
        s.confidence = 50
        s.demand = null
        s.meeting = null
        s.budgetPct = 0
        s.stoodBySeason = 0
        if (c.role == Role.HC && c.hotSeat >= 60) {
            c.hotSeat = (c.hotSeat + 8).coerceAtMost(100)
            out += "The new AD didn't hire you. With your seat already warm, that's a risk."
        }
        s.log.add(0, "New AD: ${next.name}, ${next.style.label.lowercase()}.")
        trimLog(s)
        return out
    }

    /** Why you can't go to the university president right now, or null if you can. */
    fun presidentProblem(c: Career): String? {
        val s = state(c)
        return when {
            c.role != Role.HC -> "Only head coaches have the president's ear"
            c.fired -> "You've already been let go"
            c.phase != SeasonPhase.REVIEW && c.phase != SeasonPhase.OFFSEASON -> "Only after the season"
            s.presidentSeason != 0 -> "You already went over the AD's head at this school"
            s.confidence > 40 -> "Things with the AD aren't bad enough to risk it"
            c.reputation < 60 -> "You need a bigger name (reputation 60+) for the president to side with you"
            else -> null
        }
    }

    /** The odds the president sides with you, in percent. */
    fun presidentChance(c: Career): Int {
        val grade = c.history.lastOrNull { it.teamId == c.userTeamId }?.grade ?: 50
        return ((c.reputation - 50) * 2 + (grade - 50) + 20).coerceIn(10, 85)
    }

    /**
     * Go over the AD's head: the president replaces the AD (a fresh start, hot seat cools), or sides with the AD
     * (hot seat jumps and trust collapses). Once per job. Returns the result lines.
     */
    fun goToPresident(c: Career): List<String> {
        presidentProblem(c)?.let { return listOf(it) }
        val s = state(c)
        s.presidentSeason = c.season
        val rng = Random(c.worldSeed + c.season * 89L + 5)
        val out = if (rng.nextInt(100) < presidentChance(c)) {
            val lines = replace(c, s, "The university president sided with you. Athletic director ${s.ad.name} is out.")
            s.confidence = 60
            c.hotSeat = (c.hotSeat - 10).coerceAtLeast(0)
            s.presidentSeason = c.season
            lines
        } else {
            s.confidence = 5
            c.hotSeat = (c.hotSeat + 20).coerceAtMost(100)
            listOf("The president backed athletic director ${s.ad.name}. Going over the AD's head has made your seat much hotter.")
        }
        out.reversed().forEach { c.news.add(0, it) }
        return out
    }

    /** One line for the Career tab. */
    fun line(c: Career): String {
        val s = state(c)
        return "${s.ad.name} · ${s.ad.style.label}" + if (c.role == Role.HC) " · trust ${s.confidence}" else ""
    }

    private fun trimLog(s: AdState) { while (s.log.size > 12) s.log.removeAt(s.log.lastIndex) }
}
