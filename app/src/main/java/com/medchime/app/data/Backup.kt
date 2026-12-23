package com.medchime.app.data

import com.medchime.app.domain.RingRules
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.DateTimeException
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** [message] is shown to the user. */
class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class BackupData(val savedAt: Instant, val everything: Everything, val settings: Settings)

/** A checked backup that is ready to replace the current data. Its photos wait in [staging]. */
data class ReadyBackup(val data: BackupData, val staging: File)

private const val FORMAT = 1
private const val DATA = "medchime.json"
private const val MAX_JSON = 16 * 1024 * 1024
private const val MAX_PHOTO = 5 * 1024 * 1024
private const val MAX_FILES = 2_000
private const val MAX_TOTAL = 200L * 1024 * 1024
private const val MAX_TIMES = 48
private val YEARS = 1900..2200

class Backup(
    private val repository: MedRepository,
    private val settings: SettingsRepository,
    private val photos: Photos,
    private val cache: File,
    private val time: TimeSource,
) {
    suspend fun save(output: OutputStream) = withContext(Dispatchers.IO) {
        val everything = repository.everything()
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry(DATA))
            zip.write(encodeBackup(BackupData(time.now(), everything, settings.current())).toByteArray())
            zip.closeEntry()
            everything.medicines.mapNotNull(Medicine::photo).distinct().map(photos::file).filter(File::exists).forEach { file ->
                zip.putNextEntry(ZipEntry("photos/${file.name}"))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /** Checks the whole file. Nothing is changed yet. */
    suspend fun open(input: InputStream): ReadyBackup = withContext(Dispatchers.IO) {
        val staging = File(cache, "restore").apply { deleteRecursively(); mkdirs() }
        try {
            ReadyBackup(read(input, staging), staging)
        } catch (e: Exception) {
            staging.deleteRecursively()
            throw when (e) {
                is BackupException, is kotlinx.coroutines.CancellationException -> e
                is JSONException, is IOException, is DateTimeException, is IllegalArgumentException, is NoSuchElementException ->
                    BackupException("This file is damaged or is not a MedChime backup. Nothing was changed.", e)
                else -> e
            }
        }
    }

    private fun read(input: InputStream, staging: File): BackupData {
        var text: String? = null
        ZipInputStream(input).use { zip ->
            var count = 0
            var total = 0L
            generateSequence { zip.nextEntry }.forEach { entry ->
                if (++count > MAX_FILES) throw BackupException("This backup is too large. Nothing was changed.")
                val photo = entry.name.removePrefix("photos/")
                when {
                    entry.name == DATA -> text = String(zip.readUpTo(MAX_JSON))
                    entry.name.startsWith("photos/") && Photos.isValidName(photo) -> {
                        val bytes = zip.readUpTo(MAX_PHOTO)
                        total += bytes.size
                        if (total > MAX_TOTAL) throw BackupException("This backup is too large. Nothing was changed.")
                        require(Photos.isSmallEnough(bytes)) { "Photo too large" }
                        File(staging, photo).writeBytes(bytes)
                    }
                }
            }
        }
        return decodeBackup(text ?: throw BackupException("This file is not a MedChime backup. Nothing was changed."))
    }

    private fun InputStream.readUpTo(limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = read(buffer)
            if (count < 0) return output.toByteArray()
            if (output.size() + count > limit) throw BackupException("This backup is too large. Nothing was changed.")
            output.write(buffer, 0, count)
        }
    }

    /** Photos are copied first, so a failure leaves the current data untouched. */
    suspend fun restore(ready: ReadyBackup) = withContext(Dispatchers.IO) {
        val old = repository.allMedicines().mapNotNull(Medicine::photo).toSet()
        photos.folder.mkdirs()
        val used = ready.data.everything.medicines.mapNotNull(Medicine::photo).toSet()
        ready.staging.listFiles().orEmpty().filter { it.name in used }.forEach { it.copyTo(photos.file(it.name), overwrite = true) }
        val data = ready.data.everything
        val medicines = data.medicines.map { if (it.photo?.let(photos::file)?.exists() == false) it.copy(photo = null) else it }
        settings.save(ready.data.settings.copy(ready = true, sound = settings.current().sound))
        repository.replaceAll(data.copy(medicines = medicines))
        photos.delete((old - medicines.mapNotNull(Medicine::photo).toSet()).toList())
        ready.staging.deleteRecursively()
        Unit
    }
}

private val convert = Converters()

fun encodeBackup(data: BackupData): String = JSONObject().apply {
    put("format", FORMAT)
    put("savedAt", data.savedAt.toEpochMilli())
    put("settings", JSONObject().apply {
        put("every", data.settings.rules.everyMinutes)
        put("repeats", data.settings.rules.repeats)
        put("hideNames", data.settings.hideNames)
        put("theme", data.settings.theme.name)
    })
    put("profiles", JSONArray(data.everything.profiles.map {
        JSONObject().put("id", it.id).put("name", it.name).put("color", it.color)
    }))
    put("medicines", JSONArray(data.everything.medicines.map(::encode)))
    put("doses", JSONArray(data.everything.doses.map(::encode)))
}.toString()

private fun encode(it: Medicine) = JSONObject().apply {
    put("id", it.id); put("profileId", it.profileId); put("name", it.name); put("strength", it.strength)
    put("form", it.form.name); put("amount", it.amount); put("note", it.note); put("color", it.color); putOpt("photo", it.photo)
    put("pattern", it.pattern.name); put("times", convert.times(it.times)); put("weekdays", convert.days(it.weekdays))
    put("intervalDays", it.intervalDays); put("startDay", it.startDay.toString()); putOpt("endDay", it.endDay?.toString())
    putOpt("stock", it.stock); put("refillAt", it.refillAt); putOpt("minGapMinutes", it.minGapMinutes); putOpt("dailyMax", it.dailyMax)
    put("paused", it.paused); put("archived", it.archived); put("doneUntil", convert.text(it.doneUntil))
}

private fun encode(it: Dose) = JSONObject().apply {
    put("id", it.id); put("medicineId", it.medicineId); put("profileId", it.profileId); putOpt("planned", convert.text(it.planned))
    put("day", it.day.toString()); put("status", it.status.name); putOpt("answeredAt", it.answeredAt?.toEpochMilli())
    putOpt("snoozedUntil", it.snoozedUntil?.toEpochMilli()); put("missedShown", it.missedShown)
    put("name", it.name); put("strength", it.strength); put("form", it.form.name); put("amount", it.amount)
    put("note", it.note); put("stockUsed", it.stockUsed)
}

fun decodeBackup(text: String): BackupData {
    val json = JSONObject(text)
    if (json.getInt("format") > FORMAT) throw BackupException("This backup was made by a newer MedChime. Update the app first.")
    val profiles = json.getJSONArray("profiles").objects().map { Profile(it.id("id"), it.getString("name"), it.getInt("color")) }
    val medicines = json.getJSONArray("medicines").objects().map(::medicine)
    val doses = json.getJSONArray("doses").objects().map(::dose)
    val people = profiles.map(Profile::id).toSet()
    val known = medicines.map(Medicine::id).toSet()
    require(profiles.isNotEmpty() && people.size == profiles.size && known.size == medicines.size)
    require(doses.map(Dose::id).toSet().size == doses.size)
    require(medicines.all { it.profileId in people } && doses.all { it.profileId in people && it.medicineId in known })
    val saved = json.getJSONObject("settings")
    return BackupData(
        Instant.ofEpochMilli(json.getLong("savedAt")), Everything(profiles, medicines, doses),
        Settings(
            ready = true,
            rules = RingRules(saved.getInt("every").coerceIn(2, 30), saved.getInt("repeats").coerceIn(0, 12)),
            hideNames = saved.getBoolean("hideNames"), theme = Theme.valueOf(saved.getString("theme")),
        ),
    )
}

private fun JSONArray.objects() = List(length(), ::getJSONObject)
private fun JSONObject.id(key: String) = getLong(key).also { require(it > 0) }
private fun JSONObject.textOrNull(key: String) = if (isNull(key)) null else getString(key)
private fun JSONObject.amount(key: String) = getDouble(key).also { require(it.isFinite() && it >= 0) }

private fun java.time.LocalDate.checked() = also { require(year in YEARS) { "Impossible date" } }
private fun java.time.LocalDateTime.checked() = also { require(year in YEARS) { "Impossible date" } }

private fun medicine(it: JSONObject) = Medicine(
    id = it.id("id"), profileId = it.id("profileId"), name = it.getString("name"), strength = it.getString("strength"),
    form = Form.valueOf(it.getString("form")), amount = it.amount("amount"), note = it.getString("note"), color = it.getInt("color"),
    photo = it.textOrNull("photo")?.also { name -> require(Photos.isValidName(name)) },
    pattern = Pattern.valueOf(it.getString("pattern")), times = convert.times(it.getString("times")).also { times -> require(times.size <= MAX_TIMES) }, weekdays = convert.days(it.getInt("weekdays")),
    intervalDays = it.getInt("intervalDays").also { days -> require(days in 1..366) },
    startDay = java.time.LocalDate.parse(it.getString("startDay")).checked(), endDay = convert.date(it.textOrNull("endDay"))?.checked(),
    stock = if (it.isNull("stock")) null else it.amount("stock"), refillAt = it.getInt("refillAt"),
    minGapMinutes = if (it.isNull("minGapMinutes")) null else it.getInt("minGapMinutes"),
    dailyMax = if (it.isNull("dailyMax")) null else it.getInt("dailyMax"),
    paused = it.getBoolean("paused"), archived = it.getBoolean("archived"),
    doneUntil = requireNotNull(convert.dateTime(it.getString("doneUntil"))).checked(),
)

private fun dose(it: JSONObject) = Dose(
    id = it.id("id"), medicineId = it.id("medicineId"), profileId = it.id("profileId"), planned = convert.dateTime(it.textOrNull("planned"))?.checked(),
    day = java.time.LocalDate.parse(it.getString("day")).checked(), status = Status.valueOf(it.getString("status")),
    answeredAt = if (it.isNull("answeredAt")) null else Instant.ofEpochMilli(it.getLong("answeredAt")),
    snoozedUntil = if (it.isNull("snoozedUntil")) null else Instant.ofEpochMilli(it.getLong("snoozedUntil")),
    missedShown = it.getBoolean("missedShown"), name = it.getString("name"), strength = it.getString("strength"),
    form = Form.valueOf(it.getString("form")), amount = it.amount("amount"), note = it.getString("note"), stockUsed = it.amount("stockUsed"),
)
