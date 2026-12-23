package com.medchime.app.alarm

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.medchime.app.DAY
import com.medchime.app.FakeTime
import com.medchime.app.at
import com.medchime.app.data.MedDatabase
import com.medchime.app.data.MedRepository
import com.medchime.app.data.Profile
import com.medchime.app.data.Settings
import com.medchime.app.data.SettingsRepository
import com.medchime.app.data.Status
import com.medchime.app.data.doseAt
import com.medchime.app.manila
import com.medchime.app.medicine
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [26, 36])
class AlarmsTest {
    @get:Rule val temp = TemporaryFolder()
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val time = FakeTime(at(7))
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val alarmManager = shadowOf(context.getSystemService(AlarmManager::class.java))
    private lateinit var database: MedDatabase
    private lateinit var repository: MedRepository
    private lateinit var settings: SettingsRepository
    private lateinit var alarms: Alarms

    @Before
    fun setUp() = runBlocking {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        RingKind.entries.forEach(RingService::stop)
        database = Room.inMemoryDatabaseBuilder(context, MedDatabase::class.java).build()
        repository = MedRepository(database, time)
        settings = SettingsRepository(PreferenceDataStoreFactory.create { File(temp.root, "s.preferences_pb") })
        alarms = Alarms(context, repository, settings, AlarmNotifier(context), time)
        repository.onChanged = alarms::refresh
        repository.rules = { settings.current().rules }
        repository.saveProfile(Profile(name = "Ana"))
        Unit
    }

    @After fun tearDown() = database.close()

    private fun next(): Instant? = alarmManager.peekNextScheduledAlarm()?.let { Instant.ofEpochMilli(it.triggerAtMs) }
    private fun notice(tag: String, id: Int = 1): Notification? = manager.activeNotifications.firstOrNull { it.tag == tag && it.id == id }?.notification

    /** Either held by the sound service or shown next to it. */
    private fun ring(id: Int = 1): Notification? =
        RingService.current?.takeIf { it.id == id }?.notification ?: manager.activeNotifications.firstOrNull { it.tag == null && it.id == id }?.notification
    private suspend fun moveTo(hour: Int, minute: Int) { time.set(at(hour, minute)); alarms.refresh() }

    @Test
    fun `rings on time, gets quiet, rings again and ends as missed`() = runBlocking {
        repository.save(medicine(8))
        assertEquals(at(8).manila(), next())
        assertNotNull("Rings must use the alarm clock kind", alarmManager.peekNextScheduledAlarm()!!.alarmClockInfo)

        moveTo(8, 0)
        val ring = ring()!!
        assertEquals(RingService::class.java.name, shadowOf(context).nextStartedService.component?.className)
        assertNotNull(ring.fullScreenIntent)
        assertEquals(at(8, 1).manila(), next())

        moveTo(8, 1)
        assertNull("The sound stops", RingService.current)
        assertNull(ring())
        assertNotNull(notice(AlarmNotifier.QUIET))
        assertEquals(at(8, 5).manila(), next())

        moveTo(8, 5)
        assertNotNull(ring())

        moveTo(8, 35)
        assertNull(ring())
        assertNull(notice(AlarmNotifier.QUIET))
        assertNotNull(notice(AlarmNotifier.MISSED))
        assertEquals(at(8, day = DAY.plusDays(1)).manila(), next())

        manager.cancelAll()
        alarms.refresh()
        assertNull("Missed is told once", notice(AlarmNotifier.MISSED))
    }

    @Test
    fun `any answer stops every notice for that dose`() = runBlocking {
        repository.save(medicine(8))
        moveTo(8, 0)
        repository.take(repository.openDoses().single())
        assertNull(RingService.current)
        assertEquals(0, manager.activeNotifications.size)
        assertEquals(at(8, day = DAY.plusDays(1)).manila(), next())
    }

    @Test
    fun `snooze is quiet for ten minutes, then rings`() = runBlocking {
        repository.save(medicine(8))
        moveTo(8, 0)
        repository.snooze(repository.openDoses().map { it.id }, Duration.ofMinutes(10))
        assertEquals(0, manager.activeNotifications.size)
        assertEquals(at(8, 10).manila(), next())
        moveTo(8, 10)
        assertNotNull(ring())
    }

    @Test
    fun `people ring separately and taking one leaves the other`() = runBlocking {
        val ben = repository.saveProfile(Profile(name = "Ben"))
        repository.save(medicine(8))
        repository.save(medicine(8, profileId = ben))
        moveTo(8, 0)
        assertNotNull(ring())
        assertNotNull(ring(ben.toInt()))
        repository.take(repository.openDoses().first { it.profileId == 1L })
        assertNull(ring())
        assertNotNull(ring(ben.toInt()))
    }

    @Test
    fun `dose taken early does not ring`() = runBlocking {
        val id = repository.save(medicine(8))
        repository.take(repository.medicine(id)!!.doseAt(at(8), DAY))
        assertEquals(at(8, day = DAY.plusDays(1)).manila(), next())
        moveTo(8, 0)
        assertEquals(0, manager.activeNotifications.size)
    }

    @Test
    fun `device off during the dose shows it as missed, late start still rings`() = runBlocking {
        repository.save(medicine(8, 12))
        moveTo(12, 3)
        assertNotNull(notice(AlarmNotifier.MISSED))
        assertNotNull(ring())
    }

    @Test
    fun `notices never name the medicine when names are hidden`() = runBlocking {
        settings.save(Settings(ready = true, hideNames = true))
        repository.save(medicine(8))
        moveTo(8, 0)
        val ring = ring()!!
        assertEquals(Notification.VISIBILITY_PRIVATE, ring.visibility)
        assertNull(ring.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT))
        assertFalse("Metformin" in ring.extras.toString() || "Metformin" in ring.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    }

    @Test
    fun `logging a missed dose later removes its notice`() = runBlocking {
        repository.save(medicine(8))
        moveTo(9, 0)
        assertNotNull(notice(AlarmNotifier.MISSED))
        repository.take(repository.openDoses().single())
        assertNull(notice(AlarmNotifier.MISSED))
    }

    @Test
    fun `second person does not cut off the sound of the first`() = runBlocking {
        val ben = repository.saveProfile(Profile(name = "Ben"))
        repository.save(medicine(8))
        repository.save(medicine(8, profileId = ben))
        moveTo(8, 0)
        val held = RingService.current?.id
        repository.take(repository.openDoses().first { it.profileId != held?.toLong() })
        assertEquals(held, RingService.current?.id)
        repository.take(repository.openDoses().single())
        assertNull(RingService.current)
    }

    @Test
    fun `after a restart the alarm rings before the first unlock`() = runBlocking {
        repository.save(medicine(8))
        assertEquals(at(8).manila(), LockedAlarm.next(context))
        shadowOf(context.getSystemService(android.os.UserManager::class.java)).setUserUnlocked(false)
        LockedAlarm.save(context, Instant.now().plusSeconds(600))
        LockedReceiver().onReceive(context, android.content.Intent(android.content.Intent.ACTION_LOCKED_BOOT_COMPLETED))
        LockedReceiver().onReceive(context, android.content.Intent(LockedReceiver.RING))
        assertEquals(RingKind.LOCKED, RingService.current?.kind)
        assertNotNull(notice(AlarmNotifier.LOCKED, AlarmNotifier.LOCKED_ID))
        alarms.refresh()
        assertNull("Unlocking takes over", RingService.current)
    }

    @Test
    fun `nothing planned means no alarm`() = runBlocking {
        val id = repository.save(medicine(8))
        repository.setArchived(id, true)
        assertNull(next())
        assertEquals(0, repository.openDoses().count { it.status == Status.PENDING })
    }
}
