package com.medchime.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.medchime.app.data.Dose
import com.medchime.app.data.TakeResult
import com.medchime.app.domain.DoseItem
import com.medchime.app.domain.DoseState
import com.medchime.app.ui.AppViewModel
import com.medchime.app.ui.Field
import com.medchime.app.ui.LocalIs24Hour
import com.medchime.app.ui.Pill
import com.medchime.app.ui.RedButton
import com.medchime.app.ui.SideButton
import com.medchime.app.ui.TextAction
import com.medchime.app.ui.colors
import com.medchime.app.ui.dayText
import com.medchime.app.ui.doseText
import com.medchime.app.ui.durationText
import com.medchime.app.ui.timeText
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

fun Modifier.semanticsLabel(label: String) = semantics(mergeDescendants = true) { contentDescription = label }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 46.dp, topEnd = 46.dp), containerColor = colors.card, contentColor = colors.ink, sheetMaxWidth = 560.dp,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 18.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp), content = content,
        )
    }
}

@Composable
private fun DoseTitle(item: DoseItem, person: String) = Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
    Pill(item.dose.form, item.medicine?.color ?: 0, item.medicine?.photo, 76.dp, background = colors.sky)
    Column {
        Text(item.dose.name, style = MaterialTheme.typography.headlineSmall)
        Text("${doseText(item.dose)}, for $person", color = colors.soft, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Everything that can be done with one dose. */
@Composable
fun DoseSheet(vm: AppViewModel, item: DoseItem, person: String, onClose: () -> Unit) {
    val dose = item.dose
    var skipping by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var note by rememberSaveable { mutableStateOf(dose.note) }
    fun act(work: () -> Unit) { work(); onClose() }
    val answered = item.state == DoseState.TAKEN || item.state == DoseState.SKIPPED
    val planned = dose.planned?.let { "${dayText(dose.day)}, ${timeText(it.toLocalTime(), LocalIs24Hour.current)}" }

    Sheet(onClose) {
        DoseTitle(item, person)
        Text(
            listOfNotNull(planned, stateText(item)).joinToString(": "),
            style = MaterialTheme.typography.titleMedium,
        )
        item.medicine?.note?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
        if (item.state == DoseState.MISSED) {
            Text(
                "Not sure whether to take a missed dose? Check the leaflet or ask your doctor or pharmacist.",
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        if (skipping || answered) {
            Field(if (skipping) "Reason (optional)" else "Note", note, { note = it.take(200) })
        }
        when {
            skipping -> {
                RedButton("Skip this dose", { act { vm.skip(listOf(dose), note) } })
                TextAction("Cancel", { skipping = false }, Modifier.fillMaxWidth())
            }
            answered -> {
                if (note.trim() != dose.note) RedButton("Save note", { act { vm.setNote(dose, note) } })
                if (item.state == DoseState.TAKEN) SideButton("Change the time", { picking = true }, color = colors.sky, contentColor = colors.ink)
                SideButton(if (item.state == DoseState.TAKEN) "It was not taken" else "It was not skipped", { act { vm.undo(listOf(dose.id)) } }, color = colors.sky, contentColor = colors.ink)
            }
            else -> {
                RedButton(if (item.state == DoseState.LATER) "Take it now, early" else "Taken now", { act { vm.take(listOf(dose)) } })
                if (item.state != DoseState.LATER) SideButton("Taken at another time", { picking = true }, color = colors.sky, contentColor = colors.ink)
                if (item.state == DoseState.DUE) SideButton("Snooze 10 min", { act { vm.snooze(listOf(dose)) } }, color = colors.sky, contentColor = colors.ink)
                TextAction("Skip this dose", { skipping = true }, Modifier.fillMaxWidth())
            }
        }
    }
    if (picking) TakenTimeDialog(dose, onClose = { picking = false }) { at ->
        act { if (item.state == DoseState.TAKEN) vm.setTakenTime(dose, at) else vm.take(listOf(dose), at) }
    }
}

@Composable
private fun TakenTimeDialog(dose: Dose, onClose: () -> Unit, onPick: (Instant) -> Unit) {
    val zone = ZoneId.systemDefault()
    var error by remember { mutableStateOf<String?>(null) }
    val start = (dose.answeredAt ?: Instant.now()).atZone(zone).toLocalTime()
    TimeDialog("When was it taken?", start, onClose, error) { time ->
        val now = Instant.now()
        val at = takenInstant(dose, time, zone, now)
        if (at > now) error = "That time has not come yet" else onPick(at)
    }
}

/**
 * Only a time was picked, so the day has to be worked out: the first one that is not in the future
 * and not much before the plan. That also covers midnight and doses logged the next morning.
 */
fun takenInstant(dose: Dose, time: LocalTime, zone: ZoneId, now: Instant): Instant {
    val same = dose.day.atTime(time)
    val planned = dose.planned ?: return same.atZone(zone).toInstant()
    val likely = listOf(same.minusDays(1), same, same.plusDays(1))
        .firstOrNull { it >= planned.minusHours(MOST_HOURS_EARLY) && it.atZone(zone).toInstant() <= now }
    return (likely ?: same).atZone(zone).toInstant()
}

private const val MOST_HOURS_EARLY = 6L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(title: String, start: LocalTime, onClose: () -> Unit, error: String? = null, onPick: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(start.hour, start.minute, LocalIs24Hour.current)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                // The clock face needs height. Short windows get the typed version.
                if (LocalConfiguration.current.screenHeightDp >= 560) TimePicker(state) else TimeInput(state)
                if (error != null) Text(error, color = colors.danger, style = MaterialTheme.typography.titleSmall)
            }
        },
        confirmButton = { TextAction("OK", { onPick(LocalTime.of(state.hour, state.minute)) }) },
        dismissButton = { TextAction("Cancel", onClose) },
        containerColor = colors.card,
    )
}

/** The double-dose guard. The big button is the safe one. */
@Composable
fun WarningSheet(warned: TakeResult.Warned, item: DoseItem, person: String, hideNames: Boolean, onAnswer: (Boolean) -> Unit) {
    val warning = warned.warning
    val zone = ZoneId.systemDefault()
    val is24Hour = LocalIs24Hour.current
    fun clock(at: Instant): String {
        val local = at.atZone(zone)
        val today = local.toLocalDate() == java.time.LocalDate.now(zone)
        return timeText(local.toLocalTime(), is24Hour) + if (today) "" else " on ${dayText(local.toLocalDate())}"
    }
    Sheet({ onAnswer(false) }) {
        if (hideNames) Text("Medicine for $person", style = MaterialTheme.typography.headlineSmall) else DoseTitle(item, person)
        val ago = Duration.between(warning.last, Instant.now()).coerceAtLeast(Duration.ZERO)
        Text(
            if (ago.toMinutes() < 1) "Taken just now" else "Taken ${durationText(ago)} ago",
            Modifier.padding(top = 6.dp).widthIn(max = 480.dp), style = MaterialTheme.typography.headlineMedium,
        )
        if (warning.gapEnds != null) {
            Text("$person’s last dose was at ${clock(warning.last)}. The gap you set ends at ${clock(warning.gapEnds)}.", style = MaterialTheme.typography.bodyLarge)
        }
        if (warning.max != null) {
            Text("${warning.takenInWindow} taken in the last 24 hours. The most you set is ${warning.max}.", style = MaterialTheme.typography.bodyLarge)
        }
        RedButton("Don’t log a dose", { onAnswer(false) }, Modifier.padding(top = 8.dp))
        TextAction("Log it anyway", { onAnswer(true) }, Modifier.fillMaxWidth())
    }
}
