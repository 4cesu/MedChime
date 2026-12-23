package com.medchime.app.domain

import com.medchime.app.data.Medicine
import com.medchime.app.data.Pattern
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** Doses further back than this are not filled in, for example after a wrong clock was corrected. */
private const val MAX_BACKFILL_DAYS = 366L

fun Medicine.isDueOn(day: LocalDate): Boolean {
    if (day < startDay || endDay?.let { day > it } == true) return false
    return when (pattern) {
        Pattern.DAILY -> true
        Pattern.WEEKDAYS -> day.dayOfWeek in weekdays
        Pattern.INTERVAL -> ChronoUnit.DAYS.between(startDay, day) % intervalDays.coerceAtLeast(1) == 0L
        Pattern.AS_NEEDED -> false
    }
}

/** Planned times after [after], up to and including [until]. */
fun Medicine.plannedBetween(after: LocalDateTime, until: LocalDateTime): List<LocalDateTime> {
    if (pattern == Pattern.AS_NEEDED || until <= after) return emptyList()
    val first = maxOf(after.toLocalDate(), startDay, until.toLocalDate().minusDays(MAX_BACKFILL_DAYS))
    return generateSequence(first) { it.plusDays(1) }
        .takeWhile { it <= until.toLocalDate() }
        .filter(::isDueOn)
        .flatMap { day -> times.asSequence().map(day::atTime) }
        .filter { it > after && it <= until }
        .sorted()
        .toList()
}

/** The first planned time after [after], looking ahead far enough for any pattern the app allows. */
fun Medicine.nextPlanned(after: LocalDateTime): LocalDateTime? {
    if (pattern == Pattern.AS_NEEDED || times.isEmpty()) return null
    val first = maxOf(after.toLocalDate(), startDay)
    return (0L..MAX_BACKFILL_DAYS).asSequence().map(first::plusDays)
        .filter(::isDueOn)
        .mapNotNull { day -> times.map(day::atTime).filter { it > after }.minOrNull() }
        .firstOrNull()
}
