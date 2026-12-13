package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Honors
import com.pocketcoach.engine.season.LeagueStats
import com.pocketcoach.engine.season.NationalStats
import com.pocketcoach.engine.season.RecordMark
import com.pocketcoach.engine.season.RecordScope
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.Stat
import com.pocketcoach.engine.season.TeamColumn
import com.pocketcoach.engine.season.TeamStat
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** League stats by conference and the conference record books. */
class LeagueStatsTest {
    private val pack = DataPackLoader.load()

    private fun playSeason(c: Career) {
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 40) {
            if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); continue }
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
        SeasonEngine.reviewSeason(c)
    }

    @Test
    fun leadersAndTeamTablesFilterByConferenceAndConferenceBooksFill() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "georgia", Role.HC, Difficulty.NO_FIRING, 41)
        playSeason(c)
        val confs = LeagueStats.conferences(c)
        assertEquals(c.userTeam.conference, confs.first())
        assertTrue(confs.size >= 10, "conferences $confs")

        val sec = c.userTeam.conference
        val all = LeagueStats.playerLeaders(c, Stat.RUSH_YDS, null)
        val inSec = LeagueStats.playerLeaders(c, Stat.RUSH_YDS, sec)
        assertEquals(25, all.size)
        assertTrue(inSec.isNotEmpty() && inSec.all { c.info(it.teamId).conference == sec })
        assertTrue(inSec.zipWithNext().all { (a, b) -> a[Stat.RUSH_YDS] >= b[Stat.RUSH_YDS] })

        // Every FBS team has a full line, and team yards look like real FBS (about 300 to 500 a game).
        val teams = LeagueStats.teams(c, TeamColumn.YARDS, null)
        assertEquals(c.teams.size, teams.size)
        teams.forEach { t ->
            val tot = t.totals!!
            assertEquals(t.games, tot.games, c.info(t.teamId).school)
            assertTrue(t.value(TeamColumn.YARDS) in 220.0..620.0, "${c.info(t.teamId).school} ${t.value(TeamColumn.YARDS)}")
        }
        assertTrue(teams.zipWithNext().all { (a, b) -> a.value(TeamColumn.YARDS) >= b.value(TeamColumn.YARDS) })
        val defense = LeagueStats.teams(c, TeamColumn.POINTS_ALLOWED, sec)
        assertTrue(defense.all { it.conference == sec })
        assertTrue(defense.zipWithNext().all { (a, b) -> a.value(TeamColumn.POINTS_ALLOWED) <= b.value(TeamColumn.POINTS_ALLOWED) })
        // Across the league, interceptions made and thrown balance in FBS-vs-FBS games: only games against FCS teams
        // (about one a team) leave anything over, either way.
        val margin = teams.sumOf { it.value(TeamColumn.TURNOVERS) }
        assertTrue(kotlin.math.abs(margin) <= teams.size, "league INT margin $margin")
        println("Yards leader ${c.info(teams.first().teamId).school} ${teams.first().shown(TeamColumn.YARDS)}, user ${teams.first { it.teamId == c.userTeamId }.shown(TeamColumn.YARDS)}")

        // The conference book: every mark belongs to a member school and is the best of its schools' books.
        val book = RecordMark.conference(sec)
        val lines = Honors.book(c, book, RecordScope.SEASON)
        assertTrue(lines.any { it.label == TeamStat.WINS.label }, lines.joinToString { it.label })
        val st = Honors.state(c)
        val confMarks = st.records.filter { it.book == book }
        assertTrue(confMarks.isNotEmpty())
        confMarks.forEach { m ->
            assertEquals(sec, c.info(m.holderTeam).conference)
            val best = st.records.filter { it.book in confMarks.map { x -> x.holderTeam } || c.info(it.book).conference == sec }
                .filter { it.book != book && it.book != RecordMark.FBS && it.scope == m.scope && it.stat == m.stat && it.teamStat == m.teamStat }
                .maxOfOrNull { it.value } ?: 0
            assertTrue(m.value >= best, "${m.stat ?: m.teamStat} ${m.value} vs school best $best")
        }
        assertEquals(sec, Honors.bookName(c, book))
        assertTrue(Honors.conferenceBooks(c).none { it == "Independent" })
    }

    @Test
    fun oldSavesGetConferenceBooksFromTheirSchoolBooks() {
        val text = javaClass.getResource("/saves/v48-offseason-hc.json")!!.readText()
        val c = SaveCodec.decode(text)
        val st = Honors.state(c)
        assertTrue(st.confBooks)
        val school = st.records.filter { it.book != RecordMark.FBS && !RecordMark.isConference(it.book) }
        if (school.isNotEmpty()) assertTrue(st.records.any { RecordMark.isConference(it.book) }, "conference books seeded")
        // The flag is saved, so a second load doesn't change anything.
        val again = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(st.records.size, Honors.state(again).records.size)
        // Stats pages work on an old save too.
        LeagueStats.teams(c, TeamColumn.WIN_PCT, null)
        NationalStats.table(c)
    }
}
