package com.kisisel.maruzkalma.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.kisisel.maruzkalma.domain.mascot.SnowPhase
import com.kisisel.maruzkalma.domain.mascot.WinterSnowEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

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
 * LTPO & LITTLE çekirdek dostu tasarım:
 * - Boşta sıfır kare çizimi: göz kırpma yalnızca 3–5 sn aralıklarla tetiklenir, bitince tamamen durur.
 * - Uygulama arka plana inince (`ON_STOP`) tüm animasyon coroutine'leri durur.
 * - `swipeProgressProvider` ve `eyeOrbitDegreesProvider` yalnızca DrawScope / snapshotFlow içinde okunur
 *   (sekme kaydırırken sıfır Recomposition).
 * - Tüm `Path` nesneleri `remember` ile önbelleğe alınıp kare başında `.reset()` edilir (sıfır GC çöpü).
 */
@Composable
fun KokinaMascot(
    mood: KokinaMood,
    modifier: Modifier = Modifier,
    eyeOrbitDegreesProvider: () -> Float = { 0f },
    swipeProgressProvider: () -> Float = { 0f },
    pagePositionProvider: () -> Float = { 0f },
    isScrollingProvider: () -> Boolean = { false },
    activeTabIndex: Int = 0,
    gravityTargetDegProvider: () -> Float = { 0f },
    shakeSignalProvider: () -> Int = { 0 },
    snowEnabled: Boolean = false,
    reduceMotion: Boolean = false
) {
    // Off-Day kapalıyken Odak sekmesinde (2) kararlı FOCUSED bakışa geçer
    val effectiveMood = if (mood == KokinaMood.CALM && activeTabIndex == 2) {
        KokinaMood.FOCUSED
    } else {
        mood
    }

    var isForeground by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { isForeground = true }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { isForeground = false }

    val bodyTiltState = remember { mutableFloatStateOf(0f) }
    val leafSwingState = remember { mutableFloatStateOf(0f) }
    val gravityLeafState = remember { mutableFloatStateOf(0f) }
    val eyeSwipeState = remember { mutableFloatStateOf(0f) }
    val blinkAnim = remember { Animatable(0f) }

    val snowEngine = remember { WinterSnowEngine() }
    val snowDepthState = remember { mutableFloatStateOf(0f) }
    val snowFrameTick = remember { mutableLongStateOf(0L) }
    val swipeShedSignal = remember { mutableIntStateOf(0) }

    // LTPO & LITTLE çekirdek dostu yay fiziği:
    // Yalnızca pagerState.isScrollInProgress == true iken uyanır, bırakılınca yay sönümlenene kadar
    // çalışır ve sıfıra oturduğu anda döngüyü tamamen durdurur (boşta 0 FPS).
    LaunchedEffect(isForeground) {
        if (!isForeground) {
            bodyTiltState.floatValue = 0f
            leafSwingState.floatValue = 0f
            eyeSwipeState.floatValue = 0f
            return@LaunchedEffect
        }

        while (isActive) {
            snapshotFlow { isScrollingProvider() }.first { it }

            var prevPos = pagePositionProvider()
            var lastFrameNanos = 0L
            var lastSwipeShedMs = 0L
            var leafAngle = leafSwingState.floatValue
            var leafVel = 0f
            var bodyAngle = bodyTiltState.floatValue
            var bodyVel = 0f
            var eyeOffset = eyeSwipeState.floatValue
            var eyeVel = 0f

            var settled = false
            while (isActive && !settled) {
                withFrameNanos { frameNanos ->
                    val dt = if (lastFrameNanos == 0L) {
                        0.016f
                    } else {
                        ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.004f, 0.05f)
                    }
                    lastFrameNanos = frameNanos

                    val scrolling = isScrollingProvider()
                    val pos = pagePositionProvider()
                    val boundedSwipe = swipeProgressProvider().coerceIn(-1f, 1f)
                    val delta = pos - prevPos
                    prevPos = pos

                    if (snowEnabled && !reduceMotion && abs(delta / dt) > 1.8f) {
                        val nowMs = frameNanos / 1_000_000L
                        if (nowMs - lastSwipeShedMs >= 250L) {
                            lastSwipeShedMs = nowMs
                            swipeShedSignal.intValue += 1
                        }
                    }

                    val leafTarget: Float
                    val bodyTarget: Float
                    val eyeTarget: Float
                    if (scrolling) {
                        leafVel += (-delta * 340f).coerceIn(-180f, 180f)
                        leafTarget = (-boundedSwipe * 14f).coerceIn(-16f, 16f)
                        bodyTarget = (boundedSwipe * 12f).coerceIn(-12f, 12f)
                        eyeTarget = (boundedSwipe * 3.6f).coerceIn(-3.6f, 3.6f)
                    } else {
                        leafTarget = 0f
                        bodyTarget = 0f
                        eyeTarget = 0f
                    }

                    // Semi-implicit Euler yay sönümleme
                    val leafAccel = 210f * (leafTarget - leafAngle) - 11f * leafVel
                    leafVel += leafAccel * dt
                    leafAngle = (leafAngle + leafVel * dt).coerceIn(-32f, 32f)

                    val bodyAccel = 240f * (bodyTarget - bodyAngle) - 19f * bodyVel
                    bodyVel += bodyAccel * dt
                    bodyAngle = (bodyAngle + bodyVel * dt).coerceIn(-15f, 15f)

                    val eyeAccel = 220f * (eyeTarget - eyeOffset) - 18f * eyeVel
                    eyeVel += eyeAccel * dt
                    eyeOffset = (eyeOffset + eyeVel * dt).coerceIn(-4.2f, 4.2f)

                    leafSwingState.floatValue = leafAngle
                    bodyTiltState.floatValue = bodyAngle
                    eyeSwipeState.floatValue = eyeOffset

                    settled = !scrolling &&
                        abs(leafAngle) < 0.05f && abs(leafVel) < 0.5f &&
                        abs(bodyAngle) < 0.05f && abs(bodyVel) < 0.5f &&
                        abs(eyeOffset) < 0.02f && abs(eyeVel) < 0.2f
                }
            }

            bodyTiltState.floatValue = 0f
            leafSwingState.floatValue = 0f
            eyeSwipeState.floatValue = 0f
        }
    }

    // Tek sensörlü yerçekimi yaprak sarkaç yayı (LTPO uyumlu: hedefe oturunca tamamen uyur).
    LaunchedEffect(isForeground, reduceMotion) {
        if (!isForeground || reduceMotion) {
            gravityLeafState.floatValue = 0f
            return@LaunchedEffect
        }

        while (isActive) {
            val initialTarget = snapshotFlow { gravityTargetDegProvider() }
                .first { abs(it - gravityLeafState.floatValue) >= 0.5f }

            var angle = gravityLeafState.floatValue
            var vel = 0f
            var lastFrameNanos = 0L
            var settled = false
            var currentTarget = initialTarget

            while (isActive && !settled) {
                withFrameNanos { frameNanos ->
                    val dt = if (lastFrameNanos == 0L) {
                        0.016f
                    } else {
                        ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.004f, 0.05f)
                    }
                    lastFrameNanos = frameNanos
                    currentTarget = gravityTargetDegProvider().coerceIn(-28f, 28f)

                    val accel = 125f * (currentTarget - angle) - 14f * vel
                    vel += accel * dt
                    angle = (angle + vel * dt).coerceIn(-28f, 28f)
                    gravityLeafState.floatValue = angle

                    settled = abs(currentTarget - angle) < 0.08f && abs(vel) < 0.4f
                }
            }
            gravityLeafState.floatValue = currentTarget
        }
    }

    // "Yağ–Birik–Dur" kış karı efekt döngüsü (LTPO uyumlu: yalnızca aktifken kare çizer).
    LaunchedEffect(isForeground, snowEnabled, reduceMotion) {
        if (!isForeground || !snowEnabled || reduceMotion) {
            snowEngine.reset()
            snowDepthState.floatValue = 0f
            snowFrameTick.longValue += 1L
            return@LaunchedEffect
        }

        suspend fun runSnowFramesUntilIdle() {
            var lastFrameNanos = 0L
            while (isActive && snowEngine.isAnimating) {
                withFrameNanos { frameNanos ->
                    val dt = if (lastFrameNanos == 0L) {
                        0.016f
                    } else {
                        ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.004f, 0.05f)
                    }
                    lastFrameNanos = frameNanos
                    snowEngine.step(dt)
                    snowDepthState.floatValue = snowEngine.snowDepth
                    snowFrameTick.longValue = frameNanos
                }
            }
        }

        var lastShake = shakeSignalProvider()
        var lastSwipe = swipeShedSignal.intValue

        snowEngine.startBurst()
        runSnowFramesUntilIdle()

        while (isActive) {
            val trigger: Pair<Int, Int>? = if (snowEngine.needsResnowAfterDelay) {
                withTimeoutOrNull(3_500L) {
                    snapshotFlow { shakeSignalProvider() to swipeShedSignal.intValue }
                        .first { (s, w) -> s != lastShake || w != lastSwipe }
                }
            } else {
                snapshotFlow { shakeSignalProvider() to swipeShedSignal.intValue }
                    .first { (s, w) -> s != lastShake || w != lastSwipe }
            }

            if (trigger == null) {
                snowEngine.startBurst()
                runSnowFramesUntilIdle()
            } else {
                val (newShake, newSwipe) = trigger
                val intensity = if (newShake != lastShake) 1.25f else 0.9f
                lastShake = newShake
                lastSwipe = newSwipe
                snowEngine.triggerShed(intensity)
                snowDepthState.floatValue = snowEngine.snowDepth
                snowFrameTick.longValue += 1L
                runSnowFramesUntilIdle()
            }
        }
    }

    val canBlink = effectiveMood == KokinaMood.CALM || effectiveMood == KokinaMood.EMPATHETIC

    // LTPO uyumlu göz kırpma: 3–5 sn rastgele aralıklarla bir kez kırpar, sonra tamamen uyur.
    LaunchedEffect(canBlink, isForeground) {
        if (!canBlink || !isForeground) {
            blinkAnim.snapTo(0f)
            return@LaunchedEffect
        }
        while (isActive) {
            delay(Random.nextLong(3_000L, 5_001L))
            blinkAnim.animateTo(1f, tween(durationMillis = 130, easing = FastOutSlowInEasing))
            blinkAnim.animateTo(0f, tween(durationMillis = 130, easing = FastOutSlowInEasing))
        }
    }

    // Sıfır bellek çöpü için önbellekli Path örnekleri
    val leftLeafPath = remember { Path() }
    val rightLeafPath = remember { Path() }
    val eyeArcPath = remember { Path() }
    val eyeClipPath = remember { Path() }
    val mouthPath = remember { Path() }
    val topSnowCapPath = remember { Path() }
    val leftLeafSnowPath = remember { Path() }
    val rightLeafSnowPath = remember { Path() }

    val isRotten = effectiveMood == KokinaMood.ROTTEN
    val berryColor = if (isRotten) Color(0xFF7A3535) else Color(0xFFDC2626)
    val rottenSpotColor = Color(0xFF4F2020)
    val inkBlack = Color(0xFF14181C)
    val eyeWhite = Color(0xFFFFFFFF)
    val snowWhite = Color(0xFFF8FAFC)
    val leafColor = if (isRotten) Color(0xFF6E683B) else Color(0xFF2EB872)

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val s = minOf(w, h) / 100f

        fun px(v: Float) = v * s

        val bodyTiltDeg = bodyTiltState.floatValue
        val leafSwingDeg = (leafSwingState.floatValue + gravityLeafState.floatValue).coerceIn(-38f, 38f)
        val eyeSwipeUnits = eyeSwipeState.floatValue
        val snowDepth = if (snowEnabled && !reduceMotion) snowDepthState.floatValue else 0f
        @Suppress("UNUSED_VARIABLE")
        val frameTick = snowFrameTick.longValue
        val blink = if (canBlink) blinkAnim.value else 0f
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

            leftLeafPath.reset()
            leftLeafPath.moveTo(px(50f), px(82.5f))
            leftLeafPath.lineTo(px(40f), px(75.5f))
            leftLeafPath.lineTo(px(36f), px(79.5f))
            leftLeafPath.lineTo(px(27f), px(76.5f))
            leftLeafPath.lineTo(px(25f), px(81.0f))
            leftLeafPath.lineTo(px(16f), px(84.0f))
            leftLeafPath.lineTo(px(25f), px(87.0f))
            leftLeafPath.lineTo(px(27f), px(91.5f))
            leftLeafPath.lineTo(px(36f), px(88.5f))
            leftLeafPath.lineTo(px(40f), px(92.5f))
            leftLeafPath.lineTo(px(50f), px(85.5f))
            leftLeafPath.close()

            rightLeafPath.reset()
            rightLeafPath.moveTo(px(50f), px(82.5f))
            rightLeafPath.lineTo(px(60f), px(75.5f))
            rightLeafPath.lineTo(px(64f), px(79.5f))
            rightLeafPath.lineTo(px(73f), px(76.5f))
            rightLeafPath.lineTo(px(75f), px(81.0f))
            rightLeafPath.lineTo(px(84f), px(84.0f))
            rightLeafPath.lineTo(px(75f), px(87.0f))
            rightLeafPath.lineTo(px(73f), px(91.5f))
            rightLeafPath.lineTo(px(64f), px(88.5f))
            rightLeafPath.lineTo(px(60f), px(92.5f))
            rightLeafPath.lineTo(px(50f), px(85.5f))
            rightLeafPath.close()

            if (isRotten) {
                val rottenPivot = Offset(px(50f), px(84f))
                rotate(degrees = -14f, pivot = rottenPivot) {
                    drawPath(path = leftLeafPath, color = leafColor)
                }
                rotate(degrees = 14f, pivot = rottenPivot) {
                    drawPath(path = rightLeafPath, color = leafColor)
                }
            } else {
                drawPath(path = leftLeafPath, color = leafColor)
                drawPath(path = rightLeafPath, color = leafColor)

                if (snowDepth > 0.02f) {
                    val capThickness = 1.1f + 1.6f * snowDepth
                    leftLeafSnowPath.reset()
                    leftLeafSnowPath.moveTo(px(47f), px(81.5f))
                    leftLeafSnowPath.lineTo(px(40f), px(75.5f))
                    leftLeafSnowPath.lineTo(px(36f), px(79.5f))
                    leftLeafSnowPath.lineTo(px(27f), px(76.5f))
                    leftLeafSnowPath.lineTo(px(25f), px(81.0f))
                    leftLeafSnowPath.lineTo(px(17f), px(83.6f))
                    leftLeafSnowPath.lineTo(px(25f), px(81.0f + capThickness))
                    leftLeafSnowPath.lineTo(px(27f), px(76.5f + capThickness))
                    leftLeafSnowPath.lineTo(px(36f), px(79.5f + capThickness))
                    leftLeafSnowPath.lineTo(px(40f), px(75.5f + capThickness))
                    leftLeafSnowPath.close()
                    drawPath(path = leftLeafSnowPath, color = snowWhite)

                    rightLeafSnowPath.reset()
                    rightLeafSnowPath.moveTo(px(53f), px(81.5f))
                    rightLeafSnowPath.lineTo(px(60f), px(75.5f))
                    rightLeafSnowPath.lineTo(px(64f), px(79.5f))
                    rightLeafSnowPath.lineTo(px(73f), px(76.5f))
                    rightLeafSnowPath.lineTo(px(75f), px(81.0f))
                    rightLeafSnowPath.lineTo(px(83f), px(83.6f))
                    rightLeafSnowPath.lineTo(px(75f), px(81.0f + capThickness))
                    rightLeafSnowPath.lineTo(px(73f), px(76.5f + capThickness))
                    rightLeafSnowPath.lineTo(px(64f), px(79.5f + capThickness))
                    rightLeafSnowPath.lineTo(px(60f), px(75.5f + capThickness))
                    rightLeafSnowPath.close()
                    drawPath(path = rightLeafSnowPath, color = snowWhite)
                }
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

                if (snowDepth > 0.02f) {
                    val capDrop = px(3.0f + 5.0f * snowDepth)
                    topSnowCapPath.reset()
                    topSnowCapPath.moveTo(px(23f), px(21.5f))
                    topSnowCapPath.cubicTo(
                        px(32f), px(6.5f),
                        px(68f), px(6.5f),
                        px(77f), px(21.5f)
                    )
                    topSnowCapPath.cubicTo(
                        px(67f), px(15.5f) + capDrop,
                        px(59f), px(12.5f) + capDrop * 0.7f,
                        px(50f), px(14.5f) + capDrop
                    )
                    topSnowCapPath.cubicTo(
                        px(41f), px(12.5f) + capDrop * 0.7f,
                        px(33f), px(15.5f) + capDrop,
                        px(23f), px(21.5f)
                    )
                    topSnowCapPath.close()
                    drawPath(path = topSnowCapPath, color = snowWhite)
                }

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
                        for (idx in 0..1) {
                            val center = if (idx == 0) leftEyeCenter else rightEyeCenter
                            eyeArcPath.reset()
                            eyeArcPath.moveTo(center.x - px(4.8f), center.y + px(1.5f))
                            eyeArcPath.quadraticTo(
                                center.x,
                                center.y - px(4.6f),
                                center.x + px(4.8f),
                                center.y + px(1.5f)
                            )
                            drawPath(
                                path = eyeArcPath,
                                color = inkBlack,
                                style = Stroke(width = px(2.8f), cap = StrokeCap.Round)
                            )
                        }
                    }

                    KokinaMood.SLEEPY -> {
                        for (idx in 0..1) {
                            val center = if (idx == 0) leftEyeCenter else rightEyeCenter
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
                        for (idx in 0..1) {
                            val center = if (idx == 0) leftEyeCenter else rightEyeCenter
                            val offsetDx = if (idx == 0) px(-1.2f) else px(1.4f)
                            drawCircle(
                                color = inkBlack,
                                radius = px(3.1f),
                                center = Offset(center.x + offsetDx, center.y + px(2.4f))
                            )
                            eyeClipPath.reset()
                            eyeClipPath.addOval(Rect(center = center, radius = innerEyeRadius))
                            clipPath(eyeClipPath, ClipOp.Intersect) {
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

                        for (idx in 0..1) {
                            val center = if (idx == 0) leftEyeCenter else rightEyeCenter
                            val pupilCenter = Offset(center.x + dx, center.y + dy)
                            drawCircle(color = inkBlack, radius = pupilRadius, center = pupilCenter)
                            drawCircle(
                                color = eyeWhite,
                                radius = px(1.55f),
                                center = Offset(pupilCenter.x + px(1.65f), pupilCenter.y - px(1.65f))
                            )
                        }

                        if (effectiveMood == KokinaMood.FOCUSED) {
                            for (idx in 0..1) {
                                val center = if (idx == 0) leftEyeCenter else rightEyeCenter
                                val tilt = if (idx == 0) px(0.7f) else px(-0.7f)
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
                            for (idx in 0..1) {
                                val center = if (idx == 0) leftEyeCenter else rightEyeCenter
                                eyeClipPath.reset()
                                eyeClipPath.addOval(Rect(center = center, radius = innerEyeRadius))
                                clipPath(eyeClipPath, ClipOp.Intersect) {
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

                mouthPath.reset()
                when (effectiveMood) {
                    KokinaMood.FOCUSED -> {
                        mouthPath.moveTo(px(46f), px(57.5f))
                        mouthPath.lineTo(px(54f), px(57.5f))
                    }
                    KokinaMood.EMPATHETIC -> {
                        mouthPath.moveTo(px(45.5f), px(57.5f))
                        mouthPath.quadraticTo(px(50f), px(59.8f), px(54.5f), px(57.5f))
                    }
                    KokinaMood.PROUD -> {
                        mouthPath.moveTo(px(44f), px(55.5f))
                        mouthPath.quadraticTo(px(50f), px(62.5f), px(56f), px(55.5f))
                    }
                    KokinaMood.ROTTEN -> {
                        mouthPath.moveTo(px(43.5f), px(61.5f))
                        mouthPath.cubicTo(
                            px(46.5f), px(56.5f),
                            px(53.5f), px(56.5f),
                            px(56.5f), px(61.5f)
                        )
                    }
                    else -> {
                        mouthPath.moveTo(px(45f), px(56.5f))
                        mouthPath.quadraticTo(px(50f), px(61.5f), px(55f), px(56.5f))
                    }
                }
                drawPath(
                    path = mouthPath,
                    color = inkBlack,
                    style = Stroke(width = px(2.8f), cap = StrokeCap.Round)
                )
            }
        }

        if (snowEnabled && !reduceMotion && snowEngine.activeParticleCount > 0) {
            for (i in 0 until snowEngine.maxParticles) {
                val life = snowEngine.life[i]
                if (life > 0f) {
                    val maxL = snowEngine.maxLife[i].coerceAtLeast(0.01f)
                    val scaleRatio = (life / maxL).coerceIn(0f, 1f)
                    drawCircle(
                        color = snowWhite,
                        radius = px(snowEngine.radius[i] * scaleRatio),
                        center = Offset(px(snowEngine.px[i]), px(snowEngine.py[i]))
                    )
                }
            }
        }
    }
}
