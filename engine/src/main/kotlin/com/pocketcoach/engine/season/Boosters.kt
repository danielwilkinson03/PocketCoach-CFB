package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Booster wishes that count. Every booster names one wish a season, sized to the job (a rebuilding school's donors
 * want a bowl trip, a blue blood's want a conference title). A wish is decided as soon as it can be: a rivalry win or
 * loss on the day, a win total when it's reached or the season ends, a recruiting wish when the class signs.
 *
 * For a booster on board (pitched):
 * - Met: he's happier, sends a one-time bonus to the NIL pool, gives more next year, and the hot seat cools a little.
 * - Missed: he's unhappier, gives less, and complains to the athletic director (hot seat up). Fall below
 *   [WALK_AWAY] and he pulls his money altogether, which costs more heat and twice the hours to win back.
 * Boosters you haven't pitched still watch: their mood moves a little, and it sets how much they'd give.
 */
object Boosters {
    const val WALK_AWAY = 25

    /** Gives every booster a fresh wish for the new season. */
    fun newSeasonWishes(c: Career, st: RecruitingState) {
        val rng = Random(c.worldSeed * 17 + c.season * 7919L)
        val rival = rivalThisSeason(c)
        val used = mutableListOf<BoosterWish>()
        for (b in st.boosters) {
            if (b.pitched) b.yearsGiving++
            val options = wishesFor(c, rival != null).ifEmpty { listOf(BoosterWish.BOWL_GAME) }
            val fresh = options.filter { it !in used }.ifEmpty { options }
            b.wish = fresh[rng.nextInt(fresh.size)]
            used += b.wish
            b.wishResult = null
            b.wishMet = false
            b.target = if (b.wish == BoosterWish.BEAT_RIVAL) rival ?: "" else ""
            // Old grudges fade a little over the summer.
            b.mood = (b.mood + (55 - b.mood) / 5).coerceIn(0, 100)
        }
    }

    /** The wishes a booster at this kind of job would make. */
    fun wishesFor(c: Career, hasRival: Boolean): List<BoosterWish> {
        val byLevel = when (Goals.level(c)) {
            JobLevel.BLUE_BLOOD -> listOf(BoosterWish.WIN_CONFERENCE, BoosterWish.FIVE_STAR, BoosterWish.TOP_25_CLASS, BoosterWish.NINE_WINS)
            JobLevel.CONTENDER -> listOf(BoosterWish.NINE_WINS, BoosterWish.TOP_25_CLASS, BoosterWish.FOUR_STARS, BoosterWish.FIVE_STAR)
            JobLevel.SOLID -> listOf(BoosterWish.BOWL_GAME, BoosterWish.TOP_50_CLASS, BoosterWish.FOUR_STARS)
            JobLevel.BUILDING -> listOf(BoosterWish.BOWL_GAME, BoosterWish.TOP_50_CLASS)
        }
        return byLevel + listOfNotNull(BoosterWish.BEAT_RIVAL.takeIf { hasRival }, BoosterWish.IN_STATE_QB)
    }

    /** This season's biggest rivalry game on the user's schedule (trophy games first). */
    fun rivalThisSeason(c: Career): String? {
        val games = c.schedule.filter { it.involves(c.userTeamId) && !Postseason.isPostseasonGame(c, it) }
        val rivalGames = games.filter { g -> g.rivalry.isNotEmpty() || Rivalries.nameFor(g.homeId, g.awayId).isNotEmpty() }
        val pick = rivalGames.maxByOrNull { g -> if (Rivalries.series(c, g.homeId, g.awayId)?.trophy?.isNotEmpty() == true) 2 else 1 }
        return pick?.opponentOf(c.userTeamId)
    }

    /** The wish as the booster says it ("Beat Michigan"). */
    fun wishText(c: Career, b: Booster): String =
        if (b.wish == BoosterWish.BEAT_RIVAL && b.target.isNotEmpty()) "Beat ${c.info(b.target).school}" else b.wish.label

    fun moodText(mood: Int) = when {
        mood >= 75 -> "Thrilled"
        mood >= 55 -> "Happy"
        mood >= 40 -> "Restless"
        else -> "Angry"
    }

    /** The one-time bonus a met wish sends to the NIL pool ($K). */
    fun bonusK(b: Booster) = (b.yearlyK * 0.4).roundToInt()

    /** Hot-seat change when a pitched booster's wish is decided. Head coaches feel it most; bigger jobs more. */
    fun heat(c: Career, met: Boolean, b: Booster): Int {
        val roleWeight = if (c.role == Role.HC) 1.0 else 0.6
        val base = if (met) -2.0 else if (b.wish == BoosterWish.BEAT_RIVAL) 4.0 else 3.0
        return (base * Goals.level(c).pressure * roleWeight).roundToInt()
    }

    // ---------- deciding wishes ----------

    enum class Moment { WEEK, SEASON_OVER, SIGNING_DONE }

    /**
     * Decides every wish that can be decided now and applies the result. Call after each week ([Moment.WEEK]),
     * at the season review ([Moment.SEASON_OVER]) and after signing day ([Moment.SIGNING_DONE]).
     */
    fun check(c: Career, moment: Moment) {
        val st = c.recruiting?.takeIf { it.season == c.season } ?: return
        for (b in st.boosters) {
            if (b.wishResult != null) continue
            if (b.wish == BoosterWish.BEAT_RIVAL && b.target.isEmpty()) b.target = rivalThisSeason(c) ?: ""
            val result = decide(c, st, b, moment) ?: continue
            resolve(c, st, b, result)
        }
        // A whole season's verdict: every booster's mood follows the record.
        if (moment == Moment.SEASON_OVER) {
            val expected = if (c.expectedWins > 0) c.expectedWins else 6.0
            val shift = when {
                c.userSeason.wins >= expected + 1.5 -> 5
                c.userSeason.wins <= expected - 1.5 -> -5
                else -> 0
            }
            if (shift != 0) st.boosters.forEach { it.mood = (it.mood + shift).coerceIn(0, 100) }
        }
    }

    /** True = met, false = missed, null = not decided yet. */
    private fun decide(c: Career, st: RecruitingState, b: Booster, moment: Moment): Boolean? {
        val us = c.userSeason
        val seasonOver = moment == Moment.SEASON_OVER || c.phase == SeasonPhase.REVIEW || c.phase == SeasonPhase.OFFSEASON
        val signed = st.prospects.filter { it.committedTo == c.userTeamId && it.signed && !it.transfer && it.fromTeam != c.userTeamId }
        val signingDone = moment == Moment.SIGNING_DONE || st.signingDayDone
        return when (b.wish) {
            BoosterWish.BEAT_RIVAL -> {
                val g = c.schedule.filter { it.played && it.involves(c.userTeamId) && it.involves(b.target) }.lastOrNull()
                // No rivalry game this year: nothing to judge.
                if (b.target.isEmpty() || g == null) null else g.winnerId() == c.userTeamId
            }
            BoosterWish.NINE_WINS -> if (us.wins >= 9) true else if (seasonOver) false else null
            BoosterWish.BOWL_GAME -> if (us.wins >= 6) true else if (seasonOver) false else null
            BoosterWish.WIN_CONFERENCE -> if (us.confChampion) true else if (seasonOver) false else null
            BoosterWish.FIVE_STAR -> if (signed.any { it.stars >= 5 }) true else if (signingDone) false else null
            BoosterWish.FOUR_STARS -> if (signed.count { it.stars >= 4 } >= 3) true else if (signingDone) false else null
            BoosterWish.IN_STATE_QB -> if (signed.any { it.position == Position.QB && it.player.homeState == c.userTeam.state }) true else if (signingDone) false else null
            BoosterWish.TOP_25_CLASS -> if (signingDone) Recruiting.classRank(c) <= 25 else null
            BoosterWish.TOP_50_CLASS -> if (signingDone) Recruiting.classRank(c) <= 50 else null
        }
    }

    private fun resolve(c: Career, st: RecruitingState, b: Booster, met: Boolean) {
        b.wishResult = met
        b.wishMet = met
        val rival = b.wish == BoosterWish.BEAT_RIVAL
        if (!b.pitched) {
            // Not giving yet, but watching: it changes how much he'd put in.
            b.mood = (b.mood + if (met) 8 else -5).coerceIn(0, 100)
            b.yearlyK = (b.yearlyK * if (met) 1.05 else 0.97).roundToInt().coerceAtLeast(10)
            return
        }
        val wish = wishText(c, b).replaceFirstChar { it.lowercase() }
        if (met) {
            b.mood = (b.mood + if (rival) 20 else 15).coerceIn(0, 100)
            val bonus = bonusK(b)
            if (st.signingDayDone) st.bonusNextK += bonus else st.nilPoolK += bonus
            b.yearlyK = (b.yearlyK * 1.1).roundToInt()
            c.hotSeat = (c.hotSeat + heat(c, true, b)).coerceIn(0, 100)
            c.news.add(0, "Booster ${b.name} is thrilled you ${pastTense(wish)}: ${Recruiting.money(bonus)} bonus to the NIL pool" +
                (if (st.signingDayDone) " next year" else "") + ", and he'll give ${Recruiting.money(b.yearlyK)} a year.")
        } else {
            val leftBefore = Recruiting.nilLeftK(c, st)
            b.mood = (b.mood - if (rival) 20 else 15).coerceIn(0, 100)
            b.yearlyK = (b.yearlyK * 0.9).roundToInt().coerceAtLeast(10)
            var heat = heat(c, false, b)
            if (b.mood < WALK_AWAY) {
                b.pitched = false
                b.walkedAway = true
                heat += (2 * Goals.level(c).pressure).roundToInt()
                c.news.add(0, "Booster ${b.name} has pulled his money from the NIL collective after you failed to ${wish.lowercase()}. He's telling anyone who'll listen.")
            } else {
                c.news.add(0, "Booster ${b.name} is unhappy you didn't ${wish.lowercase()}. He's cutting his gift to ${Recruiting.money(b.yearlyK)} and has called the athletic director.")
            }
            // Money already promised this cycle is still paid: the collective covers the gap now and takes it out
            // of next year's pool, so the NIL left never drops below zero.
            val leftAfter = Recruiting.nilLeftK(c, st)
            if (leftAfter < 0) {
                val gap = minOf(-leftAfter, leftBefore - leftAfter)
                if (gap > 0) { st.nilPoolK += gap; st.bonusNextK -= gap }
            }
            c.hotSeat = (c.hotSeat + heat).coerceIn(0, 100)
        }
    }

    private fun pastTense(wish: String): String {
        val w = wish.lowercase()
        return when {
            w.startsWith("beat ") -> "beat " + wish.substring(5)
            w.startsWith("win at least") -> "won at least" + wish.substring(12)
            w.startsWith("win the") -> "won the" + wish.substring(7)
            w.startsWith("sign ") -> "signed " + wish.substring(5)
            w.startsWith("land ") -> "landed " + wish.substring(5)
            w.startsWith("get ") -> "got " + wish.substring(4)
            else -> "delivered: $wish"
        }
    }
}
