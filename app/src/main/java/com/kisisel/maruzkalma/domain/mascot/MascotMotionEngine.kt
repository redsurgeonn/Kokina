package com.kisisel.maruzkalma.domain.mascot

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

object WinterSeasonHelper {
    fun isWinterMonth(monthValue: Int): Boolean = monthValue == 12 || monthValue == 1 || monthValue == 2
}

data class AccelerometerSampleResult(
    val targetAngleDeg: Float,
    val targetChanged: Boolean,
    val shakeDetected: Boolean,
    val shakeIntensity: Float
)

/**
 * Pure-Kotlin single-sensor (TYPE_ACCELEROMETER) motion filter:
 * - Low-pass filter extracts gravity vector -> horizontal tilt angle clamped to ±28° with 0.5° deadzone.
 * - High-pass filter extracts linear acceleration -> shake detection with cooldown.
 */
class AccelerometerMotionFilter(
    private val alpha: Float = 0.85f,
    private val maxTiltDeg: Float = 28f,
    private val deadzoneDeg: Float = 0.5f,
    private val shakeThresholdMs2: Float = 6.5f,
    private val shakeCooldownMs: Long = 450L
) {
    private var initialized = false
    private var gravityX = 0f
    private var gravityY = 0f
    private var gravityZ = 0f
    private var lastAcceptedTargetDeg = 0f
    private var lastShakeTimestampMs = Long.MIN_VALUE / 2

    fun reset() {
        initialized = false
        gravityX = 0f
        gravityY = 0f
        gravityZ = 0f
        lastAcceptedTargetDeg = 0f
        lastShakeTimestampMs = Long.MIN_VALUE / 2
    }

    fun process(ax: Float, ay: Float, az: Float, timestampMs: Long): AccelerometerSampleResult {
        if (!initialized) {
            gravityX = ax
            gravityY = ay
            gravityZ = az
            initialized = true
        } else {
            gravityX = alpha * gravityX + (1f - alpha) * ax
            gravityY = alpha * gravityY + (1f - alpha) * ay
            gravityZ = alpha * gravityZ + (1f - alpha) * az
        }

        val rawDeg = (atan2(gravityX.toDouble(), hypot(gravityY.toDouble(), gravityZ.toDouble())) * (180.0 / PI))
            .toFloat()
            .coerceIn(-maxTiltDeg, maxTiltDeg)

        val snappedRaw = if (abs(rawDeg) < deadzoneDeg) 0f else rawDeg
        val targetChanged = abs(snappedRaw - lastAcceptedTargetDeg) >= deadzoneDeg
        if (targetChanged) {
            lastAcceptedTargetDeg = snappedRaw
        }

        val lx = ax - gravityX
        val ly = ay - gravityY
        val lz = az - gravityZ
        val linearMag = sqrt(lx * lx + ly * ly + lz * lz)

        val cooldownElapsed = (timestampMs - lastShakeTimestampMs) >= shakeCooldownMs
        val shake = linearMag >= shakeThresholdMs2 && cooldownElapsed
        if (shake) {
            lastShakeTimestampMs = timestampMs
        }

        return AccelerometerSampleResult(
            targetAngleDeg = lastAcceptedTargetDeg,
            targetChanged = targetChanged,
            shakeDetected = shake,
            shakeIntensity = if (shake) linearMag else 0f
        )
    }
}
