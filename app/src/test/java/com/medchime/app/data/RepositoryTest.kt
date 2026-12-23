package com.medchime.app.data

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.medchime.app.DAY
import com.medchime.app.FakeTime
import com.medchime.app.at
import com.medchime.app.domain.RingRules
import com.medchime.app.manila
import com.medchime.app.medicine
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Duration
import java.time.ZoneId
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class RepositoryTest {
    @get:Rule val temp = TemporaryFolder()
    private val time = FakeTime(at(7))
    private lateinit var database: MedDatabase
    private lateinit var repository: MedRepository
    private lateinit var settings: SettingsRepository
    private lateinit var backup: Backup
    private lateinit var photos: Photos

    @Before
    fun setUp() = runBlocking {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MedDatabase::class.java).build()
        repository = MedRepository(database, time)
        settings = SettingsRepository(PreferenceDataStoreFactory.create { File(temp.root, "s.preferences_pb") })
        photos = Photos(File(temp.root, "photos"))
        backup = Backup(repository, settings, photos, temp.root, time)
        repository.saveProfile(Profile(name = "Ana"))
        Unit
    }

    @After fun tearDown() = database.close()

    private suspend fun doses() = database.dao().allDoses()
    private suspend fun stock(id: Long) = repository.medicine(id)!!.stock

    @Test
    fun `new medicine has no doses from before it was added`() = runBlocking {
        repository.save(medicine(6, 8))
        time.set(at(9))
        repository.fillDueDoses()
        repository.fillDueDoses()
        assertEquals(listOf(at(8)), doses().map { it.planned })
    }

    @Test
    fun `device that was off gets every missed dose, none marked as taken`() = runBlocking {
        repository.save(medicine(8, 20))
        time.set(at(12, day = DAY.plusDays(2)))
        repository.fillDueDoses()
        assertEquals(5, doses().size)
        assertTrue(doses().all { it.status == Status.PENDING })
    }

    @Test
    fun `clock moved back does not repeat an answered dose`() = runBlocking {
        val id = repository.save(medicine(8))
        time.set(at(8, 1))
        repository.fillDueDoses()
        repository.take(doses().single())
        time.set(at(7))
        repository.fillDueDoses()
        time.set(at(9))
        repository.fillDueDoses()
        assertEquals(listOf(Status.TAKEN), doses().filter { it.medicineId == id }.map { it.status })
    }

    @Test
    fun `flying west removes doses that have not come yet and plans them again`() = runBlocking {
        repository.save(medicine(8))
        time.set(at(8, 1))
        repository.fillDueDoses()
        time.zone = ZoneId.of("Asia/Dubai") // 4:01 in the morning there.
        repository.fillDueDoses()
        assertEquals(0, doses().size)
        time.plusMinutes(240)
        repository.fillDueDoses()
        assertEquals(listOf(at(8)), doses().map { it.planned })
    }

    @Test
    fun `editing keeps the past as it was`() = runBlocking {
        val id = repository.save(medicine(8, 10))
        time.set(at(8, 1))
        repository.fillDueDoses()
        repository.save(repository.medicine(id)!!.copy(name = "New", times = listOf(java.time.LocalTime.of(7, 30), java.time.LocalTime.of(9, 0))))
        time.set(at(11))
        repository.fillDueDoses()
        assertEquals(listOf("Metformin" to at(8), "New" to at(9)), doses().map { it.name to it.planned })
    }

    @Test
    fun `same dose cannot be taken twice, from the alarm and the app`() = runBlocking {
        val id = repository.save(medicine(8).copy(stock = 10.0, amount = 2.0))
        time.set(at(8, 1))
        repository.fillDueDoses()
        val dose = doses().single()
        assertTrue(repository.take(dose) is TakeResult.Logged)
        assertEquals(TakeResult.AlreadyAnswered, repository.take(dose))
        assertNull(repository.skip(dose))
        assertEquals(8.0, stock(id)!!, 0.0)
    }

    @Test
    fun `taken early counts for the planned dose, and undo brings it back`() = runBlocking {
        val id = repository.save(medicine(8).copy(stock = 10.0))
        val early = repository.medicine(id)!!.doseAt(at(8), DAY)
        val logged = repository.take(early) as TakeResult.Logged
        assertEquals(TakeResult.AlreadyAnswered, repository.take(early))
        repository.undo(logged.dose.id)
        assertEquals(10.0, stock(id)!!, 0.0)
        time.set(at(8, 1))
        repository.fillDueDoses()
        assertEquals(Status.PENDING, doses().single().status)
    }

    @Test
    fun `undo returns only what was used, and does not ring at once`() = runBlocking {
        val id = repository.save(medicine(8).copy(stock = 0.5))
        time.set(at(8, 1))
        repository.fillDueDoses()
        repository.take(doses().single())
        assertEquals(0.0, stock(id)!!, 0.0)
        repository.undo(doses().single().id)
        assertEquals(0.5, stock(id)!!, 0.0)
        val dose = doses().single()
        assertEquals(Status.PENDING, dose.status)
        assertNull(dose.answeredAt)
    }

    @Test
    fun `guard warns, changes nothing, and can be overruled`() = runBlocking {
        val id = repository.save(medicine().copy(pattern = Pattern.AS_NEEDED, minGapMinutes = 240, stock = 5.0))
        fun one() = runBlocking { repository.medicine(id)!!.doseAt(null, DAY) }
        assertTrue(repository.take(one()) is TakeResult.Logged)
        time.plusMinutes(60)
        assertTrue(repository.take(one()) is TakeResult.Warned)
        assertEquals(1, doses().size)
        assertEquals(4.0, stock(id)!!, 0.0)
        assertTrue(repository.take(one(), force = true) is TakeResult.Logged)
        assertEquals(2, doses().size)
    }

    @Test
    fun `double tap on Log counts once`() = runBlocking {
        val id = repository.save(medicine().copy(pattern = Pattern.AS_NEEDED))
        repeat(2) { repository.take(repository.medicine(id)!!.doseAt(null, DAY)) }
        assertEquals(1, doses().size)
    }

    @Test
    fun `log it anyway keeps the time that was picked`() = runBlocking {
        val id = repository.save(medicine(8, 9).copy(minGapMinutes = 240))
        time.set(at(13))
        repository.fillDueDoses()
        repository.take(doses().first { it.planned == at(8) }, at(8).manila())
        val warned = repository.take(doses().first { it.planned == at(9) }, at(9).manila()) as TakeResult.Warned
        val logged = repository.take(warned.dose, warned.at, force = true) as TakeResult.Logged
        assertEquals(at(9).manila(), logged.dose.answeredAt)
        assertEquals(id, logged.dose.medicineId)
    }

    @Test
    fun `saving a form does not undo stock used meanwhile`() = runBlocking {
        val id = repository.save(medicine(8).copy(stock = 10.0))
        val opened = repository.medicine(id)!!
        time.set(at(8, 1))
        repository.fillDueDoses()
        repository.take(doses().single())
        repository.save(opened.copy(name = "New"), opened)
        assertEquals(9.0, stock(id)!!, 0.0)
        repository.save(opened.copy(stock = 30.0), opened)
        assertEquals(30.0, stock(id)!!, 0.0)
    }

    @Test
    fun `low stock is told once`() = runBlocking {
        val told = mutableListOf<String>()
        repository.onRanLow = { told += it.name }
        val id = repository.save(medicine().copy(pattern = Pattern.AS_NEEDED, stock = 4.0, refillAt = 2))
        repeat(4) { time.plusMinutes(1); repository.take(repository.medicine(id)!!.doseAt(null, DAY)) }
        assertEquals(listOf("Metformin"), told)
    }

    @Test
    fun `pausing stops a ringing dose and plans nothing meanwhile`() = runBlocking {
        val id = repository.save(medicine(8, 12, 20))
        time.set(at(8, 1))
        repository.fillDueDoses()
        repository.setPaused(id, true)
        time.set(at(13))
        repository.setPaused(id, false)
        time.set(at(21))
        repository.fillDueDoses()
        assertEquals(listOf(at(8) to Status.SKIPPED, at(20) to Status.PENDING), doses().map { it.planned to it.status })
    }

    @Test
    fun `removing a person removes only their data`() = runBlocking {
        val ben = repository.saveProfile(Profile(name = "Ben"))
        repository.save(medicine(8))
        val his = repository.save(medicine(8, profileId = ben).copy(photo = "p"))
        time.set(at(9))
        repository.fillDueDoses()
        assertEquals(listOf("p"), repository.deleteProfile(ben))
        assertNull(repository.medicine(his))
        assertEquals(listOf(1L), doses().map { it.profileId })
        assertEquals(listOf("Ana"), repository.profiles.first().map { it.name })
    }

    // Backup

    private suspend fun fill(): Pair<Everything, ByteArray> {
        val photo = "${UUID.randomUUID()}.jpg"
        photos.folder.mkdirs()
        photos.file(photo).writeBytes(byteArrayOf(1, 2, 3))
        settings.save(Settings(ready = true, rules = RingRules(10, 3), hideNames = true, theme = Theme.DARK))
        repository.save(medicine(8, 20).copy(photo = photo, stock = 9.5, minGapMinutes = 90, dailyMax = 4, endDay = DAY.plusDays(5), note = "with \"food\", é"))
        time.set(at(8, 1))
        repository.fillDueDoses()
        repository.take(doses().single())
        time.set(at(20, 1))
        repository.fillDueDoses()
        repository.snooze(doses().filter { it.status == Status.PENDING }.map { it.id }, Duration.ofMinutes(10))
        return repository.everything() to ByteArrayOutputStream().also { backup.save(it) }.toByteArray()
    }

    @Test
    fun `backup restores everything after a reinstall`() = runBlocking {
        val (before, file) = fill()
        repository.replaceAll(Everything(emptyList(), emptyList(), emptyList()))
        settings.save(Settings())
        photos.folder.deleteRecursively()

        backup.restore(backup.open(ByteArrayInputStream(file)))

        val after = repository.everything()
        assertEquals(before.profiles, after.profiles)
        assertEquals(before.medicines, after.medicines)
        assertEquals(before.doses.map { it.copy(rungAt = null, missedShown = false) }, after.doses.map { it.copy(rungAt = null, missedShown = false) })
        assertEquals(Settings(true, RingRules(10, 3), true, Theme.DARK), settings.current())
        assertArrayEquals(byteArrayOf(1, 2, 3), photos.file(after.medicines.single().photo!!).readBytes())
    }

    @Test
    fun `restoring an old backup does not invent missed doses`() = runBlocking {
        val (_, file) = fill()
        time.set(at(12, day = DAY.plusDays(4)))
        backup.restore(backup.open(ByteArrayInputStream(file)))
        assertEquals(2, repository.everything().doses.size)
    }

    @Test
    fun `damaged or foreign files change nothing`() = runBlocking {
        val (before, file) = fill()
        fun zip(name: String, text: String) = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { it.putNextEntry(ZipEntry(name)); it.write(text.toByteArray()) }
        }.toByteArray()
        val json = encodeBackup(BackupData(time.now(), before, Settings()))
        val bad = listOf(
            file.copyOf(200), "hello".toByteArray(), zip("other.txt", "x"), zip("medchime.json", "{}"),
            zip("medchime.json", json.replace("\"format\":1", "\"format\":2")), zip("medchime.json", json.replace("\"profileId\":1", "\"profileId\":7")),
            zip("medchime.json", json.replace("\"amount\":1", "\"amount\":-1")),
            zip("medchime.json", json.replace(Regex("\"startDay\":\"[^\"]*\""), "\"startDay\":\"+999999999-12-31\"")),
        )
        bad.forEachIndexed { index, bytes ->
            assertThrows("file $index", BackupException::class.java) { runBlocking { backup.open(ByteArrayInputStream(bytes)) } }
        }
        assertEquals(before, repository.everything())
    }

    @Test
    fun `photo names cannot leave the folder`() {
        assertFalse(Photos.isValidName("../../databases/medchime.db"))
        assertThrows(IllegalArgumentException::class.java) { photos.file("../x.jpg") }
    }
}
