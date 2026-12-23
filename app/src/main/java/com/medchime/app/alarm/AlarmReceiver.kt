package com.medchime.app.alarm

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.medchime.app.container
import java.time.Duration
import kotlinx.coroutines.launch

val SNOOZE_LENGTH: Duration = Duration.ofMinutes(10)

/** Wakes up for alarms, notification buttons, restarts, app updates and clock changes. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = context.container
        val ids = intent.getLongArrayExtra(IDS) ?: longArrayOf()
        val pending = goAsync()
        container.scope.launch {
            try {
                when (intent.action) {
                    TAKE -> ids.forEach { id -> container.repository.dose(id)?.let { container.repository.take(it) } }
                    SNOOZE -> container.repository.snooze(ids.toList(), SNOOZE_LENGTH)
                    TEST -> container.notifier.showTest(container.settings.current().sound?.let(android.net.Uri::parse))
                    Intent.ACTION_TIMEZONE_CHANGED -> {
                        container.alarms.refresh()
                        if (container.repository.allMedicines().any { it.active }) container.notifier.showZoneChanged()
                    }
                    else -> container.alarms.refresh()
                }
            } catch (e: Exception) {
                Log.e("MedChimeAlarm", "Could not handle ${intent.action}", e)
                throw e
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val TICK = "com.medchime.app.TICK"
        const val TAKE = "com.medchime.app.TAKE"
        const val SNOOZE = "com.medchime.app.SNOOZE"
        const val TEST = "com.medchime.app.TEST"
        private const val IDS = "ids"

        fun pending(context: Context, action: String, request: Int, ids: LongArray? = null): PendingIntent = PendingIntent.getBroadcast(
            context, request,
            Intent(context, AlarmReceiver::class.java).setAction(action).addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra(IDS, ids),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
