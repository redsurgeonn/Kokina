package com.kisisel.maruzkalma.domain.sync

import com.kisisel.maruzkalma.data.backup.BackupTaskDto
import com.kisisel.maruzkalma.data.backup.BackupTaskLogDto
import com.kisisel.maruzkalma.domain.evaluation.PendingEvaluationItem
import com.kisisel.maruzkalma.domain.focus.FocusPreferences
import com.kisisel.maruzkalma.domain.habit.HabitTrackingMode
import com.kisisel.maruzkalma.domain.model.ThemeMode
import com.kisisel.maruzkalma.domain.reminder.RoutineReminderConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class SyncConfig(
    val token: String = "",
    val gistId: String = "",
    val lastSyncedAtMillis: Long = 0L,
    val lastSyncStatus: String = ""
)

@Serializable
data class KokinaSyncPreferencesDto(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val isOffDayMode: Boolean = false,
    val dailyScoreTarget: Int = 150,
    val weeklyScoreTarget: Int = 850,
    val monthlyScoreTarget: Int = 3500,
    val yearlyScoreTarget: Int = 40000,
    val routineReminders: Map<String, RoutineReminderConfig> = emptyMap(),
    val routineTrackingModes: Map<String, HabitTrackingMode> = emptyMap(),
    val graduatedNotifiedTaskIds: List<Long> = emptyList(),
    val focusPreferences: FocusPreferences = FocusPreferences(),
    val updatedAtMillis: Long = 0L
)

@Serializable
data class KokinaSyncPayload(
    val schemaVersion: Int = 1,
    val exportedAtEpochMs: Long = 0L,
    val appVersionName: String = "0.8",
    val tasks: List<BackupTaskDto> = emptyList(),
    val taskLogs: List<BackupTaskLogDto> = emptyList(),
    val preferences: KokinaSyncPreferencesDto = KokinaSyncPreferencesDto(),
    val pendingEvaluations: List<PendingEvaluationItem> = emptyList(),
    val itemUpdatedAtMillis: Map<String, Long> = emptyMap(),
    val deletedTaskIds: Map<String, Long> = emptyMap()
)

sealed interface SyncResult {
    data class Success(val message: String, val gistId: String) : SyncResult
    data class Failure(val message: String) : SyncResult
    data object NotConfigured : SyncResult
}

object SyncJsonCodec {
    val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encodeConfig(config: SyncConfig): String = json.encodeToString(config)

    fun decodeConfig(raw: String?): SyncConfig {
        if (raw.isNullOrBlank()) return SyncConfig()
        return runCatching { json.decodeFromString<SyncConfig>(raw) }.getOrDefault(SyncConfig())
    }

    fun encodeLongMap(map: Map<String, Long>): String = json.encodeToString(map)

    fun decodeLongMap(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching { json.decodeFromString<Map<String, Long>>(raw) }.getOrDefault(emptyMap())
    }

    fun encodePayload(payload: KokinaSyncPayload): String = json.encodeToString(payload)

    fun decodePayload(raw: String?): KokinaSyncPayload? {
        if (raw.isNullOrBlank()) return null
        return runCatching { json.decodeFromString<KokinaSyncPayload>(raw) }.getOrNull()
    }
}
