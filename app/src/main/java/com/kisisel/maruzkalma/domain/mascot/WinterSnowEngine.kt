package com.kisisel.maruzkalma.domain.mascot

import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

private fun smoothstep01(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

/**
 * Hayali kare alanında (u, v in [0, 1]) dört kenara olan uzaklığa göre opaklık:
 * merkezde 1f, kenarlarda 0f, dış [margin] şeridinde smoothstep eğrisiyle sönümlenir.
 */
fun edgeFadeAlpha(u: Float, v: Float, margin: Float = 0.25f): Float {
    val dx = minOf(u, 1f - u)
    val dy = minOf(v, 1f - v)
    if (dx <= 0f || dy <= 0f) return 0f
    return smoothstep01(dx / margin) * smoothstep01(dy / margin)
}

/**
 * Kar animasyonu görünürlük politikası:
 * - Kış efekti açık, uygulama ön planda ve sistem "Animasyonları Kaldır" kapalıyken aktif.
 */
object WinterSnowPolicy {
    fun shouldAnimateSnow(
        snowEnabled: Boolean,
        isForeground: Boolean,
        animationsRemoved: Boolean
    ): Boolean = snowEnabled && isForeground && !animationsRemoved

    fun isAnimationsRemoved(
        animatorDurationScale: Float,
        transitionAnimationScale: Float,
        windowAnimationScale: Float
    ): Boolean = animatorDurationScale == 0f &&
        transitionAnimationScale == 0f &&
        windowAnimationScale == 0f
}

/**
 * Sakin akışlı mikro kar motoru: sabit FloatArray havuzu (kare başına 0 GC), rüzgar tepkisi ve
 * hareketsizlikte yumuşakça sönüp 0 FPS uykuya geçen yaşam döngüsü.
 */
class WinterSnowEngine(
    val maxParticles: Int = 22,
    private val idleSleepSec: Float = 17.5f,
    private val idleFadeDurationSec: Float = 2.0f,
    private val random: Random = Random.Default
) {
    val u = FloatArray(maxParticles)
    val v = FloatArray(maxParticles)
    val radiusDp = FloatArray(maxParticles)
    private val fallSpeed = FloatArray(maxParticles)
    private val swayPhase = FloatArray(maxParticles)
    private val swayFreq = FloatArray(maxParticles)
    private val swayAmp = FloatArray(maxParticles)

    var windVx: Float = 0f
        private set
    var globalAlpha: Float = 0f
        private set
    var snowAccumulation: Float = 0f
        private set
    var isSleeping: Boolean = true
        private set

    private var elapsedSec = 0f
    private var inactivitySec = 0f
    private var pendingDrain = 0f
    private var scatterCursor = 0

    val isAnimating: Boolean
        get() = !isSleeping

    init {
        initParticles()
    }

    private fun initParticles() {
        for (i in 0 until maxParticles) {
            u[i] = 0.06f + random.nextFloat() * 0.88f
            v[i] = random.nextFloat()
            fallSpeed[i] = 0.11f + random.nextFloat() * 0.09f
            radiusDp[i] = 1.55f + random.nextFloat() * 1.15f
            swayPhase[i] = random.nextFloat() * 6.2831855f
            swayFreq[i] = 1.2f + random.nextFloat() * 1.0f
            swayAmp[i] = 0.025f + random.nextFloat() * 0.03f
        }
    }

    fun wake() {
        inactivitySec = 0f
        isSleeping = false
    }

    fun applyWind(impulse: Float) {
        windVx = (windVx + impulse).coerceIn(-1.25f, 1.25f)
        wake()
    }

    /**
     * Bere ve yaprak üzerindeki kar birikimini rüzgarla yumuşakça azaltır;
     * mevcut parçacık havuzundan birkaç tanecik bere/yaprak kenarlarından savrulup kenarda erir.
     */
    fun scatter(impulse: Float, amount: Float = 0.30f) {
        applyWind(impulse)
        if (snowAccumulation > 0.01f && amount > 0f) {
            pendingDrain = (pendingDrain + amount).coerceAtMost(snowAccumulation)
            val burstCount = minOf(4, maxParticles)
            repeat(burstCount) {
                val idx = scatterCursor % maxParticles
                scatterCursor += 1
                u[idx] = 0.30f + random.nextFloat() * 0.40f
                v[idx] = 0.24f + random.nextFloat() * 0.44f
            }
        }
    }

    fun reset() {
        inactivitySec = 0f
        isSleeping = true
        globalAlpha = 0f
        snowAccumulation = 0f
        pendingDrain = 0f
        windVx = 0f
        elapsedSec = 0f
        initParticles()
    }

    fun step(dtSec: Float, tiltDeg: Float = 0f) {
        if (isSleeping) return
        val dt = dtSec.coerceIn(0.001f, 0.033f)
        elapsedSec += dt
        inactivitySec += dt

        if (inactivitySec >= idleSleepSec) {
            isSleeping = true
            globalAlpha = 0f
            return
        }

        val fadeStart = idleSleepSec - idleFadeDurationSec
        globalAlpha = if (inactivitySec >= fadeStart) {
            1f - smoothstep01((inactivitySec - fadeStart) / idleFadeDurationSec)
        } else {
            (globalAlpha + dt * 2.5f).coerceAtMost(1f)
        }

        if (pendingDrain > 0f) {
            val drainStep = minOf(pendingDrain, dt * 1.15f)
            snowAccumulation = (snowAccumulation - drainStep).coerceAtLeast(0f)
            pendingDrain -= drainStep
        } else if (inactivitySec < fadeStart) {
            // ~7 sn içinde 0f -> 1f yumuşak kar birikimi
            snowAccumulation = (snowAccumulation + dt / 7.0f).coerceAtMost(1f)
        }

        windVx *= (1f - (3.2f * dt).coerceAtMost(1f))
        if (abs(windVx) < 0.005f) windVx = 0f
        val tiltWind = (tiltDeg / 28f) * 0.14f

        for (i in 0 until maxParticles) {
            v[i] += fallSpeed[i] * dt
            if (v[i] > 1f) {
                v[i] -= 1f
                u[i] = 0.06f + random.nextFloat() * 0.88f
            }
            u[i] += (sin(elapsedSec * swayFreq[i] + swayPhase[i]) * swayAmp[i] + windVx + tiltWind) * dt
            if (u[i] < 0f) u[i] += 1f else if (u[i] > 1f) u[i] -= 1f
        }
    }
}

/**
 * Ponpon yay sarkacı: 60 FPS hız-koruyan iOS tarzı sönümlü yay (dampingRatio ~0.80),
 * telefon eğimi hedefini gecikmeyle izler, sekme kaydırma darbesiyle salınır ve <0.05°'de uyur.
 */
class PomPomPhysics {
    var angleDeg: Float = 0f
        private set
    var velocityDegPerSec: Float = 0f
        private set

    fun reset() {
        angleDeg = 0f
        velocityDegPerSec = 0f
    }

    fun step(dtSec: Float, gravityTargetDeg: Float, swipeImpulseDegPerSec: Float = 0f) {
        val dt = dtSec.coerceIn(0.001f, 0.033f)
        val target = (gravityTargetDeg * 0.65f).coerceIn(-20f, 20f)
        velocityDegPerSec = (velocityDegPerSec + swipeImpulseDegPerSec).coerceIn(-220f, 220f)
        // stiffness = 140f, dampingRatio ≈ 0.80f -> c = 2 * 0.80 * sqrt(140) ≈ 18.93f
        val accel = 140f * (target - angleDeg) - 18.93f * velocityDegPerSec
        velocityDegPerSec += accel * dt
        angleDeg = (angleDeg + velocityDegPerSec * dt).coerceIn(-28f, 28f)
    }

    fun isSettled(gravityTargetDeg: Float): Boolean {
        val target = (gravityTargetDeg * 0.65f).coerceIn(-20f, 20f)
        return abs(target - angleDeg) < 0.05f && abs(velocityDegPerSec) < 0.35f
    }
}
