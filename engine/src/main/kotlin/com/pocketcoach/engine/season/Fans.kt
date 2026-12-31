package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/** Who wrote a post in the fan feed. */
@Serializable
enum class FanVoice(val label: String) {
    FAN("Fan"),
    RECRUIT("Recruit"),
    RIVAL("Rival fan"),
    INSIDER("Insider"),
}

/** One post in the fan reactions feed. Every account is fictional; schools and players come from the career. */
@Serializable
class FanPost(
    val season: Int,
    val week: Int,
    val weekLabel: String,
    val author: String,
    val handle: String,
    val voice: FanVoice,
    val text: String,
    val likes: Int,
    /** -1 angry, 0 neutral, 1 happy. */
    val tone: Int = 0,
    /** The school whose fans or recruit wrote it. */
    val teamId: String = "",
)

/** One thing that moved the fans' mood, shown under the meter ("Beat No. 8 Ole Miss +9"). */
@Serializable
class FanDriver(val season: Int, val weekLabel: String, val text: String, val delta: Int)

/** The fan base of the school you coach: mood 0..100, the feed, and what moved them (save version 13+). */
@Serializable
class FanState(
    var mood: Int = Fans.NEUTRAL,
    val posts: MutableList<FanPost> = mutableListOf(),
    /** Mood at the end of each week this season, oldest first (the trend line). */
    val trend: MutableList<Int> = mutableListOf(),
    val drivers: MutableList<FanDriver> = mutableListOf(),
    /** Prospects whose commitment to your school has been posted (to spot new commits and decommits). */
    val commits: MutableSet<Int> = mutableSetOf(),
    /** Your school's top-25 rank when the poll came out last (0 = unranked). */
    var lastRank: Int = 0,
    var unread: Int = 0,
    /** The school these fans follow; a new job starts a new fan base. */
    var teamId: String = "",
)

/**
 * The fan reactions feed and fan mood meter. Fans react to results (judged against what they expected, so a loss
 * as a big favorite stings and an upset win thrills), rivalry games, the poll, press conference quotes, coordinator
 * hires and recruiting commitments. Very unhappy fans add a little to the hot seat each week, very happy fans take a
 * little off; it never decides a job on its own.
 */
object Fans {
    const val NEUTRAL = 55
    const val MAX_POSTS = 60
    const val MAX_DRIVERS = 8

    fun state(c: Career): FanState {
        val f = c.fans
        if (f.teamId.isEmpty()) f.teamId = c.userTeamId
        return f
    }

    fun moodLabel(m: Int) = when {
        m >= 85 -> "Ecstatic"
        m >= 70 -> "Fired up"
        m >= 55 -> "Hopeful"
        m >= 40 -> "Restless"
        m >= 25 -> "Frustrated"
        else -> "Calling for a change"
    }

    /** Change in the hot seat one week of this mood adds (modest by design). */
    fun weeklyHotSeat(mood: Int) = when {
        mood < 25 -> 2
        mood < 35 -> 1
        mood >= 80 -> -1
        else -> 0
    }

    // ---------- the cast ----------

    private enum class Persona { DIEHARD, STUDENT, ALUM, DOOMER, OPTIMIST, STATS, BOOSTER, OLD_TIMER }

    private class Account(val name: String, val handle: String, val persona: Persona)

    private val FIRST = listOf("Tailgate", "Section", "Big", "Old", "Saturday", "Upper Deck", "Endzone", "Homecoming", "Fourth Quarter", "Press Box", "Band Hall", "Gameday")
    private val SECOND = listOf("Tom", "Jen", "Mike", "Sully", "Rita", "Dee", "Gus", "Barb", "Ray", "Kat", "Moose", "Lou", "Jo", "Hank", "Tess", "Duke")

    /** Each school has the same regulars, season after season. */
    private fun cast(c: Career, teamId: String): List<Account> {
        val info = c.info(teamId)
        val rng = Random(c.worldSeed xor teamId.hashCode().toLong() * 7_919L)
        val nick = info.nickname.replace(Regex("[^A-Za-z]"), "")
        val firsts = FIRST.shuffled(rng)
        val seconds = SECOND.shuffled(rng)
        return Persona.entries.mapIndexed { i, p ->
            val name = "${firsts[i]} ${seconds[i]}"
            val handle = when (p) {
                Persona.STUDENT -> "@${info.abbr.lowercase()}_student_${rng.nextInt(24, 30)}"
                Persona.ALUM -> "@${nick}Alum${rng.nextInt(70, 99)}"
                Persona.STATS -> "@${info.abbr}Analytics"
                Persona.BOOSTER -> "@${nick}Backer"
                Persona.OLD_TIMER -> "@${seconds[i]}Since${rng.nextInt(60, 79)}"
                else -> "@" + (firsts[i].replace(" ", "") + seconds[i] + rng.nextInt(1, 99)).let { if (p == Persona.DOOMER) "${it}_sighs" else it }
            }
            Account(name, handle, p)
        }
    }

    private fun tag(c: Career, id: String) = "#" + c.info(id).nickname.replace(Regex("[^A-Za-z]"), "")

    // ---------- writing ----------

    private fun post(c: Career, teamId: String, a: Account, voice: FanVoice, text: String, tone: Int, rng: Random, heat: Int = 1) {
        val f = state(c)
        val base = 40 + c.info(teamId).prestige * 6
        val likes = (base * heat * (0.4 + rng.nextDouble() * 1.4)).roundToInt()
        f.posts.add(0, FanPost(c.season, c.week, label(c), a.name, a.handle, voice, text, likes, tone, teamId))
        f.unread++
        while (f.posts.size > MAX_POSTS) f.posts.removeAt(f.posts.lastIndex)
    }

    private fun fanPost(c: Career, a: Account, text: String, tone: Int, rng: Random, heat: Int = 1) =
        post(c, c.userTeamId, a, FanVoice.FAN, text, tone, rng, heat)

    /** Move the mood and remember why. */
    private fun move(c: Career, delta: Int, why: String) {
        if (delta == 0) return
        val f = state(c)
        // The happier they are, the harder it is to make them happier (and the same at the bottom).
        val room = if (delta > 0) (100 - f.mood) / 45.0 else f.mood / 45.0
        f.mood = (f.mood + delta * room.coerceIn(0.1, 1.0)).roundToInt().coerceIn(0, 100)
        f.drivers.add(0, FanDriver(c.season, label(c), why, delta))
        while (f.drivers.size > MAX_DRIVERS) f.drivers.removeAt(f.drivers.lastIndex)
    }

    /** When a post was written, as the feed shows it. */
    fun label(c: Career): String = when (c.phase) {
        SeasonPhase.OFFSEASON -> c.offseasonStep.label.takeIf { c.offseasonStep != OffseasonStep.NONE } ?: "Offseason"
        SeasonPhase.REVIEW -> "Season review"
        else -> News.weekLabel(c, c.week)
    }

    private fun rng(c: Career, salt: Long) = Random(c.worldSeed xor (c.season * 6_007L) xor (c.week * 389L) xor salt)

    private fun <T> List<T>.pick(rng: Random) = this[rng.nextInt(size)]

    // ---------- results ----------

    /**
     * Your game just ended. [winChance] = your chance to win before kickoff. Fans judge the result against it:
     * an upset win thrills them, a loss as a big favorite stings, and rivalry games count half again as much.
     */
    fun afterGame(c: Career, game: ScheduledGame, ctx: Media.GameContext, winChance: Double) {
        val r = rng(c, 11L)
        val opp = News.teamName(c, ctx.oppId, game)
        val oppRanked = ctx.oppRank in 1..25
        val oppText = if (oppRanked) "No. ${ctx.oppRank} $opp" else opp
        val margin = ctx.us - ctx.them
        val rivalry = game.rivalry.isNotBlank()
        val title = game.label == "National Championship"
        val playoff = game.label.startsWith("Playoff")
        val bowl = Postseason.isBowlGame(c, game)
        val confTitle = Postseason.isConfTitleGame(c, game)
        val surprise = (if (ctx.won) 1.0 else 0.0) - winChance
        var delta = surprise * 22.0
        if (ctx.won) delta = delta.coerceAtLeast(2.0) else delta = delta.coerceAtMost(-3.0)
        if (abs(margin) >= 21) delta += if (margin > 0) 3 else -4
        if (rivalry) delta *= 1.5
        if (playoff) delta += if (ctx.won) 5 else 0
        // Losing in the playoff or a bowl to a good team ends a season; it isn't a scandal.
        if (!ctx.won && (playoff || title || bowl)) delta *= 0.5
        if (title && ctx.won) delta += 25
        val pressure = Goals.level(c).pressure
        val d = (delta * (if (delta < 0) pressure else 1.0)).roundToInt()
        val what = when {
            title && ctx.won -> "Won the national championship"
            ctx.won && surprise >= 0.5 -> "Upset $oppText"
            ctx.won -> "Beat $oppText"
            playoff || title || bowl -> "Lost to $oppText in the ${if (title) "title game" else if (playoff) "playoff" else "bowl"}"
            confTitle -> "Lost to $oppText in the ${game.label}"
            surprise <= -0.5 -> "Upset by $opp"
            else -> "Lost to $oppText"
        } + (if (rivalry && !title) " (${game.rivalry})" else "")
        move(c, d, what)

        val cast = cast(c, c.userTeamId)
        val by = cast.associateBy { it.persona }
        val school = c.userTeam.school
        val tag = tag(c, c.userTeamId)
        val score = "${ctx.us}-${ctx.them}"
        val star = ctx.stats.entries.mapNotNull { (id, s) -> c.roster.firstOrNull { it.id == id }?.let { it to s } }
            .filter { (p, s) -> Media.goodGame(p.position, s) }
            .maxByOrNull { (_, s) -> s.passYds / 2 + s.rushYds + s.recYds + (s.passTd + s.rushTd + s.recTd) * 20 }
        val defStar = ctx.stats.entries.mapNotNull { (id, s) -> c.roster.firstOrNull { it.id == id }?.let { it to s } }
            .filter { (_, s) -> s.sacks >= 2 || s.defInts >= 1 }.maxByOrNull { (_, s) -> s.sacks + s.defInts * 2 }
        val coach = c.role.label
        val heat = if (rivalry || oppRanked || playoff || title) 3 else 1

        val lines = mutableListOf<Pair<Account, Pair<String, Int>>>()
        when {
            title && ctx.won -> {
                lines += by[Persona.DIEHARD]!! to ("NATIONAL CHAMPIONS. I'm not going to work tomorrow. I may never go to work again. $tag" to 1)
                lines += by[Persona.OLD_TIMER]!! to ("Waited a long time to see $school on top of the mountain. Worth every minute." to 1)
                lines += by[Persona.BOOSTER]!! to ("Whatever the $coach wants, the $coach gets. Statue fund opens Monday." to 1)
            }
            ctx.won && surprise >= 0.5 -> {
                lines += by[Persona.DIEHARD]!! to (listOf("NOBODY gave us a chance against $oppText. NOBODY. $score $tag", "Storm the field. STORM THE FIELD. $school $score $oppText!!").pick(r) to 1)
                lines += by[Persona.STATS]!! to ("Model had us at ${(winChance * 100).roundToInt()}% before kickoff. Biggest win of the year by a mile." to 1)
                lines += by[Persona.STUDENT]!! to ("Goalposts update: they are no longer in the stadium" to 1)
                lines += by[Persona.DOOMER]!! to ("Ok fine. I believe. For now." to 1)
            }
            ctx.won && margin >= 21 -> {
                lines += by[Persona.OPTIMIST]!! to (listOf("$score. Total domination. This team is for real. $tag", "Never in doubt. $school rolls, $score.").pick(r) to 1)
                lines += by[Persona.STATS]!! to ("$margin-point margin. ${if (oppRanked) "Against a ranked team, that's a statement." else "Took care of business like a good team should."}" to 1)
                lines += by[Persona.DOOMER]!! to (listOf("Great, now the hype train leaves the station and we lose to somebody bad in two weeks.", "Let's see it against a real team before we start printing shirts.").pick(r) to 0)
            }
            ctx.won && margin <= 7 -> {
                lines += by[Persona.DIEHARD]!! to (listOf("My heart can't take this every week. A win's a win. $tag", "Ugly. Stressful. Ours. $score.").pick(r) to 1)
                lines += by[Persona.DOOMER]!! to (listOf("We almost lost to $opp. Let that sink in.", "If that's how we play next week we're in trouble.").pick(r) to (if (surprise < 0.25) -1 else 0))
                lines += by[Persona.OLD_TIMER]!! to ("Good teams find a way. That was finding a way." to 1)
            }
            ctx.won -> {
                lines += by[Persona.OPTIMIST]!! to (listOf("Solid win, $score. On to the next one. $tag", "Handled $opp. Keep stacking them.").pick(r) to 1)
                lines += by[Persona.STUDENT]!! to (listOf("Student section was ELECTRIC today", "Another W for the group chat").pick(r) to 1)
                lines += by[Persona.STATS]!! to ("Win as expected. ${c.userSeason.record} on the year." to 0)
            }
            !ctx.won && (title || playoff) -> {
                lines += by[Persona.DIEHARD]!! to ("Hurts. $score. But what a ride this team gave us. $tag" to 0)
                lines += by[Persona.OPTIMIST]!! to ("Proud of this group. We'll be back." to 1)
                lines += by[Persona.DOOMER]!! to ("So close. Going to think about that one all offseason." to -1)
            }
            surprise <= -0.5 -> {
                lines += by[Persona.DOOMER]!! to (listOf("Lost to $opp. LOST. TO. $opp. Unbelievable.", "I said this would happen and nobody listened. $score.").pick(r) to -1)
                lines += by[Persona.BOOSTER]!! to ("That is not the standard at $school. Somebody needs to answer for that one." to -1)
                lines += by[Persona.STATS]!! to ("We were ${(winChance * 100).roundToInt()}% to win that game. That one's going to sting." to -1)
                lines += by[Persona.ALUM]!! to ((if (!Postseason.isBowlOrPlayoffGame(c, game)) "Embarrassing. Selling my tickets for next week if anyone wants them." else "Embarrassing way to end the season.") to -1)
            }
            margin <= -21 -> {
                lines += by[Persona.DOOMER]!! to (listOf("Turned it off at halftime. $score. Not a serious football team.", "$score. I have no words. Actually I have many words, none of them printable.").pick(r) to -1)
                lines += by[Persona.ALUM]!! to ("Blown out by $oppText. The program deserves better." to -1)
                lines += by[Persona.OPTIMIST]!! to ("Rough one. Burn the film and move on. Still a lot of season left." to 0)
            }
            else -> {
                lines += by[Persona.DIEHARD]!! to (listOf("Gut punch. $score. We had chances.", "So close. Hurts. $tag").pick(r) to -1)
                lines += by[Persona.OPTIMIST]!! to (listOf("Lost to a good team. Hold your heads up.", "No shame in that one. Fix the mistakes and go win next week.").pick(r) to 0)
                lines += by[Persona.DOOMER]!! to ("Same problems every week and nothing changes." to -1)
            }
        }
        if (star != null && ctx.won) {
            val (p, s) = star
            lines += by[Persona.STUDENT]!! to ("${p.name} is HIM. ${Media.statText(s)}. ${tag}" to 1)
        }
        if (defStar != null && ctx.won && r.nextBoolean()) {
            val (p, s) = defStar
            val what2 = listOfNotNull(if (s.sacks > 0) "${s.sacks} sack${if (s.sacks == 1) "" else "s"}" else null, if (s.defInts > 0) "${s.defInts} pick${if (s.defInts == 1) "" else "s"}" else null).joinToString(", ")
            lines += by[Persona.OLD_TIMER]!! to ("Give ${p.name} the game ball. $what2." to 1)
        }
        if (!ctx.won && c.role != com.pocketcoach.engine.model.Role.HC) {
            val unit = if (c.role == com.pocketcoach.engine.model.Role.OC) "offense" else "defense"
            val bad = if (c.role == com.pocketcoach.engine.model.Role.OC) ctx.us < 20 else ctx.them > 30
            if (bad) lines += by[Persona.ALUM]!! to ("The $unit was the problem today. The $coach has some explaining to do." to -1)
        }
        if (state(c).mood < 30 && !ctx.won) lines += by[Persona.BOOSTER]!! to ("Hearing a lot of people ask if it's time for a change. Not saying I agree. Not saying I don't." to -1)
        for ((a, t) in lines.distinctBy { it.first.persona }.take(5)) fanPost(c, a, t.first, t.second, r, heat)

        // The other side's fans chime in after rivalry games and upsets.
        if (ctx.oppId != "fcs" && (rivalry || abs(surprise) >= 0.5 || (oppRanked && !ctx.won))) {
            val rival = cast(c, ctx.oppId).filter { it.persona != Persona.DOOMER && it.persona != Persona.STATS }.pick(r)
            val rTag = tag(c, ctx.oppId)
            val text = if (ctx.won) listOf("Tough day. Credit to $school, they wanted it more.", "Not our day. See you next year. $rTag").pick(r)
            else listOf("Thanks for coming, $school. Drive home safe. $rTag", "$score. Never in doubt. $rTag", "Was that supposed to be close? $rTag").pick(r)
            post(c, ctx.oppId, rival, FanVoice.RIVAL, text, if (ctx.won) 0 else -1, r, heat)
        }
    }

    // ---------- every week ----------

    /** After each week's poll: rankings, recruiting commitments, slow drift back toward normal, and the hot seat. */
    fun weekEnd(c: Career) {
        val f = state(c)
        val r = rng(c, 23L)
        val cast = cast(c, c.userTeamId).associateBy { it.persona }
        val school = c.userTeam.school
        val rank = c.userSeason.rank.takeIf { it in 1..25 } ?: 0
        if (c.phase == SeasonPhase.REGULAR || c.phase == SeasonPhase.CONF_CHAMP) {
            when {
                rank == 1 && f.lastRank != 1 -> {
                    move(c, 6, "No. 1 in the poll")
                    fanPost(c, cast[Persona.DIEHARD]!!, "NUMBER ONE. $school is the best team in the country and it isn't close. ${tag(c, c.userTeamId)}", 1, r, 3)
                }
                rank in 1..10 && (f.lastRank == 0 || f.lastRank > 10) -> {
                    move(c, 3, "Into the top 10")
                    fanPost(c, cast[Persona.OPTIMIST]!!, "Top 10. No. $rank. Get used to it.", 1, r, 2)
                }
                rank > 0 && f.lastRank == 0 -> {
                    move(c, 3, "Ranked (No. $rank)")
                    fanPost(c, cast[Persona.STUDENT]!!, "We're RANKED. No. $rank. Group chat is losing it.", 1, r, 2)
                }
                rank == 0 && f.lastRank > 0 -> {
                    move(c, -2, "Dropped out of the poll")
                    fanPost(c, cast[Persona.DOOMER]!!, "And just like that, we're unranked again. Cool. Cool cool cool.", -1, r)
                }
            }
            f.lastRank = rank
        }
        recruitPosts(c, r)
        // Feelings cool off: a little of the way back toward normal each week.
        f.mood = (f.mood + ((NEUTRAL - f.mood) * 0.06).roundToInt()).coerceIn(0, 100)
        if (c.phase != SeasonPhase.REVIEW && c.phase != SeasonPhase.OFFSEASON) {
            c.hotSeat = (c.hotSeat + weeklyHotSeat(f.mood)).coerceIn(0, 100)
            f.trend.add(f.mood)
            while (f.trend.size > 24) f.trend.removeAt(0)
        }
    }

    /** New commitments to your school (and any recruit who backs out) get posted; big names move the mood. */
    fun recruitPosts(c: Career, r: Random = rng(c, 37L)) {
        val f = state(c)
        val st = c.recruiting ?: return
        val mine = st.prospects.filter { it.committedTo == c.userTeamId }
        val cast = cast(c, c.userTeamId).associateBy { it.persona }
        val tag = tag(c, c.userTeamId)
        val school = c.userTeam.school
        val fresh = mine.filter { it.id !in f.commits }.sortedByDescending { it.stars * 1000 - it.nationalRank }
        for ((i, p) in fresh.withIndex()) {
            f.commits += p.id
            if (i >= 3 || p.stars < 3) continue
            val who = Account(p.name, "@" + p.player.firstName.lowercase().take(1) + p.player.lastName.replace(Regex("[^A-Za-z]"), "").lowercase() + (if (p.transfer) "" else "_${c.season % 100 + 1}"), Persona.DIEHARD)
            val text = if (p.transfer) "Blessed to announce I'm transferring to $school. New chapter. $tag"
            else listOf("100% COMMITTED. Thank you to my family and coaches. Let's work. $tag", "Home. Committed to $school. $tag", "Decision made. $school, let's go get a ring. $tag").pick(r)
            post(c, c.userTeamId, who, FanVoice.RECRUIT, text, 1, r, p.stars - 1)
            val desc = "${p.stars}-star ${p.position.label}" + (if (p.transfer) " transfer" else "")
            if (p.stars >= 4) {
                move(c, if (p.stars == 5) 4 else 2, "$desc ${p.name} committed")
                fanPost(c, cast[if (p.stars == 5) Persona.BOOSTER else Persona.DIEHARD]!!,
                    if (p.stars == 5) "A FIVE-star ${p.position.label}. The staff is cooking on the trail. Welcome home, ${p.player.firstName}." else "Huge get. ${p.name} is ${p.position.withArticle} who plays right away. $tag", 1, r, p.stars - 1)
            }
        }
        // A commit who has since picked someone else.
        val gone = f.commits.filter { id -> st.prospects.firstOrNull { it.id == id }?.let { it.committedTo != c.userTeamId && it.committedTo != null } == true }
        for (id in gone) {
            f.commits -= id
            val p = st.prospects.first { it.id == id }
            if (p.stars < 4) continue
            move(c, -3, "${p.stars}-star ${p.name} flipped to ${c.info(p.committedTo!!).school}")
            fanPost(c, cast[Persona.DOOMER]!!, "${p.name} flips to ${c.info(p.committedTo!!).school}. Of course he does.", -1, r, 2)
        }
        // A new recruiting class: forget last year's list (keep it small for the save file).
        f.commits.retainAll(st.prospects.map { it.id }.toSet())
    }

    // ---------- the podium and the staff ----------

    /** Fans react to what you said at the podium. Their reaction follows the boosters' (the hot seat effect). */
    fun onQuote(c: Career, a: PressAnswer) {
        if (a.quote.isBlank()) return
        val r = rng(c, 41L + a.quote.hashCode())
        val cast = cast(c, c.userTeamId).associateBy { it.persona }
        var d = -a.hotSeat + (if (a.pledge != null) 2 else 0) + (if (a.firesUpOpponent) 2 else 0)
        d = d.coerceIn(-5, 5)
        move(c, d, "Podium: \"${a.quote.take(60)}${if (a.quote.length > 60) "..." else ""}\"")
        val coach = c.role.label
        val text = when {
            a.firesUpOpponent -> listOf("Our $coach said WHAT?? I love it. Back it up Saturday.", "Bulletin board material and I'm here for it.").pick(r)
            a.pledge != null -> "\"${a.quote}\" Bold. We'll be holding you to that one, coach."
            d >= 2 -> listOf("\"${a.quote}\" That's my $coach.", "Love hearing that from the podium.").pick(r)
            d <= -2 -> listOf("\"${a.quote}\" Not what I want to hear from our $coach.", "Was that supposed to make us feel better?").pick(r)
            else -> "\"${a.quote}\" " + listOf("Fair enough.", "Can't argue with that.", "Coach-speak, but okay.").pick(r)
        }
        val who = if (d >= 0) cast[Persona.OPTIMIST]!! else cast[Persona.ALUM]!!
        fanPost(c, who, text, d.coerceIn(-1, 1), r)
    }

    /** A new coordinator: judged against the one he replaces. */
    fun onHire(c: Career, coach: Coach, replacing: Coach?) {
        val r = rng(c, 53L + coach.name.hashCode())
        val cast = cast(c, c.userTeamId).associateBy { it.persona }
        val vs = coach.calling - (replacing?.calling ?: 60)
        val alum = coach.proId != 0
        val d = (vs / 3 + if (alum) 2 else 0).coerceIn(-5, 5)
        move(c, d, "Hired ${coach.role.label} ${coach.name}")
        val text = when {
            alum -> "One of our own is coming home. Welcome back, ${coach.name}!"
            d >= 2 -> "${coach.name} as ${coach.role.label}? That's a home run hire. ${coach.scheme.label} is going to look great here."
            d <= -2 -> "${coach.name}? That's who we hired? Okay..."
            else -> "New ${coach.role.label} ${coach.name}. Let's see what he's got."
        }
        val insider = Account("${c.userTeam.abbr} Insider", "@${c.userTeam.abbr}Insider", Persona.STATS)
        post(c, c.userTeamId, insider, FanVoice.INSIDER, "Source: ${c.userTeam.school} is hiring ${coach.name} as ${coach.role.longLabel.lowercase()}.", 0, r, 2)
        fanPost(c, cast[if (d >= 0) Persona.OPTIMIST else Persona.DOOMER]!!, text, d.coerceIn(-1, 1), r)
    }

    fun onFire(c: Career, coach: Coach) {
        val r = rng(c, 59L + coach.name.hashCode())
        val cast = cast(c, c.userTeamId).associateBy { it.persona }
        val d = if (coach.calling < 62) 2 else -1
        move(c, d, "Fired ${coach.role.label} ${coach.name}")
        fanPost(c, cast[if (d > 0) Persona.DIEHARD else Persona.ALUM]!!,
            if (d > 0) "Finally. ${coach.name} had to go." else "Not sure firing ${coach.name} fixes anything.", d.coerceIn(-1, 1), r)
    }

    // ---------- the calendar ----------

    /** A new season: the fan base resets most of the way to normal, lifted by preseason hype. */
    fun seasonStart(c: Career) {
        val f = state(c)
        val rank = c.userSeason.rank.takeIf { it in 1..25 } ?: 0
        f.trend.clear()
        f.lastRank = rank
        val hype = if (rank in 1..10) 10 else if (rank > 0) 5 else 0
        f.mood = ((f.mood * 0.5 + NEUTRAL * 0.5) + hype).roundToInt().coerceIn(0, 100)
        f.trend.add(f.mood)
        f.drivers.removeAll { it.season < c.season - 1 }
        val r = rng(c, 3L)
        val cast = cast(c, c.userTeamId).associateBy { it.persona }
        fanPost(c, cast[Persona.OLD_TIMER]!!, if (rank > 0) "Preseason No. $rank. Tailgate's already planned. ${tag(c, c.userTeamId)}" else "Nobody has us ranked. Good. Let them sleep on us.", 1, r)
    }

    /** End of the regular season and postseason: the fans' verdict, and a little on the hot seat either way. */
    fun seasonEnd(c: Career, finish: String) {
        val f = state(c)
        val r = rng(c, 71L)
        val cast = cast(c, c.userTeamId).associateBy { it.persona }
        val text = when {
            finish.startsWith("National") -> "What a year. Banner goes up in the spring."
            f.mood >= 70 -> "Hell of a season. ${c.userSeason.record}. Can't wait for next year."
            f.mood >= 45 -> "${c.userSeason.record}. Some good, some bad. Big offseason ahead."
            else -> "${c.userSeason.record}. Something has to change this offseason."
        }
        fanPost(c, cast[Persona.ALUM]!!, text, if (f.mood >= 55) 1 else if (f.mood < 40) -1 else 0, r, 2)
        c.hotSeat = (c.hotSeat + ((NEUTRAL - f.mood) / 10).coerceIn(-3, 3)).coerceIn(0, 100)
    }

    /** You took a new job: a new fan base, curious and hopeful. */
    fun newJob(c: Career, oldTeam: String) {
        val f = c.fans
        f.posts.clear(); f.trend.clear(); f.drivers.clear(); f.commits.clear()
        f.teamId = c.userTeamId
        f.mood = 62
        f.lastRank = 0
        f.unread = 0
        val r = rng(c, 97L)
        val cast = cast(c, c.userTeamId).associateBy { it.persona }
        val insider = Account("${c.userTeam.abbr} Insider", "@${c.userTeam.abbr}Insider", Persona.STATS)
        post(c, c.userTeamId, insider, FanVoice.INSIDER, "It's official: ${c.userTeam.school} has a new ${c.role.longLabel.lowercase()}, hired from ${c.info(oldTeam).school}.", 0, r, 3)
        fanPost(c, cast[Persona.OPTIMIST]!!, "Welcome to ${c.userTeam.school}, coach! New era starts now. ${tag(c, c.userTeamId)}", 1, r, 2)
        fanPost(c, cast[Persona.DOOMER]!!, "Wasn't my first choice. Prove me wrong.", 0, r)
        f.drivers.add(0, FanDriver(c.season, "Offseason", "New coach on campus", 0))
    }
}
