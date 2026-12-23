package com.medchime.app.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.medchime.app.MainActivity
import com.medchime.app.data.Dose
import com.medchime.app.data.MedRepository
import com.medchime.app.data.Medicine
import com.medchime.app.data.Settings
import com.medchime.app.data.SettingsRepository
import com.medchime.app.data.TimeSource
import com.medchime.app.data.local
import com.medchime.app.domain.DoseState
import com.medchime.app.domain.RingRules
import com.medchime.app.domain.Tick
import com.medchime.app.domain.isRinging
import com.medchime.app.domain.nextPlanned
import com.medchime.app.domain.nextTick
import com.medchime.app.domain.shouldStartRinging
import com.medchime.app.domain.stateAt
import java.time.Instant
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Works out from the saved doses what should ring, and sets one alarm for the next moment something changes.
 * [refresh] can run at any time and any number of times.
 */
class Alarms(
    private val context: Context,
    private val repository: MedRepository,
    private val settings: SettingsRepository,
    private val notifier: AlarmNotifier,
    private val time: TimeSource,
) {
    private val manager = context.getSystemService(AlarmManager::class.java)
    private val mutex = Mutex()

    suspend fun refresh() = mutex.withLock {
        val saved = settings.current()
        repository.fillDueDoses()
        ring(saved)
        val next = nextTick(saved.rules)
        if (next == null) manager.cancel(tickIntent()) else manager.setTick(context, next, tickIntent())
        LockedAlarm.save(context, next?.at)
        manager.cancel(LockedAlarm.intent(context, 0))
        notifier.cancelLocked()
    }

    private suspend fun ring(saved: Settings) {
        val rules = saved.rules
        val hideNames = saved.hideNames
        val now = time.now()
        val zone = time.zone()
        val names = repository.profileNames()
        val open = repository.openDoses()
        val due = open.filter { it.stateAt(now, zone, rules) == DoseState.DUE }
        val starting = due.filter { it.shouldStartRinging(now, zone, rules) }
        repository.markRung(starting)

        val groups = due.groupBy(Dose::profileId)
        notifier.keepOnly(groups.keys)
        val notices = groups.map { (profileId, doses) ->
            val sound = when {
                doses.any { it in starting } -> Sound.START
                doses.any { it.isRinging(now) } -> Sound.KEEP
                else -> Sound.QUIET
            }
            val asksFirst = doses.any { repository.medicine(it.medicineId)?.hasLimits == true }
            DueNotice(profileId, names[profileId].orEmpty(), doses, sound, hideNames, asksFirst)
        }
        notifier.showDue(notices, saved.sound?.let(Uri::parse))

        val stillMissed = open.filter { it.stateAt(now, zone, rules) == DoseState.MISSED }
        notifier.keepMissed(stillMissed.map(Dose::profileId).toSet())
        val missed = stillMissed.filter { !it.missedShown }
        missed.groupBy(Dose::profileId).forEach { (id, doses) -> notifier.showMissed(id, names[id].orEmpty(), doses, hideNames) }
        repository.markMissedShown(missed)
    }

    private suspend fun nextTick(rules: RingRules): Tick? {
        val now = time.now()
        val open = repository.openDoses().mapNotNull { it.nextTick(now, time.zone(), rules) }
        val planned = repository.allMedicines().filter(Medicine::active).mapNotNull { nextUnanswered(it) }
        return (open + planned).minWithOrNull(compareBy(Tick::at).thenByDescending(Tick::rings))
    }

    /** Skips doses that were already taken early. */
    private suspend fun nextUnanswered(medicine: Medicine): Tick? {
        // Not from now: a dose that came due since the last fill would be skipped for good.
        val filled = medicine.doneUntil
        val known = repository.plannedAfter(medicine.id, filled).map(Dose::planned).toSet()
        return generateSequence(medicine.nextPlanned(filled)) { medicine.nextPlanned(it) }
            .firstOrNull { it !in known }
            ?.let { Tick(it.atZone(time.zone()).toInstant(), rings = true) }
    }

    fun canBeExact(): Boolean = manager.canBeExact()

    fun scheduleTest(after: java.time.Duration) {
        val at: Instant = time.now().plus(after)
        manager.setTick(context, Tick(at, rings = true), AlarmReceiver.pending(context, AlarmReceiver.TEST, 1))
    }

    private fun tickIntent() = AlarmReceiver.pending(context, AlarmReceiver.TICK, 0)
}

private fun AlarmManager.canBeExact() = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || canScheduleExactAlarms()

/** Rings use the alarm clock kind, which Android never delays. */
fun AlarmManager.setTick(context: Context, tick: Tick, intent: PendingIntent) {
    val at = tick.at.toEpochMilli()
    val openApp = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    when {
        !canBeExact() -> setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        tick.rings -> setAlarmClock(AlarmManager.AlarmClockInfo(at, openApp), intent)
        else -> setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
    }
}
