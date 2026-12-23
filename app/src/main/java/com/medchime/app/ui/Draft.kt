package com.medchime.app.ui

import com.medchime.app.data.Form
import com.medchime.app.data.Medicine
import com.medchime.app.data.Pattern
import com.medchime.app.domain.amountText
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

/** What is typed into the medicine form. Numbers stay text until they are checked. */
data class Draft(
    val original: Medicine?,
    val profileId: Long,
    val name: String = "",
    val strength: String = "",
    val form: Form = Form.TABLET,
    val amount: String = "1",
    val note: String = "",
    val color: Int = 0,
    val photo: String? = null,
    val pattern: Pattern = Pattern.DAILY,
    val times: List<LocalTime> = listOf(LocalTime.of(8, 0)),
    val weekdays: Set<DayOfWeek> = emptySet(),
    val interval: String = "2",
    val startDay: LocalDate,
    val endDay: LocalDate? = null,
    val stock: String = "",
    val refillAt: String = "7",
    val gapHours: String = "",
    val dailyMax: String = "",
    val showErrors: Boolean = false,
) : java.io.Serializable {
    val savedPhoto get() = original?.photo

    val nameError get() = "Type the name of the medicine".takeIf { name.isBlank() }
    val amountError get() = "Type a number above 0".takeIf { (amount.number() ?: 0.0) <= 0 || (amount.number() ?: 0.0) > 10_000 }
    val timesError get() = "Add at least one time".takeIf { pattern != Pattern.AS_NEEDED && times.isEmpty() }
    val daysError get() = "Pick at least one day".takeIf { pattern == Pattern.WEEKDAYS && weekdays.isEmpty() }
    val intervalError get() = "Type a number from 2 to 90".takeIf { pattern == Pattern.INTERVAL && interval.trim().toIntOrNull() !in 2..90 }
    val endError get() = "The last day is before the first day".takeIf { endDay != null && endDay < startDay }
    val stockError get() = "Type a number, or leave it empty".takeIf { stock.isNotBlank() && stock.number() !in 0.0..1_000_000.0 }
    val refillError get() = "Type a whole number".takeIf { stock.isNotBlank() && refillAt.trim().toIntOrNull() !in 0..999 }
    val gapError get() = "Type hours from 0.5 to 168, or leave it empty".takeIf { gapHours.isNotBlank() && gapHours.number() !in 0.5..168.0 }
    val maxError get() = "Type a number from 1 to 48, or leave it empty".takeIf { dailyMax.isNotBlank() && dailyMax.trim().toIntOrNull() !in 1..48 }

    private val errors get() = listOf(nameError, amountError, timesError, daysError, intervalError, endError, stockError, refillError, gapError, maxError)
    val hasOptionErrors get() = listOf(endError, stockError, refillError, gapError, maxError).any { it != null }

    /** Null while something is missing or wrong. */
    fun toMedicine(): Medicine? {
        if (errors.any { it != null }) return null
        val base = original ?: Medicine(profileId = profileId, name = "", startDay = startDay, doneUntil = startDay.atStartOfDay())
        return base.copy(
            profileId = profileId, name = name.trim(), strength = strength.trim(), form = form, amount = amount.number() ?: return null,
            note = note.trim(), color = color, photo = photo, pattern = pattern,
            times = if (pattern == Pattern.AS_NEEDED) emptyList() else times.distinct().sorted(),
            weekdays = weekdays, intervalDays = interval.trim().toIntOrNull()?.coerceIn(2, 90) ?: 2, startDay = startDay, endDay = endDay,
            stock = stock.number(), refillAt = refillAt.trim().toIntOrNull() ?: 7,
            minGapMinutes = gapHours.number()?.let { (it * 60).roundToInt() }, dailyMax = dailyMax.trim().toIntOrNull(),
        )
    }

    companion object {
        fun new(profileId: Long, today: LocalDate) = Draft(original = null, profileId = profileId, startDay = today)

        fun of(it: Medicine) = Draft(
            original = it, profileId = it.profileId, name = it.name, strength = it.strength, form = it.form, amount = amountText(it.amount),
            note = it.note, color = it.color, photo = it.photo, pattern = it.pattern, times = it.times, weekdays = it.weekdays,
            interval = "${it.intervalDays}", startDay = it.startDay, endDay = it.endDay, stock = it.stock?.let(::amountText).orEmpty(),
            refillAt = "${it.refillAt}", gapHours = it.minGapMinutes?.let { minutes -> amountText(minutes / 60.0) }.orEmpty(),
            dailyMax = it.dailyMax?.toString().orEmpty(),
        )
    }
}

/** Accepts 2.5 and 2,5. */
fun String.number(): Double? = trim().replace(',', '.').toDoubleOrNull()?.takeIf(Double::isFinite)

private operator fun ClosedFloatingPointRange<Double>.contains(value: Double?): Boolean = value != null && value >= start && value <= endInclusive
private operator fun IntRange.contains(value: Int?): Boolean = value != null && value >= first && value <= last
