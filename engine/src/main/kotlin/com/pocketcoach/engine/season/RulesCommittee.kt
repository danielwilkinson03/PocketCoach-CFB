package com.pocketcoach.engine.season

import com.pocketcoach.engine.sim.GameRules
import kotlinx.serialization.Serializable
import kotlin.random.Random

/** The rulebook a career's games are played under, this offseason's proposal, and every past proposal. */
@Serializable
class Rulebook(
    var rules: GameRules = GameRules(),
    /** The rules committee's proposal this offseason (null when it proposed nothing). */
    var proposal: RuleProposalState? = null,
    var history: MutableList<RuleChangeRecord> = mutableListOf(),
)

/** A proposal waiting to take effect at the start of [season]. The user can veto it until then. */
@Serializable
class RuleProposalState(val id: String, val season: Int, var vetoed: Boolean = false)

/** What happened to one proposal: adopted, or vetoed by the user. */
@Serializable
class RuleChangeRecord(val season: Int, val id: String, val title: String, val adopted: Boolean)

/** One change the committee can make, with the real-world reasoning behind it. */
class RuleProposal(
    val id: String,
    val title: String,
    /** What changes on the field, in one sentence. */
    val summary: String,
    /** Why the committee wants it (the real debate around it). */
    val why: String,
    /** Player-safety changes can pass in any year; everything else waits for a rules-book year. */
    val safety: Boolean,
    /** How likely the committee is to pick this one when it can (relative). */
    val weight: Double,
    val fits: (GameRules) -> Boolean,
    val apply: (GameRules) -> GameRules,
)

/**
 * The NCAA football rules committee, like the real one: it meets every February and works on a two-year cycle.
 * Big changes only pass in rules-book years (even-numbered seasons, like 2028); in between only player-safety
 * changes can. So a rule changes every few seasons. The user sees each proposal in the offseason and can veto
 * it, which keeps the old rule. Proposals take effect when the next season starts.
 *
 * Only rules the game actually plays by are proposed ([GameRules]); every proposal is a change that is really
 * being talked about in the sport (often one the NFL already made).
 */
object RulesCommittee {
    /** Chance the committee changes something in a rules-book year, and in a safety-only year. */
    const val MAJOR_YEAR_CHANCE = 0.6
    const val OFF_YEAR_CHANCE = 0.2

    val proposals: List<RuleProposal> = listOf(
        RuleProposal(
            "touchback_30", "Kickoff touchbacks move to the 30",
            "A touchback on a kickoff (or a fair catch inside the 30) puts the ball at the 30 instead of the 25.",
            "Kickoffs are still the most violent play in the sport. The NFL moved its touchback to the 35 in 2025; the committee wants more teams to settle for a touchback instead of a high-speed return.",
            safety = true, weight = 1.2, fits = { it.kickoffTouchback < 30 }, apply = { it.copy(kickoffTouchback = 30) },
        ),
        RuleProposal(
            "touchback_35", "Kickoff touchbacks move to the 35",
            "A touchback on a kickoff puts the ball at the 35, the NFL's spot.",
            "The move to the 30 cut returns, but not by enough. Matching the NFL's 35 should make the touchback the norm.",
            safety = true, weight = 0.8, fits = { it.kickoffTouchback in 30..34 }, apply = { it.copy(kickoffTouchback = 35) },
        ),
        RuleProposal(
            "pat_15", "The extra point moves back to the 15",
            "Extra-point kicks are snapped from the 15, making them 32-yard kicks instead of 20-yarders.",
            "Kickers make about 98% of extra points, so the play barely matters. When the NFL moved it back in 2015, misses went up and more coaches went for two.",
            safety = false, weight = 1.0, fits = { it.patSnapFrom == 3 }, apply = { it.copy(patSnapFrom = 15) },
        ),
        RuleProposal(
            "pat_3", "The extra point returns to the 3",
            "Extra-point kicks go back to being snapped from the 3 (a 20-yard kick).",
            "Coaches complained that games were being decided by missed extra points rather than football. The committee is undoing the change.",
            safety = false, weight = 0.35, fits = { it.patSnapFrom > 3 }, apply = { it.copy(patSnapFrom = 3) },
        ),
        RuleProposal(
            "two_from_2", "Two-point tries from the 2",
            "Two-point tries are snapped from the 2 instead of the 3, the NFL's spot.",
            "The committee wants to reward coaches who go for two and line up with the NFL, which has snapped from the 2 for years.",
            safety = false, weight = 0.8, fits = { it.twoPointFrom == 3 }, apply = { it.copy(twoPointFrom = 2) },
        ),
        RuleProposal(
            "ot_shootout_2", "The two-point shootout starts in the 2nd overtime",
            "In overtime, teams trade single two-point plays from the 2nd overtime on, instead of from the 3rd.",
            "Player safety: long overtime games add many snaps for tired players. The 2021 change brought in the shootout from the 3rd overtime; this would start it one period sooner.",
            safety = true, weight = 0.9, fits = { it.otShootoutFrom >= 3 }, apply = { it.copy(otShootoutFrom = 2) },
        ),
        RuleProposal(
            "first_down_clock", "The clock keeps running after first downs, even late",
            "In the last two minutes of each half, the clock no longer stops briefly to move the chains after a first down (like the NFL).",
            "Games still run well over three hours. Since 2023 the clock runs after first downs except late in a half; the committee wants the same rule all game to save a few more minutes.",
            safety = false, weight = 0.8, fits = { it.lateFirstDownStop }, apply = { it.copy(lateFirstDownStop = false) },
        ),
        RuleProposal(
            "first_down_stop_back", "The clock stops on late first downs again",
            "In the last two minutes of each half, the clock stops briefly after a first down to move the chains again.",
            "Coaches and fans missed the late-game comebacks the old rule allowed. The committee is bringing it back for the last two minutes only.",
            safety = false, weight = 0.35, fits = { !it.lateFirstDownStop }, apply = { it.copy(lateFirstDownStop = true) },
        ),
    )

    fun byId(id: String): RuleProposal? = proposals.firstOrNull { it.id == id }

    /** The proposal waiting for the user this offseason, if any. */
    fun pending(c: Career): Pair<RuleProposal, RuleProposalState>? {
        val st = c.rulebook.proposal ?: return null
        val p = byId(st.id) ?: return null
        return p to st
    }

    /** Rules-book years (when any change can pass) are the even-numbered seasons, like the real NCAA cycle. */
    fun rulesBookYear(season: Int) = season % 2 == 0

    /**
     * The committee meets (called when the offseason begins, after season [Career.season]). It may propose one
     * change for the next season. Adds a news line and returns the proposal, if any.
     */
    fun meet(c: Career): RuleProposal? {
        val book = c.rulebook
        val next = c.season + 1
        if (book.proposal?.season == next) return byId(book.proposal!!.id) // already met this offseason
        book.proposal = null
        val rng = Random(c.worldSeed * 59 + c.season * 7919L + 0x2B1E)
        val major = rulesBookYear(next)
        var chance = if (major) MAJOR_YEAR_CHANCE else OFF_YEAR_CHANCE
        // Right after a change, the committee usually lets it settle.
        if (book.history.any { it.season == c.season && it.adopted }) chance *= 0.5
        if (rng.nextDouble() >= chance) return null
        val open = proposals.filter { it.fits(book.rules) && (major || it.safety) }
        if (open.isEmpty()) return null
        var roll = rng.nextDouble() * open.sumOf { it.weight }
        val pick = open.firstOrNull { roll -= it.weight; roll < 0 } ?: open.last()
        book.proposal = RuleProposalState(pick.id, next)
        c.news.add(0, "Rules committee proposal for $next: ${pick.title.replaceFirstChar { it.lowercase() }}. You can veto it before the season.")
        return pick
    }

    /** Veto (or un-veto) this offseason's proposal. */
    fun setVeto(c: Career, veto: Boolean) {
        c.rulebook.proposal?.vetoed = veto
    }

    /** The new season starts: the proposal becomes a rule unless the user vetoed it. Returns the news line. */
    fun enact(c: Career): String? {
        val book = c.rulebook
        val st = book.proposal ?: return null
        book.proposal = null
        val p = byId(st.id) ?: return null
        val adopted = !st.vetoed && p.fits(book.rules)
        if (adopted) book.rules = p.apply(book.rules)
        book.history += RuleChangeRecord(st.season, p.id, p.title, adopted)
        val line = if (adopted) "New rule for ${st.season}: ${p.title.replaceFirstChar { it.lowercase() }}." else "Your veto stands: ${p.title.replaceFirstChar { it.lowercase() }} will not happen in ${st.season}."
        c.news.add(0, line)
        return line
    }
}
