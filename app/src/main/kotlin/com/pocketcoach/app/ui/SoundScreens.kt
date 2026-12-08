package com.pocketcoach.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.app.SoundBank

/** Settings rows under the sound card: add your own school sounds, and who made the bundled recordings. */
@Composable
fun SoundLinks(vm: AppViewModel, back: Screen) {
    val bank = vm.sound.bank
    val bundled = bank.manifest.fight.size
    PcCard(Modifier.fillMaxWidth(), onClick = { vm.go(Screen.MySounds(back)) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("School songs and chants", style = FoType.bodyStrong)
                Text(
                    "$bundled schools have a real fight song built in. Add your own fight song, chants or crowd for any school.",
                    style = FoType.small,
                )
            }
            LineIcon(LineIcons.Chevron, Fo.Muted, 16.dp)
        }
    }
}

/** Pick a school, then add or remove its fight song, chants and crowd recording. Files stay on this phone. */
@Composable
fun MySoundsScreen(vm: AppViewModel, back: Screen) {
    val bank = vm.sound.bank
    var team by rememberSaveable { mutableStateOf(vm.career?.userTeamId ?: vm.prefs.iconTeam) }
    var conf by rememberSaveable { mutableStateOf(vm.career?.userTeam?.conference ?: topConference(vm.pack)) }
    val confs = remember { vm.pack.teams.map { it.conference }.distinct() }
    var changed by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(SoundBank.MyKind.FIGHT) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val t = team
        if (uri != null && t != null) {
            note = if (bank.addMine(t, adding, uri)) "Added. You'll hear it at this school's next game." else "That file couldn't be played. Try an MP3, M4A, OGG or WAV file."
            vm.sound.unload()
            changed++
        }
    }
    val withMine = remember(changed) { bank.teamsWithMine() }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("School songs and chants", onBack = { vm.go(back) })
        LazyColumn(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                Gap(10.dp)
                Text(
                    "The game plays a school's real fight song after scores when it has a recording. Add your own for any school: " +
                        "its fight song, up to six chants (the home crowd chants them when its defense needs a stop), and a crowd recording. " +
                        "Files are copied into the app and stay on this phone.",
                    style = FoType.small,
                )
                SectionLabel("Pick a school")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    confs.forEach { cf -> SmallButton(cf, selected = conf == cf) { conf = cf } }
                }
            }
            items(vm.pack.teams.filter { it.conference == conf }.sortedBy { it.school }, key = { it.id }) { t ->
                val built = bank.manifest.fight[t.id]
                PcCard(Modifier.fillMaxWidth(), highlight = team == t.id, onClick = { team = t.id; note = null }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(t.school, style = FoType.bodyStrong)
                            Text(
                                listOfNotNull(built?.let { "Built in: ${it.title}" }, if (t.id in withMine) "Your sounds added" else null)
                                    .joinToString(" · ").ifEmpty { "No recordings yet" },
                                style = FoType.small,
                            )
                        }
                    }
                }
            }
            team?.let { id -> vm.pack.teams.firstOrNull { it.id == id } }?.let { t ->
                item(key = "edit-${t.id}-$changed") {
                    SectionLabel("${t.school} sounds")
                    note?.let { Text(it, style = FoType.small.copy(color = Fo.Accent)); Gap(6.dp) }
                    SoundBank.MyKind.entries.forEach { kind ->
                        val files = bank.myFiles(t.id, kind)
                        PcCard(Modifier.fillMaxWidth()) {
                            Text(kind.label, style = FoType.bodyStrong)
                            val builtIn = if (kind == SoundBank.MyKind.FIGHT) bank.manifest.fight[t.id] else null
                            if (files.isEmpty()) {
                                Text(
                                    builtIn?.let { "Using the built-in recording: ${it.title}." } ?: when (kind) {
                                        SoundBank.MyKind.FIGHT -> "None yet. The band plays a short riff instead."
                                        SoundBank.MyKind.CHANT -> "None yet. The crowd uses general cheers."
                                        SoundBank.MyKind.CROWD -> "None yet. Uses the general stadium crowd."
                                    },
                                    style = FoType.small,
                                )
                            }
                            files.forEach { f ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(bank.displayName(f), style = FoType.small, modifier = Modifier.weight(1f))
                                    SmallButton("Remove") { bank.removeMine(f); vm.sound.unload(); changed++ }
                                }
                            }
                            Gap(6.dp)
                            val label = if (files.size >= kind.max) "Replace" else "Add a file"
                            SmallButton(label, Modifier.fillMaxWidth()) {
                                adding = kind
                                launcher.launch(arrayOf("audio/*"))
                            }
                        }
                        Gap(6.dp)
                    }
                    Text(
                        "Fight songs play up to 75 seconds (about 25 after a touchdown), chants up to 15, crowd recordings loop.",
                        style = FoType.small.copy(color = Fo.Muted),
                    )
                }
            }
            item {
                SectionLabel("Credits for the built-in recordings")
                bank.manifest.credits.forEach { c ->
                    Text("${c.title}: ${c.author}. ${c.license}.", style = FoType.small)
                    Gap(3.dp)
                }
                Gap(16.dp)
            }
        }
    }
}
