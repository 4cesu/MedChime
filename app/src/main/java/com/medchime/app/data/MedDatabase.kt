package com.medchime.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.Flow

/** Never add a destructive fallback here. Every version change needs a tested migration. */
@Database(entities = [Profile::class, Medicine::class, Dose::class], version = 1)
@TypeConverters(Converters::class)
abstract class MedDatabase : RoomDatabase() {
    abstract fun dao(): MedDao

    companion object {
        fun create(context: Context): MedDatabase =
            Room.databaseBuilder(context.applicationContext, MedDatabase::class.java, "medchime.db").build()
    }
}

@Dao
interface MedDao {
    @Query("SELECT * FROM profile ORDER BY id") fun profiles(): Flow<List<Profile>>
    @Query("SELECT * FROM profile ORDER BY id") suspend fun allProfiles(): List<Profile>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(profile: Profile): Long
    @Update suspend fun update(profile: Profile)
    @Query("DELETE FROM profile WHERE id = :id") suspend fun deleteProfile(id: Long)
    @Query("DELETE FROM medicine WHERE profileId = :id") suspend fun deleteMedicinesOf(id: Long)
    @Query("DELETE FROM dose WHERE profileId = :id") suspend fun deleteDosesOf(id: Long)

    @Query("SELECT * FROM medicine ORDER BY name COLLATE NOCASE") fun medicines(): Flow<List<Medicine>>
    @Query("SELECT * FROM medicine") suspend fun allMedicines(): List<Medicine>
    @Query("SELECT * FROM medicine WHERE id = :id") suspend fun medicine(id: Long): Medicine?
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(medicine: Medicine): Long
    @Update suspend fun update(medicine: Medicine)

    @Query("SELECT * FROM dose WHERE day BETWEEN :from AND :to ORDER BY day, planned, answeredAt, id")
    fun doses(from: LocalDate, to: LocalDate): Flow<List<Dose>>
    @Query("SELECT * FROM dose") suspend fun allDoses(): List<Dose>
    @Query("SELECT * FROM dose WHERE id = :id") suspend fun dose(id: Long): Dose?
    @Query("SELECT * FROM dose WHERE medicineId = :medicineId AND planned = :planned")
    suspend fun dose(medicineId: Long, planned: LocalDateTime): Dose?
    @Query("SELECT * FROM dose WHERE status = 'PENDING' AND (missedShown = 0 OR day >= :since)")
    suspend fun openDoses(since: LocalDate): List<Dose>
    @Query("SELECT * FROM dose WHERE medicineId = :medicineId AND status = 'TAKEN' AND answeredAt >= :since AND id != :except")
    suspend fun taken(medicineId: Long, since: Instant, except: Long): List<Dose>
    @Query("SELECT * FROM dose WHERE medicineId = :medicineId AND planned > :after")
    suspend fun plannedAfter(medicineId: Long, after: LocalDateTime): List<Dose>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(doses: List<Dose>): List<Long>
    @Update suspend fun update(dose: Dose)
    @Query("DELETE FROM dose WHERE id = :id") suspend fun deleteDose(id: Long)
    @Query("DELETE FROM dose WHERE medicineId = :medicineId AND status = 'PENDING' AND planned > :after")
    suspend fun deletePendingAfter(medicineId: Long, after: LocalDateTime)

    @Query("DELETE FROM profile") suspend fun clearProfiles()
    @Query("DELETE FROM medicine") suspend fun clearMedicines()
    @Query("DELETE FROM dose") suspend fun clearDoses()
}

/** Dates and times are saved as fixed-length text, which also sorts correctly. */
class Converters {
    @TypeConverter fun millis(value: Instant?): Long? = value?.toEpochMilli()
    @TypeConverter fun instant(value: Long?): Instant? = value?.let(Instant::ofEpochMilli)
    @TypeConverter fun text(value: LocalDate?): String? = value?.toString()
    @TypeConverter fun date(value: String?): LocalDate? = value?.let(LocalDate::parse)
    @TypeConverter fun text(value: LocalDateTime?): String? = value?.format(DATE_TIME)
    @TypeConverter fun dateTime(value: String?): LocalDateTime? = value?.let { LocalDateTime.parse(it, DATE_TIME) }
    @TypeConverter fun times(value: List<LocalTime>): String = value.joinToString(",") { "%02d:%02d".format(java.util.Locale.ROOT, it.hour, it.minute) }
    @TypeConverter fun times(value: String): List<LocalTime> = value.split(",").filter(String::isNotEmpty).map(LocalTime::parse)
    @TypeConverter fun days(value: Set<DayOfWeek>): Int = value.fold(0) { bits, day -> bits or (1 shl day.ordinal) }
    @TypeConverter fun days(value: Int): Set<DayOfWeek> = DayOfWeek.entries.filter { value and (1 shl it.ordinal) != 0 }.toSet()

    companion object {
        val DATE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss", java.util.Locale.ROOT)
    }
}
