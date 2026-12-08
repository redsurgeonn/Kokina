package com.kisisel.maruzkalma.data.sync

import android.content.Context
import androidx.room.withTransaction
import com.kisisel.maruzkalma.BuildConfig
import com.kisisel.maruzkalma.data.backup.toBackupDto
import com.kisisel.maruzkalma.data.backup.toEntity
import com.kisisel.maruzkalma.data.local.AppDatabase
import com.kisisel.maruzkalma.data.preferences.UserPreferencesRepository
import com.kisisel.maruzkalma.domain.sync.KokinaSyncMerger
import com.kisisel.maruzkalma.domain.sync.KokinaSyncPayload
import com.kisisel.maruzkalma.domain.sync.KokinaSyncPreferencesDto
import com.kisisel.maruzkalma.domain.sync.SyncJsonCodec
import com.kisisel.maruzkalma.domain.sync.SyncResult
import com.kisisel.maruzkalma.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class KokinaSyncManager(
    private val appContext: Context,
    private val database: AppDatabase,
    private val preferencesRepository: UserPreferencesRepository,
    private val client: GitHubGistSyncClient = GitHubGistSyncClient()
) {
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var debounceJob: Job? = null

    fun scheduleDebouncedSync() {
        debounceJob?.cancel()
        debounceJob = syncScope.launch {
            delay(3_000L)
            syncNow(silent = true)
        }
    }

    suspend fun syncNow(silent: Boolean = false): SyncResult = mutex.withLock {
        val prefs = preferencesRepository.getPreferencesOnce()
        val token = prefs.syncConfig.token.trim()
        if (token.isBlank()) {
            return@withLock SyncResult.NotConfigured
        }

        val now = System.currentTimeMillis()
        val localPayload = buildLocalPayload(now)
        val existingGistId = prefs.syncConfig.gistId.trim()

        if (existingGistId.isBlank()) {
            val encoded = SyncJsonCodec.encodePayload(localPayload)
            val created = client.createPrivateGist(token = token, contentJson = encoded)
            return@withLock created.fold(
                onSuccess = { newGistId ->
                    preferencesRepository.updateSyncResult(
                        gistId = newGistId,
                        lastSyncedAtMillis = now,
                        statusMessage = "Gizli Gist oluşturuldu ve eşitlendi."
                    )
                    SyncResult.Success(
                        message = "Gizli Gist oluşturuldu ve eşitlendi.",
                        gistId = newGistId
                    )
                },
                onFailure = { error ->
                    val msg = error.message ?: "Gist oluşturulamadı."
                    if (!silent) {
                        preferencesRepository.updateSyncStatus(msg)
                    }
                    SyncResult.Failure(msg)
                }
            )
        }

        val remoteResult = client.fetchGistContent(token = token, gistId = existingGistId)
        val remoteRaw = remoteResult.getOrElse { error ->
            val msg = error.message ?: "Çevrimdışı veya Gist erişilemedi."
            if (!silent) {
                preferencesRepository.updateSyncStatus(msg)
            }
            return@withLock SyncResult.Failure(msg)
        }

        val remotePayload = SyncJsonCodec.decodePayload(remoteRaw)
        val mergedPayload = if (remotePayload != null) {
            KokinaSyncMerger.merge(local = localPayload, remote = remotePayload, nowMillis = now)
        } else {
            localPayload
        }

        applyMergedPayloadLocally(mergedPayload)

        val mergedJson = SyncJsonCodec.encodePayload(mergedPayload)
        val uploadResult = client.updateGistContent(
            token = token,
            gistId = existingGistId,
            contentJson = mergedJson
        )

        return@withLock uploadResult.fold(
            onSuccess = {
                preferencesRepository.updateSyncResult(
                    gistId = existingGistId,
                    lastSyncedAtMillis = now,
                    statusMessage = "Eşitleme başarılı (${mergedPayload.tasks.size} görev, ${mergedPayload.taskLogs.size} kayıt)."
                )
                WidgetUpdater.refreshAll(appContext)
                SyncResult.Success(
                    message = "Eşitleme tamamlandı (${mergedPayload.tasks.size} görev, ${mergedPayload.taskLogs.size} kayıt).",
                    gistId = existingGistId
                )
            },
            onFailure = { error ->
                val msg = error.message ?: "Gist güncellenemedi."
                if (!silent) {
                    preferencesRepository.updateSyncStatus(msg)
                }
                SyncResult.Failure(msg)
            }
        )
    }

    private suspend fun buildLocalPayload(nowMillis: Long): KokinaSyncPayload {
        val tasks = database.taskDao().getAllOnce().map { it.toBackupDto() }
        val logs = database.taskLogDao().getAllOnce().map { it.toBackupDto() }
        val prefs = preferencesRepository.getPreferencesOnce()

        val prefsDto = KokinaSyncPreferencesDto(
            themeMode = prefs.themeMode,
            isOffDayMode = prefs.isOffDayMode,
            dailyScoreTarget = prefs.dailyScoreTarget,
            weeklyScoreTarget = prefs.weeklyScoreTarget,
            monthlyScoreTarget = prefs.monthlyScoreTarget,
            yearlyScoreTarget = prefs.yearlyScoreTarget,
            routineReminders = prefs.routineReminders.mapKeys { it.key.toString() },
            routineTrackingModes = prefs.routineTrackingModes.mapKeys { it.key.toString() },
            graduatedNotifiedTaskIds = prefs.graduatedNotifiedTaskIds.toList(),
            focusPreferences = prefs.focusPreferences,
            updatedAtMillis = prefs.preferencesUpdatedAtMillis
        )

        return KokinaSyncPayload(
            schemaVersion = AppDatabase.SCHEMA_VERSION,
            exportedAtEpochMs = nowMillis,
            appVersionName = BuildConfig.VERSION_NAME,
            tasks = tasks,
            taskLogs = logs,
            preferences = prefsDto,
            pendingEvaluations = prefs.pendingEvaluations,
            itemUpdatedAtMillis = prefs.itemUpdatedAtMillis,
            deletedTaskIds = prefs.deletedTaskIds
        )
    }

    private suspend fun applyMergedPayloadLocally(merged: KokinaSyncPayload) {
        val taskEntities = merged.tasks.map { it.toEntity() }
        val logEntities = merged.taskLogs.map { it.toEntity() }

        database.withTransaction {
            val taskDao = database.taskDao()
            val taskLogDao = database.taskLogDao()
            taskLogDao.deleteAllForRestore()
            taskDao.deleteAllForRestore()
            if (taskEntities.isNotEmpty()) {
                taskDao.insertAll(taskEntities)
            }
            if (logEntities.isNotEmpty()) {
                taskLogDao.insertAll(logEntities)
            }
        }

        preferencesRepository.applyMergedSyncState(
            prefsDto = merged.preferences,
            pendingEvaluations = merged.pendingEvaluations,
            itemUpdatedAtMillis = merged.itemUpdatedAtMillis,
            deletedTaskIds = merged.deletedTaskIds
        )
    }
}
