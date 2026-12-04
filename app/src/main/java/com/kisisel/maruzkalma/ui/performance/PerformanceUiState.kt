package com.kisisel.maruzkalma.ui.performance

import com.kisisel.maruzkalma.domain.score.DailyPerformanceRow
import com.kisisel.maruzkalma.domain.score.PerformancePeriod
import com.kisisel.maruzkalma.domain.score.PeriodSummary

data class PerformanceUiState(
    val selectedPeriod: PerformancePeriod = PerformancePeriod.WEEKLY,
    val weekOffset: Int = 0,
    val weekRangeLabel: String = "",
    val dailyTarget: Int = 150,
    val summary: PeriodSummary = PeriodSummary(
        period = PerformancePeriod.WEEKLY,
        totalScore = 0,
        periodTarget = 1050,
        dailyAverageScore = 0.0,
        completedCount = 0,
        avgPreTension = null,
        avgPostDifficulty = null
    ),
    val weeklyRows: List<DailyPerformanceRow> = emptyList()
)
