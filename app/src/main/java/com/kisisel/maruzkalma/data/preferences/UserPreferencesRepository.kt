package com.kisisel.maruzkalma.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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
    val endOfDayNotificationMinute: Int = 0
)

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
                endOfDayNotificationMinute = prefs[Keys.END_OF_DAY_MINUTE] ?: 0
            )
        }

    suspend fun getPreferencesOnce(): UserPreferences = preferencesFlow.first()

    suspend fun setOffDayMode(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.IS_OFF_DAY_MODE] = enabled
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
}
