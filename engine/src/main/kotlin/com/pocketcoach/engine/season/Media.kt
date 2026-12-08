package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.RosterGen
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Morale
import com.pocketcoach.engine.model.Personality
import com.pocketcoach.engine.model.personality
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.model.Side
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.StatLine
import kotlinx.serialization.Serializable
import kotlin.random.Random

/**
 * A promise made at the podium ("we'll win next week"). It pays off or backfires after the next game.
 */
@Serializable
class Pledge(
    val text: String,
    val winHotSeat: Int = 0,
    val winReputation: Int = 0,
    val winRecruiting: Int = 0,
    val loseHotSeat: Int = 0,
    val loseReputation: Int = 0,
    val loseChemistry: Int = 0,
)

/** One answer at the podium and everything it does to the rest of the game. */
@Serializable
class PressAnswer(
    val label: String,
    /** Plain-English hint of what it will do, shown under the answer. */
    val effect: String,
    val chemistry: Int = 0,
    val hotSeat: Int = 0,
    val reputation: Int = 0,
    /** Interest change for every recruit on your board. */
    val recruiting: Int = 0,
    /** Extra interest for recruits who want early playing time. */
    val playingTimeRecruits: Int = 0,
    val playerId: Int? = null,
    val playerMorale: Int = 0,
    val otherPlayerId: Int? = null,
    val otherMorale: Int = 0,
    val pledge: Pledge? = null,
    /** Bulletin-board material: next week's opponent plays with extra fire. */
    val firesUpOpponent: Boolean = false,
    /** Quote for the news feed. */
    val quote: String = "",
)

@Serializable
class PressQuestion(val reporter: String, val text: String, val answers: List<PressAnswer>, var answered: Int? = null)

@Serializable
class PressConference(val title: String, val questions: List<PressQuestion>) {
    val done get() = questions.all { it.answered != null }
}

@Serializable
enum class StoryKind(private val text: String) {
    BREAKOUT("Breakout watch"),
    HEISMAN(""),
    COMEBACK("The road back"),
    HOMECOMING("Homecoming"),
    TRANSFER_RUMOR("Transfer rumors"),
    SENIOR_DAY("Senior Day"),
    ;

    val label: String get() = if (this == HEISMAN) "${Award.HEISMAN.short} watch" else text
}

@Serializable
class StoryChoice(val label: String, val effect: String)

/** A player's story that plays out over several weeks of the season. */
@Serializable
class Storyline(
    val id: Int,
    val kind: StoryKind,
    val playerId: Int,
    val playerName: String,
    val season: Int,
    val startWeek: Int,
    val chapters: MutableList<String> = mutableListOf(),
    var stage: Int = 0,
    var quietWeeks: Int = 0,
    var active: Boolean = true,
    /** A one-tap decision waiting for you (empty when none). */
    var choices: List<StoryChoice> = emptyList(),
    /** Kind-specific detail: home state for a homecoming, opponent id, etc. */
    val detail: String = "",
    /** Season yards for a Heisman run. */
    var yards: Int = 0,
    var touchdowns: Int = 0,
) {
    val headline get() = "${kind.label}: $playerName"
    val latest get() = chapters.lastOrNull() ?: ""
}

/** Press conferences and player storylines (save version 6+). */
@Serializable
class MediaState(
    var press: PressConference? = null,
    var pledge: Pledge? = null,
    /** season * 100 + week of a game the opponent is fired up for (-1 = none). */
    var firedUpGame: Int = -1,
    val storylines: MutableList<Storyline> = mutableListOf(),
    var nextStoryId: Int = 1,
    /** Players promised a starting job this season ("Give him a bigger role"): kept atop the depth chart each week. */
    val pinned: MutableList<Int> = mutableListOf(),
)

/**
 * Short press conferences after every game (and at preseason media days) whose answers move team chemistry,
 * player morale, recruiting, reputation and the hot seat; and player storylines that run across weeks.
 * Both are kept quick: at most two one-tap questions, at most three live storylines.
 */
object Media {
    const val MAX_STORIES = 3

    private const val BEAT = "Local beat writer"
    private const val NATIONAL = "National reporter"
    private const val RECRUITING = "Recruiting insider"
    private const val STUDENT = "Student paper"

    // ---------- press conferences ----------

    /** Preseason media days: set the tone for the season. */
    fun mediaDays(c: Career) {
        val m = c.media
        m.press = null
        m.pledge = null
        m.firedUpGame = -1
        m.pinned.clear()
        m.storylines.removeAll { !it.active || it.season < c.season }
        val rank = c.userSeason.rank
        val expected = rank in 1..25
        val q = PressQuestion(
            NATIONAL,
            if (expected) "You're ranked No. $rank in the preseason. Is it title or bust this year?"
            else "Nobody has you in the preseason Top 25. What should fans expect?",
            listOf(
                PressAnswer(
                    "We're playing for a championship", "Recruits love it, but the boosters will hold you to it (hot seat up).",
                    recruiting = 25, reputation = 2, hotSeat = 6, chemistry = 2,
                    quote = "We're playing for a championship. Anything less isn't our standard.",
                ),
                PressAnswer(
                    "We're building something", "Takes pressure off you. Some recruits cool a little.",
                    hotSeat = -5, recruiting = -5,
                    quote = "We're building something here, brick by brick.",
                ),
                PressAnswer(
                    "I love this group of players", "The locker room rallies around you.",
                    chemistry = 5,
                    quote = "I love this group. They've worked as hard as any team I've been around.",
                ),
            ),
        )
        m.press = PressConference("${c.season} media days", listOf(q))
    }

    /** Context of a finished game, captured before the week moves on. */
    class GameContext(
        val won: Boolean,
        val us: Int,
        val them: Int,
        val oppId: String,
        val oppRank: Int,
        val rivalry: String,
        val stats: Map<Int, StatLine>,
        /** Your players who were in the starting lineup at kickoff. */
        val starters: Set<Int> = emptySet(),
    )

    fun context(c: Career, game: ScheduledGame, sim: GameSim): GameContext {
        val home = game.homeId == c.userTeamId
        val us = if (home) sim.homeScore else sim.awayScore
        val them = if (home) sim.awayScore else sim.homeScore
        val oppId = game.opponentOf(c.userTeamId)
        val ids = c.roster.map { it.id }.toSet()
        val team = if (home) sim.setup.home else sim.setup.away
        // Starters as the depth chart sent them out, not the backups who finish a blowout.
        val starters = Position.entries.flatMap { pos -> team.listedStarters(pos, RosterGen.startersAt(pos)).map { it.id } }.toSet()
        return GameContext(us > them, us, them, oppId, c.ts(oppId)?.rank ?: 0, game.rivalry, sim.playerStats.filterKeys { it in ids }, starters)
    }

    /** Right after the user's game: pay off promises and move storylines along (before the week advances). */
    fun afterGame(c: Career, ctx: GameContext) {
        val m = c.media
        // Anything left unanswered gets a bland "no comment".
        m.press = null
        m.firedUpGame = -1
        m.pledge?.let { p ->
            if (ctx.won) {
                c.hotSeat = (c.hotSeat + p.winHotSeat).coerceIn(0, 100)
                Reputation.nudge(c, p.winReputation)
                boostRecruits(c, p.winRecruiting, 0)
                c.news.add(0, "Promise kept: \"${p.text}\" ${c.userTeam.school} delivered.")
            } else {
                c.hotSeat = (c.hotSeat + p.loseHotSeat).coerceIn(0, 100)
                Reputation.nudge(c, p.loseReputation)
                c.chemistry = (c.chemistry + p.loseChemistry).coerceIn(0, 100)
                c.news.add(0, "Promise broken: fans throw \"${p.text}\" back at the ${c.role.label}.")
            }
        }
        m.pledge = null
        progressStories(c, ctx)
    }

    /** After the week has moved on: the post-game press conference for the game just played. */
    fun pressAfterGame(c: Career, ctx: GameContext) {
        if (c.phase == SeasonPhase.REVIEW || c.phase == SeasonPhase.OFFSEASON) return
        val rng = Random(c.worldSeed + c.season * 331L + c.week * 17L)
        val opp = c.info(ctx.oppId).school
        val questions = mutableListOf(resultQuestion(c, ctx, opp))
        // Rivalry week starts at this podium: the rivalry question always comes up.
        val rivalryNext = c.userGameThisWeek()?.let { it.rivalry.isNotBlank() && it.label.isEmpty() } == true
        if (rivalryNext) nextGameQuestion(c)?.let { questions += it }
        else listOfNotNull(playerQuestion(c, ctx), nextGameQuestion(c), hotSeatQuestion(c), recruitingQuestion(c)).shuffled(rng).firstOrNull()?.let { questions += it }
        c.media.press = PressConference("After ${if (ctx.won) "beating" else "losing to"} $opp, ${ctx.us}-${ctx.them}", questions)
    }

    private fun resultQuestion(c: Career, ctx: GameContext, opp: String): PressQuestion {
        val margin = ctx.us - ctx.them
        val star = topPerformer(c, ctx)
        val guarantee = Pledge(
            "We will win next week. I guarantee it.",
            winHotSeat = -4, winReputation = 3, winRecruiting = 15,
            loseHotSeat = 8, loseReputation = -3, loseChemistry = -4,
        )
        return when {
            ctx.won && (ctx.oppRank in 1..25 || ctx.rivalry.isNotBlank()) -> PressQuestion(
                NATIONAL, "Where does beating $opp rank for this program?",
                listOf(
                    PressAnswer("We expect to win games like this", "Recruits notice. Reputation up.", reputation = 2, recruiting = 15, quote = "We expect to win games like this."),
                    PressAnswer("All credit to the players", "Locker room loves it.", chemistry = 4, playerId = star?.id, playerMorale = 1, quote = "That one belongs to the players."),
                    PressAnswer("Huge win for our recruiting", "Big recruiting bump; players feel a bit used.", recruiting = 30, chemistry = -2, quote = "Every recruit in America just watched that."),
                ),
            )
            ctx.won -> PressQuestion(
                BEAT, "Was that the performance you wanted?",
                listOf(
                    PressAnswer("Not good enough. We'll fix it", "Fans love the standard; players feel the heat.", chemistry = -2, hotSeat = -2, reputation = 1, quote = "Not good enough. We left a lot out there."),
                    PressAnswer("A win is a win", "Nothing changes.", chemistry = 1, quote = "A win is a win. We'll take it."),
                    PressAnswer("I'm proud of these guys", "Team chemistry up.", chemistry = 3, quote = "I'm proud of these guys."),
                ),
            )
            margin >= -8 -> PressQuestion(
                BEAT, "What happened at the end against $opp?",
                listOf(
                    PressAnswer("That's on me", "Players rally behind you; the fans grumble.", chemistry = 4, hotSeat = 3, quote = "That's on me. I have to put them in better spots."),
                    PressAnswer("Players have to make those plays", "Takes heat off you, but the locker room won't like it.", chemistry = -5, hotSeat = -2, playerId = star?.id, playerMorale = -1, quote = "We have to make those plays."),
                    PressAnswer("We'll win next week. Guaranteed", "Win next week: big boost. Lose: hot seat jumps.", chemistry = 2, pledge = guarantee, quote = guarantee.text),
                ),
            )
            else -> PressQuestion(
                NATIONAL, "You lost by ${-margin}. Is this team broken?",
                listOf(
                    PressAnswer("I take full responsibility", "Players appreciate it; boosters don't.", chemistry = 3, hotSeat = 4, quote = "I take full responsibility for that."),
                    PressAnswer("Every job is open this week", "Shows urgency (hot seat down), shakes the locker room.", chemistry = -5, hotSeat = -3, quote = "Every job is open. Starting today."),
                    PressAnswer("We'll win next week. Guaranteed", "Win next week: big boost. Lose: hot seat jumps.", chemistry = 1, pledge = guarantee, quote = guarantee.text),
                ),
            )
        }
    }

    private fun playerQuestion(c: Career, ctx: GameContext): PressQuestion? {
        val byId = c.roster.associateBy { it.id }
        val qbEntry = ctx.stats.filter { (id, s) -> byId[id]?.position == Position.QB && s.passAtt >= 10 }.maxByOrNull { it.value.passAtt }
        if (qbEntry != null && !ctx.won && qbEntry.value.ints >= 2 && c.role != Role.DC) {
            val qb = byId[qbEntry.key]!!
            val backup = WeekPlanner.ordered(c, Position.QB).firstOrNull { it.id != qb.id && it.available }
            return PressQuestion(
                BEAT, "${qb.name} threw ${qbEntry.value.ints} interceptions. Is his job safe?",
                listOf(
                    PressAnswer("He's our guy", "${qb.shortName} is happy and the team rallies.", chemistry = 2, playerId = qb.id, playerMorale = 1, quote = "${qb.lastName} is our quarterback. Period."),
                    PressAnswer("Everything is on the table", "${qb.shortName} is upset; ${backup?.shortName ?: "the backup"} gets fired up.", chemistry = -2, playerId = qb.id, playerMorale = -1, otherPlayerId = backup?.id, otherMorale = 1, quote = "Everything is on the table at every position."),
                    PressAnswer("I'm not getting into that", "Nothing changes.", quote = "I'm not getting into that today."),
                ),
            )
        }
        if (c.role != Role.OC && ctx.them >= 35) {
            return PressQuestion(
                BEAT, "Your defense gave up ${ctx.them} points. Are changes coming?",
                listOf(
                    PressAnswer("Back to basics in practice", "Steady. Small chemistry boost.", chemistry = 1, quote = "We'll get back to fundamentals."),
                    PressAnswer("Some guys will lose snaps", "Urgency (hot seat down), but defenders are rattled.", chemistry = -3, hotSeat = -2, quote = "Some guys are going to lose snaps."),
                    PressAnswer("Credit their offense", "Players like it; fans call it an excuse.", chemistry = 1, reputation = -1, quote = "That's a good offense. Credit to them."),
                ),
            )
        }
        val star = topPerformer(c, ctx) ?: return null
        val line = ctx.stats[star.id]!!
        return PressQuestion(
            STUDENT, "Talk about ${star.name}'s day (${statText(line)}).",
            listOf(
                PressAnswer("He's the best in the country", "${star.shortName} loves it, recruits notice; a few teammates roll their eyes.", playerId = star.id, playerMorale = 1, recruiting = 10, chemistry = -1, quote = "${star.lastName} is the best in the country. I'll say it."),
                PressAnswer("It's a team effort", "Team chemistry up.", chemistry = 2, quote = "Nobody does it alone. Credit the guys up front."),
            ),
        )
    }

    private fun nextGameQuestion(c: Career): PressQuestion? {
        val next = c.userGameThisWeek() ?: return null
        val oppId = next.opponentOf(c.userTeamId)
        val oppRank = c.ts(oppId)?.rank ?: 0
        if (next.rivalry.isBlank() && oppRank !in 1..10) return null
        val opp = c.info(oppId).school
        val boast = Pledge(
            "We're going to beat $opp.",
            winHotSeat = -5, winReputation = 4, winRecruiting = 20,
            loseHotSeat = 6, loseReputation = -2, loseChemistry = -2,
        )
        if (next.rivalry.isNotBlank()) return rivalryQuestion(c, next, oppId, boast)
        return PressQuestion(
            NATIONAL, "No. $oppRank $opp is next. Thoughts?",
            listOf(
                PressAnswer("It's just another game", "Nothing changes.", quote = "It's the next game on the schedule."),
                PressAnswer("We're going to beat them", "Your team is fired up, but so are they. Win: big boost. Lose: it hurts.", chemistry = 3, pledge = boast, firesUpOpponent = true, quote = boast.text),
                PressAnswer("Huge respect for them", "Classy. Small reputation boost.", reputation = 1, quote = "Huge respect for $opp and their program."),
            ),
        )
    }

    /** Hate week at the podium: the question is about the real series, the streak or the trophy. */
    private fun rivalryQuestion(c: Career, next: ScheduledGame, oppId: String, boast: Pledge): PressQuestion {
        val us = c.userTeamId
        val opp = c.info(oppId).school
        val s = Rivalries.series(c, us, oppId)
        val text = when {
            s != null && s.trophy.isNotEmpty() && s.holder == oppId -> "It's ${next.rivalry} week, and the ${s.trophy} is in $opp's trophy case. What's the message?"
            s != null && s.streak >= 2 && s.streakTeam == oppId -> "$opp has won ${s.streak} straight in the ${next.rivalry}. How do you end that?"
            s != null && s.streak >= 2 && s.streakTeam == us -> "You've won ${s.streak} straight against $opp. Do they still count as a rival?"
            else -> "${next.rivalry} week is here. What does $opp mean to this program?"
        }
        val dig = if (s != null && s.streak >= 2 && s.streakTeam == us) "It's only a rivalry if they win once in a while" else "We're going to beat them"
        return PressQuestion(
            NATIONAL, text,
            listOf(
                PressAnswer(dig, "Your team is fired up, but so are they. Win: big boost. Lose: it hurts.", chemistry = 3, pledge = boast, firesUpOpponent = true, quote = if (dig == "We're going to beat them") boast.text else "$dig."),
                PressAnswer("This one is for our fans", "Fans and recruits love it. Small hot seat and recruiting boost.", hotSeat = -1, recruiting = 10, quote = "This game belongs to our fans. We know what it means to them."),
                PressAnswer("Huge respect for them", "Classy. Small reputation boost.", reputation = 1, quote = "Huge respect for $opp and their program."),
                PressAnswer("It's just another game", "Nothing changes.", quote = "It's the next game on the schedule."),
            ),
        )
    }

    private fun hotSeatQuestion(c: Career): PressQuestion? {
        if (c.hotSeat < 55) return null
        val pledge = Pledge("I'm the right coach for this job.", winHotSeat = -5, winReputation = 1, loseHotSeat = 5, loseReputation = -1)
        return PressQuestion(
            BEAT, "Fans are calling for changes. Are you worried about your job?",
            listOf(
                PressAnswer("I'm focused on the team", "Nothing changes.", quote = "I'm focused on this team and this week."),
                PressAnswer("I'm the right coach for this job", "Players rally. Win next week: heat drops. Lose: it rises.", chemistry = 2, pledge = pledge, quote = pledge.text),
                PressAnswer("Ask the athletic director", "Sounds like you've checked out. Hot seat up.", hotSeat = 4, reputation = -2, quote = "You'd have to ask the AD."),
            ),
        )
    }

    private fun recruitingQuestion(c: Career): PressQuestion? {
        val st = c.recruiting ?: return null
        val targets = st.prospects.count { it.id in st.board && !it.signed && it.committedTo != c.userTeamId && it.stars >= 4 }
        if (targets == 0) return null
        return PressQuestion(
            RECRUITING, "Top recruits were in the stands this weekend. Any message for them?",
            listOf(
                PressAnswer("Come build something special", "Every recruit on your board warms up.", recruiting = 15, quote = "If you want to build something special, come see us."),
                PressAnswer("You'll play early here", "Big boost with recruits who want playing time; your starters bristle.", playingTimeRecruits = 45, chemistry = -2, quote = "Nobody is promised a job here. The best players play, day one."),
                PressAnswer("We don't talk about recruits", "By the book. Nothing changes.", quote = "I can't talk about recruits."),
            ),
        )
    }

    fun answer(c: Career, questionIndex: Int, answerIndex: Int) {
        val press = c.media.press ?: return
        val q = press.questions.getOrNull(questionIndex) ?: return
        if (q.answered != null) return
        val a = q.answers.getOrNull(answerIndex) ?: return
        q.answered = answerIndex
        c.chemistry = (c.chemistry + a.chemistry).coerceIn(0, 100)
        c.hotSeat = (c.hotSeat + a.hotSeat).coerceIn(0, 100)
        Reputation.nudge(c, a.reputation)
        boostRecruits(c, a.recruiting, a.playingTimeRecruits)
        a.playerId?.let { pressMorale(c, it, a.playerMorale) }
        a.otherPlayerId?.let { pressMorale(c, it, a.otherMorale) }
        a.pledge?.let { c.media.pledge = it }
        // Keyed to your next game, even when the podium comes before a bye week.
        if (a.firesUpOpponent) c.media.firedUpGame = c.season * 100 +
            (c.schedule.filter { it.involves(c.userTeamId) && !it.played && it.week >= c.week }.minOfOrNull { it.week } ?: c.week)
        if (a.quote.isNotBlank()) {
            c.news.add(0, "${c.userTeam.school} ${c.role.label}: \"${a.quote}\"")
            Fans.onQuote(c, a)
            News.yourTeam(c, "\"${a.quote}\"", "${c.userTeam.school}'s ${c.role.longLabel.lowercase()} at the podium, asked: ${q.text}")
        }
        if (press.done) c.media.press = null
    }

    /** Skip the rest of the press conference: a bland "no comment" with no effects. */
    fun skipPress(c: Career) { c.media.press = null }

    /** Is next week's opponent playing with extra fire because of something you said? */
    fun opponentFiredUp(c: Career) = c.media.firedUpGame == c.season * 100 + c.week

    // ---------- storylines ----------

    /** Called when a new week starts: maybe begin a storyline that fits what's happening. */
    fun weekStart(c: Career) {
        if (c.phase == SeasonPhase.REVIEW || c.phase == SeasonPhase.OFFSEASON) return
        val m = c.media
        val rng = Random(c.worldSeed + c.season * 419L + c.week * 29L)
        // Decisions left alone for a week resolve with the last (hands-off) choice.
        for (s in m.storylines.filter { it.active && it.choices.isNotEmpty() && c.week > it.startWeek + 1 }) choose(c, s.id, s.choices.size - 1)
        // Stories go quiet if nothing happens for a while.
        for (s in m.storylines.filter { it.active && it.quietWeeks >= 4 }) {
            s.active = false
            s.chapters += "The buzz fades."
        }
        // A starting job promised earlier this season stays his (the weekly automatic lineup would otherwise undo it).
        m.pinned.retainAll { id -> c.roster.any { it.id == id } }
        for (id in m.pinned) c.roster.firstOrNull { it.id == id && it.available }?.let { moveToTop(c, it) }
        // Players who left the roster end their stories.
        val ids = c.roster.map { it.id }.toSet()
        m.storylines.filter { it.active && it.playerId !in ids }.forEach { it.active = false }
        if (m.storylines.count { it.active } >= MAX_STORIES) return
        val starters = starterIds(c)
        val busy = m.storylines.filter { it.active }.map { it.playerId }.toSet()
        val had = m.storylines.filter { it.season == c.season }.map { it.kind to it.playerId }.toSet()
        val candidates = mutableListOf<() -> Storyline?>()
        val game = c.userGameThisWeek()

        // Senior Day: the last regular-season home game.
        val lastHome = c.schedule.filter { it.homeId == c.userTeamId && it.week <= c.regularWeeks && !it.neutral }.maxByOrNull { it.week }
        if (game != null && game === lastHome && m.storylines.none { it.kind == StoryKind.SENIOR_DAY && it.season == c.season }) {
            c.roster.filter { it.year == ClassYear.SR && it.id !in starters && it.id !in busy && !it.injured && it.position.side != Side.SPECIAL }
                .maxByOrNull { it.overall }?.let { sr ->
                    candidates += {
                        story(c, StoryKind.SENIOR_DAY, sr, "Senior Day. ${sr.name} has waited four years behind the starters. Teammates want to see him start.").apply {
                            choices = listOf(
                                StoryChoice("Start him on Senior Day", "He starts this game. Locker room loves it."),
                                StoryChoice("Keep the best lineup", "No change."),
                            )
                        }
                    }
                }
        }
        // Homecoming: a starter plays a road game in his home state.
        if (game != null && game.awayId == c.userTeamId && game.homeId != "fcs") {
            val state = c.info(game.homeId).state
            c.roster.filter { it.id in starters && it.homeState == state && it.id !in busy && (StoryKind.HOMECOMING to it.id) !in had && state != c.userTeam.state }
                .maxByOrNull { it.overall }?.let { p ->
                    candidates += { story(c, StoryKind.HOMECOMING, p, "${p.name} goes home to $state to face ${c.info(game.homeId).school}. Family and old coaches will fill a section.", detail = state) }
                }
        }
        // Transfer rumors: an unhappy good player.
        c.roster.filter { it.morale == Morale.UPSET && it.overall >= 68 && it.id !in busy && (StoryKind.TRANSFER_RUMOR to it.id) !in had && it.year != ClassYear.SR }
            .maxByOrNull { it.overall }?.let { p ->
                candidates += {
                    story(c, StoryKind.TRANSFER_RUMOR, p, "Word is ${p.name} (${p.position.label}, ${p.overall}) is unhappy and eyeing the transfer portal.").apply {
                        choices = listOf(
                            StoryChoice("Sit down with him", "He calms down. Small chemistry boost."),
                            StoryChoice("Give him a bigger role", "He starts now and is happy; the man he replaces isn't."),
                            StoryChoice("It's his decision", "Team respects the stance; he stays unhappy and may leave."),
                        )
                    }
                }
            }
        // The road back: a starter coming back from a long injury.
        c.roster.filter { it.injuryWeeks >= 3 && it.overall >= 65 && it.id !in busy && (StoryKind.COMEBACK to it.id) !in had }
            .maxByOrNull { it.overall }?.let { p ->
                candidates += { story(c, StoryKind.COMEBACK, p, "${p.name} begins the road back from injury. Doctors say ${plural(p.injuryWeeks, "week")}.") }
            }
        // Breakout watch: a young player with a lot of room to grow who's getting snaps.
        if (m.storylines.count { it.kind == StoryKind.BREAKOUT && it.season == c.season } < 2) c.roster.filter { it.year in setOf(ClassYear.FR, ClassYear.SO) && it.id in starters && it.potential - it.overall >= 8 && it.id !in busy && (StoryKind.BREAKOUT to it.id) !in had && it.position.side != Side.SPECIAL }
            .maxByOrNull { it.potential }?.let { p ->
                candidates += { story(c, StoryKind.BREAKOUT, p, "Coaches can't stop talking about ${p.year.label} ${p.position.label} ${p.name} in practice.") }
            }
        // Only one new story a week, and not every week.
        if (candidates.isEmpty() || rng.nextDouble() > 0.6 && game !== lastHome) return
        candidates[rng.nextInt(candidates.size)]()?.let { s ->
            m.storylines += s
            report(c, s.headline, s.latest)
        }
    }

    private fun story(c: Career, kind: StoryKind, p: Player, opener: String, detail: String = ""): Storyline =
        Storyline(c.media.nextStoryId++, kind, p.id, p.name, c.season, c.week, mutableListOf(opener), detail = detail)

    private fun progressStories(c: Career, ctx: GameContext) {
        val m = c.media
        val byId = c.roster.associateBy { it.id }
        val existing = m.storylines.filter { it.active }
        // A star with a huge day starts a Heisman run (QB, RB, WR only).
        if (m.storylines.count { it.active } < MAX_STORIES && m.storylines.none { it.kind == StoryKind.HEISMAN && it.season == c.season }) {
            ctx.stats.entries.filter { (id, s) -> byId[id] != null && bigGame(byId[id]!!.position, s) }
                .maxByOrNull { it.value.passYds / 2 + it.value.rushYds + it.value.recYds }
                ?.let { (id, s) ->
                    val p = byId[id]!!
                    val st = story(c, StoryKind.HEISMAN, p, "${p.name} put up ${statText(s)}. The ${Award.HEISMAN.short} buzz starts.")
                    st.stage = 1
                    st.yards = yards(s)
                    st.touchdowns = tds(s)
                    m.storylines += st
                    report(c, st.headline, st.latest)
                    return@let
                }
        }
        for (s in existing) {
            val p = byId[s.playerId] ?: continue
            val line = ctx.stats[p.id]
            when (s.kind) {
                StoryKind.HEISMAN -> {
                    if (line != null) { s.yards += yards(line); s.touchdowns += tds(line) }
                    // The whole season, not just the weeks since the story began.
                    NationalStats.table(c).rows[PlayerKeys.of(c.userTeamId, p)]?.let { r ->
                        s.yards = r[Stat.PASS_YDS] + r[Stat.RUSH_YDS] + r[Stat.REC_YDS]
                        s.touchdowns = r[Stat.PASS_TD] + r[Stat.RUSH_TD] + r[Stat.REC_TD]
                    }
                    if (line != null && bigGame(p.position, line)) {
                        s.stage++
                        s.quietWeeks = 0
                        Reputation.nudge(c, 1)
                        s.chapters += "Another big day: ${statText(line)}. Season: ${plural(s.yards, "yard")}, ${s.touchdowns} TD."
                        if (s.stage >= 4) {
                            s.active = false
                            s.chapters += "${p.name} is the ${Award.HEISMAN.short} front-runner. Recruits across the country are watching your program."
                            Reputation.nudge(c, 3)
                            setMorale(c, p.id, 1)
                            boostRecruits(c, 25, 0)
                            report(c, "${p.name} is the ${Award.HEISMAN.short} front-runner", s.chapters.last(), big = true)
                        }
                    } else {
                        s.quietWeeks += 2
                        if (!ctx.won) s.chapters += "A quiet day in a loss. The ${Award.HEISMAN.short} hype cools."
                    }
                }
                StoryKind.BREAKOUT -> {
                    if (line != null && goodGame(p.position, line) || line == null && ctx.won && p.id in starterIds(c)) {
                        s.stage++
                        s.quietWeeks = 0
                        s.chapters += if (line != null) "Another step forward: ${statText(line)}." else "Held his own as a starter in a win."
                        if (s.stage >= 3) {
                            s.active = false
                            improve(c, p.id, 3)
                            s.chapters += "${p.name} has broken out. His ratings jumped (+3)."
                            report(c, "Breakout: ${p.name} is the real deal for ${c.userTeam.school}", s.chapters.last())
                        }
                    } else s.quietWeeks++
                }
                StoryKind.COMEBACK -> {
                    if (!p.injured && s.stage == 0) {
                        s.stage = 1
                        s.active = false
                        improve(c, p.id, 1)
                        setMorale(c, p.id, 1)
                        c.chemistry = (c.chemistry + 3).coerceAtMost(100)
                        s.chapters += "${p.name} is back on the field${if (ctx.won) " and helped win it" else ""}. The team is lifted (chemistry up)."
                    }
                }
                StoryKind.HOMECOMING -> {
                    s.active = false
                    if (ctx.won) {
                        boostState(c, s.detail, 40)
                        s.chapters += "${p.name} won in front of his hometown crowd. Recruits from ${s.detail} took notice."
                    } else s.chapters += "A tough homecoming for ${p.name}: a loss in front of family."
                }
                StoryKind.SENIOR_DAY -> {
                    s.active = false
                    s.choices = emptyList()
                    s.chapters += if (s.stage == 1 && p.id in ctx.starters) {
                        if (ctx.won) "${p.name} started on Senior Day and went out a winner." else "${p.name} started on Senior Day. The result didn't follow, but nobody will forget it."
                    } else if (s.stage == 1) "${p.name} was honored on Senior Day, but the lineup changed and he didn't start."
                    else "Senior Day came and went."
                }
                StoryKind.TRANSFER_RUMOR -> if (s.choices.isEmpty()) s.active = false
            }
        }
    }

    /** Answer a storyline's decision. */
    fun choose(c: Career, storyId: Int, choice: Int) {
        val s = c.media.storylines.firstOrNull { it.id == storyId } ?: return
        if (s.choices.isEmpty()) return
        val label = s.choices.getOrNull(choice)?.label ?: return
        s.choices = emptyList()
        val p = c.roster.firstOrNull { it.id == s.playerId }
        when (s.kind) {
            StoryKind.SENIOR_DAY -> if (choice == 0 && p != null) {
                promote(c, p)
                s.stage = 1
                c.chemistry = (c.chemistry + 4).coerceAtMost(100)
                setMorale(c, p.id, 1)
                s.chapters += "You named ${p.name} a starter for Senior Day. The locker room erupted."
            } else s.chapters += "You kept the usual lineup."
            StoryKind.TRANSFER_RUMOR -> {
                s.active = false
                when (choice) {
                    0 -> { p?.let { setMorale(c, it.id, 0, neutral = true) }; c.chemistry = (c.chemistry + 1).coerceAtMost(100); s.chapters += "${endSentence("You sat down with ${s.playerName}")} He's staying put for now." }
                    1 -> { p?.let { promote(c, it); setMorale(c, it.id, 1); if (it.id !in c.media.pinned) c.media.pinned += it.id }; s.chapters += "${s.playerName} moves into the starting lineup. Rumors over." }
                    else -> { c.chemistry = (c.chemistry + 2).coerceAtMost(100); s.chapters += "You told reporters it's his decision. He's still unhappy and could enter the portal." }
                }
            }
            else -> s.chapters += label
        }
    }

    // ---------- helpers ----------

    private fun report(c: Career, headline: String, body: String, big: Boolean = false) {
        c.news.add(0, "${endSentence(headline)} $body")
        News.yourTeam(c, headline, body, big)
    }

    private fun starterIds(c: Career): Set<Int> = Position.entries.flatMap { pos ->
        WeekPlanner.ordered(c, pos).filter { it.available }.take(RosterGen.startersAt(pos))
    }.map { it.id }.toSet()

    private fun topPerformer(c: Career, ctx: GameContext): Player? {
        val byId = c.roster.associateBy { it.id }
        return ctx.stats.entries.filter { byId[it.key] != null && goodGame(byId[it.key]!!.position, it.value) }
            .maxByOrNull { it.value.passYds / 2 + it.value.rushYds + it.value.recYds + tds(it.value) * 20 }?.let { byId[it.key] }
    }

    private fun yards(s: StatLine) = s.passYds + s.rushYds + s.recYds
    private fun tds(s: StatLine) = s.passTd + s.rushTd + s.recTd

    fun bigGame(pos: Position, s: StatLine) = when (pos) {
        Position.QB -> s.passYds >= 280 && s.passTd >= 3 && s.ints <= 1 || s.passYds + s.rushYds >= 350
        Position.RB -> s.rushYds >= 140 || s.rushYds >= 100 && s.rushTd >= 2
        Position.WR, Position.TE -> s.recYds >= 140 || s.recYds >= 100 && s.recTd >= 2
        else -> false
    }

    fun goodGame(pos: Position, s: StatLine) = when (pos) {
        Position.QB -> s.passYds >= 200 && s.passTd >= s.ints + 1
        Position.RB -> s.rushYds >= 80 || s.rushTd >= 1
        Position.WR, Position.TE -> s.recYds >= 70 || s.recTd >= 1
        else -> false
    }

    fun statText(s: StatLine): String = buildList {
        if (s.passAtt > 0) add("${s.passComp}/${s.passAtt}, ${s.passYds} pass yds, ${s.passTd} TD")
        if (s.rushAtt > 0 && (s.rushYds >= 20 || s.passAtt == 0)) add("${s.rushYds} rush yds${if (s.rushTd > 0) ", ${s.rushTd} TD" else ""}")
        if (s.rec > 0) add("${plural(s.rec, "catch", "catches")}, ${s.recYds} yds${if (s.recTd > 0) ", ${s.recTd} TD" else ""}")
    }.joinToString("; ")

    /**
     * Morale from something you said at the podium, filtered through his personality: a team-first player shrugs off
     * criticism, a hothead fires back (the locker room feels it), and a diva who is praised also pulls the room a
     * little toward himself.
     */
    internal fun pressMorale(c: Career, id: Int, delta: Int) {
        val p = c.roster.firstOrNull { it.id == id } ?: return
        when {
            delta < 0 && p.personality == Personality.TEAM_FIRST -> {
                c.news.add(0, "${p.name} on your comments: \"Coach is right. I have to be better.\"")
                return
            }
            delta < 0 && p.personality == Personality.HOTHEAD -> {
                c.chemistry = (c.chemistry - 2).coerceIn(0, 100)
                c.news.add(0, "${p.name} fired back at your comments on social media. The locker room noticed.")
            }
            delta > 0 && p.personality == Personality.DIVA -> c.chemistry = (c.chemistry - 1).coerceIn(0, 100)
        }
        setMorale(c, id, delta)
    }

    private fun setMorale(c: Career, id: Int, delta: Int, neutral: Boolean = false) {
        c.roster = c.roster.map { p ->
            if (p.id != id) p else p.copy(
                morale = when {
                    neutral -> Morale.NEUTRAL
                    delta > 0 -> Morale.HAPPY
                    delta < 0 -> Morale.UPSET
                    else -> p.morale
                },
            )
        }.toMutableList()
    }

    private fun improve(c: Career, id: Int, gain: Int) {
        c.roster = c.roster.map { p -> if (p.id != id) p else p.copy(ratings = SeasonEngine.boost(p.ratings, p.position, gain), devTraitRevealed = true) }.toMutableList()
        SeasonEngine.refreshUserRatings(c)
    }

    /**
     * Move a player to the top of his position's depth chart; the man he replaces is unhappy. The depth chart is then
     * marked as set for the week, so the automatic lineup before kickoff doesn't quietly undo the promotion (the rest
     * of the chart gets the usual automatic lineup first).
     */
    private fun promote(c: Career, p: Player) {
        val before = WeekPlanner.ordered(c, p.position).map { it.id }
        val replaced = before.take(RosterGen.startersAt(p.position)).lastOrNull { it != p.id }
        val ids = moveToTop(c, p)
        if (replaced != null && replaced !in ids.take(RosterGen.startersAt(p.position))) setMorale(c, replaced, -1)
    }

    private fun moveToTop(c: Career, p: Player): List<Int> {
        if (!c.prep.depthSet) WeekPlanner.bestLineup(c)
        c.prep.depthSet = true
        val ids = WeekPlanner.ordered(c, p.position).map { it.id }.toMutableList()
        ids.remove(p.id)
        ids.add(0, p.id)
        c.depth[p.position] = ids
        SeasonEngine.refreshUserRatings(c)
        return ids
    }

    internal fun boostRecruits(c: Career, all: Int, playingTime: Int) {
        if (all == 0 && playingTime == 0) return
        val st = c.recruiting ?: return
        for (p in st.prospects) {
            if (p.signed || p.id !in st.board) continue
            var d = all
            if (Motive.PLAYING_TIME in p.motives) d += playingTime
            if (d != 0) p.interest[c.userTeamId] = ((p.interest[c.userTeamId] ?: 0) + d).coerceIn(0, 1000)
        }
    }

    private fun boostState(c: Career, state: String, amount: Int) {
        val st = c.recruiting ?: return
        for (p in st.prospects) {
            if (p.signed || p.state != state) continue
            p.interest[c.userTeamId] = ((p.interest[c.userTeamId] ?: 0) + amount).coerceIn(0, 1000)
        }
    }
}
