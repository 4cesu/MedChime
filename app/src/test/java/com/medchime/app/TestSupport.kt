package com.medchime.app

import com.medchime.app.data.Dose
import com.medchime.app.data.Medicine
import com.medchime.app.data.TimeSource
import com.medchime.app.data.doseAt
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

val MANILA: ZoneId = ZoneId.of("Asia/Manila")
val DAY: LocalDate = LocalDate.of(2026, 12, 24) // A Thursday.

class FakeTime(start: LocalDateTime, var zone: ZoneId = MANILA) : TimeSource {
    var instant: Instant = start.atZone(zone).toInstant()
    override fun now() = instant
    override fun zone() = zone
    fun set(local: LocalDateTime) { instant = local.atZone(zone).toInstant() }
    fun plusMinutes(minutes: Long) { instant = instant.plusSeconds(minutes * 60) }
}

fun at(hour: Int, minute: Int = 0, day: LocalDate = DAY): LocalDateTime = day.atTime(hour, minute)
fun LocalDateTime.manila(): Instant = atZone(MANILA).toInstant()

fun medicine(vararg times: Int, profileId: Long = 1) = Medicine(
    id = 0, profileId = profileId, name = "Metformin", strength = "500 mg",
    times = times.map { LocalTime.of(it, 0) }, startDay = DAY.minusDays(30), doneUntil = at(0),
)

fun dose(planned: LocalDateTime = at(8), id: Long = 1): Dose = medicine(8).copy(id = 1).doseAt(planned, planned.toLocalDate()).copy(id = id)
