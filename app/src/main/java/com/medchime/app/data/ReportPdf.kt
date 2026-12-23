package com.medchime.app.data

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.medchime.app.domain.Report
import com.medchime.app.ui.eventText
import com.medchime.app.ui.fullDayText
import java.io.File
import java.time.ZoneId

private const val WIDTH = 595 // A4 in points
private const val HEIGHT = 842
private const val MARGIN = 48f

/** Writes the report as an A4 PDF. Long reports continue on further pages. */
class ReportPdf(private val regular: Typeface, private val bold: Typeface) {
    fun write(report: Report, target: File, zone: ZoneId, is24Hour: Boolean) {
        target.absoluteFile.parentFile?.mkdirs()
        val document = PdfDocument()
        try {
            Page(document).apply {
                text("Medicine report: ${report.person}", 20f, bold)
                text("${fullDayText(report.from)} to ${fullDayText(report.to)}", 11f, regular, gap = 18f)
                row(listOf("Medicine", "Taken", "Missed", "Skipped"), bold)
                report.lines.forEach { line ->
                    val name = listOf(line.name, line.strength).filter(String::isNotBlank).joinToString(" ")
                    line.totals?.let { row(listOf(name, "${it.taken} of ${it.planned}", "${it.missed}", "${it.skipped}"), regular) }
                    if (line.asNeededCount > 0) row(listOf("$name, when needed", "${line.asNeededCount}", "", ""), regular)
                }
                if (report.lines.isEmpty()) text("No doses recorded in this time.", 11f, regular)
                if (report.events.isNotEmpty()) {
                    space(14f)
                    text("Missed, skipped and notes", 13f, bold)
                    report.events.forEach { text(eventText(it, zone, is24Hour), 11f, regular) }
                }
                space(14f)
                text("Recorded by the user in MedChime. Missed means the dose was not confirmed in the app.", 9f, regular)
                finish()
            }
            target.outputStream().use(document::writeTo)
        } finally {
            document.close()
        }
    }

    private inner class Page(private val document: PdfDocument) {
        private var number = 1
        private var page = start()
        private var y = MARGIN
        private val line = Paint().apply { color = Color.rgb(179, 203, 228); strokeWidth = 1f }
        private val canvas: Canvas get() = page.canvas

        private fun start() = document.startPage(PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, number).create())

        private fun reserve(height: Float) {
            if (y + height <= HEIGHT - MARGIN) return
            finish()
            number++
            page = start()
            y = MARGIN
        }

        private fun layout(text: String, size: Float, face: Typeface, width: Int): StaticLayout {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; typeface = face; color = Color.rgb(29, 37, 80) }
            return StaticLayout.Builder.obtain(text, 0, text.length, paint, width).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        }

        private fun draw(layout: StaticLayout, x: Float) {
            canvas.save()
            canvas.translate(x, y)
            layout.draw(canvas)
            canvas.restore()
        }

        fun text(text: String, size: Float, face: Typeface, gap: Float = 4f) {
            val layout = layout(text, size, face, (WIDTH - 2 * MARGIN).toInt())
            reserve(layout.height.toFloat())
            draw(layout, MARGIN)
            y += layout.height + gap
        }

        fun row(cells: List<String>, face: Typeface) {
            val widths = listOf(265, 90, 70, 74)
            val layouts = cells.zip(widths) { cell, width -> layout(cell, 11f, face, width - 8) }
            val height = layouts.maxOf(StaticLayout::getHeight) + 12f
            reserve(height)
            var x = MARGIN
            layouts.zip(widths) { layout, width -> draw(layout, x); x += width }
            y += height
            canvas.drawLine(MARGIN, y - 6f, WIDTH - MARGIN, y - 6f, line)
        }

        fun space(height: Float) { y += height }
        fun finish() = document.finishPage(page)
    }
}
