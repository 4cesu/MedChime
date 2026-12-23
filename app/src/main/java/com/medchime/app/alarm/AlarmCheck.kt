package com.medchime.app.alarm

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

enum class Check { BATTERY, NOTIFICATIONS, EXACT, FULL_SCREEN, VOLUME }

data class CheckResult(val check: Check, val title: String, val detail: String, val ok: Boolean)

/** Looks for phone settings that could silence or delay an alarm. */
class AlarmCheck(private val context: Context, private val notifier: AlarmNotifier, private val alarms: Alarms) {
    fun run(): List<CheckResult> = listOf(notifications(), exact(), fullScreen(), volume(), battery()).sortedBy(CheckResult::ok)

    private fun notifications(): CheckResult {
        val channel = notifier.manager.getNotificationChannel(AlarmNotifier.RING)
        val allowed = notifier.manager.areNotificationsEnabled()
        val loud = channel.importance >= NotificationManager.IMPORTANCE_HIGH
        val detail = when {
            !allowed -> "Off, so no alarm can ring"
            !loud -> "Alarms are not allowed to pop up"
            else -> "Allowed"
        }
        return CheckResult(Check.NOTIFICATIONS, "Notifications", detail, allowed && loud)
    }

    private fun exact() = alarms.canBeExact().let {
        CheckResult(Check.EXACT, "Exact alarm times", if (it) "Allowed" else "Off, so alarms may be late", it)
    }

    private fun fullScreen(): CheckResult {
        val ok = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || notifier.manager.canUseFullScreenIntent()
        return CheckResult(Check.FULL_SCREEN, "Full screen when locked", if (ok) "Allowed" else "Off, so you only see a small notice", ok)
    }

    private fun volume(): CheckResult {
        val audio = context.getSystemService(AudioManager::class.java)
        val percent = audio.getStreamVolume(AudioManager.STREAM_ALARM) * 100 / audio.getStreamMaxVolume(AudioManager.STREAM_ALARM).coerceAtLeast(1)
        val silent = notifier.manager.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_NONE
        val detail = when {
            silent -> "Do Not Disturb is set to total silence"
            percent < 30 -> "$percent%, which is easy to miss"
            else -> "$percent%"
        }
        return CheckResult(Check.VOLUME, "Alarm volume", detail, !silent && percent >= 30)
    }

    private fun battery(): CheckResult {
        val restricted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            context.getSystemService(ActivityManager::class.java).isBackgroundRestricted
        val ok = !restricted && context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
        return CheckResult(Check.BATTERY, "Battery limits", if (ok) "MedChime is not limited" else "Your phone may close MedChime to save power", ok)
    }

    /** The settings page that fixes [check]. A reminder app is what Android's battery question is meant for. */
    @SuppressLint("BatteryLife", "InlinedApi")
    fun fix(check: Check): Intent {
        val app = Uri.fromParts("package", context.packageName, null)
        return when (check) {
            Check.NOTIFICATIONS -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            Check.EXACT -> Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, app)
            Check.FULL_SCREEN -> Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, app)
            Check.VOLUME -> Intent(Settings.ACTION_SOUND_SETTINGS)
            Check.BATTERY -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, app)
        }
    }

    fun appSettings() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
}
