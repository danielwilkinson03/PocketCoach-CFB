package com.pocketcoach.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.pocketcoach.app.ui.A11y
import com.pocketcoach.app.ui.DefensePicker
import com.pocketcoach.app.ui.Meter
import com.pocketcoach.app.ui.OffensePicker
import com.pocketcoach.app.ui.Pc
import com.pocketcoach.app.ui.PcType
import com.pocketcoach.app.ui.PocketCoachTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test

/** Colorblind-safe play art and the largest text size, rendered so they can be checked without a phone. */
class AccessibilityScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6_PRO.copy(softButtons = false))

    @After
    fun reset() {
        A11y.colorblind = false
        A11y.textScale = 1f
    }

    @Test
    fun colorblindOffenseArt() {
        A11y.colorblind = true
        paparazzi.snapshot {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy).padding(10.dp)) {
                    OffensePicker(nearGoal = false, startConcept = "QUICK_PASS") { _, _, _ -> }
                    androidx.compose.material3.Text("Good result", style = PcType.bodyStrong.copy(color = Pc.Good))
                    androidx.compose.material3.Text("Bad result", style = PcType.bodyStrong.copy(color = Pc.Bad))
                    Meter(40, color = Pc.Good)
                }
            }
        }
    }

    @Test
    fun colorblindDefenseArt() {
        A11y.colorblind = true
        paparazzi.snapshot {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy).padding(10.dp)) {
                    DefensePicker(goalLine = false, startCategory = "BASE_ZONE") { _, _ -> }
                }
            }
        }
    }

    @Test
    fun largestTextPlayCall() {
        A11y.textScale = 1.3f
        paparazzi.snapshot {
            PocketCoachTheme {
                Column(Modifier.fillMaxSize().background(Pc.Navy).padding(10.dp)) {
                    OffensePicker(nearGoal = false) { _, _, _ -> }
                    OffensePicker(nearGoal = false, startConcept = "INSIDE_RUN") { _, _, _ -> }
                }
            }
        }
    }

    /** The in-game depth chart at the largest text size, as a head coach (both sides plus kickers), with the offense resting. */
    @Test
    fun largestTextGameDepthChart() {
        A11y.textScale = 1.3f
        val pack = com.pocketcoach.engine.data.DataPackLoader.load()
        val home = com.pocketcoach.engine.sim.TeamFactory.aiTeam(pack.teams.first { it.id == "alabama" }, 1L, 2026, idBase = 100_000)
        val away = com.pocketcoach.engine.sim.TeamFactory.aiTeam(pack.teams.first { it.id == "tennessee" }, 1L, 2026, idBase = 200_000)
        val g = com.pocketcoach.engine.sim.GameSim(
            com.pocketcoach.engine.sim.GameSetup(home, away, com.pocketcoach.engine.sim.TeamSide.HOME, true, true, true, com.pocketcoach.engine.sim.PlayMode.FULL, 11L),
        )
        g.setSubs(com.pocketcoach.engine.model.Side.OFFENSE, com.pocketcoach.engine.sim.SubMode.BACKUPS)
        paparazzi.snapshot {
            PocketCoachTheme {
                com.pocketcoach.app.ui.GameDepthOverlay(g, onChanged = {}, onClose = {})
            }
        }
    }
}
