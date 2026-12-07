package com.kisisel.maruzkalma.domain.evaluation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingEvaluationQueueTest {

    @Test
    fun `enqueue and dequeue preserves strict FIFO order`() {
        val a = PendingEvaluationItem(taskId = 1L, completedAtMillis = 1000L, preResistanceSnapshot = 8, dateKey = "2026-12-07")
        val b = PendingEvaluationItem(taskId = 2L, completedAtMillis = 2000L, preResistanceSnapshot = 5, dateKey = "2026-12-07")
        val c = PendingEvaluationItem(taskId = 3L, completedAtMillis = 3000L, preResistanceSnapshot = 7, dateKey = "2026-12-07")

        var queue = emptyList<PendingEvaluationItem>()
        queue = PendingEvaluationQueue.enqueue(queue, a)
        queue = PendingEvaluationQueue.enqueue(queue, b)
        queue = PendingEvaluationQueue.enqueue(queue, c)

        val (first, afterFirst) = PendingEvaluationQueue.dequeueHead(queue)
        assertEquals(1L, first?.taskId)

        val (second, afterSecond) = PendingEvaluationQueue.dequeueHead(afterFirst)
        assertEquals(2L, second?.taskId)

        val (third, afterThird) = PendingEvaluationQueue.dequeueHead(afterSecond)
        assertEquals(3L, third?.taskId)
        assertTrue(afterThird.isEmpty())

        val (none, empty) = PendingEvaluationQueue.dequeueHead(afterThird)
        assertNull(none)
        assertTrue(empty.isEmpty())
    }

    @Test
    fun `uncheck removes matching task from queue without altering remaining FIFO order`() {
        val a = PendingEvaluationItem(taskId = 10L, completedAtMillis = 1000L, preResistanceSnapshot = 6, dateKey = "2026-12-07")
        val b = PendingEvaluationItem(taskId = 20L, completedAtMillis = 2000L, preResistanceSnapshot = 9, dateKey = "2026-12-07")
        val c = PendingEvaluationItem(taskId = 30L, completedAtMillis = 3000L, preResistanceSnapshot = 4, dateKey = "2026-12-07")

        val initial = listOf(a, b, c)
        val afterUncheck = PendingEvaluationQueue.removeByTaskId(initial, taskId = 20L, dateKey = "2026-12-07")

        assertEquals(listOf(10L, 30L), afterUncheck.map { it.taskId })
    }

    @Test
    fun `json encode and decode round trip handles valid and corrupt payloads`() {
        val items = listOf(
            PendingEvaluationItem(taskId = 4L, completedAtMillis = 5555L, preResistanceSnapshot = 7, dateKey = "2026-12-07")
        )
        val encoded = PendingEvaluationQueue.encode(items)
        val decoded = PendingEvaluationQueue.decode(encoded)

        assertEquals(items, decoded)
        assertTrue(PendingEvaluationQueue.decode("not-json").isEmpty())
        assertTrue(PendingEvaluationQueue.decode("").isEmpty())
    }
}
