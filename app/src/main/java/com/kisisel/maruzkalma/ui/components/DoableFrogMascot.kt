package com.kisisel.maruzkalma.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlinx.coroutines.delay

enum class FrogMood {
    CALM,
    PROUD,
    FOCUSED,
    SLEEPY,
    EMPATHETIC
}

@Composable
fun DoableFrogMascot(
    mood: FrogMood,
    modifier: Modifier = Modifier
) {
    var isBlinking by remember(mood) { mutableStateOf(false) }

    LaunchedEffect(mood) {
        if (mood == FrogMood.CALM || mood == FrogMood.EMPATHETIC) {
            while (true) {
                delay(4_200L)
                isBlinking = true
                delay(150L)
                isBlinking = false
            }
        } else {
            isBlinking = false
        }
    }

    val bodyInk = Color(0xFF121619)
    val bodyRim = Color(0xFF2B333A)
    val eyeWhite = Color(0xFFFFFFFF)
    val emerald = Color(0xFF2EB872)

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val s = minOf(w, h) / 100f

        fun px(v: Float) = v * s

        // Kurbağa gövde + alın köprüsü
        val bodyPath = Path().apply {
            moveTo(px(14f), px(88f))
            cubicTo(
                px(15f), px(64f),
                px(20f), px(51f),
                px(25f), px(44f)
            )
            cubicTo(
                px(30f), px(31f),
                px(40f), px(28f),
                px(50f), px(28f)
            )
            cubicTo(
                px(60f), px(28f),
                px(70f), px(31f),
                px(75f), px(44f)
            )
            cubicTo(
                px(80f), px(51f),
                px(85f), px(64f),
                px(86f), px(88f)
            )
            close()
        }

        val leftEyeCenter = Offset(px(28f), px(36f))
        val rightEyeCenter = Offset(px(72f), px(36f))
        val outerEyeRadius = px(18.5f)
        val innerEyeRadius = px(14.2f)

        // Koyu zeminde siluetin kaybolmaması için ince rim
        drawCircle(
            color = bodyRim,
            radius = outerEyeRadius + px(1.5f),
            center = leftEyeCenter
        )
        drawCircle(
            color = bodyRim,
            radius = outerEyeRadius + px(1.5f),
            center = rightEyeCenter
        )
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

        when {
            isBlinking -> {
                listOf(leftEyeCenter, rightEyeCenter).forEach { center ->
                    drawLine(
                        color = bodyInk,
                        start = Offset(center.x - px(7f), center.y),
                        end = Offset(center.x + px(7f), center.y),
                        strokeWidth = px(3.2f),
                        cap = StrokeCap.Round
                    )
                }
            }

            mood == FrogMood.PROUD -> {
                // Mutlu yarım ay gözler
                listOf(leftEyeCenter, rightEyeCenter).forEach { center ->
                    val arcPath = Path().apply {
                        moveTo(center.x - px(7.5f), center.y + px(2f))
                        quadraticTo(
                            center.x,
                            center.y - px(7f),
                            center.x + px(7.5f),
                            center.y + px(2f)
                        )
                    }
                    drawPath(
                        path = arcPath,
                        color = bodyInk,
                        style = Stroke(width = px(3.6f), cap = StrokeCap.Round)
                    )
                }
            }

            mood == FrogMood.SLEEPY -> {
                // Yarı kapalı dingin göz kapakları + sakin göz bebeği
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

            mood == FrogMood.FOCUSED -> {
                // Hafif kısık kararlı bakış
                listOf(leftEyeCenter, rightEyeCenter).forEachIndexed { index, center ->
                    val pupilCenter = Offset(center.x + px(1.5f), center.y + px(0.5f))
                    drawCircle(color = bodyInk, radius = px(6.2f), center = pupilCenter)
                    drawCircle(
                        color = eyeWhite,
                        radius = px(2.1f),
                        center = Offset(pupilCenter.x + px(2.4f), pupilCenter.y - px(2.4f))
                    )
                    val lidYOffset = if (index == 0) px(2f) else px(-2f)
                    drawLine(
                        color = bodyInk,
                        start = Offset(center.x - px(10f), center.y - px(6f) - lidYOffset * 0.4f),
                        end = Offset(center.x + px(10f), center.y - px(6f) + lidYOffset * 0.4f),
                        strokeWidth = px(3.4f),
                        cap = StrokeCap.Round
                    )
                }
            }

            else -> {
                // CALM & EMPATHETIC: referans görseldeki sağ-yukarı bakan parlama çentikli gözler
                val dx = if (mood == FrogMood.EMPATHETIC) 0f else px(1.8f)
                val dy = if (mood == FrogMood.EMPATHETIC) px(1f) else px(-1.2f)
                listOf(leftEyeCenter, rightEyeCenter).forEach { center ->
                    val pupilCenter = Offset(center.x + dx, center.y + dy)
                    drawCircle(color = bodyInk, radius = px(6.2f), center = pupilCenter)
                    drawCircle(
                        color = eyeWhite,
                        radius = px(2.3f),
                        center = Offset(pupilCenter.x + px(2.6f), pupilCenter.y - px(2.5f))
                    )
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
