package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.Role
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * The money side of a contract: what a school offers, or what you signed.
 * Salaries in $K a year, like the rest of the game.
 */
@Serializable
class ContractTerms(
    val salaryK: Int,
    val years: Int,
    /** Share of the salary still owed that the school pays you if it fires you (real deals: 50-100%). */
    val guarantee: Double,
    /** Share of the salary still owed that you pay the school if you leave early (it shrinks as years run down). */
    val leaveShare: Double,
)

/** The deal you are working under now. [yearsLeft] counts the season being played. */
@Serializable
class Contract(
    val teamId: String,
    val role: Role,
    var salaryK: Int,
    /** Length when signed (or last extended). */
    var years: Int,
    var yearsLeft: Int,
    var signedSeason: Int,
    var guarantee: Double,
    var leaveShare: Double,
    var extensions: Int = 0,
)

/** What you asked for at the table when negotiating a job offer. */
enum class Ask(val label: String, val blurb: String) {
    MONEY("More money", "Ask for about 15% more salary."),
    SECURITY("More security", "Ask for an extra year and more of it guaranteed."),
    BOTH("Everything", "Ask for both. Big ask: a school without much reason to want you may walk away."),
}

/** Contract state for the save (save version 13+). Built from the current job on first use in older saves. */
@Serializable
class ContractState(
    var current: Contract? = null,
    /** Salary and buyouts paid to you over the whole career, $K (net of buyouts you paid yourself). */
    var earningsK: Int = 0,
    /** Your school's extension (or counteroffer) after the season, if it made one. */
    var extension: ContractTerms? = null,
    /** Why the school offered it ("after a 10-win season", "to keep you from LSU"). */
    var extensionNote: String = "",
    /** Your contract ran out and the school chose not to renew it. */
    var notRenewed: Boolean = false,
    /** Buyout money the school paid you when it fired you last, $K (shown on the review screen). */
    var lastPayoutK: Int = 0,
)

/**
 * Coach contracts: salary, years, guarantees and buyouts, following docs/design/season-and-career.md.
 * Numbers follow real 2025 pay: top head coaches make $10-13M, a typical Power 4 head coach $4-7M,
 * Group of 5 head coaches $0.6-2.5M; Power 4 coordinators $1-3M, Group of 5 coordinators $200-600K.
 */
object Contracts {
    fun state(c: Career): ContractState {
        if (c.contracts.current == null) {
            c.contracts.current = fresh(c, marketTerms(c, c.userTeamId, c.role, Random(c.worldSeed + c.season * 17L)),
                // Old saves: assume the clock has run for the seasons already spent in this job.
                seasonsDone = Goals.seasonsInJob(c))
        }
        return c.contracts
    }

    fun contract(c: Career): Contract = state(c).current!!

    private fun fresh(c: Career, t: ContractTerms, seasonsDone: Int = 0) =
        Contract(c.userTeamId, c.role, t.salaryK, t.years, (t.years - seasonsDone).coerceAtLeast(2), c.season - seasonsDone, t.guarantee, t.leaveShare)

    /** Power 4 pay: a Power 4 school, or a big-brand independent (the same line revenue sharing uses). */
    private fun isP4(c: Career, teamId: String) = c.info(teamId).let { it.conference in Postseason.POWER4 || (it.conference == "Independent" && it.brand >= 60) }

    /** The going rate for a job at a school, from the school's prestige and league, adjusted by your reputation. */
    fun marketSalaryK(c: Career, teamId: String, role: Role): Int {
        val prestige = c.ts(teamId)?.prestige ?: c.info(teamId).prestige
        val p4 = isP4(c, teamId)
        val base = when (role) {
            Role.HC -> if (p4) 2500 + (prestige - 40).coerceAtLeast(0) * 150 else 500 + prestige * 25
            else -> if (p4) 700 + (prestige - 40).coerceAtLeast(0) * 40 else 200 + prestige * 6
        }
        val repFactor = 0.8 + c.reputation / 250.0
        return round25(base * repFactor)
    }

    /** What a school puts on the table for a job, before any negotiating. */
    fun marketTerms(c: Career, teamId: String, role: Role, rng: Random, salaryBoost: Double = 1.0): ContractTerms {
        val p4 = isP4(c, teamId)
        val prestige = c.ts(teamId)?.prestige ?: c.info(teamId).prestige
        val years = if (role == Role.HC) (if (prestige >= 85) 6 else rng.nextInt(4, 6)) else rng.nextInt(2, 4)
        val guarantee = when {
            role == Role.HC && p4 -> 0.8 + rng.nextInt(0, 5) * 0.05
            role == Role.HC -> 0.6 + rng.nextInt(0, 5) * 0.05
            else -> 0.5 + rng.nextInt(0, 5) * 0.05
        }
        val leave = if (role == Role.HC) 0.3 + rng.nextInt(0, 5) * 0.05 else 0.15 + rng.nextInt(0, 4) * 0.05
        return ContractTerms(round25(marketSalaryK(c, teamId, role) * salaryBoost), years, guarantee, leave)
    }

    /** What the school owes you if it fires you now: the guaranteed share of the salary still owed. */
    fun firedPayoutK(k: Contract): Int = (k.salaryK * k.yearsLeft * k.guarantee).roundToInt()

    /** What you owe your school to leave for another job now. */
    fun leaveBuyoutK(k: Contract): Int = (k.salaryK * k.yearsLeft * k.leaveShare).roundToInt()

    /**
     * Hot-seat points of extra patience a big guaranteed deal buys: firing a coach with years of guaranteed
     * money left is expensive, so the boss waits a little longer (0..5).
     */
    fun buyoutShield(c: Career): Int {
        val k = c.contracts.current ?: return 0
        return (k.yearsLeft * k.guarantee).roundToInt().coerceIn(0, 5)
    }

    /** Does the hiring school pay your buyout? Schools stepping up usually do; a step down means you pay it. */
    fun newSchoolPaysBuyout(c: Career, offer: JobOffer): Boolean {
        if (c.fired) return true
        val now = c.userSeason.prestige
        val there = c.ts(offer.teamId)?.prestige ?: 0
        return there >= now - 5 || (offer.role == Role.HC && c.role != Role.HC)
    }

    /** The terms on a job offer (filled in for offers made before contracts existed). */
    fun terms(c: Career, offer: JobOffer): ContractTerms {
        offer.terms?.let { return it }
        val rng = Random(c.worldSeed + c.season * 61L + offer.teamId.hashCode())
        // A school that wants you badly pays a little over the going rate; after a firing you take less.
        val boost = when {
            c.fired -> 0.9
            offer.role == Role.HC && c.role != Role.HC -> 1.0
            else -> 1.05 + rng.nextInt(0, 5) * 0.05
        }
        val t = marketTerms(c, offer.teamId, offer.role, rng, boost)
        offer.terms = t
        return t
    }

    /** How much the school needs you: your reputation against the job, plus other offers in hand. 0..1. */
    fun leverage(c: Career, offer: JobOffer): Double {
        val prestige = c.ts(offer.teamId)?.prestige ?: 50
        val others = c.offers.count { it.teamId != offer.teamId && it.status == OfferStatus.OFFERED }
        val lastGrade = c.history.lastOrNull()?.grade?.takeIf { it >= 0 } ?: 50
        val raw = 0.35 + (c.reputation - prestige) / 80.0 + others * 0.08 + (lastGrade - 50) / 200.0 - (if (c.fired) 0.25 else 0.0)
        return raw.coerceIn(0.05, 0.9)
    }

    /**
     * Negotiate an offer once. The school may say yes, meet you halfway, hold firm, or (for a big ask with
     * little leverage) pull the offer. Returns the result line, which is also kept on the offer.
     */
    fun negotiate(c: Career, offer: JobOffer, ask: Ask): String {
        if (offer.talks.isNotEmpty()) return offer.talks
        if (offer.status != OfferStatus.OFFERED) return "Win the interview first."
        val t = terms(c, offer)
        val lev = leverage(c, offer)
        val rng = Random(c.worldSeed + c.season * 71L + offer.teamId.hashCode() + ask.ordinal)
        val roll = rng.nextDouble()
        val school = c.info(offer.teamId).school
        val bigAsk = ask == Ask.BOTH
        val yes = (if (bigAsk) lev - 0.15 else lev)
        fun better(share: Double): ContractTerms = when (ask) {
            Ask.MONEY -> ContractTerms(round25(t.salaryK * (1 + 0.15 * share)), t.years, t.guarantee, t.leaveShare)
            Ask.SECURITY -> ContractTerms(t.salaryK, t.years + (if (share >= 1.0) 1 else 0), (t.guarantee + 0.1 * share).coerceAtMost(1.0), t.leaveShare)
            Ask.BOTH -> ContractTerms(round25(t.salaryK * (1 + 0.15 * share)), t.years + (if (share >= 1.0) 1 else 0), (t.guarantee + 0.1 * share).coerceAtMost(1.0), t.leaveShare)
        }
        val result = when {
            roll < yes -> { offer.terms = better(1.0); "$school agreed to everything you asked." }
            roll < yes + 0.3 -> { offer.terms = better(0.5); "$school met you halfway." }
            bigAsk && !c.fired && roll > 0.85 + lev * 0.15 -> {
                c.offers.remove(offer)
                "$school pulled the offer. They felt you were asking too much."
            }
            else -> "$school held firm. The offer stands as it was."
        }
        offer.talks = result
        c.news.add(0, "Contract talks: $result")
        return result
    }

    /**
     * Season end (before job offers): you're paid for the season, a year comes off the deal, and a deal that
     * ran out is renewed or not. A fired coach collects the guaranteed money.
     */
    fun closeSeason(c: Career, grade: Int) {
        val st = state(c)
        val k = st.current!!
        st.extension = null
        st.extensionNote = ""
        st.notRenewed = false
        st.lastPayoutK = 0
        st.earningsK += k.salaryK
        k.yearsLeft = (k.yearsLeft - 1).coerceAtLeast(0)
        if (c.fired) {
            val owed = firedPayoutK(k)
            st.lastPayoutK = owed
            st.earningsK += owed
            if (owed > 0) c.news.add(0, "${c.userTeam.school} owes you ${Recruiting.money(owed)} in buyout money.")
            return
        }
        if (k.yearsLeft == 0 && (c.hotSeat >= 60 || grade < 35) && c.difficulty != Difficulty.NO_FIRING) {
            // The deal ran out and the boss chose not to bring you back: no buyout, you need a new job.
            st.notRenewed = true
            c.fired = true
            c.news.add(0, "${c.userTeam.school} will not renew your contract.")
        }
    }

    /**
     * After the season, once offers are in: a good season, an expiring deal, or a bigger school calling can bring
     * an extension from your school. A school that wants to keep you from a rival offer comes close to matching it.
     */
    fun offerExtension(c: Career, grade: Int) {
        val st = state(c)
        val k = st.current!!
        if (c.fired) return
        // An athletic director who has lost faith in you won't extend you while your deal still runs.
        if (c.role == Role.HC && k.yearsLeft > 0 && AthleticDirectors.state(c).confidence < 25) return
        val rng = Random(c.worldSeed + c.season * 83L)
        val market = marketTerms(c, c.userTeamId, c.role, rng)
        val bigger = c.offers.filter { ((c.ts(it.teamId)?.prestige ?: 0) > c.userSeason.prestige && it.role == c.role) || (it.role == Role.HC && c.role != Role.HC) }
        val wantsYou = c.hotSeat < 50
        val counter = if (wantsYou) bigger.maxByOrNull { terms(c, it).salaryK } else null
        val reason = when {
            counter != null && grade >= 50 -> "to keep you from ${c.info(counter.teamId).school}"
            grade >= 70 -> "after a strong season"
            k.yearsLeft == 0 -> "to keep you on after your contract ran out"
            k.yearsLeft == 1 && c.hotSeat < 45 -> "so you don't go into the last year of your deal"
            else -> return
        }
        var salary = maxOf(round25(k.salaryK * (1.0 + (grade - 50).coerceIn(0, 40) / 200.0)), market.salaryK)
        if (counter != null && reason.startsWith("to keep")) salary = maxOf(salary, round25(terms(c, counter).salaryK * 0.95))
        // A raise is the point of an extension; an expiring deal at a coach the boss isn't sure of renews flat.
        if (k.yearsLeft == 0 && grade < 50) salary = k.salaryK
        val years = maxOf(market.years, k.yearsLeft + 2)
        st.extension = ContractTerms(salary, years, maxOf(k.guarantee, market.guarantee), maxOf(k.leaveShare, market.leaveShare))
        st.extensionNote = reason
    }

    /**
     * Stay at your school. Signing the extension starts it now; an expired deal with an extension on the table
     * is always signed (there is nothing else to stay on).
     */
    fun stay(c: Career, signExtension: Boolean) {
        val st = state(c)
        val k = st.current!!
        val ext = st.extension
        if (ext != null && (signExtension || k.yearsLeft == 0)) {
            k.salaryK = ext.salaryK
            k.years = ext.years
            k.yearsLeft = ext.years
            k.guarantee = ext.guarantee
            k.leaveShare = ext.leaveShare
            k.signedSeason = c.season + 1
            k.extensions++
            c.news.add(0, "You signed a ${ext.years}-year extension at ${c.userTeam.school}: ${Recruiting.money(ext.salaryK)} a year.")
        } else if (k.yearsLeft == 0) {
            // Nothing offered and nothing in hand: a one-year deal at the same pay keeps you on the job.
            k.yearsLeft = 1
            k.years = 1
            k.signedSeason = c.season + 1
        }
        st.extension = null
        st.extensionNote = ""
    }

    /** Take a new job: your old school's buyout is paid (by the new school or by you) and the new deal starts. */
    fun takeJob(c: Career, offer: JobOffer) {
        val st = state(c)
        val old = st.current!!
        val t = terms(c, offer)
        val buyout = if (c.fired) 0 else leaveBuyoutK(old)
        if (buyout > 0) {
            if (newSchoolPaysBuyout(c, offer)) {
                c.news.add(0, "${c.info(offer.teamId).school} paid your ${Recruiting.money(buyout)} buyout to ${c.info(old.teamId).school}.")
            } else {
                st.earningsK = (st.earningsK - buyout).coerceAtLeast(0)
                c.news.add(0, "You paid your own ${Recruiting.money(buyout)} buyout to leave ${c.info(old.teamId).school}.")
            }
        }
        st.current = Contract(offer.teamId, offer.role, t.salaryK, t.years, t.years, c.season + 1, t.guarantee, t.leaveShare)
        st.extension = null
        st.extensionNote = ""
        st.notRenewed = false
        c.news.add(0, "Your new deal: ${t.years} years, ${Recruiting.money(t.salaryK)} a year.")
    }

    /** One line for cards: "$4.5M a year, 3 years left". */
    fun line(k: Contract): String = "${Recruiting.money(k.salaryK)} a year, ${k.yearsLeft} ${if (k.yearsLeft == 1) "year" else "years"} left"

    fun termsLine(t: ContractTerms): String =
        "${t.years} years, ${Recruiting.money(t.salaryK)} a year, ${(t.guarantee * 100).roundToInt()}% guaranteed"

    private fun round25(k: Double): Int = ((k / 25.0).roundToInt() * 25).coerceAtLeast(100)
}
