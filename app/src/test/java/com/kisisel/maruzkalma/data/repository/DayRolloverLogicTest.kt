package com.kisisel.maruzkalma.data.repository

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DayRolloverLogicTest {

    @Test
    fun `midnight rollover disables Off-Day mode and archives previous day`() = runBlocking {
        var isOffDayMode = true
        var lastActiveDateKey: String? = "2026-12-05"
        var archivedForDate: String? = null
        var widgetRefreshed = false

        val rolledOver = DayRolloverLogic.execute(
            lastActiveDateKey = lastActiveDateKey,
            currentDateKey = "2026-12-06",
            archiveCompletedOneTime = { dateKey, _ -> archivedForDate = dateKey },
            disableOffDayMode = { isOffDayMode = false },
            saveLastActiveDateKey = { lastActiveDateKey = it },
            refreshWidgets = { widgetRefreshed = true }
        )

        assertTrue(rolledOver)
        assertFalse(isOffDayMode)
        assertEquals("2026-12-06", lastActiveDateKey)
        assertEquals("2026-12-06", archivedForDate)
        assertTrue(widgetRefreshed)
    }

    @Test
    fun `first launch keeps Off-Day mode untouched and records today`() = runBlocking {
        var isOffDayMode = true
        var lastActiveDateKey: String? = null
        var archiveCalled = false
        var widgetRefreshed = false

        val rolledOver = DayRolloverLogic.execute(
            lastActiveDateKey = lastActiveDateKey,
            currentDateKey = "2026-12-06",
            archiveCompletedOneTime = { _, _ -> archiveCalled = true },
            disableOffDayMode = { isOffDayMode = false },
            saveLastActiveDateKey = { lastActiveDateKey = it },
            refreshWidgets = { widgetRefreshed = true }
        )

        assertFalse(rolledOver)
        assertTrue(isOffDayMode)
        assertEquals("2026-12-06", lastActiveDateKey)
        assertFalse(archiveCalled)
        assertFalse(widgetRefreshed)
    }

    @Test
    fun `same day check leaves Off-Day mode enabled`() = runBlocking {
        var isOffDayMode = true
        var archiveCalled = false

        val rolledOver = DayRolloverLogic.execute(
            lastActiveDateKey = "2026-12-06",
            currentDateKey = "2026-12-06",
            archiveCompletedOneTime = { _, _ -> archiveCalled = true },
            disableOffDayMode = { isOffDayMode = false },
            saveLastActiveDateKey = {},
            refreshWidgets = {}
        )

        assertFalse(rolledOver)
        assertTrue(isOffDayMode)
        assertFalse(archiveCalled)
    }
}
