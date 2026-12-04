package com.kisisel.maruzkalma.domain.score

import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.data.local.entity.TaskLogEntity
import com.kisisel.maruzkalma.domain.model.LogStatus
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import kotlin.math.max

enum class PerformancePeriod(val labelTr: String, val targetDays: Int) {
    WEEKLY("Haftalık", 7),
    MONTHLY("Aylık", 30),
    YEARLY("Yıllık", 365)
}

data class DailyPerformanceRow(
    val dateKey: String,
    val dayShortTr: String,
    val completedCount: Int,
    val avgPre: Double?,
    val avgPost: Double?,
    val totalScore: Int,
    val dailyTarget: Int
) {
    val targetMet: Boolean get() = totalScore >= dailyTarget
    val targetPercent: Int get() = if (dailyTarget <= 0) 0 else ((totalScore * 100f) / dailyTarget).toInt()
}

data class PeriodSummary(
    val period: PerformancePeriod,
    val totalScore: Int,
    val periodTarget: Int,
    val dailyAverageScore: Double,
    val completedCount: Int,
    val avgPreTension: Double?,
    val avgPostDifficulty: Double?
)

object ScoreCalculator {
    private val keyFormatter: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val dayNamesTr = listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz")

    fun scoreForLog(
        log: TaskLogEntity,
        tasksById: Map<Long, TaskEntity>
    ): Int {
        if (log.status != LogStatus.COMPLETED) return 0
        val fallbackResistance = (tasksById[log.taskId]?.resistanceScore ?: 5).coerceIn(1, 10)
        val pre = (log.preTensionScore ?: fallbackResistance).coerceIn(1, 10)
        val post = (log.postDifficultyScore ?: pre).coerceIn(1, 10)
        val expectationBonus = 2 * max(0, pre - post)
        return 10 + (4 * pre) + (3 * post) + expectationBonus
    }

    fun totalScoreForLogs(
        logs: List<TaskLogEntity>,
        tasksById: Map<Long, TaskEntity>
    ): Int = logs.sumOf { scoreForLog(it, tasksById) }

    fun calculatePeriodSummary(
        period: PerformancePeriod,
        allLogs: List<TaskLogEntity>,
        tasksById: Map<Long, TaskEntity>,
        dailyTarget: Int,
        today: LocalDate = LocalDate.now(),
        weekOffset: Int = 0
    ): PeriodSummary {
        val (startDate, endDate, divisorDays) = when (period) {
            PerformancePeriod.WEEKLY -> {
                val monday = weekMonday(today, weekOffset)
                Triple(monday, monday.plusDays(6), 7)
            }
            PerformancePeriod.MONTHLY -> {
                Triple(today.minusDays(29), today, 30)
            }
            PerformancePeriod.YEARLY -> {
                Triple(today.minusDays(364), today, 365)
            }
        }
        val startKey = startDate.format(keyFormatter)
        val endKey = endDate.format(keyFormatter)

        val completedInRange = allLogs.filter {
            it.status == LogStatus.COMPLETED && it.dateKey in startKey..endKey
        }

        val totalScore = completedInRange.sumOf { scoreForLog(it, tasksById) }
        val preValues = completedInRange.map { log ->
            (log.preTensionScore ?: tasksById[log.taskId]?.resistanceScore ?: 5).coerceIn(1, 10)
        }
        val postValues = completedInRange.mapIndexed { idx, log ->
            (log.postDifficultyScore ?: preValues[idx]).coerceIn(1, 10)
        }

        return PeriodSummary(
            period = period,
            totalScore = totalScore,
            periodTarget = dailyTarget * period.targetDays,
            dailyAverageScore = totalScore.toDouble() / divisorDays.toDouble(),
            completedCount = completedInRange.size,
            avgPreTension = if (preValues.isNotEmpty()) preValues.average() else null,
            avgPostDifficulty = if (postValues.isNotEmpty()) postValues.average() else null
        )
    }

    fun calculateWeeklyRows(
        allLogs: List<TaskLogEntity>,
        tasksById: Map<Long, TaskEntity>,
        dailyTarget: Int,
        today: LocalDate = LocalDate.now(),
        weekOffset: Int = 0
    ): List<DailyPerformanceRow> {
        val monday = weekMonday(today, weekOffset)
        val logsByDate = allLogs
            .filter { it.status == LogStatus.COMPLETED }
            .groupBy { it.dateKey }

        return (0..6).map { dayIndex ->
            val date = monday.plusDays(dayIndex.toLong())
            val key = date.format(keyFormatter)
            val dayLogs = logsByDate[key].orEmpty()
            val preList = dayLogs.map { log ->
                (log.preTensionScore ?: tasksById[log.taskId]?.resistanceScore ?: 5).coerceIn(1, 10)
            }
            val postList = dayLogs.mapIndexed { idx, log ->
                (log.postDifficultyScore ?: preList[idx]).coerceIn(1, 10)
            }

            DailyPerformanceRow(
                dateKey = key,
                dayShortTr = dayNamesTr[dayIndex],
                completedCount = dayLogs.size,
                avgPre = if (preList.isNotEmpty()) preList.average() else null,
                avgPost = if (postList.isNotEmpty()) postList.average() else null,
                totalScore = dayLogs.sumOf { scoreForLog(it, tasksById) },
                dailyTarget = dailyTarget
            )
        }
    }

    fun weekRangeLabel(
        today: LocalDate = LocalDate.now(),
        weekOffset: Int = 0
    ): String {
        val monday = weekMonday(today, weekOffset)
        val sunday = monday.plusDays(6)
        val shortFmt = DateTimeFormatter.ofPattern("dd.MM")
        return "${monday.format(shortFmt)} – ${sunday.format(shortFmt)}"
    }

    private fun weekMonday(today: LocalDate, weekOffset: Int): LocalDate {
        return today
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            .plusWeeks(weekOffset.toLong())
    }
}
