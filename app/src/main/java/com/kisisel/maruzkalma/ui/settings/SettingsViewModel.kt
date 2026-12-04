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
import com.kisisel.maruzkalma.domain.model.ThemeMode
import com.kisisel.maruzkalma.worker.WorkScheduler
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
    private val backupManager: BackupManager
) : ViewModel() {

    private val transientState = MutableStateFlow(TransientState())

    val uiState: StateFlow<SettingsUiState> = combine(
        preferencesRepository.preferencesFlow,
        transientState
    ) { prefs, transient ->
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
            isBusy = transient.isBusy,
            snackbarMessage = transient.snackbarMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState()
    )

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            preferencesRepository.setThemeMode(mode)
        }
    }

    fun setDailyTarget(value: Int) {
        viewModelScope.launch { preferencesRepository.setDailyScoreTarget(value) }
    }

    fun setWeeklyTarget(value: Int) {
        viewModelScope.launch { preferencesRepository.setWeeklyScoreTarget(value) }
    }

    fun setMonthlyTarget(value: Int) {
        viewModelScope.launch { preferencesRepository.setMonthlyScoreTarget(value) }
    }

    fun setYearlyTarget(value: Int) {
        viewModelScope.launch { preferencesRepository.setYearlyScoreTarget(value) }
    }

    fun resetTargetsToRecommended() {
        viewModelScope.launch {
            preferencesRepository.resetTargetsToRecommended()
            showMessage("Hedefler önerilen değerlere sıfırlandı.")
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
        val snackbarMessage: String? = null
    )
}
