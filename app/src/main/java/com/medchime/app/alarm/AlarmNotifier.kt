package com.medchime.app.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.medchime.app.MainActivity
import com.medchime.app.R
import com.medchime.app.data.Dose
import com.medchime.app.data.Medicine
import com.medchime.app.domain.stockLeft
import com.medchime.app.ui.doseText

/** START rings from the beginning, KEEP leaves a running ring alone, QUIET only shows the notice. */
enum class Sound { START, KEEP, QUIET }

data class DueNotice(
    val profileId: Long,
    val person: String,
    val doses: List<Dose>,
    val sound: Sound,
    val hideNames: Boolean,
    /** Opens the alarm screen for Taken, because the double-dose guard may have to ask. */
    val asksFirst: Boolean,
) {
    val id get() = profileId.toInt()
}

class AlarmNotifier(private val context: Context) {
    val manager: NotificationManager = context.getSystemService(NotificationManager::class.java)

    init {
        val ring = NotificationChannel(RING, "Medicine alarms", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Rings when a dose is due"
            setSound(null, null) // RingService plays it.
        }
        val loud = NotificationChannel(LOUD, "Medicine alarms, spare sound", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Used when Android does not let MedChime play its alarm"
            setSound(RingService.chime(context), RingService.ALARM_SOUND)
            enableVibration(true)
        }
        val quiet = NotificationChannel(QUIET, "Waiting and missed doses", NotificationManager.IMPORTANCE_LOW)
        val refill = NotificationChannel(REFILL, "Refill reminders", NotificationManager.IMPORTANCE_DEFAULT)
        manager.createNotificationChannels(listOf(ring, loud, quiet, refill))
    }

    /** One notice per person. The sound service holds one of the ringing ones, because Android requires that. */
    fun showDue(notices: List<DueNotice>, sound: Uri?) {
        val (quiet, ringing) = notices.partition { it.sound == Sound.QUIET }
        quiet.forEach { manager.notify(QUIET, it.id, due(it, QUIET).setOnlyAlertOnce(true).build()) }
        val held = RingService.current?.takeIf { it.kind == RingKind.DOSE }?.id
        val holder = ringing.firstOrNull { it.id == held } ?: ringing.firstOrNull { it.sound == Sound.START } ?: ringing.firstOrNull()
        if (holder == null) {
            RingService.stop(RingKind.DOSE)
        } else if (holder.id != held || ringing.any { it.sound == Sound.START }) {
            val started = RingService.start(context, RingRequest(RingKind.DOSE, holder.id, ring(holder, RING), sound))
            if (!started) manager.notify(holder.id, insistent(ring(holder, LOUD)))
        }
        ringing.filter { it != holder || it.id == held }.forEach { manager.notify(it.id, ring(it, RING)) }
        ringing.forEach { manager.cancel(QUIET, it.id) }
        quiet.forEach { manager.cancel(it.id) }
    }

    private fun ring(notice: DueNotice, channel: String): Notification = due(notice, channel)
        .setFullScreenIntent(openAlarm(notice.id), true).setOnlyAlertOnce(notice.sound == Sound.KEEP).build()

    private fun insistent(notification: Notification) = notification.apply { flags = flags or Notification.FLAG_INSISTENT }

    /** After a restart, before the first unlock. Names are still encrypted then. */
    fun showLocked(ring: Boolean) {
        val text = if (ring) "Unlock your device to see which." else "Unlock your device to check for missed doses."
        fun build(channel: String) = base(channel, "Medicine may be due", text, hideNames = true, shownWhenHidden = text)
            .setCategory(Notification.CATEGORY_ALARM).setContentIntent(openApp()).build()
        if (!ring) return manager.notify(LOCKED, LOCKED_ID, build(QUIET))
        manager.notify(LOCKED, LOCKED_ID, build(QUIET)) // Stays after the sound ends.
        if (!RingService.start(context, RingRequest(RingKind.LOCKED, LOCKED_ID, build(RING)))) manager.notify(LOCKED_ID, insistent(build(LOUD)))
    }

    fun cancelLocked() {
        RingService.stop(RingKind.LOCKED)
        manager.cancel(LOCKED, LOCKED_ID)
        manager.cancel(LOCKED_ID)
    }

    private fun due(notice: DueNotice, channel: String): Notification.Builder {
        val title = "Medicine for ${notice.person}"
        val ids = notice.doses.map(Dose::id).toLongArray()
        val request = notice.profileId.toInt()
        val taken = if (notice.asksFirst) openAlarm(request, take = ids) else AlarmReceiver.pending(context, AlarmReceiver.TAKE, request, ids)
        val builder = base(channel, title, notice.doses.joinToString("\n") { "${it.name}, ${doseText(it)}" }, notice.hideNames)
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .setContentIntent(openAlarm(request))
        builder.addAction(action(if (notice.doses.size == 1) "Taken" else "Take all", taken))
        builder.addAction(action("Snooze 10 min", AlarmReceiver.pending(context, AlarmReceiver.SNOOZE, request, ids)))
        return builder
    }

    fun showMissed(profileId: Long, person: String, doses: List<Dose>, hideNames: Boolean) {
        val title = if (doses.size == 1) "$person missed a dose" else "$person missed ${doses.size} doses"
        val text = doses.map(Dose::name).distinct().joinToString(", ") + "\nOpen MedChime to log it if it was taken."
        manager.notify(
            MISSED, profileId.toInt(),
            base(QUIET, title, text, hideNames).setAutoCancel(true).setContentIntent(openApp()).build(),
        )
    }

    fun showRefill(medicine: Medicine, person: String, hideNames: Boolean) {
        val left = medicine.stockLeft()?.text ?: return
        manager.notify(
            REFILL, medicine.id.toInt(),
            base(REFILL, "Refill needed for $person", "${medicine.name}: $left", hideNames).setAutoCancel(true).setContentIntent(openApp()).build(),
        )
    }

    fun showZoneChanged() = manager.notify(
        ZONE, 0,
        base(QUIET, "Time zone changed", "Your doses now follow the local time here. Ask your doctor or pharmacist if the shift matters.", hideNames = false)
            .setAutoCancel(true).setContentIntent(openApp()).build(),
    )

    fun showTest(sound: Uri?) {
        val open = PendingIntent.getActivity(
            context, TEST_ID, Intent(context, AlarmActivity::class.java).putExtra(AlarmActivity.TEST, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = base(RING, "Test alarm", "Your alarm works. Tap to stop it.", hideNames = false)
            .setCategory(Notification.CATEGORY_ALARM).setFullScreenIntent(open, true).setContentIntent(open)
            .build()
        if (!RingService.start(context, RingRequest(RingKind.TEST, TEST_ID, notification, sound))) manager.notify(TEST_ID, insistent(notification))
    }

    fun stopTest() {
        RingService.stop(RingKind.TEST)
        manager.cancel(TEST_ID)
    }

    /** Removes notices of people who have nothing due any more. */
    fun keepOnly(profileIds: Set<Long>) {
        manager.activeNotifications
            .filter { (it.tag == null && it.id < TEST_ID) || it.tag == QUIET }
            .filter { it.id.toLong() !in profileIds }
            .forEach { manager.cancel(it.tag, it.id) }
    }

    /** A dose that was logged later is no longer missed. A stale notice could cause a second dose. */
    fun keepMissed(profileIds: Set<Long>) = manager.activeNotifications
        .filter { it.tag == MISSED && it.id.toLong() !in profileIds }.forEach { manager.cancel(it.tag, it.id) }

    fun clearAll() = manager.cancelAll()

    /** On the lock screen the phone's own privacy setting decides, and then shows only the title. */
    private fun base(
        channel: String, title: String, names: String, hideNames: Boolean, shownWhenHidden: String = "Open MedChime to see the medicine.",
    ): Notification.Builder {
        val text = if (hideNames) shownWhenHidden else names
        val builder = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(context.getColor(R.color.icon_background))
            .setContentTitle(title)
            .setContentText(text.replace("\n", "; "))
            .setStyle(Notification.BigTextStyle().bigText(text))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        val public = Notification.Builder(context, channel).setSmallIcon(R.drawable.ic_notification)
            .setColor(context.getColor(R.color.icon_background)).setContentTitle(title).build()
        return builder.setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(public)
    }

    private fun action(title: String, intent: PendingIntent) = Notification.Action.Builder(null, title, intent).build()

    private fun openAlarm(request: Int, take: LongArray? = null): PendingIntent {
        val intent = Intent(context, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .setAction(if (take == null) "show" else "take").putExtra(AlarmActivity.TAKE, take)
        return PendingIntent.getActivity(context, request, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun openApp() = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val RING = "ring"
        const val LOUD = "ring_loud"
        const val QUIET = "quiet"
        const val REFILL = "refill"
        const val MISSED = "missed"
        const val LOCKED = "locked"
        const val LOCKED_ID = 900_002
        const val ZONE = "zone"
        const val TEST_ID = 900_001
    }
}
