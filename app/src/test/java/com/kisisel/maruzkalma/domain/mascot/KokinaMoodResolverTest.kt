package com.kisisel.maruzkalma.domain.mascot

import org.junit.Assert.assertEquals
import org.junit.Test

class KokinaMoodResolverTest {

    @Test
    fun `off-day has highest priority over night time and high energy`() {
        assertEquals(
            KokinaMood.SLEEPY,
            KokinaMoodResolver.resolve(hourOfDay = 23, dailyPoints = 150, dailyTarget = 150, isOffDay = true)
        )
        assertEquals(
            KokinaMood.SLEEPY,
            KokinaMoodResolver.resolve(hourOfDay = 9, dailyPoints = 0, dailyTarget = 150, isOffDay = true)
        )
    }

    @Test
    fun `late night 23 to 04 returns NIGHT_TIRED even when energy is high`() {
        assertEquals(
            KokinaMood.NIGHT_TIRED,
            KokinaMoodResolver.resolve(hourOfDay = 23, dailyPoints = 200, dailyTarget = 150, isOffDay = false)
        )
        assertEquals(
            KokinaMood.NIGHT_TIRED,
            KokinaMoodResolver.resolve(hourOfDay = 0, dailyPoints = 120, dailyTarget = 150, isOffDay = false)
        )
        assertEquals(
            KokinaMood.NIGHT_TIRED,
            KokinaMoodResolver.resolve(hourOfDay = 4, dailyPoints = 10, dailyTarget = 150, isOffDay = false)
        )
    }

    @Test
    fun `energy 80 percent or higher returns PROUD during daytime and evening`() {
        assertEquals(
            KokinaMood.PROUD,
            KokinaMoodResolver.resolve(hourOfDay = 8, dailyPoints = 120, dailyTarget = 150, isOffDay = false)
        )
        assertEquals(
            KokinaMood.PROUD,
            KokinaMoodResolver.resolve(hourOfDay = 22, dailyPoints = 150, dailyTarget = 150, isOffDay = false)
        )
    }

    @Test
    fun `energy 30 to 79 percent returns FOCUSED`() {
        assertEquals(
            KokinaMood.FOCUSED,
            KokinaMoodResolver.resolve(hourOfDay = 7, dailyPoints = 45, dailyTarget = 150, isOffDay = false)
        )
        assertEquals(
            KokinaMood.FOCUSED,
            KokinaMoodResolver.resolve(hourOfDay = 15, dailyPoints = 119, dailyTarget = 150, isOffDay = false)
        )
    }

    @Test
    fun `morning 05 to 11 with low energy returns MORNING_FRESH`() {
        assertEquals(
            KokinaMood.MORNING_FRESH,
            KokinaMoodResolver.resolve(hourOfDay = 5, dailyPoints = 0, dailyTarget = 150, isOffDay = false)
        )
        assertEquals(
            KokinaMood.MORNING_FRESH,
            KokinaMoodResolver.resolve(hourOfDay = 11, dailyPoints = 44, dailyTarget = 150, isOffDay = false)
        )
    }

    @Test
    fun `daytime 12 to 22 with low energy returns CALM`() {
        assertEquals(
            KokinaMood.CALM,
            KokinaMoodResolver.resolve(hourOfDay = 12, dailyPoints = 0, dailyTarget = 150, isOffDay = false)
        )
        assertEquals(
            KokinaMood.CALM,
            KokinaMoodResolver.resolve(hourOfDay = 22, dailyPoints = 44, dailyTarget = 150, isOffDay = false)
        )
    }

    @Test
    fun `non-positive daily target safely treats energy as zero`() {
        assertEquals(0, KokinaMoodResolver.energyPercent(dailyPoints = 100, dailyTarget = 0))
        assertEquals(
            KokinaMood.MORNING_FRESH,
            KokinaMoodResolver.resolve(hourOfDay = 9, dailyPoints = 100, dailyTarget = 0, isOffDay = false)
        )
    }

    @Test
    fun `active focus has priority over night tiredness sleep and high energy`() {
        val now = 1_700_000_000_000L
        assertEquals(
            KokinaMood.FOCUSED,
            KokinaMoodResolver.resolve(
                hourOfDay = 1,
                dailyPoints = 150,
                dailyTarget = 150,
                isOffDay = false,
                isFocusActive = true,
                lastActiveAtIso = "2023-11-14T18:00:00Z",
                nowMillis = now
            )
        )
        // Remote focusEndsAtIso in future with +00:00 offset
        assertEquals(
            KokinaMood.FOCUSED,
            KokinaMoodResolver.resolve(
                hourOfDay = 23,
                dailyPoints = 0,
                dailyTarget = 150,
                isOffDay = false,
                focusEndsAtIso = "2023-11-14T22:45:00+00:00",
                nowMillis = now
            )
        )
        // Off-day still overrides active focus
        assertEquals(
            KokinaMood.SLEEPY,
            KokinaMoodResolver.resolve(
                hourOfDay = 14,
                dailyPoints = 0,
                dailyTarget = 150,
                isOffDay = true,
                isFocusActive = true,
                nowMillis = now
            )
        )
    }

    @Test
    fun `late night returns SLEEPING after 2h inactivity and NIGHT_TIRED when recently active`() {
        val now = 1_700_000_000_000L // 2023-11-14T22:13:20Z
        val threeHoursAgoIso = java.time.Instant.ofEpochMilli(now - 3L * 60L * 60L * 1000L).toString()
        val twoHoursExactIso = java.time.Instant.ofEpochMilli(now - 2L * 60L * 60L * 1000L).toString()
        val thirtyMinAgoIso = java.time.Instant.ofEpochMilli(now - 30L * 60L * 1000L).toString()

        assertEquals(
            KokinaMood.SLEEPING,
            KokinaMoodResolver.resolve(
                hourOfDay = 23,
                dailyPoints = 150,
                dailyTarget = 150,
                isOffDay = false,
                lastActiveAtIso = threeHoursAgoIso,
                nowMillis = now
            )
        )
        assertEquals(
            KokinaMood.SLEEPING,
            KokinaMoodResolver.resolve(
                hourOfDay = 3,
                dailyPoints = 20,
                dailyTarget = 150,
                isOffDay = false,
                lastActiveAtIso = twoHoursExactIso,
                nowMillis = now
            )
        )
        assertEquals(
            KokinaMood.NIGHT_TIRED,
            KokinaMoodResolver.resolve(
                hourOfDay = 1,
                dailyPoints = 120,
                dailyTarget = 150,
                isOffDay = false,
                lastActiveAtIso = thirtyMinAgoIso,
                nowMillis = now
            )
        )
        // Daytime with >= 2h inactivity must NOT trigger SLEEPING
        assertEquals(
            KokinaMood.CALM,
            KokinaMoodResolver.resolve(
                hourOfDay = 15,
                dailyPoints = 10,
                dailyTarget = 150,
                isOffDay = false,
                lastActiveAtIso = threeHoursAgoIso,
                nowMillis = now
            )
        )
    }
}
