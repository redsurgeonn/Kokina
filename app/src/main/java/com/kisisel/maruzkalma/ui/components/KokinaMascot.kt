package com.kisisel.maruzkalma.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.kisisel.maruzkalma.domain.mascot.PomPomPhysics
import com.kisisel.maruzkalma.domain.mascot.SpringAngleSolver
import com.kisisel.maruzkalma.domain.mascot.WinterSnowPolicy
import com.kisisel.maruzkalma.domain.mascot.edgeFadeAlpha
import com.kisisel.maruzkalma.domain.mascot.WinterSnowEngine
import com.kisisel.maruzkalma.ui.theme.LocalTactileColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

typealias KokinaMood = com.kisisel.maruzkalma.domain.mascot.KokinaMood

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
    wakeSignalProvider: () -> Int = { 0 },
    snowEnabled: Boolean = false,
    reduceMotion: Boolean = false
) {
    // Off-Day/Uyuyor/Gece/Gururlu dışındaki sakin/sabah durumları Odak sekmesinde (2) kararlı FOCUSED bakışa geçer
    val effectiveMood = if ((mood == KokinaMood.CALM || mood == KokinaMood.MORNING_FRESH) && activeTabIndex == 2) {
        KokinaMood.FOCUSED
    } else {
        mood
    }

    var isForeground by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { isForeground = true }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { isForeground = false }

    val bodyTiltState = remember { mutableFloatStateOf(0f) }
    val leafSwingState = remember { mutableFloatStateOf(0f) }
    val gravityLeafState = remember { mutableFloatStateOf(0f) }
    val eyeSwipeState = remember { mutableFloatStateOf(0f) }
    val sleepPhaseState = remember { mutableFloatStateOf(0f) }
    val blinkAnim = remember { Animatable(0f) }

    val snowEngine = remember { WinterSnowEngine() }
    val snowFrameTick = remember { mutableLongStateOf(0L) }
    val snowActivitySignal = remember { mutableIntStateOf(0) }
    val pomPomPhysics = remember { PomPomPhysics() }
    val pomPomAngleState = remember { mutableFloatStateOf(0f) }
    val pomPomImpulse = remember { FloatArray(1) }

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
                        ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.033f)
                    }
                    lastFrameNanos = frameNanos

                    val scrolling = isScrollingProvider()
                    val pos = pagePositionProvider()
                    val boundedSwipe = swipeProgressProvider().coerceIn(-1f, 1f)
                    val delta = pos - prevPos
                    prevPos = pos

                    if (snowEnabled && !reduceMotion && abs(delta / dt) > 0.4f) {
                        val windImp = (-delta / dt).coerceIn(-3f, 3f) * 0.28f
                        if (abs(delta / dt) > 1.2f && snowEngine.snowAccumulation > 0.08f) {
                            snowEngine.scatter(windImp, amount = 0.24f)
                        } else {
                            snowEngine.applyWind(windImp)
                        }
                        pomPomImpulse[0] += (-delta * 260f).coerceIn(-140f, 140f)
                        snowActivitySignal.intValue += 1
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

    // Tek sensörlü yerçekimi yaprak sarkaç yayı (60 FPS hız-koruyan iOS yay çözücüsü; hedefe oturunca 0 FPS uyur).
    val gravitySolver = remember { SpringAngleSolver(stiffness = 145f, dampingRatio = 0.82f, maxAngleDeg = 28f) }
    LaunchedEffect(isForeground, reduceMotion) {
        if (!isForeground || reduceMotion) {
            gravitySolver.reset()
            gravityLeafState.floatValue = 0f
            return@LaunchedEffect
        }

        while (isActive) {
            snapshotFlow { gravityTargetDegProvider() }
                .first { abs(it - gravitySolver.angleDeg) >= 0.5f || !gravitySolver.isSettled(it) }

            var lastFrameNanos = 0L
            var settled = false
            var currentTarget = gravityTargetDegProvider().coerceIn(-28f, 28f)

            while (isActive && !settled) {
                withFrameNanos { frameNanos ->
                    val dt = if (lastFrameNanos == 0L) {
                        0.016f
                    } else {
                        ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.033f)
                    }
                    lastFrameNanos = frameNanos
                    currentTarget = gravityTargetDegProvider().coerceIn(-28f, 28f)
                    gravitySolver.step(dt, currentTarget)
                    gravityLeafState.floatValue = gravitySolver.angleDeg
                    settled = gravitySolver.isSettled(currentTarget)
                }
            }
            gravityLeafState.floatValue = gravitySolver.angleDeg
        }
    }

    // Ponpon yay sarkacı (LTPO uyumlu: hedefe oturunca tamamen uyur).
    LaunchedEffect(isForeground, snowEnabled, reduceMotion) {
        pomPomPhysics.reset()
        pomPomAngleState.floatValue = 0f
        if (!isForeground || !snowEnabled || reduceMotion) return@LaunchedEffect

        var lastSig = snowActivitySignal.intValue
        while (isActive) {
            snapshotFlow { snowActivitySignal.intValue to gravityTargetDegProvider() }
                .first { (sig, g) -> sig != lastSig || !pomPomPhysics.isSettled(g) }
            lastSig = snowActivitySignal.intValue

            var lastFrameNanos = 0L
            var settled = false
            while (isActive && !settled) {
                withFrameNanos { frameNanos ->
                    val dt = if (lastFrameNanos == 0L) {
                        0.016f
                    } else {
                        ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.033f)
                    }
                    lastFrameNanos = frameNanos
                    val impulse = pomPomImpulse[0]
                    pomPomImpulse[0] = 0f
                    val g = gravityTargetDegProvider()
                    pomPomPhysics.step(dt, g, impulse)
                    pomPomAngleState.floatValue = pomPomPhysics.angleDeg
                    settled = pomPomPhysics.isSettled(g)
                }
            }
        }
    }

    // Mikro kar döngüsü: 60 FPS VSYNC akışı (dt <= 0.033f clamp), 16–18 sn hareketsizlikte sönüp 0 FPS uyku.
    LaunchedEffect(isForeground, snowEnabled, reduceMotion) {
        if (!snowEnabled || reduceMotion) {
            snowEngine.reset()
            snowFrameTick.longValue += 1L
            return@LaunchedEffect
        }
        if (!WinterSnowPolicy.shouldAnimateSnow(snowEnabled, isForeground, reduceMotion)) {
            return@LaunchedEffect
        }

        var lastTilt = gravityTargetDegProvider()
        var lastShake = shakeSignalProvider()
        var lastActivity = snowActivitySignal.intValue + wakeSignalProvider()
        snowEngine.wake()
        snowFrameTick.longValue += 1L

        while (isActive) {
            var lastFrameNanos = 0L
            while (isActive && snowEngine.isAnimating) {
                withFrameNanos { frameNanos ->
                    val dt = if (lastFrameNanos == 0L) {
                        0.016f
                    } else {
                        ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.033f)
                    }
                    lastFrameNanos = frameNanos
                    val tilt = gravityTargetDegProvider()
                    if (abs(tilt - lastTilt) >= 0.8f) {
                        snowEngine.applyWind((tilt - lastTilt) * 0.04f)
                        lastTilt = tilt
                    }
                    val shake = shakeSignalProvider()
                    val activity = snowActivitySignal.intValue + wakeSignalProvider()
                    if (shake != lastShake) {
                        lastShake = shake
                        val windDir = if (tilt >= 0f) 0.85f else -0.85f
                        snowEngine.scatter(windDir, amount = 0.35f)
                    } else if (activity != lastActivity) {
                        lastActivity = activity
                        snowEngine.wake()
                    }
                    snowEngine.step(dt, tilt)
                    snowFrameTick.longValue += 1L
                }
            }
            snowFrameTick.longValue += 1L

            snapshotFlow {
                Triple(
                    isScrollingProvider(),
                    gravityTargetDegProvider(),
                    shakeSignalProvider() + snowActivitySignal.intValue + wakeSignalProvider()
                )
            }.first { (scrolling, tilt, sig) ->
                scrolling || abs(tilt - lastTilt) >= 0.8f || sig != (lastShake + lastActivity)
            }
            lastTilt = gravityTargetDegProvider()
            val newShake = shakeSignalProvider()
            if (newShake != lastShake) {
                lastShake = newShake
                val windDir = if (lastTilt >= 0f) 0.85f else -0.85f
                snowEngine.scatter(windDir, amount = 0.35f)
            } else {
                snowEngine.wake()
            }
            lastActivity = snowActivitySignal.intValue + wakeSignalProvider()
        }
    }
    val canBlink = effectiveMood == KokinaMood.CALM ||
        effectiveMood == KokinaMood.MORNING_FRESH ||
        effectiveMood == KokinaMood.FOCUSED ||
        effectiveMood == KokinaMood.EMPATHETIC

    val moodSpring = spring<Float>(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
    val sleepClosedBlend by animateFloatAsState(
        targetValue = if (effectiveMood == KokinaMood.SLEEPY || effectiveMood == KokinaMood.SLEEPING) 1f else 0f,
        animationSpec = moodSpring,
        label = "kokina_sleep_blend"
    )
    val proudArcBlend by animateFloatAsState(
        targetValue = if (effectiveMood == KokinaMood.PROUD) 1f else 0f,
        animationSpec = moodSpring,
        label = "kokina_proud_blend"
    )
    val tiredLidDrop by animateFloatAsState(
        targetValue = if (effectiveMood == KokinaMood.NIGHT_TIRED) 0.52f else 0f,
        animationSpec = moodSpring,
        label = "kokina_tired_lid"
    )
    val browIntensity by animateFloatAsState(
        targetValue = if (effectiveMood == KokinaMood.FOCUSED) 1f else 0f,
        animationSpec = moodSpring,
        label = "kokina_brow_intensity"
    )
    val pupilScaleAnim by animateFloatAsState(
        targetValue = when (effectiveMood) {
            KokinaMood.MORNING_FRESH -> 1.14f
            KokinaMood.FOCUSED -> 1.04f
            KokinaMood.NIGHT_TIRED, KokinaMood.ROTTEN -> 0.85f
            else -> 1.0f
        },
        animationSpec = moodSpring,
        label = "kokina_pupil_scale"
    )
    val mouthHalfWidthAnim by animateFloatAsState(
        targetValue = when (effectiveMood) {
            KokinaMood.PROUD -> 6.2f
            KokinaMood.MORNING_FRESH -> 5.6f
            KokinaMood.FOCUSED -> 5.4f
            KokinaMood.CALM -> 5.0f
            KokinaMood.EMPATHETIC -> 4.5f
            KokinaMood.NIGHT_TIRED -> 3.6f
            KokinaMood.SLEEPING -> 3.2f
            KokinaMood.SLEEPY -> 3.6f
            KokinaMood.ROTTEN -> 6.5f
        },
        animationSpec = moodSpring,
        label = "kokina_mouth_w"
    )
    val mouthBaseYAnim by animateFloatAsState(
        targetValue = when (effectiveMood) {
            KokinaMood.PROUD -> 55.5f
            KokinaMood.MORNING_FRESH -> 56.0f
            KokinaMood.CALM -> 56.5f
            KokinaMood.FOCUSED -> 56.8f
            KokinaMood.EMPATHETIC -> 57.5f
            KokinaMood.SLEEPY -> 58.0f
            KokinaMood.SLEEPING -> 58.2f
            KokinaMood.NIGHT_TIRED -> 58.4f
            KokinaMood.ROTTEN -> 61.5f
        },
        animationSpec = moodSpring,
        label = "kokina_mouth_base_y"
    )
    val mouthControlYAnim by animateFloatAsState(
        targetValue = when (effectiveMood) {
            KokinaMood.PROUD -> 63.0f
            KokinaMood.MORNING_FRESH -> 62.2f
            KokinaMood.CALM -> 61.5f
            KokinaMood.FOCUSED -> 61.6f
            KokinaMood.SLEEPY -> 60.2f
            KokinaMood.SLEEPING -> 59.8f
            KokinaMood.EMPATHETIC -> 59.8f
            KokinaMood.NIGHT_TIRED -> 59.0f
            KokinaMood.ROTTEN -> 56.5f
        },
        animationSpec = moodSpring,
        label = "kokina_mouth_ctrl_y"
    )

    // Gece uyuma (~4 sn nefes esnemesi + süzülen z harfleri); yalnızca SLEEPING modunda aktif.
    LaunchedEffect(effectiveMood == KokinaMood.SLEEPING, isForeground, reduceMotion) {
        if (effectiveMood != KokinaMood.SLEEPING || !isForeground || reduceMotion) {
            sleepPhaseState.floatValue = 0f
            return@LaunchedEffect
        }
        var lastFrameNanos = 0L
        while (isActive) {
            withFrameNanos { frameNanos ->
                val dt = if (lastFrameNanos == 0L) {
                    0.016f
                } else {
                    ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.033f)
                }
                lastFrameNanos = frameNanos
                sleepPhaseState.floatValue = (sleepPhaseState.floatValue + dt) % 144.0f
            }
        }
    }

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
    val beanieCrownPath = remember { Path() }
    val beanieFoldPath = remember { Path() }
    val beanieCuffPath = remember { Path() }
    val beanieSnowPath = remember { Path() }
    val leftLeafSnowPath = remember { Path() }
    val rightLeafSnowPath = remember { Path() }
    val zPath = remember { Path() }

    val tactile = LocalTactileColors.current
    val isLightTheme = tactile.background.red > 0.5f
    val isRotten = effectiveMood == KokinaMood.ROTTEN
    val berryColor = if (isRotten) Color(0xFF7A3535) else Color(0xFFDC2626)
    val rottenSpotColor = Color(0xFF4F2020)
    val inkBlack = Color(0xFF14181C)
    val eyeWhite = Color(0xFFFFFFFF)
    val snowFlakeColor = if (isLightTheme) Color(0xFF476685) else Color(0xFFFFFFFF)
    val sleepZColor = if (isLightTheme) Color(0xFF334155) else Color(0xFFE2E8F0)
    val snowAccumWhite = Color(0xFFFFFFFF)
    val snowAccumLightEdge = Color(0xFFCBD5E1)
    val beanieRed = Color(0xFFE11D2E)
    val beanieShadowRed = Color(0xFFB91C1C)
    val plushOffWhite = Color(0xFFF6F4EF)
    val leafColor = if (isRotten) Color(0xFF6E683B) else Color(0xFF2EB872)

    Canvas(modifier = modifier.graphicsLayer { clip = false }) {
        val w = size.width
        val h = size.height
        val s = minOf(w, h) / 100f

        fun px(v: Float) = v * s

        val bodyTiltDeg = bodyTiltState.floatValue
        val leafSwingDeg = (leafSwingState.floatValue + gravityLeafState.floatValue).coerceIn(-38f, 38f)
        val eyeSwipeUnits = eyeSwipeState.floatValue
        // Koşulsuz DrawScope state okuması: 0 recomposition ile kesin 60 FPS draw invalidation.
        val snowTick = snowFrameTick.longValue
        val snowDrawActive = snowEnabled && !reduceMotion && snowTick >= 0L
        val snowAcc = if (snowDrawActive) snowEngine.snowAccumulation else 0f
        val sleepPhase = sleepPhaseState.floatValue
        val isSleeping = effectiveMood == KokinaMood.SLEEPING
        val breathWave = if (isSleeping) sin(sleepPhase * (2f * PI.toFloat() / 4.0f)) else 0f
        val sleepScaleY = if (isSleeping) 1f + 0.04f * breathWave else 1f
        val sleepScaleX = if (isSleeping) 1f - 0.016f * breathWave else 1f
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

            val leafSnowThick = if (snowAcc > 0.01f) px(0.6f + 2.1f * snowAcc) else 0f
            val leafSnowColor = if (snowAcc > 0.01f) {
                snowAccumWhite.copy(alpha = (0.35f + 0.65f * snowAcc).coerceIn(0f, 1f))
            } else {
                Color.Transparent
            }
            if (leafSnowThick > 0f) {
                leftLeafSnowPath.reset()
                leftLeafSnowPath.moveTo(px(48f), px(81.1f))
                leftLeafSnowPath.lineTo(px(40f), px(75.5f))
                leftLeafSnowPath.lineTo(px(36f), px(79.5f))
                leftLeafSnowPath.lineTo(px(27f), px(76.5f))
                leftLeafSnowPath.lineTo(px(25f), px(81.0f))
                leftLeafSnowPath.lineTo(px(17.5f), px(83.5f))
                leftLeafSnowPath.quadraticTo(px(25f), px(79.5f) - leafSnowThick, px(27f), px(76.5f) - leafSnowThick)
                leftLeafSnowPath.lineTo(px(36f), px(79.5f) - leafSnowThick * 0.85f)
                leftLeafSnowPath.lineTo(px(40f), px(75.5f) - leafSnowThick)
                leftLeafSnowPath.quadraticTo(px(44.5f), px(77.5f) - leafSnowThick * 0.6f, px(48f), px(81.1f))
                leftLeafSnowPath.close()

                rightLeafSnowPath.reset()
                rightLeafSnowPath.moveTo(px(52f), px(81.1f))
                rightLeafSnowPath.lineTo(px(60f), px(75.5f))
                rightLeafSnowPath.lineTo(px(64f), px(79.5f))
                rightLeafSnowPath.lineTo(px(73f), px(76.5f))
                rightLeafSnowPath.lineTo(px(75f), px(81.0f))
                rightLeafSnowPath.lineTo(px(82.5f), px(83.5f))
                rightLeafSnowPath.quadraticTo(px(75f), px(79.5f) - leafSnowThick, px(73f), px(76.5f) - leafSnowThick)
                rightLeafSnowPath.lineTo(px(64f), px(79.5f) - leafSnowThick * 0.85f)
                rightLeafSnowPath.lineTo(px(60f), px(75.5f) - leafSnowThick)
                rightLeafSnowPath.quadraticTo(px(55.5f), px(77.5f) - leafSnowThick * 0.6f, px(52f), px(81.1f))
                rightLeafSnowPath.close()
            }

            if (isRotten) {
                val rottenPivot = Offset(px(50f), px(84f))
                rotate(degrees = -14f, pivot = rottenPivot) {
                    drawPath(path = leftLeafPath, color = leafColor)
                    if (leafSnowThick > 0f) drawPath(path = leftLeafSnowPath, color = leafSnowColor)
                }
                rotate(degrees = 14f, pivot = rottenPivot) {
                    drawPath(path = rightLeafPath, color = leafColor)
                    if (leafSnowThick > 0f) drawPath(path = rightLeafSnowPath, color = leafSnowColor)
                }
            } else {
                drawPath(path = leftLeafPath, color = leafColor)
                drawPath(path = rightLeafPath, color = leafColor)
                if (leafSnowThick > 0f) {
                    drawPath(path = leftLeafSnowPath, color = leafSnowColor)
                    drawPath(path = rightLeafSnowPath, color = leafSnowColor)
                    if (isLightTheme) {
                        val leafSnowStroke = Stroke(width = 0.7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        val edgeColor = snowAccumLightEdge.copy(alpha = (0.45f + 0.55f * snowAcc).coerceIn(0f, 1f))
                        drawPath(path = leftLeafSnowPath, color = edgeColor, style = leafSnowStroke)
                        drawPath(path = rightLeafSnowPath, color = edgeColor, style = leafSnowStroke)
                    }
                }
            }
        }

        // 3, 4, 5. Gövde + Yüz (kaydırma ivmesiyle hafif eğim + squash-stretch + SLEEPING nefes esnemesi)
        val squashAmt = abs(bodyTiltDeg) / 12f
        val sx = (1f + (squashAmt * 0.045f)) * sleepScaleX
        val sy = (1f - (squashAmt * 0.035f)) * sleepScaleY

        rotate(degrees = bodyTiltDeg, pivot = berryCenter) {
            scale(scaleX = sx, scaleY = sy, pivot = Offset(px(50f), px(72f))) {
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

                when {
                    isRotten -> {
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

                    proudArcBlend > 0.55f -> {
                        val arcAlpha = ((proudArcBlend - 0.55f) / 0.45f).coerceIn(0f, 1f)
                        for (idx in 0..1) {
                            val center = if (idx == 0) leftEyeCenter else rightEyeCenter
                            eyeArcPath.reset()
                            eyeArcPath.moveTo(center.x - px(4.8f), center.y + px(1.6f))
                            eyeArcPath.quadraticTo(
                                center.x,
                                center.y - px(4.8f),
                                center.x + px(4.8f),
                                center.y + px(1.6f)
                            )
                            drawPath(
                                path = eyeArcPath,
                                color = inkBlack.copy(alpha = arcAlpha),
                                style = Stroke(width = px(2.8f), cap = StrokeCap.Round)
                            )
                        }
                    }

                    sleepClosedBlend > 0.55f -> {
                        val sleepAlpha = ((sleepClosedBlend - 0.55f) / 0.45f).coerceIn(0f, 1f)
                        for (idx in 0..1) {
                            val center = if (idx == 0) leftEyeCenter else rightEyeCenter
                            // Huzurlu kapalı U dinlenme göz çizgisi
                            eyeArcPath.reset()
                            eyeArcPath.moveTo(center.x - px(4.6f), center.y - px(0.4f))
                            eyeArcPath.quadraticTo(
                                center.x,
                                center.y + px(4.2f),
                                center.x + px(4.6f),
                                center.y - px(0.4f)
                            )
                            drawPath(
                                path = eyeArcPath,
                                color = inkBlack.copy(alpha = sleepAlpha),
                                style = Stroke(width = px(2.7f), cap = StrokeCap.Round)
                            )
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
                            KokinaMood.NIGHT_TIRED -> {
                                naturalDx = 0f; naturalDy = px(1.5f)
                            }
                            KokinaMood.MORNING_FRESH -> {
                                naturalDx = px(0.8f); naturalDy = px(-1.0f)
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
                        val scaledPupilRadius = pupilRadius * pupilScaleAnim

                        for (idx in 0..1) {
                            val center = if (idx == 0) leftEyeCenter else rightEyeCenter
                            val pupilCenter = Offset(center.x + dx, center.y + dy)
                            drawCircle(color = inkBlack, radius = scaledPupilRadius, center = pupilCenter)
                            drawCircle(
                                color = eyeWhite,
                                radius = px(1.55f) * pupilScaleAnim,
                                center = Offset(pupilCenter.x + px(1.65f), pupilCenter.y - px(1.65f))
                            )
                            if (effectiveMood == KokinaMood.MORNING_FRESH) {
                                drawCircle(
                                    color = eyeWhite,
                                    radius = px(0.85f),
                                    center = Offset(pupilCenter.x - px(1.4f), pupilCenter.y + px(1.4f))
                                )
                            }
                        }

                        if (browIntensity > 0.02f) {
                            // Kararlı kaşlar göz çemberinin üstünde konumlanır; gözler tamamen açık ve keskindir.
                            val browAlpha = browIntensity.coerceIn(0f, 1f)
                            for (idx in 0..1) {
                                val center = if (idx == 0) leftEyeCenter else rightEyeCenter
                                val outerX = if (idx == 0) center.x - px(8.0f) else center.x + px(8.0f)
                                val innerX = if (idx == 0) center.x + px(6.8f) else center.x - px(6.8f)
                                val baseY = center.y - px(13.2f)
                                drawLine(
                                    color = inkBlack.copy(alpha = browAlpha),
                                    start = Offset(outerX, baseY - px(1.5f)),
                                    end = Offset(innerX, baseY + px(1.2f)),
                                    strokeWidth = px(2.6f),
                                    cap = StrokeCap.Round
                                )
                            }
                        }

                        // Gece yorgunu yarı inik göz kapağı veya anlık göz kırpma
                        val effectiveLid = maxOf(tiredLidDrop, blink)
                        if (effectiveLid > 0.005f) {
                            for (idx in 0..1) {
                                val center = if (idx == 0) leftEyeCenter else rightEyeCenter
                                eyeClipPath.reset()
                                eyeClipPath.addOval(Rect(center = center, radius = innerEyeRadius))
                                clipPath(eyeClipPath, ClipOp.Intersect) {
                                    val lidH = innerEyeRadius * 2f * effectiveLid.coerceIn(0f, 1f)
                                    drawRect(
                                        color = if (tiredLidDrop > blink) berryColor else inkBlack,
                                        topLeft = Offset(center.x - innerEyeRadius, center.y - innerEyeRadius),
                                        size = Size(innerEyeRadius * 2f, lidH)
                                    )
                                    if (tiredLidDrop > blink) {
                                        val lidY = center.y - innerEyeRadius + lidH
                                        drawLine(
                                            color = inkBlack,
                                            start = Offset(center.x - innerEyeRadius, lidY),
                                            end = Offset(center.x + innerEyeRadius, lidY),
                                            strokeWidth = px(2.4f),
                                            cap = StrokeCap.Round
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                mouthPath.reset()
                if (isRotten) {
                    mouthPath.moveTo(px(43.5f), px(61.5f))
                    mouthPath.cubicTo(
                        px(46.5f), px(56.5f),
                        px(53.5f), px(56.5f),
                        px(56.5f), px(61.5f)
                    )
                } else {
                    mouthPath.moveTo(px(50f - mouthHalfWidthAnim), px(mouthBaseYAnim))
                    mouthPath.quadraticTo(
                        px(50f),
                        px(mouthControlYAnim),
                        px(50f + mouthHalfWidthAnim),
                        px(mouthBaseYAnim)
                    )
                }
                drawPath(
                    path = mouthPath,
                    color = inkBlack,
                    style = Stroke(width = px(2.8f), cap = StrokeCap.Round)
                )

                if (snowEnabled && !isRotten) {
                    val beanieStroke = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    rotate(degrees = 12f, pivot = berryCenter) {
                        beanieCrownPath.reset()
                        beanieCrownPath.moveTo(px(16.5f), px(20.5f))
                        beanieCrownPath.cubicTo(px(17f), px(-1f), px(50f), px(-13f), px(75f), px(-1f))
                        beanieCrownPath.quadraticTo(px(89f), px(5f), px(89f), px(13.5f))
                        beanieCrownPath.cubicTo(px(87.5f), px(17.5f), px(85f), px(19.5f), px(83.5f), px(20.5f))
                        beanieCrownPath.quadraticTo(px(50f), px(10.5f), px(16.5f), px(20.5f))
                        beanieCrownPath.close()
                        drawPath(path = beanieCrownPath, color = beanieRed)

                        beanieFoldPath.reset()
                        beanieFoldPath.moveTo(px(70f), px(-2f))
                        beanieFoldPath.quadraticTo(px(87.5f), px(4f), px(88.8f), px(13.5f))
                        beanieFoldPath.cubicTo(px(87.5f), px(17.5f), px(85f), px(19.5f), px(83.5f), px(20.5f))
                        beanieFoldPath.quadraticTo(px(83f), px(8f), px(70f), px(-2f))
                        beanieFoldPath.close()
                        drawPath(path = beanieFoldPath, color = beanieShadowRed)
                        drawPath(path = beanieCrownPath, color = inkBlack, style = beanieStroke)

                        if (snowAcc > 0.01f) {
                            val beanieSnowThick = px(0.8f + 3.2f * snowAcc)
                            beanieSnowPath.reset()
                            beanieSnowPath.moveTo(px(19.5f), px(8.5f))
                            beanieSnowPath.cubicTo(px(26f), px(-3.5f), px(51f), px(-11.5f), px(74.5f), px(-0.5f))
                            beanieSnowPath.quadraticTo(px(84f), px(3.5f), px(87.5f), px(9.0f))
                            beanieSnowPath.quadraticTo(px(84f), px(3.5f) - beanieSnowThick * 0.7f, px(74.5f), px(-0.5f) - beanieSnowThick * 0.9f)
                            beanieSnowPath.cubicTo(px(51f), px(-11.5f) - beanieSnowThick * 1.15f, px(26f), px(-3.5f) - beanieSnowThick, px(19.5f), px(8.5f))
                            beanieSnowPath.close()
                            drawPath(
                                path = beanieSnowPath,
                                color = snowAccumWhite.copy(alpha = (0.35f + 0.65f * snowAcc).coerceIn(0f, 1f))
                            )
                            if (isLightTheme) {
                                drawPath(
                                    path = beanieSnowPath,
                                    color = snowAccumLightEdge.copy(alpha = (0.45f + 0.55f * snowAcc).coerceIn(0f, 1f)),
                                    style = Stroke(width = 0.75.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            }
                        }

                        beanieCuffPath.reset()
                        beanieCuffPath.moveTo(px(16.5f), px(20.5f))
                        beanieCuffPath.quadraticTo(px(50f), px(10.5f), px(83.5f), px(20.5f))
                        beanieCuffPath.cubicTo(px(85.8f), px(21.5f), px(86.2f), px(26.2f), px(84.2f), px(27.2f))
                        beanieCuffPath.quadraticTo(px(50f), px(18.2f), px(15.8f), px(27.2f))
                        beanieCuffPath.cubicTo(px(13.8f), px(26.2f), px(14.2f), px(21.5f), px(16.5f), px(20.5f))
                        beanieCuffPath.close()
                        drawPath(path = beanieCuffPath, color = plushOffWhite)
                        drawPath(path = beanieCuffPath, color = inkBlack, style = beanieStroke)

                        val pomPivot = Offset(px(88f), px(11f))
                        rotate(degrees = pomPomAngleState.floatValue, pivot = pomPivot) {
                            val pomCenter = Offset(px(88f), px(16.5f))
                            drawCircle(color = plushOffWhite, radius = px(6.5f), center = pomCenter)
                            drawCircle(color = inkBlack, radius = px(6.5f), center = pomCenter, style = beanieStroke)
                        }
                    }
                }
            }
        }

        if (isSleeping) {
            for (k in 0..2) {
                val t = ((sleepPhase / 3.6f) + k * 0.333f) % 1f
                val fadeIn = (t / 0.2f).coerceIn(0f, 1f)
                val fadeOut = (1f - ((t - 0.55f) / 0.45f)).coerceIn(0f, 1f)
                val zAlpha = (fadeIn * fadeOut * 0.9f).coerceIn(0f, 1f)
                if (zAlpha > 0.01f) {
                    val zx = px(74f + 21f * t) + sin(t * 2f * PI.toFloat()) * px(2.5f)
                    val zy = px(22f - 30f * t)
                    val zSize = px(4.2f + 2.2f * t)
                    zPath.reset()
                    zPath.moveTo(zx, zy)
                    zPath.lineTo(zx + zSize, zy)
                    zPath.lineTo(zx, zy + zSize)
                    zPath.lineTo(zx + zSize, zy + zSize)
                    drawPath(
                        path = zPath,
                        color = sleepZColor.copy(alpha = zAlpha),
                        style = Stroke(
                            width = px(1.8f),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }
            }
        }

        if (snowDrawActive && snowEngine.globalAlpha > 0.005f) {
            val fieldSize = minOf(w, h) * 2.15f
            val fieldLeft = (w - fieldSize) * 0.5f
            val fieldTop = (h - fieldSize) * 0.54f - px(6f)
            val baseContrast = if (isLightTheme) 0.92f else 0.95f
            for (i in 0 until snowEngine.maxParticles) {
                val fu = snowEngine.u[i]
                val fv = snowEngine.v[i]
                val alpha = (edgeFadeAlpha(fu, fv) * snowEngine.globalAlpha * baseContrast).coerceIn(0f, 1f)
                if (alpha > 0.005f) {
                    drawCircle(
                        color = snowFlakeColor.copy(alpha = alpha),
                        radius = snowEngine.radiusDp[i].dp.toPx(),
                        center = Offset(fieldLeft + fu * fieldSize, fieldTop + fv * fieldSize)
                    )
                }
            }
        }
    }
}

/**
 * Ortak görev ve rutin satırlarının sağında yer alan saf vektörel mini Kokina göstergesi.
 * Partner tamamlamadığında soluk/mat; tamamladığında canlı parlak kırmızı + zümrüt yeşile 60 FPS yay ile geçer.
 */
@Composable
fun MiniPartnerKokina(
    isLit: Boolean,
    modifier: Modifier = Modifier
) {
    val litProgress by animateFloatAsState(
        targetValue = if (isLit) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
        label = "mini_partner_kokina_lit"
    )

    val leftLeafPath = remember { Path() }
    val rightLeafPath = remember { Path() }

    val dimBerry = Color(0xFF8A6A6A)
    val litBerry = Color(0xFFDC2626)
    val dimLeaf = Color(0xFF5E7469)
    val litLeaf = Color(0xFF2EB872)

    Canvas(
        modifier = modifier.graphicsLayer {
            val s = 0.94f + 0.06f * litProgress
            scaleX = s
            scaleY = s
            alpha = 0.38f + 0.62f * litProgress
        }
    ) {
        val w = size.width
        val h = size.height
        val s = minOf(w, h) / 100f
        fun px(v: Float) = v * s

        val berryColor = lerp(dimBerry, litBerry, litProgress)
        val leafColor = lerp(dimLeaf, litLeaf, litProgress)

        drawLine(
            color = leafColor,
            start = Offset(px(50f), px(64f)),
            end = Offset(px(50f), px(82f)),
            strokeWidth = px(6.5f),
            cap = StrokeCap.Round
        )

        leftLeafPath.reset()
        leftLeafPath.moveTo(px(50f), px(77f))
        leftLeafPath.lineTo(px(36f), px(70f))
        leftLeafPath.lineTo(px(28f), px(77f))
        leftLeafPath.lineTo(px(16f), px(81f))
        leftLeafPath.lineTo(px(28f), px(87f))
        leftLeafPath.lineTo(px(36f), px(92f))
        leftLeafPath.lineTo(px(50f), px(83f))
        leftLeafPath.close()

        rightLeafPath.reset()
        rightLeafPath.moveTo(px(50f), px(77f))
        rightLeafPath.lineTo(px(64f), px(70f))
        rightLeafPath.lineTo(px(72f), px(77f))
        rightLeafPath.lineTo(px(84f), px(81f))
        rightLeafPath.lineTo(px(72f), px(87f))
        rightLeafPath.lineTo(px(64f), px(92f))
        rightLeafPath.lineTo(px(50f), px(83f))
        rightLeafPath.close()

        drawPath(path = leftLeafPath, color = leafColor)
        drawPath(path = rightLeafPath, color = leafColor)

        drawCircle(
            color = berryColor,
            radius = px(31f),
            center = Offset(px(50f), px(39f))
        )
    }
}
