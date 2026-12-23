package com.medchime.app.update

import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val TIMEOUT_MILLIS = 15_000
private const val MAX_ANSWER_BYTES = 1024 * 1024
private const val MAX_APK_BYTES = 200L * 1024 * 1024

/** Talks to GitHub. Sends nothing about the user. */
class UpdateClient(private val latestUrl: String, private val allowHttp: Boolean) {

    /** Null when nothing has been released yet. */
    suspend fun latest(): Release? = withContext(Dispatchers.IO) {
        val connection = open(latestUrl)
        try {
            when (connection.responseCode) {
                HttpURLConnection.HTTP_OK -> parseRelease(connection.inputStream.use { it.readLimited() })
                HttpURLConnection.HTTP_NOT_FOUND -> null
                else -> throw UpdateException("GitHub is not answering right now. Try again later.")
            }
        } finally {
            connection.disconnect()
        }
    }

    /** Saves the file only if its SHA-256 matches. A complete earlier download is used again. */
    suspend fun download(release: Release, target: File, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        if (release.sizeBytes !in 1..MAX_APK_BYTES) throw UpdateException("The update has an unexpected size, so it was not downloaded.")
        if (target.exists() && target.sha256() == release.sha256) return@withContext
        val folder = requireNotNull(target.absoluteFile.parentFile)
        folder.mkdirs()
        // Android needs its own copy while installing.
        if (folder.usableSpace < release.sizeBytes * 2) throw UpdateException("There is not enough free space for the update.")
        val part = File(target.path + ".part")
        val connection = open(release.apkUrl)
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw UpdateException("The download did not start. Try again later.")
            connection.inputStream.use { input -> copy(input, part, release.sizeBytes, onProgress) }
            if (part.length() != release.sizeBytes || part.sha256() != release.sha256) {
                throw UpdateException("The downloaded file is damaged or was changed, so it was deleted. Try again.")
            }
            target.delete()
            if (!part.renameTo(target)) throw UpdateException("The update could not be saved. Check your free space.")
        } finally {
            connection.disconnect()
            part.delete()
        }
    }

    private suspend fun copy(input: InputStream, file: File, expected: Long, onProgress: (Float) -> Unit) {
        file.outputStream().use { output ->
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                coroutineContext.ensureActive()
                val count = input.read(buffer)
                if (count < 0) return
                total += count
                if (total > expected) return // Longer than announced. The size check rejects it.
                output.write(buffer, 0, count)
                onProgress(total.toFloat() / expected)
            }
        }
    }

    private fun open(address: String): HttpURLConnection {
        val url = URL(address)
        if (url.protocol != "https" && !(allowHttp && url.protocol == "http")) {
            throw UpdateException("The update address is not secure, so it was not used.")
        }
        return (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MILLIS
            readTimeout = TIMEOUT_MILLIS
            setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream")
            setRequestProperty("User-Agent", "MedChime")
        }
    }

    private fun InputStream.readLimited(): String {
        val bytes = ByteArray(MAX_ANSWER_BYTES + 1)
        var size = 0
        while (size < bytes.size) {
            val count = read(bytes, size, bytes.size - size)
            if (count < 0) break
            size += count
        }
        if (size > MAX_ANSWER_BYTES) throw UpdateException("GitHub sent an answer that is too long.")
        return String(bytes, 0, size)
    }
}

fun File.sha256(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
