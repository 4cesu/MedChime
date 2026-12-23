package com.medchime.app.alarm

import android.app.KeyguardManager
import android.app.Notification
import android.content.Intent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.medchime.app.MedChimeApplication
import com.medchime.app.container
import com.medchime.app.data.Medicine
import com.medchime.app.data.Pattern
import com.medchime.app.data.Profile
import com.medchime.app.data.Settings
import com.medchime.app.data.Status
import com.medchime.app.data.doseAt
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w320dp-h568dp")
class AlarmScreenTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val context: MedChimeApplication = ApplicationProvider.getApplicationContext()
    private val repository get() = context.container.repository
    private var ana = 0L

    @Before
    fun setUp() = runBlocking {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        RingKind.entries.forEach(RingService::stop)
        ana = repository.saveProfile(Profile(name = "Ana"))
        context.container.settings.save(Settings(ready = true))
    }

    /** A dose that came due a minute ago. */
    private fun due(name: String, gap: Int? = null): Long = runBlocking {
        val planned = LocalDateTime.now().minusMinutes(1).withNano(0)
        val id = repository.save(
            Medicine(profileId = ana, name = name, pattern = Pattern.DAILY, times = listOf(planned.toLocalTime()), startDay = planned.toLocalDate().minusDays(1), doneUntil = planned, minGapMinutes = gap),
        )
        // Logged early and undone: that leaves an open dose, as if the alarm had just come.
        val dose = repository.medicine(id)!!.doseAt(planned, planned.toLocalDate())
        repository.skip(dose)
        repository.undo(repository.everything().doses.single { it.medicineId == id }.id)
        id
    }

    private fun doses() = runBlocking { repository.everything().doses }
    private fun open(intent: Intent = Intent(context, AlarmActivity::class.java)) = ActivityScenario.launch<AlarmActivity>(intent)
    private fun waitFor(text: String) = rule.waitUntilAtLeastOneExists(hasText(text, substring = true), 10_000)

    @Test
    fun `take both logs both and closes`() {
        due("Metformin"); due("Amlodipine")
        open().use {
            waitFor("Medicine for Ana")
            rule.onNodeWithText("Take both").performClick()
            rule.waitUntil(10_000) { doses().all { it.status == Status.TAKEN } }
        }
        assertEquals(2, doses().size)
    }

    @Test
    fun `snooze and skip answer the alarm`() {
        due("Metformin")
        open().use {
            waitFor("Metformin")
            rule.onNodeWithText("Snooze 10 min").performClick()
            rule.waitUntil(10_000) { doses().single().snoozedUntil != null }
        }
        due("Amlodipine")
        open().use {
            waitFor("Amlodipine")
            rule.onNodeWithText("Skip").performClick()
            rule.waitUntil(10_000) { doses().any { it.status == Status.SKIPPED } }
        }
    }

    @Test
    fun `hidden names stay hidden while locked, also in the double-dose warning`() {
        val id = due("Metformin", gap = 240)
        runBlocking {
            context.container.settings.save(Settings(ready = true, hideNames = true))
            val medicine = repository.medicine(id)!!
            repository.take(medicine.doseAt(null, java.time.LocalDate.now()), java.time.Instant.now().minusSeconds(600))
        }
        shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        open().use {
            waitFor("Unlock to see the name")
            rule.onNodeWithText("Taken").performClick()
            waitFor("The gap you set ends")
            assertTrue(rule.onAllNodesWithText("Metformin", substring = true).fetchSemanticsNodes().isEmpty())
            rule.onNodeWithText("Log it anyway").performClick()
            rule.waitUntil(10_000) { doses().count { it.status == Status.TAKEN } == 2 }
        }
    }

    @Test
    fun `test alarm shows and stops`() {
        context.container.notifier.showTest(null)
        assertEquals(RingKind.TEST, RingService.current?.kind)
        open(Intent(context, AlarmActivity::class.java).putExtra(AlarmActivity.TEST, true)).use {
            waitFor("Your alarm works")
            rule.onNodeWithText("Stop").performClick()
        }
        assertNull(RingService.current)
    }

    @Test
    fun `sound service holds the notice while ringing and lets go after`() {
        val notification = Notification.Builder(context, AlarmNotifier.RING).setSmallIcon(android.R.drawable.ic_dialog_info).build()
        RingService.start(context, RingRequest(RingKind.DOSE, 5, notification))
        val service = Robolectric.buildService(RingService::class.java).create().startCommand(0, 1).get()
        assertEquals(5, shadowOf(service).lastForegroundNotificationId)
        RingService.stop(RingKind.TEST)
        assertEquals("Another kind does not stop it", 5, RingService.current?.id)
        RingService.stop(RingKind.DOSE)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertTrue(shadowOf(service).isForegroundStopped)
    }
}
