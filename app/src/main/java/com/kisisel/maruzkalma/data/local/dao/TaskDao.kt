package com.kisisel.maruzkalma.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.domain.model.TaskType
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskDao {
    @Query(
        """
        SELECT * FROM tasks
        WHERE isArchived = 0
        ORDER BY isWeeklyFocus DESC, resistanceScore ASC, createdAt ASC
        """
    )
    fun observeActiveTasks(): Flow<List<TaskEntity>>

    @Query(
        """
        SELECT * FROM tasks
        WHERE isArchived = 0 AND isWeeklyFocus = 1
        LIMIT 1
        """
    )
    fun observeWeeklyFocusTask(): Flow<TaskEntity?>

    @Query("SELECT * FROM tasks WHERE id = :taskId LIMIT 1")
    suspend fun getTaskById(taskId: Long): TaskEntity?

    @Upsert
    suspend fun upsert(task: TaskEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(tasks: List<TaskEntity>)

    @Query("UPDATE tasks SET isWeeklyFocus = 0, updatedAt = :updatedAt WHERE isWeeklyFocus = 1")
    suspend fun clearAllWeeklyFocus(updatedAt: Long)

    @Query("UPDATE tasks SET isWeeklyFocus = 1, updatedAt = :updatedAt WHERE id = :taskId")
    suspend fun markAsWeeklyFocus(taskId: Long, updatedAt: Long)

    @Transaction
    suspend fun setWeeklyFocus(taskId: Long, updatedAt: Long) {
        clearAllWeeklyFocus(updatedAt)
        markAsWeeklyFocus(taskId, updatedAt)
    }

    @Query("UPDATE tasks SET isArchived = 1, isWeeklyFocus = 0, updatedAt = :updatedAt WHERE id = :taskId")
    suspend fun archiveTask(taskId: Long, updatedAt: Long)

    @Query("UPDATE tasks SET updatedAt = :updatedAt WHERE id = :taskId")
    suspend fun touchUpdatedAt(taskId: Long, updatedAt: Long): Int

    @Query(
        """
        UPDATE tasks
        SET isArchived = 1, isWeeklyFocus = 0, updatedAt = :updatedAt
        WHERE type = 'ONE_TIME'
          AND isArchived = 0
          AND id IN (
              SELECT DISTINCT taskId
              FROM task_logs
              WHERE status = 'COMPLETED' AND dateKey < :currentDateKey
          )
        """
    )
    suspend fun archiveCompletedOneTimeTasksBeforeDate(
        currentDateKey: String,
        updatedAt: Long
    ): Int

    @Query(
        """
        UPDATE tasks
        SET isArchived = 1, isWeeklyFocus = 0, updatedAt = :updatedAt
        WHERE type = 'ONE_TIME'
          AND isArchived = 0
          AND id IN (
              SELECT DISTINCT taskId
              FROM task_logs
              WHERE status = 'COMPLETED' AND dateKey <= :dateKey
          )
        """
    )
    suspend fun archiveCompletedOneTimeTasksOnOrBeforeDate(
        dateKey: String,
        updatedAt: Long
    ): Int

    @Query("SELECT * FROM tasks ORDER BY id ASC")
    suspend fun getAllOnce(): List<TaskEntity>

    @Query("SELECT * FROM tasks ORDER BY isWeeklyFocus DESC, resistanceScore ASC, createdAt ASC")
    fun observeAllTasks(): Flow<List<TaskEntity>>

    @Query(
        """
        SELECT * FROM tasks
        WHERE isArchived = 0 AND type = :type
        ORDER BY isWeeklyFocus DESC, resistanceScore ASC, createdAt ASC
        """
    )
    suspend fun getActiveTasksByTypeOnce(type: TaskType): List<TaskEntity>

    /** Yalnızca BackupManager.import transaction içinde kullanılmalıdır. */
    @Query("DELETE FROM tasks")
    suspend fun deleteAllForRestore()
}
