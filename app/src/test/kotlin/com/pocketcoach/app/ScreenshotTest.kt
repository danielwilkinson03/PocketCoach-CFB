package com.pocketcoach.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.pocketcoach.app.ui.AdviceLine
import com.pocketcoach.app.ui.CallGrid
import com.pocketcoach.app.ui.Dot
import com.pocketcoach.app.ui.FieldView
import com.pocketcoach.app.ui.MiniChip
import com.pocketcoach.app.ui.Pc
import com.pocketcoach.app.ui.PocketCoachTheme
import com.pocketcoach.app.ui.ReadLine
import com.pocketcoach.app.ui.ScoreBar
import com.pocketcoach.app.ui.teamColor
import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.Aim
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.OffConcept
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.Pt
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import com.pocketcoach.engine.sim.Tempo
import org.junit.Rule
import org.junit.Test

/**
 * Renders the game-day screen pieces on the build server so their look can be checked without a phone.
 * Images land in app/src/test/snapshots/images/ (CI pushes them to the ci-screenshots branch).
 */
class ScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6_PRO.copy(softButtons = false))

    private fun newGame(): GameSim {
        val pack = DataPackLoader.load()
        val home = TeamFactory.aiTeam(pack.teams.first { it.id == "alabama" }, 1L, 2026, idBase = 100_000)
        val away = TeamFactory.aiTeam(pack.teams.first { it.id == "tennessee" }, 1L, 2026, idBase = 200_000)
        val g = GameSim(GameSetup(home, away, TeamSide.AWAY, true, false, false, PlayMode.FULL, 11L))
        // Get to the first offensive snap for the away team.
        var guard = 0
        while (g.pending() !is Pending.OffenseCall && guard++ < 50) g.simNext()
        return g
    }

    @Test
    fun playCallScreen() {
        val g = newGame()
        val p = g.pending() as Pending.OffenseCall
        paparazzi.snapshot {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy)) {
                    ScoreBar(g, g.clock, 32, onPause = {})
                    Box(Modifier.fillMaxWidth().weight(1f).padding(8.dp).clip(RoundedCornerShape(10.dp))) {
                        FieldView(
                            p.picture.map { Dot(it.first, it.second, it.third) }, Pt(0f, -0.7f), g.ballOn, g.distance.toFloat(),
                            teamColor(g.offenseTeam.info.primaryColor), teamColor(g.defenseTeam.info.primaryColor), g.offenseTeam.info.abbr, g.defenseTeam.info.abbr,
                        )
                    }
                    Column(Modifier.padding(10.dp)) {
                        p.advice?.let { AdviceLine("HC", it) }
                        ReadLine(p.look.describe().joinToString(" · ")) {}
                        Row(Modifier.padding(vertical = 4.dp)) {
                            Aim.entries.forEach { a -> MiniChip("Aim ${a.label}", a == Aim.LEFT, Modifier.weight(1f)) {} }
                        }
                        Row(Modifier.padding(bottom = 4.dp)) {
                            Tempo.entries.forEach { t -> MiniChip(t.label, t == Tempo.NORMAL, Modifier.weight(1f)) {} }
                        }
                        CallGrid(OffConcept.entries.map { it.label }, "More") {}
                    }
                }
            }
        }
    }

    @Test
    fun playInMotion() {
        val g = newGame()
        val o = g.submitOffense(OffConcept.MEDIUM_PASS, Aim.RIGHT, Tempo.NORMAL, 10)
        val a = o.anim ?: return
        for (frac in listOf(0.0f, 0.4f, 0.75f, 1.0f)) {
            val i = ((a.frameCount - 1) * frac).toInt()
            paparazzi.snapshot(name = "frame_${(frac * 100).toInt()}") {
                PocketCoachTheme {
                    Box(Modifier.fillMaxSize().background(Pc.Navy).padding(8.dp)) {
                        FieldView(
                            a.tracks.map { Dot(it.label, it.offense, it.points[i], it.highlight) }, a.ball[i], o.ballOnBefore, a.firstDownY,
                            teamColor(g.setup.away.info.primaryColor), teamColor(g.setup.home.info.primaryColor), g.setup.away.info.abbr, g.setup.home.info.abbr,
                        )
                    }
                }
            }
        }
    }
}
