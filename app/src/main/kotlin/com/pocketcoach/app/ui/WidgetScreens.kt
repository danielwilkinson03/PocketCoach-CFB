package com.pocketcoach.app.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.ExhibitionStore
import com.pocketcoach.app.SaveStore
import com.pocketcoach.app.Screen
import com.pocketcoach.app.SlotInfo
import com.pocketcoach.app.widget.HomeWidgetProvider
import com.pocketcoach.app.widget.WidgetSetup
import com.pocketcoach.engine.season.HomeWidget
import com.pocketcoach.engine.season.WidgetCareer
import com.pocketcoach.engine.season.WidgetStat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val WGold = Color(0xFFD4AF37)
private val WGraphite = Color(0xFF111316)

/** How many PocketCoach widgets are on the home screen. */
fun placedWidgets(ctx: Context): Int = runCatching {
    AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, HomeWidgetProvider::class.java)).size
}.getOrDefault(0)

/** Settings row next to "App icon": opens the widget page. */
@Composable
fun HomeWidgetRow(vm: AppViewModel, back: Screen = Screen.Title) {
    val ctx = LocalContext.current
    val n = remember { placedWidgets(ctx) }
    PcCard(Modifier.fillMaxWidth(), onClick = { vm.go(Screen.HomeWidget(back)) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Home screen widget", style = FoType.bodyStrong)
                Text(if (n == 0) "Your season and Daily Moment streak at a glance" else "$n on your home screen", style = FoType.small)
            }
            LineIcon(LineIcons.Chevron, Fo.Muted, 16.dp)
        }
    }
}

/** Explains the widget and puts one on the home screen with a tap (where the phone allows it). */
@Composable
fun HomeWidgetScreen(vm: AppViewModel, back: Screen) {
    val ctx = LocalContext.current
    val manager = remember { AppWidgetManager.getInstance(ctx) }
    val canPin = remember { Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager.isRequestPinAppWidgetSupported }
    var asked by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Home screen widget", onBack = { vm.go(back) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            Gap(12.dp)
            Text(
                "A small card on your home screen with your season record, next game, Daily Moment streak, or anything else " +
                    "from the list below. Each widget can follow a different career save.",
                style = FoType.body,
            )
            Gap(12.dp)
            val sample = remember { sampleCareer(vm) to sampleStandalone(vm) }
            WidgetPreview(sample.first, sample.second, WidgetSetup())
            Gap(14.dp)
            if (canPin) {
                BigButton("Add to home screen", Modifier.fillMaxWidth(), gold = true) {
                    vm.haptics.tick()
                    manager.requestPinAppWidget(ComponentName(ctx, HomeWidgetProvider::class.java), null, null)
                    asked = true
                }
                if (asked) {
                    Gap(6.dp)
                    Text("Your phone asks where to put it. Tap Add, then pick what it shows.", style = FoType.small)
                }
                Gap(12.dp)
            }
            SectionLabel("Or add it by hand")
            listOf(
                "Touch and hold an empty spot on your home screen.",
                "Tap Widgets.",
                "Scroll to PocketCoach CFB (or search for it) and touch and hold the widget.",
                "Drag it to your home screen and let go. Pick the career save, the lines and the look, then tap Save widget.",
            ).forEachIndexed { i, step -> Text("${i + 1}. $step", style = FoType.small, modifier = Modifier.padding(bottom = 4.dp)) }
            SectionLabel("Change one later")
            Text(
                "Touch and hold the widget, then tap the pencil (or Customize). You can also stretch it to show more lines.",
                style = FoType.small,
            )
            Gap(20.dp)
        }
    }
}

private fun sampleCareer(vm: AppViewModel): WidgetCareer? = vm.career?.let { HomeWidget.career(it) }
private fun sampleStandalone(vm: AppViewModel) = HomeWidget.standalone(vm.exSave, todayEpochDay())

/**
 * The settings for one placed widget: which career, which lines (in tap order, up to five) and which look,
 * with a live picture of the result.
 */
@Composable
fun WidgetSetupEditor(
    ctx: Context,
    initial: WidgetSetup,
    onSave: (WidgetSetup) -> Unit,
    onCancel: () -> Unit,
) {
    var setup by remember { mutableStateOf(initial) }
    val store = remember { SaveStore(ctx) }
    val slots: List<SlotInfo?> = remember { store.slots() }
    val lastSlot = remember { store.lastSlot }
    val slot = if (setup.slot in 1..SaveStore.SLOTS) setup.slot else lastSlot
    var career by remember { mutableStateOf<WidgetCareer?>(null) }
    LaunchedEffect(slot) { career = withContext(Dispatchers.IO) { store.widgetCareer(slot) } }
    val standalone = remember { HomeWidget.standalone(ExhibitionStore(ctx).load(), todayEpochDay()) }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Widget settings", onBack = onCancel)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            Gap(12.dp)
            WidgetPreview(career, standalone, setup)

            SectionLabel("Career save")
            SlotChoice("Last played", slots.getOrNull(lastSlot - 1)?.title ?: "Whichever career you open last", setup.slot == 0) {
                setup = setup.copy(slot = 0)
            }
            slots.forEachIndexed { i, info ->
                Gap(6.dp)
                SlotChoice("Slot ${i + 1}", info?.let { "${it.title} · ${it.detail}" } ?: "Empty", setup.slot == i + 1) {
                    setup = setup.copy(slot = i + 1)
                }
            }

            SectionLabel("What it shows (up to ${WidgetStat.MAX_LINES}, in the order you tap)")
            WidgetStat.entries.forEach { s ->
                val at = setup.stats.indexOf(s)
                val full = setup.stats.size >= WidgetStat.MAX_LINES
                PcCard(
                    Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    highlight = at >= 0,
                    onClick = {
                        setup = when {
                            at >= 0 -> setup.copy(stats = setup.stats - s)
                            !full -> setup.copy(stats = setup.stats + s)
                            else -> setup
                        }
                    },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.label, style = FoType.bodyStrong.copy(color = if (at < 0 && full) Fo.Muted else Fo.Text))
                            Text(s.blurb, style = FoType.small)
                        }
                        HGap(8.dp)
                        Text(if (at >= 0) "${at + 1}" else "", style = FoType.title.copy(color = LocalAccent.current))
                    }
                }
            }

            SectionLabel("Look")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("Black and gold", Modifier.weight(1f), selected = !setup.schoolColors) { setup = setup.copy(schoolColors = false) }
                SmallButton("School colors", Modifier.weight(1f), selected = setup.schoolColors) { setup = setup.copy(schoolColors = true) }
            }
            Gap(16.dp)
        }
        Box(Modifier.fillMaxWidth().background(Fo.NavyDark).padding(14.dp)) {
            BigButton("Save widget", Modifier.fillMaxWidth(), gold = true) { onSave(setup) }
        }
    }
}

@Composable
private fun SlotChoice(title: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    PcCard(Modifier.fillMaxWidth(), highlight = selected, onClick = onClick) {
        Text(title, style = FoType.bodyStrong)
        Text(detail, style = FoType.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A picture of the widget as it will look on the home screen (same layout as res/layout/widget_home.xml). */
@Composable
fun WidgetPreview(career: WidgetCareer?, standalone: Map<String, com.pocketcoach.engine.season.WidgetLine>, setup: WidgetSetup) {
    val school = setup.schoolColors && career != null
    val bar = if (school) Color(0xFF000000 or career!!.bar.toLong()) else Color.Black
    val accent = if (school) Color(0xFF000000 or career!!.accent.toLong()) else WGold
    val shape = RoundedCornerShape(18.dp)
    val lines = setup.stats.mapNotNull { s -> if (s.career) career?.lines?.get(s.name) else standalone[s.name] }
    Column(Modifier.fillMaxWidth().clip(shape).background(WGraphite).border(BorderStroke(1.dp, Color(0xFF2A2D33)), shape).padding(bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth().background(bar).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                (career?.let { "${it.school} ${it.nickname}" } ?: "PocketCoach CFB").uppercase(),
                style = FoType.title.copy(color = Color.White, fontWeight = FontWeight.Bold),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            if (career != null) Text("${career.role} · ${career.season}", style = FoType.label.copy(color = if (school) Color.White else WGold))
        }
        Box(
            Modifier.fillMaxWidth().height(3.dp).background(
                if (school) Brush.horizontalGradient(listOf(accent, accent))
                else Brush.horizontalGradient(listOf(Color(0xFFA97D2C), Color(0xFFF7E6A4), Color(0xFFA97D2C))),
            ),
        )
        if (lines.isEmpty()) {
            Text("Nothing picked yet", style = FoType.small, modifier = Modifier.padding(14.dp))
        }
        lines.forEach { l ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(l.label.uppercase(), style = FoType.label.copy(color = accent, fontSize = 11.sp), modifier = Modifier.width(104.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    l.value + if (l.hint.isNotBlank()) "  ${l.hint}" else "",
                    style = FoType.bodyStrong.copy(color = Color(0xFFECEEF1)),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End,
                )
            }
        }
    }
}
