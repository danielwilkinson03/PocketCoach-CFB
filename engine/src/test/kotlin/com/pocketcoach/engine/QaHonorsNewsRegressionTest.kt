package com.pocketcoach.engine

import com.pocketcoach.engine.clinic.ClinicLessons
import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.data.RosterGen
import com.pocketcoach.engine.exhibition.Exhibition
import com.pocketcoach.engine.exhibition.ExhibitionSave
import com.pocketcoach.engine.exhibition.Historic
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Analyst
import com.pocketcoach.engine.season.Award
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Honors
import com.pocketcoach.engine.season.Media
import com.pocketcoach.engine.season.NationalStats
import com.pocketcoach.engine.season.News
import com.pocketcoach.engine.season.PlayerKeys
import com.pocketcoach.engine.season.PressAnswer
import com.pocketcoach.engine.season.PressConference
import com.pocketcoach.engine.season.PressQuestion
import com.pocketcoach.engine.season.RecordMark
import com.pocketcoach.engine.season.RecordScope
import com.pocketcoach.engine.season.Rivalries
import com.pocketcoach.engine.season.ScheduledGame
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.Stat
import com.pocketcoach.engine.season.StoryKind
import com.pocketcoach.engine.season.WeekPlanner
import com.pocketcoach.engine.season.endSentence
import com.pocketcoach.engine.season.plural
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Regression tests for a QA pass over awards, stats, news, the preview show, press conferences, rivalries and
 * exhibitions. One career is played for several seasons (shared by the tests below) and checked as it goes.
 */
class QaHonorsNewsRegressionTest {
    private val pack = DataPackLoader.load()

    /** Everything the multi-season run saw, for the tests to assert on. */
    class Run {
        val problems = mutableListOf<String>()
        var arrowCells = 0
        var arrowMoves = 0
        var heismanCompared = 0
        var pickWeeks = 0
        var seniorDayChecks = 0
        var ringPerSeason = mutableListOf<Int>()
        val legacyCounts = mutableListOf<Int>()
        val newsSeen = LinkedHashSet<String>()
        val textSeen = LinkedHashSet<String>()
        lateinit var career: Career
        fun problem(s: String) { if (problems.size < 40) problems += s }
    }

    companion object {
        const val SEASONS = 4
        val run: Run by lazy { playCareer() }

        private fun playCareer(): Run {
            val r = Run()
            val pack = DataPackLoader.load()
            val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "ohio-state", Role.HC, Difficulty.NO_FIRING, 11)
            r.career = c
            repeat(SEASONS) { si ->
                var guard = 0
                val schoolGameMarks = HashMap<String, Int>()
                while (c.phase != SeasonPhase.REVIEW && guard++ < 60) {
                    val show = News.previewShow(c)
                    // Panel picks as shown on the air this week (showing them publishes them).
                    val shownPicks = HashMap<ScheduledGame, List<String>>()
                    if (show != null) {
                        show.segments.forEach { seg -> seg.lines.forEach { r.textSeen += it.text }; seg.table.forEach { row -> row.forEach { cell -> r.textSeen += cell } } }
                        show.segments.firstOrNull { it.title == "The top 10" }?.let { seg ->
                            if (c.phase == SeasonPhase.REGULAR && c.week >= 2) {
                                r.arrowCells += seg.table.size
                                r.arrowMoves += seg.table.count { it.last() != "–" }
                            }
                        }
                        show.segments.firstOrNull { it.title == "Heisman watch" }?.let { seg ->
                            if (c.phase == SeasonPhase.POSTSEASON && Honors.state(c).announced >= c.season) r.problem("Heisman watch after the award, ${c.season} week ${c.week}")
                            val leader = seg.table.first()[1].substringBeforeLast(",")
                            val awardsTop = Honors.heismanWatch(c, 5).map { it.name }
                            r.heismanCompared++
                            if (leader != awardsTop.firstOrNull()) r.problem("show Heisman leader $leader vs awards screen $awardsTop")
                        }
                        show.segments.firstOrNull { it.title == "The Heisman winner" }?.let { seg ->
                            val winner = Honors.season(c, c.season)!!.awards.first { it.award == Award.HEISMAN }.winner
                            if (!seg.table.first()[1].startsWith(winner.name)) r.problem("show Heisman winner ${seg.table.first()} vs ${winner.name}")
                        }
                        for (g in News.featuredGames(c).filter { !it.played }) {
                            val m = News.matchup(c, g)
                            shownPicks[g] = Analyst.panel.map { News.publishedPick(c, m, it) }
                        }
                    }
                    val before = Analyst.panel.map { a -> c.desk.records[a.name]?.let { it.wins to it.losses } ?: (0 to 0) }
                    // Senior Day: start the senior and check the automatic lineup doesn't bench him again.
                    var seniorDay: Int? = null
                    for (s in c.media.storylines.filter { it.active && it.choices.isNotEmpty() }) {
                        if (s.kind == StoryKind.SENIOR_DAY) { Media.choose(c, s.id, 0); seniorDay = s.playerId }
                    }
                    val holders = c.legacy.series.associate { it.name to it.holder }
                    val weekBefore = c.week
                    val phaseBefore = c.phase
                    val game = c.userGameThisWeek()
                    if (game == null) {
                        if (c.phase == SeasonPhase.POSTSEASON && c.champion != null) break
                        SeasonEngine.endWeek(c)
                    } else {
                        SeasonEngine.prepareForGame(c)
                        seniorDay?.let { pid ->
                            val p = c.roster.first { it.id == pid }
                            r.seniorDayChecks++
                            val starters = WeekPlanner.ordered(c, p.position).take(RosterGen.startersAt(p.position)).map { it.id }
                            // A hurt, suspended or academically ineligible senior can't start, Senior Day or not.
                            if (pid !in starters && p.available) r.problem("Senior Day starter benched by the automatic lineup: ${p.name}")
                        }
                        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
                        sim.simToEnd()
                        SeasonEngine.finishUserGame(c, sim)
                        // School records announced right after a game never go down within a season.
                        Honors.recordWatch(c, weekBefore).forEach { line ->
                            Regex("School record: .*, ([\\d,]+) (.+) in one game\\.").find(line)?.let { mt ->
                                val v = mt.groupValues[1].replace(",", "").toInt()
                                val cat = mt.groupValues[2].removeSuffix("s")
                                val old = schoolGameMarks[cat]
                                if (old != null && v <= old) r.problem("lower school record announced: $line (earlier $old)")
                                schoolGameMarks[cat] = maxOf(old ?: 0, v)
                            }
                        }
                        if (seniorDay != null) {
                            val story = c.media.storylines.last { it.kind == StoryKind.SENIOR_DAY }
                            if (story.chapters.any { "started on Senior Day" in it } && seniorDay !in Media.context(c, game, sim).starters)
                                r.problem("Senior Day story says he started but he didn't")
                        }
                    }
                    // The panel's records grow by exactly the picks that were shown.
                    // (The last regular week rolls straight into title-game week when you're not in one: two weeks graded at once.)
                    if (phaseBefore == SeasonPhase.REGULAR && weekBefore < c.regularWeeks && shownPicks.isNotEmpty()) {
                        r.pickWeeks++
                        val after = Analyst.panel.map { a -> c.desk.records[a.name]?.let { it.wins to it.losses } ?: (0 to 0) }
                        Analyst.panel.forEachIndexed { i, a ->
                            val w = shownPicks.count { (g, p) -> g.played && p[i] == g.winnerId() }
                            val l = shownPicks.count { (g, p) -> g.played && p[i] != g.winnerId() }
                            if (after[i].first - before[i].first != w || after[i].second - before[i].second != l)
                                r.problem("${a.display} graded ${after[i]} vs shown picks +$w/-$l in week $weekBefore")
                        }
                    }
                    // Trophies only change hands in the rivalry game itself.
                    for (g in c.schedule.filter { it.week == weekBefore && it.played && it.label.isNotEmpty() }) {
                        val s = Rivalries.series(c, g.homeId, g.awayId) ?: continue
                        if (s.trophy.isNotEmpty() && s.holder != holders[s.name]) r.problem("${s.trophy} changed hands in the ${g.label}")
                    }
                    c.news.forEach { r.newsSeen += it }
                    c.desk.stories.forEach { r.textSeen += it.headline; r.textSeen += it.body }
                    c.media.storylines.forEach { s -> s.chapters.forEach { r.textSeen += it } }
                }
                // Season stats don't change when the season is reviewed (the real box scores of your games are kept).
                val beforeReview = NationalStats.table(c).team(c.userTeamId).associate { it.key to it.v.toList() }
                SeasonEngine.reviewSeason(c)
                val afterReview = NationalStats.table(c).team(c.userTeamId).associate { it.key to it.v.toList() }
                if (beforeReview != afterReview) r.problem("user stats changed after the review in ${c.season}")
                checkSeasonClose(c, r)
                c.news.forEach { r.newsSeen += it }
                r.legacyCounts += Honors.state(c).legacies.size
                if (si < SEASONS - 1) {
                    SeasonEngine.beginOffseason(c, null)
                    if (NationalStats.table(c).team(c.userTeamId).associate { it.key to it.v.toList() } != afterReview) r.problem("user stats changed in the offseason")
                    while (c.offseasonStep != com.pocketcoach.engine.season.OffseasonStep.NONE) SeasonEngine.advanceOffseason(c)
                    c.news.forEach { r.newsSeen += it }
                }
            }
            return r
        }

        private fun checkSeasonClose(c: Career, r: Run) {
            val st = Honors.state(c)
            val season = c.season
            // One legacy per player, and a career only ends with his senior season or when he leaves the roster.
            st.legacies.groupBy { it.key }.filter { it.value.size > 1 }.keys.take(3).forEach { r.problem("two legacies for $it") }
            for (l in st.legacies.filter { it.done && it.finalSeason == season }) {
                val p = NationalStats.lineup(c, l.teamId)?.players?.firstOrNull { PlayerKeys.of(l.teamId, it) == l.key }
                if (p != null && p.year != ClassYear.SR) r.problem("career closed for ${l.key}, still on the roster as ${p.year}")
            }
            for (l in st.legacies) if (l.lastSeason - l.firstSeason > 4) r.problem("career longer than 5 seasons: ${l.key}")
            for (e in st.ring.filter { it.inducted == season && it.teamId == c.userTeamId && it.pos != "HC" }) {
                // Matched by player key: a new recruit can share a name with an alum (two Owen Sanders).
                val alum = st.legacies.filter { it.teamId == e.teamId && it.name == e.name && it.ringOfHonor }.map { it.key }.toSet()
                if (c.roster.any { PlayerKeys.of(c.userTeamId, it) in alum && it.year != ClassYear.SR }) r.problem("Ring of Honor for ${e.name}, still on your roster")
            }
            r.ringPerSeason += st.ring.count { it.inducted == season && it.pos != "HC" }
            for (h in st.hall) {
                val l = st.legacies.firstOrNull { it.name == h.name && it.teamId == h.teamId && it.hallOfFame }
                if (l != null && h.classOf - l.finalSeason <= st.hallWait) r.problem("Hall of Fame wait broken: ${h.name}")
            }
            // Save stays lean: only this season's game keys, a bounded news feed.
            if (c.legacy.counted.any { !it.startsWith("$season-") }) r.problem("old counted keys kept")
            if (c.news.size > News.MAX_FEED) r.problem("news feed ${c.news.size}")
            // Simulated box scores add up.
            for (row in NationalStats.table(c).rows.values) {
                if (row[Stat.REC] == 0 && (row[Stat.REC_YDS] != 0 || row[Stat.REC_TD] != 0)) r.problem("receiving without catches: ${row.key} ${row.v.toList()}")
                if (row[Stat.REC_TD] > row[Stat.REC]) r.problem("more receiving TDs than catches: ${row.key}")
                if (row[Stat.RUSH_ATT] == 0 && (row[Stat.RUSH_YDS] != 0 || row[Stat.RUSH_TD] != 0)) r.problem("rushing without carries: ${row.key} ${row.v.toList()}")
                if (row[Stat.RUSH_TD] > row[Stat.RUSH_ATT]) r.problem("more rushing TDs than carries: ${row.key}")
                if (row[Stat.PASS_CMP] > row[Stat.PASS_ATT] || row[Stat.PASS_TD] > row[Stat.PASS_CMP]) r.problem("passing doesn't add up: ${row.key}")
            }
        }
    }

    @Test
    fun awardsAndCareersFollowTheRoster() {
        val r = run
        val lines = r.problems.filter { "legac" in it || "career" in it || "Ring" in it || "Hall" in it }
        assertTrue(lines.isEmpty(), lines.joinToString("\n"))
        // School career books start empty, so the Ring of Honor needs real careers, not just the first marks in a new book.
        println("Ring of Honor inductees per season: ${r.ringPerSeason}; legacies kept: ${r.legacyCounts}")
        assertTrue(r.ringPerSeason.first() <= 12, "first-season Ring of Honor class: ${r.ringPerSeason}")
        assertTrue(r.ringPerSeason.sum() <= SEASONS * 20, "Ring of Honor inductees: ${r.ringPerSeason}")
        assertTrue(r.legacyCounts.last() < 2600, "legacies: ${r.legacyCounts}")
    }

    @Test
    fun statsAreConsistentAndStableAfterTheReview() {
        val r = run
        val lines = r.problems.filter { "stats changed" in it || "without" in it || "more " in it || "add up" in it }
        assertTrue(lines.isEmpty(), lines.joinToString("\n"))
        // Quarterbacks throw interceptions like real ones: nobody with a full season of passes goes without one.
        val qbs = NationalStats.table(r.career).rows.values.filter { it[Stat.PASS_ATT] >= 300 }
        val clean = qbs.count { it[Stat.INT_THROWN] == 0 }
        val rate = qbs.sumOf { it[Stat.INT_THROWN] }.toDouble() / qbs.sumOf { it[Stat.PASS_ATT] }
        println("QBs with 300+ attempts: ${qbs.size}, without an interception: $clean, interception rate ${"%.3f".format(rate)}")
        assertTrue(clean * 20 <= qbs.size, "too many interception-free seasons: $clean of ${qbs.size}")
        assertTrue(rate in 0.015..0.035, "interception rate $rate")
    }

    @Test
    fun previewShowMatchesTheAwardsAndTheGrading() {
        val r = run
        val lines = r.problems.filter { "Heisman" in it || "graded" in it || "Senior Day" in it || "changed hands" in it || "school record" in it }
        assertTrue(lines.isEmpty(), lines.joinToString("\n"))
        assertTrue(r.arrowCells > 0 && r.arrowMoves * 4 > r.arrowCells, "poll arrows moved in ${r.arrowMoves} of ${r.arrowCells} cells")
        assertTrue(r.heismanCompared > 10 && r.pickWeeks > 10)
    }

    @Test
    fun theSaveStaysLeanAndLoads() {
        val r = run
        val lines = r.problems.filter { "counted" in it || "feed" in it }
        assertTrue(lines.isEmpty(), lines.joinToString("\n"))
        val text = SaveCodec.encode(r.career)
        val back = SaveCodec.decode(text)
        assertEquals(text, SaveCodec.encode(back))
    }

    @Test
    fun textReadsNaturally() {
        val r = run
        val all = r.newsSeen + r.textSeen
        val bad = listOf(" 1 touchdowns", " 1 catches", " 1 sacks", " 1 tackles", " 1 weeks", "1 national awards", "1 school career records", "Jr..", " a upgrade", " a renovation", ".0-point", "(Clemson, SC)", "(Lincoln, NE)")
        val found = all.filter { t -> bad.any { it in t } || Regex("^1 sacks|: 1 sacks").containsMatchIn(t) }
        assertTrue(found.isEmpty(), found.take(10).joinToString("\n"))
        // The national book ignores trivial marks in categories without an official record.
        val trivial = r.newsSeen.filter { Regex("National record: .*, [1-4] sacks? in one game").containsMatchIn(it) || Regex("National record: .*, 1?\\d tackles? in one game").containsMatchIn(it) }
        assertTrue(trivial.isEmpty(), trivial.joinToString("\n"))
        val sackFloor = Honors.toBeat(r.career, RecordMark.FBS, RecordScope.GAME, Stat.SACKS)
        assertTrue(sackFloor >= 5, "game sacks to beat: $sackFloor")
        assertTrue(Honors.book(r.career, RecordMark.FBS, RecordScope.CAREER).none { it.holder.isBlank() }, "floors are never shown as records")
    }

    // ---------- small, direct checks ----------

    @Test
    fun countsReadNaturally() {
        assertEquals("1 touchdown", plural(1, "touchdown"))
        assertEquals("3 catches", plural(3, "catch", "catches"))
        assertEquals("1,204 yards", plural(1204, "yard"))
        assertEquals("1 sack", Stat.SACKS.amount(1))
        assertEquals("Start with Ray Davis Jr.", endSentence("Start with Ray Davis Jr."))
        assertEquals("Memorial Stadium", News.venueName("Memorial Stadium (Clemson, SC)"))
        val g = ScheduledGame(3, "a", "b", false)
        assertEquals("3.5", com.pocketcoach.engine.season.Matchup(g, "a", "b", 0.6, 27, 24, 3.4).lineText)
        assertEquals("7", com.pocketcoach.engine.season.Matchup(g, "a", "b", 0.7, 30, 23, 7.1).lineText)
    }

    @Test
    fun dailyStreakCountsEachDayOnce() {
        val s = ExhibitionSave()
        Exhibition.recordDaily(s, 100, true)
        Exhibition.recordDaily(s, 101, true)
        assertEquals(2, s.dailyStreak)
        // Clock set back a day, then forward again: neither counts.
        Exhibition.recordDaily(s, 100, true)
        Exhibition.recordDaily(s, 101, true)
        assertEquals(2, s.dailyStreak)
        assertEquals(101, s.dailyLastDay)
        Exhibition.recordDaily(s, 102, true)
        assertEquals(3, s.dailyStreak)
    }

    @Test
    fun historicSituationIsGrammatical() {
        for (g in Historic.games) {
            val t = Historic.situationText(g, pack)
            assertTrue(" have the ball" !in t || t.contains("You have the ball"), t)
        }
    }

    @Test
    fun clinicDisguiseRateMatchesTheGame() {
        // AiCoach.disguise: 8% + 22% of the coordinator's rating; coordinators rate 30-95, so about 15% to 29%.
        val text = ClinicLessons.all.first { it.id == "read_disguise" }.pages.flatMap { it.body }.joinToString(" ")
        assertTrue("1 snap in 7" in text && "1 in 10" !in text, text)
    }

    @Test
    fun everyKnownTrophyHasAHolder() {
        val riv = DataPackLoader.rivalries()!!
        val holes = riv.rivalries.filter { it.known && it.trophy.isNotEmpty() && it.lastWinner.isEmpty() }.map { it.name }
        assertTrue(holes.isEmpty(), "no holder: $holes")
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "iowa", Role.HC, Difficulty.NO_FIRING, 3)
        assertEquals("iowa", Rivalries.series(c, "iowa", "wisconsin")!!.holder)
    }

    @Test
    fun trophiesStayPutInRematches() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "iowa", Role.HC, Difficulty.NO_FIRING, 3)
        val s = Rivalries.series(c, "iowa", "wisconsin")!!
        val wins = s.winsFor("wisconsin")
        // Wisconsin beats Iowa in a title-game rematch: the series counts it, the trophy stays with Iowa.
        val rematch = ScheduledGame(c.confChampWeek, "iowa", "wisconsin", false, "Big Ten Championship", neutral = true, homeScore = 17, awayScore = 20)
        c.schedule += rematch
        Rivalries.recordGame(c, rematch)
        assertEquals("iowa", s.holder)
        assertEquals(wins + 1, s.winsFor("wisconsin"))
        // Two wins in one season (regular season and the rematch) make a streak that started that season.
        val regular = ScheduledGame(c.confChampWeek - 2, "wisconsin", "iowa", true, homeScore = 24, awayScore = 10)
        c.schedule += regular
        Rivalries.recordGame(c, regular)
        assertEquals("wisconsin", s.holder)
        assertTrue(s.streak == 2 && s.streakTeam == "wisconsin")
    }

    @Test
    fun hotSeatSegmentNeedsABadRecord() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NO_FIRING, 4)
        c.hotSeat = 85
        c.userSeason.wins = 8
        c.userSeason.losses = 1
        val show = News.previewShow(c) ?: return
        val hot = show.segments.firstOrNull { it.title == "The hot seat" }
        assertTrue(hot == null || hot.lines.none { c.userTeam.school in it.text }, hot?.lines?.joinToString { it.text })
    }

    @Test
    fun hallOfFameOnlyCallsYourOwnPlayersYours() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "ohio-state", Role.HC, Difficulty.NO_FIRING, 9)
        val s = c.season
        // A star from this school who finished long before you arrived.
        Honors.state(c).legacies += com.pocketcoach.engine.season.Legacy(
            "ohio-state|Old Star|QB", com.pocketcoach.engine.model.Position.QB, s - 8, s - 5, ClassYear.SR,
            honors = mutableListOf("${s - 6} Heisman Trophy"), heismans = 1, allAmericaFirst = 2, allAmerica = 2, nationalAwards = 2,
            done = true, finalSeason = s - 5,
        )
        Honors.state(c).announced = s // (no games played in this test, so skip the awards show)
        Honors.closeSeason(c)
        assertTrue(Honors.state(c).hall.any { it.name == "Old Star" })
        assertTrue(c.news.none { "Old Star" in it && "played for you" in it }, c.news.filter { "Old Star" in it }.joinToString())
        assertTrue(c.news.any { "Hall of Fame class" in it && "Old Star" in it })
    }

    @Test
    fun bulletinBoardMaterialAfterAByeFiresUpTheNextOpponent() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NO_FIRING, 4)
        val userWeeks = c.schedule.filter { it.involves(c.userTeamId) }.map { it.week }.toSet()
        val bye = (1..c.regularWeeks).firstOrNull { it !in userWeeks && it + 1 in userWeeks } ?: return
        c.week = bye
        c.media.press = PressConference("test", listOf(PressQuestion("r", "q", listOf(PressAnswer("We're going to beat them", "", firesUpOpponent = true)))))
        Media.answer(c, 0, 0)
        assertEquals(c.season * 100 + bye + 1, c.media.firedUpGame)
        assertNotEquals(true, Media.opponentFiredUp(c))
        c.week = bye + 1
        assertTrue(Media.opponentFiredUp(c))
    }
}
