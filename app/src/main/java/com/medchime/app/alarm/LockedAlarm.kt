package com.medchime.app.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.UserManager
import com.medchime.app.domain.Tick
import java.time.Duration
import java.time.Instant

/**
 * After a restart Android keeps the medicines encrypted until the first unlock.
 * Only the time of the next alarm is stored outside, so it can still ring, without any name.
 */
object LockedAlarm {
    private const val NEXT = "next"

    private fun store(context: Context) = context.createDeviceProtectedStorageContext().getSharedPreferences("next_alarm", Context.MODE_PRIVATE)

    fun save(context: Context, at: Instant?) = store(context).edit().apply { if (at == null) remove(NEXT) else putLong(NEXT, at.toEpochMilli()) }.apply()

    fun next(context: Context): Instant? = store(context).getLong(NEXT, 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli)

    fun isUnlocked(context: Context) = context.getSystemService(UserManager::class.java).isUserUnlocked

    fun intent(context: Context, count: Int): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, LockedReceiver::class.java).setAction(LockedReceiver.RING).addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra(LockedReceiver.COUNT, count),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

/** Works before the first unlock. Must not touch the database, the settings or the container. */
class LockedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (LockedAlarm.isUnlocked(context)) return AlarmReceiver.pending(context, AlarmReceiver.TICK, 0).send()
        val next = LockedAlarm.next(context) ?: return
        val now = Instant.now()
        val notifier = AlarmNotifier(context)
        if (intent.action != RING) {
            if (Duration.between(next, now) > TOO_LATE) notifier.showLocked(ring = false) else schedule(context, maxOf(next, now.plusSeconds(5)), 0)
            return
        }
        notifier.showLocked(ring = true)
        val count = intent.getIntExtra(COUNT, 0)
        if (count < REPEATS) schedule(context, now.plus(STEP), count + 1)
    }

    private fun schedule(context: Context, at: Instant, count: Int) =
        context.getSystemService(AlarmManager::class.java).setTick(context, Tick(at, rings = true), LockedAlarm.intent(context, count))

    companion object {
        const val RING = "com.medchime.app.LOCKED_RING"
        const val COUNT = "count"
        private const val REPEATS = 6
        private val STEP: Duration = Duration.ofMinutes(5)
        private val TOO_LATE: Duration = Duration.ofMinutes(35)
    }
}
