package com.medchime.app.data

import androidx.room.withTransaction
import com.medchime.app.domain.DoseState
import com.medchime.app.domain.MAX_WINDOW
import com.medchime.app.domain.RingRules
import com.medchime.app.domain.Warning
import com.medchime.app.domain.plannedBetween
import com.medchime.app.domain.stateAt
import com.medchime.app.domain.stockLeft
import com.medchime.app.domain.warningFor
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.flow.Flow

private val DOUBLE_TAP: Duration = Duration.ofSeconds(1)

sealed interface TakeResult {
    /** [refill] is set when this dose made the stock run low. */
    data class Logged(val dose: Dose, val refill: Medicine? = null) : TakeResult
    data class Warned(val dose: Dose, val warning: Warning, val at: Instant) : TakeResult
    /** The dose was already answered, so nothing changed. */
    data object AlreadyAnswered : TakeResult
}

/** Every change to medicines and doses goes through here, from the screens as well as from the alarm. */
class MedRepository(private val database: MedDatabase, private val time: TimeSource) {
    private val dao = database.dao()

    /** Runs after every change, to reschedule alarms. */
    var onChanged: suspend () -> Unit = {}

    /** Runs once when taking a dose makes the stock low. */
    var onRanLow: suspend (Medicine) -> Unit = {}

    val profiles: Flow<List<Profile>> = dao.profiles()
    val medicines: Flow<List<Medicine>> = dao.medicines()
    fun doses(from: LocalDate, to: LocalDate): Flow<List<Dose>> = dao.doses(from, to)

    suspend fun medicine(id: Long) = dao.medicine(id)
    suspend fun profileNames(): Map<Long, String> = dao.allProfiles().associate { it.id to it.name }
    suspend fun allMedicines() = dao.allMedicines()

    private suspend fun <T> change(work: suspend () -> T): T {
        val result = database.withTransaction { work() }
        onChanged()
        return result
    }

    // Schedules

    /** Writes a row for every dose that became due since the last call, and repairs the plan after the clock moved back. */
    suspend fun fillDueDoses() = database.withTransaction {
        dao.allMedicines().forEach { fill(it) }
    }

    private suspend fun fill(medicine: Medicine): Medicine {
        val now = time.local()
        if (medicine.doneUntil == now) return medicine
        if (medicine.doneUntil > now) {
            dao.deletePendingAfter(medicine.id, now)
        } else if (medicine.active) {
            val due = medicine.plannedBetween(medicine.doneUntil, now).map { medicine.doseAt(it, it.toLocalDate()) }
            if (due.isNotEmpty()) dao.insert(due)
        }
        return medicine.copy(doneUntil = now).also { dao.update(it) }
    }

    /** Doses that already came due keep their old name and time. [opened] is the medicine as it was when editing began. */
    suspend fun save(medicine: Medicine, opened: Medicine? = null): Long = change {
        val now = time.local()
        val old = dao.medicine(medicine.id)
        if (old == null) {
            dao.insert(medicine.copy(id = 0, doneUntil = now))
        } else {
            fill(old)
            // A dose taken while the form was open has changed the stock.
            val stock = if (opened != null && medicine.stock == opened.stock) old.stock else medicine.stock
            dao.update(medicine.copy(doneUntil = now, stock = stock))
            medicine.id
        }
    }

    suspend fun setPaused(id: Long, paused: Boolean) = switch(id, "Paused") { it.copy(paused = paused) }
    suspend fun setArchived(id: Long, archived: Boolean) = switch(id, "Stopped") { it.copy(archived = archived) }

    private suspend fun switch(id: Long, note: String, edit: (Medicine) -> Medicine) = change {
        val old = fill(dao.medicine(id) ?: return@change)
        val new = edit(old)
        dao.update(new)
        if (new.active) return@change
        // A dose that is ringing right now must stop, and is recorded honestly as skipped.
        dao.openDoses(time.local().toLocalDate())
            .filter { it.medicineId == id && it.stateAt(time.now(), time.zone(), rules()) != DoseState.MISSED }
            .forEach { dao.update(it.copy(status = Status.SKIPPED, answeredAt = time.now(), snoozedUntil = null, note = note)) }
    }

    /** Set by the app, so doses count as missed by the user's own ring settings. */
    var rules: suspend () -> RingRules = { RingRules() }

    // Doses

    /** [dose] may be one that has no row yet: taken early, or taken when needed. */
    suspend fun take(dose: Dose, at: Instant = time.now(), force: Boolean = false): TakeResult {
        val result = record(dose, at, force)
        (result as? TakeResult.Logged)?.refill?.let { onRanLow(it) }
        return result
    }

    private suspend fun record(dose: Dose, at: Instant, force: Boolean): TakeResult = change {
        val current = current(dose)
        if (current.status != Status.PENDING) return@change TakeResult.AlreadyAnswered
        val medicine = dao.medicine(current.medicineId)
        if (!force && isDoubleTap(current, at)) return@change TakeResult.AlreadyAnswered
        if (!force && medicine != null && medicine.hasLimits) {
            medicine.warningFor(at, takenTimes(medicine, at, current.id))?.let { return@change TakeResult.Warned(current, it, at) }
        }
        val used = medicine?.stock?.let { minOf(it, current.amount) } ?: 0.0
        val taken = current.copy(status = Status.TAKEN, answeredAt = at, snoozedUntil = null, stockUsed = used)
        val saved = write(if (current.planned == null) taken.copy(day = at.atZone(time.zone()).toLocalDate()) else taken)
        if (medicine?.stock == null) return@change TakeResult.Logged(saved)
        val after = medicine.copy(stock = medicine.stock - used)
        dao.update(after)
        val ranLow = medicine.stockLeft()?.low == false && after.stockLeft()?.low == true
        TakeResult.Logged(saved, after.takeIf { ranLow })
    }

    /** Each tap on Log would be a dose of its own. */
    private suspend fun isDoubleTap(dose: Dose, at: Instant) =
        dose.planned == null && dao.taken(dose.medicineId, at.minus(DOUBLE_TAP), 0).any { it.answeredAt?.isAfter(at) == false }

    suspend fun warningFor(dose: Dose, at: Instant = time.now()): Warning? {
        val medicine = dao.medicine(dose.medicineId)?.takeIf { it.hasLimits } ?: return null
        return medicine.warningFor(at, takenTimes(medicine, at, dose.id))
    }

    private suspend fun takenTimes(medicine: Medicine, at: Instant, except: Long): List<Instant> {
        val gap = Duration.ofMinutes((medicine.minGapMinutes ?: 0).toLong())
        return dao.taken(medicine.id, at.minus(maxOf(gap, MAX_WINDOW)), except).mapNotNull(Dose::answeredAt)
    }

    suspend fun skip(dose: Dose, note: String = ""): Dose? = change {
        val current = current(dose)
        if (current.status != Status.PENDING) return@change null
        write(current.copy(status = Status.SKIPPED, answeredAt = time.now(), snoozedUntil = null, note = note.trim()))
    }

    suspend fun snooze(doseIds: List<Long>, length: Duration) = change {
        doseIds.mapNotNull { dao.dose(it) }.filter { it.status == Status.PENDING }
            .forEach { dao.update(it.copy(snoozedUntil = time.now().plus(length))) }
    }

    suspend fun undo(doseId: Long) = change {
        val dose = dao.dose(doseId)?.takeIf { it.status != Status.PENDING } ?: return@change
        dao.medicine(dose.medicineId)?.let { medicine ->
            if (medicine.stock != null && dose.stockUsed > 0) dao.update(medicine.copy(stock = medicine.stock + dose.stockUsed))
        }
        val planned = dose.planned
        if (planned == null || planned > time.local()) {
            dao.deleteDose(dose.id) // It never came due by itself, so the plan will bring it back.
        } else {
            // Waits for the next ring instead of ringing at once.
            dao.update(dose.copy(status = Status.PENDING, answeredAt = null, note = "", stockUsed = 0.0, rungAt = time.now().minusSeconds(60)))
        }
    }

    suspend fun setNote(doseId: Long, note: String) = change {
        dao.dose(doseId)?.let { dao.update(it.copy(note = note.trim())) }
    }

    /** Corrects when a dose was taken. */
    suspend fun setTakenTime(doseId: Long, at: Instant) = change {
        dao.dose(doseId)?.takeIf { it.status == Status.TAKEN }?.let { dao.update(it.copy(answeredAt = at)) }
    }

    private suspend fun current(dose: Dose): Dose =
        (if (dose.id != 0L) dao.dose(dose.id) else dose.planned?.let { dao.dose(dose.medicineId, it) }) ?: dose

    private suspend fun write(dose: Dose): Dose {
        if (dose.id != 0L) return dose.also { dao.update(it) }
        return dose.copy(id = dao.insert(listOf(dose)).single())
    }

    // Used by the alarm

    suspend fun openDoses(): List<Dose> = dao.openDoses(time.local().toLocalDate().minusDays(1))
    suspend fun dose(id: Long): Dose? = dao.dose(id)
    suspend fun plannedAfter(medicineId: Long, after: LocalDateTime) = dao.plannedAfter(medicineId, after)
    suspend fun markRung(doses: List<Dose>) = database.withTransaction {
        doses.forEach { dose -> dao.dose(dose.id)?.let { dao.update(it.copy(rungAt = time.now())) } }
    }
    suspend fun markMissedShown(doses: List<Dose>) = database.withTransaction {
        doses.forEach { dose -> dao.dose(dose.id)?.let { dao.update(it.copy(missedShown = true)) } }
    }

    // People

    suspend fun saveProfile(profile: Profile): Long = change {
        if (profile.id == 0L) dao.insert(profile) else profile.id.also { dao.update(profile) }
    }

    /** Removes the person with all medicines and history. Returns the photos nobody uses any more. */
    suspend fun deleteProfile(id: Long): List<String> = change {
        val photos = dao.allMedicines().filter { it.profileId == id }.mapNotNull(Medicine::photo)
        dao.deleteDosesOf(id)
        dao.deleteMedicinesOf(id)
        dao.deleteProfile(id)
        photos
    }

    // Backup

    suspend fun everything(): Everything {
        fillDueDoses()
        return database.withTransaction { Everything(dao.allProfiles(), dao.allMedicines(), dao.allDoses()) }
    }

    /** Replaces all data at once. The time since the backup is not filled with missed doses. */
    suspend fun replaceAll(data: Everything) = change {
        dao.clearDoses()
        dao.clearMedicines()
        dao.clearProfiles()
        data.profiles.forEach { dao.insert(it) }
        data.medicines.forEach { dao.insert(it.copy(doneUntil = time.local())) }
        dao.insert(data.doses.map { if (it.status == Status.PENDING) it.copy(missedShown = true) else it })
        Unit
    }
}

data class Everything(val profiles: List<Profile>, val medicines: List<Medicine>, val doses: List<Dose>)
