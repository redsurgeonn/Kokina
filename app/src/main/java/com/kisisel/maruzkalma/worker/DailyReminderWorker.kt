package com.kisisel.maruzkalma.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.kisisel.maruzkalma.data.preferences.UserPreferencesRepository

class DailyReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefsRepository = UserPreferencesRepository(applicationContext)
        val prefs = prefsRepository.getPreferencesOnce()

        if (prefs.dailyReminderEnabled) {
            NotificationHelper.showDailyReminder(applicationContext)
            WorkScheduler.scheduleDailyReminder(
                context = applicationContext,
                hour = prefs.dailyReminderHour,
                minute = prefs.dailyReminderMinute
            )
        }

        return Result.success()
    }
}
