package com.kisisel.maruzkalma.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.kisisel.maruzkalma.domain.evaluation.PendingEvaluationItem
import com.kisisel.maruzkalma.domain.evaluation.PendingEvaluationQueue
import com.kisisel.maruzkalma.domain.focus.ActiveFocusSession
import com.kisisel.maruzkalma.domain.focus.FocusPreferences
import com.kisisel.maruzkalma.domain.focus.FocusScheduleCalculator
import com.kisisel.maruzkalma.domain.habit.HabitTrackingMode
import com.kisisel.maruzkalma.domain.mascot.WinterSeasonHelper
import com.kisisel.maruzkalma.domain.model.ThemeMode
import com.kisisel.maruzkalma.domain.reminder.RoutineReminderConfig
import com.kisisel.maruzkalma.domain.reminder.RoutineReminderJson
import com.kisisel.maruzkalma.domain.sync.KokinaSyncPreferencesDto
import com.kisisel.maruzkalma.domain.sync.SupabaseCodec
import com.kisisel.maruzkalma.domain.sync.SupabaseConfig
import com.kisisel.maruzkalma.domain.sync.SyncConfig
import com.kisisel.maruzkalma.domain.sync.SyncJsonCodec
import com.kisisel.maruzkalma.domain.update.UpdateCacheCodec
import com.kisisel.maruzkalma.domain.update.UpdateCacheState
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException

private val Context.userPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "user_preferences"
)

data class UserPreferences(
    val isOffDayMode: Boolean = false,
    val lastActiveDateKey: String? = null,
    val dailyReminderEnabled: Boolean = false,
    val dailyReminderHour: Int = 10,
    val dailyReminderMinute: Int = 0,
    val endOfDayNotificationEnabled: Boolean = false,
    val endOfDayNotificationHour: Int = 22,
    val endOfDayNotificationMinute: Int = 0,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val dailyScoreTarget: Int = RECOMMENDED_DAILY_TARGET,
    val weeklyScoreTarget: Int = RECOMMENDED_WEEKLY_TARGET,
    val monthlyScoreTarget: Int = RECOMMENDED_MONTHLY_TARGET,
    val yearlyScoreTarget: Int = RECOMMENDED_YEARLY_TARGET,
    val pendingEvaluations: List<PendingEvaluationItem> = emptyList(),
    val routineReminders: Map<Long, RoutineReminderConfig> = emptyMap(),
    val routineTrackingModes: Map<Long, HabitTrackingMode> = emptyMap(),
    val graduatedNotifiedTaskIds: Set<Long> = emptySet(),
    val focusPreferences: FocusPreferences = FocusPreferences(),
    val activeFocusSession: ActiveFocusSession? = null,
    val syncConfig: SyncConfig = SyncConfig(),
    val supabaseConfig: SupabaseConfig = SupabaseConfig(),
    val updateCache: UpdateCacheState = UpdateCacheState(),
    val itemUpdatedAtMillis: Map<String, Long> = emptyMap(),
    val deletedTaskIds: Map<String, Long> = emptyMap(),
    val preferencesUpdatedAtMillis: Long = 0L,
    val mascotGravityEnabled: Boolean = true,
    val winterSnowEnabled: Boolean = WinterSeasonHelper.isWinterMonth(LocalDate.now().monthValue)
) {
    companion object {
        const val RECOMMENDED_DAILY_TARGET = 150
        const val RECOMMENDED_WEEKLY_TARGET = 850
        const val RECOMMENDED_MONTHLY_TARGET = 3500
        const val RECOMMENDED_YEARLY_TARGET = 40000
    }
}

class UserPreferencesRepository(context: Context) {
    private val dataStore = context.applicationContext.userPreferencesDataStore

    private object Keys {
        val IS_OFF_DAY_MODE = booleanPreferencesKey("is_off_day_mode")
        val LAST_ACTIVE_DATE_KEY = stringPreferencesKey("last_active_date_key")
        val DAILY_REMINDER_ENABLED = booleanPreferencesKey("daily_reminder_enabled")
        val DAILY_REMINDER_HOUR = intPreferencesKey("daily_reminder_hour")
        val DAILY_REMINDER_MINUTE = intPreferencesKey("daily_reminder_minute")
        val END_OF_DAY_ENABLED = booleanPreferencesKey("end_of_day_enabled")
        val END_OF_DAY_HOUR = intPreferencesKey("end_of_day_hour")
        val END_OF_DAY_MINUTE = intPreferencesKey("end_of_day_minute")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DAILY_SCORE_TARGET = intPreferencesKey("daily_score_target")
        val WEEKLY_SCORE_TARGET = intPreferencesKey("weekly_score_target")
        val MONTHLY_SCORE_TARGET = intPreferencesKey("monthly_score_target")
        val YEARLY_SCORE_TARGET = intPreferencesKey("yearly_score_target")
        val PENDING_EVALUATIONS_JSON = stringPreferencesKey("pending_evaluations_json")
        val ROUTINE_REMINDERS_JSON = stringPreferencesKey("routine_reminders_json")
        val ROUTINE_TRACKING_MODES_JSON = stringPreferencesKey("routine_tracking_modes_json")
        val GRADUATED_NOTIFIED_IDS_JSON = stringPreferencesKey("graduated_notified_ids_json")
        val FOCUS_PREFERENCES_JSON = stringPreferencesKey("focus_preferences_json")
        val ACTIVE_FOCUS_SESSION_JSON = stringPreferencesKey("active_focus_session_json")
        val SYNC_CONFIG_JSON = stringPreferencesKey("sync_config_json")
        val SUPABASE_CONFIG_JSON = stringPreferencesKey("supabase_config_json")
        val UPDATE_CACHE_JSON = stringPreferencesKey("update_cache_json")
        val ITEM_UPDATED_AT_JSON = stringPreferencesKey("item_updated_at_json")
        val DELETED_TASK_IDS_JSON = stringPreferencesKey("deleted_task_ids_json")
        val PREFS_UPDATED_AT_MILLIS = longPreferencesKey("prefs_updated_at_millis")
        val MASCOT_GRAVITY_ENABLED = booleanPreferencesKey("mascot_gravity_enabled")
        val WINTER_SNOW_ENABLED = booleanPreferencesKey("winter_snow_enabled")
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val preferencesFlow: Flow<UserPreferences> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            UserPreferences(
                isOffDayMode = prefs[Keys.IS_OFF_DAY_MODE] ?: false,
                lastActiveDateKey = prefs[Keys.LAST_ACTIVE_DATE_KEY],
                dailyReminderEnabled = prefs[Keys.DAILY_REMINDER_ENABLED] ?: false,
                dailyReminderHour = prefs[Keys.DAILY_REMINDER_HOUR] ?: 10,
                dailyReminderMinute = prefs[Keys.DAILY_REMINDER_MINUTE] ?: 0,
                endOfDayNotificationEnabled = prefs[Keys.END_OF_DAY_ENABLED] ?: false,
                endOfDayNotificationHour = prefs[Keys.END_OF_DAY_HOUR] ?: 22,
                endOfDayNotificationMinute = prefs[Keys.END_OF_DAY_MINUTE] ?: 0,
                themeMode = ThemeMode.fromStoredName(prefs[Keys.THEME_MODE]),
                dailyScoreTarget = (prefs[Keys.DAILY_SCORE_TARGET]
                    ?: UserPreferences.RECOMMENDED_DAILY_TARGET).coerceIn(50, 1000),
                weeklyScoreTarget = (prefs[Keys.WEEKLY_SCORE_TARGET]
                    ?: UserPreferences.RECOMMENDED_WEEKLY_TARGET).coerceIn(100, 10000),
                monthlyScoreTarget = (prefs[Keys.MONTHLY_SCORE_TARGET]
                    ?: UserPreferences.RECOMMENDED_MONTHLY_TARGET).coerceIn(500, 50000),
                yearlyScoreTarget = (prefs[Keys.YEARLY_SCORE_TARGET]
                    ?: UserPreferences.RECOMMENDED_YEARLY_TARGET).coerceIn(1000, 500000),
                pendingEvaluations = PendingEvaluationQueue.decode(prefs[Keys.PENDING_EVALUATIONS_JSON]),
                routineReminders = RoutineReminderJson.decodeMap(prefs[Keys.ROUTINE_REMINDERS_JSON]),
                routineTrackingModes = decodeTrackingModes(prefs[Keys.ROUTINE_TRACKING_MODES_JSON]),
                graduatedNotifiedTaskIds = decodeLongSet(prefs[Keys.GRADUATED_NOTIFIED_IDS_JSON]),
                focusPreferences = FocusScheduleCalculator.decodePrefs(prefs[Keys.FOCUS_PREFERENCES_JSON]),
                activeFocusSession = FocusScheduleCalculator.decodeSession(prefs[Keys.ACTIVE_FOCUS_SESSION_JSON]),
                syncConfig = SyncJsonCodec.decodeConfig(prefs[Keys.SYNC_CONFIG_JSON]),
                supabaseConfig = SupabaseCodec.decodeConfig(prefs[Keys.SUPABASE_CONFIG_JSON]),
                updateCache = UpdateCacheCodec.decode(prefs[Keys.UPDATE_CACHE_JSON]),
                itemUpdatedAtMillis = SyncJsonCodec.decodeLongMap(prefs[Keys.ITEM_UPDATED_AT_JSON]),
                deletedTaskIds = SyncJsonCodec.decodeLongMap(prefs[Keys.DELETED_TASK_IDS_JSON]),
                preferencesUpdatedAtMillis = prefs[Keys.PREFS_UPDATED_AT_MILLIS] ?: 0L,
                mascotGravityEnabled = prefs[Keys.MASCOT_GRAVITY_ENABLED] ?: true,
                winterSnowEnabled = prefs[Keys.WINTER_SNOW_ENABLED]
                    ?: WinterSeasonHelper.isWinterMonth(LocalDate.now().monthValue)
            )
        }

    suspend fun getPreferencesOnce(): UserPreferences = preferencesFlow.first()

    suspend fun setOffDayMode(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.IS_OFF_DAY_MODE] = enabled
            prefs[Keys.PREFS_UPDATED_AT_MILLIS] = System.currentTimeMillis()
        }
    }

    suspend fun setLastActiveDateKey(dateKey: String) {
        dataStore.edit { prefs ->
            prefs[Keys.LAST_ACTIVE_DATE_KEY] = dateKey
        }
    }

    suspend fun setDailyReminder(enabled: Boolean, hour: Int, minute: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.DAILY_REMINDER_ENABLED] = enabled
            prefs[Keys.DAILY_REMINDER_HOUR] = hour.coerceIn(0, 23)
            prefs[Keys.DAILY_REMINDER_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun setEndOfDayNotification(enabled: Boolean, hour: Int, minute: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.END_OF_DAY_ENABLED] = enabled
            prefs[Keys.END_OF_DAY_HOUR] = hour.coerceIn(0, 23)
            prefs[Keys.END_OF_DAY_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
            prefs[Keys.PREFS_UPDATED_AT_MILLIS] = System.currentTimeMillis()
        }
    }

    suspend fun setMascotGravityEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.MASCOT_GRAVITY_ENABLED] = enabled
        }
    }

    suspend fun setWinterSnowEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.WINTER_SNOW_ENABLED] = enabled
        }
    }

    suspend fun setDailyScoreTarget(target: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.DAILY_SCORE_TARGET] = target.coerceIn(50, 1000)
            prefs[Keys.PREFS_UPDATED_AT_MILLIS] = System.currentTimeMillis()
        }
    }

    suspend fun setWeeklyScoreTarget(target: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.WEEKLY_SCORE_TARGET] = target.coerceIn(100, 10000)
            prefs[Keys.PREFS_UPDATED_AT_MILLIS] = System.currentTimeMillis()
        }
    }

    suspend fun setMonthlyScoreTarget(target: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.MONTHLY_SCORE_TARGET] = target.coerceIn(500, 50000)
            prefs[Keys.PREFS_UPDATED_AT_MILLIS] = System.currentTimeMillis()
        }
    }

    suspend fun setYearlyScoreTarget(target: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.YEARLY_SCORE_TARGET] = target.coerceIn(1000, 500000)
            prefs[Keys.PREFS_UPDATED_AT_MILLIS] = System.currentTimeMillis()
        }
    }

    suspend fun resetTargetsToRecommended() {
        dataStore.edit { prefs ->
            prefs[Keys.DAILY_SCORE_TARGET] = UserPreferences.RECOMMENDED_DAILY_TARGET
            prefs[Keys.WEEKLY_SCORE_TARGET] = UserPreferences.RECOMMENDED_WEEKLY_TARGET
            prefs[Keys.MONTHLY_SCORE_TARGET] = UserPreferences.RECOMMENDED_MONTHLY_TARGET
            prefs[Keys.YEARLY_SCORE_TARGET] = UserPreferences.RECOMMENDED_YEARLY_TARGET
            prefs[Keys.PREFS_UPDATED_AT_MILLIS] = System.currentTimeMillis()
        }
    }

    suspend fun enqueuePendingEvaluation(item: PendingEvaluationItem) {
        dataStore.edit { prefs ->
            val current = PendingEvaluationQueue.decode(prefs[Keys.PENDING_EVALUATIONS_JSON])
            val updated = PendingEvaluationQueue.enqueue(current, item)
            prefs[Keys.PENDING_EVALUATIONS_JSON] = PendingEvaluationQueue.encode(updated)
        }
    }

    suspend fun removePendingEvaluation(taskId: Long, dateKey: String? = null) {
        dataStore.edit { prefs ->
            val current = PendingEvaluationQueue.decode(prefs[Keys.PENDING_EVALUATIONS_JSON])
            val updated = PendingEvaluationQueue.removeByTaskId(current, taskId, dateKey)
            prefs[Keys.PENDING_EVALUATIONS_JSON] = PendingEvaluationQueue.encode(updated)
        }
    }

    suspend fun removePendingEvaluationItem(item: PendingEvaluationItem) {
        dataStore.edit { prefs ->
            val current = PendingEvaluationQueue.decode(prefs[Keys.PENDING_EVALUATIONS_JSON])
            val updated = current.filterNot {
                it.taskId == item.taskId && it.completedAtMillis == item.completedAtMillis
            }
            prefs[Keys.PENDING_EVALUATIONS_JSON] = PendingEvaluationQueue.encode(updated)
        }
    }

    suspend fun setRoutineReminder(taskId: Long, config: RoutineReminderConfig?) {
        dataStore.edit { prefs ->
            val current = RoutineReminderJson.decodeMap(prefs[Keys.ROUTINE_REMINDERS_JSON]).toMutableMap()
            if (config == null) {
                current.remove(taskId)
            } else {
                current[taskId] = config.copy(
                    hour = config.hour.coerceIn(0, 23),
                    minute = config.minute.coerceIn(0, 59),
                    followUpOffsetHours = config.followUpOffsetHours.coerceIn(0, 4)
                )
            }
            prefs[Keys.ROUTINE_REMINDERS_JSON] = RoutineReminderJson.encodeMap(current)
        }
    }

    suspend fun setRoutineTrackingMode(taskId: Long, mode: HabitTrackingMode) {
        dataStore.edit { prefs ->
            val current = decodeTrackingModes(prefs[Keys.ROUTINE_TRACKING_MODES_JSON]).toMutableMap()
            if (mode == HabitTrackingMode.AUTO) {
                current.remove(taskId)
            } else {
                current[taskId] = mode
            }
            prefs[Keys.ROUTINE_TRACKING_MODES_JSON] = encodeTrackingModes(current)
        }
    }

    suspend fun markRoutineGraduationNotified(taskId: Long) {
        dataStore.edit { prefs ->
            val current = decodeLongSet(prefs[Keys.GRADUATED_NOTIFIED_IDS_JSON]).toMutableSet()
            current.add(taskId)
            prefs[Keys.GRADUATED_NOTIFIED_IDS_JSON] = encodeLongSet(current)
        }
    }

    suspend fun cleanupTaskPreferences(taskId: Long) {
        val now = System.currentTimeMillis()
        dataStore.edit { prefs ->
            val pending = PendingEvaluationQueue.decode(prefs[Keys.PENDING_EVALUATIONS_JSON])
            prefs[Keys.PENDING_EVALUATIONS_JSON] = PendingEvaluationQueue.encode(
                PendingEvaluationQueue.removeByTaskId(pending, taskId)
            )
            val reminders = RoutineReminderJson.decodeMap(prefs[Keys.ROUTINE_REMINDERS_JSON]).toMutableMap()
            if (reminders.remove(taskId) != null) {
                prefs[Keys.ROUTINE_REMINDERS_JSON] = RoutineReminderJson.encodeMap(reminders)
            }
            val modes = decodeTrackingModes(prefs[Keys.ROUTINE_TRACKING_MODES_JSON]).toMutableMap()
            if (modes.remove(taskId) != null) {
                prefs[Keys.ROUTINE_TRACKING_MODES_JSON] = encodeTrackingModes(modes)
            }
            val notified = decodeLongSet(prefs[Keys.GRADUATED_NOTIFIED_IDS_JSON]).toMutableSet()
            if (notified.remove(taskId)) {
                prefs[Keys.GRADUATED_NOTIFIED_IDS_JSON] = encodeLongSet(notified)
            }
            val deleted = SyncJsonCodec.decodeLongMap(prefs[Keys.DELETED_TASK_IDS_JSON]).toMutableMap()
            deleted[taskId.toString()] = now
            prefs[Keys.DELETED_TASK_IDS_JSON] = SyncJsonCodec.encodeLongMap(deleted)
            prefs[Keys.PREFS_UPDATED_AT_MILLIS] = now
        }
    }

    suspend fun setFocusPreferences(focusPrefs: FocusPreferences) {
        dataStore.edit { prefs ->
            prefs[Keys.FOCUS_PREFERENCES_JSON] = FocusScheduleCalculator.encodePrefs(focusPrefs)
            prefs[Keys.PREFS_UPDATED_AT_MILLIS] = System.currentTimeMillis()
        }
    }

    suspend fun setActiveFocusSession(session: ActiveFocusSession?) {
        dataStore.edit { prefs ->
            prefs[Keys.ACTIVE_FOCUS_SESSION_JSON] = FocusScheduleCalculator.encodeSession(session)
        }
    }

    suspend fun recordItemUpdatedAt(key: String, timestampMillis: Long = System.currentTimeMillis()) {
        dataStore.edit { prefs ->
            val map = SyncJsonCodec.decodeLongMap(prefs[Keys.ITEM_UPDATED_AT_JSON]).toMutableMap()
            map[key] = timestampMillis
            prefs[Keys.ITEM_UPDATED_AT_JSON] = SyncJsonCodec.encodeLongMap(map)
        }
    }

    suspend fun recordItemsUpdatedAt(
        keys: Iterable<String>,
        timestampMillis: Long = System.currentTimeMillis()
    ) {
        dataStore.edit { prefs ->
            val map = SyncJsonCodec.decodeLongMap(prefs[Keys.ITEM_UPDATED_AT_JSON]).toMutableMap()
            keys.forEach { key -> map[key] = timestampMillis }
            prefs[Keys.ITEM_UPDATED_AT_JSON] = SyncJsonCodec.encodeLongMap(map)
        }
    }

    suspend fun saveSyncCredentials(token: String, gistId: String) {
        dataStore.edit { prefs ->
            val current = SyncJsonCodec.decodeConfig(prefs[Keys.SYNC_CONFIG_JSON])
            val updated = current.copy(
                token = token.trim(),
                gistId = gistId.trim()
            )
            prefs[Keys.SYNC_CONFIG_JSON] = SyncJsonCodec.encodeConfig(updated)
        }
    }

    suspend fun updateSyncResult(gistId: String, lastSyncedAtMillis: Long, statusMessage: String) {
        dataStore.edit { prefs ->
            val current = SyncJsonCodec.decodeConfig(prefs[Keys.SYNC_CONFIG_JSON])
            val updated = current.copy(
                gistId = gistId.trim(),
                lastSyncedAtMillis = lastSyncedAtMillis,
                lastSyncStatus = statusMessage
            )
            prefs[Keys.SYNC_CONFIG_JSON] = SyncJsonCodec.encodeConfig(updated)
        }
    }

    suspend fun updateSyncStatus(statusMessage: String) {
        dataStore.edit { prefs ->
            val current = SyncJsonCodec.decodeConfig(prefs[Keys.SYNC_CONFIG_JSON])
            prefs[Keys.SYNC_CONFIG_JSON] = SyncJsonCodec.encodeConfig(
                current.copy(lastSyncStatus = statusMessage)
            )
        }
    }

    suspend fun getOrCreateDeviceId(): String {
        val existing = getPreferencesOnce().supabaseConfig.deviceId
        if (existing.isNotBlank()) return existing
        val generated = "android-${UUID.randomUUID().toString().take(12)}"
        dataStore.edit { prefs ->
            val current = SupabaseCodec.decodeConfig(prefs[Keys.SUPABASE_CONFIG_JSON])
            if (current.deviceId.isBlank()) {
                prefs[Keys.SUPABASE_CONFIG_JSON] = SupabaseCodec.encodeConfig(
                    current.copy(deviceId = generated)
                )
            }
        }
        return getPreferencesOnce().supabaseConfig.deviceId.ifBlank { generated }
    }

    suspend fun setSupabaseConfig(config: SupabaseConfig) {
        dataStore.edit { prefs ->
            prefs[Keys.SUPABASE_CONFIG_JSON] = SupabaseCodec.encodeConfig(config)
        }
    }

    suspend fun updateSupabaseStatus(statusMessage: String, syncedAtMillis: Long? = null) {
        dataStore.edit { prefs ->
            val current = SupabaseCodec.decodeConfig(prefs[Keys.SUPABASE_CONFIG_JSON])
            prefs[Keys.SUPABASE_CONFIG_JSON] = SupabaseCodec.encodeConfig(
                current.copy(
                    lastSyncStatus = statusMessage,
                    lastSyncedAtMillis = syncedAtMillis ?: current.lastSyncedAtMillis
                )
            )
        }
    }

    suspend fun setUpdateCache(cache: UpdateCacheState) {
        dataStore.edit { prefs ->
            prefs[Keys.UPDATE_CACHE_JSON] = UpdateCacheCodec.encode(cache)
        }
    }

    suspend fun applyMergedSyncState(
        prefsDto: KokinaSyncPreferencesDto,
        pendingEvaluations: List<PendingEvaluationItem>,
        itemUpdatedAtMillis: Map<String, Long>,
        deletedTaskIds: Map<String, Long>
    ) {
        dataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = prefsDto.themeMode.name
            prefs[Keys.IS_OFF_DAY_MODE] = prefsDto.isOffDayMode
            prefs[Keys.DAILY_SCORE_TARGET] = prefsDto.dailyScoreTarget.coerceIn(50, 1000)
            prefs[Keys.WEEKLY_SCORE_TARGET] = prefsDto.weeklyScoreTarget.coerceIn(100, 10000)
            prefs[Keys.MONTHLY_SCORE_TARGET] = prefsDto.monthlyScoreTarget.coerceIn(500, 50000)
            prefs[Keys.YEARLY_SCORE_TARGET] = prefsDto.yearlyScoreTarget.coerceIn(1000, 500000)
            prefs[Keys.ROUTINE_REMINDERS_JSON] = RoutineReminderJson.encodeMap(
                prefsDto.routineReminders.mapNotNull { (k, v) -> k.toLongOrNull()?.let { it to v } }.toMap()
            )
            prefs[Keys.ROUTINE_TRACKING_MODES_JSON] = encodeTrackingModes(
                prefsDto.routineTrackingModes.mapNotNull { (k, v) -> k.toLongOrNull()?.let { it to v } }.toMap()
            )
            prefs[Keys.GRADUATED_NOTIFIED_IDS_JSON] = encodeLongSet(prefsDto.graduatedNotifiedTaskIds.toSet())
            prefs[Keys.FOCUS_PREFERENCES_JSON] = FocusScheduleCalculator.encodePrefs(prefsDto.focusPreferences)
            prefs[Keys.PENDING_EVALUATIONS_JSON] = PendingEvaluationQueue.encode(pendingEvaluations)
            prefs[Keys.ITEM_UPDATED_AT_JSON] = SyncJsonCodec.encodeLongMap(itemUpdatedAtMillis)
            prefs[Keys.DELETED_TASK_IDS_JSON] = SyncJsonCodec.encodeLongMap(deletedTaskIds)
            prefs[Keys.PREFS_UPDATED_AT_MILLIS] = prefsDto.updatedAtMillis
        }
    }

    private fun encodeTrackingModes(map: Map<Long, HabitTrackingMode>): String {
        val stringMap = map.mapKeys { it.key.toString() }.mapValues { it.value.name }
        return json.encodeToString(stringMap)
    }

    private fun decodeTrackingModes(rawJson: String?): Map<Long, HabitTrackingMode> {
        if (rawJson.isNullOrBlank()) return emptyMap()
        return runCatching {
            json.decodeFromString<Map<String, String>>(rawJson)
                .mapNotNull { (k, v) ->
                    val id = k.toLongOrNull() ?: return@mapNotNull null
                    val mode = HabitTrackingMode.entries.firstOrNull { it.name == v }
                        ?: return@mapNotNull null
                    id to mode
                }
                .toMap()
        }.getOrDefault(emptyMap())
    }

    private fun encodeLongSet(set: Set<Long>): String {
        return json.encodeToString(set.toList())
    }

    private fun decodeLongSet(rawJson: String?): Set<Long> {
        if (rawJson.isNullOrBlank()) return emptySet()
        return runCatching {
            json.decodeFromString<List<Long>>(rawJson).toSet()
        }.getOrDefault(emptySet())
    }
}
