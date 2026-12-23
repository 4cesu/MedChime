package com.medchime.app.alarm

import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.medchime.app.container
import com.medchime.app.data.Form
import com.medchime.app.domain.DoseItem
import com.medchime.app.domain.DueGroup
import com.medchime.app.ui.AppState
import com.medchime.app.ui.AppViewModel
import com.medchime.app.ui.LocalIs24Hour
import com.medchime.app.ui.MedChimeTheme
import com.medchime.app.ui.Pill
import com.medchime.app.ui.RedButton
import com.medchime.app.ui.SideButton
import com.medchime.app.ui.Warnings
import com.medchime.app.ui.colors
import com.medchime.app.ui.screens.DueRow
import com.medchime.app.ui.timeText
import java.time.LocalTime
import kotlinx.coroutines.delay

/** The full-screen alarm. Shows over the lock screen, one person at a time. */
class AlarmActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels { viewModelFactory { initializer { AppViewModel(container) } } }
    private var isTest by mutableStateOf(false)
    private var locked by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge(navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT))
        if (savedInstanceState == null) handle(intent) else isTest = savedInstanceState.getBoolean(TEST)
        setContent { Content() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(TEST, isTest)
    }

    override fun onResume() {
        super.onResume()
        locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
    }

    private fun handle(intent: Intent) {
        isTest = intent.getBooleanExtra(TEST, false)
        intent.getLongArrayExtra(TAKE)?.let(vm::takeIds)
        intent.removeExtra(TAKE)
    }

    @Composable
    private fun Content() {
        val app by vm.state.collectAsStateWithLifecycle()
        val due by vm.dueNow.collectAsStateWithLifecycle()
        val warnings by vm.warnings.collectAsStateWithLifecycle()
        val shown = app ?: return
        MedChimeTheme(shown.settings.theme) {
            Box(Modifier.fillMaxSize().background(colors.sky)) {
                val group = due?.due?.firstOrNull()
                when {
                    isTest -> TestAlarm { container.notifier.stopTest(); finish() }
                    group != null -> DueAlarm(shown, group, hide = shown.settings.hideNames && locked)
                    due != null && warnings.isEmpty() -> LaunchedEffect(Unit) { delay(400); finish() }
                }
            }
            Warnings(vm, shown, hideNames = shown.settings.hideNames && locked)
        }
    }

    @Composable
    private fun DueAlarm(app: AppState, group: DueGroup, hide: Boolean) {
        val doses = group.items.map(DoseItem::dose)
        val time = group.items.mapNotNull { it.dose.planned }.minOrNull()?.toLocalTime() ?: LocalTime.now()
        val several = doses.size > 1
        AlarmLayout(
            time = timeText(time, LocalIs24Hour.current), title = "Medicine for ${app.person(group.profileId)}",
            card = {
                group.items.forEachIndexed { index, item ->
                    val name = if (!hide) null else if (several) "Medicine ${index + 1}" else "Unlock to see the name"
                    DueRow(item, onOpen = null, onTake = if (several) ({ vm.take(listOf(item.dose)) }) else null, pill = if (several) 80.dp else 112.dp, showName = name)
                }
            },
            buttons = {
                RedButton(when (doses.size) { 1 -> "Taken"; 2 -> "Take both"; else -> "Take all ${doses.size}" }, { vm.take(doses) }, height = 76.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SideButton("Snooze 10 min", { vm.snooze(doses) }, Modifier.weight(1f))
                    SideButton(when (doses.size) { 1 -> "Skip"; 2 -> "Skip both"; else -> "Skip all" }, { vm.skip(doses) }, Modifier.weight(1f))
                }
            },
        )
    }

    companion object {
        const val TEST = "test"
        const val TAKE = "take"
    }
}

@Composable
private fun TestAlarm(onStop: () -> Unit) {
    val start = remember { LocalTime.now() }
    AlarmLayout(
        time = timeText(start, LocalIs24Hour.current), title = "Test alarm",
        card = {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Pill(Form.CAPSULE, 0, null, 88.dp, background = colors.sky)
                Text("Your alarm works. A real one shows the medicine here.", Modifier.weight(1f), color = colors.ink, style = MaterialTheme.typography.titleMedium)
            }
        },
        buttons = { RedButton("Stop", onStop, height = 76.dp) },
    )
}

/** Time above, buttons below. Side by side when the window is wider than tall, so nothing is cut off. */
@Composable
private fun AlarmLayout(time: String, title: String, card: @Composable () -> Unit, buttons: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val sideBySide = maxWidth > maxHeight && maxWidth >= 560.dp
    val height = maxHeight
    val head: @Composable () -> Unit = {
        Text(time, color = colors.ink, style = MaterialTheme.typography.displayLarge, textAlign = TextAlign.Center)
        Text(title, Modifier.padding(top = 6.dp), color = colors.ink, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    }
    val panel: @Composable (Modifier) -> Unit = { modifier ->
        Column(
            modifier.widthIn(max = 560.dp).fillMaxWidth().background(colors.card, RoundedCornerShape(60.dp)).padding(22.dp),
            Arrangement.spacedBy(14.dp),
        ) { card() }
    }
    if (sideBySide) {
        Row(Modifier.statusBarsPadding()) {
            Column(Modifier.weight(0.85f).fillMaxHeight().verticalScroll(rememberScrollState()).safeDrawingPadding().padding(16.dp), Arrangement.Center, Alignment.CenterHorizontally) { head() }
            Column(
                Modifier.weight(1f).fillMaxHeight().background(colors.navy, RoundedCornerShape(topStart = 46.dp, bottomStart = 46.dp)).safeDrawingPadding().padding(20.dp),
                Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
            ) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { panel(Modifier) }
                Column(Modifier.widthIn(max = 560.dp), Arrangement.spacedBy(12.dp)) { buttons() }
            }
        }
        return@BoxWithConstraints
    }
    Column {
        // The medicines scroll, the buttons always stay in reach.
        Column(Modifier.weight(1f).fillMaxWidth()) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(min = height * 0.34f).background(colors.navy, RoundedCornerShape(topStart = 46.dp, topEnd = 46.dp)))
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 14.dp, vertical = 24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                    head()
                    panel(Modifier.padding(top = 28.dp))
                }
            }
        }
        Box(Modifier.fillMaxWidth().background(colors.navy), Alignment.Center) {
            Column(Modifier.widthIn(max = 560.dp).navigationBarsPadding().padding(horizontal = 22.dp).padding(bottom = 20.dp), Arrangement.spacedBy(12.dp)) { buttons() }
        }
    }
}
