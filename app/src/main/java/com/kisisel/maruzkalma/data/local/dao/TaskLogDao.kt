package com.kisisel.maruzkalma.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.kisisel.maruzkalma.data.local.entity.TaskLogEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskLogDao {
    @Query(
        """
        SELECT * FROM task_logs
        WHERE dateKey = :dateKey
        ORDER BY loggedAt DESC
        """
    )
    fun observeLogsForDate(dateKey: String): Flow<List<TaskLogEntity>>

    @Query(
        """
        SELECT preTensionScore FROM task_logs
        WHERE taskId = :taskId
          AND status = 'COMPLETED'
          AND preTensionScore IS NOT NULL
        ORDER BY loggedAt DESC
        LIMIT :limit
        """
    )
    fun observeRecentCompletedPreScores(
        taskId: Long,
        limit: Int = 5
    ): Flow<List<Int>>

    @Query(
        """
        SELECT * FROM task_logs
        WHERE dateKey >= :startDateKey
        ORDER BY dateKey DESC, loggedAt DESC
        """
    )
    suspend fun getLogsSinceDate(startDateKey: String): List<TaskLogEntity>

    @Insert
    suspend fun insert(log: TaskLogEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(logs: List<TaskLogEntity>)

    @Query("SELECT * FROM task_logs ORDER BY id ASC")
    suspend fun getAllOnce(): List<TaskLogEntity>

    @Query("SELECT * FROM task_logs ORDER BY dateKey DESC, loggedAt DESC")
    fun observeAllLogs(): Flow<List<TaskLogEntity>>

    @Query("SELECT * FROM task_logs WHERE dateKey = :dateKey ORDER BY loggedAt DESC")
    suspend fun getLogsForDateOnce(dateKey: String): List<TaskLogEntity>

    @Query(
        """
        SELECT * FROM task_logs
        WHERE taskId = :taskId
          AND status = 'COMPLETED'
        ORDER BY dateKey ASC, loggedAt ASC
        """
    )
    suspend fun getCompletedLogsForTaskOnce(taskId: Long): List<TaskLogEntity>

    @Query(
        """
        UPDATE task_logs
        SET postDifficultyScore = :postDifficultyScore,
            loggedAt = :loggedAt
        WHERE id = :logId
        """
    )
    suspend fun updatePostDifficultyById(
        logId: Long,
        postDifficultyScore: Int,
        loggedAt: Long = System.currentTimeMillis()
    ): Int

    @Query(
        """
        DELETE FROM task_logs
        WHERE taskId = :taskId
          AND dateKey = :dateKey
          AND status = 'COMPLETED'
        """
    )
    suspend fun deleteCompletedLogsForTaskOnDate(taskId: Long, dateKey: String): Int

    /** Yalnızca BackupManager.import transaction içinde kullanılmalıdır. */
    @Query("DELETE FROM task_logs")
    suspend fun deleteAllForRestore()
}
