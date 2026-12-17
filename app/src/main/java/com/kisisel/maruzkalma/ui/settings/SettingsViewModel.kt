package com.kisisel.maruzkalma.ui.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kisisel.maruzkalma.BuildConfig
import com.kisisel.maruzkalma.data.backup.BackupManager
import com.kisisel.maruzkalma.data.backup.BackupResult
import com.kisisel.maruzkalma.data.preferences.UserPreferencesRepository
import com.kisisel.maruzkalma.data.repository.ExposureRepository
import com.kisisel.maruzkalma.data.sync.KokinaSyncManager
import com.kisisel.maruzkalma.data.sync.SocialRepository
import com.kisisel.maruzkalma.data.update.GitHubUpdateChecker
import com.kisisel.maruzkalma.data.update.UpdateCheckResult
import com.kisisel.maruzkalma.domain.model.ThemeMode
import com.kisisel.maruzkalma.domain.sync.AuthSignUpResult
import com.kisisel.maruzkalma.domain.sync.SharedCompletionMatcher
import com.kisisel.maruzkalma.domain.sync.SyncResult
import com.kisisel.maruzkalma.worker.WorkScheduler
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val repository: ExposureRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val backupManager: BackupManager,
    private val syncManager: KokinaSyncManager,
    private val socialRepository: SocialRepository,
    private val updateChecker: GitHubUpdateChecker
) : ViewModel() {

    private val transientState = MutableStateFlow(TransientState())
    private var otpCountdownJob: Job? = null
    private var recoveryCountdownJob: Job? = null

    init {
        socialRepository.triggerRefreshAsync()
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        preferencesRepository.preferencesFlow,
        syncManager.realtimeState,
        socialRepository.socialState,
        transientState
    ) { prefs, realtimeState, social, transient ->
        val myUid = prefs.supabaseConfig.userId
        SettingsUiState(
            themeMode = prefs.themeMode,
            dailyScoreTarget = prefs.dailyScoreTarget,
            weeklyScoreTarget = prefs.weeklyScoreTarget,
            monthlyScoreTarget = prefs.monthlyScoreTarget,
            yearlyScoreTarget = prefs.yearlyScoreTarget,
            dailyReminderEnabled = prefs.dailyReminderEnabled,
            dailyReminderHour = prefs.dailyReminderHour,
            dailyReminderMinute = prefs.dailyReminderMinute,
            endOfDayNotificationEnabled = prefs.endOfDayNotificationEnabled,
            endOfDayNotificationHour = prefs.endOfDayNotificationHour,
            endOfDayNotificationMinute = prefs.endOfDayNotificationMinute,
            syncConfig = prefs.syncConfig,
            supabaseConfig = prefs.supabaseConfig,
            realtimeState = realtimeState,
            myProfile = social.myProfile,
            acceptedFriends = SharedCompletionMatcher.resolveAcceptedFriends(social, myUid),
            incomingFriendRequests = SharedCompletionMatcher.resolveIncomingRequests(social, myUid),
            outgoingFriendRequests = SharedCompletionMatcher.resolveOutgoingRequests(social, myUid),
            pendingOtpEmail = transient.pendingOtpEmail,
            otpResendCountdownSec = transient.otpResendCountdownSec,
            pendingRecoveryEmail = transient.pendingRecoveryEmail,
            recoveryResendCountdownSec = transient.recoveryResendCountdownSec,
            updateCache = prefs.updateCache,
            isBusy = transient.isBusy,
            snackbarMessage = transient.snackbarMessage,
            mascotGravityEnabled = prefs.mascotGravityEnabled,
            winterSnowEnabled = prefs.winterSnowEnabled
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState()
    )

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            preferencesRepository.setThemeMode(mode)
            syncManager.scheduleDebouncedSync()
        }
    }

    fun setMascotGravityEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setMascotGravityEnabled(enabled)
        }
    }

    fun setWinterSnowEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setWinterSnowEnabled(enabled)
        }
    }

    fun setDailyTarget(value: Int) {
        viewModelScope.launch {
            preferencesRepository.setDailyScoreTarget(value)
            syncManager.scheduleDebouncedSync()
        }
    }

    fun setWeeklyTarget(value: Int) {
        viewModelScope.launch {
            preferencesRepository.setWeeklyScoreTarget(value)
            syncManager.scheduleDebouncedSync()
        }
    }

    fun setMonthlyTarget(value: Int) {
        viewModelScope.launch {
            preferencesRepository.setMonthlyScoreTarget(value)
            syncManager.scheduleDebouncedSync()
        }
    }

    fun setYearlyTarget(value: Int) {
        viewModelScope.launch {
            preferencesRepository.setYearlyScoreTarget(value)
            syncManager.scheduleDebouncedSync()
        }
    }

    fun resetTargetsToRecommended() {
        viewModelScope.launch {
            preferencesRepository.resetTargetsToRecommended()
            syncManager.scheduleDebouncedSync()
            showMessage("Hedefler önerilen değerlere sıfırlandı.")
        }
    }

    fun signInSupabase(email: String, password: String) {
        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true) }
            val result = syncManager.connectSupabaseAndSync(
                email = email,
                password = password
            )
            if (result is SyncResult.Success) {
                socialRepository.refreshAll()
            }
            val message = when (result) {
                is SyncResult.Success -> result.message
                is SyncResult.Failure -> result.message
                SyncResult.NotConfigured -> "E-posta ve şifre gereklidir."
            }
            transientState.update { it.copy(isBusy = false, snackbarMessage = message) }
        }
    }

    fun signUpSupabase(displayName: String, email: String, password: String) {
        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true) }
            val result = syncManager.signUpSupabase(
                displayName = displayName,
                email = email,
                password = password
            )
            result.fold(
                onSuccess = { outcome ->
                    when (outcome) {
                        is AuthSignUpResult.Authenticated -> {
                            socialRepository.refreshAll()
                            transientState.update {
                                it.copy(
                                    isBusy = false,
                                    pendingOtpEmail = null,
                                    snackbarMessage = "Hesap oluşturuldu, yerel verilerin güvenle eşitlendi."
                                )
                            }
                        }
                        is AuthSignUpResult.PendingOtpVerification -> {
                            startOtpResendCountdown()
                            transientState.update {
                                it.copy(
                                    isBusy = false,
                                    pendingOtpEmail = outcome.email,
                                    snackbarMessage = "E-postana 6 haneli doğrulama kodu gönderildi."
                                )
                            }
                        }
                    }
                },
                onFailure = { err ->
                    transientState.update {
                        it.copy(
                            isBusy = false,
                            snackbarMessage = err.message ?: "Kayıt tamamlanamadı."
                        )
                    }
                }
            )
        }
    }

    fun verifySignUpOtp(code: String) {
        val email = transientState.value.pendingOtpEmail ?: return
        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true) }
            val result = syncManager.verifySignUpOtpAndSync(email = email, token = code)
            if (result is SyncResult.Success) {
                stopOtpResendCountdown()
                socialRepository.refreshAll()
                transientState.update {
                    it.copy(
                        isBusy = false,
                        pendingOtpEmail = null,
                        snackbarMessage = "Doğrulama tamamlandı, yerel verilerin korundu."
                    )
                }
            } else {
                val msg = when (result) {
                    is SyncResult.Failure -> result.message
                    else -> "Doğrulama başarısız."
                }
                transientState.update { it.copy(isBusy = false, snackbarMessage = msg) }
            }
        }
    }

    fun resendSignUpOtp() {
        val email = transientState.value.pendingOtpEmail ?: return
        if (transientState.value.otpResendCountdownSec > 0) return
        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true) }
            val res = syncManager.resendSignUpOtp(email)
            res.fold(
                onSuccess = {
                    startOtpResendCountdown()
                    transientState.update {
                        it.copy(
                            isBusy = false,
                            snackbarMessage = "6 haneli doğrulama kodu tekrar gönderildi."
                        )
                    }
                },
                onFailure = { err ->
                    transientState.update {
                        it.copy(
                            isBusy = false,
                            snackbarMessage = err.message ?: "Kod tekrar gönderilemedi."
                        )
                    }
                }
            )
        }
    }

    fun cancelPendingOtp() {
        stopOtpResendCountdown()
        transientState.update { it.copy(pendingOtpEmail = null) }
    }

    fun requestPasswordRecovery(email: String) {
        val cleaned = email.trim()
        if (cleaned.isBlank()) {
            showMessage("Geçerli bir e-posta adresi gir.")
            return
        }
        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true) }
            val res = syncManager.requestPasswordRecovery(cleaned)
            res.fold(
                onSuccess = {
                    startRecoveryResendCountdown()
                    transientState.update {
                        it.copy(
                            isBusy = false,
                            pendingRecoveryEmail = cleaned,
                            snackbarMessage = "E-postana 6 haneli şifre sıfırlama kodu gönderildi."
                        )
                    }
                },
                onFailure = { err ->
                    transientState.update {
                        it.copy(
                            isBusy = false,
                            snackbarMessage = err.message ?: "Şifre sıfırlama kodu gönderilemedi."
                        )
                    }
                }
            )
        }
    }

    fun resendPasswordRecoveryCode() {
        val email = transientState.value.pendingRecoveryEmail ?: return
        if (transientState.value.recoveryResendCountdownSec > 0) return
        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true) }
            val res = syncManager.requestPasswordRecovery(email)
            res.fold(
                onSuccess = {
                    startRecoveryResendCountdown()
                    transientState.update {
                        it.copy(
                            isBusy = false,
                            snackbarMessage = "6 haneli sıfırlama kodu tekrar gönderildi."
                        )
                    }
                },
                onFailure = { err ->
                    transientState.update {
                        it.copy(
                            isBusy = false,
                            snackbarMessage = err.message ?: "Kod tekrar gönderilemedi."
                        )
                    }
                }
            )
        }
    }

    fun completePasswordRecovery(code: String, newPassword: String) {
        val email = transientState.value.pendingRecoveryEmail ?: return
        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true) }
            val result = syncManager.verifyRecoveryOtpAndResetPassword(
                email = email,
                token = code,
                newPassword = newPassword
            )
            if (result is SyncResult.Success) {
                stopRecoveryResendCountdown()
                socialRepository.refreshAll()
                transientState.update {
                    it.copy(
                        isBusy = false,
                        pendingRecoveryEmail = null,
                        snackbarMessage = "Şifren güncellendi ve hesabına giriş yapıldı."
                    )
                }
            } else {
                val msg = when (result) {
                    is SyncResult.Failure -> result.message
                    else -> "Şifre güncellenemedi."
                }
                transientState.update { it.copy(isBusy = false, snackbarMessage = msg) }
            }
        }
    }

    fun cancelPasswordRecovery() {
        stopRecoveryResendCountdown()
        transientState.update { it.copy(pendingRecoveryEmail = null) }
    }

    fun sendFriendRequest(code: String) {
        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true) }
            val res = socialRepository.sendFriendRequestByCode(code)
            val msg = res.fold(
                onSuccess = { it },
                onFailure = { it.message ?: "Arkadaş isteği gönderilemedi." }
            )
            transientState.update { it.copy(isBusy = false, snackbarMessage = msg) }
        }
    }

    fun acceptFriendRequest(friendshipId: String) {
        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true) }
            val res = socialRepository.acceptFriendRequest(friendshipId)
            val msg = res.fold(
                onSuccess = { "Arkadaşlık isteği kabul edildi." },
                onFailure = { it.message ?: "İstek kabul edilemedi." }
            )
            transientState.update { it.copy(isBusy = false, snackbarMessage = msg) }
        }
    }

    fun removeOrRejectFriendship(friendshipId: String, isReject: Boolean) {
        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true) }
            val res = socialRepository.removeOrRejectFriendship(friendshipId)
            val msg = res.fold(
                onSuccess = { if (isReject) "İstek reddedildi." else "Arkadaş listesinden çıkarıldı." },
                onFailure = { it.message ?: "İşlem tamamlanamadı." }
            )
            transientState.update { it.copy(isBusy = false, snackbarMessage = msg) }
        }
    }

    fun signOutSupabase() {
        viewModelScope.launch {
            stopOtpResendCountdown()
            stopRecoveryResendCountdown()
            syncManager.signOutSupabase()
            socialRepository.clearLocalCache()
            transientState.update {
                it.copy(
                    pendingOtpEmail = null,
                    pendingRecoveryEmail = null,
                    snackbarMessage = "Hesaptan çıkış yapıldı; yerel verilerin korundu."
                )
            }
        }
    }

    fun syncSupabaseNow() {
        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true) }
            val result = syncManager.syncNow(silent = false)
            socialRepository.refreshAll()
            val message = when (result) {
                is SyncResult.Success -> result.message
                is SyncResult.Failure -> result.message
                SyncResult.NotConfigured -> "Önce hesabına giriş yap."
            }
            transientState.update { it.copy(isBusy = false, snackbarMessage = message) }
        }
    }

    private fun startOtpResendCountdown() {
        otpCountdownJob?.cancel()
        otpCountdownJob = viewModelScope.launch {
            for (sec in 60 downTo 1) {
                transientState.update { it.copy(otpResendCountdownSec = sec) }
                delay(1_000L)
            }
            transientState.update { it.copy(otpResendCountdownSec = 0) }
        }
    }

    private fun stopOtpResendCountdown() {
        otpCountdownJob?.cancel()
        otpCountdownJob = null
        transientState.update { it.copy(otpResendCountdownSec = 0) }
    }

    private fun startRecoveryResendCountdown() {
        recoveryCountdownJob?.cancel()
        recoveryCountdownJob = viewModelScope.launch {
            for (sec in 60 downTo 1) {
                transientState.update { it.copy(recoveryResendCountdownSec = sec) }
                delay(1_000L)
            }
            transientState.update { it.copy(recoveryResendCountdownSec = 0) }
        }
    }

    private fun stopRecoveryResendCountdown() {
        recoveryCountdownJob?.cancel()
        recoveryCountdownJob = null
        transientState.update { it.copy(recoveryResendCountdownSec = 0) }
    }

    fun checkUpdatesManually() {
        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true) }
            val result = updateChecker.checkForUpdates(force = true)
            val msg = when (result) {
                is UpdateCheckResult.UpdateAvailable -> "Yeni sürüm hazır: ${result.tag}"
                UpdateCheckResult.UpToDate -> "Kokina güncel (v${BuildConfig.VERSION_NAME})."
                UpdateCheckResult.SkippedThrottle -> "Kokina güncel."
                is UpdateCheckResult.Failure -> result.message
            }
            transientState.update { it.copy(isBusy = false, snackbarMessage = msg) }
        }
    }

    fun copyLast7DaysReport(onReadyToCopy: (String) -> Unit) {
        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true) }
            val report = repository.buildLast7DaysReport()
            transientState.update {
                it.copy(
                    isBusy = false,
                    snackbarMessage = "Son 7 günün özeti panoya kopyalandı."
                )
            }
            onReadyToCopy(report)
        }
    }

    fun exportBackup(context: Context, uri: Uri) {
        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true) }
            val result = backupManager.exportToUri(
                context = context,
                uri = uri,
                appVersionName = BuildConfig.VERSION_NAME
            )
            val message = when (result) {
                is BackupResult.Success -> result.message
                is BackupResult.Failure -> result.message
            }
            transientState.update {
                it.copy(isBusy = false, snackbarMessage = message)
            }
        }
    }

    fun importBackup(context: Context, uri: Uri) {
        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true) }
            val result = backupManager.importFromUri(context = context, uri = uri)
            if (result is BackupResult.Success) {
                repository.syncDayRolloverIfNeeded()
            }
            val message = when (result) {
                is BackupResult.Success -> result.message
                is BackupResult.Failure -> result.message
            }
            transientState.update {
                it.copy(isBusy = false, snackbarMessage = message)
            }
        }
    }

    fun updateDailyReminder(
        context: Context,
        enabled: Boolean,
        hour: Int,
        minute: Int
    ) {
        viewModelScope.launch {
            preferencesRepository.setDailyReminder(enabled, hour, minute)
            if (enabled) {
                WorkScheduler.scheduleDailyReminder(context, hour, minute)
            } else {
                WorkScheduler.cancelDailyReminder(context)
            }
        }
    }

    fun updateEndOfDayNotification(
        context: Context,
        enabled: Boolean,
        hour: Int,
        minute: Int
    ) {
        viewModelScope.launch {
            preferencesRepository.setEndOfDayNotification(enabled, hour, minute)
            if (enabled) {
                WorkScheduler.scheduleEndOfDayNotification(context, hour, minute)
            } else {
                WorkScheduler.cancelEndOfDayNotification(context)
            }
        }
    }

    fun closeDayNow() {
        viewModelScope.launch {
            repository.closeDayManually()
            transientState.update {
                it.copy(snackbarMessage = "Tamamlanan tek seferlik görevler arşivlendi.")
            }
        }
    }

    fun showMessage(message: String) {
        transientState.update { it.copy(snackbarMessage = message) }
    }

    fun consumeSnackbar() {
        transientState.update { it.copy(snackbarMessage = null) }
    }

    private data class TransientState(
        val isBusy: Boolean = false,
        val snackbarMessage: String? = null,
        val pendingOtpEmail: String? = null,
        val otpResendCountdownSec: Int = 0,
        val pendingRecoveryEmail: String? = null,
        val recoveryResendCountdownSec: Int = 0
    )
}
