package com.kisisel.maruzkalma.domain.evaluation

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class PendingEvaluationItem(
    val taskId: Long,
    val completedAtMillis: Long,
    val preResistanceSnapshot: Int,
    val dateKey: String = ""
)

object PendingEvaluationQueue {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun enqueue(
        current: List<PendingEvaluationItem>,
        item: PendingEvaluationItem
    ): List<PendingEvaluationItem> {
        val filtered = current.filterNot {
            it.taskId == item.taskId && it.dateKey == item.dateKey
        }
        return filtered + item
    }

    fun removeByTaskId(
        current: List<PendingEvaluationItem>,
        taskId: Long,
        dateKey: String? = null
    ): List<PendingEvaluationItem> {
        return current.filterNot { item ->
            item.taskId == taskId && (dateKey == null || item.dateKey == dateKey)
        }
    }

    fun dequeueHead(
        current: List<PendingEvaluationItem>
    ): Pair<PendingEvaluationItem?, List<PendingEvaluationItem>> {
        val head = current.firstOrNull() ?: return null to emptyList()
        return head to current.drop(1)
    }

    fun encode(items: List<PendingEvaluationItem>): String {
        return json.encodeToString(items)
    }

    fun decode(rawJson: String?): List<PendingEvaluationItem> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<PendingEvaluationItem>>(rawJson)
        }.getOrDefault(emptyList())
    }
}
