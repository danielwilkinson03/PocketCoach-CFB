package com.pocketcoach.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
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
import com.pocketcoach.app.ui.TrendChart
import com.pocketcoach.app.ui.WeekTab
import com.pocketcoach.app.ui.accentFor
import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Recruiting
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.WeekPlanner
import org.junit.Rule
import org.junit.Test

/** Renders the Front Office screens (off the field) from a real Texas career so the look can be checked without a phone. */
class FrontOfficeScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6_PRO.copy(softButtons = false))

    private val act = HubActions(go = {}, update = {}, advanceWeek = {})

    /** Texas head coach, a few weeks in, with the starting quarterback's backup hurt and a recruiting board going. */
    private fun career(): Career {
        val c = SeasonEngine.newCareer(DataPackLoader.load(), CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, 42)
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
        PocketCoachTheme {
            CompositionLocalProvider(LocalStudio provides true, LocalAccent provides accentFor(c.userTeam.primaryColor)) {
                Box(Modifier.fillMaxSize().background(Fo.Navy)) { content() }
            }
        }
    }

    @Test
    fun weekHub() {
        val c = career()
        paparazzi.snapshot { Studio(c) { HubShell(c, HubTab.WEEK, act, 0) { WeekTab(c, act, 0) } } }
    }

    @Test
    fun depthChart() {
        val c = career()
        paparazzi.snapshot { Studio(c) { DepthChartContent(c, act, Position.OL) } }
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
}
