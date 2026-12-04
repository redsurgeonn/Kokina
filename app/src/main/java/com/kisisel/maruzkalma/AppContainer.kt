package com.kisisel.maruzkalma

import android.content.Context
import com.kisisel.maruzkalma.data.backup.BackupManager
import com.kisisel.maruzkalma.data.local.AppDatabase
import com.kisisel.maruzkalma.data.preferences.UserPreferencesRepository
import com.kisisel.maruzkalma.data.repository.ExposureRepository

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: AppDatabase = AppDatabase.getInstance(appContext)
    val preferencesRepository: UserPreferencesRepository = UserPreferencesRepository(appContext)
    val exposureRepository: ExposureRepository = ExposureRepository(
        appContext = appContext,
        database = database,
        preferencesRepository = preferencesRepository
    )
    val backupManager: BackupManager = BackupManager(database = database)
}
