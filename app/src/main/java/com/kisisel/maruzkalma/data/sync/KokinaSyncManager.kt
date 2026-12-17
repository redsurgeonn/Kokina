package com.kisisel.maruzkalma.data.sync

import android.content.Context
import androidx.room.withTransaction
import com.kisisel.maruzkalma.BuildConfig
import com.kisisel.maruzkalma.data.backup.toBackupDto
import com.kisisel.maruzkalma.data.backup.toEntity
import com.kisisel.maruzkalma.data.local.AppDatabase
import com.kisisel.maruzkalma.data.preferences.UserPreferencesRepository
import com.kisisel.maruzkalma.domain.sync.AuthSignUpResult
import com.kisisel.maruzkalma.domain.sync.KokinaSyncMerger
import com.kisisel.maruzkalma.domain.sync.KokinaSyncPayload
import com.kisisel.maruzkalma.domain.sync.KokinaSyncPreferencesDto
import com.kisisel.maruzkalma.domain.sync.RealtimeConnectionState
import com.kisisel.maruzkalma.domain.sync.SupabaseConfig
import com.kisisel.maruzkalma.domain.sync.SupabaseConstants
import com.kisisel.maruzkalma.domain.sync.SupabaseSyncEnvelope
import com.kisisel.maruzkalma.domain.sync.SupabaseUrlNormalizer
import com.kisisel.maruzkalma.domain.sync.SyncJsonCodec
import com.kisisel.maruzkalma.domain.sync.SyncResult
import com.kisisel.maruzkalma.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant

class KokinaSyncManager(
    private val appContext: Context,
    private val database: AppDatabase,
    private val preferencesRepository: UserPreferencesRepository,
    private val gistClient: GitHubGistSyncClient = GitHubGistSyncClient(),
    private val supabaseClient: SupabaseSyncClient = SupabaseSyncClient(),
    private val realtimeClient: SupabaseRealtimeClient = SupabaseRealtimeClient()
) {
    private val syncScope = CoroutineScope(SupervisorJob() + BackgroundSyncDispatcher.dispatcher)
    private val mutex = Mutex()
    private var debounceJob: Job? = null

    @Volatile
    private var lastForegroundSyncMs: Long = 0L

    @Volatile
    private var onSocialTableChangedListener: ((String) -> Unit)? = null

    fun setSocialTableChangedListener(listener: (String) -> Unit) {
        onSocialTableChangedListener = listener
    }

    private val _syncAppliedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val syncAppliedEvents: SharedFlow<Unit> = _syncAppliedEvents.asSharedFlow()

    val realtimeState: StateFlow<RealtimeConnectionState> = realtimeClient.connectionState

    fun scheduleDebouncedSync() {
        debounceJob?.cancel()
        debounceJob = syncScope.launch {
            val prefs = preferencesRepository.getPreferencesOnce()
            val delayMs = if (prefs.supabaseConfig.isAuthenticated) 1_500L else 3_000L
            delay(delayMs)
            syncNow(silent = true)
        }
    }

    /**
     * Uygulama ön plana geldiğinde (`ON_START`) çağrılır: kısa debounce sonrası
     * Supabase/Gist eşitlemesi ve ön plan WebSocket dinleyicisini başlatır.
     */
    fun onAppForegrounded() {
        triggerForegroundSyncIfDue()
    }

    /**
     * Uygulama arka plandan ön plana döndüğünde (`ON_RESUME`) çağrılır:
     * Realtime soketini açar ve kısa debounce (4 sn) ile otomatik hızlı çekim yapar.
     */
    fun onAppResumed() {
        syncScope.launch {
            val prefs = preferencesRepository.getPreferencesOnce()
            if (prefs.supabaseConfig.isAuthenticated && realtimeClient.connectionState.value == RealtimeConnectionState.DISCONNECTED) {
                startRealtimeIfConfigured()
            }
        }
        triggerForegroundSyncIfDue()
    }

    /**
     * Uygulama ekrandan ayrıldığında (`ON_PAUSE`) WebSocket'i hemen kapatır (arka planda 0 pil).
     */
    fun onAppPaused() {
        realtimeClient.disconnect()
    }

    private fun triggerForegroundSyncIfDue() {
        val now = System.currentTimeMillis()
        if (now - lastForegroundSyncMs < FOREGROUND_SYNC_DEBOUNCE_MS) return
        lastForegroundSyncMs = now
        syncScope.launch {
            val prefs = preferencesRepository.getPreferencesOnce()
            if (prefs.supabaseConfig.isAuthenticated) {
                syncSupabaseInternal(silent = true)
                startRealtimeIfConfigured()
            } else if (prefs.syncConfig.token.isNotBlank()) {
                syncGistInternal(silent = true)
            }
        }
    }

    /**
     * Uygulama alta alındığında (`ON_STOP`) WebSocket'i temizce kapatır (arka planda sıfır soket).
     */
    fun onAppBackgrounded() {
        realtimeClient.disconnect()
    }

    suspend fun connectSupabaseAndSync(
        email: String,
        password: String
    ): SyncResult = withContext(BackgroundSyncDispatcher.dispatcher) {
        val normalizedUrl = SupabaseUrlNormalizer.normalizeRootUrl(SupabaseConstants.PROJECT_URL)
        val publishableKey = SupabaseConstants.PUBLISHABLE_KEY
        if (email.isBlank() || password.isBlank()) {
            return@withContext SyncResult.Failure("E-posta ve şifre gereklidir.")
        }

        val deviceId = preferencesRepository.getOrCreateDeviceId()
        val authResult = supabaseClient.signInWithPassword(
            rawUrl = normalizedUrl,
            publishableKey = publishableKey,
            email = email.trim(),
            password = password
        )

        val session = authResult.getOrElse { err ->
            val msg = err.message ?: "Giriş başarısız."
            preferencesRepository.updateSupabaseStatus(msg)
            return@withContext SyncResult.Failure(msg)
        }

        return@withContext finalizeAuthenticatedSession(
            normalizedUrl = normalizedUrl,
            publishableKey = publishableKey,
            session = session,
            deviceId = deviceId
        )
    }

    suspend fun signUpSupabase(
        displayName: String,
        email: String,
        password: String
    ): Result<AuthSignUpResult> = withContext(BackgroundSyncDispatcher.dispatcher) {
        val normalizedUrl = SupabaseUrlNormalizer.normalizeRootUrl(SupabaseConstants.PROJECT_URL)
        val publishableKey = SupabaseConstants.PUBLISHABLE_KEY
        if (displayName.isBlank() || email.isBlank() || password.length < 6) {
            return@withContext Result.failure(
                IllegalArgumentException("Ad, e-posta ve en az 6 karakterlik şifre gereklidir.")
            )
        }

        val signUpResult = supabaseClient.signUpWithEmail(
            rawUrl = normalizedUrl,
            publishableKey = publishableKey,
            displayName = displayName.trim(),
            email = email.trim(),
            password = password
        )

        val parsed = signUpResult.getOrElse { err ->
            val msg = err.message ?: "Kayıt başarısız."
            preferencesRepository.updateSupabaseStatus(msg)
            return@withContext Result.failure(err)
        }

        if (parsed is AuthSignUpResult.Authenticated) {
            val deviceId = preferencesRepository.getOrCreateDeviceId()
            finalizeAuthenticatedSession(
                normalizedUrl = normalizedUrl,
                publishableKey = publishableKey,
                session = SupabaseAuthSession(
                    accessToken = parsed.session.accessToken,
                    refreshToken = parsed.session.refreshToken,
                    expiresAtMillis = parsed.session.expiresAtMillis,
                    userId = parsed.session.userId,
                    email = parsed.session.email
                ),
                deviceId = deviceId
            )
        }
        Result.success(parsed)
    }

    suspend fun verifySignUpOtpAndSync(
        email: String,
        token: String
    ): SyncResult = withContext(BackgroundSyncDispatcher.dispatcher) {
        val normalizedUrl = SupabaseUrlNormalizer.normalizeRootUrl(SupabaseConstants.PROJECT_URL)
        val publishableKey = SupabaseConstants.PUBLISHABLE_KEY
        val deviceId = preferencesRepository.getOrCreateDeviceId()

        val verifyResult = supabaseClient.verifySignUpOtp(
            rawUrl = normalizedUrl,
            publishableKey = publishableKey,
            email = email.trim(),
            token = token
        )
        val session = verifyResult.getOrElse { err ->
            val msg = err.message ?: "Doğrulama başarısız."
            preferencesRepository.updateSupabaseStatus(msg)
            return@withContext SyncResult.Failure(msg)
        }
        finalizeAuthenticatedSession(
            normalizedUrl = normalizedUrl,
            publishableKey = publishableKey,
            session = session,
            deviceId = deviceId
        )
    }

    suspend fun resendSignUpOtp(email: String): Result<Unit> =
        withContext(BackgroundSyncDispatcher.dispatcher) {
            val normalizedUrl = SupabaseUrlNormalizer.normalizeRootUrl(SupabaseConstants.PROJECT_URL)
            supabaseClient.resendSignUpOtp(
                rawUrl = normalizedUrl,
                publishableKey = SupabaseConstants.PUBLISHABLE_KEY,
                email = email.trim()
            )
        }

    suspend fun requestPasswordRecovery(email: String): Result<Unit> =
        withContext(BackgroundSyncDispatcher.dispatcher) {
            val trimmedEmail = email.trim()
            if (trimmedEmail.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Geçerli bir e-posta adresi gir."))
            }
            val normalizedUrl = SupabaseUrlNormalizer.normalizeRootUrl(SupabaseConstants.PROJECT_URL)
            supabaseClient.requestPasswordRecovery(
                rawUrl = normalizedUrl,
                publishableKey = SupabaseConstants.PUBLISHABLE_KEY,
                email = trimmedEmail
            )
        }

    suspend fun verifyRecoveryOtpAndResetPassword(
        email: String,
        token: String,
        newPassword: String
    ): SyncResult = withContext(BackgroundSyncDispatcher.dispatcher) {
        if (newPassword.length < 6) {
            return@withContext SyncResult.Failure("Yeni şifre en az 6 karakter olmalı.")
        }
        val normalizedUrl = SupabaseUrlNormalizer.normalizeRootUrl(SupabaseConstants.PROJECT_URL)
        val publishableKey = SupabaseConstants.PUBLISHABLE_KEY
        val deviceId = preferencesRepository.getOrCreateDeviceId()

        val verifyResult = supabaseClient.verifyRecoveryOtp(
            rawUrl = normalizedUrl,
            publishableKey = publishableKey,
            email = email.trim(),
            token = token
        )
        val session = verifyResult.getOrElse { err ->
            val msg = err.message ?: "Doğrulama kodu geçersiz."
            preferencesRepository.updateSupabaseStatus(msg)
            return@withContext SyncResult.Failure(msg)
        }

        val updateRes = supabaseClient.updateUserPassword(
            rawUrl = normalizedUrl,
            publishableKey = publishableKey,
            accessToken = session.accessToken,
            newPassword = newPassword
        )
        updateRes.onFailure { err ->
            val msg = err.message ?: "Şifre güncellenemedi."
            preferencesRepository.updateSupabaseStatus(msg)
            return@withContext SyncResult.Failure(msg)
        }

        finalizeAuthenticatedSession(
            normalizedUrl = normalizedUrl,
            publishableKey = publishableKey,
            session = session,
            deviceId = deviceId
        )
    }

    suspend fun getFreshSupabaseConfig(): SupabaseConfig? =
        withContext(BackgroundSyncDispatcher.dispatcher) {
            ensureFreshSupabaseConfig()
        }

    private suspend fun finalizeAuthenticatedSession(
        normalizedUrl: String,
        publishableKey: String,
        session: SupabaseAuthSession,
        deviceId: String
    ): SyncResult {
        val updatedConfig = SupabaseConfig(
            projectUrl = normalizedUrl,
            publishableKey = publishableKey,
            email = session.email,
            accessToken = session.accessToken,
            refreshToken = session.refreshToken,
            accessTokenExpiresAtMillis = session.expiresAtMillis,
            userId = session.userId,
            deviceId = deviceId,
            lastSyncedAtMillis = 0L,
            lastSyncStatus = "Giriş başarılı, yerel verilerin korunarak eşitleniyor..."
        )
        preferencesRepository.setSupabaseConfig(updatedConfig)

        val syncRes = syncSupabaseInternal(silent = false)
        startRealtimeIfConfigured()
        return syncRes
    }

    suspend fun signOutSupabase() {
        realtimeClient.disconnect()
        val deviceId = preferencesRepository.getOrCreateDeviceId()
        preferencesRepository.setSupabaseConfig(
            SupabaseConfig(deviceId = deviceId)
        )
    }

    suspend fun syncNow(silent: Boolean = false): SyncResult =
        withContext(BackgroundSyncDispatcher.dispatcher) {
            val prefs = preferencesRepository.getPreferencesOnce()
            if (prefs.supabaseConfig.isAuthenticated) {
                return@withContext syncSupabaseInternal(silent = silent)
            }
            if (prefs.syncConfig.token.isNotBlank()) {
                return@withContext syncGistInternal(silent = silent)
            }
            SyncResult.NotConfigured
        }

    private suspend fun startRealtimeIfConfigured() {
        val config = ensureFreshSupabaseConfig() ?: return
        val deviceId = config.deviceId.ifBlank { preferencesRepository.getOrCreateDeviceId() }
        realtimeClient.connect(
            rawRootUrl = config.projectUrl,
            publishableKey = config.publishableKey,
            accessToken = config.accessToken,
            userId = config.userId,
            localDeviceId = deviceId,
            onRemoteEnvelope = { remoteEnvelope ->
                syncScope.launch {
                    handleRealtimeRemoteEnvelope(remoteEnvelope)
                }
            },
            onSocialTableChanged = { table ->
                onSocialTableChangedListener?.invoke(table)
            }
        )
    }

    private suspend fun handleRealtimeRemoteEnvelope(remoteEnvelope: SupabaseSyncEnvelope) =
        withContext(BackgroundSyncDispatcher.dispatcher) {
            mutex.withLock {
                val now = System.currentTimeMillis()
                val localPayload = buildLocalPayload(now)
                val merged = KokinaSyncMerger.merge(
                    local = localPayload,
                    remote = remoteEnvelope.payload,
                    nowMillis = now
                )
                applyMergedPayloadLocally(merged)
                preferencesRepository.updateSupabaseStatus(
                    statusMessage = "Anlık güncelleme alındı (${merged.tasks.size} görev).",
                    syncedAtMillis = now
                )
                WidgetUpdater.refreshAll(appContext)
            }
        }

    private suspend fun ensureFreshSupabaseConfig(): SupabaseConfig? {
        val raw = preferencesRepository.getPreferencesOnce().supabaseConfig
        val current = raw.copy(
            projectUrl = SupabaseUrlNormalizer.normalizeRootUrl(SupabaseConstants.PROJECT_URL),
            publishableKey = SupabaseConstants.PUBLISHABLE_KEY
        )
        if (!current.isAuthenticated) return null

        val now = System.currentTimeMillis()
        val needsRefresh = current.accessToken.isBlank() ||
            (current.accessTokenExpiresAtMillis > 0L && now >= current.accessTokenExpiresAtMillis - 120_000L)

        if (!needsRefresh) return current
        if (current.refreshToken.isBlank()) return current

        val refreshed = supabaseClient.refreshSession(
            rawUrl = current.projectUrl,
            publishableKey = current.publishableKey,
            refreshToken = current.refreshToken,
            fallbackEmail = current.email
        ).getOrNull() ?: return current

        val updated = current.copy(
            accessToken = refreshed.accessToken,
            refreshToken = refreshed.refreshToken.ifBlank { current.refreshToken },
            accessTokenExpiresAtMillis = refreshed.expiresAtMillis,
            userId = refreshed.userId.ifBlank { current.userId }
        )
        preferencesRepository.setSupabaseConfig(updated)
        return updated
    }

    private suspend fun syncSupabaseInternal(silent: Boolean): SyncResult = mutex.withLock {
        val config = ensureFreshSupabaseConfig() ?: return@withLock SyncResult.NotConfigured
        val deviceId = config.deviceId.ifBlank { preferencesRepository.getOrCreateDeviceId() }
        val now = System.currentTimeMillis()
        val localPayload = buildLocalPayload(now)

        val remoteResult = supabaseClient.fetchSyncRow(
            rawUrl = config.projectUrl,
            publishableKey = config.publishableKey,
            accessToken = config.accessToken,
            userId = config.userId
        )

        val remoteEnvelope = remoteResult.getOrElse { err ->
            val msg = err.message ?: "Çevrimdışı veya sunucuya erişilemedi."
            if (!silent) {
                preferencesRepository.updateSupabaseStatus(msg)
            }
            return@withLock SyncResult.Failure(msg)
        }

        val mergedPayload = if (remoteEnvelope != null) {
            KokinaSyncMerger.merge(local = localPayload, remote = remoteEnvelope.payload, nowMillis = now)
        } else {
            localPayload
        }

        applyMergedPayloadLocally(mergedPayload)

        val outgoing = SupabaseSyncEnvelope(
            userId = config.userId,
            payload = mergedPayload,
            updatedAt = Instant.ofEpochMilli(now).toString(),
            deviceId = deviceId
        )

        val upsertResult = supabaseClient.upsertSyncRow(
            rawUrl = config.projectUrl,
            publishableKey = config.publishableKey,
            accessToken = config.accessToken,
            envelope = outgoing
        )

        return@withLock upsertResult.fold(
            onSuccess = {
                val msg = "Supabase eşitlendi (${mergedPayload.tasks.size} görev, ${mergedPayload.taskLogs.size} kayıt)."
                preferencesRepository.updateSupabaseStatus(msg, syncedAtMillis = now)
                WidgetUpdater.refreshAll(appContext)
                SyncResult.Success(message = msg, gistId = config.userId)
            },
            onFailure = { err ->
                val msg = err.message ?: "Sunucuya yazılamadı."
                if (!silent) {
                    preferencesRepository.updateSupabaseStatus(msg)
                }
                SyncResult.Failure(msg)
            }
        )
    }

    private suspend fun syncGistInternal(silent: Boolean): SyncResult = mutex.withLock {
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
            val created = gistClient.createPrivateGist(token = token, contentJson = encoded)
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

        val remoteResult = gistClient.fetchGistContent(token = token, gistId = existingGistId)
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
        val uploadResult = gistClient.updateGistContent(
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

    private suspend fun applyMergedPayloadLocally(merged: KokinaSyncPayload) =
        withContext(BackgroundSyncDispatcher.dispatcher) {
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
            _syncAppliedEvents.tryEmit(Unit)
        }

    companion object {
        private const val FOREGROUND_SYNC_DEBOUNCE_MS = 4_000L
    }
}
