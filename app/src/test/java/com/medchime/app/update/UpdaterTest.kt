package com.medchime.app.update

import android.app.Application
import android.content.pm.PackageInstaller
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.medchime.app.data.TimeSource
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class UpdaterTest {
    @get:Rule
    val temp = TemporaryFolder()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val apk = ByteArray(300_000) { (it % 251).toByte() }
    private val threads = Executors.newCachedThreadPool()
    private lateinit var server: ServerSocket
    private lateinit var folder: File
    private lateinit var updater: Updater
    private var now = Instant.parse("2026-12-23T04:00:00Z")
    private val checks = AtomicInteger()
    private var status = 200
    private var tag = "v0.2.0"
    private var served = apk
    private var hold: CountDownLatch? = null
    private var problem: String? = null
    private var installed: File? = null

    private val base get() = "http://127.0.0.1:${server.localPort}"
    private val sha get() = File(temp.root, "original").apply { writeBytes(apk) }.sha256()
    private fun json(digest: String = "\"digest\":\"sha256:$sha\",") = """{"tag_name":"$tag","body":"New badges","assets":[
        {"name":"MedChime-${tag.drop(1)}.apk",$digest"size":${apk.size},"browser_download_url":"$base/app.apk"}]}"""

    @Before
    fun setUp() {
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        threads.execute {
            runCatching {
                while (true) {
                    val socket = server.accept()
                    threads.execute { runCatching { socket.use(::answer) } }
                }
            }
        }
        folder = File(temp.root, "update")
        updater = newUpdater("$base/latest")
    }

    private fun answer(socket: Socket) {
        val request = socket.getInputStream().bufferedReader()
        val path = request.readLine().split(" ")[1]
        while (request.readLine().isNotEmpty()) Unit
        val output = socket.getOutputStream()
        if (path == "/latest") {
            checks.incrementAndGet()
            output.write("HTTP/1.1 $status Test\r\nConnection: close\r\n\r\n${json()}".toByteArray())
            return
        }
        output.write("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n".toByteArray())
        output.write(served, 0, served.size / 2)
        output.flush()
        hold?.await(10, TimeUnit.SECONDS)
        output.write(served, served.size / 2, served.size - served.size / 2)
    }

    private var stores = 0
    private fun newUpdater(url: String) = Updater(
        UpdateClient(url, allowHttp = true),
        object : ApkInstaller {
            override fun problemWith(apk: File) = problem
            override suspend fun install(apk: File) { installed = apk }
        },
        folder, "0.1.0",
        PreferenceDataStoreFactory.create(scope = scope, produceFile = { File(temp.root, "u${stores++}.preferences_pb") }),
        object : TimeSource {
            override fun now() = now
            override fun zone() = ZoneOffset.UTC
        },
        scope,
    )

    @After
    fun tearDown() {
        hold?.countDown()
        server.close()
        threads.shutdownNow()
        scope.cancel()
    }

    private suspend inline fun <reified T : UpdateState> await(crossinline ok: (T) -> Boolean = { true }): T =
        withTimeout(10_000) { updater.state.first { it is T && ok(it) } as T }

    @Test
    fun `finds, downloads and installs a newer version`() = runBlocking {
        updater.checkIfDue()
        assertEquals("New badges", await<UpdateState.Available>().release.notes)

        delay(50)
        updater.update()
        await<UpdateState.Installing>()
        withTimeout(5_000) { while (installed == null) delay(10) }

        assertTrue(installed!!.readBytes().contentEquals(apk))
    }

    @Test
    fun `same or older version is up to date`() = runBlocking {
        listOf("v0.1.0", "v0.0.9").forEach {
            tag = it
            updater.check()
            await<UpdateState.UpToDate>()
            delay(50)
        }
    }

    @Test
    fun `asks GitHub at most every 12 hours`() = runBlocking {
        tag = "v0.1.0"
        updater.checkIfDue()
        await<UpdateState.UpToDate>()
        delay(100)

        now = now.plusSeconds(11 * 3600)
        updater.checkIfDue()
        delay(300)
        assertEquals(1, checks.get())

        now = now.plusSeconds(3600)
        updater.checkIfDue()
        withTimeout(5_000) { while (checks.get() < 2) delay(10) }
    }

    @Test
    fun `later hides the update until the next check`() = runBlocking {
        updater.checkIfDue()
        await<UpdateState.Available>()
        updater.later()
        delay(200)
        updater.checkIfDue()
        delay(200)
        assertEquals(UpdateState.Idle, updater.state.value)

        now = now.plusSeconds(13 * 3600)
        updater.checkIfDue()
        await<UpdateState.Available>()
        Unit
    }

    @Test
    fun `tampered or cut off file is deleted and never installed`() = runBlocking {
        val changed = apk.copyOf().also { it[1000] = 99 }
        listOf(changed, apk.copyOf(apk.size - 10), apk + 1).forEach { bad ->
            served = bad
            updater.check()
            await<UpdateState.Available> { it.problem == null }
            delay(50)
            updater.update()
            assertTrue(await<UpdateState.Available> { it.problem != null }.problem!!.contains("deleted"))
            assertEquals(emptyList<File>(), folder.listFiles().orEmpty().toList())
            delay(50)
        }
        assertNull(installed)
    }

    @Test
    fun `file from someone else is deleted and never installed`() = runBlocking {
        problem = "not made by MedChime's developer"
        updater.check()
        await<UpdateState.Available>()
        delay(50)
        updater.update()

        assertEquals(problem, await<UpdateState.Available> { it.problem != null }.problem)
        assertEquals(emptyList<File>(), folder.listFiles().orEmpty().toList())
        assertNull(installed)
    }

    @Test
    fun `cancelled download leaves nothing behind and can be repeated`() = runBlocking {
        hold = CountDownLatch(1)
        updater.check()
        await<UpdateState.Available>()
        delay(50)
        updater.update()
        await<UpdateState.Downloading> { it.progress > 0.4f }

        updater.cancel()
        hold!!.countDown()
        assertNull(await<UpdateState.Available>().problem)
        withTimeout(5_000) { while (folder.listFiles().orEmpty().isNotEmpty()) delay(10) }

        delay(100)
        updater.update()
        await<UpdateState.Installing>()
        Unit
    }

    @Test
    fun `no internet is quiet when opening and explained when asked`() = runBlocking {
        updater = newUpdater("http://127.0.0.1:1/latest")
        updater.checkIfDue()
        delay(500)
        assertEquals(UpdateState.Idle, updater.state.value)

        updater.check()
        assertTrue(await<UpdateState.CheckFailed>().message.contains("internet"))
    }

    @Test
    fun `no release yet means up to date, and server trouble is explained`() = runBlocking {
        status = 404
        updater.check()
        await<UpdateState.UpToDate>()
        delay(50)
        status = 503
        updater.check()
        assertTrue(await<UpdateState.CheckFailed>().message.contains("not answering"))
    }

    @Test
    fun `saying no to Android keeps the update available`() = runBlocking {
        updater.check()
        await<UpdateState.Available>()
        delay(50)
        updater.update()
        await<UpdateState.Installing>()

        updater.onInstallFinished(PackageInstaller.STATUS_FAILURE_ABORTED)
        assertNull(await<UpdateState.Available>().problem)
    }

    @Test
    fun `coming back without answering Android offers the update again`() = runBlocking {
        updater.check()
        await<UpdateState.Available>()
        delay(50)
        updater.update()
        await<UpdateState.Installing>()
        delay(100)

        updater.checkIfDue()
        await<UpdateState.Available>()
        Unit
    }

    @Test
    fun `release without a checksum or app file is refused`() {
        assertThrows(UpdateException::class.java) { parseRelease(json(digest = "")) }
        assertThrows(UpdateException::class.java) { parseRelease("""{"tag_name":"v1.0.0","assets":[]}""") }
        assertThrows(UpdateException::class.java) { parseRelease("<html>") }
    }

    @Test
    fun `plain http is refused outside test builds`() {
        assertThrows(UpdateException::class.java) { runBlocking { UpdateClient("$base/latest", allowHttp = false).latest() } }
        assertEquals(0, checks.get())
    }

    @Test
    fun `versions compare by number`() {
        assertTrue(isNewer("1.10.0", "1.9.9"))
        assertTrue(isNewer("v2.0.0", "1.99.99"))
        assertFalse(isNewer("1.0.0", "1.0.0"))
        assertFalse(isNewer("1.0.0-beta", "0.9.0"))
        assertFalse(isNewer("latest", "0.9.0"))
    }

    @Test
    fun `only a newer MedChime with the same key may replace this one`() {
        val mine = ApkIdentity("com.medchime.app", 5, setOf("a"))
        assertNull(problemWith(mine.copy(versionCode = 6), mine))
        listOf(
            null, mine, mine.copy(versionCode = 4), mine.copy(packageName = "x", versionCode = 6),
            mine.copy(versionCode = 6, signers = setOf("b")), mine.copy(versionCode = 6, signers = setOf("a", "b")),
            mine.copy(versionCode = 6, signers = emptySet()),
        ).forEach { assertNotNull("$it", problemWith(it, mine)) }
    }
}
