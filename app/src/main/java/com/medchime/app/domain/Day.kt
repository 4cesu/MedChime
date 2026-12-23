package com.medchime.app.domain

import com.medchime.app.data.Dose
import com.medchime.app.data.Medicine
import com.medchime.app.data.Pattern
import com.medchime.app.data.Status
import com.medchime.app.data.doseAt
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

data class DoseItem(val dose: Dose, val state: DoseState, val medicine: Medicine?) : java.io.Serializable

data class DueGroup(val profileId: Long, val items: List<DoseItem>)

data class Today(
    val day: LocalDate,
    val earlier: List<DoseItem>,
    val due: List<DueGroup>,
    val later: List<DoseItem>,
    val asNeeded: List<Medicine>,
    /** Shown when nothing is left today. */
    val next: LocalDateTime?,
)

/** [doses] must include yesterday, because a dose due before midnight can still be ringing after it. */
fun buildToday(
    now: Instant, zone: ZoneId, doses: List<Dose>, medicines: List<Medicine>, rules: RingRules, profileId: Long?,
): Today {
    val local = now.atZone(zone).toLocalDateTime()
    val day = local.toLocalDate()
    val startOfDay = day.atStartOfDay().minusSeconds(1) // So a dose at midnight counts as today.
    val mine = medicines.filter { profileId == null || it.profileId == profileId }
    val byId = medicines.associateBy(Medicine::id)
    val saved = doses.filter { profileId == null || it.profileId == profileId }
        .map { DoseItem(it, it.stateAt(now, zone, rules), byId[it.medicineId]) }
        .filter { it.dose.day == day || it.state == DoseState.DUE || it.state == DoseState.SNOOZED }
    val known = doses.mapNotNull { dose -> dose.planned?.let { dose.medicineId to it } }.toSet()
    val coming = mine.filter(Medicine::active).flatMap { medicine ->
        medicine.plannedBetween(maxOf(startOfDay, minOf(local, medicine.doneUntil)), day.atTime(23, 59, 59))
            .filter { medicine.id to it !in known }
            .map { DoseItem(medicine.doseAt(it, day), DoseState.LATER, medicine) }
    }
    val waiting = setOf(DoseState.SNOOZED, DoseState.LATER)
    return Today(
        day = day,
        earlier = saved.filter { it.dose.status != Status.PENDING || it.state == DoseState.MISSED }.sortedBy { it.sortTime(zone) },
        due = saved.filter { it.state == DoseState.DUE }.groupBy { it.dose.profileId }.map { (id, items) -> DueGroup(id, items) },
        later = (saved.filter { it.state in waiting } + coming).sortedBy { it.sortTime(zone) },
        asNeeded = mine.filter { it.active && it.pattern == Pattern.AS_NEEDED && it.startDay <= day && it.endDay?.let { end -> day <= end } != false },
        next = mine.filter(Medicine::active).mapNotNull { it.nextPlanned(maxOf(local, it.doneUntil)) }.minOrNull(),
    )
}

fun DoseItem.sortTime(zone: ZoneId): LocalDateTime =
    if (state == DoseState.SNOOZED) requireNotNull(dose.snoozedUntil).atZone(zone).toLocalDateTime()
    else dose.planned ?: dose.answeredAt?.atZone(zone)?.toLocalDateTime() ?: dose.day.atStartOfDay()

data class Totals(val taken: Int = 0, val missed: Int = 0, val skipped: Int = 0) {
    val planned get() = taken + missed + skipped
    val allTaken get() = planned > 0 && taken == planned
}

/** Counts planned doses that are settled. When-needed doses and doses still ringing are left out. */
fun totals(doses: List<Dose>, now: Instant, zone: ZoneId, rules: RingRules): Totals {
    val states = doses.filter { it.planned != null }.groupingBy { it.stateAt(now, zone, rules) }.eachCount()
    return Totals(states[DoseState.TAKEN] ?: 0, states[DoseState.MISSED] ?: 0, states[DoseState.SKIPPED] ?: 0)
}
