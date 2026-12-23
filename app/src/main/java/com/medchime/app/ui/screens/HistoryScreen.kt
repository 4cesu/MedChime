package com.medchime.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medchime.app.data.Dose
import com.medchime.app.domain.DoseItem
import com.medchime.app.domain.Totals
import com.medchime.app.domain.sortTime
import com.medchime.app.domain.stateAt
import com.medchime.app.domain.totals
import com.medchime.app.ui.AppState
import com.medchime.app.ui.AppViewModel
import com.medchime.app.ui.Chips
import com.medchime.app.ui.IconAction
import com.medchime.app.ui.Icons
import com.medchime.app.ui.TextAction
import com.medchime.app.ui.Title
import com.medchime.app.ui.WIDE_PANE
import com.medchime.app.ui.colors
import com.medchime.app.ui.longDayText
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun HistoryScreen(vm: AppViewModel, app: AppState, onReport: (Long) -> Unit, onDose: (DoseItem) -> Unit) {
    val chosen by vm.person.collectAsStateWithLifecycle()
    val person = app.profiles.firstOrNull { it.id == chosen } ?: app.profiles.firstOrNull() ?: return
    val today = LocalDate.now()
    var monthText by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    var dayText by rememberSaveable { mutableStateOf(today.toString()) }
    val month = YearMonth.parse(monthText)
    val day = LocalDate.parse(dayText)
    val doses by remember(month) { vm.doses(month.atDay(1), month.atEndOfMonth()) }.collectAsStateWithLifecycle(emptyList())
    val mine = doses.filter { it.profileId == person.id }
    fun go(to: YearMonth) {
        monthText = to.toString()
        dayText = (if (to == YearMonth.from(today)) today else to.atDay(1)).toString()
    }

    val calendar: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            val pattern = if (month.year == today.year) "MMMM" else "MMMM yyyy"
            Title(month.format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH)), Modifier.weight(1f))
            IconAction(Icons.BACK, "Month before", { go(month.minusMonths(1)) })
            if (month < YearMonth.from(today)) IconAction(Icons.GO, "Month after", { go(month.plusMonths(1)) })
        }
        if (app.profiles.size > 1) Chips(app.profiles.map { it.id to it.name }, { it == person.id }, { vm.person.value = it }, Modifier.padding(vertical = 8.dp))
        MonthSummary(totals(mine, Instant.now(), ZoneId.systemDefault(), app.settings.rules)) { onReport(person.id) }
        Calendar(app, month, day, today, mine) { dayText = it.toString() }
        Legend()
    }
    val details: @Composable () -> Unit = { DayDetails(app, day, mine, onDose) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= WIDE_PANE) {
            Row {
                Column(Modifier.weight(1.1f).fillMaxHeight().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding().padding(28.dp, 8.dp)) { calendar() }
                Column(
                    Modifier.weight(1f).fillMaxHeight().background(colors.navy, RoundedCornerShape(topStart = 46.dp, bottomStart = 46.dp))
                        .verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding().padding(28.dp),
                ) { details() }
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.widthIn(max = 560.dp).statusBarsPadding().padding(horizontal = 20.dp)) { calendar() }
                Column(
                    Modifier.fillMaxWidth().weight(1f).background(colors.navy, RoundedCornerShape(topStart = 46.dp, topEnd = 46.dp)).padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) { details() } }
            }
        }
    }
}

@Composable
private fun MonthSummary(totals: Totals, onReport: () -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        if (totals.planned == 0) {
            Text("No doses this month", color = colors.ink, style = MaterialTheme.typography.titleMedium)
        } else {
            Text("${totals.taken} of ${totals.planned} doses taken", color = colors.ink, style = MaterialTheme.typography.titleMedium)
            Text("${totals.missed} missed, ${totals.skipped} skipped", color = colors.ink, style = MaterialTheme.typography.bodyLarge)
        }
    }
    TextAction("Make report", onReport, color = colors.danger)
}

@Composable
private fun Calendar(app: AppState, month: YearMonth, selected: LocalDate, today: LocalDate, doses: List<Dose>, onSelect: (LocalDate) -> Unit) {
    val byDay = remember(doses, app.settings.rules) {
        doses.groupBy(Dose::day).mapValues { totals(it.value, Instant.now(), ZoneId.systemDefault(), app.settings.rules) }
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        "SMTWTFS".forEach { Text("$it", Modifier.weight(1f), color = colors.soft, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center) }
    }
    val blanks = month.atDay(1).dayOfWeek.value % 7
    val cells = List(blanks) { null } + (1..month.lengthOfMonth()).map(month::atDay)
    cells.chunked(7).forEach { week ->
        Row(Modifier.fillMaxWidth()) {
            week.forEach { day -> Box(Modifier.weight(1f), Alignment.Center) { if (day != null) DayCell(day, day == selected, day == today, byDay[day] ?: Totals()) { onSelect(day) } } }
            repeat(7 - week.size) { Box(Modifier.weight(1f)) }
        }
    }
}

/** A full capsule means everything was taken, a half one that something was missed or skipped. */
@Composable
private fun DayCell(day: LocalDate, selected: Boolean, today: Boolean, totals: Totals, onClick: () -> Unit) {
    val described = longDayText(day) + when {
        totals.planned == 0 -> ""
        totals.allTaken -> ", all taken"
        else -> ", ${totals.taken} of ${totals.planned} taken"
    }
    Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = described; this.selected = selected },
        Alignment.Center,
    ) {
        val outline = if (selected) Modifier.border(3.dp, colors.red, RoundedCornerShape(50)).padding(4.dp) else Modifier.padding(4.dp)
        Box(outline.widthIn(max = 52.dp).fillMaxWidth().heightIn(min = 34.dp), Alignment.Center) {
            CapsuleMark(totals, today, Modifier.matchParentSize())
            val full = totals.allTaken
            Box(if (totals.planned > 0 && !full) Modifier.defaultMinSize(25.dp, 25.dp).background(Color.White, RoundedCornerShape(50)).padding(horizontal = 2.dp) else Modifier, Alignment.Center) {
                Text(
                    "${day.dayOfMonth}", style = MaterialTheme.typography.titleSmall,
                    color = when { full -> Color.White; totals.planned > 0 -> Color(0xFF1D2550); else -> colors.ink },
                )
            }
        }
    }
}

@Composable
private fun CapsuleMark(totals: Totals, outlined: Boolean, modifier: Modifier) {
    val fill = colors.navy
    val ink = colors.ink
    Canvas(modifier) {
        val round = CornerRadius(size.height / 2)
        if (totals.planned > 0) {
            if (!totals.allTaken) drawRoundRect(Color.White, cornerRadius = round)
            clipRect(right = if (totals.allTaken) size.width else size.width / 2) { drawRoundRect(fill, cornerRadius = round) }
        }
        if (outlined && !totals.allTaken) {
            val width = 2.dp.toPx()
            drawRoundRect(ink, androidx.compose.ui.geometry.Offset(width / 2, width / 2), Size(size.width - width, size.height - width), round, Stroke(width))
        }
    }
}

@Composable
private fun Legend() = androidx.compose.foundation.layout.FlowRow(
    Modifier.padding(top = 10.dp, bottom = 16.dp), Arrangement.spacedBy(18.dp), Arrangement.spacedBy(4.dp),
) {
    listOf("All taken" to Totals(1), "Some missed or skipped" to Totals(1, 1)).forEach { (text, totals) ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            CapsuleMark(totals, false, Modifier.size(28.dp, 16.dp))
            Text(text, color = colors.ink, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun DayDetails(app: AppState, day: LocalDate, doses: List<Dose>, onDose: (DoseItem) -> Unit) {
    val zone = ZoneId.systemDefault()
    val medicines = app.medicines.associateBy { it.id }
    val items = doses.filter { it.day == day }
        .map { DoseItem(it, it.stateAt(Instant.now(), zone, app.settings.rules), medicines[it.medicineId]) }.sortedBy { it.sortTime(zone) }
    Text(longDayText(day), Modifier.padding(bottom = 6.dp), color = Color.White, style = MaterialTheme.typography.titleLarge)
    if (items.isEmpty()) Text("No doses recorded.", color = colors.dim, style = MaterialTheme.typography.bodyLarge)
    items.forEach { DoseRow(app, it, Color.White, showPerson = false) { onDose(it) } }
}
