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
}
