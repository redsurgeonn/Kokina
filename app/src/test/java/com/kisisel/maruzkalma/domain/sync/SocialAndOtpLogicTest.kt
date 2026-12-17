package com.kisisel.maruzkalma.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test
    fun `stale stats_date resets friend dailyPoints and isOffDay while retaining target`() {
        val staleProfile = UserProfile(
            id = "f-1",
            displayName = "Deniz",
            friendCode = "AB1-CD2",
            dailyPoints = 140,
            dailyTarget = 200,
            isOffDay = true,
            statsDate = "2026-12-13"
        )
        val stale = ProfileStatsNormalizer.effectiveStatsForDate(staleProfile, "2026-12-14")
        assertEquals(0, stale.dailyPoints)
        assertEquals(200, stale.dailyTarget)
        assertFalse(stale.isOffDay)
        assertFalse(stale.isCurrentDay)

        val current = ProfileStatsNormalizer.effectiveStatsForDate(staleProfile, "2026-12-13")
        assertEquals(140, current.dailyPoints)
        assertEquals(200, current.dailyTarget)
        assertTrue(current.isOffDay)
        assertTrue(current.isCurrentDay)

        val emptyDate = ProfileStatsNormalizer.effectiveStatsForDate(
            staleProfile.copy(statsDate = ""),
            "2026-12-14"
        )
        assertEquals(0, emptyDate.dailyPoints)
        assertFalse(emptyDate.isOffDay)
    }

    @Test
    fun `profile parser handles stats fields and mascot_config safely`() {
        val raw = """
            [
              {
                "id": "u-1",
                "display_name": "Ege",
                "friend_code": "K7M4P2",
                "daily_points": 90,
                "daily_target": 150,
                "is_off_day": false,
                "stats_date": "2026-12-14",
                "mascot_config": {"hat": "beanie", "color_variant": "classic"}
              },
              {
                "id": "u-2",
                "display_name": "Ada",
                "friend_code": "A1B2C3",
                "stats_date": null,
                "mascot_config": null
              }
            ]
        """.trimIndent()
        val profiles = SocialJsonParser.parseProfileList(raw)
        assertEquals(2, profiles.size)
        assertEquals(90, profiles[0].dailyPoints)
        assertEquals(150, profiles[0].dailyTarget)
        assertEquals("beanie", profiles[0].mascotConfig.hat)
        assertEquals("classic", profiles[0].mascotConfig.colorVariant)
        assertEquals("", profiles[1].statsDate)
        assertNull(profiles[1].mascotConfig.hat)
    }

    @Test
    fun `shared item done and skipped statuses map accurately without cross-mutating partner`() {
        val me = "u-me"
        val partner = "u-partner"
        val initial = SocialCacheState(
            profilesById = mapOf(partner to UserProfile(id = partner, displayName = "Deniz")),
            friendships = listOf(
                FriendshipRecord(id = "f-1", requesterId = me, addresseeId = partner, status = "accepted")
            ),
            sharedItems = listOf(
                SharedItemRecord(
                    id = "item-1",
                    ownerId = me,
                    partnerId = partner,
                    title = "Sabah koşusu",
                    itemType = SharedCompletionMatcher.ITEM_TYPE_ROUTINE
                ),
                SharedItemRecord(
                    id = "item-2",
                    ownerId = me,
                    partnerId = partner,
                    title = "Kargo al",
                    itemType = SharedCompletionMatcher.ITEM_TYPE_TASK
                )
            ),
            sharedCompletions = listOf(
                SharedCompletionRecord(
                    itemId = "item-1",
                    userId = partner,
                    completionDate = "2026-12-14",
                    status = SharedCompletionMatcher.STATUS_SKIPPED
                ),
                SharedCompletionRecord(
                    itemId = "item-2",
                    userId = partner,
                    completionDate = SharedCompletionMatcher.TASK_SENTINEL_DATE,
                    status = SharedCompletionMatcher.STATUS_DONE
                )
            )
        )

        val routines = SharedCompletionMatcher.resolveItems(
            state = initial,
            myUserId = me,
            itemType = SharedCompletionMatcher.ITEM_TYPE_ROUTINE,
            localTodayKey = "2026-12-14"
        )
        assertEquals(SharedCompletionStatus.PENDING, routines[0].myStatus)
        assertEquals(SharedCompletionStatus.SKIPPED, routines[0].partnerStatus)
        assertFalse(routines[0].partnerCompleted)

        val tasks = SharedCompletionMatcher.resolveItems(
            state = initial,
            myUserId = me,
            itemType = SharedCompletionMatcher.ITEM_TYPE_TASK,
            localTodayKey = "2026-12-14"
        )
        assertEquals(SharedCompletionStatus.DONE, tasks[0].partnerStatus)
        assertTrue(tasks[0].partnerCompleted)

        // Set my routine to skipped, then done, then clear -> partner stays untouched
        val skipped = SharedCompletionMatcher.setLocalStatus(
            completions = initial.sharedCompletions,
            itemId = "item-1",
            userId = me,
            completionDate = "2026-12-14",
            status = SharedCompletionMatcher.STATUS_SKIPPED,
            loggedDateKey = "2026-12-14"
        )
        assertEquals(0, SharedCompletionMatcher.dailyScoreForMyCompletions(initial.copy(sharedCompletions = skipped), me, "2026-12-14"))

        val done = SharedCompletionMatcher.setLocalStatus(
            completions = skipped,
            itemId = "item-1",
            userId = me,
            completionDate = "2026-12-14",
            status = SharedCompletionMatcher.STATUS_DONE,
            loggedDateKey = "2026-12-14"
        )
        assertEquals(
            SharedCompletionMatcher.DEFAULT_SHARED_ITEM_SCORE,
            SharedCompletionMatcher.dailyScoreForMyCompletions(initial.copy(sharedCompletions = done), me, "2026-12-14")
        )
        assertTrue(done.any { it.itemId == "item-1" && it.userId == partner && it.status == SharedCompletionMatcher.STATUS_SKIPPED })

        val cleared = SharedCompletionMatcher.setLocalStatus(
            completions = done,
            itemId = "item-1",
            userId = me,
            completionDate = "2026-12-14",
            status = null
        )
        assertEquals(0, SharedCompletionMatcher.dailyScoreForMyCompletions(initial.copy(sharedCompletions = cleared), me, "2026-12-14"))
        assertTrue(cleared.any { it.itemId == "item-1" && it.userId == partner })
    }

    @Test
    fun `profile parser extracts last_active_at and focus_ends_at safely`() {
        val raw = """
            [
              {
                "id": "u-1",
                "display_name": "Ege",
                "friend_code": "K7M4P2",
                "last_active_at": "2026-12-17T06:00:00+00:00",
                "focus_ends_at": "2026-12-17T08:00:00Z"
              },
              {
                "id": "u-2",
                "display_name": "Ada",
                "friend_code": "A1B2C3",
                "last_active_at": null,
                "focus_ends_at": null
              }
            ]
        """.trimIndent()
        val profiles = SocialJsonParser.parseProfileList(raw)
        assertEquals(2, profiles.size)
        assertEquals("2026-12-17T06:00:00+00:00", profiles[0].lastActiveAt)
        assertEquals("2026-12-17T08:00:00Z", profiles[0].focusEndsAt)
        assertEquals("", profiles[1].lastActiveAt)
        assertEquals("", profiles[1].focusEndsAt)
    }

    @Test
    fun `shared item update and primary routine toggle never emit skipped implicitly`() {
        val items = listOf(
            SharedItemRecord(
                id = "item-1",
                ownerId = "u1",
                partnerId = "u2",
                title = "Eski Başlık",
                itemType = SharedCompletionMatcher.ITEM_TYPE_TASK
            )
        )
        val updated = SharedCompletionMatcher.updateLocalSharedItem(
            items = items,
            itemId = "item-1",
            title = "  Yeni Rutin  ",
            itemType = SharedCompletionMatcher.ITEM_TYPE_ROUTINE
        )
        assertEquals("Yeni Rutin", updated[0].title)
        assertEquals(SharedCompletionMatcher.ITEM_TYPE_ROUTINE, updated[0].itemType)

        assertEquals(
            SharedCompletionMatcher.STATUS_DONE,
            SharedCompletionMatcher.nextStatusForPrimaryToggle(SharedCompletionStatus.PENDING)
        )
        assertNull(SharedCompletionMatcher.nextStatusForPrimaryToggle(SharedCompletionStatus.DONE))
        assertNull(SharedCompletionMatcher.nextStatusForPrimaryToggle(SharedCompletionStatus.SKIPPED))
        assertEquals(
            SharedCompletionMatcher.STATUS_SKIPPED,
            SharedCompletionMatcher.nextStatusForExplicitSkip()
        )
    }
}
