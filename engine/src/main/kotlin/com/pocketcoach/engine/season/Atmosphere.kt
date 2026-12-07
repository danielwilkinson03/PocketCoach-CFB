package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.Role
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/**
 * What the season has already announced about big games (save version 13+). Each pick is written down the first
 * time it is needed and never moves after that, so the week hub, the game and the news always agree.
 */
@Serializable
class AtmosphereState(
    /** Season these picks belong to; a new season starts over. */
    var season: Int = 0,
    /** Each school's color-out game this season: team id to week. */
    val colorOut: MutableMap<String, Int> = mutableMapOf(),
    /** Each school's homecoming game this season: team id to week. */
    val homecoming: MutableMap<String, Int> = mutableMapOf(),
    /** Where the Saturday Countdown show goes live each week: week to "homeId@awayId". */
    val showSites: MutableMap<Int, String> = mutableMapOf(),
    /** True once the head coach moved this season's color-out (it can only be moved once). */
    var userMovedColorOut: Boolean = false,
)

/** Everything that makes one game a big occasion. */
data class BigGame(
    /** Saturday Countdown broadcasts live from this campus before the game. */
    val showOnCampus: Boolean = false,
    /** The TV network moved the kickoff to prime time because of the show's pick. */
    val primeTime: Boolean = false,
    val homecoming: Boolean = false,
    /** "Blackout", "Whiteout", "Orange-out"... blank when the home crowd isn't wearing one color. */
    val colorOut: String = "",
) {
    val any get() = showOnCampus || primeTime || homecoming || colorOut.isNotBlank()

    /** Short labels for chips: "Countdown on campus", "Blackout", "Homecoming". */
    fun labels(): List<String> = buildList {
        if (showOnCampus) add("Countdown on campus")
        if (primeTime) add("Prime time")
        if (colorOut.isNotBlank()) add(colorOut)
        if (homecoming) add("Homecoming")
    }
}

/**
 * Big-game atmosphere: the national pregame show visiting the week's biggest game, prime-time kickoffs,
 * blackouts and other color-outs, and homecoming. They make the home crowd louder (see [GameDay.crowd]) and give
 * official visits that week a lift, and a few results carry small rewards (a homecoming donation, a TV win).
 */
object Atmosphere {
    /** Crowd points (0..100 scale) each event adds to the home crowd's starting energy. */
    const val SHOW_CROWD = 6
    const val COLOR_OUT_CROWD = 6
    const val HOMECOMING_CROWD = 4

    private fun state(c: Career): AtmosphereState {
        val s = c.atmosphere
        if (s.season != c.season) {
            s.season = c.season
            s.colorOut.clear(); s.homecoming.clear(); s.showSites.clear()
            s.userMovedColorOut = false
        }
        return s
    }

    private fun key(g: ScheduledGame) = "${g.homeId}@${g.awayId}"

    private fun regularHomeGames(c: Career, teamId: String) =
        c.schedule.filter { it.homeId == teamId && !it.neutral && it.week <= c.regularWeeks && it.awayId != teamId }.sortedBy { it.week }

    // ---------- the pregame show ----------

    /** How big a game looks to a national TV show (no bonus for being the user's game). */
    private fun showInterest(c: Career, g: ScheduledGame): Int {
        fun rs(id: String) = c.ts(id)?.rank?.let { if (it in 1..25) 30 - it else 0 } ?: 0
        val hr = c.ts(g.homeId)?.rank ?: 0
        val ar = c.ts(g.awayId)?.rank ?: 0
        val both = if (hr in 1..25 && ar in 1..25) 20 else 0
        val brand = (c.info(g.homeId).brand + c.info(g.awayId).brand) / 20
        return rs(g.homeId) + rs(g.awayId) + both + brand + (if (g.rivalry.isNotBlank()) 12 else 0) + (if (g.label.isNotBlank()) 15 else 0)
    }

    /**
     * The game Saturday Countdown broadcasts from this week, picked once (from the poll as it stands when the week
     * begins) and then fixed. Null when there are no FBS games left this week.
     */
    fun showGame(c: Career, week: Int = c.week): ScheduledGame? {
        val s = state(c)
        s.showSites[week]?.let { k -> c.schedule.firstOrNull { it.week == week && key(it) == k }?.let { return it } }
        if (week != c.week) return null // only the current week can be picked; future weeks aren't announced yet
        val pick = c.schedule.filter { it.week == week && !it.played && it.homeId != "fcs" && it.awayId != "fcs" }
            .maxWithOrNull(compareBy<ScheduledGame> { showInterest(c, it) }.thenBy { key(it) }) ?: return null
        s.showSites[week] = key(pick)
        return pick
    }

    // ---------- color-outs ----------

    /** What the home crowd wears for its color-out, from the school's two colors. */
    fun colorOutName(c: Career, teamId: String): String {
        val info = c.info(teamId)
        val p = rgb(info.primaryColor); val s = rgb(info.secondaryColor)
        if (p == null) return "Blackout"
        val sec = s?.let { luma(it) } ?: 0.5
        return when {
            s != null && sec < 0.2 -> "Blackout"
            luma(p) < 0.16 -> when {
                s == null -> "Blackout"
                sec > 0.85 -> "Whiteout"
                colorWord(s) !in setOf("White", "Black", "Gray") -> "${colorWord(s)}-out"
                else -> "Blackout"
            }
            else -> "${colorWord(p)}-out"
        }
    }

    /** The home game a school's fans black out (or white out) this season. */
    fun colorOutWeek(c: Career, teamId: String): Int? {
        val s = state(c)
        s.colorOut[teamId]?.let { return it }
        val games = regularHomeGames(c, teamId).filter { !it.played && it.awayId != "fcs" }
        // Before the season (or early on) the school circles its biggest home game: a rival, a big-name visitor.
        val pick = games.maxWithOrNull(compareBy<ScheduledGame> {
            (if (it.rivalry.isNotBlank()) 30 else 0) + c.info(it.awayId).brand / 3 + (c.ts(it.awayId)?.rank?.let { r -> if (r in 1..25) 30 - r else 0 } ?: 0) +
                (if (it.conference) 5 else 0)
        }.thenBy { -it.week }) ?: return null
        s.colorOut[teamId] = pick.week
        return pick.week
    }

    /** Why the head coach can't move the color-out to [g] right now, or null if he can. */
    fun canMoveColorOut(c: Career, g: ScheduledGame): String? = when {
        c.role != Role.HC -> "Only the head coach can ask for it"
        g.homeId != c.userTeamId || g.neutral || g.week > c.regularWeeks -> "Only for a home game"
        g.played -> "Already played"
        colorOutWeek(c, c.userTeamId) == g.week -> "Already this game"
        colorOutWeek(c, c.userTeamId)?.let { w -> c.schedule.any { it.week == w && it.homeId == c.userTeamId && it.played } } == true -> "This season's ${colorOutName(c, c.userTeamId).lowercase()} already happened"
        state(c).userMovedColorOut -> "Already moved once this season"
        else -> null
    }

    /** Move your school's color-out to this home game (head coach, once a season). */
    fun moveColorOut(c: Career, g: ScheduledGame): String {
        canMoveColorOut(c, g)?.let { return it }
        val s = state(c)
        s.colorOut[c.userTeamId] = g.week
        s.userMovedColorOut = true
        val name = colorOutName(c, c.userTeamId)
        News.yourTeam(c, "${c.userTeam.school} calls for a $name against ${News.teamName(c, g.awayId, g)}",
            "The athletic department asked every fan to wear one color for the Week ${g.week} game. Expect a louder crowd.")
        return "$name set for Week ${g.week}."
    }

    // ---------- homecoming ----------

    /** A school's homecoming game: a mid-season home conference game, usually against a beatable visitor. */
    fun homecomingWeek(c: Career, teamId: String): Int? {
        val s = state(c)
        s.homecoming[teamId]?.let { return it }
        val home = regularHomeGames(c, teamId)
        val mid = home.filter { it.week in 5..(c.regularWeeks - 2) && it.rivalry.isBlank() }
        val pool = mid.filter { it.conference }.ifEmpty { mid }.ifEmpty { home.filter { it.week >= 4 } }.ifEmpty { home }
        val pick = pool.minWithOrNull(compareBy<ScheduledGame> { c.info(it.awayId).prestige }.thenBy { it.week }) ?: return null
        s.homecoming[teamId] = pick.week
        return pick.week
    }

    /**
     * Start of a week (and of the season): every school announces its homecoming and color-out once, and the show
     * picks this week's campus. Writing them down now keeps them from drifting as the poll changes.
     */
    fun announce(c: Career) {
        if (c.phase == SeasonPhase.REVIEW || c.phase == SeasonPhase.OFFSEASON) return
        val s = state(c)
        if (s.homecoming.isEmpty()) for (t in c.teams) { homecomingWeek(c, t.id); colorOutWeek(c, t.id) }
        val had = s.showSites.containsKey(c.week)
        val g = showGame(c) ?: return
        if (!had) News.showSite(c, g, primeTime = forGame(c, g).primeTime)
    }

    // ---------- one game ----------

    fun forGame(c: Career, g: ScheduledGame): BigGame {
        // Neutral sites have no home crowd, campus or homecoming (see [showAtNeutralSite] for the show).
        if (g.neutral) return BigGame()
        val show = showGame(c, g.week)?.let { key(it) == key(g) } ?: false
        val bothRanked = (c.ts(g.homeId)?.rank ?: 0) in 1..25 && (c.ts(g.awayId)?.rank ?: 0) in 1..25
        val regular = g.week <= c.regularWeeks
        return BigGame(
            showOnCampus = show,
            primeTime = show && regular && (bothRanked || g.rivalry.isNotBlank()),
            homecoming = regular && homecomingWeek(c, g.homeId) == g.week,
            colorOut = if (regular && colorOutWeek(c, g.homeId) == g.week) colorOutName(c, g.homeId) else "",
        )
    }

    /** True when the show is at this neutral-site game (bowls, title games): no crowd edge, but it's still the big one. */
    fun showAtNeutralSite(c: Career, g: ScheduledGame): Boolean =
        g.neutral && showGame(c, g.week)?.let { key(it) == key(g) } == true

    /** Crowd points and the reasons to show for them. */
    fun crowdBoost(b: BigGame, homeSchool: String): Pair<Int, List<String>> {
        var pts = 0
        val why = mutableListOf<String>()
        if (b.showOnCampus) { pts += SHOW_CROWD; why += "Saturday Countdown live on campus" }
        if (b.colorOut.isNotBlank()) { pts += COLOR_OUT_CROWD; why += "$homeSchool ${b.colorOut.lowercase()}" }
        if (b.homecoming) { pts += HOMECOMING_CROWD; why += "Homecoming" }
        if (b.primeTime) why += "Flexed to prime time"
        return pts to why
    }

    /**
     * Official visits during a home game: a packed, loud stadium sells the school. 1.0 for a normal week,
     * up to about 1.2 with the show on campus, a color-out and prime time all at once.
     */
    fun visitLift(c: Career): Double {
        val g = c.userGameThisWeek() ?: return 1.0
        if (g.homeId != c.userTeamId || g.neutral) return 1.0
        val b = forGame(c, g)
        var m = 1.0
        if (b.showOnCampus) m += 0.1
        if (b.colorOut.isNotBlank()) m += 0.06
        if (b.primeTime) m += 0.04
        if (b.homecoming) m += 0.02
        return m
    }

    /** Small rewards after your game. Returns lines for the week summary. */
    fun afterUserGame(c: Career, g: ScheduledGame, won: Boolean): List<String> {
        val b = forGame(c, g)
        val out = mutableListOf<String>()
        val userHome = g.homeId == c.userTeamId && !g.neutral
        if (b.showOnCampus || showAtNeutralSite(c, g)) {
            if (won) {
                c.hotSeat = (c.hotSeat - 2).coerceIn(0, 100)
                c.chemistry = (c.chemistry + 2).coerceIn(0, 100)
                out += "You won in front of a national TV audience. Recruits and boosters noticed."
            }
        }
        if (userHome && b.homecoming) {
            if (won) {
                val st = c.facilities
                if (st != null) {
                    val gift = (Facilities.yearlyIncomeK(c) * 0.03).roundToInt().coerceAtLeast(25)
                    st.fundK += gift
                    out += "Homecoming win: alumni gave \$${gift}K to the facilities fund."
                } else out += "Homecoming win: the alumni went home happy."
            } else {
                c.hotSeat = (c.hotSeat + 1).coerceIn(0, 100)
                out += "Losing on homecoming stung the alumni."
            }
        }
        if (userHome && b.colorOut.isNotBlank() && won) {
            c.chemistry = (c.chemistry + 1).coerceIn(0, 100)
            out += "The ${b.colorOut.lowercase()} delivered: the locker room fed off that crowd."
        }
        return out
    }

    // ---------- colors ----------

    private fun rgb(hex: String): Triple<Double, Double, Double>? {
        val h = hex.removePrefix("#").takeIf { it.length >= 6 } ?: return null
        val v = h.substring(0, 6).toIntOrNull(16) ?: return null
        return Triple(((v shr 16) and 0xFF) / 255.0, ((v shr 8) and 0xFF) / 255.0, (v and 0xFF) / 255.0)
    }

    private fun luma(c: Triple<Double, Double, Double>) = 0.2126 * c.first + 0.7152 * c.second + 0.0722 * c.third

    /** A plain color word for a school color: Red, Crimson, Orange, Gold, Green, Blue, Purple, Maroon, Gray, White. */
    internal fun colorWord(c: Triple<Double, Double, Double>): String {
        val (r, g, b) = c
        val max = maxOf(r, g, b); val min = minOf(r, g, b)
        val sat = if (max == 0.0) 0.0 else (max - min) / max
        if (sat < 0.18) return if (max > 0.85) "White" else if (max < 0.2) "Black" else "Gray"
        val hue = when (max) {
            r -> 60 * (((g - b) / (max - min)) % 6)
            g -> 60 * (((b - r) / (max - min)) + 2)
            else -> 60 * (((r - g) / (max - min)) + 4)
        }.let { if (it < 0) it + 360 else it }
        return when {
            hue < 15 || hue >= 330 -> if (max < 0.5) "Maroon" else if (max < 0.68) "Crimson" else "Red"
            hue < 40 -> if (max < 0.55) "Maroon" else "Orange"
            hue < 70 -> "Gold"
            hue < 170 -> "Green"
            hue < 255 -> "Blue"
            else -> if (max < 0.45 && hue >= 300) "Maroon" else "Purple"
        }
    }
}
