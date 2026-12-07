package com.kisisel.maruzkalma.domain.habit

import com.kisisel.maruzkalma.data.local.entity.TaskLogEntity
import com.kisisel.maruzkalma.domain.model.LogStatus
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

@Serializable
enum class HabitTrackingMode(val labelTr: String) {
    AUTO("Otomatik"),
    ALWAYS_ASK("Her zaman sor"),
    OFF("Kapalı")
}

data class HabitGraduationStatus(
    val completedDaysCount: Int,
    val daysSinceFirstCompletion: Int,
    val recent7Average: Double?,
    val recent7Count: Int,
    val hasRecentSpike: Boolean,
    val isAutoGraduated: Boolean,
    val settledDifficultyScore: Int
) {
    fun shouldAskDifficulty(mode: HabitTrackingMode): Boolean = when (mode) {
        HabitTrackingMode.ALWAYS_ASK -> true
        HabitTrackingMode.OFF -> false
        HabitTrackingMode.AUTO -> !isAutoGraduated
    }

    fun progressSummaryTr(): String {
        val avgText = recent7Average?.let { String.format(java.util.Locale.US, "%.1f", it) } ?: "–"
        val statusSuffix = if (isAutoGraduated) " • Alışkanlık oturdu" else ""
        return "Alışma takibi: $completedDaysCount/14 gün • Son 7 ort: $avgText$statusSuffix"
    }
}

object HabitGraduationEvaluator {
    const val MIN_COMPLETED_DAYS = 14
    const val MIN_CALENDAR_DAYS_SPAN = 21
    const val RECENT_WINDOW_SIZE = 7
    const val MAX_GRADUATION_AVERAGE = 4.0
    const val SPIKE_THRESHOLD = 6

    fun evaluate(
        logs: List<TaskLogEntity>,
        fallbackResistance: Int = 5,
        today: LocalDate = LocalDate.now()
    ): HabitGraduationStatus {
        val dailyCompleted = logs
            .asSequence()
            .filter { it.status == LogStatus.COMPLETED }
            .groupBy { it.dateKey }
            .mapValues { (_, dayLogs) -> dayLogs.maxBy { it.loggedAt } }
            .entries
            .sortedBy { it.key }
            .map { it.value }

        val completedDaysCount = dailyCompleted.size
        if (completedDaysCount == 0) {
            return HabitGraduationStatus(
                completedDaysCount = 0,
                daysSinceFirstCompletion = 0,
                recent7Average = null,
                recent7Count = 0,
                hasRecentSpike = false,
                isAutoGraduated = false,
                settledDifficultyScore = fallbackResistance.coerceIn(1, 10)
            )
        }

        val firstDate = runCatching { LocalDate.parse(dailyCompleted.first().dateKey) }
            .getOrElse { today }
        val daysSinceFirst = ChronoUnit.DAYS.between(firstDate, today).toInt().coerceAtLeast(0)

        val recentLogs = dailyCompleted.takeLast(RECENT_WINDOW_SIZE)
        val recentScores = recentLogs.map { log ->
            (log.postDifficultyScore ?: log.preTensionScore ?: fallbackResistance).coerceIn(1, 10)
        }
        val recentAvg = recentScores.average()
        val hasSpike = recentScores.any { it >= SPIKE_THRESHOLD }

        val isGraduated = completedDaysCount >= MIN_COMPLETED_DAYS &&
            daysSinceFirst >= MIN_CALENDAR_DAYS_SPAN &&
            recentScores.size >= RECENT_WINDOW_SIZE &&
            recentAvg <= MAX_GRADUATION_AVERAGE &&
            !hasSpike

        return HabitGraduationStatus(
            completedDaysCount = completedDaysCount,
            daysSinceFirstCompletion = daysSinceFirst,
            recent7Average = recentAvg,
            recent7Count = recentScores.size,
            hasRecentSpike = hasSpike,
            isAutoGraduated = isGraduated,
            settledDifficultyScore = recentAvg.roundToInt().coerceIn(1, 10)
        )
    }
}
