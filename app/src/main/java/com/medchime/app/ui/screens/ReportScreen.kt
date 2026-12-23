package com.medchime.app.ui.screens

import android.content.Intent
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medchime.app.data.Profile
import com.medchime.app.data.ReportPdf
import com.medchime.app.domain.Report
import com.medchime.app.domain.buildReport
import com.medchime.app.ui.AppState
import com.medchime.app.ui.AppViewModel
import com.medchime.app.ui.BackHeader
import com.medchime.app.ui.Centered
import com.medchime.app.ui.LocalIs24Hour
import com.medchime.app.ui.Message
import com.medchime.app.ui.PickField
import com.medchime.app.ui.RedButton
import com.medchime.app.ui.colors
import com.medchime.app.ui.dayText
import com.medchime.app.ui.eventText
import com.medchime.app.ui.fullDayText
import com.medchime.app.ui.isTight
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val PaperInk = Color(0xFF1D2550)

@Composable
fun ReportScreen(vm: AppViewModel, app: AppState, profile: Profile, onBack: () -> Unit) {
    val today = LocalDate.now()
    var fromText by rememberSaveable { mutableStateOf(today.minusDays(29).toString()) }
    var toText by rememberSaveable { mutableStateOf(today.toString()) }
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    val from = LocalDate.parse(fromText)
    val to = LocalDate.parse(toText)
    val doses by remember(from, to) { vm.doses(from, to) }.collectAsStateWithLifecycle(emptyList())
    val report = buildReport(profile.name, from, to, doses.filter { it.profileId == profile.id }, Instant.now(), ZoneId.systemDefault(), app.settings.rules)
    val share = rememberShare(vm)

    Column(Modifier.fillMaxSize().background(colors.sky).statusBarsPadding()) {
        Centered(Modifier.weight(1f)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 20.dp), Arrangement.spacedBy(14.dp)) {
                BackHeader("Report", onBack)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PickField("From", dayText(from), { picking = "from" }, Modifier.weight(1f))
                    PickField("To", dayText(to), { picking = "to" }, Modifier.weight(1f))
                }
                Paper(report)
            }
        }
        Column(
            Modifier.fillMaxWidth().background(colors.navy, RoundedCornerShape(topStart = 46.dp, topEnd = 46.dp)).navigationBarsPadding().padding(22.dp, 14.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally,
        ) {
            Text("Nothing is sent until you choose where to share it.", color = Color.White, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            RedButton("Share PDF", { share(report) }, Modifier.widthIn(max = 560.dp))
        }
    }
    picking?.let { which ->
        DayDialog(if (which == "from") from else to, { picking = null }) { day ->
            // The other end follows, so the range is never backwards.
            if (which == "from") { fromText = "$day"; if (day > to) toText = "$day" } else { toText = "$day"; if (day < from) fromText = "$day" }
            picking = null
        }
    }
}

@Composable
private fun rememberShare(vm: AppViewModel): (Report) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val is24Hour = LocalIs24Hour.current
    return { report ->
        scope.launch {
            try {
                val file = File(context.cacheDir, "shared/MedChime report.pdf")
                withContext(Dispatchers.IO) {
                    val font = context.resources.getFont(com.medchime.app.R.font.figtree)
                    ReportPdf(font, android.graphics.Typeface.create(font, android.graphics.Typeface.BOLD)).write(report, file, ZoneId.systemDefault(), is24Hour)
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                val send = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                send.clipData = android.content.ClipData.newRawUri(null, uri)
                context.startActivity(Intent.createChooser(send, "Share report"))
            } catch (e: IOException) {
                Log.w("MedChime", "Report not saved", e)
                vm.message.value = Message("The report could not be made. Check your free space.", number = System.nanoTime())
            }
        }
    }
}

@Composable
private fun Paper(report: Report) = Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(4.dp)).padding(18.dp), Arrangement.spacedBy(4.dp)) {
    Text("Medicine report: ${report.person}", color = PaperInk, style = MaterialTheme.typography.titleLarge)
    Text("${fullDayText(report.from)} to ${fullDayText(report.to)}", color = PaperInk, style = MaterialTheme.typography.bodyMedium)
    if (report.lines.isEmpty()) {
        Text("No doses recorded in this time.", Modifier.padding(vertical = 12.dp), color = PaperInk, style = MaterialTheme.typography.bodyLarge)
        return@Column
    }
    if (!isTight()) Cells("Medicine", "Taken", "Missed", "Skipped", bold = true)
    report.lines.forEach { line ->
        val name = listOf(line.name, line.strength).filter(String::isNotBlank).joinToString(" ")
        line.totals?.let { Cells(name, "${it.taken} of ${it.planned}", "${it.missed}", "${it.skipped}") }
        if (line.asNeededCount > 0) Cells("$name, when needed", "${line.asNeededCount}", "", "")
    }
    if (report.events.isNotEmpty()) {
        Text("Missed, skipped and notes", Modifier.padding(top = 10.dp), color = PaperInk, style = MaterialTheme.typography.titleSmall)
        report.events.take(MAX_SHOWN).forEach { Text(eventText(it, ZoneId.systemDefault(), LocalIs24Hour.current), color = PaperInk, style = MaterialTheme.typography.bodySmall) }
        val more = report.events.size - MAX_SHOWN
        if (more > 0) Text("and $more more in the PDF", color = PaperInk, style = MaterialTheme.typography.bodySmall)
    }
}

private const val MAX_SHOWN = 30

@Composable
private fun Cells(name: String, taken: String, missed: String, skipped: String, bold: Boolean = false) {
    if (isTight()) {
        val counts = if (missed.isEmpty()) "$taken taken" else "$taken taken, $missed missed, $skipped skipped"
        Text(name, Modifier.padding(top = 7.dp), color = PaperInk, style = MaterialTheme.typography.titleSmall)
        Text(counts, Modifier.padding(bottom = 7.dp), color = PaperInk, style = MaterialTheme.typography.bodySmall)
        return HorizontalDivider(color = Color(0xFFB3CBE4))
    }
    val style = if (bold) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall
    Row(Modifier.padding(vertical = 7.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Text(name, Modifier.weight(2.1f), color = PaperInk, style = style)
        listOf(taken, missed, skipped).forEach { Box(Modifier.weight(1f)) { Text(it, color = PaperInk, style = style) } }
    }
    HorizontalDivider(color = Color(0xFFB3CBE4))
}
