package com.medchime.app.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

enum class Form(val label: String, val one: String, val many: String) {
    TABLET("Tablet", "tablet", "tablets"),
    CAPSULE("Capsule", "capsule", "capsules"),
    LIQUID("Liquid", "ml", "ml"),
    DROPS("Drops", "drop", "drops"),
    INHALER("Inhaler", "puff", "puffs"),
    INJECTION("Injection", "injection", "injections"),
    OTHER("Other", "dose", "doses"),
}

enum class Pattern { DAILY, WEEKDAYS, INTERVAL, AS_NEEDED }

enum class Status { PENDING, TAKEN, SKIPPED }

@Entity(tableName = "profile")
data class Profile(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val color: Int = 0)

/** A medicine with its schedule. Doses due up to [doneUntil], in local time, have already been written as [Dose] rows. */
@Entity(tableName = "medicine", indices = [Index("profileId")])
data class Medicine(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileId: Long,
    val name: String,
    val strength: String = "",
    val form: Form = Form.TABLET,
    val amount: Double = 1.0,
    val note: String = "",
    val color: Int = 0,
    val photo: String? = null,
    val pattern: Pattern = Pattern.DAILY,
    val times: List<LocalTime> = emptyList(),
    val weekdays: Set<DayOfWeek> = emptySet(),
    val intervalDays: Int = 2,
    val startDay: LocalDate,
    val endDay: LocalDate? = null,
    val stock: Double? = null,
    /** Days left for scheduled medicines, amount left for the ones taken when needed. */
    val refillAt: Int = 7,
    val minGapMinutes: Int? = null,
    val dailyMax: Int? = null,
    val paused: Boolean = false,
    val archived: Boolean = false,
    val doneUntil: LocalDateTime,
) : java.io.Serializable {
    val active get() = !paused && !archived
    val hasLimits get() = minGapMinutes != null || dailyMax != null
}

/**
 * One dose. It copies the medicine's name and amount, so later edits never rewrite history.
 * [planned] is local clock time, and null for medicines taken when needed.
 */
@Entity(
    tableName = "dose",
    indices = [Index(value = ["medicineId", "planned"], unique = true), Index("day"), Index("status")],
)
data class Dose(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val medicineId: Long,
    val profileId: Long,
    val planned: LocalDateTime?,
    val day: LocalDate,
    val status: Status = Status.PENDING,
    val answeredAt: Instant? = null,
    val snoozedUntil: Instant? = null,
    /** When the alarm last started ringing for this dose. */
    val rungAt: Instant? = null,
    val missedShown: Boolean = false,
    val name: String,
    val strength: String,
    val form: Form,
    val amount: Double,
    val note: String = "",
    /** How much was taken off the stock, so Undo can put back exactly that. */
    val stockUsed: Double = 0.0,
) : java.io.Serializable

fun Medicine.doseAt(planned: LocalDateTime?, day: LocalDate) = Dose(
    medicineId = id, profileId = profileId, planned = planned, day = day,
    name = name, strength = strength, form = form, amount = amount,
)
