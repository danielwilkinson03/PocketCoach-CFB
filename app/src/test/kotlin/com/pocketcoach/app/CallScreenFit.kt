package com.pocketcoach.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import com.pocketcoach.app.ui.A11y
import com.pocketcoach.app.ui.AdviceLine
import com.pocketcoach.app.ui.CALL_PANEL_TEXT_CAP
import com.pocketcoach.app.ui.CallPanelColumn
import com.pocketcoach.app.ui.CapTextScale
import com.pocketcoach.app.ui.ClockActions
import com.pocketcoach.app.ui.DefenseCallPanel
import com.pocketcoach.app.ui.DefenseLineUpPanel
import com.pocketcoach.app.ui.Dot
import com.pocketcoach.app.ui.FieldView
import com.pocketcoach.app.ui.FitBody
import com.pocketcoach.app.ui.PlayGroup
import com.pocketcoach.app.ui.FourthDownPanel
import com.pocketcoach.app.ui.KickoffPanel
import com.pocketcoach.app.ui.LocalFitReport
import com.pocketcoach.app.ui.OffenseCallPanel
import com.pocketcoach.app.ui.OffenseLineUpPanel
import com.pocketcoach.app.ui.Pc
import com.pocketcoach.app.ui.PcType
import com.pocketcoach.app.ui.PocketCoachTheme
import com.pocketcoach.app.ui.PulseStrip
import com.pocketcoach.app.ui.ReturnButtons
import com.pocketcoach.app.ui.ScoreBar
import com.pocketcoach.app.ui.callPanelMax
import com.pocketcoach.app.ui.rememberLineUpUi
import com.pocketcoach.app.ui.teamColor
import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.Pt
import com.pocketcoach.engine.sim.ReturnCall
import com.pocketcoach.engine.sim.Sideline
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import com.pocketcoach.engine.sim.Tempo
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The layout library's density bucket for [value] dpi, or [fallback] if this version has none. */
private fun dpi(value: Int, fallback: Density): Density = Density.values().firstOrNull { it.dpiValue == value } ?: fallback

/** Pixel 9 Pro at its default resolution (1008 x 2244, 420 dpi: about 384 x 855 dp). */
internal val PIXEL_9_PRO = DeviceConfig(
    screenHeight = 2244, screenWidth = 1008, xdpi = 420, ydpi = 420,
    orientation = ScreenOrientation.PORTRAIT, density = dpi(420, Density.XXHIGH), softButtons = false,
)

/** Pixel 9 Pro with Display size at Largest (560 dpi: about 288 x 641 dp) and the phone's font size at 130%. */
internal val PIXEL_9_PRO_LARGEST = PIXEL_9_PRO.copy(density = dpi(560, Density.XXXHIGH), fontScale = 1.3f)

/**
 * The whole game screen while you call a play, laid out exactly like GameScreen: score bar, pulse strip, the field,
 * then the call panel capped by [callPanelMax]. Every fitted part of the panel tells [report] how far it would have
 * to scroll; 0 everywhere means the whole call fits on screen.
 */
@Composable
internal fun CallScreen(g: GameSim, report: (String, Int) -> Unit, panel: @Composable ColumnScope.() -> Unit) {
    PocketCoachTheme {
        BoxWithConstraints(Modifier.fillMaxSize().background(Pc.Navy)) {
            val panelMax = callPanelMax(maxHeight)
            Column(Modifier.fillMaxSize()) {
                ScoreBar(g, g.clock, 25, onPause = {})
                PulseStrip(g)
                Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 8.dp, vertical = 6.dp).clip(RoundedCornerShape(10.dp))) {
                    val pic = (g.pending() as? Pending.OffenseCall)?.picture ?: (g.pending() as? Pending.DefenseCall)?.picture ?: emptyList()
                    FieldView(
                        pic.map { Dot(it.first, it.second, it.third) }, Pt(0f, -0.7f), g.ballOn, g.distance.toFloat(),
                        teamColor(g.offenseTeam.info.primaryColor), teamColor(g.defenseTeam.info.primaryColor), g.setup.home.info, g.possession == TeamSide.HOME,
                    )
                }
                val conf = androidx.compose.ui.platform.LocalConfiguration.current
                report("screen ${conf.screenWidthDp}x${conf.screenHeightDp} dp", 0)
                CompositionLocalProvider(LocalFitReport provides report) {
                    CapTextScale(CALL_PANEL_TEXT_CAP) {
                        CallPanelColumn(panelMax, content = panel)
                    }
                }
            }
        }
    }
}

/** The offense call panel exactly as the game shows it (career call sheet pinned, so that row shows too). */
@Composable
internal fun ColumnScope.OffensePanel(g: GameSim, startConcept: String?, tray: Boolean = false, group: PlayGroup = PlayGroup.CONCEPT) {
    val p = g.pending() as Pending.OffenseCall
    OffenseCallPanel(
        sim = g, p = p, isHc = true,
        tempo = Tempo.NORMAL, onTempo = {}, sideline = Sideline.AUTO, onSideline = {},
        showRead = true, onShowRead = {},
        clock = ClockActions(),
        onHardCountToggle = {}, onSilentCount = {}, onBackups = {}, onRotation = {}, onEarlyFieldGoal = {},
        sheet = listOf("mesh" to "Mesh", "inside_zone" to "Inside Zone", "stick" to "Stick"), onSheetCall = {},
        custom = emptyList(), isPinned = { false }, onPin = {},
        group = group, onGroup = {},
        startConcept = startConcept, trayStartsOpen = tray,
    ) { _, _, _ -> }
}

@Composable
internal fun ColumnScope.DefensePanel(g: GameSim, startCategory: String?) {
    val p = g.pending() as Pending.DefenseCall
    DefenseCallPanel(
        sim = g, p = p, isHc = true, onTimeout = {}, onBackups = {}, onRotation = {},
        sheet = listOf("c3_sky" to "Cover 3 Sky"), onSheetCall = {},
        custom = emptyList(), isPinned = { false }, onPin = {},
        byPersonnel = false, onByPersonnel = {}, startCategory = startCategory,
    ) { _, _ -> }
}

/** Head coach game for the away team (calls both sides and every big decision). */
internal fun hcGame(): GameSim {
    val pack = DataPackLoader.load()
    val home = TeamFactory.aiTeam(pack.teams.first { it.id == "alabama" }, 1L, 2026, idBase = 100_000)
    val away = TeamFactory.aiTeam(pack.teams.first { it.id == "tennessee" }, 1L, 2026, idBase = 200_000)
    return GameSim(GameSetup(home, away, TeamSide.AWAY, true, true, true, PlayMode.FULL, 11L))
}

internal fun GameSim.simTo(stop: GameSim.() -> Boolean): GameSim {
    var guard = 0
    while (!stop() && !isOver && guard++ < 3000) simNext(false)
    check(stop()) { "the game never reached the situation to draw" }
    return this
}

/**
 * Every call screen on a Pixel 9 Pro: offense (concepts, a concept's plays and the clock tray late in the half, the
 * trick plays with the most cards), defense, at the line on both sides, 4th down and the special teams calls.
 * At default settings ([mustFit]) the test fails if any part of the call panel would need scrolling.
 */
abstract class CallScreenFitBase(config: DeviceConfig, private val appText: Float, private val mustFit: Boolean) {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = config)

    @After
    fun reset() {
        A11y.textScale = 1f
    }

    private fun shot(name: String, g: GameSim, panel: @Composable ColumnScope.() -> Unit) {
        A11y.textScale = appText
        val overflow = linkedMapOf<String, Int>()
        paparazzi.snapshot(name) { CallScreen(g, { tag, px -> overflow[tag] = px }, panel) }
        println("$name scroll needed (px): $overflow")
        if (mustFit) {
            assertTrue("$name: the panel never reported its size", "panel" in overflow)
            assertTrue("$name needs scrolling at default settings: $overflow", overflow.values.all { it == 0 })
        }
    }

    /** Late in the 2nd quarter, so spike, timeouts, :03 and the rest of the clock menu are all showing. */
    private fun twoMinuteOffense() = hcGame().simTo { pending() is Pending.OffenseCall && quarter == 2 && clock <= 120 }

    @Test
    fun offenseConcepts() {
        val g = twoMinuteOffense()
        shot("offenseConcepts", g) { OffensePanel(g, null) }
    }

    @Test
    fun offensePlays() {
        val g = twoMinuteOffense()
        shot("offensePlays", g) { OffensePanel(g, "MEDIUM_PASS") }
    }

    /** Trick plays: the most cards in one group (10). */
    @Test
    fun offenseTrickPlays() {
        val g = twoMinuteOffense()
        shot("offenseTrickPlays", g) { OffensePanel(g, "TRICK") }
    }

    /** By formation: 16 formation buttons, 4 across. */
    @Test
    fun offenseFormations() {
        val g = twoMinuteOffense()
        shot("offenseFormations", g) { OffensePanel(g, null, group = PlayGroup.FORMATION) }
    }

    /** One formation's plays: the biggest group, on pages, with the concept and personnel filters. */
    @Test
    fun offenseFormationPlays() {
        val g = twoMinuteOffense()
        shot("offenseFormationPlays", g) { OffensePanel(g, "F:SHOTGUN") }
    }

    @Test
    fun offenseClockTray() {
        val g = twoMinuteOffense()
        shot("offenseClockTray", g) { OffensePanel(g, "MEDIUM_PASS", tray = true) }
    }

    @Test
    fun offenseAtTheLine() {
        val g = twoMinuteOffense()
        check(g.lineUp("mesh"))
        shot("offenseAtTheLine", g) {
            val ui = rememberLineUpUi(g)!!
            FitBody("offense line") { OffenseLineUpPanel(g, ui, (g.pending() as Pending.OffenseCall).look.describe().joinToString(" · "), onChanged = {}) {} }
        }
    }

    @Test
    fun defensePlays() {
        val g = hcGame().simTo { pending() is Pending.DefenseCall }
        shot("defensePlays", g) { DefensePanel(g, "BLITZ") }
    }

    @Test
    fun defenseConcepts() {
        val g = hcGame().simTo { pending() is Pending.DefenseCall }
        shot("defenseConcepts", g) { DefensePanel(g, null) }
    }

    @Test
    fun defenseAtTheLine() {
        val g = hcGame().simTo { pending() is Pending.DefenseCall }
        check(g.lineUp("c3_sky"))
        shot("defenseAtTheLine", g) {
            val ui = rememberLineUpUi(g)!!
            FitBody("defense line") { DefenseLineUpPanel(g, ui, "Gun Trips", onChanged = {}) {} }
        }
    }

    @Test
    fun fourthDown() {
        val g = hcGame().simTo { pending() is Pending.FourthDown && possession == userSide && ballOn >= 45 }
        val p = g.pending() as Pending.FourthDown
        shot("fourthDown", g) { FitBody("fourth down") { FourthDownPanel(g, p, onChoice = {}, onDelay = {}, onHardCount = {}) } }
    }

    @Test
    fun kickoff() {
        val g = hcGame().simTo { pending() is Pending.OffenseCall }
        shot("kickoff", g) { FitBody("kickoff") { KickoffPanel("Their returner is dangerous. Kick it deep and high.") {} } }
    }

    @Test
    fun puntReturn() {
        val g = hcGame().simTo { pending() is Pending.OffenseCall }
        shot("puntReturn", g) {
            FitBody("punt return") {
                Text("PUNT RETURN", style = PcType.title.copy(color = Pc.Gold))
                AdviceLine("ST", "Their punter kicks to our left most of the time on film. Set the wall left.")
                ReturnButtons(ReturnCall.forPunt) {}
            }
        }
    }

    @Test
    fun kickReturn() {
        val g = hcGame().simTo { pending() is Pending.OffenseCall }
        shot("kickReturn", g) {
            FitBody("kick return") {
                Text("KICKOFF RETURN", style = PcType.title.copy(color = Pc.Gold))
                AdviceLine("ST", "They like to squib it. Hands team up close.")
                ReturnButtons(ReturnCall.forKickoff) {}
            }
        }
    }
}

/** Default Pixel 9 Pro settings: every call must fit with no scrolling. */
class Pixel9ProCallScreenTest : CallScreenFitBase(PIXEL_9_PRO, appText = 1f, mustFit = true)

/**
 * Worst case: Display size Largest, phone font 130%, and the game's own Largest text (another 130%). The CALL button
 * still shows; the play cards or a long list may scroll on their own here.
 */
class Pixel9ProLargestCallScreenTest : CallScreenFitBase(PIXEL_9_PRO_LARGEST, appText = 1.3f, mustFit = false)
