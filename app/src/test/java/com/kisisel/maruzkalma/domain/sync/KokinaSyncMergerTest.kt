package com.kisisel.maruzkalma.domain.sync

import com.kisisel.maruzkalma.data.backup.BackupTaskDto
import com.kisisel.maruzkalma.data.backup.BackupTaskLogDto
import com.kisisel.maruzkalma.domain.evaluation.PendingEvaluationItem
import com.kisisel.maruzkalma.domain.model.LogStatus
import com.kisisel.maruzkalma.domain.model.TaskType
import com.kisisel.maruzkalma.domain.model.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KokinaSyncMergerTest {

    private fun task(
        id: Long,
        title: String,
        updatedAt: Long,
        resistance: Int = 5
    ) = BackupTaskDto(
        id = id,
        title = title,
        type = TaskType.DAILY_ROUTINE,
        resistanceScore = resistance,
        createdAt = 1_000L,
        updatedAt = updatedAt
    )

    private fun log(
        id: Long,
        taskId: Long,
        dateKey: String,
        loggedAt: Long,
        post: Int?
    ) = BackupTaskLogDto(
        id = id,
        taskId = taskId,
        taskTitleSnapshot = "Rutin",
        taskTypeSnapshot = TaskType.DAILY_ROUTINE,
        dateKey = dateKey,
        status = LogStatus.COMPLETED,
        preTensionScore = 7,
        postDifficultyScore = post,
        loggedAt = loggedAt
    )

    @Test
    fun `conflicting task edits resolve by last write wins`() {
        val local = KokinaSyncPayload(
            tasks = listOf(task(id = 1L, title = "Eski Başlık", updatedAt = 10_000L)),
            itemUpdatedAtMillis = mapOf(KokinaSyncMerger.taskKey(1L) to 10_000L)
        )
        val remote = KokinaSyncPayload(
            tasks = listOf(task(id = 1L, title = "Yeni Windows Başlığı", updatedAt = 20_000L)),
            itemUpdatedAtMillis = mapOf(KokinaSyncMerger.taskKey(1L) to 20_000L)
        )

        val merged = KokinaSyncMerger.merge(local, remote, nowMillis = 30_000L)
        assertEquals(1, merged.tasks.size)
        assertEquals("Yeni Windows Başlığı", merged.tasks.first().title)
    }

    @Test
    fun `tombstone deletion wins over older task version and drops orphan logs`() {
        val local = KokinaSyncPayload(
            tasks = listOf(task(id = 2L, title = "Silinecek Görev", updatedAt = 15_000L)),
            taskLogs = listOf(log(id = 1L, taskId = 2L, dateKey = "2026-12-08", loggedAt = 15_000L, post = 4))
        )
        val remote = KokinaSyncPayload(
            tasks = emptyList(),
            deletedTaskIds = mapOf("2" to 25_000L)
        )

        val merged = KokinaSyncMerger.merge(local, remote, nowMillis = 30_000L)
        assertTrue(merged.tasks.isEmpty())
        assertTrue(merged.taskLogs.isEmpty())
        assertEquals(25_000L, merged.deletedTaskIds["2"])
    }

    @Test
    fun `logs merge conflict free by taskId and dateKey keeping latest postDifficulty`() {
        val t = task(id = 5L, title = "Spor", updatedAt = 5_000L)
        val local = KokinaSyncPayload(
            tasks = listOf(t),
            taskLogs = listOf(
                log(id = 1L, taskId = 5L, dateKey = "2026-12-07", loggedAt = 10_000L, post = 5),
                log(id = 2L, taskId = 5L, dateKey = "2026-12-08", loggedAt = 20_000L, post = 7)
            ),
            preferences = KokinaSyncPreferencesDto(themeMode = ThemeMode.DARK, updatedAtMillis = 10_000L)
        )
        val remote = KokinaSyncPayload(
            tasks = listOf(t),
            taskLogs = listOf(
                log(id = 10L, taskId = 5L, dateKey = "2026-12-08", loggedAt = 25_000L, post = 3),
                log(id = 11L, taskId = 5L, dateKey = "2026-12-06", loggedAt = 8_000L, post = 6)
            ),
            preferences = KokinaSyncPreferencesDto(themeMode = ThemeMode.LIGHT, updatedAtMillis = 25_000L)
        )

        val merged = KokinaSyncMerger.merge(local, remote, nowMillis = 40_000L)
        assertEquals(3, merged.taskLogs.size)
        val dec8Log = merged.taskLogs.first { it.dateKey == "2026-12-08" }
        assertEquals(3, dec8Log.postDifficultyScore)
        assertEquals(ThemeMode.LIGHT, merged.preferences.themeMode)
    }

    @Test
    fun `scored postDifficulty is not reverted to null by newer or incomplete snapshot`() {
        val t = task(id = 7L, title = "Maruz Kalma", updatedAt = 10_000L)
        val local = KokinaSyncPayload(
            tasks = listOf(t),
            taskLogs = listOf(log(id = 1L, taskId = 7L, dateKey = "2026-12-09", loggedAt = 15_000L, post = 4))
        )
        val remote = KokinaSyncPayload(
            tasks = listOf(t),
            taskLogs = listOf(log(id = 2L, taskId = 7L, dateKey = "2026-12-09", loggedAt = 25_000L, post = null)),
            pendingEvaluations = listOf(
                PendingEvaluationItem(taskId = 7L, completedAtMillis = 25_000L, preResistanceSnapshot = 7, dateKey = "2026-12-09")
            )
        )

        val merged = KokinaSyncMerger.merge(local, remote, nowMillis = 30_000L)
        assertEquals(1, merged.taskLogs.size)
        assertEquals(4, merged.taskLogs.first().postDifficultyScore)
        assertTrue(merged.pendingEvaluations.isEmpty())
    }

    @Test
    fun `remote completed log without postDifficulty synthesizes pending evaluation`() {
        val t = task(id = 8L, title = "Telefon Aç", updatedAt = 10_000L, resistance = 6)
        val local = KokinaSyncPayload(tasks = listOf(t))
        val remote = KokinaSyncPayload(
            tasks = listOf(t),
            taskLogs = listOf(log(id = 3L, taskId = 8L, dateKey = "2026-12-09", loggedAt = 20_000L, post = null))
        )

        val merged = KokinaSyncMerger.merge(local, remote, nowMillis = 25_000L)
        assertEquals(1, merged.pendingEvaluations.size)
        val pending = merged.pendingEvaluations.first()
        assertEquals(8L, pending.taskId)
        assertEquals("2026-12-09", pending.dateKey)
        assertEquals(7, pending.preResistanceSnapshot)
        assertEquals(20_000L, pending.completedAtMillis)
    }

    @Test
    fun `evaluated item strips stale pendingEvaluations via evalKey echo protection`() {
        val t = task(id = 9L, title = "Sunum", updatedAt = 10_000L)
        val local = KokinaSyncPayload(
            tasks = listOf(t),
            taskLogs = listOf(log(id = 4L, taskId = 9L, dateKey = "2026-12-09", loggedAt = 30_000L, post = 5)),
            itemUpdatedAtMillis = mapOf(KokinaSyncMerger.evalKey(9L, "2026-12-09") to 30_000L)
        )
        val remote = KokinaSyncPayload(
            tasks = listOf(t),
            taskLogs = listOf(log(id = 5L, taskId = 9L, dateKey = "2026-12-09", loggedAt = 20_000L, post = null)),
            pendingEvaluations = listOf(
                PendingEvaluationItem(taskId = 9L, completedAtMillis = 20_000L, preResistanceSnapshot = 7, dateKey = "2026-12-09")
            )
        )

        val merged = KokinaSyncMerger.merge(local, remote, nowMillis = 35_000L)
        assertEquals(5, merged.taskLogs.first().postDifficultyScore)
        assertTrue(merged.pendingEvaluations.isEmpty())
    }
}
