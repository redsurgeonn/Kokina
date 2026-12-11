package com.kisisel.maruzkalma.domain.mascot

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WinterSnowEngineTest {

    @Test
    fun `burst fills snowDepth to 1 and settles to zero FPS idle`() {
        val engine = WinterSnowEngine(maxParticles = 16, burstDurationSec = 5.0f, random = Random(42))
        engine.startBurst()
        assertEquals(SnowPhase.SNOWING, engine.phase)
        assertTrue(engine.isAnimating)

        // Advance 5.0s -> phase transitions to SETTLED, depth == 1f
        repeat(100) {
            engine.step(0.05f)
        }
        assertEquals(SnowPhase.SETTLED, engine.phase)
        assertEquals(1f, engine.snowDepth, 0.001f)

        // Advance another 1.0s so any remaining falling flakes expire
        repeat(20) {
            engine.step(0.05f)
        }
        assertEquals(0, engine.activeParticleCount)
        assertFalse(engine.isAnimating)
    }

    @Test
    fun `shedding reduces snowDepth spawns 12 to 16 particles and settles within 700ms`() {
        val engine = WinterSnowEngine(maxParticles = 16, burstDurationSec = 4.0f, random = Random(7))
        engine.startBurst()
        repeat(80) { engine.step(0.05f) }
        assertEquals(1f, engine.snowDepth, 0.001f)

        engine.triggerShed(intensity = 1.0f)
        assertTrue(engine.snowDepth < 1f)
        assertTrue(engine.activeParticleCount in 12..16)
        assertTrue(engine.isAnimating)

        // Step 720ms (15 * 0.048s) -> all shed particles expire and frame loop stops
        repeat(15) { engine.step(0.048f) }
        assertEquals(0, engine.activeParticleCount)
        assertFalse(engine.isAnimating)
    }

    @Test
    fun `repeated shedding clears snow and marks resnow flag`() {
        val engine = WinterSnowEngine(maxParticles = 16, burstDurationSec = 4.0f, random = Random(99))
        engine.startBurst()
        repeat(80) { engine.step(0.05f) }

        engine.triggerShed(intensity = 1.2f)
        engine.triggerShed(intensity = 1.2f)

        assertEquals(0f, engine.snowDepth, 0.001f)
        assertEquals(SnowPhase.IDLE, engine.phase)
        assertTrue(engine.needsResnowAfterDelay)
    }
}
