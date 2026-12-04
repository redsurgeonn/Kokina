package com.kisisel.maruzkalma.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.kisisel.maruzkalma.data.preferences.UserPreferencesRepository

class EndOfDayWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefsRepository = UserPreferencesRepository(applicationContext)
        val prefs = prefsRepository.getPreferencesOnce()

        if (prefs.endOfDayNotificationEnabled) {
            NotificationHelper.showEndOfDayNotification(applicationContext)
            WorkScheduler.scheduleEndOfDayNotification(
                context = applicationContext,
                hour = prefs.endOfDayNotificationHour,
                minute = prefs.endOfDayNotificationMinute
            )
        }

        return Result.success()
    }
}
