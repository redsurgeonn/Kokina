package com.kisisel.maruzkalma.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SocialAndOtpLogicTest {

    @Test
    fun `signup response with direct access token authenticates immediately`() {
        val raw = """
            {
              "access_token": "jwt-abc",
              "refresh_token": "ref-xyz",
              "expires_in": 3600,
              "user": {
                "id": "user-1",
                "email": "ali@kokina.app",
                "user_metadata": { "display_name": "Ali" }
              }
            }
        """.trimIndent()

        val result = SupabaseAuthParser.parseSignUpResponse(raw, "ali@kokina.app", nowMillis = 10_000L)
        assertTrue(result is AuthSignUpResult.Authenticated)
        val session = (result as AuthSignUpResult.Authenticated).session
        assertEquals("jwt-abc", session.accessToken)
        assertEquals("ref-xyz", session.refreshToken)
        assertEquals("user-1", session.userId)
        assertEquals("Ali", session.displayName)
        assertEquals(10_000L + 3_600_000L, session.expiresAtMillis)
    }

    @Test
    fun `signup response without access token enters 6-digit OTP verification flow`() {
        val raw = """
            {
              "id": "user-2",
              "email": "ayse@kokina.app",
              "confirmation_sent_at": "2026-12-11T12:00:00Z",
              "identities": [{"id": "id-1"}]
            }
        """.trimIndent()

        val result = SupabaseAuthParser.parseSignUpResponse(raw, "ayse@kokina.app")
        assertTrue(result is AuthSignUpResult.PendingOtpVerification)
        assertEquals("ayse@kokina.app", (result as AuthSignUpResult.PendingOtpVerification).email)
    }

    @Test
    fun `verify response parses nested session object cleanly`() {
        val raw = """
            {
              "session": {
                "access_token": "jwt-verified",
                "refresh_token": "ref-verified",
                "expires_in": 1800
              },
              "user": {
                "id": "user-3",
                "email": "can@kokina.app"
              }
            }
        """.trimIndent()

        val session = SupabaseAuthParser.parseSession(raw, "can@kokina.app", nowMillis = 5_000L)
        assertEquals("jwt-verified", session.accessToken)
        assertEquals("user-3", session.userId)
        assertEquals(5_000L + 1_800_000L, session.expiresAtMillis)
    }

    @Test
    fun `friend code formatter normalizes and displays XXX-XXX`() {
        assertEquals("K7M-4P2", FriendCodeFormatter.formatDisplay("k7m4p2"))
        assertEquals("K7M-4P2", FriendCodeFormatter.formatDisplay(" k7m - 4p2 "))
        assertTrue(FriendCodeFormatter.isValid("k7m-4p2"))
        assertFalse(FriendCodeFormatter.isValid("k7m-4"))
        assertEquals("İ", FriendCodeFormatter.extractInitial("irem"))
    }

    @Test
    fun `shared completions match task sentinel date and daily routine local date independently`() {
        val me = "u-me"
        val partner = "u-partner"
        val state = SocialCacheState(
            profilesById = mapOf(
                partner to UserProfile(id = partner, displayName = "Deniz", friendCode = "AB1-CD2")
            ),
            friendships = listOf(
                FriendshipRecord(id = "f-1", requesterId = me, addresseeId = partner, status = "accepted")
            ),
            sharedItems = listOf(
                SharedItemRecord(
                    id = "item-task",
                    ownerId = me,
                    partnerId = partner,
                    title = "Biletleri al",
                    itemType = SharedCompletionMatcher.ITEM_TYPE_TASK
                ),
                SharedItemRecord(
                    id = "item-routine",
                    ownerId = partner,
                    partnerId = me,
                    title = "20 dk yürüyüş",
                    itemType = SharedCompletionMatcher.ITEM_TYPE_ROUTINE
                )
            ),
            sharedCompletions = listOf(
                // Partner completed task on sentinel date; I did not
                SharedCompletionRecord(
                    itemId = "item-task",
                    userId = partner,
                    completionDate = SharedCompletionMatcher.TASK_SENTINEL_DATE
                ),
                // Partner completed routine yesterday (should NOT count for today)
                SharedCompletionRecord(
                    itemId = "item-routine",
                    userId = partner,
                    completionDate = "2026-12-10"
                ),
                // I completed routine today
                SharedCompletionRecord(
                    itemId = "item-routine",
                    userId = me,
                    completionDate = "2026-12-11"
                )
            )
        )

        val tasks = SharedCompletionMatcher.resolveItems(
            state = state,
            myUserId = me,
            itemType = SharedCompletionMatcher.ITEM_TYPE_TASK,
            localTodayKey = "2026-12-11"
        )
        assertEquals(1, tasks.size)
        assertEquals("1970-01-01", tasks[0].completionDateKey)
        assertFalse(tasks[0].myCompleted)
        assertTrue(tasks[0].partnerCompleted)
        assertEquals("D", tasks[0].partnerInitial)

        val routines = SharedCompletionMatcher.resolveItems(
            state = state,
            myUserId = me,
            itemType = SharedCompletionMatcher.ITEM_TYPE_ROUTINE,
            localTodayKey = "2026-12-11"
        )
        assertEquals(1, routines.size)
        assertEquals("2026-12-11", routines[0].completionDateKey)
        assertTrue(routines[0].myCompleted)
        assertFalse(routines[0].partnerCompleted)

        // Toggling my own completion must never mutate partner's completion
        val (afterAdd, added) = SharedCompletionMatcher.toggleLocalCompletion(
            completions = state.sharedCompletions,
            itemId = "item-task",
            userId = me,
            completionDate = SharedCompletionMatcher.TASK_SENTINEL_DATE
        )
        assertTrue(added)
        assertTrue(afterAdd.any { it.itemId == "item-task" && it.userId == partner })
        assertTrue(afterAdd.any { it.itemId == "item-task" && it.userId == me })

        val (afterRemove, stillCompleted) = SharedCompletionMatcher.toggleLocalCompletion(
            completions = afterAdd,
            itemId = "item-task",
            userId = me,
            completionDate = SharedCompletionMatcher.TASK_SENTINEL_DATE
        )
        assertFalse(stillCompleted)
        assertTrue(afterRemove.any { it.itemId == "item-task" && it.userId == partner })
        assertFalse(afterRemove.any { it.itemId == "item-task" && it.userId == me })
    }
}
