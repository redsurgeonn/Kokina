package com.kisisel.maruzkalma.domain.reminder

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class RoutineReminderConfig(
    val enabled: Boolean = false,
    val hour: Int = 19,
    val minute: Int = 0,
    val followUpOffsetHours: Int = 2
) {
    fun formattedTime(): String = "%02d:%02d".format(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
}

object RoutineReminderJson {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encodeMap(map: Map<Long, RoutineReminderConfig>): String {
        val stringKeyMap = map.mapKeys { it.key.toString() }
        return json.encodeToString(stringKeyMap)
    }

    fun decodeMap(rawJson: String?): Map<Long, RoutineReminderConfig> {
        if (rawJson.isNullOrBlank()) return emptyMap()
        return runCatching {
            json.decodeFromString<Map<String, RoutineReminderConfig>>(rawJson)
                .mapNotNull { (k, v) -> k.toLongOrNull()?.let { it to v } }
                .toMap()
        }.getOrDefault(emptyMap())
    }
}
