package com.kisisel.maruzkalma.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

enum class FrogMood {
    CALM,
    PROUD,
    FOCUSED,
    SLEEPY,
    EMPATHETIC
}

/**
 * @param eyeOrbitDegreesProvider Canvas draw aşamasında okunan sürekli açı (derece).
 * 0f ve 360f değerlerinde göz bebekleri doğal bakış konumuna birebir oturur;
 * recomposition tetiklenmez (yalnızca draw invalidation).
 */
@Composable
fun DoableFrogMascot(
    mood: FrogMood,
    modifier: Modifier = Modifier,
    eyeOrbitDegreesProvider: () -> Float = { 0f }
) {
    // VSYNC senkron göz kırpma: infinite transition (Choreographer frame clock), manuel delay yok.
    val blinkTransition = rememberInfiniteTransition(label = "frog_blink")
    val blinkState = blinkTransition.animateFloat(
        initialValue = 0f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 4600
                0f at 0 using LinearEasing
                0f at 4300 using LinearEasing
                1f at 4450 using LinearEasing
                0f at 4600 using LinearEasing
            },
            repeatMode = RepeatMode.Restart
        ),
        label = "frog_blink_value"
    )
    val canBlink = mood == FrogMood.CALM || mood == FrogMood.EMPATHETIC

    val bodyInk = Color(0xFF121619)
    val bodyRim = Color(0xFF2B333A)
    val eyeWhite = Color(0xFFFFFFFF)
    val emerald = Color(0xFF2EB872)

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val s = minOf(w, h) / 100f

        fun px(v: Float) = v * s

        val blink = if (canBlink) blinkState.value else 0f
        val orbitDegrees = eyeOrbitDegreesProvider()

        // Kurbağa gövde + alın köprüsü
        val bodyPath = Path().apply {
            moveTo(px(14f), px(88f))
            cubicTo(px(15f), px(64f), px(20f), px(51f), px(25f), px(44f))
            cubicTo(px(30f), px(31f), px(40f), px(28f), px(50f), px(28f))
            cubicTo(px(60f), px(28f), px(70f), px(31f), px(75f), px(44f))
            cubicTo(px(80f), px(51f), px(85f), px(64f), px(86f), px(88f))
            close()
        }

        val leftEyeCenter = Offset(px(28f), px(36f))
        val rightEyeCenter = Offset(px(72f), px(36f))
        val outerEyeRadius = px(18.5f)
        val innerEyeRadius = px(14.2f)
        val pupilRadius = px(6.2f)

        // Koyu zeminde siluetin kaybolmaması için ince rim
        drawCircle(color = bodyRim, radius = outerEyeRadius + px(1.5f), center = leftEyeCenter)
        drawCircle(color = bodyRim, radius = outerEyeRadius + px(1.5f), center = rightEyeCenter)
        drawPath(
            path = bodyPath,
            color = bodyRim,
            style = Stroke(width = px(3f), join = StrokeJoin.Round)
        )

        // Ana siluet dolgu
        drawPath(path = bodyPath, color = bodyInk)
        drawCircle(color = bodyInk, radius = outerEyeRadius, center = leftEyeCenter)
        drawCircle(color = bodyInk, radius = outerEyeRadius, center = rightEyeCenter)

        // Beyaz göz küreleri
        drawCircle(color = eyeWhite, radius = innerEyeRadius, center = leftEyeCenter)
        drawCircle(color = eyeWhite, radius = innerEyeRadius, center = rightEyeCenter)

        when (mood) {
            FrogMood.PROUD -> {
                listOf(leftEyeCenter, rightEyeCenter).forEach { center ->
                    val arcPath = Path().apply {
                        moveTo(center.x - px(7.5f), center.y + px(2f))
                        quadraticTo(center.x, center.y - px(7f), center.x + px(7.5f), center.y + px(2f))
                    }
                    drawPath(
                        path = arcPath,
                        color = bodyInk,
                        style = Stroke(width = px(3.6f), cap = StrokeCap.Round)
                    )
                }
            }

            FrogMood.SLEEPY -> {
                listOf(leftEyeCenter, rightEyeCenter).forEach { center ->
                    drawCircle(
                        color = bodyInk,
                        radius = px(5.2f),
                        center = Offset(center.x, center.y + px(2.5f))
                    )
                    drawArc(
                        color = bodyInk,
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = true,
                        topLeft = Offset(center.x - innerEyeRadius, center.y - innerEyeRadius),
                        size = Size(innerEyeRadius * 2f, innerEyeRadius * 1.9f)
                    )
                    drawLine(
                        color = emerald,
                        start = Offset(center.x - px(9f), center.y - px(1f)),
                        end = Offset(center.x + px(9f), center.y - px(1f)),
                        strokeWidth = px(2.2f),
                        cap = StrokeCap.Round
                    )
                }
            }

            else -> {
                // CALM / EMPATHETIC / FOCUSED: doğal bakış + sürekli dairesel yörünge
                val naturalDx: Float
                val naturalDy: Float
                when (mood) {
                    FrogMood.FOCUSED -> {
                        naturalDx = px(1.5f); naturalDy = px(0.5f)
                    }
                    FrogMood.EMPATHETIC -> {
                        naturalDx = 0f; naturalDy = px(1f)
                    }
                    else -> {
                        naturalDx = px(1.8f); naturalDy = px(-1.2f)
                    }
                }
                val baseAngleRad = atan2(naturalDy, naturalDx)
                val naturalRadius = hypot(naturalDx, naturalDy)
                val maxOrbitRadius = px(6.5f)

                // angle = baseAngle + eyeOrbitDegrees (0° ve 360° doğal konum)
                val orbitRad = orbitDegrees * (PI.toFloat() / 180f)
                val halfSin = sin(orbitRad / 2f)
                val radius = naturalRadius + (maxOrbitRadius - naturalRadius) * halfSin * halfSin
                val angle = baseAngleRad + orbitRad

                val dx = radius * cos(angle)
                val dy = radius * sin(angle)

                listOf(leftEyeCenter, rightEyeCenter).forEach { center ->
                    val pupilCenter = Offset(center.x + dx, center.y + dy)
                    drawCircle(color = bodyInk, radius = pupilRadius, center = pupilCenter)
                    drawCircle(
                        color = eyeWhite,
                        radius = px(2.3f),
                        center = Offset(pupilCenter.x + px(2.6f), pupilCenter.y - px(2.5f))
                    )
                }

                if (mood == FrogMood.FOCUSED) {
                    listOf(leftEyeCenter, rightEyeCenter).forEachIndexed { index, center ->
                        val tilt = if (index == 0) px(0.8f) else px(-0.8f)
                        drawLine(
                            color = bodyInk,
                            start = Offset(center.x - px(10f), center.y - px(6f) - tilt),
                            end = Offset(center.x + px(10f), center.y - px(6f) + tilt),
                            strokeWidth = px(3.4f),
                            cap = StrokeCap.Round
                        )
                    }
                }

                // Göz kırpma: göz çemberine kırpılmış, yukarıdan inen kapak
                if (blink > 0.001f) {
                    listOf(leftEyeCenter, rightEyeCenter).forEach { center ->
                        val clip = Path().apply {
                            addOval(
                                androidx.compose.ui.geometry.Rect(
                                    center = center,
                                    radius = innerEyeRadius
                                )
                            )
                        }
                        clipPath(clip, ClipOp.Intersect) {
                            drawRect(
                                color = bodyInk,
                                topLeft = Offset(center.x - innerEyeRadius, center.y - innerEyeRadius),
                                size = Size(innerEyeRadius * 2f, innerEyeRadius * 2f * blink)
                            )
                        }
                    }
                }
            }
        }

        // Ağız (zümrüt yeşili sade ifade)
        val mouthPath = Path().apply {
            when (mood) {
                FrogMood.FOCUSED -> {
                    moveTo(px(45f), px(62f))
                    lineTo(px(55f), px(62f))
                }
                FrogMood.EMPATHETIC -> {
                    moveTo(px(44f), px(61f))
                    quadraticTo(px(50f), px(64f), px(56f), px(61f))
                }
                FrogMood.PROUD -> {
                    moveTo(px(42f), px(58f))
                    quadraticTo(px(50f), px(68f), px(58f), px(58f))
                }
                else -> {
                    moveTo(px(43f), px(59f))
                    quadraticTo(px(50f), px(66f), px(57f), px(59f))
                }
            }
        }
        drawPath(
            path = mouthPath,
            color = emerald,
            style = Stroke(width = px(3.4f), cap = StrokeCap.Round)
        )
    }
}
