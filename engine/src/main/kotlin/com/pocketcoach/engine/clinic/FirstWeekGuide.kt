package com.pocketcoach.engine.clinic

/**
 * Where a first-week tip can appear. The app maps its screens (and, in a game, the kind of call
 * waiting) to one of these.
 */
enum class GuideSpot {
    NEW_CAREER, WEEK_HUB, PRACTICE, GAME_PLAN, DEPTH_CHART, LOCKER_ROOM, GAME_DAY,
    OFFENSE_CALL, DEFENSE_CALL, AFTER_FIRST_SNAP, POST_GAME,
    // Added later, for screens built after the first tour: each shows once if the player visits it during the tour.
    OPPONENT_FILM, INJURY_REPORT, CALL_SHEET, RIVALRY_WEEK, HALFTIME,
}

/**
 * One tip of the guided first week. It shows the first time the player reaches [spot], once every tip
 * in [after] has been seen. [last] ends the tour when it is closed.
 */
data class GuideTip(
    val id: String,
    val spot: GuideSpot,
    val title: String,
    val lines: List<String>,
    val after: Set<String> = emptySet(),
    val last: Boolean = false,
)

/**
 * The guided first week: short, skippable tips that walk a new player through picking a job, the week
 * (practice, game plan, depth chart) and the first drive of the first game. The coach's clinic keeps the
 * full lessons; these only say what the screen in front of you is for and where to go next.
 *
 * HOW TO ADD A TIP when a feature lands: append a [GuideTip] with a new, never-reused id and the spot it
 * belongs to (add a [GuideSpot] and map it in the app if the screen is new). Keep it to 2 or 3 short
 * sentences. Tips the player already closed are never shown again.
 */
object FirstWeekGuide {
    val tips: List<GuideTip> = listOf(
        GuideTip(
            "pick_job", GuideSpot.NEW_CAREER, "Pick your job",
            listOf(
                "Career mode starts you as a coordinator at a smaller school, the way real coaches climb. Pick any job lets you start anywhere.",
                "OC calls the offense, DC calls the defense, and the head coach (HC) runs it all, including 4th downs and recruiting.",
                "Job security sets how quickly you can be fired. Normal is a good first choice.",
            ),
        ),
        GuideTip(
            "week_hub", GuideSpot.WEEK_HUB, "This is your week",
            listOf(
                "Every week you prepare here, then play the game. The Preparation panel lists the week's jobs; four of them count toward being ready: practice, game plan, depth chart and locker room.",
                "Let's do two of them together. Tap Practice first.",
                "Short on time? \"Staff do the rest\" handles anything you skip.",
            ),
        ),
        GuideTip(
            "practice", GuideSpot.PRACTICE, "Practice",
            listOf(
                "Each row is a position group, each column a day. Hard days help players grow but tire them and risk injuries. Energy is how fresh each group will be on game day.",
                "Keep every group's Energy above 60, or they play worn down. The head coach sets how hard each day is; coordinators pick the focus and who rests.",
                "Tap Done when you're happy.",
            ),
        ),
        GuideTip(
            "game_plan", GuideSpot.GAME_PLAN, "Game plan",
            listOf(
                "The scouting report shows the opponent's habits. Pick up to three points to prepare for.",
                "When your play call matches what you prepared, that play gets a small boost. SCOUTED marks the ones your staff recommend.",
            ),
        ),
        GuideTip(
            "depth_chart", GuideSpot.DEPTH_CHART, "Depth chart",
            listOf(
                "This decides who starts. The top name at each position plays; the rest are backups.",
                "Anything marked ISSUE (like an injured starter) needs fixing. Auto-fill puts your best healthy players in, which is a great first move.",
            ),
        ),
        GuideTip(
            "locker_room", GuideSpot.LOCKER_ROOM, "Locker room",
            listOf(
                "Team chemistry helps in close games. Now and then a player issue pops up here and needs one quick answer.",
            ),
        ),
        GuideTip(
            "opponent_film", GuideSpot.OPPONENT_FILM, "Film room",
            listOf(
                "Each clip shows the opponent lining up in a real situation. Guess the call they're about to run.",
                "Every call you recognize gives your players a small edge against it on game day. It's optional: skip it and nothing is lost.",
            ),
        ),
        GuideTip(
            "injury_report", GuideSpot.INJURY_REPORT, "Injury report",
            listOf(
                "Who is hurt this week, how long the head trainer expects, and the other team's report too.",
                "Questionable and doubtful players are game-time decisions: play them hurt (slower, with a risk of making it worse) or sit them. Leave it and the trainers decide.",
            ),
        ),
        GuideTip(
            "call_sheet", GuideSpot.CALL_SHEET, "Call sheet",
            listOf(
                "Pin your favorite plays for each situation, like 3rd and short or the red zone.",
                "In games, the sheet shows the box that fits the snap, so you can call a pinned play in one tap. It's optional.",
            ),
        ),
        GuideTip(
            "rivalry_week", GuideSpot.RIVALRY_WEEK, "Rivalry week",
            listOf(
                "Your next rivalry game: the series record, any trophy on the line and past meetings.",
                "In hate week you pick an approach for the week. Fans, recruits and your players all care more about this one.",
            ),
        ),
        GuideTip(
            "ready", GuideSpot.WEEK_HUB, "Ready for game day",
            listOf(
                "Nice work. Anything still open, your staff will cover.",
                "When it's game week, the gold button at the top says Continue: tap it to head to the stadium. In a bye week it says Next week.",
            ),
            after = setOf("practice", "depth_chart"),
        ),
        GuideTip(
            "game_day", GuideSpot.GAME_DAY, "Pick how much to play",
            listOf(
                "Full game lets you call every snap. Key moments only stops for the big ones, and Quick sim plays it for you.",
                "For your first game, pick Full game so you can call your first drive. Then tap Kick off.",
            ),
        ),
        GuideTip(
            "offense_call", GuideSpot.OFFENSE_CALL, "Your first call",
            listOf(
                "The top bar has the score, the game clock and the play clock. The clocks are paused while you read this; after that, call the play before the play clock hits zero.",
                "The line under the button row describes the defense (how many safeties, a blitz look). Clock tools and tempo are under the Clock button. Tap a concept, like Inside run or Quick pass, then a play card, then the gold CALL button. Both teams line up; change anything you like at the line, then tap SNAP.",
                "On 1st and 10, an inside run or a quick pass is a safe start.",
            ),
        ),
        GuideTip(
            "defense_call", GuideSpot.DEFENSE_CALL, "Calling the defense",
            listOf(
                "The clocks are paused while you read this. Look at the offense's formation and the down and distance.",
                "Tap a concept (like Base zone or Blitz), then a defense card, then the gold CALL button, then SET when your defense is ready. Against a long distance, play coverage; on short yardage, Run stuff crowds the line.",
            ),
        ),
        GuideTip(
            "after_snap", GuideSpot.AFTER_FIRST_SNAP, "Read the result",
            listOf(
                "That's one snap. The dots showed exactly how the play went, and REPLAY shows it again.",
                "Keep calling the drive. The pause button (❚❚, top right) has the box score and lets you sim the rest of the game any time.",
            ),
        ),
        GuideTip(
            "halftime", GuideSpot.HALFTIME, "Halftime",
            listOf(
                "The first half's numbers are at the top. Below, pick a speech and how your side plays the second half.",
                "Not sure? The staff's suggestions come picked already, so Take the field is always a fine choice.",
            ),
        ),
        GuideTip(
            "post_game", GuideSpot.POST_GAME, "That's a week",
            listOf(
                "Every week repeats this loop: prepare, then play. Your boss's goals and the hot seat meter are on the Week screen.",
                "Want to go deeper? The Coach's clinic on the Career tab has full lessons on reading defenses, recruiting and more. Enjoy the season, coach.",
            ),
            last = true,
        ),
    )

    fun byId(id: String): GuideTip? = tips.firstOrNull { it.id == id }

    /** The tip to show at [spot] now, given the tips already [seen], or null. */
    fun tipFor(spot: GuideSpot, seen: Set<String>): GuideTip? =
        tips.firstOrNull { it.spot == spot && it.id !in seen && it.after.all { a -> a in seen } }
}
