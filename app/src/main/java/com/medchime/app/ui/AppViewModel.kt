package com.medchime.app.ui

import android.net.Uri
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.medchime.app.AppContainer
import com.medchime.app.alarm.SNOOZE_LENGTH
import com.medchime.app.data.BackupException
import com.medchime.app.data.Dose
import com.medchime.app.data.Medicine
import com.medchime.app.data.Profile
import com.medchime.app.data.ReadyBackup
import com.medchime.app.data.Settings
import com.medchime.app.data.TakeResult
import com.medchime.app.data.local
import com.medchime.app.domain.Today
import com.medchime.app.domain.buildToday
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AppState(val profiles: List<Profile>, val medicines: List<Medicine>, val settings: Settings) {
    fun person(id: Long) = profiles.firstOrNull { it.id == id }?.name.orEmpty()
}

/** A short notice. [undo] holds the doses the Undo button takes back. */
data class Message(val text: String, val undo: List<Long> = emptyList(), val number: Long = 0)

sealed interface BackupState {
    data object Idle : BackupState
    data class Working(val text: String) : BackupState
    data class Ask(val ready: ReadyBackup) : BackupState
    data class Done(val text: String, val failed: Boolean = false) : BackupState
}

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(private val container: AppContainer, saved: SavedStateHandle = SavedStateHandle()) : ViewModel() {
    private val repository = container.repository
    private val sharing = SharingStarted.WhileSubscribed(5_000)
    private val clock: Flow<Instant> = flow { while (true) { emit(container.time.now()); delay(CLOCK_MILLIS) } }

    val state: StateFlow<AppState?> = combine(repository.profiles, repository.medicines, container.settings.settings, ::AppState)
        .stateIn(viewModelScope, sharing, null)

    val person = MutableStateFlow<Long?>(null)
    val message = MutableStateFlow<Message?>(null)
    val warnings = MutableStateFlow<List<TakeResult.Warned>>(emptyList())
    val backup = MutableStateFlow<BackupState>(BackupState.Idle)
    /** Survives Android closing the app while the camera is open. */
    val draft: MutableStateFlow<Draft?> = saved.getMutableStateFlow("draft", null)

    private val nearDoses = clock.map { container.time.local().toLocalDate() }.distinctUntilChanged()
        .flatMapLatest { repository.doses(it.minusDays(2), it.plusDays(1)) }

    val today: StateFlow<Today?> = combine(state, person, nearDoses, clock) { app, who, doses, _ ->
        if (app == null) return@combine null
        val shown = who.takeIf { id -> app.profiles.any { it.id == id } }
        buildToday(container.time.now(), container.time.zone(), doses, app.medicines, app.settings.rules, shown)
    }.stateIn(viewModelScope, sharing, null)

    /** Everyone's due doses, for the alarm screen. */
    val dueNow: StateFlow<Today?> = combine(state, nearDoses, clock) { app, doses, _ ->
        app?.let { buildToday(container.time.now(), container.time.zone(), doses, it.medicines, it.settings.rules, null) }
    }.stateIn(viewModelScope, sharing, null)

    fun doses(from: LocalDate, to: LocalDate) = repository.doses(from, to)

    // Doses

    fun take(doses: List<Dose>, at: Instant? = null) = run {
        val results = doses.map { repository.take(it, at ?: container.time.now()) }
        val logged = results.filterIsInstance<TakeResult.Logged>().map(TakeResult.Logged::dose)
        if (logged.isNotEmpty()) say(if (logged.size == 1) "${logged.single().name} taken" else "${logged.size} doses taken", logged)
        warnings.value += results.filterIsInstance<TakeResult.Warned>()
    }

    /** From the notification, when the double-dose guard may have to ask. */
    fun takeIds(ids: LongArray) {
        container.scope.launch { take(ids.toList().mapNotNull { repository.dose(it) }) }
    }

    fun answerWarning(warned: TakeResult.Warned, logAnyway: Boolean) {
        warnings.value -= warned
        if (!logAnyway) return
        run {
            (repository.take(warned.dose, warned.at, force = true) as? TakeResult.Logged)?.let { say("${it.dose.name} taken", listOf(it.dose)) }
        }
    }

    fun skip(doses: List<Dose>, note: String = "") = run {
        val skipped = doses.mapNotNull { repository.skip(it, note) }
        if (skipped.isNotEmpty()) say(if (skipped.size == 1) "${skipped.single().name} skipped" else "${skipped.size} doses skipped", skipped)
    }

    fun snooze(doses: List<Dose>) = run {
        repository.snooze(doses.map(Dose::id), SNOOZE_LENGTH)
        message.value = Message("Rings again in 10 minutes", number = System.nanoTime())
    }

    fun undo(ids: List<Long>) = run {
        ids.forEach { repository.undo(it) }
        message.value = null
    }

    fun setNote(dose: Dose, note: String) = run { repository.setNote(dose.id, note) }
    fun setTakenTime(dose: Dose, at: Instant) = run { repository.setTakenTime(dose.id, at) }

    private fun say(text: String, doses: List<Dose>) {
        message.value = Message(text, doses.map(Dose::id), System.nanoTime())
    }

    // Medicines

    fun edit(medicine: Medicine?, profileId: Long) {
        draft.value = if (medicine == null) Draft.new(profileId, container.time.local().toLocalDate()) else Draft.of(medicine)
    }

    /** [temporary] is the camera's full-size original, deleted afterwards. */
    fun addPhoto(uri: Uri, temporary: java.io.File? = null) = run {
        try {
            val name = container.photos.add(container.context.contentResolver, uri)
            val old = draft.value ?: return@run container.photos.delete(listOf(name))
            if (old.photo != old.savedPhoto) container.photos.delete(listOfNotNull(old.photo))
            draft.value = old.copy(photo = name)
        } catch (e: IOException) {
            Log.w(TAG, "Photo not added", e)
            message.value = Message("That photo could not be opened. Try another one.", number = System.nanoTime())
        } finally {
            temporary?.delete()
        }
    }

    fun removePhoto() {
        val value = draft.value ?: return
        if (value.photo != value.savedPhoto) container.photos.delete(listOfNotNull(value.photo))
        draft.value = value.copy(photo = null)
    }

    /** True when the draft was complete. Otherwise its errors are shown. */
    fun saveDraft(): Boolean {
        val value = draft.value ?: return false
        val medicine = value.toMedicine()
        if (medicine == null) {
            draft.value = value.copy(showErrors = true)
            return false
        }
        container.scope.launch {
            repository.save(medicine, opened = value.original)
            if (value.savedPhoto != medicine.photo) container.photos.delete(listOfNotNull(value.savedPhoto))
        }
        draft.value = null
        return true
    }

    fun dropDraft() {
        val value = draft.value ?: return
        if (value.photo != value.savedPhoto) container.photos.delete(listOfNotNull(value.photo))
        draft.value = null
    }

    fun setPaused(medicine: Medicine, paused: Boolean) = run { repository.setPaused(medicine.id, paused) }
    fun setArchived(medicine: Medicine, archived: Boolean) = run { repository.setArchived(medicine.id, archived) }

    // People, settings, data

    fun saveProfile(profile: Profile) = run { repository.saveProfile(profile.copy(name = profile.name.trim())) }
    fun deleteProfile(profile: Profile) = run { container.photos.delete(repository.deleteProfile(profile.id)) }

    fun finishSetup(name: String) = run {
        if (repository.profileNames().isEmpty()) repository.saveProfile(Profile(name = name.trim()))
        container.settings.save(container.settings.current().copy(ready = true))
    }

    fun change(edit: (Settings) -> Settings) = run {
        container.settings.save(edit(container.settings.current()))
        container.alarms.refresh()
    }

    fun saveBackup(uri: Uri) = work("Saving backup") {
        val output = container.context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("No output")
        container.backup.save(output)
        BackupState.Done("Backup saved. Keep the file somewhere safe. It is not encrypted.")
    }

    fun openBackup(uri: Uri) = work("Checking backup") {
        val input = container.context.contentResolver.openInputStream(uri) ?: throw IOException("No input")
        BackupState.Ask(input.use { container.backup.open(it) })
    }

    fun restore(ready: ReadyBackup) = work("Restoring") {
        container.backup.restore(ready)
        person.value = null
        BackupState.Done("Backup restored.")
    }

    private fun work(text: String, block: suspend () -> BackupState) {
        backup.value = BackupState.Working(text)
        container.scope.launch {
            backup.value = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupException) {
                BackupState.Done(e.message.orEmpty(), failed = true)
            } catch (e: Exception) {
                Log.w(TAG, "Backup problem", e)
                BackupState.Done("That did not work. Check your free space and try again.", failed = true)
            }
        }
    }

    fun cancelRestore(ready: ReadyBackup) {
        backup.value = BackupState.Idle
        container.scope.launch { ready.staging.deleteRecursively() }
    }

    fun deleteEverything() = run {
        container.repository.replaceAll(com.medchime.app.data.Everything(emptyList(), emptyList(), emptyList()))
        container.photos.folder.deleteRecursively()
        listOf("shared", "restore").forEach { java.io.File(container.context.cacheDir, it).deleteRecursively() }
        container.notifier.clearAll()
        container.settings.save(Settings())
        person.value = null
        message.value = null
    }

    /** Runs to the end even if the screen closes, so no answer to an alarm is lost. */
    private fun run(block: suspend () -> Unit) {
        container.scope.launch { block() }
    }

    override fun onCleared() = dropDraft()

    private companion object {
        const val TAG = "MedChime"
        const val CLOCK_MILLIS = 10_000L
    }
}
