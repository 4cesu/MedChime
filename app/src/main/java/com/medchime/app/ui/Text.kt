package com.medchime.app.ui

import com.medchime.app.data.Dose
import com.medchime.app.data.Form
import com.medchime.app.data.Medicine
import com.medchime.app.data.Pattern
import com.medchime.app.domain.amountText
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

fun amountText(amount: Double, form: Form): String = "${amountText(amount)} ${if (amount == 1.0) form.one else form.many}"

fun doseText(dose: Dose): String = listOf(dose.strength, amountText(dose.amount, dose.form)).filter(String::isNotBlank).joinToString(", ")

fun timeText(time: LocalTime, is24Hour: Boolean): String =
    time.format(DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h:mm a", Locale.ENGLISH))

fun dayText(day: LocalDate): String = day.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))
fun longDayText(day: LocalDate): String = day.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH))
fun fullDayText(day: LocalDate): String = day.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH))

fun scheduleText(medicine: Medicine, is24Hour: Boolean): String {
    val times = medicine.times.joinToString(", ") { timeText(it, is24Hour) }
    val days = when (medicine.pattern) {
        Pattern.AS_NEEDED -> return "When needed"
        Pattern.DAILY -> ""
        Pattern.WEEKDAYS -> medicine.weekdays.sorted().joinToString(" ") { it.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) }
        Pattern.INTERVAL -> "every ${medicine.intervalDays} days"
    }
    return listOf(times, days).filter(String::isNotBlank).joinToString(", ")
}

fun durationText(duration: Duration): String {
    val hours = duration.toHours()
    val minutes = duration.toMinutes() % 60
    val hourText = if (hours == 1L) "1 hour" else "$hours hours"
    val minuteText = if (minutes == 1L) "1 minute" else "$minutes minutes"
    return when {
        hours == 0L -> minuteText
        minutes == 0L -> hourText
        else -> "$hourText $minuteText"
    }
}

/** One line for a dose that was missed, skipped or has a note. */
fun eventText(item: com.medchime.app.domain.DoseItem, zone: java.time.ZoneId, is24Hour: Boolean): String {
    val dose = item.dose
    val time = dose.planned?.toLocalTime() ?: dose.answeredAt?.atZone(zone)?.toLocalTime()
    val what = when (item.state) {
        com.medchime.app.domain.DoseState.MISSED -> "missed"
        com.medchime.app.domain.DoseState.SKIPPED -> "skipped"
        else -> "taken"
    }
    val note = if (dose.note.isBlank()) "" else ", ${dose.note}"
    return "${dayText(dose.day)}${time?.let { ", " + timeText(it, is24Hour) }.orEmpty()}: ${dose.name} $what$note"
}
