package com.medchime.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.medchime.app.container
import com.medchime.app.data.Form
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val PillColors = listOf(
    "Red" to Color(0xFFD42C4E), "Blue" to Color(0xFF5B9AE0), "Yellow" to Color(0xFFFFD27A), "Green" to Color(0xFF5DBB8A),
    "Purple" to Color(0xFF9B7BD4), "Orange" to Color(0xFFF2894B), "White" to Color.White,
)
val PersonColors = listOf(Color(0xFFFFD0A6), Color(0xFFA9E3CF), Color(0xFFFFE08A), Color(0xFFD9C8FA), Color(0xFFFFC2CB), Color(0xFFB6E3F5))
private val Edge = Color(0xFF8D96A3)
private val PersonInk = Color(0xFF1D2550)

/** Icons, drawn on a 24 unit grid with one stroke. */
object Icons {
    const val TODAY = "M4 6h16v14H4zM4 10h16M8 3v4M16 3v4"
    const val PILL = "M8 8a4 4 0 0 1 8 0v8a4 4 0 0 1-8 0zM8 12h8"
    const val HISTORY = "M5 20V10M12 20V4M19 20v-7"
    const val SETTINGS = "M4 7h8M16 7h4M4 17h4M12 17h8M14 5v4M10 15v4"
    const val CHECK = "M5 13l5 5 9-11"
    const val GO = "M9 5l7 7-7 7"
    const val BACK = "M15 5l-7 7 7 7"
    const val CLOSE = "M6 6l12 12M18 6L6 18"
    const val CAMERA = "M4 8h3l2-3h6l2 3h3v11H4zM12 10a3.5 3.5 0 1 0 0 7a3.5 3.5 0 0 0 0-7z"
}

@Composable
fun Icon(path: String, color: Color, modifier: Modifier = Modifier, size: Dp = 24.dp) {
    val shape = androidx.compose.runtime.remember(path) { PathParser().parsePathString(path).toPath() }
    Canvas(modifier.size(size)) {
        scale(this.size.width / 24f, pivot = Offset.Zero) {
            drawPath(shape, color, style = Stroke(2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** The photo of the pill, or a drawing by form and colour. Decorative: the name is always next to it. */
@Composable
fun Pill(form: Form, color: Int, photo: String?, size: Dp, modifier: Modifier = Modifier, background: Color? = null) {
    val image = photo?.let { rememberPhoto(LocalContext.current.container.photos.file(it)) }
    val shaped = modifier.size(size).clip(CircleShape)
    if (image != null) {
        Image(image, null, shaped, contentScale = ContentScale.Crop)
        return
    }
    val tint = PillColors.getOrElse(color) { PillColors[0] }.second
    Box(if (background == null) shaped else shaped.background(background), Alignment.Center) {
        Canvas(Modifier.size(if (background == null) size else size * 0.72f)) { drawForm(form, tint) }
    }
}

@Composable
private fun rememberPhoto(file: File): ImageBitmap? {
    val image by produceState<ImageBitmap?>(null, file) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }
    }
    return image
}

private fun DrawScope.drawForm(form: Form, tint: Color) = scale(size.width / 100f, pivot = Offset.Zero) {
    val outline = Stroke(3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (form) {
        Form.CAPSULE -> rotate(45f, Offset(50f, 50f)) {
            drawRoundRect(Color.White, Offset(31f, 6f), Size(38f, 88f), CornerRadius(19f))
            clipRect(bottom = 50f) { drawRoundRect(tint, Offset(31f, 6f), Size(38f, 88f), CornerRadius(19f)) }
            drawRoundRect(Edge, Offset(31f, 6f), Size(38f, 88f), CornerRadius(19f), style = Stroke(2f))
        }
        Form.LIQUID, Form.DROPS -> {
            val drop = PathParser().parsePathString("M50 8C60 30 82 46 82 64a32 30 0 0 1-64 0C18 46 40 30 50 8Z").toPath()
            drawPath(drop, tint)
            drawPath(drop, Edge, style = outline)
        }
        Form.INHALER -> {
            val body = PathParser().parsePathString("M34 8h28v36h20v40a6 6 0 0 1-6 6H40a6 6 0 0 1-6-6Z").toPath()
            drawPath(body, tint)
            drawPath(body, Edge, style = outline)
        }
        Form.INJECTION -> rotate(45f, Offset(50f, 50f)) {
            drawLine(Edge, Offset(50f, 74f), Offset(50f, 98f), 4f, StrokeCap.Round)
            drawLine(Edge, Offset(36f, 6f), Offset(64f, 6f), 6f, StrokeCap.Round)
            drawLine(Edge, Offset(50f, 6f), Offset(50f, 24f), 5f)
            drawRoundRect(tint, Offset(37f, 22f), Size(26f, 52f), CornerRadius(5f))
            drawRoundRect(Edge, Offset(37f, 22f), Size(26f, 52f), CornerRadius(5f), style = outline)
        }
        Form.TABLET, Form.OTHER -> {
            drawCircle(Edge, 38f, Offset(50f, 53f))
            drawCircle(tint, 38f, Offset(50f, 49f))
            drawCircle(Edge, 38f, Offset(50f, 49f), style = Stroke(1.5f))
            if (form == Form.TABLET) drawLine(Edge, Offset(50f, 18f), Offset(50f, 80f), 3f)
        }
    }
}

@Composable
fun PersonBadge(name: String, color: Int, size: Dp = 50.dp) {
    Box(Modifier.size(size).background(PersonColors[color.mod(PersonColors.size)], CircleShape).clearAndSetSemantics {}, Alignment.Center) {
        Text(name.take(1).uppercase(), color = PersonInk, style = MaterialTheme.typography.headlineSmall)
    }
}

/** The one main action of a screen. */
@Composable
fun RedButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, height: Dp = 60.dp, enabled: Boolean = true) =
    Surface(
        onClick = onClick, modifier = modifier.fillMaxWidth().heightIn(min = height), enabled = enabled,
        shape = RoundedCornerShape(50), color = colors.red, contentColor = Color.White,
    ) { ButtonText(text, if (height > 70.dp) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge) }

@Composable
fun SideButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = colors.navyButton, contentColor: Color = Color.White) =
    Surface(
        onClick = onClick, modifier = modifier.fillMaxWidth().heightIn(min = 56.dp),
        shape = RoundedCornerShape(50), color = color, contentColor = contentColor,
    ) { ButtonText(text, MaterialTheme.typography.labelLarge) }

@Composable
private fun ButtonText(text: String, style: androidx.compose.ui.text.TextStyle) =
    Box(Modifier.padding(horizontal = 18.dp, vertical = 10.dp), Alignment.Center) { Text(text, style = style, textAlign = TextAlign.Center) }

@Composable
fun TextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = colors.ink) =
    Box(
        modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp),
        Alignment.Center,
    ) { Text(text, color = color, style = MaterialTheme.typography.titleMedium) }

@Composable
fun <T> Chips(options: List<Pair<T, String>>, selected: (T) -> Boolean, onSelect: (T) -> Unit, modifier: Modifier = Modifier) =
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            val on = selected(value)
            Surface(
                onClick = { onSelect(value) },
                modifier = Modifier.heightIn(min = 48.dp).semantics { this.selected = on; role = Role.Tab },
                shape = RoundedCornerShape(50),
                color = if (on) colors.ink else Color.Transparent,
                contentColor = if (on) colors.sky else colors.ink,
                border = if (on) null else BorderStroke(2.dp, colors.ink),
            ) {
                Box(Modifier.padding(horizontal = 17.dp, vertical = 8.dp), Alignment.Center) { Text(label, style = MaterialTheme.typography.labelMedium) }
            }
        }
    }

@Composable
fun Title(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.semantics { heading() }, color = colors.ink, style = MaterialTheme.typography.headlineMedium)

/** Header of a screen opened from another one. */
@Composable
fun BackHeader(title: String, onBack: () -> Unit, icon: String = Icons.BACK, label: String = "Back") =
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAction(icon, label, onBack)
        Title(title, Modifier.padding(start = 6.dp))
    }

@Composable
fun IconAction(icon: String, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = colors.ink) =
    Box(
        modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        Alignment.Center,
    ) { Icon(icon, color) }

@Composable
fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().background(colors.card, RoundedCornerShape(28.dp)).padding(horizontal = 18.dp, vertical = 4.dp), content = content)

@Composable
fun Line() = HorizontalDivider(thickness = 1.5.dp, color = colors.line)

@Composable
fun GroupRow(
    title: String, detail: String? = null, value: String? = null, onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null, trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val row = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
    Row(
        row.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.ink, style = MaterialTheme.typography.bodyLarge)
            if (!detail.isNullOrBlank()) Text(detail, color = colors.soft, style = MaterialTheme.typography.bodyMedium)
        }
        if (value != null) Text(value, Modifier.widthIn(max = 150.dp), color = colors.ink, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End)
        trailing?.invoke(this)
        if (onClick != null && value == null && trailing == null) Icon(Icons.GO, colors.ink)
    }
}

@Composable
fun Badge(text: String) = Text(
    text, Modifier.background(colors.warn, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 5.dp),
    color = colors.warnInk, style = MaterialTheme.typography.titleSmall,
)

@Composable
fun Field(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
    number: Boolean = false, suffix: String? = null, error: String? = null, singleLine: Boolean = true,
) = Column(modifier) {
    Text(label, Modifier.padding(bottom = 6.dp).clearAndSetSemantics {}, color = colors.ink, style = MaterialTheme.typography.bodyMedium)
    OutlinedTextField(
        value = value, onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        textStyle = MaterialTheme.typography.bodyLarge, singleLine = singleLine, isError = error != null,
        suffix = suffix?.let { { Text(it, style = MaterialTheme.typography.bodyMedium) } },
        supportingText = error?.let { { Text(it, style = MaterialTheme.typography.bodySmall) } },
        shape = RoundedCornerShape(18.dp),
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = colors.card, unfocusedContainerColor = colors.card, errorContainerColor = colors.card,
            unfocusedBorderColor = colors.card, focusedBorderColor = colors.ink, cursorColor = colors.ink,
            focusedTextColor = colors.ink, unfocusedTextColor = colors.ink, errorTextColor = colors.ink,
            focusedSuffixColor = colors.soft, unfocusedSuffixColor = colors.soft,
        ),
    )
}

/** A field that opens a picker. */
@Composable
fun PickField(label: String, value: String, onClick: () -> Unit, modifier: Modifier = Modifier) = Column(modifier) {
    Text(label, Modifier.padding(bottom = 6.dp), color = colors.ink, style = MaterialTheme.typography.bodyMedium)
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = RoundedCornerShape(18.dp), color = colors.card, contentColor = colors.ink) {
        Box(Modifier.padding(16.dp), Alignment.CenterStart) { Text(value, style = MaterialTheme.typography.bodyLarge) }
    }
}

/** Keeps lists and forms at a readable width on tablets. */
@Composable
fun Centered(modifier: Modifier = Modifier, maxWidth: Dp = 600.dp, content: @Composable ColumnScope.() -> Unit) =
    Box(modifier.fillMaxSize(), Alignment.TopCenter) { Column(Modifier.widthIn(max = maxWidth).fillMaxSize(), content = content) }

@Composable
fun Heading(text: String, modifier: Modifier = Modifier, color: Color = colors.ink) =
    Text(text, modifier.padding(top = 20.dp, bottom = 8.dp).semantics { heading() }, color = color, style = MaterialTheme.typography.titleMedium)

/** Little room for words: a small phone, or large text. Rows then stack instead of breaking words. */
@Composable
fun isTight(): Boolean = LocalDensity.current.fontScale > 1.25f || LocalConfiguration.current.screenWidthDp < 380
