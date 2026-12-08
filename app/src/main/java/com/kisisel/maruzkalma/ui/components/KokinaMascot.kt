package com.kisisel.maruzkalma.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

enum class KokinaMood {
    CALM,
    PROUD,
    FOCUSED,
    SLEEPY,
    EMPATHETIC,
    ROTTEN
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
    eyeOrbitDegreesProvider: () -> Float = { 0f },
    swipeProgress: Float = 0f,
    activeTabIndex: Int = 0
) {
    // Off-Day kapalıyken Odak sekmesinde (2) kararlı FOCUSED bakışa geçer
    val effectiveMood = if (mood == KokinaMood.CALM && activeTabIndex == 2) {
        KokinaMood.FOCUSED
    } else {
        mood
    }

    val boundedSwipe = swipeProgress.coerceIn(-1f, 1f)

    // Gövde salınımı (±12° rotasyon) + ikincil yaylı yaprak ataleti + yatay göz takibi
    val bodyTiltDeg by animateFloatAsState(
        targetValue = boundedSwipe * 12f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium),
        label = "kokina_body_tilt"
    )
    val leafSwingDeg by animateFloatAsState(
        targetValue = -boundedSwipe * 18f,
        animationSpec = spring(dampingRatio = 0.42f, stiffness = Spring.StiffnessLow),
        label = "kokina_leaf_inertia"
    )
    val eyeSwipeUnits by animateFloatAsState(
        targetValue = boundedSwipe * 3.6f,
        animationSpec = spring(dampingRatio = 0.56f, stiffness = Spring.StiffnessMediumLow),
        label = "kokina_eye_track"
    )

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
    val canBlink = effectiveMood == KokinaMood.CALM || effectiveMood == KokinaMood.EMPATHETIC

    val isRotten = effectiveMood == KokinaMood.ROTTEN
    val berryColor = if (isRotten) Color(0xFF7A3535) else Color(0xFFDC2626)
    val rottenSpotColor = Color(0xFF4F2020)
    val inkBlack = Color(0xFF14181C)
    val eyeWhite = Color(0xFFFFFFFF)
    val leafColor = if (isRotten) Color(0xFF6E683B) else Color(0xFF2EB872)

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val s = minOf(w, h) / 100f

        fun px(v: Float) = v * s

        val blink = if (canBlink) blinkState.value else 0f
        val orbitDegrees = eyeOrbitDegreesProvider()
        val berryCenter = Offset(px(50f), px(42f))
        val leafPivot = Offset(px(50f), px(78f))

        // 1 & 2. Sap & Papyon Yapraklar (ikincil yay ataletiyle salınır)
        rotate(degrees = leafSwingDeg, pivot = leafPivot) {
            drawLine(
                color = leafColor,
                start = Offset(px(50f), px(74f)),
                end = Offset(px(50f), px(87f)),
                strokeWidth = px(5.6f),
                cap = StrokeCap.Round
            )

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
            if (isRotten) {
                val rottenPivot = Offset(px(50f), px(84f))
                rotate(degrees = -14f, pivot = rottenPivot) {
                    drawPath(path = leftLeaf, color = leafColor)
                }
                rotate(degrees = 14f, pivot = rottenPivot) {
                    drawPath(path = rightLeaf, color = leafColor)
                }
            } else {
                drawPath(path = leftLeaf, color = leafColor)
                drawPath(path = rightLeaf, color = leafColor)
            }
        }

        // 3, 4, 5. Gövde + Yüz (kaydırma ivmesiyle hafif eğim + squash-stretch)
        val squashAmt = abs(bodyTiltDeg) / 12f
        val sx = 1f + (squashAmt * 0.045f)
        val sy = 1f - (squashAmt * 0.035f)

        rotate(degrees = bodyTiltDeg, pivot = berryCenter) {
            scale(scaleX = sx, scaleY = sy, pivot = berryCenter) {
                val berryRadius = px(34f)
                drawCircle(color = berryColor, radius = berryRadius, center = berryCenter)

                if (isRotten) {
                    drawCircle(
                        color = rottenSpotColor,
                        radius = px(4.6f),
                        center = Offset(px(29f), px(57f))
                    )
                    drawCircle(
                        color = rottenSpotColor,
                        radius = px(3.4f),
                        center = Offset(px(68f), px(23f))
                    )
                }

                val leftEyeCenter = Offset(px(37f), px(40f))
                val rightEyeCenter = Offset(px(63f), px(40f))
                val outerEyeRadius = px(11.4f)
                val innerEyeRadius = px(8.4f)
                val pupilRadius = px(4.1f)

                drawCircle(color = inkBlack, radius = outerEyeRadius, center = leftEyeCenter)
                drawCircle(color = inkBlack, radius = outerEyeRadius, center = rightEyeCenter)
                drawCircle(color = eyeWhite, radius = innerEyeRadius, center = leftEyeCenter)
                drawCircle(color = eyeWhite, radius = innerEyeRadius, center = rightEyeCenter)

                when (effectiveMood) {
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

                    KokinaMood.ROTTEN -> {
                        listOf(leftEyeCenter, rightEyeCenter).forEachIndexed { idx, center ->
                            val offsetDx = if (idx == 0) px(-1.2f) else px(1.4f)
                            drawCircle(
                                color = inkBlack,
                                radius = px(3.1f),
                                center = Offset(center.x + offsetDx, center.y + px(2.4f))
                            )
                            val clip = Path().apply {
                                addOval(Rect(center = center, radius = innerEyeRadius))
                            }
                            clipPath(clip, ClipOp.Intersect) {
                                val lidTilt = if (idx == 0) -10f else 10f
                                rotate(degrees = lidTilt, pivot = center) {
                                    drawRect(
                                        color = berryColor,
                                        topLeft = Offset(center.x - innerEyeRadius - px(2f), center.y - innerEyeRadius - px(2f)),
                                        size = Size(innerEyeRadius * 2f + px(4f), innerEyeRadius * 1.15f + px(2f))
                                    )
                                    drawLine(
                                        color = inkBlack,
                                        start = Offset(center.x - innerEyeRadius - px(1f), center.y + px(1.2f)),
                                        end = Offset(center.x + innerEyeRadius + px(1f), center.y + px(1.2f)),
                                        strokeWidth = px(2.6f),
                                        cap = StrokeCap.Round
                                    )
                                }
                            }
                        }
                    }

                    else -> {
                        val naturalDx: Float
                        val naturalDy: Float
                        when (effectiveMood) {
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

                        val dx = (radius * cos(angle) + px(eyeSwipeUnits)).coerceIn(-px(3.9f), px(3.9f))
                        val dy = radius * sin(angle)

                        listOf(leftEyeCenter, rightEyeCenter).forEach { center ->
                            val pupilCenter = Offset(center.x + dx, center.y + dy)
                            drawCircle(color = inkBlack, radius = pupilRadius, center = pupilCenter)
                            drawCircle(
                                color = eyeWhite,
                                radius = px(1.55f),
                                center = Offset(pupilCenter.x + px(1.65f), pupilCenter.y - px(1.65f))
                            )
                        }

                        if (effectiveMood == KokinaMood.FOCUSED) {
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

                val mouthPath = Path().apply {
                    when (effectiveMood) {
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
                        KokinaMood.ROTTEN -> {
                            moveTo(px(43.5f), px(61.5f))
                            cubicTo(
                                px(46.5f), px(56.5f),
                                px(53.5f), px(56.5f),
                                px(56.5f), px(61.5f)
                            )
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
    }
}
