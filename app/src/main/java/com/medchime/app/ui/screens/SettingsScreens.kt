package com.medchime.app.ui.screens

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medchime.app.alarm.Check
import com.medchime.app.alarm.CheckResult
import com.medchime.app.alarm.RingService
import com.medchime.app.container
import com.medchime.app.data.Profile
import com.medchime.app.data.Theme
import com.medchime.app.domain.RingRules
import com.medchime.app.ui.AppState
import com.medchime.app.ui.AppViewModel
import com.medchime.app.ui.BackHeader
import com.medchime.app.ui.BackupState
import com.medchime.app.ui.Badge
import com.medchime.app.ui.Centered
import com.medchime.app.ui.Chips
import com.medchime.app.ui.Field
import com.medchime.app.ui.Group
import com.medchime.app.ui.GroupRow
import com.medchime.app.ui.Heading
import com.medchime.app.ui.Icon
import com.medchime.app.ui.Icons
import com.medchime.app.ui.Line
import com.medchime.app.ui.PersonBadge
import com.medchime.app.ui.RedButton
import com.medchime.app.ui.TextAction
import com.medchime.app.ui.Title
import com.medchime.app.ui.colors
import com.medchime.app.ui.fullDayText
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId

/** Checks again every time the user comes back, for example from the phone's settings. */
@Composable
fun rememberChecks(): List<CheckResult> {
    val check = LocalContext.current.container.alarmCheck
    var results by remember { mutableStateOf(check.run()) }
    LifecycleResumeEffect(Unit) {
        results = check.run()
        onPauseOrDispose { }
    }
    return results
}

@Composable
fun SettingsScreen(vm: AppViewModel, app: AppState, onFamily: () -> Unit, onCheck: () -> Unit) {
    val context = LocalContext.current
    val problems = rememberChecks().count { !it.ok }
    val backup by vm.backup.collectAsStateWithLifecycle()
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { it?.let(vm::saveBackup) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::openBackup) }
    val pickSound = rememberSoundPicker { sound -> vm.change { it.copy(sound = sound) } }
    val rules = app.settings.rules

    Centered(Modifier.statusBarsPadding()) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 18.dp).padding(bottom = 24.dp), Arrangement.spacedBy(14.dp)) {
            Title("Settings", Modifier.padding(start = 4.dp, top = 22.dp))
            Group {
                GroupRow("Family", app.profiles.joinToString(", ", transform = Profile::name), onClick = onFamily)
                Line()
                val text = when (problems) { 0 -> "Everything looks good"; 1 -> "1 setting to fix"; else -> "$problems settings to fix" }
                GroupRow("Alarm check", text, onClick = onCheck, trailing = if (problems > 0) ({ Badge("Fix") }) else null)
            }
            Group {
                GroupRow("Alarm sound", soundName(app.settings.sound), onClick = { pickSound(app.settings.sound) })
                Line()
                GroupRow("Ring again", ringText(rules), onClick = { dialog = "ring" })
                Line()
                GroupRow("Hide medicine names", "On the lock screen and in notifications", trailing = {
                    Toggle(app.settings.hideNames) { on -> vm.change { it.copy(hideNames = on) } }
                })
            }
            Group {
                GroupRow("Theme", value = app.settings.theme.label, onClick = { dialog = "theme" })
                Line()
                GroupRow("Save backup", "One file with all medicines, history and photos", onClick = { save.launch("MedChime backup ${LocalDate.now()}.zip") })
                Line()
                GroupRow("Restore backup", "Replaces what is in the app now", onClick = { open.launch(arrayOf("application/zip", "application/octet-stream")) })
                BackupNote(backup)
            }
            UpdateGroup(context.container.updater)
            Text(
                "MedChime reminds you. It does not give medical advice. Do not rely on it alone if missing one dose would be dangerous. " +
                    "Your data stays on this device.",
                Modifier.padding(horizontal = 14.dp), color = colors.ink, style = MaterialTheme.typography.bodyMedium,
            )
            TextAction("Delete all data", { dialog = "delete" }, Modifier.padding(start = 4.dp), colors.danger)
        }
    }
    when (dialog) {
        "ring" -> RingDialog(rules, { dialog = null }) { new -> vm.change { it.copy(rules = new) }; dialog = null }
        "theme" -> ThemeDialog(app.settings.theme, { dialog = null }) { new -> vm.change { it.copy(theme = new) }; dialog = null }
        "delete" -> Confirm(
            "Delete all data?", "This removes every person, medicine, photo and the whole history from this device. It cannot be undone.",
            "Delete everything", { dialog = null },
        ) { dialog = null; vm.deleteEverything() }
    }
    (backup as? BackupState.Ask)?.let { ask ->
        val data = ask.ready.data
        val day = fullDayText(data.savedAt.atZone(ZoneId.systemDefault()).toLocalDate())
        Confirm(
            "Restore this backup?",
            "Saved on $day, for ${data.everything.profiles.joinToString(", ", transform = Profile::name)}, with ${data.everything.medicines.size} medicines. " +
                "It replaces everything in the app now.",
            "Restore", { vm.cancelRestore(ask.ready) },
        ) { vm.restore(ask.ready) }
    }
}

@Composable
private fun soundName(sound: String?): String {
    val context = LocalContext.current
    return remember(sound) {
        if (sound == null) "MedChime chime" else RingtoneManager.getRingtone(context, Uri.parse(sound))?.getTitle(context) ?: "Your own sound"
    }
}

/** The phone's own sound list. Its default entry is the chime. */
@Composable
private fun rememberSoundPicker(onPick: (String?) -> Unit): (String?) -> Unit {
    val chime = RingService.chime(LocalContext.current)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val picked = result.data?.let { IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java) }
        if (picked != null) onPick(picked.toString().takeIf { it != chime.toString() })
    }
    return { current ->
        launcher.launch(
            Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Alarm sound").putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, chime)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, current?.let(Uri::parse) ?: chime),
        )
    }
}

fun ringText(rules: RingRules) =
    if (rules.repeats == 0) "Rings once for a minute" else "Every ${rules.everyMinutes} minutes, up to ${rules.repeats} times"

@Composable
private fun BackupNote(state: BackupState) {
    val (text, failed) = when (state) {
        is BackupState.Working -> state.text to false
        is BackupState.Done -> state.text to state.failed
        else -> return
    }
    Text(
        text, Modifier.padding(bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
        color = if (failed) colors.danger else colors.ink, style = MaterialTheme.typography.titleSmall,
    )
}

@Composable
private fun Toggle(on: Boolean, onChange: (Boolean) -> Unit) = Switch(
    on, onChange,
    colors = SwitchDefaults.colors(
        checkedTrackColor = colors.ink, checkedThumbColor = colors.card, uncheckedTrackColor = colors.card,
        uncheckedThumbColor = colors.soft, uncheckedBorderColor = colors.soft,
    ),
    modifier = Modifier.semanticsLabel("Hide medicine names on the lock screen"),
)

@Composable
fun Confirm(title: String, text: String, action: String, onClose: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onClose, containerColor = colors.card,
    title = { Text(title, style = MaterialTheme.typography.titleLarge) }, text = { Text(text, style = MaterialTheme.typography.bodyLarge) },
    confirmButton = { TextAction(action, onConfirm, color = colors.danger) }, dismissButton = { TextAction("Cancel", onClose) },
)

@Composable
private fun RingDialog(rules: RingRules, onClose: () -> Unit, onSave: (RingRules) -> Unit) {
    var every by rememberSaveable { mutableStateOf(rules.everyMinutes) }
    var repeats by rememberSaveable { mutableStateOf(rules.repeats) }
    AlertDialog(
        onDismissRequest = onClose, containerColor = colors.card,
        title = { Text("If nobody answers", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Text("Ring again every", style = MaterialTheme.typography.bodyLarge)
                Chips(listOf(3, 5, 10, 15).map { it to "$it min" }, { it == every }, { every = it })
                Text("How many times", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge)
                Chips(listOf(0, 3, 6, 12).map { it to "$it" }, { it == repeats }, { repeats = it })
                Text("After that the dose is shown as missed.", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextAction("Save", { onSave(RingRules(every, repeats)) }) }, dismissButton = { TextAction("Cancel", onClose) },
    )
}

@Composable
private fun ThemeDialog(current: Theme, onClose: () -> Unit, onPick: (Theme) -> Unit) = AlertDialog(
    onDismissRequest = onClose, containerColor = colors.card,
    title = { Text("Theme", style = MaterialTheme.typography.titleLarge) },
    text = { Chips(Theme.entries.map { it to it.label }, { it == current }, onPick) },
    confirmButton = { TextAction("Close", onClose) },
)

@Composable
fun FamilyScreen(vm: AppViewModel, app: AppState, onBack: () -> Unit) {
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    Centered(Modifier.background(colors.sky).statusBarsPadding()) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 18.dp).padding(bottom = 24.dp), Arrangement.spacedBy(14.dp)) {
            BackHeader("Family", onBack)
            Text(
                "This device rings for everyone here. The alarm always says whose medicine it is.",
                Modifier.padding(horizontal = 6.dp), color = colors.ink, style = MaterialTheme.typography.bodyLarge,
            )
            Group {
                app.profiles.forEachIndexed { index, profile ->
                    if (index > 0) Line()
                    val count = app.medicines.count { it.profileId == profile.id && !it.archived }
                    GroupRow(
                        profile.name, if (count == 1) "1 medicine" else "$count medicines", onClick = { editing = profile.id },
                        leading = { PersonBadge(profile.name, profile.color) },
                    )
                }
            }
            RedButton("Add person", { editing = 0 })
        }
    }
    editing?.let { id -> PersonSheet(vm, app, app.profiles.firstOrNull { it.id == id }) { editing = null } }
}

@Composable
private fun PersonSheet(vm: AppViewModel, app: AppState, profile: Profile?, onClose: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(profile?.name.orEmpty()) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val taken = app.profiles.any { it.id != profile?.id && it.name.equals(name.trim(), ignoreCase = true) }
    Sheet(onClose) {
        Text(if (profile == null) "Add person" else "Edit person", style = MaterialTheme.typography.headlineSmall)
        Column(Modifier.imePadding(), Arrangement.spacedBy(12.dp)) {
            Box(Modifier.background(colors.sky, RoundedCornerShape(24.dp)).padding(14.dp)) {
                Field("Name", name, { name = it.take(30) }, error = if (taken) "Someone already has this name" else null)
            }
            if (name.isNotBlank() && !taken) {
                RedButton("Save", { vm.saveProfile((profile ?: Profile(name = "", color = app.profiles.size)).copy(name = name)); onClose() })
            }
            if (profile != null && app.profiles.size > 1) TextAction("Remove ${profile.name}", { deleting = true }, Modifier.fillMaxWidth(), colors.danger)
        }
    }
    if (deleting && profile != null) {
        val count = app.medicines.count { it.profileId == profile.id }
        Confirm(
            "Remove ${profile.name}?", "This also deletes ${if (count == 1) "1 medicine" else "$count medicines"} and the whole history of ${profile.name}. It cannot be undone.",
            "Remove", { deleting = false },
        ) { vm.deleteProfile(profile); onClose() }
    }
}

/** Also the second step of the setup, where [onDone] is set. */
@Composable
fun AlarmCheckScreen(vm: AppViewModel, onBack: (() -> Unit)?, onDone: (() -> Unit)? = null) {
    val context = LocalContext.current
    val container = context.container
    val results = rememberChecks()
    val problems = results.count { !it.ok }
    var tested by rememberSaveable { mutableStateOf(false) }
    val openSettings = { intent: Intent ->
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            context.startActivity(container.alarmCheck.appSettings()) // Some phones lack the exact page.
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        // Android stops asking after two refusals. Then only its settings page helps.
        if (!allowed) openSettings(container.alarmCheck.fix(Check.NOTIFICATIONS))
    }
    fun fix(check: Check) {
        val canAsk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !container.notifier.manager.areNotificationsEnabled()
        if (check == Check.NOTIFICATIONS && canAsk) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else openSettings(container.alarmCheck.fix(check))
    }

    Column(Modifier.fillMaxSize().background(colors.sky).statusBarsPadding()) {
        Centered(Modifier.weight(1f)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 20.dp), Arrangement.spacedBy(12.dp)) {
                if (onBack != null) BackHeader("Alarm check", onBack) else Title("Make sure alarms can ring", Modifier.padding(start = 4.dp, top = 28.dp))
                Text(
                    when (problems) { 0 -> "Your alarms are ready"; 1 -> "1 setting could stop your alarms"; else -> "$problems settings could stop your alarms" },
                    Modifier.padding(horizontal = 6.dp), color = colors.ink, style = MaterialTheme.typography.headlineSmall,
                )
                Group {
                    results.forEachIndexed { index, result ->
                        if (index > 0) Line()
                        GroupRow(
                            result.title, result.detail, leading = { CheckMark(result.ok) },
                            trailing = if (result.ok) null else ({ TextAction("Fix", { fix(result.check) }, Modifier.semanticsLabel("Fix ${result.title}"), colors.danger) }),
                        )
                    }
                }
                Text(
                    if (tested) "Lock your device now. The test alarm rings in 10 seconds." else "Then try it: start a test alarm and lock your device. It rings after 10 seconds.",
                    Modifier.padding(horizontal = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = colors.ink, style = MaterialTheme.typography.bodyLarge,
                )
                if (onDone != null) TextAction("Ring a test alarm", { tested = true; container.alarms.scheduleTest(TEST_DELAY) })
            }
        }
        Box(
            Modifier.fillMaxWidth().background(colors.navy, RoundedCornerShape(topStart = 46.dp, topEnd = 46.dp)).navigationBarsPadding().padding(22.dp, 14.dp),
            Alignment.Center,
        ) {
            if (onDone != null) RedButton(if (problems == 0) "Continue" else "Continue anyway", onDone, Modifier.widthIn(max = 560.dp))
            else RedButton("Ring a test alarm", { tested = true; container.alarms.scheduleTest(TEST_DELAY) }, Modifier.widthIn(max = 560.dp))
        }
    }
}

private val TEST_DELAY: Duration = Duration.ofSeconds(10)

@Composable
private fun CheckMark(ok: Boolean) = Box(Modifier.size(34.dp).background(if (ok) colors.ink else colors.warn, CircleShape), Alignment.Center) {
    if (ok) Icon(Icons.CHECK, colors.card, size = 20.dp) else Text("!", color = colors.warnInk, style = MaterialTheme.typography.titleLarge)
}

@Composable
fun WelcomeScreen(onNext: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(colors.sky).statusBarsPadding().imePadding()) {
        Centered(Modifier.weight(1f), maxWidth = 480.dp) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 36.dp), Arrangement.spacedBy(16.dp)) {
                Heart(Modifier.size(104.dp))
                Title("Never wonder if you took it")
                Text(
                    "MedChime rings when a medicine is due, and rings again until you answer. No account, no ads, and your data stays on this device.",
                    color = colors.ink, style = MaterialTheme.typography.bodyLarge,
                )
                Field("Who takes the first medicine?", name, { name = it.take(30) })
                Text(
                    "MedChime is a reminder, not medical advice. Do not rely on it alone if missing one dose would be dangerous.",
                    color = colors.ink, style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Box(
            Modifier.fillMaxWidth().background(colors.navy, RoundedCornerShape(topStart = 46.dp, topEnd = 46.dp)).navigationBarsPadding().padding(22.dp, 14.dp),
            Alignment.Center,
        ) {
            if (name.isBlank()) {
                Text("Type a name to start", Modifier.padding(vertical = 18.dp), color = Color.White, style = MaterialTheme.typography.titleMedium)
            } else {
                RedButton("Next", { onNext(name) }, Modifier.widthIn(max = 480.dp))
            }
        }
    }
}

/** The app icon on its own red. */
@Composable
private fun Heart(modifier: Modifier) = Box(modifier.background(Color(0xFFE23A57), RoundedCornerShape(24.dp))) {
    androidx.compose.foundation.Image(
        androidx.compose.ui.res.painterResource(com.medchime.app.R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize(),
    )
}
