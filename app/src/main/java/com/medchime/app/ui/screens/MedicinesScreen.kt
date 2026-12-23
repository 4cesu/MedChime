package com.medchime.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medchime.app.data.Medicine
import com.medchime.app.data.Pattern
import com.medchime.app.data.doseAt
import com.medchime.app.domain.stockLeft
import com.medchime.app.ui.AppState
import com.medchime.app.ui.AppViewModel
import com.medchime.app.ui.Badge
import com.medchime.app.ui.Heading
import com.medchime.app.ui.LocalIs24Hour
import com.medchime.app.ui.Pill
import com.medchime.app.ui.RedButton
import com.medchime.app.ui.SideButton
import com.medchime.app.ui.TextAction
import com.medchime.app.ui.Title
import com.medchime.app.ui.amountText
import com.medchime.app.ui.colors
import com.medchime.app.ui.dayText
import com.medchime.app.ui.isTight
import com.medchime.app.ui.scheduleText
import java.time.LocalDate

@Composable
fun MedicinesScreen(vm: AppViewModel, app: AppState, onAdd: () -> Unit, onOpen: (Medicine) -> Unit) {
    val person by vm.person.collectAsStateWithLifecycle()
    val chosen = person.takeIf { id -> app.profiles.any { it.id == id } }
    val mine = app.medicines.filter { chosen == null || it.profileId == chosen }
    val current = mine.filter { !it.archived }
    val stopped = mine.filter(Medicine::archived)
    val full: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    Column(Modifier.fillMaxSize().statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        LazyVerticalGrid(
            GridCells.Adaptive(330.dp), Modifier.weight(1f).widthIn(max = 1000.dp).padding(horizontal = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            item(span = full) {
                Column(Modifier.padding(bottom = 8.dp)) {
                    Title("Medicines", Modifier.padding(top = 22.dp, bottom = 12.dp))
                    PeopleChips(app.profiles, person) { vm.person.value = it }
                }
            }
            if (current.isEmpty()) {
                item(span = full) {
                    Text("No medicines yet. Add one, and MedChime will remind you.", Modifier.padding(vertical = 20.dp), color = colors.ink, style = MaterialTheme.typography.bodyLarge)
                }
            }
            items(current, key = Medicine::id) { MedicineRow(app, it) { onOpen(it) } }
            if (stopped.isNotEmpty()) item(span = full) { Heading("Stopped") }
            items(stopped, key = Medicine::id) { MedicineRow(app, it) { onOpen(it) } }
        }
        RedButton("Add medicine", onAdd, Modifier.navigationBarsPadding().padding(horizontal = 22.dp, vertical = 12.dp).widthIn(max = 480.dp))
    }
}

@Composable
private fun MedicineRow(app: AppState, medicine: Medicine, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 76.dp).padding(vertical = 8.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Pill(medicine.form, medicine.color, medicine.photo, 58.dp, background = colors.card)
        Column(Modifier.weight(1f)) {
            Text(medicine.name, color = colors.ink, style = MaterialTheme.typography.titleMedium)
            val who = app.person(medicine.profileId).takeIf { app.profiles.size > 1 }
            val until = medicine.endDay?.let { "until ${dayText(it)}" }
            Text(listOfNotNull(who, scheduleText(medicine, LocalIs24Hour.current), until).joinToString(", "), color = colors.ink, style = MaterialTheme.typography.bodyMedium)
            if (isTight()) MedicineState(medicine)
        }
        if (!isTight()) MedicineState(medicine)
    }
}

@Composable
private fun MedicineState(medicine: Medicine) {
    val left = medicine.stockLeft()
    when {
        medicine.archived -> Unit
        medicine.paused -> Badge("Paused")
        left?.low == true -> Badge(left.text)
        left != null -> Text(left.text, color = colors.ink, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
fun MedicineSheet(vm: AppViewModel, app: AppState, medicine: Medicine, onEdit: () -> Unit, onClose: () -> Unit) {
    fun act(work: () -> Unit) { work(); onClose() }
    Sheet(onClose) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill(medicine.form, medicine.color, medicine.photo, 92.dp, background = colors.sky)
            Column {
                Text(medicine.name, style = MaterialTheme.typography.headlineSmall)
                val facts = listOf(medicine.strength, amountText(medicine.amount, medicine.form), "for ${app.person(medicine.profileId)}")
                Text(facts.filter(String::isNotBlank).joinToString(", "), color = colors.soft, style = MaterialTheme.typography.bodyLarge)
                Text(scheduleText(medicine, LocalIs24Hour.current), color = colors.soft, style = MaterialTheme.typography.bodyLarge)
            }
        }
        if (medicine.note.isNotBlank()) Text(medicine.note, style = MaterialTheme.typography.bodyLarge)
        medicine.stock?.let { Text("${amountText(it, medicine.form)} in stock", style = MaterialTheme.typography.bodyLarge) }
        if (!medicine.hasLimits) {
            Text("Double-dose guard is off. No gap or daily limit was entered.", color = colors.soft, style = MaterialTheme.typography.bodyMedium)
        }
        if (medicine.archived) {
            Text("Stopped. Its history is kept.", style = MaterialTheme.typography.bodyLarge)
            RedButton("Start again", { act { vm.setArchived(medicine, false) } })
            return@Sheet
        }
        if (medicine.pattern == Pattern.AS_NEEDED && medicine.active) {
            RedButton("Log a dose now", { act { vm.take(listOf(medicine.doseAt(null, LocalDate.now()))) } })
            SideButton("Edit", onEdit, color = colors.sky, contentColor = colors.ink)
        } else {
            RedButton("Edit", onEdit)
        }
        SideButton(if (medicine.paused) "Resume reminders" else "Pause reminders", { act { vm.setPaused(medicine, !medicine.paused) } }, color = colors.sky, contentColor = colors.ink)
        TextAction("Stop this medicine", { act { vm.setArchived(medicine, true) } }, Modifier.fillMaxWidth(), colors.danger)
    }
}
