package com.kisisel.maruzkalma.domain.habit

import com.kisisel.maruzkalma.data.local.entity.TaskLogEntity
import com.kisisel.maruzkalma.domain.model.LogStatus
import com.kisisel.maruzkalma.domain.model.TaskType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class HabitGraduationEvaluatorTest {

    private val today = LocalDate.of(2026, 12, 7)

    private fun buildLogs(
        daysAgoAndScores: List<Pair<Long, Int>>
    ): List<TaskLogEntity> {
        return daysAgoAndScores.mapIndexed { idx, (daysAgo, postScore) ->
            val dateKey = today.minusDays(daysAgo).toString()
            TaskLogEntity(
                id = idx.toLong() + 1L,
                taskId = 10L,
                taskTitleSnapshot = "Test Rutin",
                taskTypeSnapshot = TaskType.DAILY_ROUTINE,
                dateKey = dateKey,
                status = LogStatus.COMPLETED,
                preTensionScore = 7,
                postDifficultyScore = postScore,
                loggedAt = idx.toLong() * 1000L
            )
        }
    }

    @Test
    fun `study curve with 5 to 7 difficulty does not graduate`() {
        val entries = (0 until 16).map { i ->
            val daysAgo = (30 - i * 2).toLong()
            val score = if (i % 2 == 0) 5 else 7
            daysAgo to score
        }
        val status = HabitGraduationEvaluator.evaluate(
            logs = buildLogs(entries),
            fallbackResistance = 7,
            today = today
        )

        assertEquals(16, status.completedDaysCount)
        assertTrue(status.daysSinceFirstCompletion >= 21)
        assertFalse(status.isAutoGraduated)
        assertTrue(status.shouldAskDifficulty(HabitTrackingMode.AUTO))
    }

    @Test
    fun `sport routine with spike of 6 or more in last 7 does not graduate even when average is under 4`() {
        // İlk 7 gün 4, son 7 gün: [3, 3, 3, 3, 3, 3, 6] -> ort = 3.43 <= 4.0 ama 6 sıçraması var
        val earlier = (0 until 7).map { i -> (28 - i * 2).toLong() to 4 }
        val recent = listOf(12L to 3, 10L to 3, 8L to 3, 6L to 3, 4L to 3, 2L to 3, 0L to 6)

        val status = HabitGraduationEvaluator.evaluate(
            logs = buildLogs(earlier + recent),
            fallbackResistance = 6,
            today = today
        )

        assertEquals(14, status.completedDaysCount)
        assertTrue(status.daysSinceFirstCompletion >= 21)
        assertTrue((status.recent7Average ?: 9.0) <= 4.0)
        assertTrue(status.hasRecentSpike)
        assertFalse(status.isAutoGraduated)
        assertTrue(status.shouldAskDifficulty(HabitTrackingMode.AUTO))
    }

    @Test
    fun `routine with 14 days 21 calendar span and stable average at or below 4 graduates`() {
        val earlier = (0 until 7).map { i -> (25 - i * 2).toLong() to 5 }
        val recent = listOf(10L to 4, 8L to 4, 6L to 3, 4L to 4, 3L to 3, 1L to 4, 0L to 3)

        val status = HabitGraduationEvaluator.evaluate(
            logs = buildLogs(earlier + recent),
            fallbackResistance = 6,
            today = today
        )

        assertEquals(14, status.completedDaysCount)
        assertEquals(25, status.daysSinceFirstCompletion)
        assertFalse(status.hasRecentSpike)
        assertTrue((status.recent7Average ?: 9.0) <= 4.0)
        assertTrue(status.isAutoGraduated)
        assertFalse(status.shouldAskDifficulty(HabitTrackingMode.AUTO))
        assertTrue(status.shouldAskDifficulty(HabitTrackingMode.ALWAYS_ASK))
        assertFalse(status.shouldAskDifficulty(HabitTrackingMode.OFF))
        assertEquals(4, status.settledDifficultyScore)
    }

    @Test
    fun `14 consecutive days under 21 calendar days span does not graduate yet`() {
        val entries = (13 downTo 0).map { daysAgo -> daysAgo.toLong() to 2 }
        val status = HabitGraduationEvaluator.evaluate(
            logs = buildLogs(entries),
            fallbackResistance = 5,
            today = today
        )

        assertEquals(14, status.completedDaysCount)
        assertEquals(13, status.daysSinceFirstCompletion)
        assertFalse(status.isAutoGraduated)
    }
}
