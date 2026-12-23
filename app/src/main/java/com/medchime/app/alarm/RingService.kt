package com.medchime.app.alarm

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import com.medchime.app.R
import com.medchime.app.domain.RING_LENGTH
import java.io.IOException

enum class RingKind { DOSE, TEST, LOCKED }

/** [sound] is the user's own choice, null for MedChime's chime. */
class RingRequest(val kind: RingKind, val id: Int, val notification: Notification, val sound: Uri? = null)

/**
 * Plays the alarm. A notification alone is not enough: Android cuts its sound
 * when a full-screen alarm opens over the lock screen.
 */
class RingService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val timeUp = Runnable { finish(keepNotice = shown?.kind == RingKind.DOSE) }
    private var player: MediaPlayer? = null
    private var playing: Uri? = null
    private var shown: RingRequest? = null

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android demands this call even if the alarm was answered in the meantime.
        val request = latest ?: return START_NOT_STICKY.also { stopSelf() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(request.id, request.notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        } else {
            startForeground(request.id, request.notification)
        }
        shown = request
        if (current == null) {
            finish(keepNotice = false)
            return START_NOT_STICKY
        }
        val sound = request.sound ?: chime(this)
        if (player == null || playing != sound) play(sound)
        main.removeCallbacks(timeUp)
        // The next tick normally stops the sound. This is for when it does not come.
        main.postDelayed(timeUp, RING_LENGTH.toMillis() + GRACE_MILLIS)
        return START_NOT_STICKY
    }

    private fun play(sound: Uri) {
        silence()
        playing = sound
        player = open(sound) ?: open(chime(this))
        if (player == null) Log.e(TAG, "No alarm sound could be played")
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        @Suppress("DEPRECATION")
        getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createWaveform(VIBRATION, 0), attributes)
    }

    private fun open(sound: Uri): MediaPlayer? {
        val new = MediaPlayer()
        return try {
            new.setAudioAttributes(ALARM_SOUND)
            new.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
            new.setDataSource(this, sound)
            new.isLooping = true
            new.prepare()
            val calling = getSystemService(AudioManager::class.java).mode in listOf(AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION)
            if (calling) new.setVolume(CALL_VOLUME, CALL_VOLUME)
            new.start()
            new
        } catch (e: IOException) {
            failed(new, e)
        } catch (e: SecurityException) {
            failed(new, e)
        } catch (e: IllegalStateException) {
            failed(new, e)
        } catch (e: IllegalArgumentException) {
            failed(new, e)
        }
    }

    private fun failed(player: MediaPlayer, cause: Exception): MediaPlayer? {
        Log.w(TAG, "Alarm sound not playable", cause)
        player.release()
        return null
    }

    private fun silence() {
        player?.release()
        player = null
        playing = null
        getSystemService(Vibrator::class.java)?.cancel()
    }

    private fun finish(keepNotice: Boolean) {
        main.removeCallbacks(timeUp)
        silence()
        stopForeground(if (keepNotice) STOP_FOREGROUND_DETACH else STOP_FOREGROUND_REMOVE)
        if (current === shown) current = null
        stopSelf()
    }

    override fun onDestroy() {
        main.removeCallbacks(timeUp)
        silence()
        instance = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "MedChimeAlarm"
        private const val GRACE_MILLIS = 5_000L
        private const val CALL_VOLUME = 0.2f
        private val VIBRATION = longArrayOf(0, 500, 300, 500, 1200)
        val ALARM_SOUND: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

        /** What should be ringing. Null means silence. */
        @Volatile var current: RingRequest? = null
            private set
        @Volatile private var latest: RingRequest? = null
        @Volatile private var instance: RingService? = null

        fun chime(context: Context): Uri = Uri.parse("android.resource://${context.packageName}/${R.raw.chime}")

        /** False when Android does not allow it now. Then the notification has to make the sound. */
        fun start(context: Context, request: RingRequest): Boolean {
            latest = request
            current = request
            return try {
                context.startForegroundService(Intent(context, RingService::class.java))
                true
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Alarm service not allowed", e)
                current = null
                false
            }
        }

        fun stop(kind: RingKind) {
            if (current?.kind != kind) return
            current = null
            Handler(Looper.getMainLooper()).post { if (current == null) instance?.takeIf { it.shown != null }?.finish(keepNotice = false) }
        }
    }
}
