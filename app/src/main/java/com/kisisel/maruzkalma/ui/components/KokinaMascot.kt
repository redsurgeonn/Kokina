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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

enum class KokinaMood {
    CALM,
    PROUD,
    FOCUSED,
    SLEEPY,
    EMPATHETIC
}

/**
 * Kokina maskotu: mat kırmızı meyve (#DC2626), tamamen gövde içinde kalan büyük gözler,
 * altta sade kavisli gülümseme, alt merkezden inen zümrüt sap ve papyon şeklinde simetrik
 * iki keskin geometrik Kokina yaprağı (#2EB872).
 *
 * @param eyeOrbitDegreesProvider Canvas draw aşamasında okunan sürekli açı (derece).
 * 0f ve 360f değerlerinde göz bebekleri doğal bakış konumuna birebir oturur.
 */
@Composable
fun KokinaMascot(
    mood: KokinaMood,
    modifier: Modifier = Modifier,
    eyeOrbitDegreesProvider: () -> Float = { 0f }
) {
    // VSYNC senkron göz kırpma (Choreographer frame clock, manuel delay yok).
    val blinkTransition = rememberInfiniteTransition(label = "kokina_blink")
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
        label = "kokina_blink_value"
    )
    val canBlink = mood == KokinaMood.CALM || mood == KokinaMood.EMPATHETIC

    val berryRed = Color(0xFFDC2626)
    val inkBlack = Color(0xFF14181C)
    val eyeWhite = Color(0xFFFFFFFF)
    val leafEmerald = Color(0xFF2EB872)

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val s = minOf(w, h) / 100f

        fun px(v: Float) = v * s

        val blink = if (canBlink) blinkState.value else 0f
        val orbitDegrees = eyeOrbitDegreesProvider()

        // 1. Alt merkezden inen kısa düz zümrüt sap
        drawLine(
            color = leafEmerald,
            start = Offset(px(50f), px(74f)),
            end = Offset(px(50f), px(87f)),
            strokeWidth = px(5.6f),
            cap = StrokeCap.Round
        )

        // 2. Sap ucundan sağa-sola simetrik, papyon gibi yatay açılan keskin dikenli Kokina yaprakları
        val leftLeaf = Path().apply {
            moveTo(px(50f), px(82.5f))
            lineTo(px(40f), px(75.5f))
            lineTo(px(36f), px(79.5f))
            lineTo(px(27f), px(76.5f))
            lineTo(px(25f), px(81.0f))
            lineTo(px(16f), px(84.0f))
            lineTo(px(25f), px(87.0f))
            lineTo(px(27f), px(91.5f))
            lineTo(px(36f), px(88.5f))
            lineTo(px(40f), px(92.5f))
            lineTo(px(50f), px(85.5f))
            close()
        }
        val rightLeaf = Path().apply {
            moveTo(px(50f), px(82.5f))
            lineTo(px(60f), px(75.5f))
            lineTo(px(64f), px(79.5f))
            lineTo(px(73f), px(76.5f))
            lineTo(px(75f), px(81.0f))
            lineTo(px(84f), px(84.0f))
            lineTo(px(75f), px(87.0f))
            lineTo(px(73f), px(91.5f))
            lineTo(px(64f), px(88.5f))
            lineTo(px(60f), px(92.5f))
            lineTo(px(50f), px(85.5f))
            close()
        }
        drawPath(path = leftLeaf, color = leafEmerald)
        drawPath(path = rightLeaf, color = leafEmerald)

        // 3. Dış kontursuz, tam yuvarlak, mat kırmızı Kokina meyvesi
        val berryCenter = Offset(px(50f), px(42f))
        val berryRadius = px(34f)
        drawCircle(color = berryRed, radius = berryRadius, center = berryCenter)

        // 4. İki büyük yuvarlak göz (kırmızı dairenin tamamen içinde, dış kenardan asla taşmaz)
        val leftEyeCenter = Offset(px(37f), px(40f))
        val rightEyeCenter = Offset(px(63f), px(40f))
        val outerEyeRadius = px(11.4f)
        val innerEyeRadius = px(8.4f)
        val pupilRadius = px(4.1f)

        // Kalın mat mürekkep siyahı göz çerçeveleri
        drawCircle(color = inkBlack, radius = outerEyeRadius, center = leftEyeCenter)
        drawCircle(color = inkBlack, radius = outerEyeRadius, center = rightEyeCenter)

        // Beyaz göz küreleri
        drawCircle(color = eyeWhite, radius = innerEyeRadius, center = leftEyeCenter)
        drawCircle(color = eyeWhite, radius = innerEyeRadius, center = rightEyeCenter)

        when (mood) {
            KokinaMood.PROUD -> {
                listOf(leftEyeCenter, rightEyeCenter).forEach { center ->
                    val arcPath = Path().apply {
                        moveTo(center.x - px(4.8f), center.y + px(1.5f))
                        quadraticTo(center.x, center.y - px(4.6f), center.x + px(4.8f), center.y + px(1.5f))
                    }
                    drawPath(
                        path = arcPath,
                        color = inkBlack,
                        style = Stroke(width = px(2.8f), cap = StrokeCap.Round)
                    )
                }
            }

            KokinaMood.SLEEPY -> {
                listOf(leftEyeCenter, rightEyeCenter).forEach { center ->
                    drawCircle(
                        color = inkBlack,
                        radius = px(3.4f),
                        center = Offset(center.x, center.y + px(1.8f))
                    )
                    drawArc(
                        color = inkBlack,
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = true,
                        topLeft = Offset(center.x - innerEyeRadius, center.y - innerEyeRadius),
                        size = Size(innerEyeRadius * 2f, innerEyeRadius * 1.9f)
                    )
                }
            }

            else -> {
                val naturalDx: Float
                val naturalDy: Float
                when (mood) {
                    KokinaMood.FOCUSED -> {
                        naturalDx = px(1.0f); naturalDy = px(0.4f)
                    }
                    KokinaMood.EMPATHETIC -> {
                        naturalDx = 0f; naturalDy = px(0.8f)
                    }
                    else -> {
                        naturalDx = px(1.2f); naturalDy = px(-0.8f)
                    }
                }
                val baseAngleRad = atan2(naturalDy, naturalDx)
                val naturalRadius = hypot(naturalDx, naturalDy)
                val maxOrbitRadius = px(3.8f)

                val orbitRad = orbitDegrees * (PI.toFloat() / 180f)
                val halfSin = sin(orbitRad / 2f)
                val radius = naturalRadius + (maxOrbitRadius - naturalRadius) * halfSin * halfSin
                val angle = baseAngleRad + orbitRad

                val dx = radius * cos(angle)
                val dy = radius * sin(angle)

                listOf(leftEyeCenter, rightEyeCenter).forEach { center ->
                    val pupilCenter = Offset(center.x + dx, center.y + dy)
                    drawCircle(color = inkBlack, radius = pupilRadius, center = pupilCenter)
                    // Sağ üstte küçük beyaz çentik
                    drawCircle(
                        color = eyeWhite,
                        radius = px(1.55f),
                        center = Offset(pupilCenter.x + px(1.65f), pupilCenter.y - px(1.65f))
                    )
                }

                if (mood == KokinaMood.FOCUSED) {
                    listOf(leftEyeCenter, rightEyeCenter).forEachIndexed { index, center ->
                        val tilt = if (index == 0) px(0.7f) else px(-0.7f)
                        drawLine(
                            color = inkBlack,
                            start = Offset(center.x - px(6.5f), center.y - px(4.4f) - tilt),
                            end = Offset(center.x + px(6.5f), center.y - px(4.4f) + tilt),
                            strokeWidth = px(2.6f),
                            cap = StrokeCap.Round
                        )
                    }
                }

                if (blink > 0.001f) {
                    listOf(leftEyeCenter, rightEyeCenter).forEach { center ->
                        val clip = Path().apply {
                            addOval(Rect(center = center, radius = innerEyeRadius))
                        }
                        clipPath(clip, ClipOp.Intersect) {
                            drawRect(
                                color = inkBlack,
                                topLeft = Offset(center.x - innerEyeRadius, center.y - innerEyeRadius),
                                size = Size(innerEyeRadius * 2f, innerEyeRadius * 2f * blink)
                            )
                        }
                    }
                }
            }
        }

        // 5. Gözlerin hemen altında ortalanmış minik kavisli siyah gülümseme
        val mouthPath = Path().apply {
            when (mood) {
                KokinaMood.FOCUSED -> {
                    moveTo(px(46f), px(57.5f))
                    lineTo(px(54f), px(57.5f))
                }
                KokinaMood.EMPATHETIC -> {
                    moveTo(px(45.5f), px(57.5f))
                    quadraticTo(px(50f), px(59.8f), px(54.5f), px(57.5f))
                }
                KokinaMood.PROUD -> {
                    moveTo(px(44f), px(55.5f))
                    quadraticTo(px(50f), px(62.5f), px(56f), px(55.5f))
                }
                else -> {
                    moveTo(px(45f), px(56.5f))
                    quadraticTo(px(50f), px(61.5f), px(55f), px(56.5f))
                }
            }
        }
        drawPath(
            path = mouthPath,
            color = inkBlack,
            style = Stroke(width = px(2.8f), cap = StrokeCap.Round)
        )
    }
}
