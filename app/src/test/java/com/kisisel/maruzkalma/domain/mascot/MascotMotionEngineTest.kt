package com.kisisel.maruzkalma.domain.mascot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MascotMotionEngineTest {

    @Test
    fun `winter season helper matches December January February`() {
        assertTrue(WinterSeasonHelper.isWinterMonth(12))
        assertTrue(WinterSeasonHelper.isWinterMonth(1))
        assertTrue(WinterSeasonHelper.isWinterMonth(2))
        assertFalse(WinterSeasonHelper.isWinterMonth(3))
        assertFalse(WinterSeasonHelper.isWinterMonth(7))
        assertFalse(WinterSeasonHelper.isWinterMonth(11))
    }

    @Test
    fun `low pass filter clamps tilt angle to 28 degrees`() {
        val filter = AccelerometerMotionFilter()
        var lastAngle = 0f
        // Strong lateral gravity (9.81 m/s^2 on X) -> ~90 deg raw, must clamp to 28 deg
        for (i in 0..30) {
            lastAngle = filter.process(9.81f, 0f, 0f, i * 20L).targetAngleDeg
        }
        assertEquals(28f, lastAngle, 0.01f)

        filter.reset()
        for (i in 0..30) {
            lastAngle = filter.process(-9.81f, 0f, 0f, i * 20L).targetAngleDeg
        }
        assertEquals(-28f, lastAngle, 0.01f)
    }

    @Test
    fun `deadzone ignores micro noise below 0_5 degrees`() {
        val filter = AccelerometerMotionFilter(deadzoneDeg = 0.5f)
        // Upright phone: 0 deg
        val initial = filter.process(0f, 9.81f, 0f, 100L)
        assertEquals(0f, initial.targetAngleDeg, 0.01f)
        assertFalse(initial.targetChanged)

        // ~0.2 deg tilt noise -> ignored by deadzone
        val microNoise = filter.process(0.03f, 9.81f, 0f, 120L)
        assertFalse(microNoise.targetChanged)
        assertEquals(0f, microNoise.targetAngleDeg, 0.01f)
    }

    @Test
    fun `high pass filter detects shake and enforces cooldown`() {
        val filter = AccelerometerMotionFilter(shakeThresholdMs2 = 6.5f, shakeCooldownMs = 450L)
        // Stabilize gravity upright
        filter.process(0f, 9.81f, 0f, 1000L)

        // Sudden acceleration spike
        val firstShake = filter.process(9.5f, 9.81f, 0f, 1020L)
        assertTrue(firstShake.shakeDetected)
        assertTrue(firstShake.shakeIntensity >= 6.5f)

        // Immediate follow-up within cooldown -> suppressed
        val suppressed = filter.process(-10.0f, 9.81f, 0f, 1200L)
        assertFalse(suppressed.shakeDetected)

        // After cooldown -> allowed again
        val secondShake = filter.process(11.0f, 9.81f, 0f, 1600L)
        assertTrue(secondShake.shakeDetected)
    }

    @Test
    fun `spring angle solver interpolates at 60fps, clamps dt, and settles for 0 fps sleep`() {
        val solver = SpringAngleSolver(stiffness = 145f, dampingRatio = 0.82f, maxAngleDeg = 28f)
        solver.step(0.5f, 20f) // dt clamped to 0.033f
        assertTrue(solver.angleDeg > 0f && solver.angleDeg < 5f)
        assertTrue(solver.velocityDegPerSec > 0f)
        assertFalse(solver.isSettled(20f))

        repeat(180) { solver.step(0.016f, 20f) }
        assertTrue(solver.isSettled(20f))
        assertEquals(20f, solver.angleDeg, 0.05f)
    }
}
