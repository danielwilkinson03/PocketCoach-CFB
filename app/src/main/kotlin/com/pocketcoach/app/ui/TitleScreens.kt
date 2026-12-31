package com.pocketcoach.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.SeasonEngine

@Composable
fun TitleScreen(vm: AppViewModel) {
    var confirm by rememberSaveable { mutableStateOf(0) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
      // Header band in the menu look's bar color (black, or red for the network look), with the accent stripe under it.
      Column(Modifier.fillMaxWidth().background(Fo.Bar).padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 20.dp)) {
        Text("COLLEGE FOOTBALL", style = FoType.label.copy(fontSize = 12.sp, letterSpacing = 3.sp, brush = Fo.AccentBrush))
        Text("PocketCoach", style = FoType.headline.copy(fontSize = 38.sp, letterSpacing = (-0.5).sp, color = androidx.compose.ui.graphics.Color.White))
        Gap(2.dp)
        Text("Recruit. Practice. Call the plays.", style = FoType.body.copy(color = OnBarSoft))
      }
      Box(Modifier.fillMaxWidth().height(4.dp).background(Fo.AccentBrush))
      Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
        QuickPlayBlock(vm)
        Gap(18.dp)
        Text("CAREERS", style = FoType.label)
        Gap(6.dp)
        vm.slots.forEachIndexed { i, info ->
            val slot = i + 1
            if (info == null) {
                PcCard(Modifier.fillMaxWidth().padding(vertical = 4.dp), onClick = { vm.newCareerIn(slot) }) {
                    Text("Slot $slot · Empty", style = FoType.bodyStrong.copy(color = Fo.Text2))
                    Text("Tap to start a new career", style = FoType.small.copy(color = Fo.Muted))
                }
            } else {
                PcCard(Modifier.fillMaxWidth().padding(vertical = 4.dp), highlight = slot == vm.slot, onClick = { vm.continueCareer(slot) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Slot $slot · ${info.title}", style = FoType.bodyStrong)
                            Text(info.detail, style = FoType.small)
                        }
                        Text(if (confirm == slot) "Tap again to delete" else "Delete", style = FoType.small.copy(color = Fo.Bad),
                            modifier = Modifier.heightIn(min = 48.dp).clickable { if (confirm == slot) { vm.deleteSlot(slot); confirm = 0 } else confirm = slot }
                                .wrapContentHeight(Alignment.CenterVertically).padding(horizontal = 10.dp))
                    }
                }
            }
        }
        vm.loadError?.let { err ->
            PcCard(Modifier.fillMaxWidth().padding(vertical = 4.dp), highlight = true, onClick = { vm.loadError = null }) {
                Text(err, style = FoType.bodyStrong.copy(color = Fo.Bad))
                Text("Tap to dismiss", style = FoType.small.copy(color = Fo.Muted))
            }
        }
        RetiredSection(vm)
        Gap(6.dp)
        RestoreFromFileButton(vm)
        Gap(18.dp)
        Text("VIBRATION", style = FoType.label)
        Gap(6.dp)
        VibrationCard(vm)
        Gap(18.dp)
        Text("DAILY REMINDER", style = FoType.label)
        Gap(6.dp)
        ReminderCard(vm)
        Gap(18.dp)
        Text("TEXT AND COLORS", style = FoType.label)
        Gap(6.dp)
        AccessibilityCard(vm)
        Gap(8.dp)
        AppIconRow(vm)
        Gap(8.dp)
        HomeWidgetRow(vm)
        Gap(14.dp)
        PcCard(Modifier.fillMaxWidth(), onClick = { vm.go(Screen.Clinic(Screen.Title)) }) {
            Text("COACH'S CLINIC", style = FoType.label.copy(color = Fo.Accent))
            Text("Learn to read defenses, call plays and run a program.", style = FoType.small)
            Text("${vm.clinic.doneCount} of ${vm.clinic.total} lessons finished", style = FoType.small.copy(color = Fo.Muted))
        }
        Gap(14.dp)
        VersionRow()
        Gap(14.dp)
        Text(
            "Unofficial fan-made game, not affiliated with or endorsed by any school, conference or league. Real teams, logos and schedules are for the 2026 season; rosters use real 2026 players, recruits are made up.",
            style = FoType.small.copy(color = Fo.Muted),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
      }
    }
}

/** Where new versions of the game are published. The newest official release is always at this address. */
const val UPDATES_URL = "https://github.com/danielwilkinson03/PocketCoach-CFB/releases/latest"

/** Which version this is, and a tap to the download page. The game itself never goes online: the phone's browser does. */
@Composable
private fun VersionRow() {
    val context = LocalContext.current
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty() }
    var failed by remember { mutableStateOf(false) }
    PcCard(Modifier.fillMaxWidth(), onClick = {
        failed = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(UPDATES_URL))) }.isFailure
    }) {
        Text("CHECK FOR UPDATES", style = FoType.label.copy(color = Fo.Accent))
        Text("You have version $version. Tap to see the newest one in your browser.", style = FoType.small)
        Text(if (failed) "No browser found. Go to $UPDATES_URL" else "Install updates over this app. Don't uninstall it first: that deletes your careers.", style = FoType.small.copy(color = Fo.Muted))
    }
}

@Composable
fun ScreenHeader(title: String, onBack: (() -> Unit)?, subtitle: String? = null, right: @Composable (() -> Unit)? = null) {
    FoTopBar(title = title, subtitle = subtitle, onBack = onBack, right = right?.let { r -> { r() } })
}

/** The conference team pickers open on: the one with the best average team rating in the data pack. */
fun topConference(pack: com.pocketcoach.engine.model.DataPack): String =
    pack.teams.groupBy { it.conference }.maxByOrNull { (_, ts) -> ts.sumOf { it.overall }.toDouble() / ts.size }?.key ?: ""

@Composable
fun NewCareerScreen(vm: AppViewModel) {
    var mode by rememberSaveable { mutableStateOf(CareerMode.PICK_ANY) }
    var difficulty by rememberSaveable { mutableStateOf(Difficulty.NORMAL) }
    var role by rememberSaveable { mutableStateOf(Role.OC) }
    var teamId by rememberSaveable { mutableStateOf<String?>(null) }
    var conf by rememberSaveable { mutableStateOf(topConference(vm.pack)) }
    var careerPick by rememberSaveable { mutableStateOf(-1) }
    val seed = remember { System.currentTimeMillis() }
    val careerOptions = remember { SeasonEngine.careerStartOptions(vm.pack, seed) }
    val confs = remember { vm.pack.teams.map { it.conference }.distinct() }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("New career", onBack = { vm.go(Screen.Title) })
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            SectionLabel("Mode")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CareerMode.entries.forEach { m ->
                    SmallButton(m.label, Modifier.weight(1f), selected = mode == m) { mode = m }
                }
            }
            Text(mode.blurb, style = FoType.small, modifier = Modifier.padding(top = 6.dp))
            SectionLabel("Job security")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Difficulty.entries.forEach { d -> SmallButton(d.label, selected = difficulty == d) { difficulty = d } }
            }
            if (mode == CareerMode.PICK_ANY) {
                SectionLabel("Role")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Role.entries.forEach { r -> SmallButton(r.longLabel.replace(" Coordinator", " Coord."), Modifier.weight(1f), selected = role == r) { role = r } }
                }
                SectionLabel("Team")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    confs.forEach { cf -> SmallButton(cf, selected = conf == cf) { conf = cf } }
                }
                Gap(6.dp)
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(vm.pack.teams.filter { it.conference == conf }.sortedByDescending { it.overall }, key = { it.id }) { t ->
                        PcCard(Modifier.fillMaxWidth(), highlight = teamId == t.id, onClick = { teamId = t.id; vm.haptics.tick() }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TeamBadge(t)
                                HGap()
                                Column(Modifier.weight(1f)) {
                                    Text(t.school + if (t.apRank in 1..25) "  #${t.apRank}" else "", style = FoType.bodyStrong)
                                    Text("${t.nickname} · OVR ${t.overall} · OFF ${t.offOverall} · DEF ${t.defOverall}", style = FoType.small)
                                }
                                Text(starText(t.starTier), style = FoType.body.copy(color = Fo.Gold))
                            }
                        }
                    }
                }
            } else {
                SectionLabel("Your first job offers")
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    careerOptions.forEachIndexed { i, (t, r) ->
                        PcCard(Modifier.fillMaxWidth(), highlight = careerPick == i, onClick = { careerPick = i; vm.haptics.tick() }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TeamBadge(t)
                                HGap()
                                Column(Modifier.weight(1f)) {
                                    Text(t.school, style = FoType.bodyStrong)
                                    Text("${r.longLabel} · ${t.conference}", style = FoType.small)
                                }
                                Text(prestigeStars(t.prestige), style = FoType.body.copy(color = Fo.Gold))
                            }
                        }
                    }
                }
            }
        }
        Box(Modifier.padding(14.dp)) {
            val ready = if (mode == CareerMode.PICK_ANY) teamId != null else careerPick >= 0
            BigButton("Start career", Modifier.fillMaxWidth(), gold = true, enabled = ready) {
                if (mode == CareerMode.PICK_ANY) vm.startCareer(mode, teamId!!, role, difficulty)
                else {
                    val (t, r) = careerOptions[careerPick]
                    vm.startCareer(mode, t.id, r, difficulty)
                }
            }
        }
    }
}

fun prestigeStars(p: Int): String {
    val n = ((p + 10) / 22).coerceIn(1, 5)
    return "★".repeat(n) + "☆".repeat(5 - n)
}

