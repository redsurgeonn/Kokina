package com.kisisel.maruzkalma.ui.performance

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kisisel.maruzkalma.data.preferences.UserPreferencesRepository
import com.kisisel.maruzkalma.data.repository.ExposureRepository
import com.kisisel.maruzkalma.domain.score.PerformancePeriod
import com.kisisel.maruzkalma.domain.score.ScoreCalculator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

class PerformanceViewModel(
    repository: ExposureRepository,
    private val preferencesRepository: UserPreferencesRepository
) : ViewModel() {

    private val selectedPeriodFlow = MutableStateFlow(PerformancePeriod.WEEKLY)
    private val weekOffsetFlow = MutableStateFlow(0)

    val uiState: StateFlow<PerformanceUiState> = combine(
        selectedPeriodFlow,
        weekOffsetFlow,
        preferencesRepository.preferencesFlow,
        repository.observeAllTasks(),
        repository.observeAllLogs()
    ) { period, weekOffset, prefs, allTasks, allLogs ->
        val today = LocalDate.now()
        val tasksById = allTasks.associateBy { it.id }
        val dailyTarget = prefs.dailyScoreTarget
        val periodTarget = when (period) {
            PerformancePeriod.WEEKLY -> prefs.weeklyScoreTarget
            PerformancePeriod.MONTHLY -> prefs.monthlyScoreTarget
            PerformancePeriod.YEARLY -> prefs.yearlyScoreTarget
        }

        val summary = ScoreCalculator.calculatePeriodSummary(
            period = period,
            allLogs = allLogs,
            tasksById = tasksById,
            periodTarget = periodTarget,
            today = today,
            weekOffset = weekOffset
        )

        val weeklyRows = ScoreCalculator.calculateWeeklyRows(
            allLogs = allLogs,
            tasksById = tasksById,
            dailyTarget = dailyTarget,
            today = today,
            weekOffset = weekOffset
        )

        PerformanceUiState(
            selectedPeriod = period,
            weekOffset = weekOffset,
            weekRangeLabel = ScoreCalculator.weekRangeLabel(today, weekOffset),
            dailyTarget = dailyTarget,
            summary = summary,
            weeklyRows = weeklyRows
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PerformanceUiState()
    )

    fun selectPeriod(period: PerformancePeriod) {
        selectedPeriodFlow.value = period
    }

    fun previousWeek() {
        weekOffsetFlow.value -= 1
    }

    fun nextWeek() {
        if (weekOffsetFlow.value < 0) {
            weekOffsetFlow.value += 1
        }
    }

    fun adjustDailyTarget(delta: Int) {
        val next = (uiState.value.dailyTarget + delta).coerceIn(50, 1000)
        viewModelScope.launch {
            preferencesRepository.setDailyScoreTarget(next)
        }
    }
}
