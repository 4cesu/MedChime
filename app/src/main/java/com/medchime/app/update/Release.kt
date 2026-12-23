package com.medchime.app.update

import org.json.JSONException
import org.json.JSONObject

/** [message] is shown to the user. */
class UpdateException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class Release(val version: String, val notes: String, val apkUrl: String, val sha256: String, val sizeBytes: Long)

private val VERSION = Regex("""v?(\d{1,6})\.(\d{1,6})\.(\d{1,6})""")
private val SHA_256 = Regex("[0-9a-f]{64}")

/** Reads GitHub's "latest release" answer. */
fun parseRelease(text: String): Release {
    try {
        val json = JSONObject(text)
        val version = json.getString("tag_name").removePrefix("v")
        val assets = json.getJSONArray("assets")
        val apk = List(assets.length(), assets::getJSONObject).firstOrNull { it.getString("name") == "MedChime-$version.apk" }
            ?: throw UpdateException("The new version has no app file yet. Try again later.")
        val sha256 = apk.optString("digest").removePrefix("sha256:").lowercase()
        if (!SHA_256.matches(sha256)) throw UpdateException("The new version cannot be checked for safety, so it was not downloaded.")
        return Release(
            version = version,
            notes = if (json.isNull("body")) "" else json.getString("body").trim(),
            apkUrl = apk.getString("browser_download_url"),
            sha256 = sha256,
            sizeBytes = apk.getLong("size"),
        )
    } catch (e: JSONException) {
        throw UpdateException("GitHub sent an answer MedChime does not understand. Try again later.", e)
    }
}

/** False when either version is not like 1.2.3. */
fun isNewer(candidate: String, installed: String): Boolean {
    val new = parts(candidate) ?: return false
    val old = parts(installed) ?: return false
    val difference = new.zip(old).firstOrNull { (a, b) -> a != b } ?: return false
    return difference.first > difference.second
}

private fun parts(version: String): List<Int>? = VERSION.matchEntire(version)?.groupValues?.drop(1)?.map(String::toInt)
