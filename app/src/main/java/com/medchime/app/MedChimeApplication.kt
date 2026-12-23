package com.medchime.app

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import com.medchime.app.alarm.AlarmCheck
import com.medchime.app.alarm.AlarmNotifier
import com.medchime.app.alarm.Alarms
import com.medchime.app.alarm.LockedAlarm
import com.medchime.app.data.Backup
import com.medchime.app.data.DeviceTime
import com.medchime.app.data.MedDatabase
import com.medchime.app.data.MedRepository
import com.medchime.app.data.Photos
import com.medchime.app.data.SettingsRepository
import com.medchime.app.update.AndroidApkInstaller
import com.medchime.app.update.UpdateClient
import com.medchime.app.update.Updater
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MedChimeApplication : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        // After a restart the data is encrypted until the first unlock. LockedReceiver works until then.
        if (LockedAlarm.isUnlocked(this)) container.scope.launch { container.alarms.refresh() }
    }
}

/** Creates each shared object once. */
class AppContainer(val context: Context) {
    /** For work that must finish even if the screen closes. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val time = DeviceTime

    private val dataStore = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { Log.e("MedChime", "Settings were damaged and reset", it); emptyPreferences() },
    ) { context.preferencesDataStoreFile("settings") }

    val settings = SettingsRepository(dataStore)
    val repository = MedRepository(MedDatabase.create(context), time)
    val photos = Photos(File(context.filesDir, "photos"))
    val notifier = AlarmNotifier(context)
    val alarms = Alarms(context, repository, settings, notifier, time)
    val alarmCheck = AlarmCheck(context, notifier, alarms)
    val backup = Backup(repository, settings, photos, context.cacheDir, time)

    val updater = Updater(
        client = UpdateClient(BuildConfig.UPDATE_URL, allowHttp = BuildConfig.DEBUG),
        installer = AndroidApkInstaller(context),
        folder = File(context.cacheDir, "update"),
        installedVersion = BuildConfig.VERSION_NAME,
        store = dataStore,
        time = time,
        scope = scope,
    )

    init {
        repository.rules = { settings.current().rules }
        repository.onChanged = alarms::refresh
        repository.onRanLow = { medicine ->
            val person = repository.profileNames()[medicine.profileId].orEmpty()
            notifier.showRefill(medicine, person, settings.current().hideNames)
        }
    }
}

val Context.container: AppContainer get() = (applicationContext as MedChimeApplication).container
