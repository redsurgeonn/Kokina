package com.kisisel.maruzkalma.worker

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.kisisel.maruzkalma.data.preferences.UserPreferences
import com.kisisel.maruzkalma.domain.util.DateKeyProvider
import java.util.concurrent.TimeUnit

object WorkScheduler {
    private const val WORK_MIDNIGHT_ROLLOVER = "work_midnight_rollover"
    private const val WORK_DAILY_REMINDER = "work_daily_reminder"
    private const val WORK_END_OF_DAY = "work_end_of_day"

    fun syncAllSchedules(context: Context, preferences: UserPreferences) {
        scheduleMidnightRollover(context)

        if (preferences.dailyReminderEnabled) {
            scheduleDailyReminder(
                context = context,
                hour = preferences.dailyReminderHour,
                minute = preferences.dailyReminderMinute
            )
        } else {
            cancelDailyReminder(context)
        }

        if (preferences.endOfDayNotificationEnabled) {
            scheduleEndOfDayNotification(
                context = context,
                hour = preferences.endOfDayNotificationHour,
                minute = preferences.endOfDayNotificationMinute
            )
        } else {
            cancelEndOfDayNotification(context)
        }
    }

    fun scheduleMidnightRollover(context: Context) {
        val delayMs = DateKeyProvider.millisUntilNextMidnight()
        val request = OneTimeWorkRequestBuilder<MidnightRolloverWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(
                WORK_MIDNIGHT_ROLLOVER,
                ExistingWorkPolicy.REPLACE,
                request
            )
    }

    fun scheduleDailyReminder(context: Context, hour: Int, minute: Int) {
        val delayMs = DateKeyProvider.millisUntilNextLocalTime(hour, minute)
        val request = OneTimeWorkRequestBuilder<DailyReminderWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(
                WORK_DAILY_REMINDER,
                ExistingWorkPolicy.REPLACE,
                request
            )
    }

    fun cancelDailyReminder(context: Context) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(WORK_DAILY_REMINDER)
    }

    fun scheduleEndOfDayNotification(context: Context, hour: Int, minute: Int) {
        val delayMs = DateKeyProvider.millisUntilNextLocalTime(hour, minute)
        val request = OneTimeWorkRequestBuilder<EndOfDayWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(
                WORK_END_OF_DAY,
                ExistingWorkPolicy.REPLACE,
                request
            )
    }

    fun cancelEndOfDayNotification(context: Context) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(WORK_END_OF_DAY)
    }
}
