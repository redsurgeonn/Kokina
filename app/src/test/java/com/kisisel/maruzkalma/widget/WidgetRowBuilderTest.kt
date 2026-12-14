package com.kisisel.maruzkalma.widget

import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.data.local.entity.TaskLogEntity
import com.kisisel.maruzkalma.domain.model.LogStatus
import com.kisisel.maruzkalma.domain.model.TaskType
import com.kisisel.maruzkalma.domain.sync.FriendshipRecord
import com.kisisel.maruzkalma.domain.sync.SharedCompletionMatcher
import com.kisisel.maruzkalma.domain.sync.SharedCompletionRecord
import com.kisisel.maruzkalma.domain.sync.SharedItemRecord
import com.kisisel.maruzkalma.domain.sync.SocialCacheState
import com.kisisel.maruzkalma.domain.sync.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetRowBuilderTest {

    private val myId = "user-me"
    private val partnerId = "user-partner"

    private fun sampleSocialState(): SocialCacheState {
        return SocialCacheState(
            profilesById = mapOf(
                partnerId to UserProfile(id = partnerId, displayName = "Deniz")
            ),
            friendships = listOf(
                FriendshipRecord(
                    id = "f1",
                    requesterId = myId,
                    addresseeId = partnerId,
                    status = "accepted"
                )
            ),
            sharedItems = listOf(
                SharedItemRecord(
                    id = "st-1",
                    ownerId = myId,
                    partnerId = partnerId,
                    friendshipId = "f1",
                    title = "Ortak Görev",
                    itemType = SharedCompletionMatcher.ITEM_TYPE_TASK
                ),
                SharedItemRecord(
                    id = "sr-1",
                    ownerId = partnerId,
                    partnerId = myId,
                    friendshipId = "f1",
                    title = "Ortak Rutin",
                    itemType = SharedCompletionMatcher.ITEM_TYPE_ROUTINE
                ),
                SharedItemRecord(
                    id = "st-archived",
                    ownerId = myId,
                    partnerId = partnerId,
                    friendshipId = "f1",
                    title = "Arşivli Ortak",
                    itemType = SharedCompletionMatcher.ITEM_TYPE_TASK,
                    isArchived = true
                )
            ),
            sharedCompletions = listOf(
                // Partner ortak görevi tamamlamış (canlı Kokina)
                SharedCompletionRecord(
                    id = "c1",
                    itemId = "st-1",
                    userId = partnerId,
                    completionDate = SharedCompletionMatcher.TASK_SENTINEL_DATE,
                    status = SharedCompletionMatcher.STATUS_DONE
                ),
                // Ben ortak görevi dün tamamlamışım (bugün 2026-12-15 görünmemeli)
                SharedCompletionRecord(
                    id = "c2",
                    itemId = "st-1",
                    userId = myId,
                    completionDate = SharedCompletionMatcher.TASK_SENTINEL_DATE,
                    status = SharedCompletionMatcher.STATUS_DONE,
                    loggedDateKey = "2026-12-14"
                ),
                // Ortak rutin dün tamamlanmış (bugün 2026-12-15 sıfırlanmalı)
                SharedCompletionRecord(
                    id = "c3",
                    itemId = "sr-1",
                    userId = myId,
                    completionDate = "2026-12-14",
                    status = SharedCompletionMatcher.STATUS_DONE,
                    loggedDateKey = "2026-12-14"
                ),
                // Partner ortak rutini bugün pas geçmiş (done değil -> soluk Kokina)
                SharedCompletionRecord(
                    id = "c4",
                    itemId = "sr-1",
                    userId = partnerId,
                    completionDate = "2026-12-15",
                    status = SharedCompletionMatcher.STATUS_SKIPPED,
                    loggedDateKey = "2026-12-15"
                )
            )
        )
    }

    @Test
    fun mergesPersonalAndSharedByTypeWithDayRolloverAndPartnerState() {
        val personalTask = TaskEntity(
            id = 10L,
            title = "Kişisel Görev",
            type = TaskType.ONE_TIME,
            resistanceScore = 5,
            createdAt = 1000L,
            updatedAt = 1000L
        )
        val personalRoutine = TaskEntity(
            id = 20L,
            title = "Kişisel Rutin",
            type = TaskType.DAILY_ROUTINE,
            resistanceScore = 3,
            createdAt = 1000L,
            updatedAt = 1000L
        )
        val todayLogs = listOf(
            TaskLogEntity(
                taskId = 20L,
                taskTitleSnapshot = "Kişisel Rutin",
                taskTypeSnapshot = TaskType.DAILY_ROUTINE,
                dateKey = "2026-12-15",
                status = LogStatus.COMPLETED,
                preTensionScore = 3,
                postDifficultyScore = 3,
                loggedAt = 2000L
            )
        )
        val social = sampleSocialState()

        // 1. Aynı gün (2026-12-14): ortak görev bugün tamamlandığı için listede görünür + partner canlıdır
        val tasksDay1 = WidgetRowBuilder.buildRows(
            taskType = TaskType.ONE_TIME,
            activeTasks = listOf(personalTask),
            todayLogs = emptyList(),
            socialState = social,
            myUserId = myId,
            isSignedIn = true,
            todayKey = "2026-12-14"
        )
        assertEquals(2, tasksDay1.size)
        assertTrue(tasksDay1[0].isShared)
        assertEquals("Ortak Görev", tasksDay1[0].title)
        assertTrue(tasksDay1[0].isCompleted)
        assertTrue(tasksDay1[0].partnerCompleted)
        assertFalse(tasksDay1[1].isShared)
        assertEquals("Kişisel Görev", tasksDay1[1].title)

        // 2. Ertesi gün (2026-12-15): dün tamamlanan ortak görev gizlenir; ortak rutin ise sıfırlanır
        val tasksDay2 = WidgetRowBuilder.buildRows(
            taskType = TaskType.ONE_TIME,
            activeTasks = listOf(personalTask),
            todayLogs = emptyList(),
            socialState = social,
            myUserId = myId,
            isSignedIn = true,
            todayKey = "2026-12-15"
        )
        assertEquals(1, tasksDay2.size)
        assertEquals("Kişisel Görev", tasksDay2[0].title)

        val routinesDay2 = WidgetRowBuilder.buildRows(
            taskType = TaskType.DAILY_ROUTINE,
            activeTasks = listOf(personalRoutine),
            todayLogs = todayLogs,
            socialState = social,
            myUserId = myId,
            isSignedIn = true,
            todayKey = "2026-12-15"
        )
        assertEquals(2, routinesDay2.size)
        assertTrue(routinesDay2[0].isShared)
        assertEquals("Ortak Rutin", routinesDay2[0].title)
        assertFalse(routinesDay2[0].isHandled) // gün değişiminde sıfırlandı
        assertFalse(routinesDay2[0].partnerCompleted) // partner pas geçtiği için soluk
        assertFalse(routinesDay2[1].isShared)
        assertTrue(routinesDay2[1].isCompleted)
    }

    @Test
    fun excludesSharedItemsWhenSignedOut() {
        val personalTask = TaskEntity(
            id = 10L,
            title = "Kişisel Görev",
            type = TaskType.ONE_TIME,
            resistanceScore = 5,
            createdAt = 1000L,
            updatedAt = 1000L
        )
        val rows = WidgetRowBuilder.buildRows(
            taskType = TaskType.ONE_TIME,
            activeTasks = listOf(personalTask),
            todayLogs = emptyList(),
            socialState = sampleSocialState(),
            myUserId = myId,
            isSignedIn = false,
            todayKey = "2026-12-14"
        )
        assertEquals(1, rows.size)
        assertFalse(rows[0].isShared)
    }
}
