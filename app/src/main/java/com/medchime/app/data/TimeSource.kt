package com.medchime.app.data

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

interface TimeSource {
    fun now(): Instant
    fun zone(): ZoneId
}

fun TimeSource.local(): LocalDateTime = now().atZone(zone()).toLocalDateTime().truncatedTo(ChronoUnit.SECONDS)

object DeviceTime : TimeSource {
    override fun now(): Instant = Instant.now()
    override fun zone(): ZoneId = ZoneId.systemDefault()
}
