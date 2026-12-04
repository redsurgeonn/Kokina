package com.kisisel.maruzkalma.domain.util

import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

object DateKeyProvider {
    private val keyFormatter: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun todayKey(zoneId: ZoneId = ZoneId.systemDefault()): String {
        return LocalDate.now(zoneId).format(keyFormatter)
    }

    fun daysAgoKey(days: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        return LocalDate.now(zoneId).minusDays(days).format(keyFormatter)
    }

    fun millisUntilNextLocalTime(
        hour: Int,
        minute: Int,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long {
        val now = ZonedDateTime.now(zoneId)
        val targetTime = LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        var targetDateTime = now.toLocalDate().atTime(targetTime).atZone(zoneId)
        if (!targetDateTime.isAfter(now.plusMinutes(1))) {
            targetDateTime = targetDateTime.plusDays(1)
        }
        return Duration.between(now, targetDateTime).toMillis().coerceAtLeast(60_000L)
    }

    fun millisUntilNextMidnight(zoneId: ZoneId = ZoneId.systemDefault()): Long {
        return millisUntilNextLocalTime(hour = 0, minute = 1, zoneId = zoneId)
    }
}
