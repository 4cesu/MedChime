package com.medchime.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.medchime.app.domain.RingRules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class Theme(val label: String) { SYSTEM("Same as phone"), LIGHT("Light"), DARK("Dark") }

data class Settings(
    val ready: Boolean = false,
    val rules: RingRules = RingRules(),
    val hideNames: Boolean = false,
    val theme: Theme = Theme.SYSTEM,
    /** Address of the user's own alarm sound, null for the chime. Not in backups, since it belongs to one device. */
    val sound: String? = null,
)

class SettingsRepository(private val store: DataStore<Preferences>) {
    val settings: Flow<Settings> = store.data.map { saved ->
        Settings(
            ready = saved[READY] ?: false,
            rules = RingRules((saved[EVERY] ?: 5).coerceIn(2, 30), (saved[REPEATS] ?: 6).coerceIn(0, 12)),
            hideNames = saved[HIDE_NAMES] ?: false,
            theme = Theme.entries.firstOrNull { it.name == saved[THEME] } ?: Theme.SYSTEM,
            sound = saved[SOUND],
        )
    }

    suspend fun current(): Settings = settings.first()

    suspend fun save(value: Settings) {
        store.edit {
            it[READY] = value.ready
            it[EVERY] = value.rules.everyMinutes
            it[REPEATS] = value.rules.repeats
            it[HIDE_NAMES] = value.hideNames
            it[THEME] = value.theme.name
            if (value.sound == null) it.remove(SOUND) else it[SOUND] = value.sound
        }
    }

    private companion object {
        val READY = booleanPreferencesKey("ready")
        val EVERY = intPreferencesKey("ring_every_minutes")
        val REPEATS = intPreferencesKey("ring_repeats")
        val HIDE_NAMES = booleanPreferencesKey("hide_names")
        val THEME = stringPreferencesKey("theme")
        val SOUND = stringPreferencesKey("sound")
    }
}
