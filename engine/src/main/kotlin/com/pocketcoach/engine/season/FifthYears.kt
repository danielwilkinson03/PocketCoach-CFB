package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.RosterGen
import com.pocketcoach.engine.model.Eligibility
import com.pocketcoach.engine.model.Player
import kotlin.random.Random

/**
 * Your fourth-year seniors after the season (NCAA five-in-five rule, see [Eligibility]). Those with an NFL draft
 * grade decide on the draft with the juniors ([Pros.yourJuniors]); one who passes on the draft comes back. The rest
 * choose in January between a fifth season and moving on (graduating), mostly by playing time: starters usually
 * return, deep backups often don't. Computer teams follow the same odds (RosterGen).
 */
object FifthYears {
    /** Will he be on the roster next season, as far as eligibility goes? [gone] = [movingOn]. */
    fun hasYearLeft(p: Player, gone: Set<Int>): Boolean =
        !Eligibility.finalSeason(p) && !(Eligibility.fourthYearSenior(p) && p.id in gone)

    /** Fourth-year seniors who are moving on: decided in January, a forecast before that. */
    fun movingOn(c: Career): Set<Int> {
        // Read the cycle without starting one: a new cycle asks this while it is being built.
        val st = current(c)
        return if (st != null && st.fifthYearsDecided) st.movingOn.toSet() else forecast(c)
    }

    private fun current(c: Career): RecruitingState? = c.recruiting?.takeIf { it.season == c.season }

    /** January (when the portal's keep phase opens): settle who comes back. Returns news lines. */
    fun decide(c: Career): List<String> {
        val st = Recruiting.state(c)
        if (st.fifthYearsDecided) return emptyList()
        val gone = forecast(c)
        st.movingOn.clear()
        st.movingOn += gone
        st.fifthYearsDecided = true
        val seniors = c.roster.filter { Eligibility.fourthYearSenior(it) && it.id !in Pros.declaredJuniorIds(c) }
        if (seniors.isEmpty()) return emptyList()
        val back = seniors.filter { it.id !in gone }
        val leaving = seniors.filter { it.id in gone }
        val names = leaving.sortedByDescending { it.overall }.take(3).joinToString { "${it.position.label} ${it.name}" }
        return listOf(
            "Fifth seasons: ${plural(back.size, "senior")} coming back" +
                (if (leaving.isEmpty()) "." else ", ${leaving.size} moving on (${names}${if (leaving.size > 3) " and more" else ""}).")
        )
    }

    /** Who would move on if they decided today. */
    fun forecast(c: Career): Set<Int> {
        val pros = Pros.state(c)
        val onBoard = if (pros.boardSeason != c.season) emptySet()
            else pros.board.filter { it.school == c.userTeamId && it.playerId != null }.mapNotNull { it.playerId }.toSet()
        val out = HashSet<Int>()
        for (pos in RosterGen.rosterShape.keys) {
            val n = RosterGen.startersAt(pos)
            c.roster.filter { it.position == pos }.sortedByDescending { it.overall }.forEachIndexed { i, p ->
                if (!Eligibility.fourthYearSenior(p)) return@forEachIndexed
                // A draft prospect: he either turns pro or comes back (his choice on draft night's board).
                if (p.id in onBoard) return@forEachIndexed
                val tier = if (i < n) 0 else if (i < 2 * n) 1 else 2
                if (Random(c.worldSeed * 31 + c.season * 7_333L + p.id).nextDouble() >= Eligibility.returnChance(tier)) out += p.id
            }
        }
        return out
    }

    /** One line for the player card. */
    fun eligibilityText(c: Career, p: Player): String {
        val left = Eligibility.seasonsLeftAfter(p)
        return when {
            left == 0 -> "Final season"
            Eligibility.fourthYearSenior(p) && current(c)?.fifthYearsDecided == true ->
                if (p.id in current(c)!!.movingOn) "Moving on after this season" else "Fifth season still to use"
            left == 1 -> "1 more season after this one"
            else -> "$left more seasons after this one"
        }
    }

    private fun plural(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"
}
