package com.kisisel.maruzkalma.domain.sync

import com.kisisel.maruzkalma.data.backup.BackupTaskDto
import com.kisisel.maruzkalma.data.backup.BackupTaskLogDto
import com.kisisel.maruzkalma.domain.evaluation.PendingEvaluationItem
import com.kisisel.maruzkalma.domain.model.LogStatus
import kotlin.math.max

object KokinaSyncMerger {

    fun taskKey(taskId: Long): String = "task:$taskId"
    fun logKey(taskId: Long, dateKey: String): String = "log:$taskId:$dateKey"
    fun evalKey(taskId: Long, dateKey: String): String = "eval:$taskId:$dateKey"

    fun merge(
        local: KokinaSyncPayload,
        remote: KokinaSyncPayload,
        nowMillis: Long = System.currentTimeMillis()
    ): KokinaSyncPayload {
        // 1. Tombstone (silinen görevler) haritası birleşimi
        val mergedDeleted = LinkedHashMap<String, Long>()
        (local.deletedTaskIds.keys + remote.deletedTaskIds.keys).forEach { idKey ->
            val l = local.deletedTaskIds[idKey] ?: 0L
            val r = remote.deletedTaskIds[idKey] ?: 0L
            mergedDeleted[idKey] = max(l, r)
        }

        // 2. Öğe bazlı updatedAtMillis haritası birleşimi
        val mergedUpdatedAt = LinkedHashMap<String, Long>()
        (local.itemUpdatedAtMillis.keys + remote.itemUpdatedAtMillis.keys).forEach { k ->
            mergedUpdatedAt[k] = max(
                local.itemUpdatedAtMillis[k] ?: 0L,
                remote.itemUpdatedAtMillis[k] ?: 0L
            )
        }

        // 3. Görevler: Last-Write-Wins + tombstone silme önceliği
        val localTasksById = local.tasks.associateBy { it.id }
        val remoteTasksById = remote.tasks.associateBy { it.id }
        val allTaskIds = (localTasksById.keys + remoteTasksById.keys).sorted()

        val mergedTasks = mutableListOf<BackupTaskDto>()
        allTaskIds.forEach { id ->
            val lTask = localTasksById[id]
            val rTask = remoteTasksById[id]
            val key = taskKey(id)

            val lTs = max(lTask?.updatedAt ?: 0L, local.itemUpdatedAtMillis[key] ?: 0L)
            val rTs = max(rTask?.updatedAt ?: 0L, remote.itemUpdatedAtMillis[key] ?: 0L)

            val (winner, winnerTs) = when {
                lTask != null && rTask == null -> lTask to lTs
                rTask != null && lTask == null -> rTask to rTs
                lTask != null && rTask != null -> {
                    if (rTs > lTs) rTask to rTs else lTask to lTs
                }
                else -> return@forEach
            }

            val deletedTs = mergedDeleted[id.toString()]
            if (deletedTs != null && deletedTs >= winnerTs) {
                return@forEach
            }

            mergedTasks += winner
            mergedUpdatedAt[key] = max(mergedUpdatedAt[key] ?: 0L, winnerTs)
        }

        val survivingTaskIds = mergedTasks.mapTo(HashSet(mergedTasks.size)) { it.id }

        // 4. TaskLog kayıtları: (taskId, dateKey) çakışmasız birleşimi
        val localLogsByPair = local.taskLogs
            .filter { it.taskId in survivingTaskIds }
            .groupBy { it.taskId to it.dateKey }
            .mapValues { (_, list) -> list.maxBy { it.loggedAt } }

        val remoteLogsByPair = remote.taskLogs
            .filter { it.taskId in survivingTaskIds }
            .groupBy { it.taskId to it.dateKey }
            .mapValues { (_, list) -> list.maxBy { it.loggedAt } }

        val allLogPairs = (localLogsByPair.keys + remoteLogsByPair.keys)
            .sortedWith(compareBy<Pair<Long, String>>({ it.second }, { it.first }))

        val mergedLogs = allLogPairs.mapNotNull { pair ->
            val lLog = localLogsByPair[pair]
            val rLog = remoteLogsByPair[pair]
            val lKey = logKey(pair.first, pair.second)
            val lMetaTs = local.itemUpdatedAtMillis[lKey] ?: 0L
            val rMetaTs = remote.itemUpdatedAtMillis[lKey] ?: 0L

            when {
                lLog != null && rLog == null -> lLog
                rLog != null && lLog == null -> rLog
                lLog != null && rLog != null -> pickWinningLog(lLog, rLog, lMetaTs, rMetaTs)
                else -> null
            }
        }

        mergedLogs.forEach { log ->
            val lKey = logKey(log.taskId, log.dateKey)
            mergedUpdatedAt[lKey] = max(mergedUpdatedAt[lKey] ?: 0L, log.loggedAt)
            if (log.status == LogStatus.COMPLETED && log.postDifficultyScore != null) {
                val eKey = evalKey(log.taskId, log.dateKey)
                mergedUpdatedAt[eKey] = max(
                    mergedUpdatedAt[eKey] ?: 0L,
                    mergedUpdatedAt[lKey] ?: log.loggedAt
                )
            }
        }

        // 5. Tercihler: Last-Write-Wins
        val mergedPrefs = if (remote.preferences.updatedAtMillis > local.preferences.updatedAtMillis) {
            remote.preferences
        } else {
            local.preferences
        }

        // 6. Pending evaluations: veriye dayalı sentez + yankı korumalı FIFO birleşimi
        val survivingTasksById = mergedTasks.associateBy { it.id }
        val mergedLogsByPair = mergedLogs.associateBy { it.taskId to it.dateKey }
        val synthesizedPending = mergedLogs.mapNotNull { log ->
            if (log.status != LogStatus.COMPLETED || log.postDifficultyScore != null) {
                return@mapNotNull null
            }
            val task = survivingTasksById[log.taskId] ?: return@mapNotNull null
            if (task.isArchived) return@mapNotNull null
            val eTs = mergedUpdatedAt[evalKey(log.taskId, log.dateKey)] ?: 0L
            if (eTs >= log.loggedAt) return@mapNotNull null
            PendingEvaluationItem(
                taskId = log.taskId,
                completedAtMillis = log.loggedAt,
                preResistanceSnapshot = (log.preTensionScore ?: task.resistanceScore).coerceIn(1, 10),
                dateKey = log.dateKey
            )
        }

        val mergedPending = (local.pendingEvaluations + remote.pendingEvaluations + synthesizedPending)
            .filter { item ->
                val task = survivingTasksById[item.taskId]
                if (task == null || task.isArchived) return@filter false
                val eTs = mergedUpdatedAt[evalKey(item.taskId, item.dateKey)] ?: 0L
                if (eTs >= item.completedAtMillis) return@filter false
                val matchingLog = mergedLogsByPair[item.taskId to item.dateKey]
                val alreadyResolved = matchingLog != null && (
                    matchingLog.status == LogStatus.SKIPPED ||
                        (matchingLog.status == LogStatus.COMPLETED && matchingLog.postDifficultyScore != null)
                    )
                !alreadyResolved
            }
            .distinctBy { it.taskId to it.dateKey }
            .sortedBy { it.completedAtMillis }

        return KokinaSyncPayload(
            schemaVersion = max(local.schemaVersion, remote.schemaVersion).coerceAtLeast(1),
            exportedAtEpochMs = nowMillis,
            appVersionName = local.appVersionName,
            tasks = mergedTasks,
            taskLogs = mergedLogs,
            preferences = mergedPrefs,
            pendingEvaluations = mergedPending,
            itemUpdatedAtMillis = mergedUpdatedAt,
            deletedTaskIds = mergedDeleted
        )
    }

    private fun pickWinningLog(
        local: BackupTaskLogDto,
        remote: BackupTaskLogDto,
        localMetaTs: Long,
        remoteMetaTs: Long
    ): BackupTaskLogDto {
        if (local.status == LogStatus.COMPLETED && remote.status == LogStatus.COMPLETED) {
            if (local.postDifficultyScore != null && remote.postDifficultyScore == null) {
                return local
            }
            if (remote.postDifficultyScore != null && local.postDifficultyScore == null) {
                return remote
            }
        }

        val localEffective = max(local.loggedAt, localMetaTs)
        val remoteEffective = max(remote.loggedAt, remoteMetaTs)

        if (remoteEffective > localEffective) return remote
        if (localEffective > remoteEffective) return local

        // Eşit zaman damgasında COMPLETED kaydı ve değerlendirilmiş postDifficulty önceliklidir
        if (remote.status == LogStatus.COMPLETED && local.status != LogStatus.COMPLETED) {
            return remote
        }
        if (local.status == LogStatus.COMPLETED && remote.status != LogStatus.COMPLETED) {
            return local
        }
        if (remote.postDifficultyScore != null && local.postDifficultyScore == null) {
            return remote
        }
        return local
    }
}
