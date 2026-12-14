package com.kisisel.maruzkalma.widget

import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.data.local.entity.TaskLogEntity
import com.kisisel.maruzkalma.domain.model.LogStatus
import com.kisisel.maruzkalma.domain.model.TaskType
import com.kisisel.maruzkalma.domain.sync.SharedCompletionMatcher
import com.kisisel.maruzkalma.domain.sync.SocialCacheState

data class WidgetDisplayRow(
    val stableId: Long,
    val title: String,
    val isShared: Boolean,
    val isCompleted: Boolean,
    val isSkipped: Boolean,
    val partnerCompleted: Boolean,
    val taskId: Long? = null,
    val sharedItemId: String? = null,
    val sharedItemType: String? = null
) {
    val isHandled: Boolean get() = isCompleted || isSkipped
}

object WidgetRowBuilder {

    fun buildRows(
        taskType: TaskType,
        activeTasks: List<TaskEntity>,
        todayLogs: List<TaskLogEntity>,
        socialState: SocialCacheState,
        myUserId: String,
        isSignedIn: Boolean,
        todayKey: String
    ): List<WidgetDisplayRow> {
        val sharedItemType = if (taskType == TaskType.ONE_TIME) {
            SharedCompletionMatcher.ITEM_TYPE_TASK
        } else {
            SharedCompletionMatcher.ITEM_TYPE_ROUTINE
        }

        val sharedRows = if (isSignedIn && myUserId.isNotBlank()) {
            SharedCompletionMatcher.resolveItems(
                state = socialState,
                myUserId = myUserId,
                itemType = sharedItemType,
                localTodayKey = todayKey
            ).filter { resolved ->
                !resolved.myHandled ||
                    resolved.item.itemType == SharedCompletionMatcher.ITEM_TYPE_ROUTINE ||
                    resolved.myLoggedDateKey.isBlank() ||
                    resolved.myLoggedDateKey == todayKey
            }.map { resolved ->
                WidgetDisplayRow(
                    stableId = -(resolved.item.id.hashCode().toLong() and 0x7FFFFFFFL) - 1L,
                    title = resolved.item.title,
                    isShared = true,
                    isCompleted = resolved.myCompleted,
                    isSkipped = resolved.mySkipped,
                    partnerCompleted = resolved.partnerCompleted,
                    sharedItemId = resolved.item.id,
                    sharedItemType = resolved.item.itemType
                )
            }
        } else {
            emptyList()
        }

        val todayCompletedIds = todayLogs
            .filter { it.status == LogStatus.COMPLETED }
            .mapTo(HashSet()) { it.taskId }
        val todaySkippedIds = todayLogs
            .filter { it.status == LogStatus.SKIPPED }
            .mapTo(HashSet()) { it.taskId }

        val personalRows = activeTasks.map { task ->
            WidgetDisplayRow(
                stableId = task.id,
                title = task.title,
                isShared = false,
                isCompleted = task.id in todayCompletedIds,
                isSkipped = task.id in todaySkippedIds,
                partnerCompleted = false,
                taskId = task.id
            )
        }

        return sharedRows + personalRows
    }
}
