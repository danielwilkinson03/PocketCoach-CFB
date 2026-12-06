package com.pocketcoach.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.IconSwitcher
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.model.TeamTheme
import com.pocketcoach.engine.model.ThemeColors

private fun rgb(c: Int) = Color(0xFF000000 or c.toLong())

// Same artwork as the launcher icon (TeamThemeTest writes the XML versions), in the 108-unit icon grid.
private val headsetStroke = PathParser().parsePathString("M32,60 V54 A22,22 0 0 1 76,54 V60").toPath()
private val headsetFill = PathParser().parsePathString(
    "M31,52 h2 a6,6 0 0 1 6,6 v10 a6,6 0 0 1 -6,6 h-2 a6,6 0 0 1 -6,-6 v-10 a6,6 0 0 1 6,-6 z " +
        "M75,52 h2 a6,6 0 0 1 6,6 v10 a6,6 0 0 1 -6,6 h-2 a6,6 0 0 1 -6,-6 v-10 a6,6 0 0 1 6,-6 z M53,79 h3 a4,4 0 0 1 0,8 h-3 a4,4 0 0 1 0,-8 z",
).toPath()
private val headsetBoom = PathParser().parsePathString("M33,72 C33,80 40,83 50,83").toPath()

/** The coach-headset icon as the home screen shows it (circle crop, like a Pixel). */
@Composable
fun HeadsetIcon(colors: ThemeColors, size: Dp = 48.dp) {
    val bg = rgb(colors.bar)
    // Metallic looks paint the headset with the same diagonal sheen as the launcher icon (in icon-grid units).
    val fg: Brush = colors.sheen?.let { s -> Brush.linearGradient(s.map(::rgb), start = Offset(25f, 32f), end = Offset(83f, 88f)) } ?: SolidColor(rgb(colors.fill))
    Canvas(Modifier.size(size)) {
        drawCircle(bg)
        // The launcher shows the middle 72 units of the 108-unit icon grid; the artwork group is scaled 0.92 and raised 4.
        val k = this.size.minDimension / 72f
        withTransform({
            scale(k, k, pivot = Offset.Zero)
            translate(-18f, -18f)
            translate(54f, 50f)
            scale(0.92f, 0.92f, pivot = Offset.Zero)
            translate(-54f, -54f)
        }) {
            drawPath(headsetStroke, fg, style = Stroke(6f, cap = StrokeCap.Round))
            drawPath(headsetFill, fg)
            drawPath(headsetBoom, fg, style = Stroke(3.5f, cap = StrokeCap.Round))
        }
    }
}

/** Settings row: shows the current home-screen icon and opens the picker. */
@Composable
fun AppIconRow(vm: AppViewModel, back: Screen = Screen.Title) {
    val team = vm.pack.teams.firstOrNull { it.id == vm.prefs.iconTeam }
    PcCard(Modifier.fillMaxWidth(), onClick = { vm.go(Screen.AppIcon(back)) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HeadsetIcon(team?.let { TeamTheme.of(it) } ?: TeamTheme.DEFAULT_MENU.colors, 40.dp)
            HGap(12.dp)
            Column(Modifier.weight(1f)) {
                Text("App icon", style = FoType.bodyStrong)
                Text(team?.let { "${it.school} colors" } ?: "Default colors", style = FoType.small)
            }
            LineIcon(LineIcons.Chevron, Fo.Muted, 16.dp)
        }
    }
}

/** Pick a school; the home-screen icon takes its colors. */
@Composable
fun AppIconScreen(vm: AppViewModel, back: Screen) {
    var picked by remember { mutableStateOf(vm.prefs.iconTeam) }
    var conf by rememberSaveable { mutableStateOf(vm.career?.userTeam?.conference ?: "SEC") }
    val confs = remember { vm.pack.teams.map { it.conference }.distinct() }
    fun choose(id: String?) {
        picked = id
        vm.prefs.iconTeam = id
        vm.haptics.tick()
        IconSwitcher.apply(vm.getApplication<android.app.Application>(), vm.pack, id)
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("App icon", onBack = { vm.go(back) })
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Gap(10.dp)
            Text(
                "Pick a school and the home-screen icon takes its colors. Your phone can take a few seconds to show the new icon, " +
                    "and some home screens move the shortcut when it changes; the app list always has it.",
                style = FoType.small,
            )
            Gap(10.dp)
            PcCard(Modifier.fillMaxWidth(), highlight = picked == null, onClick = { choose(null) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HeadsetIcon(TeamTheme.DEFAULT_MENU.colors, 40.dp)
                    HGap(12.dp)
                    Column(Modifier.weight(1f)) {
                        Text("Default", style = FoType.bodyStrong)
                        Text(TeamTheme.DEFAULT_MENU.label, style = FoType.small)
                    }
                }
            }
            vm.career?.userTeam?.let { mine ->
                Gap(6.dp)
                IconChoice(mine.school, "Your school", TeamTheme.of(mine), picked == mine.id) { choose(mine.id) }
            }
            SectionLabel("Any school")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                confs.forEach { cf -> SmallButton(cf, selected = conf == cf) { conf = cf } }
            }
            Gap(6.dp)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(vm.pack.teams.filter { it.conference == conf }.sortedBy { it.school }, key = { it.id }) { t ->
                    IconChoice(t.school, t.nickname, TeamTheme.of(t), picked == t.id) { choose(t.id) }
                }
                item { Gap(12.dp) }
            }
        }
    }
}

@Composable
private fun IconChoice(title: String, sub: String, colors: ThemeColors, selected: Boolean, onClick: () -> Unit) {
    PcCard(Modifier.fillMaxWidth().semantics { contentDescription = "$title icon" + if (selected) ", selected" else "" }, highlight = selected, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HeadsetIcon(colors, 40.dp)
            HGap(12.dp)
            Column(Modifier.weight(1f)) {
                Text(title, style = FoType.bodyStrong)
                Text(sub, style = FoType.small)
            }
            if (selected) Text("In use", style = FoType.small.copy(color = Fo.Accent))
        }
    }
}
