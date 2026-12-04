package com.kisisel.maruzkalma.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.kisisel.maruzkalma.data.local.AppDatabase
import com.kisisel.maruzkalma.data.preferences.UserPreferencesRepository
import com.kisisel.maruzkalma.data.repository.ExposureRepository

class MidnightRolloverWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val database = AppDatabase.getInstance(applicationContext)
        val prefsRepository = UserPreferencesRepository(applicationContext)
        val repository = ExposureRepository(
            appContext = applicationContext,
            database = database,
            preferencesRepository = prefsRepository
        )

        repository.syncDayRolloverIfNeeded()
        WorkScheduler.scheduleMidnightRollover(applicationContext)
        return Result.success()
    }
}
