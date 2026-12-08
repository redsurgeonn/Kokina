package com.kisisel.maruzkalma.domain.focus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusScheduleCalculatorTest {

    @Test
    fun `start pause resume and cycle transitions compute exact endTimeMillis`() {
        val t0 = 1_000_000L
        val session = FocusScheduleCalculator.startSession(
            nowMillis = t0,
            focusMinutes = 25,
            breakMinutes = 5,
            totalCycles = 2,
            taskId = 42L,
            taskTitle = "Ders Çalış"
        )

        assertEquals(t0 + 25 * 60_000L, session.endTimeMillis)
        assertEquals(FocusPhase.FOCUS, session.phase)
        assertEquals(1, session.currentCycle)
        assertTrue(session.canTransitionToBreak)

        // 10 dakika sonra duraklat
        val paused = FocusScheduleCalculator.pause(session, nowMillis = t0 + 10 * 60_000L)
        assertTrue(paused.isPaused)
        assertEquals(15 * 60, paused.pausedRemainingSeconds)

        // 3 dakika sonra devam ettir
        val resumeAt = t0 + 13 * 60_000L
        val resumed = FocusScheduleCalculator.resume(paused, nowMillis = resumeAt)
        assertFalse(resumed.isPaused)
        assertEquals(resumeAt + 15 * 60_000L, resumed.endTimeMillis)

        // Molaya geç
        val breakStart = resumeAt + 15 * 60_000L
        val breakSession = FocusScheduleCalculator.advanceToBreak(resumed, nowMillis = breakStart)
        assertNotNull(breakSession)
        assertEquals(FocusPhase.BREAK, breakSession!!.phase)
        assertEquals(breakStart + 5 * 60_000L, breakSession.endTimeMillis)
        assertTrue(breakSession.canTransitionToNextCycle)

        // 2. döngüye geç
        val nextFocusStart = breakStart + 5 * 60_000L
        val cycle2 = FocusScheduleCalculator.advanceToNextCycle(breakSession, nowMillis = nextFocusStart)
        assertNotNull(cycle2)
        assertEquals(FocusPhase.FOCUS, cycle2!!.phase)
        assertEquals(2, cycle2.currentCycle)

        // 2. döngünün molasından sonra başka döngü kalmamalı
        val break2 = FocusScheduleCalculator.advanceToBreak(cycle2, nowMillis = nextFocusStart + 25 * 60_000L)!!
        assertFalse(break2.canTransitionToNextCycle)
        assertNull(FocusScheduleCalculator.advanceToNextCycle(break2, nowMillis = nextFocusStart + 30 * 60_000L))
    }

    @Test
    fun `zero break minutes disables break transition`() {
        val session = FocusScheduleCalculator.startSession(
            nowMillis = 500_000L,
            focusMinutes = 15,
            breakMinutes = 0,
            totalCycles = 1
        )
        assertFalse(session.canTransitionToBreak)
        assertNull(FocusScheduleCalculator.advanceToBreak(session, nowMillis = 500_000L + 15 * 60_000L))
    }
}
