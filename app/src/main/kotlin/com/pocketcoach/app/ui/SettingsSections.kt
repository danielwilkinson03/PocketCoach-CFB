package com.pocketcoach.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppPrefs
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.reminder.DailyReminder
import com.pocketcoach.engine.exhibition.StreakReminder

/** Text size and colorblind-safe colors. Phone-wide (not per save), so it's on the title screen and the Career tab. */
@Composable
fun AccessibilityCard(vm: AppViewModel) {
    PcCard(Modifier.fillMaxWidth()) {
        Text("Text size", style = FoType.small)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 4.dp)) {
            AppPrefs.TEXT_SIZES.forEach { (scale, label) ->
                MiniChip(label, A11y.textScale == scale, Modifier.weight(1f)) { vm.haptics.tick(); vm.prefs.setTextScale(scale) }
            }
        }
        Text("Adds to your phone's own font size setting.", style = FoType.small.copy(color = Fo.Muted))
        Gap(6.dp)
        ToggleRow("Colorblind-friendly colors", A11y.colorblind) { on -> vm.prefs.setColorblind(on) }
        Text(
            if (A11y.colorblind) "Play art uses colors every common type of colorblindness can tell apart, plus shapes " +
                "(filled first read, solid/dashed/dotted zones). Good and bad results show in blue and orange."
            else "Swaps red and green for colors everyone can tell apart, and adds shapes to the play art.",
            style = FoType.small.copy(color = Fo.Muted),
        )
    }
}

/**
 * Sound and vibration. Phone-wide (not per save, since December 2026), so the same card sits on the title
 * screen (for exhibitions, scenarios and Historic Moments) and in the Career tab's settings.
 */
@Composable
fun SoundCard(vm: AppViewModel) {
    val prefs = vm.prefs
    PcCard(Modifier.fillMaxWidth()) {
        ToggleRow("Vibration", prefs.vibration) { on -> prefs.saveVibration(on); vm.applyAudio() }
        ToggleRow("Crowd and band sound", prefs.sound) { on -> prefs.saveSound(on); vm.applyAudio() }
        // While dragging only the live sound changes; the setting is saved once, when the finger lifts.
        var crowd by remember(prefs.crowdVolume) { mutableFloatStateOf(prefs.crowdVolume / 100f) }
        var band by remember(prefs.bandVolume) { mutableFloatStateOf(prefs.bandVolume / 100f) }
        Text("Crowd volume", style = FoType.small)
        Slider(value = crowd, onValueChange = { f -> crowd = f; vm.sound.crowdVolume = f },
            onValueChangeFinished = { prefs.saveCrowdVolume((crowd * 100).toInt()); vm.applyAudio() },
            colors = SliderDefaults.colors(thumbColor = Fo.Gold, activeTrackColor = Fo.Gold))
        Text("Band volume", style = FoType.small)
        Slider(value = band, onValueChange = { f -> band = f; vm.sound.bandVolume = f },
            onValueChangeFinished = { prefs.saveBandVolume((band * 100).toInt()); vm.applyAudio() },
            colors = SliderDefaults.colors(thumbColor = Fo.Gold, activeTrackColor = Fo.Gold))
        Text("These apply on this phone to every career and to quick games.", style = FoType.small.copy(color = Fo.Muted))
    }
    Gap(8.dp)
    BoothCard(vm)
}

/** The stadium PA announcer and the radio play-by-play: show either one under the field, and pick one to hear out loud. */
@Composable
fun BoothCard(vm: AppViewModel) {
    val prefs = vm.prefs
    PcCard(Modifier.fillMaxWidth()) {
        ToggleRow("Stadium PA announcer", prefs.paAnnouncer) { on -> prefs.saveBooth(pa = on) }
        Text("The home team's PA: first-down calls, touchdown calls and each school's real chants and traditions.", style = FoType.small.copy(color = Fo.Muted))
        ToggleRow("Radio play-by-play", prefs.radioCall) { on -> prefs.saveBooth(radio = on) }
        Text("Your school's radio call of every snap. Yes, he's a homer.", style = FoType.small.copy(color = Fo.Muted))
        Gap(6.dp)
        Text("Read aloud", style = FoType.small)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 4.dp)) {
            listOf(AppPrefs.VOICE_OFF to "Off", AppPrefs.VOICE_PA to "PA", AppPrefs.VOICE_RADIO to "Radio").forEach { (v, label) ->
                MiniChip(label, prefs.boothVoice == v, Modifier.weight(1f)) {
                    vm.haptics.tick()
                    prefs.saveBooth(voice = v)
                    when (v) {
                        AppPrefs.VOICE_PA -> vm.announcer.say("Welcome to the ballgame!", pa = true)
                        AppPrefs.VOICE_RADIO -> vm.announcer.say("Here we go, it's a beautiful day for football.", pa = false)
                        else -> vm.announcer.stop()
                    }
                }
            }
        }
        Text("Uses your phone's built-in voice. It works offline.", style = FoType.small.copy(color = Fo.Muted))
    }
}

/** Career tab: save a copy of this career to a file the player chooses (Drive, Downloads, etc.). */
@Composable
fun BackupToFileButton(vm: AppViewModel, fileName: String) {
    var note by rememberSaveable { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) note = if (vm.exportTo(uri)) "Backup saved." else "Couldn't save the backup. Try another place."
    }
    SmallButton("Back up this career to a file", Modifier.fillMaxWidth()) { launcher.launch(fileName) }
    note?.let { Text(it, style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(top = 4.dp)) }
}

/** Title screen: load a backup file into the first empty slot (a retired coach's backup goes to the Retired section). */
@Composable
fun RestoreFromFileButton(vm: AppViewModel) {
    var note by rememberSaveable { mutableStateOf<String?>(null) }
    val target = vm.slots.indexOfFirst { it == null }.let { if (it < 0) null else it + 1 }
    val before = vm.retired.size
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            note = vm.importFrom(uri, target) ?: if (vm.retired.size > before) "Restored into the Retired section." else "Restored into slot $target."
        }
    }
    SmallButton("Restore a career from a backup file", Modifier.fillMaxWidth()) {
        launcher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
    }
    note?.let { Text(it, style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(top = 4.dp)) }
}

/**
 * The optional daily phone reminder for the Historic Moment streak: on/off and the time. Phone-wide, so it sits
 * with the other phone settings on the title screen and in the Career tab. On Android 13+ turning it on asks
 * for permission to post notifications; if that's refused the reminder stays off and a button opens the
 * phone's notification settings for the app.
 */
@Composable
fun ReminderCard(vm: AppViewModel) {
    val prefs = vm.prefs
    val context = androidx.compose.ui.platform.LocalContext.current
    var blocked by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        blocked = !granted
        vm.setReminder(on = granted)
    }
    PcCard(Modifier.fillMaxWidth()) {
        ToggleRow("Daily Historic Moment reminder", prefs.reminderOn) { on ->
            when {
                !on -> { blocked = false; vm.setReminder(on = false) }
                DailyReminder.canNotify(context) -> { blocked = false; vm.setReminder(on = true) }
                android.os.Build.VERSION.SDK_INT >= 33 -> ask.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                else -> blocked = true
            }
        }
        if (prefs.reminderOn) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 4.dp)) {
                SmallButton("− 15 min") { vm.haptics.tick(); vm.setReminder(minute = StreakReminder.shift(prefs.reminderMinute, -1)) }
                Text(StreakReminder.label(prefs.reminderMinute), style = FoType.bodyStrong, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.weight(1f))
                SmallButton("+ 15 min") { vm.haptics.tick(); vm.setReminder(minute = StreakReminder.shift(prefs.reminderMinute, 1)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 4.dp)) {
                listOf(8 * 60 to "Morning", 12 * 60 to "Noon", 19 * 60 to "Evening", 21 * 60 to "Night").forEach { (m, label) ->
                    MiniChip(label, prefs.reminderMinute == m, Modifier.weight(1f)) { vm.haptics.tick(); vm.setReminder(minute = m) }
                }
            }
        }
        Text(
            if (prefs.reminderOn) "One notification a day at this time, only if you haven't played today's moment yet. Tap it to jump straight in."
            else "Get one notification a day if you haven't played today's moment yet, so your streak doesn't slip.",
            style = FoType.small.copy(color = Fo.Muted),
        )
        if (blocked || (prefs.reminderOn && !DailyReminder.canNotify(context))) {
            Gap(6.dp)
            Text("Notifications are turned off for this app on your phone, so the reminder can't show.",
                style = FoType.small.copy(color = Fo.Bad))
            SmallButton("Open notification settings", Modifier.fillMaxWidth().padding(top = 4.dp)) {
                val i = android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                runCatching { context.startActivity(i) }
            }
        }
    }
}
