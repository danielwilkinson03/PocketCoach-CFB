package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.Position
import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.random.Random

/** What happened to one recruit on a signing day. */
@Serializable
enum class SigningKind {
    /** A committed recruit's paperwork came in: he signs where he committed. */
    SIGNED,
    /** A live announcement at his high school: hats of his finalists on the table, he picks one. */
    HAT,
    /** He was committed to one school and signs with another. */
    FLIP,
    /** He holds off and will sign later (early period only). */
    WAIT,
}

/**
 * One moment of the Signing Day show, with the class rankings as they stood right after it. Saved packed into one
 * short line ([pack]) so a show costs a few KB in the save.
 */
class SigningEvent(
    /** Minutes after midnight, Eastern time. */
    val minute: Int,
    val prospectId: Int,
    val name: String,
    val position: Position,
    val stars: Int,
    val rank: Int,
    val homeState: String,
    val kind: SigningKind,
    /** Team id he signed with (null when he waits). */
    val school: String?,
    /** The school he was committed to before a flip. */
    val from: String? = null,
    /** His finalists' hats on the table (team ids), for announcements and waits. */
    val hats: List<String> = emptyList(),
    /** He picked a school other than the favorite. */
    val surprise: Boolean = false,
    val involvesYou: Boolean = false,
    /** Your class rank and the national top 5 classes right after this moment. */
    val yourRank: Int = 0,
    val top: List<String> = emptyList(),
) {
    fun pack(): String = listOf(
        minute, prospectId, name, position.name, stars, rank, homeState, kind.name, school ?: "", from ?: "",
        hats.joinToString(","), if (surprise) 1 else 0, if (involvesYou) 1 else 0, yourRank, top.joinToString(","),
    ).joinToString("|")

    companion object {
        fun unpack(line: String): SigningEvent {
            val f = line.split("|")
            fun list(s: String) = if (s.isEmpty()) emptyList() else s.split(",")
            return SigningEvent(
                minute = f[0].toInt(), prospectId = f[1].toInt(), name = f[2], position = Position.valueOf(f[3]),
                stars = f[4].toInt(), rank = f[5].toInt(), homeState = f[6], kind = SigningKind.valueOf(f[7]),
                school = f[8].ifEmpty { null }, from = f[9].ifEmpty { null }, hats = list(f[10]),
                surprise = f[11] == "1", involvesYou = f[12] == "1", yourRank = f[13].toInt(), top = list(f[14]),
            )
        }
    }
}

/** A whole Signing Day, built when the day happens and revealed one moment at a time like draft night. */
@Serializable
class SigningShow(
    val season: Int,
    /** False = the December early signing period, true = National Signing Day in February. */
    val national: Boolean,
    /** "Wednesday, December 2, 2026". */
    val dateLabel: String,
    /** The moments, each packed into one line ([SigningEvent.pack]). */
    val moments: List<String>,
    /** Your class rank and the top 5 before the show starts. */
    val startRank: Int,
    val startTop: List<String>,
    /** Everyone who signed with you today (shown or not). */
    val yourSignees: Int,
    var watched: Boolean = false,
    /** Every flip on the day, shown or not. */
    val flips: Int = 0,
) {
    /** The moments in time order (unpacked once). */
    val events: List<SigningEvent> by lazy { moments.map(SigningEvent::unpack) }
}

/**
 * Signing Day as a TV show: committed recruits sign in the morning, top uncommitted recruits announce live by
 * picking up a hat, a few commits flip on the day, and a class ranking ticker moves with every signature.
 *
 * Follows the real calendar: the early signing period opens the first Wednesday of December (the week of the
 * conference title games) and lasts three days; National Signing Day is the first Wednesday of February.
 * Most top recruits now sign in December; the rest decide in February.
 */
object SigningDay {
    /** Interest lead over the committed school that can turn into a flip on signing day. */
    private const val FLIP_MARGIN = 70
    private const val MAX_EVENTS = 60

    fun earlyDate(season: Int): LocalDate = LocalDate.of(season, Month.DECEMBER, 1).with(TemporalAdjusters.firstInMonth(DayOfWeek.WEDNESDAY))
    fun nationalDate(season: Int): LocalDate = LocalDate.of(season + 1, Month.FEBRUARY, 1).with(TemporalAdjusters.firstInMonth(DayOfWeek.WEDNESDAY))

    fun dateLabel(d: LocalDate) =
        "${d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.US)}, ${d.month.getDisplayName(TextStyle.FULL, Locale.US)} ${d.dayOfMonth}, ${d.year}"

    /** "9:05 AM ET". */
    fun clock(minute: Int): String {
        val h = minute / 60
        val m = minute % 60
        val h12 = if (h % 12 == 0) 12 else h % 12
        return "$h12:${m.toString().padStart(2, '0')} ${if (h < 12) "AM" else "PM"} ET"
    }

    fun show(c: Career, national: Boolean): SigningShow? = Recruiting.state(c).shows.lastOrNull { it.national == national }

    /** Points a recruit adds to a class (the same scale as [Recruiting.classScore]). */
    fun points(p: Prospect) = p.stars * p.stars * 4.0 + p.trueOverall * 0.3

    private class Outcome(val p: Prospect, val kind: SigningKind, val school: String?, val from: String?, val hats: List<String>, val surprise: Boolean, val minute: Int, val newCommit: Boolean = false)

    /**
     * Run a signing day: decides every recruit still unsigned, signs them, and keeps the show. Returns the show
     * (or the one already run). Recruits who sign elsewhere take their NIL deals with them.
     */
    fun run(c: Career, national: Boolean): SigningShow {
        val st = Recruiting.state(c)
        show(c, national)?.let { return it }
        val rng = Random(c.worldSeed + c.season * (if (national) 71L else 67L))
        val you = c.userTeamId

        // Class scores before the day starts (commits count, as on recruiting sites).
        val scores = HashMap<String, Double>()
        for (t in c.teams) scores[t.id] = Recruiting.classScore(c, t.id)
        val yourBonus = c.userSeason.prestige * 0.4
        fun yourRank() = 1 + scores.count { (id, s) -> id != you && s > (scores[you] ?: 0.0) + yourBonus }
        fun top5() = scores.entries.sortedByDescending { it.value + if (it.key == you) yourBonus else 0.0 }.take(5).map { it.key }
        val startRank = yourRank()
        val startTop = top5()

        val outcomes = mutableListOf<Outcome>()
        val pool = st.prospects.filter { !it.signed && !it.transfer }.sortedBy { it.nationalRank }
        for (p in pool) {
            val offers = p.interest.entries.filter { it.key in p.offers }.sortedByDescending { it.value }
            fun canPick(id: String): Boolean {
                if (id != you) return true
                if (p.committedTo == you) return true
                if (Recruiting.classRoom(c, st) <= 0) return false
                return !(Motive.NIL in p.motives && p.userNil < p.nilAsk * 0.8)
            }
            fun hatsFor(pick: String?): List<String> {
                val n = if (p.stars >= 5) 4 else 3
                val list = offers.map { it.key }.take(n).toMutableList()
                if (pick != null && pick !in list) { if (list.size >= n) list.removeAt(list.size - 1); list += pick }
                return list.shuffled(rng)
            }
            val committed = p.committedTo
            if (committed != null) {
                // Signing-day flip: a rival who has pulled clearly ahead can steal him on the day.
                val rival = offers.firstOrNull { it.key != committed && canPick(it.key) }
                val margin = (rival?.value ?: 0) - (p.interest[committed] ?: 0)
                val flipOdds = when {
                    rival == null -> 0
                    margin > FLIP_MARGIN * 2 -> 55
                    margin > FLIP_MARGIN -> 35
                    margin > 0 -> 20
                    margin > -FLIP_MARGIN -> 15
                    margin > -FLIP_MARGIN * 2 -> 6
                    else -> 0
                }
                if (rng.nextInt(100) < flipOdds) {
                    val to = rival!!.key
                    p.committedTo = to
                    p.signed = true
                    outcomes += Outcome(p, SigningKind.FLIP, to, committed, emptyList(), false, rng.nextInt(8 * 60, 17 * 60))
                } else {
                    p.signed = true
                    // Paperwork rolls in from the moment the period opens; the biggest names announce on TV.
                    val minute = if (p.nationalRank <= 25 && rng.nextInt(100) < 40) hatMinute(p, rng) else rng.nextInt(7 * 60, 11 * 60 + 30)
                    val hat = minute >= 11 * 60 + 30
                    outcomes += Outcome(p, if (hat) SigningKind.HAT else SigningKind.SIGNED, committed, null, if (hat) hatsFor(committed) else emptyList(), false, minute)
                }
                continue
            }
            val choices = offers.filter { canPick(it.key) }
            if (choices.isEmpty()) continue
            val favorite = choices.first()
            val lead = favorite.value - (choices.getOrNull(1)?.value ?: 0)
            if (!national) {
                // In December only recruits who know where they're going sign; the rest wait for February.
                val ready = favorite.value >= Recruiting.COMMIT_LEVEL * 0.85 && lead >= 40 && rng.nextInt(100) < 75
                if (!ready) {
                    outcomes += Outcome(p, SigningKind.WAIT, null, null, hatsFor(null), false, rng.nextInt(12 * 60, 20 * 60))
                    continue
                }
            }
            val spread = if (national) 80 else 40
            val pick = choices.maxByOrNull { it.value + rng.nextInt(spread) }!!.key
            p.committedTo = pick
            p.signed = true
            outcomes += Outcome(p, SigningKind.HAT, pick, null, hatsFor(pick), pick != favorite.key, hatMinute(p, rng), newCommit = true)
        }
        Recruiting.syncDeals(c, st)

        // Play the day in order, moving the class rankings, and keep the moments worth showing.
        val events = mutableListOf<SigningEvent>()
        for (o in outcomes.sortedBy { it.minute }) {
            val pts = points(o.p)
            // Commits already counted before the day; only flips and new commits move the rankings.
            if (o.from != null) scores[o.from] = (scores[o.from] ?: 0.0) - pts
            if (o.school != null && (o.from != null || o.newCommit)) scores[o.school] = (scores[o.school] ?: 0.0) + pts
            val mine = o.school == you || o.from == you || (you in o.hats && o.kind != SigningKind.SIGNED)
            val notable = mine || when (o.kind) {
                SigningKind.HAT -> o.p.nationalRank <= 150
                SigningKind.FLIP -> o.p.nationalRank <= 300
                SigningKind.SIGNED -> o.p.nationalRank <= 20
                SigningKind.WAIT -> o.p.nationalRank <= 60
            }
            if (!notable) continue
            events += SigningEvent(
                minute = o.minute, prospectId = o.p.id, name = o.p.name, position = o.p.position, stars = o.p.stars,
                rank = o.p.nationalRank, homeState = o.p.state, kind = o.kind, school = o.school, from = o.from,
                hats = o.hats, surprise = o.surprise, involvesYou = mine, yourRank = yourRank(), top = top5(),
            )
        }
        // Keep the show watchable: every moment of yours, then the biggest names.
        val kept = if (events.size <= MAX_EVENTS) events else {
            val keepIds = (events.filter { it.involvesYou } + events.filter { !it.involvesYou }.sortedBy { it.rank })
                .take(MAX_EVENTS).map { it.prospectId }.toSet()
            events.filter { it.prospectId in keepIds }
        }
        val date = if (national) nationalDate(c.season) else earlyDate(c.season)
        val result = SigningShow(
            season = c.season, national = national, dateLabel = dateLabel(date), moments = kept.map { it.pack() },
            startRank = startRank, startTop = startTop,
            yourSignees = outcomes.count { it.school == you },
            flips = outcomes.count { it.kind == SigningKind.FLIP },
        )
        st.shows += result
        return result
    }

    /** Live announcements spread through the day; the biggest names go in the evening window. */
    private fun hatMinute(p: Prospect, rng: Random): Int {
        val frac = (p.nationalRank.coerceIn(1, 400)) / 400.0
        return (11 * 60 + 30 + (1 - frac) * 8.5 * 60 + rng.nextInt(-40, 40)).toInt().coerceIn(11 * 60 + 30, 21 * 60 + 30)
    }

    /** One line for a moment of the show. */
    fun headline(c: Career, e: SigningEvent): String {
        val who = "${e.stars}★ ${e.position.label} ${e.name}"
        fun hat(id: String) = "the ${c.info(id).nickname} hat"
        fun sch(id: String) = c.info(id).school
        return when (e.kind) {
            SigningKind.SIGNED -> "$who's paperwork is in: he signs with ${sch(e.school!!)}."
            SigningKind.HAT -> {
                val others = e.hats.filter { it != e.school }
                if (e.surprise && others.isNotEmpty()) "$who reaches for ${hat(others.first())}... then sets it down and puts on ${hat(e.school!!)}! He's going to ${sch(e.school)}."
                else "$who puts on ${hat(e.school!!)}. He signs with ${sch(e.school)}."
            }
            SigningKind.FLIP -> "FLIP! $who, committed to ${sch(e.from!!)}, signs with ${sch(e.school!!)} instead."
            SigningKind.WAIT -> "$who doesn't sign today. He'll decide in February. Still in it: ${e.hats.joinToString(", ") { sch(it) }}."
        }
    }

    /** A short reaction line for the show's studio desk. */
    fun take(c: Career, e: SigningEvent): String {
        val you = c.userTeamId
        return when {
            e.kind == SigningKind.FLIP && e.school == you -> "A signing day steal for ${c.userTeam.school}."
            e.kind == SigningKind.FLIP && e.from == you -> "That one hurts. ${c.userTeam.school} thought he was locked in."
            e.kind == SigningKind.HAT && e.school == you && e.surprise -> "Nobody saw that coming. A huge win for ${c.userTeam.school}."
            e.kind == SigningKind.HAT && e.school == you -> "${c.userTeam.school} closes the deal."
            e.kind == SigningKind.HAT && you in e.hats -> "${c.userTeam.school} was a finalist but comes up short."
            e.kind == SigningKind.WAIT && you in e.hats -> "${c.userTeam.school} is still alive for him."
            e.kind == SigningKind.SIGNED && e.school == you -> "Signed, sealed. He's part of the ${c.userTeam.school} class."
            e.rank <= 10 -> "One of the top 10 players in the country."
            e.kind == SigningKind.FLIP -> "Flips like this are why you watch to the end."
            else -> "No. ${e.rank} in the national rankings, from ${e.homeState}."
        }
    }

    /** The day's results in a few lines for the news feed. */
    fun summary(c: Career, s: SigningShow): String {
        val label = if (s.national) "National Signing Day" else "Early Signing Day"
        val rank = s.events.lastOrNull()?.yourRank ?: s.startRank
        val flips = s.events.count { it.kind == SigningKind.FLIP && it.school == c.userTeamId }
        val lost = s.events.count { it.kind == SigningKind.FLIP && it.from == c.userTeamId }
        val extra = buildList {
            if (flips > 0) add("flipped ${plural(flips, "recruit")}")
            if (lost > 0) add("lost ${plural(lost, "commit")} to flips")
        }.joinToString(", ")
        return "$label: ${plural(s.yourSignees, "recruit")} signed with you" + (if (extra.isNotEmpty()) ", $extra" else "") + ". Your class is No. $rank."
    }

    private fun plural(n: Int, w: String) = "$n $w" + if (n == 1) "" else "s"
}
