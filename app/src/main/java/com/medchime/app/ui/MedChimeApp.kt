package com.medchime.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medchime.app.data.Medicine
import com.medchime.app.data.Theme
import com.medchime.app.domain.DoseItem
import com.medchime.app.domain.DoseState
import com.medchime.app.ui.screens.AlarmCheckScreen
import com.medchime.app.ui.screens.DoseSheet
import com.medchime.app.ui.screens.EditScreen
import com.medchime.app.ui.screens.FamilyScreen
import com.medchime.app.ui.screens.HistoryScreen
import com.medchime.app.ui.screens.MedicineSheet
import com.medchime.app.ui.screens.MedicinesScreen
import com.medchime.app.ui.screens.ReportScreen
import com.medchime.app.ui.screens.SettingsScreen
import com.medchime.app.ui.screens.TodayScreen
import com.medchime.app.ui.screens.WarningSheet
import com.medchime.app.ui.screens.WelcomeScreen
import kotlinx.coroutines.delay

/** From this window width the menu moves to the side. */
val SIDE_MENU = 600.dp

/** From this width beside the menu, a screen shows two panes. */
val WIDE_PANE = 720.dp

private const val LARGEST_MENU_TEXT = 1.25f

private enum class Tab(val label: String, val icon: String) {
    TODAY("Today", Icons.TODAY), MEDICINES("Medicines", Icons.PILL), HISTORY("History", Icons.HISTORY), SETTINGS("Settings", Icons.SETTINGS),
}

@Composable
fun MedChimeApp(vm: AppViewModel, onDarkChanged: @Composable (Boolean) -> Unit) {
    val app by vm.state.collectAsStateWithLifecycle()
    val theme = app?.settings?.theme ?: Theme.SYSTEM
    MedChimeTheme(theme) {
        onDarkChanged(isDark(theme))
        Box(Modifier.fillMaxSize().background(colors.sky)) {
            val shown = app ?: return@Box
            if (shown.settings.ready && shown.profiles.isNotEmpty()) Shell(vm, shown) else Setup(vm)
        }
    }
}

@Composable
private fun Setup(vm: AppViewModel) {
    var name by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(name != null) { name = null }
    val typed = name
    if (typed == null) WelcomeScreen { name = it } else AlarmCheckScreen(vm, onBack = null, onDone = { vm.finishSetup(typed) })
}

@Composable
private fun Shell(vm: AppViewModel, app: AppState) {
    var tab by rememberSaveable { mutableStateOf(Tab.TODAY) }
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    var openDose by rememberSaveable { mutableStateOf<DoseItem?>(null) }
    var openMedicine by rememberSaveable { mutableStateOf<Medicine?>(null) }
    val draft by vm.draft.collectAsStateWithLifecycle()
    fun add() = vm.edit(null, vm.person.value?.takeIf { id -> app.profiles.any { it.id == id } } ?: app.profiles.first().id)
    val sides = WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Horizontal)

    BackHandler(tab != Tab.TODAY && page == null && draft == null) { tab = Tab.TODAY }
    BackHandler(page != null) { page = null }
    BackHandler(draft != null) { vm.dropDraft() }

    val content: @Composable () -> Unit = {
        when (tab) {
            Tab.TODAY -> TodayScreen(vm, app, ::add) { openDose = it }
            Tab.MEDICINES -> MedicinesScreen(vm, app, ::add) { openMedicine = it }
            Tab.HISTORY -> HistoryScreen(vm, app, { page = "report $it" }) { openDose = it }
            Tab.SETTINGS -> SettingsScreen(vm, app, { page = "family" }, { page = "check" })
        }
    }
    val report = page?.removePrefix("report ")?.toLongOrNull()?.let { id -> app.profiles.firstOrNull { it.id == id } }

    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(sides)) {
        when {
            draft != null -> EditScreen(vm, app) { vm.dropDraft() }
            report != null -> ReportScreen(vm, app, report) { page = null }
            page == "family" -> FamilyScreen(vm, app) { page = null }
            page == "check" -> AlarmCheckScreen(vm, onBack = { page = null })
            // Below the status bar, whose dark icons would vanish on navy.
            maxWidth >= SIDE_MENU -> Row(Modifier.statusBarsPadding()) {
                SideMenu(tab) { tab = it }
                Box(Modifier.weight(1f)) { content() }
            }
            else -> Column {
                Box(Modifier.weight(1f).consumeWindowInsets(WindowInsets.navigationBars)) { content() }
                // Today and History end in navy already, so the menu continues it without a new edge.
                BottomMenu(tab, joined = tab == Tab.HISTORY || (tab == Tab.TODAY && app.medicines.any { !it.archived })) { tab = it }
            }
        }
        Notice(vm, Modifier.align(Alignment.TopCenter))
    }

    openDose?.let { item -> key(item) { DoseSheet(vm, item, app.person(item.dose.profileId)) { openDose = null } } }
    openMedicine?.let { medicine ->
        MedicineSheet(vm, app, medicine, onEdit = { openMedicine = null; vm.edit(medicine, medicine.profileId) }) { openMedicine = null }
    }
    Warnings(vm, app)
}

/** Asks about one doubtful dose after the other. */
@Composable
fun Warnings(vm: AppViewModel, app: AppState, hideNames: Boolean = false) {
    val warnings by vm.warnings.collectAsStateWithLifecycle()
    val first = warnings.firstOrNull() ?: return
    key(first) {
        val item = DoseItem(first.dose, DoseState.DUE, app.medicines.firstOrNull { it.id == first.dose.medicineId })
        WarningSheet(first, item, app.person(first.dose.profileId), hideNames) { vm.answerWarning(first, it) }
    }
}

@Composable
private fun BottomMenu(selected: Tab, joined: Boolean, onSelect: (Tab) -> Unit) {
    val shape = if (joined) RoundedCornerShape(0.dp) else RoundedCornerShape(topStart = 46.dp, topEnd = 46.dp)
    Row(Modifier.fillMaxWidth().background(colors.navy, shape).navigationBarsPadding().padding(horizontal = 6.dp, vertical = 4.dp)) {
        Tab.entries.forEach { MenuItem(it, it == selected, Modifier.weight(1f)) { onSelect(it) } }
    }
}

@Composable
private fun SideMenu(selected: Tab, onSelect: (Tab) -> Unit) = Column(
    Modifier.fillMaxHeight().background(colors.navy, RoundedCornerShape(topEnd = 46.dp)).verticalScroll(rememberScrollState()).navigationBarsPadding()
        .widthIn(min = 96.dp, max = 120.dp).padding(top = 28.dp, bottom = 16.dp),
    Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
) { Tab.entries.forEach { MenuItem(it, it == selected, Modifier.widthIn(min = 96.dp)) { onSelect(it) } } }

@Composable
private fun MenuItem(tab: Tab, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val color = if (selected) Color.White else colors.dim
    Column(
        modifier.heightIn(min = 62.dp).clip(RoundedCornerShape(24.dp)).selectable(selected, role = Role.Tab, onClick = onClick).padding(vertical = 6.dp),
        Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        Box(Modifier.background(if (selected) colors.navyButton else Color.Transparent, RoundedCornerShape(50)).padding(horizontal = 16.dp, vertical = 3.dp)) { Icon(tab.icon, color) }
        // Four labels share one row, so they grow only as far as they fit.
        val style = MaterialTheme.typography.labelSmall
        val fit = (LARGEST_MENU_TEXT / LocalDensity.current.fontScale).coerceAtMost(1f)
        Text(tab.label, color = color, style = style.copy(fontSize = style.fontSize * fit, lineHeight = style.lineHeight * fit), maxLines = 1, softWrap = false)
    }
}

/** What was just done, with Undo. At the top, so it never covers the buttons. */
@Composable
fun Notice(vm: AppViewModel, modifier: Modifier = Modifier) {
    val message by vm.message.collectAsStateWithLifecycle()
    val shown = message ?: return
    LaunchedEffect(shown.number) {
        delay(if (shown.undo.isEmpty()) 4_000 else 8_000)
        if (vm.message.value?.number == shown.number) vm.message.value = null
    }
    Row(
        modifier.statusBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp).widthIn(max = 460.dp).fillMaxWidth()
            .background(colors.navyButton, RoundedCornerShape(28.dp)).padding(start = 20.dp, end = 8.dp).heightIn(min = 56.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(shown.text, Modifier.weight(1f).padding(vertical = 8.dp), color = Color.White, style = MaterialTheme.typography.bodyLarge)
        if (shown.undo.isNotEmpty()) TextAction("Undo", { vm.undo(shown.undo) }, color = Color.White)
    }
}
