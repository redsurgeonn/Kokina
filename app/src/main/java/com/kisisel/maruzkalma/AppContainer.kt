package com.kisisel.maruzkalma

import android.content.Context
import com.kisisel.maruzkalma.data.backup.BackupManager
import com.kisisel.maruzkalma.data.local.AppDatabase
import com.kisisel.maruzkalma.data.preferences.UserPreferencesRepository
import com.kisisel.maruzkalma.data.repository.ExposureRepository
import com.kisisel.maruzkalma.data.sync.KokinaSyncManager
import com.kisisel.maruzkalma.data.sync.SocialCacheStore
import com.kisisel.maruzkalma.data.sync.SocialRepository
import com.kisisel.maruzkalma.data.update.GitHubUpdateChecker
import com.kisisel.maruzkalma.widget.WidgetUpdater

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: AppDatabase = AppDatabase.getInstance(appContext)
    val preferencesRepository: UserPreferencesRepository = UserPreferencesRepository(appContext)
    val syncManager: KokinaSyncManager = KokinaSyncManager(
        appContext = appContext,
        database = database,
        preferencesRepository = preferencesRepository
    )
    val socialRepository: SocialRepository = SocialRepository(
        cacheStore = SocialCacheStore(appContext),
        syncManager = syncManager,
        onCacheUpdated = { WidgetUpdater.refreshAll(appContext) }
    )
    val exposureRepository: ExposureRepository = ExposureRepository(
        appContext = appContext,
        database = database,
        preferencesRepository = preferencesRepository,
        onLocalDataMutated = { syncManager.scheduleDebouncedSync() }
    )
    val backupManager: BackupManager = BackupManager(database = database)
    val updateChecker: GitHubUpdateChecker = GitHubUpdateChecker(
        appContext = appContext,
        preferencesRepository = preferencesRepository
    )
}
