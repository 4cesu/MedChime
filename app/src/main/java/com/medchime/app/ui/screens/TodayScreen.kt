package com.medchime.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medchime.app.container
import com.medchime.app.data.Dose
import com.medchime.app.data.Form
import com.medchime.app.data.Profile
import com.medchime.app.data.doseAt
import com.medchime.app.domain.DoseItem
import com.medchime.app.domain.DoseState
import com.medchime.app.domain.Today
import com.medchime.app.domain.sortTime
import com.medchime.app.ui.AppState
import com.medchime.app.ui.AppViewModel
import com.medchime.app.ui.Chips
import com.medchime.app.ui.Icon
import com.medchime.app.ui.Icons
import com.medchime.app.ui.LocalIs24Hour
import com.medchime.app.ui.Pill
import com.medchime.app.ui.RedButton
import com.medchime.app.ui.Title
import com.medchime.app.ui.WIDE_PANE
import com.medchime.app.ui.amountText
import com.medchime.app.ui.colors
import com.medchime.app.ui.dayText
import com.medchime.app.ui.timeText
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun TodayScreen(vm: AppViewModel, app: AppState, onAdd: () -> Unit, onDose: (DoseItem) -> Unit) {
    val today by vm.today.collectAsStateWithLifecycle()
    val person by vm.person.collectAsStateWithLifecycle()
    val shown = today ?: return
    if (app.medicines.none { !it.archived } && shown.earlier.isEmpty()) return EmptyToday(vm, onAdd)
    val header: @Composable () -> Unit = {
        Title(shown.day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH), Modifier.padding(top = 22.dp, bottom = 12.dp))
        UpdateCard(androidx.compose.ui.platform.LocalContext.current.container.updater, Modifier.padding(bottom = 12.dp))
        PeopleChips(app.profiles, person) { vm.person.value = it }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= WIDE_PANE) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1.15f).fillMaxHeight().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding().padding(horizontal = 28.dp, vertical = 8.dp)) {
                    header()
                    SeamCard(vm, app, shown, onDose, Modifier.padding(top = 18.dp, bottom = 10.dp))
                    Earlier(app, shown, onDose)
                }
                Column(
                    Modifier.weight(1f).fillMaxHeight().background(colors.navy, RoundedCornerShape(topStart = 46.dp, bottomStart = 46.dp))
                        .verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding().padding(28.dp),
                ) { Later(vm, app, shown, onDose) }
            }
        } else {
            Seam(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                minHeight = maxHeight,
                top = {
                    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().statusBarsPadding().padding(horizontal = 22.dp).padding(bottom = 12.dp)) {
                        header()
                        Earlier(app, shown, onDose)
                    }
                },
                card = { SeamCard(vm, app, shown, onDose, Modifier.widthIn(max = 620.dp).padding(horizontal = 14.dp)) },
                bottom = { Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp)) { Later(vm, app, shown, onDose) } },
            )
        }
    }
}

/** The capsule: sky on top, navy below, and the card sitting on the line between them. */
@Composable
private fun Seam(modifier: Modifier, minHeight: Dp, top: @Composable () -> Unit, card: @Composable () -> Unit, bottom: @Composable () -> Unit) {
    val navy = colors.navy
    Layout(
        contents = listOf(
            { Box(Modifier.background(navy, RoundedCornerShape(topStart = 46.dp, topEnd = 46.dp))) },
            { Box(contentAlignment = Alignment.TopCenter) { top() } },
            { Box(contentAlignment = Alignment.TopCenter) { card() } },
            { Box(contentAlignment = Alignment.TopCenter) { bottom() } },
        ),
        modifier = modifier,
    ) { (backs, tops, cards, bottoms), constraints ->
        val width = constraints.maxWidth
        val free = Constraints(minWidth = width, maxWidth = width)
        val above = tops.single().measure(free)
        val middle = cards.single().measure(free)
        val below = bottoms.single().measure(free)
        val seam = above.height + middle.height / 2
        val height = maxOf(minHeight.roundToPx(), above.height + middle.height + below.height)
        val back = backs.single().measure(Constraints.fixed(width, height - seam))
        layout(width, height) {
            back.place(0, seam)
            above.place(0, 0)
            middle.place(0, above.height)
            below.place(0, above.height + middle.height)
        }
    }
}

@Composable
fun PeopleChips(profiles: List<Profile>, selected: Long?, onSelect: (Long?) -> Unit) {
    if (profiles.size < 2) return
    val current = selected.takeIf { id -> profiles.any { it.id == id } }
    Chips(listOf<Pair<Long?, String>>(null to "Everyone") + profiles.map { it.id to it.name }, { it == current }, onSelect)
}

@Composable
private fun EmptyToday(vm: AppViewModel, onAdd: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 30.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        UpdateCard(androidx.compose.ui.platform.LocalContext.current.container.updater, Modifier.widthIn(max = 440.dp).padding(bottom = 24.dp))
        Pill(Form.CAPSULE, 0, null, 150.dp)
        Title("Add your first medicine", Modifier.padding(top = 20.dp, bottom = 10.dp))
        Text(
            "MedChime rings at each dose, and rings again until you answer.",
            Modifier.widthIn(max = 380.dp).padding(bottom = 26.dp), color = colors.ink, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
        )
        RedButton("Add medicine", onAdd, Modifier.widthIn(max = 380.dp))
    }
}

@Composable
private fun SeamCard(vm: AppViewModel, app: AppState, today: Today, onDose: (DoseItem) -> Unit, modifier: Modifier) {
    Column(
        modifier.fillMaxWidth().background(colors.card, RoundedCornerShape(if (today.due.isEmpty()) 44.dp else 52.dp)).padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (today.due.isEmpty()) return@Column NothingDue(today)
        today.due.forEach { group ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val times = group.items.mapNotNull { it.dose.planned?.toLocalTime() }.distinct().map { timeText(it, LocalIs24Hour.current) }
                Text(
                    "${app.person(group.profileId)}, due since ${times.joinToString(" and ")}",
                    Modifier.padding(start = 8.dp), color = colors.ink, style = MaterialTheme.typography.titleSmall,
                )
                group.items.forEach { DueRow(it, onOpen = { onDose(it) }, onTake = if (group.items.size > 1) ({ vm.take(listOf(it.dose)) }) else null) }
                RedButton(takeLabel(group.items.size), { vm.take(group.items.map(DoseItem::dose)) }, height = 54.dp)
            }
        }
    }
}

fun takeLabel(count: Int) = when (count) { 1 -> "Mark as taken"; 2 -> "Take both"; else -> "Take all $count" }

@Composable
private fun NothingDue(today: Today) {
    val laterToday = today.later.firstOrNull()?.sortTime(ZoneId.systemDefault())
    val next = laterToday ?: today.next
    val clock = next?.let { timeText(it.toLocalTime(), LocalIs24Hour.current) }
    val (title, detail) = when {
        next == null -> "Nothing scheduled" to "Medicines taken when needed are below."
        laterToday != null -> "Next at $clock" to "Nothing is due right now."
        next.toLocalDate() == today.day.plusDays(1) -> "Done for today" to "Next dose tomorrow at $clock."
        else -> "Done for today" to "Next dose ${dayText(next.toLocalDate())} at $clock."
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = colors.ink, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(detail, color = colors.soft, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    }
}

/** A due dose with its picture. [onTake] adds a tick for taking just this one. */
@Composable
fun DueRow(item: DoseItem, onOpen: (() -> Unit)?, onTake: (() -> Unit)?, pill: Dp = 58.dp, showName: String? = null) {
    val row = if (onOpen == null) Modifier else Modifier.clickable(onClickLabel = "More choices", role = Role.Button, onClick = onOpen)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Row(row.weight(1f), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            if (showName == null) Pill(item.dose.form, item.medicine?.color ?: 0, item.medicine?.photo, pill, background = colors.sky)
            Column(Modifier.weight(1f)) {
                Text(showName ?: item.dose.name, color = colors.ink, style = MaterialTheme.typography.titleLarge)
                if (showName == null) {
                    val detail = listOf(item.dose.strength, amountText(item.dose.amount, item.dose.form), item.medicine?.note.orEmpty())
                    Text(detail.filter(String::isNotBlank).joinToString(", "), color = colors.soft, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (onTake != null) TickButton("Mark ${showName ?: item.dose.name} as taken", onTake)
    }
}

@Composable
private fun TickButton(label: String, onClick: () -> Unit) = androidx.compose.material3.Surface(
    onClick = onClick, shape = androidx.compose.foundation.shape.CircleShape, color = Color.Transparent,
    border = androidx.compose.foundation.BorderStroke(2.dp, colors.ink),
    modifier = Modifier.semanticsLabel(label),
) { Box(Modifier.padding(12.dp)) { Icon(Icons.CHECK, colors.ink) } }

@Composable
private fun Earlier(app: AppState, today: Today, onDose: (DoseItem) -> Unit) =
    Column(Modifier.padding(top = 8.dp)) { today.earlier.forEach { DoseRow(app, it, colors.ink) { onDose(it) } } }

@Composable
private fun Later(vm: AppViewModel, app: AppState, today: Today, onDose: (DoseItem) -> Unit) {
    if (today.later.isNotEmpty()) SectionTitle("Later today")
    today.later.forEach { DoseRow(app, it, Color.White) { onDose(it) } }
    if (today.asNeeded.isNotEmpty()) SectionTitle("When needed")
    today.asNeeded.forEach { medicine ->
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Pill(medicine.form, medicine.color, medicine.photo, 38.dp)
            Column(Modifier.weight(1f)) {
                Text(medicine.name, color = Color.White, style = MaterialTheme.typography.titleMedium)
                Text(
                    personPrefix(app, medicine.profileId) + amountText(medicine.amount, medicine.form),
                    color = colors.dim, style = MaterialTheme.typography.bodyMedium,
                )
            }
            androidx.compose.material3.Surface(
                onClick = { vm.take(listOf(medicine.doseAt(null, today.day))) }, shape = RoundedCornerShape(50),
                color = colors.navyButton, contentColor = Color.White, modifier = Modifier.heightIn(min = 48.dp).semanticsLabel("Log ${medicine.name}"),
            ) { Box(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), Alignment.Center) { Text("Log", style = MaterialTheme.typography.labelMedium) } }
        }
    }
}

@Composable
private fun SectionTitle(text: String) =
    Text(text, Modifier.padding(top = 12.dp, bottom = 2.dp), color = colors.dim, style = MaterialTheme.typography.titleSmall)

private fun personPrefix(app: AppState, id: Long) = if (app.profiles.size > 1) "${app.person(id)}, " else ""

@Composable
fun stateText(item: DoseItem): String {
    val zone = ZoneId.systemDefault()
    val is24Hour = LocalIs24Hour.current
    val answered = item.dose.answeredAt?.atZone(zone)
    val base = when (item.state) {
        DoseState.TAKEN -> "taken " + answered?.let { timeText(it.toLocalTime(), is24Hour) }.orEmpty() +
            answered?.toLocalDate()?.takeIf { it != item.dose.day }?.let { ", ${dayText(it)}" }.orEmpty()
        DoseState.SKIPPED -> "skipped"
        DoseState.MISSED -> "missed"
        DoseState.SNOOZED -> "snoozed until " + item.dose.snoozedUntil?.let { timeText(it.atZone(zone).toLocalTime(), is24Hour) }.orEmpty()
        DoseState.DUE -> "due now"
        DoseState.LATER -> amountText(item.dose.amount, item.dose.form)
    }
    return if (item.dose.note.isBlank()) base else "$base, ${item.dose.note}"
}

@Composable
fun DoseRow(app: AppState, item: DoseItem, color: Color, showPerson: Boolean = true, onClick: () -> Unit) {
    val dose: Dose = item.dose
    val time = dose.planned?.toLocalTime() ?: dose.answeredAt?.atZone(ZoneId.systemDefault())?.toLocalTime()
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 62.dp).padding(vertical = 4.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        Text(time?.let { timeText(it, LocalIs24Hour.current) }.orEmpty(), Modifier.widthIn(min = 78.dp), color = color, style = MaterialTheme.typography.titleSmall)
        Column(Modifier.weight(1f)) {
            Text(dose.name, color = color, style = MaterialTheme.typography.titleMedium)
            val text = (if (showPerson) personPrefix(app, dose.profileId) else "") + stateText(item)
            Text(
                text.replaceFirstChar(Char::uppercase), color = color,
                style = if (item.state == DoseState.MISSED) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
            )
        }
        Pill(dose.form, item.medicine?.color ?: 0, item.medicine?.photo, 38.dp)
    }
}
