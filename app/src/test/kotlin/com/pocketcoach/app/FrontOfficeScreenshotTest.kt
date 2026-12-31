package com.pocketcoach.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.pocketcoach.app.ui.CoachingTreeContent
import com.pocketcoach.app.ui.DepthChartContent
import com.pocketcoach.app.ui.Fo
import com.pocketcoach.app.ui.HubActions
import com.pocketcoach.app.ui.HubShell
import com.pocketcoach.app.ui.LocalAccent
import com.pocketcoach.app.ui.LocalStudio
import com.pocketcoach.app.ui.Panel
import com.pocketcoach.app.ui.PocketCoachTheme
import com.pocketcoach.app.ui.RankingsTab
import com.pocketcoach.app.ui.ScheduleTab
import com.pocketcoach.app.ui.SummerContent
import com.pocketcoach.app.ui.TrendChart
import com.pocketcoach.app.ui.WeekTab
import com.pocketcoach.app.ui.AppTheme
import com.pocketcoach.app.ui.HeadsetIcon
import com.pocketcoach.engine.model.TeamTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Recruiting
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.WeekPlanner
import com.pocketcoach.engine.season.CoachingTree
import com.pocketcoach.engine.season.Staff
import com.pocketcoach.app.ui.BowlPrepContent
import org.junit.Rule
import org.junit.Test

/** Renders the Front Office screens (off the field) from a real Texas career so the look can be checked without a phone. */
class FrontOfficeScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6_PRO.copy(softButtons = false))

    private val act = HubActions(go = {}, update = {}, advanceWeek = {})

    /** Texas head coach, a few weeks in, with the starting quarterback's backup hurt and a recruiting board going. */
    private fun career(team: String = "texas"): Career {
        val c = SeasonEngine.newCareer(DataPackLoader.load(), CareerMode.PICK_ANY, team, Role.HC, Difficulty.NORMAL, 42)
        val st = Recruiting.state(c)
        if (st.board.isEmpty()) Recruiting.staffWork(c, st)
        repeat(4) { Recruiting.weekly(c) }
        var guard = 0
        while (c.userGameThisWeek() == null && guard++ < 5) SeasonEngine.endWeek(c)
        WeekPlanner.staffPractice(c)
        // A hurt starter on the line shows the depth chart warning and the comparison panel.
        WeekPlanner.ordered(c, Position.OL).firstOrNull()?.let { hurt ->
            val i = c.roster.indexOfFirst { it.id == hurt.id }
            c.roster[i] = hurt.copy(injuryWeeks = 2)
        }
        return c
    }

    @Composable
    private fun Studio(c: Career, content: @Composable () -> Unit) {
        AppTheme.use(TeamTheme.of(c.userTeam))
        PocketCoachTheme {
            CompositionLocalProvider(LocalStudio provides true, LocalAccent provides Fo.Accent) {
                Box(Modifier.fillMaxSize().background(Fo.Navy)) { content() }
            }
        }
    }

    /** Spring position battles before and after the spring game (Alabama, staff-run game). */
    @Test
    fun springBattles() {
        val c = SeasonEngine.newCareer(DataPackLoader.load(), CareerMode.PICK_ANY, "alabama", Role.HC, Difficulty.NORMAL, 1)
        c.phase = com.pocketcoach.engine.season.SeasonPhase.OFFSEASON
        c.offseasonStep = com.pocketcoach.engine.season.OffseasonStep.SPRING
        val s = com.pocketcoach.engine.season.SpringGame.state(c)
        val before = s.battles.map { it.copy() }
        com.pocketcoach.engine.season.SpringGame.simByStaff(c)
        paparazzi.snapshot {
            Studio(c) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    com.pocketcoach.app.ui.SpringBattlesCard(c, before, decided = false)
                    com.pocketcoach.app.ui.SpringBattlesCard(c, s.battles, decided = true)
                }
            }
        }
    }

    /** The pregame uniform picker: your sets (any that clash with the home team dimmed) and the set the staff lay out. */
    @Test
    fun pregameUniforms() {
        val c = career()
        val g = c.userGameThisWeek() ?: return
        val opts = com.pocketcoach.engine.season.UniformDay.options(c, g)
        val mine = com.pocketcoach.engine.season.UniformDay.defaultPick(c, g)
        val sel = opts.indexOfFirst { it.uniform.id == mine.id }.coerceAtLeast(0)
        paparazzi.snapshot {
            Studio(c) {
                Column(Modifier.padding(16.dp)) {
                    com.pocketcoach.app.ui.SectionLabel("Uniforms")
                    com.pocketcoach.app.ui.UniformPicker(opts, sel) {}
                    com.pocketcoach.app.ui.UniformLine(c.userTeam.school, mine)
                }
            }
        }
    }

    @Test
    fun weekHub() {
        val c = career()
        paparazzi.snapshot { Studio(c) { HubShell(c, HubTab.WEEK, act, 0) { WeekTab(c, act, 0) } } }
    }

    /** Bowl week: two draft prospects deciding, one sitting out, practice plan not picked yet. */
    @Test
    fun bowlPrep() {
        val c = career()
        val prospects = c.roster.filter { it.year == com.pocketcoach.engine.model.ClassYear.SR || it.year == com.pocketcoach.engine.model.ClassYear.JR }
            .sortedByDescending { it.overall }.take(3)
        val st = com.pocketcoach.engine.season.BowlState(c.season, "Citrus Bowl", false)
        prospects.forEachIndexed { i, p ->
            st.cases += com.pocketcoach.engine.season.OptOutCase(p.id, p.name, p.position, p.year, i + 1, listOf(78, 45, 20)[i],
                status = if (i == 2) com.pocketcoach.engine.season.OptOutStatus.OPTED_OUT else com.pocketcoach.engine.season.OptOutStatus.CONSIDERING)
        }
        c.userGameThisWeek()?.let { g -> st.cpuNotes[g.opponentOf(c.userTeamId)] = mutableListOf("WR Sample Player (projected 1st round)") }
        c.bowl = st
        paparazzi.snapshot { Studio(c) { BowlPrepContent(c, act) } }
    }

    /** Summer conditioning, with the offensive line pushed on strength work. */
    @Test
    fun summerConditioning() {
        val c = career()
        com.pocketcoach.engine.season.Conditioning.setChoice(c, com.pocketcoach.engine.model.PositionGroup.OL,
            com.pocketcoach.engine.season.SummerChoice(com.pocketcoach.engine.season.SummerFocus.STRENGTH, com.pocketcoach.engine.season.SummerLoad.PUSH))
        paparazzi.snapshot { Studio(c) { Column(Modifier.fillMaxSize()) { SummerContent(c, 0, {}, {}) } } }
    }

    /** The fan pulse screen after a few weeks of games. */
    @Test
    fun fanPulse() {
        val c = career()
        repeat(4) {
            if (c.userGameThisWeek() == null) SeasonEngine.endWeek(c) else {
                SeasonEngine.prepareForGame(c)
                val sim = com.pocketcoach.engine.sim.GameSim(SeasonEngine.gameSetup(c, com.pocketcoach.engine.sim.PlayMode.QUICK_SIM, true, false))
                sim.simToEnd()
                SeasonEngine.finishUserGame(c, sim)
            }
        }
        paparazzi.snapshot { Studio(c) { com.pocketcoach.app.ui.FanPulseContent(c) } }
    }

    @Test
    fun depthChart() {
        val c = career()
        paparazzi.snapshot { Studio(c) { DepthChartContent(c, act, Position.OL) } }
    }

    /** The offseason calendar strip at its first and last step: every word must fit. */
    @Test
    fun offseasonSteps() {
        val c = SeasonEngine.newCareer(DataPackLoader.load(), CareerMode.PICK_ANY, "ohio-state", Role.HC, Difficulty.NORMAL, 5L)
        paparazzi.snapshot { Studio(c) { androidx.compose.foundation.layout.Column {
            com.pocketcoach.app.ui.OffseasonSteps(com.pocketcoach.engine.season.OffseasonStep.PORTAL)
            com.pocketcoach.app.ui.OffseasonSteps(com.pocketcoach.engine.season.OffseasonStep.SUMMER)
        } } }
    }

    /** Conferences: James Madison's real move to the American waiting, with Accept / Veto. */
    @Test
    fun conferences() {
        val c = SeasonEngine.newCareer(DataPackLoader.load(), CareerMode.PICK_ANY, "james-madison", Role.HC, Difficulty.NORMAL, 42)
        paparazzi.snapshot { Studio(c) { com.pocketcoach.app.ui.ConferencesContent(c, onBack = {}, update = {}) } }
    }

    /** A coaching tree after twelve seasons: former coordinators, the head coaches they became and their own branches. */
    @Test
    fun coachingTree() {
        val c = career()
        repeat(5) { Staff.coach(c, Role.OC)?.let { Staff.fire(c, it) }; Staff.coach(c, Role.DC)?.let { Staff.fire(c, it) }; Staff.ensureStaff(c) }
        repeat(12) { y ->
            c.teams.forEach { it.wins = (it.id.hashCode() + y * 7).mod(13); it.losses = 12 - it.wins }
            CoachingTree.endOfSeason(c)
            c.season++
        }
        paparazzi.snapshot { Studio(c) { CoachingTreeContent(c) {} } }
    }

    @Test
    fun schedule() {
        val c = career()
        paparazzi.snapshot { Studio(c) { HubShell(c, HubTab.SCHEDULE, act, 0) { ScheduleTab(c, act) } } }
    }

    @Test
    fun rankings() {
        val c = career()
        paparazzi.snapshot { Studio(c) { HubShell(c, HubTab.RANKINGS, act, 0) { RankingsTab(c, act) } } }
    }

    @Test
    fun recruitTrend() {
        val c = career()
        val st = Recruiting.state(c)
        val p = st.prospects.first { it.id in st.board }
        paparazzi.snapshot {
            Studio(c) {
                Column(Modifier.padding(16.dp)) {
                    Panel("Interest · ${p.name}") {
                        Box(Modifier.padding(12.dp)) { TrendChart(listOf(Fo.Them to p.trendTop, LocalAccent.current to p.trendYou)) }
                    }
                }
            }
        }
    }

    @Test
    fun coachProfile() {
        // A finished season and part of the next, so every table has rows.
        val c = SeasonEngine.newCareer(DataPackLoader.load(), CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NO_FIRING, 42)
        fun play(stopAtWeek: Int) {
            var guard = 0
            while (c.phase != com.pocketcoach.engine.season.SeasonPhase.REVIEW && c.week < stopAtWeek && guard++ < 60) {
                if (c.userGameThisWeek() == null) {
                    if (c.phase == com.pocketcoach.engine.season.SeasonPhase.POSTSEASON && c.champion != null) break
                    SeasonEngine.endWeek(c); continue
                }
                SeasonEngine.prepareForGame(c)
                val sim = com.pocketcoach.engine.sim.GameSim(SeasonEngine.gameSetup(c, com.pocketcoach.engine.sim.PlayMode.QUICK_SIM, true, true))
                sim.simToEnd()
                SeasonEngine.finishUserGame(c, sim)
            }
        }
        play(99)
        SeasonEngine.reviewSeason(c)
        SeasonEngine.runOffseason(c, null)
        play(6)
        com.pocketcoach.app.ui.ProfileTab.entries.forEach { t ->
            paparazzi.snapshot(t.name.lowercase()) { Studio(c) { com.pocketcoach.app.ui.CoachProfileContent(c, t) {} } }
        }
    }

    /** The school theme on a navy-and-maize, a crimson-and-white and a pale-gold school. */
    @Test
    fun themedWeekHubs() {
        listOf("michigan", "alabama", "purdue").forEach { id ->
            val c = career(id)
            paparazzi.snapshot(id) { Studio(c) { HubShell(c, HubTab.WEEK, act, 0) { WeekTab(c, act, 0) } } }
        }
    }

    /** A finished season's yearbook page (Georgia, quick-simmed). */
    @Test
    fun yearbookPage() {
        val c = SeasonEngine.newCareer(DataPackLoader.load(), CareerMode.PICK_ANY, "georgia", Role.HC, Difficulty.NO_FIRING, 21)
        var guard = 0
        while (c.phase != com.pocketcoach.engine.season.SeasonPhase.REVIEW && guard++ < 40) {
            if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); continue }
            SeasonEngine.prepareForGame(c)
            val sim = com.pocketcoach.engine.sim.GameSim(SeasonEngine.gameSetup(c, com.pocketcoach.engine.sim.PlayMode.QUICK_SIM, true, true))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
        SeasonEngine.reviewSeason(c)
        val page = com.pocketcoach.engine.season.Scrapbook.page(c, c.season)!!
        paparazzi.snapshot {
            Studio(c) {
                Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(14.dp)) {
                    com.pocketcoach.app.ui.YearbookPageBody(c, page) {}
                }
            }
        }
    }

    /** The home screen widget's picture in both looks, from a real career, plus the real widget layout file. */
    @Test
    fun homeWidget() {
        val c = career("georgia")
        val w = com.pocketcoach.engine.season.HomeWidget.career(c)
        val save = com.pocketcoach.engine.exhibition.ExhibitionSave()
        com.pocketcoach.engine.exhibition.Exhibition.recordDaily(save, 20_000, true)
        com.pocketcoach.engine.exhibition.Exhibition.recordDaily(save, 20_001, true)
        val daily = com.pocketcoach.engine.season.HomeWidget.standalone(save, 20_001)
        val all = com.pocketcoach.engine.season.WidgetStat.entries
        paparazzi.snapshot("looks") {
            AppTheme.use(TeamTheme.DEFAULT_MENU.colors)
            PocketCoachTheme {
                CompositionLocalProvider(LocalStudio provides true, LocalAccent provides Fo.Accent) {
                    Column(Modifier.fillMaxSize().background(Fo.Navy).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        com.pocketcoach.app.ui.WidgetPreview(w, daily, com.pocketcoach.app.widget.WidgetSetup())
                        com.pocketcoach.app.ui.WidgetPreview(w, daily, com.pocketcoach.app.widget.WidgetSetup(stats = all.take(5), schoolColors = true))
                        com.pocketcoach.app.ui.WidgetPreview(w, daily, com.pocketcoach.app.widget.WidgetSetup(stats = all.drop(5).take(5)))
                    }
                }
            }
        }
        val view = paparazzi.inflate<android.view.View>(R.layout.widget_home)
        paparazzi.snapshot(view, "layout")
    }

    /** The coach-headset launcher icon in a spread of school colors. */
    @OptIn(ExperimentalLayoutApi::class)
    @Test
    fun appIcons() {
        val teams = DataPackLoader.load().teams.sortedByDescending { it.overall }.take(30)
        paparazzi.snapshot {
            Studio(career()) {
                FlowRow(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    HeadsetIcon(TeamTheme.DEFAULT_MENU.colors, 64.dp)
                    teams.forEach { HeadsetIcon(TeamTheme.of(it), 64.dp) }
                }
            }
        }
    }

    /** The no-school menu look (metallic black and gold): top bar with its main button, the stripe, a main button and the default icon. */
    @Test
    fun menuLook() {
        paparazzi.snapshot {
            AppTheme.use(TeamTheme.DEFAULT_MENU.colors)
            PocketCoachTheme {
                CompositionLocalProvider(LocalStudio provides true, LocalAccent provides Fo.Accent) {
                    Column(Modifier.fillMaxSize().background(Fo.Navy)) {
                        com.pocketcoach.app.ui.FoTopBar(title = "Exhibition", subtitle = "Pick any two teams", onBack = {}, action = "Kick off", onAction = {})
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            com.pocketcoach.app.ui.BigButton("Start career", Modifier.fillMaxWidth(), gold = true) {}
                            HeadsetIcon(TeamTheme.DEFAULT_MENU.colors, 120.dp)
                        }
                    }
                }
            }
        }
    }
}
