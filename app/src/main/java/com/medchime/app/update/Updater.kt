package com.medchime.app.update

import android.content.pm.PackageInstaller
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import com.medchime.app.data.TimeSource
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class CheckFailed(val message: String) : UpdateState

    /** [problem] says why the last try did not work. */
    data class Available(val release: Release, val problem: String? = null) : UpdateState
    data class Downloading(val release: Release, val progress: Float) : UpdateState
    data class Installing(val release: Release) : UpdateState

    val hasRelease get() = this is Available || this is Downloading || this is Installing
}

/** Finds, checks and installs new versions. Never forces one, and stays quiet if GitHub is unreachable. */
class Updater(
    private val client: UpdateClient,
    private val installer: ApkInstaller,
    private val folder: File,
    private val installedVersion: String,
    private val store: DataStore<Preferences>,
    private val time: TimeSource,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private var job: Job? = null

    /** Called when the app opens. Asks GitHub at most every 12 hours, or again while an update waits. */
    fun checkIfDue() = start {
        // Back in the app without an answer to Android's question, so offer the update again.
        (_state.value as? UpdateState.Installing)?.let { _state.value = UpdateState.Available(it.release) }
        if (_state.value.hasRelease) return@start
        val last = store.data.first()[LAST_CHECK]?.let(Instant::ofEpochMilli)
        val now = time.now()
        if (last != null && last <= now && last.plus(CHECK_EVERY) > now) return@start
        find(quiet = true)
    }

    fun check() = start { find(quiet = false) }

    /** Hides the update until the next check is due. */
    fun later() {
        if (_state.value !is UpdateState.Available) return
        _state.value = UpdateState.Idle
        scope.launch { rememberCheck() }
    }

    fun update() {
        val release = (_state.value as? UpdateState.Available)?.release ?: return
        start {
            _state.value = UpdateState.Downloading(release, 0f)
            _state.value = try {
                val apk = File(folder, "MedChime-${release.version}.apk")
                client.download(release, apk) { _state.value = UpdateState.Downloading(release, it) }
                installer.problemWith(apk)?.let { problem ->
                    apk.delete()
                    throw UpdateException(problem)
                }
                _state.value = UpdateState.Installing(release)
                installer.install(apk)
                return@start
            } catch (e: CancellationException) {
                _state.value = UpdateState.Available(release)
                throw e
            } catch (e: Exception) {
                UpdateState.Available(release, messageFor(e))
            }
        }
    }

    fun cancel() {
        if (_state.value is UpdateState.Downloading) job?.cancel()
    }

    /** After a success Android replaces and closes the app, so only the other cases matter here. */
    fun onInstallFinished(status: Int) {
        val release = (_state.value as? UpdateState.Installing)?.release ?: return
        val problem = when (status) {
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> null
            PackageInstaller.STATUS_FAILURE_STORAGE -> "There is not enough free space for the update."
            PackageInstaller.STATUS_FAILURE_BLOCKED -> "This device blocked the update."
            else -> "Android could not install the update. Your data is safe. Try again later."
        }
        _state.value = UpdateState.Available(release, problem)
    }

    private suspend fun find(quiet: Boolean) {
        if (!quiet) _state.value = UpdateState.Checking
        _state.value = try {
            val latest = client.latest()
            if (latest != null && isNewer(latest.version, installedVersion)) {
                UpdateState.Available(latest)
            } else {
                rememberCheck()
                folder.deleteRecursively()
                UpdateState.UpToDate
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = messageFor(e)
            if (quiet) UpdateState.Idle else UpdateState.CheckFailed(message)
        }
    }

    private fun messageFor(e: Exception): String {
        Log.w("MedChimeUpdate", "Update problem", e)
        return when (e) {
            is UpdateException -> e.message.orEmpty()
            is IOException -> "No connection to GitHub. Check your internet and try again."
            else -> "The update did not work. Try again later."
        }
    }

    private suspend fun rememberCheck() {
        store.edit { it[LAST_CHECK] = time.now().toEpochMilli() }
    }

    @Synchronized
    private fun start(work: suspend () -> Unit) {
        if (job?.isActive == true) return
        job = scope.launch { work() }
    }

    private companion object {
        val CHECK_EVERY: Duration = Duration.ofHours(12)
        val LAST_CHECK = longPreferencesKey("last_update_check")
    }
}
