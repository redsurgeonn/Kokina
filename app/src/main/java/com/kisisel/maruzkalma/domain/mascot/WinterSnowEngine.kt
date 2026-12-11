package com.kisisel.maruzkalma.domain.mascot

import kotlin.random.Random

enum class SnowPhase {
    IDLE,
    SNOWING,
    SETTLED
}

/**
 * Burst-and-settle winter snow state machine with a pre-allocated FloatArray particle pool
 * (zero per-frame heap allocations).
 */
class WinterSnowEngine(
    val maxParticles: Int = 16,
    private val burstDurationSec: Float = 5.0f,
    private val random: Random = Random.Default
) {
    val px = FloatArray(maxParticles)
    val py = FloatArray(maxParticles)
    val vx = FloatArray(maxParticles)
    val vy = FloatArray(maxParticles)
    val radius = FloatArray(maxParticles)
    val life = FloatArray(maxParticles)
    val maxLife = FloatArray(maxParticles)

    var phase: SnowPhase = SnowPhase.IDLE
        private set

    var snowDepth: Float = 0f
        private set

    var activeParticleCount: Int = 0
        private set

    var needsResnowAfterDelay: Boolean = false
        private set

    private var burstElapsed = 0f
    private var spawnAccumulator = 0f

    val isAnimating: Boolean
        get() = phase == SnowPhase.SNOWING || activeParticleCount > 0

    fun reset() {
        life.fill(0f)
        maxLife.fill(0f)
        activeParticleCount = 0
        snowDepth = 0f
        phase = SnowPhase.IDLE
        needsResnowAfterDelay = false
        burstElapsed = 0f
        spawnAccumulator = 0f
    }

    fun startBurst() {
        phase = SnowPhase.SNOWING
        burstElapsed = 0f
        spawnAccumulator = 0f
        needsResnowAfterDelay = false
    }

    fun triggerShed(intensity: Float = 1f) {
        if (snowDepth <= 0.02f) return

        val clampedIntensity = intensity.coerceIn(0f, 1.5f)
        snowDepth = (snowDepth - (0.38f + 0.22f * clampedIntensity)).coerceAtLeast(0f)
        if (snowDepth <= 0.02f) {
            snowDepth = 0f
            phase = SnowPhase.IDLE
            needsResnowAfterDelay = true
        }

        val count = (12 + (clampedIntensity * 4f).toInt()).coerceIn(12, maxParticles)
        var spawned = 0
        for (i in 0 until maxParticles) {
            if (spawned >= count) break
            if (life[i] <= 0f) {
                spawnShedParticle(i)
                spawned++
            }
        }
        // If pool had fewer free slots than desired, overwrite oldest/shortest-lived slots
        var slot = 0
        while (spawned < count && slot < maxParticles) {
            spawnShedParticle(slot)
            spawned++
            slot++
        }
        recountActive()
    }

    fun step(dtSec: Float) {
        val dt = dtSec.coerceIn(0.001f, 0.05f)

        if (phase == SnowPhase.SNOWING) {
            burstElapsed += dt
            snowDepth = (snowDepth + dt / burstDurationSec).coerceAtMost(1f)
            spawnAccumulator += dt
            while (spawnAccumulator >= 0.22f && burstElapsed < burstDurationSec - 0.6f) {
                spawnAccumulator -= 0.22f
                spawnFallingFlake()
            }
            if (burstElapsed >= burstDurationSec) {
                snowDepth = 1f
                phase = SnowPhase.SETTLED
            }
        }

        var active = 0
        for (i in 0 until maxParticles) {
            val remaining = life[i]
            if (remaining > 0f) {
                val nextLife = remaining - dt
                if (nextLife <= 0f) {
                    life[i] = 0f
                } else {
                    life[i] = nextLife
                    vy[i] += 95f * dt
                    px[i] += vx[i] * dt
                    py[i] += vy[i] * dt
                    active++
                }
            }
        }
        activeParticleCount = active
    }

    private fun spawnShedParticle(index: Int) {
        val fromBerry = random.nextBoolean()
        if (fromBerry) {
            px[index] = 22f + random.nextFloat() * 56f
            py[index] = 9f + random.nextFloat() * 9f
        } else {
            px[index] = 18f + random.nextFloat() * 64f
            py[index] = 76f + random.nextFloat() * 8f
        }
        vx[index] = -28f + random.nextFloat() * 56f
        vy[index] = -14f + random.nextFloat() * 24f
        radius[index] = 1.6f + random.nextFloat() * 1.2f
        val ttl = 0.55f + random.nextFloat() * 0.15f
        life[index] = ttl
        maxLife[index] = ttl
    }

    private fun spawnFallingFlake() {
        for (i in 0 until maxParticles) {
            if (life[i] <= 0f) {
                px[i] = 15f + random.nextFloat() * 70f
                py[i] = random.nextFloat() * 8f
                vx[i] = -8f + random.nextFloat() * 16f
                vy[i] = 28f + random.nextFloat() * 17f
                radius[i] = 1.4f + random.nextFloat() * 1.0f
                val ttl = 0.55f + random.nextFloat() * 0.20f
                life[i] = ttl
                maxLife[i] = ttl
                break
            }
        }
    }

    private fun recountActive() {
        var active = 0
        for (i in 0 until maxParticles) {
            if (life[i] > 0f) active++
        }
        activeParticleCount = active
    }
}
