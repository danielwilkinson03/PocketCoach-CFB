package com.pocketcoach.app

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import com.pocketcoach.app.ui.A11y
import com.pocketcoach.app.ui.AdviceLine
import com.pocketcoach.app.ui.BackupsChip
import com.pocketcoach.app.ui.ClockTools
import com.pocketcoach.app.ui.DefensePicker
import com.pocketcoach.app.ui.Dot
import com.pocketcoach.app.ui.EnergyStrip
import com.pocketcoach.app.ui.FieldView
import com.pocketcoach.app.ui.FourthDownPanel
import com.pocketcoach.app.ui.HardCountChip
import com.pocketcoach.app.ui.OffensePicker
import com.pocketcoach.app.ui.Pc
import com.pocketcoach.app.ui.PcType
import com.pocketcoach.app.ui.PocketCoachTheme
import com.pocketcoach.app.ui.PulseStrip
import com.pocketcoach.app.ui.ReadLine
import com.pocketcoach.app.ui.ReadToggle
import com.pocketcoach.app.ui.ReturnButtons
import com.pocketcoach.app.ui.ScoreBar
import com.pocketcoach.app.ui.callPanelMax
import com.pocketcoach.app.ui.CALL_PANEL_TEXT_CAP
import com.pocketcoach.app.ui.CapTextScale
import com.pocketcoach.app.ui.crowdShake
import com.pocketcoach.app.ui.teamColor
import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.KickoffChoice
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.Pt
import com.pocketcoach.engine.sim.ReturnCall
import com.pocketcoach.engine.sim.Sideline
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import org.junit.After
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
 * then the call panel capped by [callPanelMax] and scrolling inside. [atBottom] scrolls the panel to its end, to
 * show the CALL button and the last rows can be reached.
 */
@Composable
internal fun CallScreen(g: GameSim, atBottom: Boolean, panel: @Composable ColumnScope.() -> Unit) {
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
                val scroll = remember { ScrollState(if (atBottom) Int.MAX_VALUE else 0) }
                CapTextScale(CALL_PANEL_TEXT_CAP) {
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = 200.dp, max = panelMax).background(Pc.Navy).verticalScroll(scroll)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        content = panel,
                    )
                }
            }
        }
    }
}

/** The offense call panel in GameScreen's order: advice, chips, read, clock tools, then the picker (in a shaking crowd). */
@Composable
internal fun OffensePanel(g: GameSim, startConcept: String?) {
    val p = g.pending() as Pending.OffenseCall
    p.advice?.let { AdviceLine("OC", it) }
    BackupsChip(g) {}
    EnergyStrip(g, offense = true) {}
    HardCountChip(false, false) {}
    ReadToggle {}
    ClockTools(
        g, hc = true, sideline = Sideline.AUTO, onSideline = {},
        onKneel = {}, onSpike = {}, onFakeSpike = {}, onTimeout = {},
        onTimeoutAtThree = {}, onBleed = {}, onDelay = {}, onHardCount = {},
    )
    // Loudest crowd: the picker shakes, which used to wrap it in a Box that stacked every row on top of each other.
    OffensePicker(modifier = Modifier.crowdShake(1f), nearGoal = false, startConcept = startConcept, answer = { pers, t -> g.expectedPackage(pers, t) }) { _, _, _ -> }
}

@Composable
internal fun DefensePanel(g: GameSim, startCategory: String?) {
    val p = g.pending() as Pending.DefenseCall
    p.advice?.let { AdviceLine("DC", it) }
    BackupsChip(g) {}
    EnergyStrip(g, offense = false) {}
    ReadLine("Offense shows: ${p.formation.label} · ${p.personnel.code} personnel (${p.personnel.label})") {}
    DefensePicker(goalLine = false, startCategory = startCategory, match = p.match, locked = p.locked) { _, _ -> }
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
 * Every call screen on a Pixel 9 Pro: offense (concepts, then a concept's plays with the full clock menu late in the
 * half), defense, and the special teams calls. Each panel is drawn at the top and scrolled to its end.
 */
abstract class CallScreenFitBase(config: DeviceConfig, private val appText: Float) {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = config)

    @After
    fun reset() {
        A11y.textScale = 1f
    }

    private fun shot(name: String, g: GameSim, panel: @Composable ColumnScope.() -> Unit) {
        A11y.textScale = appText
        paparazzi.snapshot("${name}_top") { CallScreen(g, atBottom = false, panel) }
        paparazzi.snapshot("${name}_bottom") { CallScreen(g, atBottom = true, panel) }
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

    @Test
    fun defensePlays() {
        val g = hcGame().simTo { pending() is Pending.DefenseCall }
        shot("defensePlays", g) { DefensePanel(g, "BLITZ") }
    }

    @Test
    fun fourthDown() {
        val g = hcGame().simTo { pending() is Pending.FourthDown && possession == userSide && ballOn >= 45 }
        val p = g.pending() as Pending.FourthDown
        shot("fourthDown", g) { FourthDownPanel(g, p, onChoice = {}, onDelay = {}, onHardCount = {}) }
    }

    @Test
    fun kickoffAndReturns() {
        val g = hcGame().simTo { pending() is Pending.OffenseCall }
        shot("kickoffAndReturns", g) {
            Text("KICKOFF", style = PcType.title.copy(color = Pc.Gold))
            AdviceLine("Staff", "Their returner is dangerous. Kick it deep and high.")
            KickoffChoice.entries.forEach { k ->
                com.pocketcoach.app.ui.BigButton(k.label, Modifier.fillMaxWidth().padding(bottom = 6.dp), sub = k.blurb) {}
            }
            Text("PUNT RETURN", style = PcType.title.copy(color = Pc.Gold))
            AdviceLine("ST", "Their punter kicks to our left most of the time on film. Set the wall left.")
            ReturnButtons(ReturnCall.forPunt) {}
            Text("KICKOFF RETURN", style = PcType.title.copy(color = Pc.Gold))
            ReturnButtons(ReturnCall.forKickoff) {}
        }
    }
}

/** Default Pixel 9 Pro settings. */
class Pixel9ProCallScreenTest : CallScreenFitBase(PIXEL_9_PRO, appText = 1f)

/** Worst case: Display size Largest, phone font 130%, and the game's own Largest text (another 130%). */
class Pixel9ProLargestCallScreenTest : CallScreenFitBase(PIXEL_9_PRO_LARGEST, appText = 1.3f)
