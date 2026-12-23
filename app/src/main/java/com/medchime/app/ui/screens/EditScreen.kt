package com.medchime.app.ui.screens

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medchime.app.data.Form
import com.medchime.app.data.Pattern
import com.medchime.app.ui.AppState
import com.medchime.app.ui.AppViewModel
import com.medchime.app.ui.BackHeader
import com.medchime.app.ui.Centered
import com.medchime.app.ui.Chips
import com.medchime.app.ui.Draft
import com.medchime.app.ui.Field
import com.medchime.app.ui.Heading
import com.medchime.app.ui.Icon
import com.medchime.app.ui.Icons
import com.medchime.app.ui.LocalIs24Hour
import com.medchime.app.ui.Message
import com.medchime.app.ui.PickField
import com.medchime.app.ui.Pill
import com.medchime.app.ui.PillColors
import com.medchime.app.ui.RedButton
import com.medchime.app.ui.TextAction
import com.medchime.app.ui.colors
import com.medchime.app.ui.fullDayText
import com.medchime.app.ui.timeText
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun EditScreen(vm: AppViewModel, app: AppState, onDone: () -> Unit) {
    val saved by vm.draft.collectAsStateWithLifecycle()
    val draft = saved ?: return
    var options by rememberSaveable { mutableStateOf(false) }
    fun edit(change: Draft.() -> Draft) { vm.draft.value = vm.draft.value?.change() }
    fun error(text: String?) = text.takeIf { draft.showErrors }

    Column(Modifier.fillMaxSize().background(colors.sky).statusBarsPadding().imePadding()) {
        Centered(Modifier.weight(1f)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 24.dp), Arrangement.spacedBy(14.dp)) {
                BackHeader(if (draft.original == null) "Add medicine" else "Edit medicine", onDone, Icons.CLOSE, "Cancel")
                PhotoPicker(vm, draft)
                Field("Medicine name", draft.name, { edit { copy(name = it.take(80)) } }, error = error(draft.nameError))
                Labelled("Type") { Chips(Form.entries.map { it to it.label }, { it == draft.form }, { edit { copy(form = it) } }) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Field("Strength", draft.strength, { edit { copy(strength = it.take(40)) } }, Modifier.weight(1f))
                    Field("Each dose", draft.amount, { edit { copy(amount = it.take(8)) } }, Modifier.weight(1f), number = true, suffix = draft.form.many, error = error(draft.amountError))
                }
                // Fixed once saved: the history belongs to the person who took it.
                if (app.profiles.size > 1 && draft.original == null) {
                    Labelled("Who takes it") { Chips(app.profiles.map { it.id to it.name }, { it == draft.profileId }, { edit { copy(profileId = it) } }) }
                }
                When(draft, ::error, ::edit)
                TextAction(if (options) "Fewer options" else "More options", { options = !options })
                if (options || (draft.showErrors && draft.hasOptionErrors)) Options(draft, ::error, ::edit)
            }
        }
        Box(
            Modifier.fillMaxWidth().background(colors.navy, RoundedCornerShape(topStart = 46.dp, topEnd = 46.dp)).navigationBarsPadding().padding(horizontal = 22.dp, vertical = 14.dp),
            Alignment.Center,
        ) { RedButton("Save medicine", { if (vm.saveDraft()) onDone() }, Modifier.widthIn(max = 560.dp)) }
    }
}

@Composable
private fun Labelled(label: String, error: String? = null, content: @Composable () -> Unit) = Column {
    Text(label, Modifier.padding(bottom = 6.dp), color = colors.ink, style = MaterialTheme.typography.bodyMedium)
    content()
    if (error != null) Text(error, Modifier.padding(top = 6.dp), color = colors.danger, style = MaterialTheme.typography.titleSmall)
}

@Composable
private fun When(draft: Draft, error: (String?) -> String?, edit: (Draft.() -> Draft) -> Unit) {
    var picking by rememberSaveable { mutableStateOf<Int?>(null) }
    val patterns = listOf(Pattern.DAILY to "Every day", Pattern.WEEKDAYS to "Some days", Pattern.INTERVAL to "Every few days", Pattern.AS_NEEDED to "When needed")
    Labelled("When") { Chips(patterns, { it == draft.pattern }, { edit { copy(pattern = it) } }) }
    if (draft.pattern == Pattern.WEEKDAYS) {
        Labelled("Days", error(draft.daysError)) {
            Chips(DayOfWeek.entries.map { it to it.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) }, { it in draft.weekdays }, {
                edit { copy(weekdays = if (it in weekdays) weekdays - it else weekdays + it) }
            })
        }
    }
    if (draft.pattern == Pattern.INTERVAL) {
        Field("Days between doses, counted from the first day", draft.interval, { edit { copy(interval = it.take(2)) } }, number = true, suffix = "days", error = error(draft.intervalError))
    }
    if (draft.pattern == Pattern.AS_NEEDED) {
        Text("No alarm. You log a dose when you take one.", color = colors.ink, style = MaterialTheme.typography.bodyLarge)
        return
    }
    Labelled("Times", error(draft.timesError)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            draft.times.forEachIndexed { index, time ->
                Surface(onClick = { picking = index }, shape = RoundedCornerShape(18.dp), color = colors.card, contentColor = colors.ink) {
                    Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        val text = timeText(time, LocalIs24Hour.current)
                        Text(text, style = MaterialTheme.typography.bodyLarge)
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { edit { copy(times = times.filterIndexed { i, _ -> i != index }) } }
                                .semantics { contentDescription = "Remove $text" },
                            Alignment.Center,
                        ) { Icon(Icons.CLOSE, colors.soft, size = 18.dp) }
                    }
                }
            }
            if (draft.times.size < MAX_TIMES) TextAction("Add time", { picking = -1 })
        }
    }
    picking?.let { index ->
        val start = draft.times.getOrNull(index) ?: draft.times.lastOrNull()?.plusHours(4) ?: LocalTime.of(8, 0)
        TimeDialog(if (index < 0) "Add a time" else "Change the time", start, { picking = null }) { time ->
            edit { copy(times = (times.filterIndexed { i, _ -> i != index } + time).distinct().sorted()) }
            picking = null
        }
    }
}

private const val MAX_TIMES = 12

@Composable
private fun Options(draft: Draft, error: (String?) -> String?, edit: (Draft.() -> Draft) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    Field("Note, for example “with food”", draft.note, { edit { copy(note = it.take(120)) } })
    if (draft.photo == null) {
        Labelled("Colour") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PillColors.forEachIndexed { index, (name, color) ->
                    val on = index == draft.color
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).clickable { edit { copy(color = index) } }
                            .semantics { contentDescription = name; selected = on }
                            .border(if (on) 3.dp else 0.dp, if (on) colors.ink else color, CircleShape).padding(6.dp)
                            .background(color, CircleShape),
                    )
                }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PickField("First day", fullDayText(draft.startDay), { picking = "start" }, Modifier.weight(1f))
        PickField("Last day", draft.endDay?.let(::fullDayText) ?: "No end", { picking = "end" }, Modifier.weight(1f))
    }
    error(draft.endError)?.let { Text(it, color = colors.danger, style = MaterialTheme.typography.titleSmall) }

    Heading("Refill reminder", Modifier.padding(top = 0.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Field("In stock", draft.stock, { edit { copy(stock = it.take(8)) } }, Modifier.weight(1f), number = true, suffix = draft.form.many, error = error(draft.stockError))
        val unit = if (draft.pattern == Pattern.AS_NEEDED) draft.form.many else "days"
        Field("Warn when left", draft.refillAt, { edit { copy(refillAt = it.take(3)) } }, Modifier.weight(1f), number = true, suffix = unit, error = error(draft.refillError))
    }

    Heading("Double-dose guard")
    Text(
        "Copy these from the label or ask your doctor. MedChime never fills them in, and warns only if they are set.",
        color = colors.ink, style = MaterialTheme.typography.bodyMedium,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Field("Shortest gap", draft.gapHours, { edit { copy(gapHours = it.take(5)) } }, Modifier.weight(1f), number = true, suffix = "hours", error = error(draft.gapError))
        Field("Most in 24 hours", draft.dailyMax, { edit { copy(dailyMax = it.take(2)) } }, Modifier.weight(1f), number = true, suffix = "doses", error = error(draft.maxError))
    }
    picking?.let { which ->
        val isStart = which == "start"
        DayDialog(
            (if (isStart) draft.startDay else draft.endDay) ?: draft.startDay.plusDays(6), { picking = null },
            onClear = if (isStart) null else ({ edit { copy(endDay = null) }; picking = null }),
        ) { day ->
            edit { if (isStart) copy(startDay = day) else copy(endDay = day) }
            picking = null
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayDialog(start: LocalDate, onClose: () -> Unit, onClear: (() -> Unit)? = null, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(start.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextAction("OK", { state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate()) } })
        },
        dismissButton = {
            Row {
                if (onClear != null) TextAction("No end", onClear)
                TextAction("Cancel", onClose)
            }
        },
    ) { DatePicker(state, Modifier.verticalScroll(rememberScrollState()), title = null) }
}

@Composable
private fun PhotoPicker(vm: AppViewModel, draft: Draft) {
    val context = LocalContext.current
    var asking by rememberSaveable { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(vm::addPhoto) }
    val file = File(context.cacheDir, "shared/pill.jpg")
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) vm.addPhoto(Uri.fromFile(file), temporary = file) else file.delete() }
    fun close(work: () -> Unit) { asking = false; work() }

    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(46.dp)).clickable(role = Role.Button) { asking = true },
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        if (draft.photo == null) {
            Box(Modifier.size(84.dp).background(colors.card, CircleShape), Alignment.Center) { Icon(Icons.CAMERA, colors.ink, size = 34.dp) }
        } else {
            Pill(draft.form, draft.color, draft.photo, 84.dp)
        }
        Column {
            Text(if (draft.photo == null) "Add a photo of the pill" else "Change the photo", color = colors.ink, style = MaterialTheme.typography.titleMedium)
            Text("You’ll see it when the alarm rings", color = colors.ink, style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (!asking) return
    Sheet({ asking = false }) {
        Text("Photo of the pill", style = MaterialTheme.typography.headlineSmall)
        RedButton("Take a photo", {
            close {
                file.parentFile?.mkdirs()
                try {
                    camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", file))
                } catch (_: ActivityNotFoundException) {
                    vm.message.value = Message("This device has no camera app. Choose a photo instead.", number = System.nanoTime())
                }
            }
        })
        com.medchime.app.ui.SideButton("Choose a photo", {
            close { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        }, color = colors.sky, contentColor = colors.ink)
        if (draft.photo != null) TextAction("Remove photo", { close { vm.removePhoto() } }, Modifier.fillMaxWidth(), colors.danger)
    }
}
