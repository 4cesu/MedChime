package com.medchime.app.domain

import com.medchime.app.data.Dose
import com.medchime.app.data.Status
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** [totals] is null for medicines taken when needed, which have no plan to compare with. */
data class ReportLine(val name: String, val strength: String, val totals: Totals?, val asNeededCount: Int)

data class Report(val person: String, val from: LocalDate, val to: LocalDate, val lines: List<ReportLine>, val events: List<DoseItem>)

fun buildReport(
    person: String, from: LocalDate, to: LocalDate, doses: List<Dose>, now: Instant, zone: ZoneId, rules: RingRules,
): Report {
    val inRange = doses.filter { it.day in from..to }
    val lines = inRange.groupBy { Triple(it.medicineId, it.name, it.strength) }.map { (key, group) ->
        val asNeeded = group.count { it.planned == null && it.status == Status.TAKEN }
        val planned = group.filter { it.planned != null }
        ReportLine(key.second, key.third, if (planned.isEmpty()) null else totals(planned, now, zone, rules), asNeeded)
    }.filter { it.asNeededCount > 0 || (it.totals?.planned ?: 0) > 0 }.sortedBy { it.name.lowercase() }
    val events = inRange.map { DoseItem(it, it.stateAt(now, zone, rules), null) }
        .filter { it.state == DoseState.MISSED || it.state == DoseState.SKIPPED || it.dose.note.isNotBlank() }
        .sortedBy { it.sortTime(zone) }
    return Report(person, from, to, lines, events)
}
