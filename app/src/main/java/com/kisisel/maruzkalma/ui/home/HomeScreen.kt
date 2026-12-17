package com.kisisel.maruzkalma.ui.home

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.domain.focus.FocusPhase
import com.kisisel.maruzkalma.domain.mascot.AccelerometerMotionFilter
import com.kisisel.maruzkalma.domain.mascot.KokinaMoodResolver
import com.kisisel.maruzkalma.domain.model.LogStatus
import com.kisisel.maruzkalma.domain.model.TaskType
import com.kisisel.maruzkalma.domain.sync.ResolvedSharedItem
import com.kisisel.maruzkalma.domain.sync.SharedCompletionMatcher
import com.kisisel.maruzkalma.ui.components.KokinaIcons
import com.kisisel.maruzkalma.ui.components.KokinaMascot
import com.kisisel.maruzkalma.ui.components.KokinaMood
import com.kisisel.maruzkalma.ui.components.MiniPartnerKokina
import com.kisisel.maruzkalma.ui.components.TactileButton
import com.kisisel.maruzkalma.ui.components.TactileButtonVariant
import com.kisisel.maruzkalma.ui.components.TactileCard
import com.kisisel.maruzkalma.ui.components.TactileFab
import com.kisisel.maruzkalma.ui.components.isSystemMotionRestricted
import com.kisisel.maruzkalma.ui.home.components.CompleteDialog
import com.kisisel.maruzkalma.ui.home.components.FriendsTabContent
import com.kisisel.maruzkalma.ui.home.components.KokinaIsland
import com.kisisel.maruzkalma.ui.home.components.OdakTabContent
import com.kisisel.maruzkalma.ui.home.components.SkipDialog
import com.kisisel.maruzkalma.ui.home.components.TaskCard
import com.kisisel.maruzkalma.ui.home.components.TaskEditorSheet
import com.kisisel.maruzkalma.ui.home.components.WeeklyFocusCard
import com.kisisel.maruzkalma.ui.theme.LocalSemanticColors
import com.kisisel.maruzkalma.ui.theme.LocalTactileColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.ZonedDateTime
import kotlin.math.absoluteValue
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    userLeaveEvents: SharedFlow<Unit>,
    onNavigateToPerformance: () -> Unit,
    onNavigateToSettings: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tactile = LocalTactileColors.current
    val semantic = LocalSemanticColors.current
    val context = LocalContext.current
    val view = LocalView.current
    val snackbarHostState = remember { SnackbarHostState() }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { HomeTab.entries.size })
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(pagerState.currentPage) {
        viewModel.selectTab(HomeTab.entries[pagerState.currentPage])
    }

    LaunchedEffect(state.snackbarMessage) {
        val message = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeSnackbar()
    }

    val activeFocus = state.activeFocusSession
    val minimizedFocus = activeFocus?.takeIf { pagerState.currentPage != 2 }

    // --- VSYNC senkron göz yörüngesi & Predictive Back ilerlemesi ---
    val eyeOrbitAnim = remember { Animatable(0f) }
    val backProgressAnim = remember { Animatable(0f) }
    var frogCheer by remember { mutableStateOf(false) }

    LaunchedEffect(frogCheer) {
        if (frogCheer) {
            delay(1_200L)
            frogCheer = false
        }
    }

    LaunchedEffect(userLeaveEvents) {
        userLeaveEvents.collect {
            eyeOrbitAnim.snapTo(0f)
            eyeOrbitAnim.animateTo(
                targetValue = 360f,
                animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow)
            )
            eyeOrbitAnim.snapTo(0f)
        }
    }

    var isSystemRestricted by remember { mutableStateOf(isSystemMotionRestricted(context)) }
    var currentHour by remember { mutableIntStateOf(ZonedDateTime.now().hour) }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val gravityTargetDegState = remember { mutableFloatStateOf(0f) }
    val shakeSignalState = remember { mutableIntStateOf(0) }
    val mascotWakeSignalState = remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (isActive) {
            val now = ZonedDateTime.now()
            currentHour = now.hour
            nowMillis = System.currentTimeMillis()
            delay(60_000L)
        }
    }

    LaunchedEffect(activeFocus) {
        nowMillis = System.currentTimeMillis()
    }

    LaunchedEffect(pagerState.currentPage) {
        mascotWakeSignalState.intValue += 1
    }

    val effectiveGravityEnabled = state.mascotGravityEnabled && !isSystemRestricted
    val effectiveSnowEnabled = state.winterSnowEnabled && !isSystemRestricted
    val shouldListenSensor = effectiveGravityEnabled || effectiveSnowEnabled
    val lifecycleOwner = LocalLifecycleOwner.current

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        isSystemRestricted = isSystemMotionRestricted(context)
        currentHour = ZonedDateTime.now().hour
        nowMillis = System.currentTimeMillis()
        coroutineScope.launch {
            eyeOrbitAnim.snapTo(0f)
            backProgressAnim.snapTo(0f)
        }
    }

    DisposableEffect(lifecycleOwner, shouldListenSensor, effectiveGravityEnabled, effectiveSnowEnabled) {
        if (!shouldListenSensor) {
            gravityTargetDegState.floatValue = 0f
            onDispose { }
        } else {
            val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            if (sensorManager == null || accelerometer == null) {
                gravityTargetDegState.floatValue = 0f
                onDispose { }
            } else {
                val filter = AccelerometerMotionFilter()
                var registered = false
                val listener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        val result = filter.process(
                            ax = event.values[0],
                            ay = event.values[1],
                            az = event.values[2],
                            timestampMs = SystemClock.elapsedRealtime()
                        )
                        if (effectiveGravityEnabled && result.targetChanged) {
                            gravityTargetDegState.floatValue = result.targetAngleDeg
                        } else if (!effectiveGravityEnabled) {
                            gravityTargetDegState.floatValue = 0f
                        }
                        if (effectiveSnowEnabled && result.shakeDetected) {
                            shakeSignalState.intValue += 1
                        }
                    }

                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                }

                fun register() {
                    if (!registered) {
                        filter.reset()
                        registered = sensorManager.registerListener(
                            listener,
                            accelerometer,
                            SensorManager.SENSOR_DELAY_UI
                        )
                    }
                }

                fun unregister() {
                    if (registered) {
                        sensorManager.unregisterListener(listener)
                        registered = false
                    }
                }

                if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    register()
                }

                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_RESUME -> register()
                        Lifecycle.Event.ON_PAUSE -> unregister()
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)

                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                    unregister()
                }
            }
        }
    }

    PredictiveBackHandler(enabled = true) { progressFlow ->
        try {
            progressFlow.collect { backEvent ->
                val p = backEvent.progress.coerceIn(0f, 1f)
                backProgressAnim.snapTo(p)
                eyeOrbitAnim.snapTo(p * 360f)
            }
            backProgressAnim.snapTo(1f)
            eyeOrbitAnim.snapTo(360f)
            (context as? Activity)?.finish()
        } catch (e: CancellationException) {
            coroutineScope.launch {
                launch {
                    backProgressAnim.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                }
                launch {
                    eyeOrbitAnim.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                }
            }
            throw e
        }
    }

    // Deferred state read: Composition fazında pagerState.currentPageOffsetFraction okunmaz.
    val maxPageIndex = (HomeTab.entries.size - 1).toFloat()
    val pagePositionProvider = remember(pagerState) {
        { (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, maxPageIndex) }
    }
    val swipeProgressProvider = remember(pagerState) {
        { pagerState.currentPageOffsetFraction }
    }
    val isScrollingProvider = remember(pagerState) {
        { pagerState.isScrollInProgress }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val p = backProgressAnim.value
                val scale = 1f - 0.10f * p
                scaleX = scale
                scaleY = scale
                shape = RoundedCornerShape((28f * p).dp)
                clip = p > 0f
            }
    ) {
        Scaffold(
            containerColor = tactile.background,
            topBar = {
                // Unclipped özel üst bar: 52.dp maskot yerleşimini korur, kar parçacıklarının
                // ve berenin üst/yan kenarlardan Material3 TopAppBar clipToBounds ile kesilmesini önler.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .zIndex(2f)
                        .graphicsLayer { clip = false }
                        .background(tactile.background)
                        .statusBarsPadding()
                        .height(64.dp)
                        .padding(start = 16.dp, end = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .padding(vertical = 2.dp)
                            .graphicsLayer { clip = false },
                        contentAlignment = Alignment.CenterStart
                    ) {
                        val localFocusActive = activeFocus != null &&
                            !activeFocus.isPaused &&
                            activeFocus.phase == FocusPhase.FOCUS &&
                            activeFocus.endTimeMillis > nowMillis
                        KokinaMascot(
                            mood = if (frogCheer) {
                                KokinaMood.PROUD
                            } else {
                                KokinaMoodResolver.resolve(
                                    hourOfDay = currentHour,
                                    dailyPoints = state.todayScore,
                                    dailyTarget = state.dailyScoreTarget,
                                    isOffDay = state.isOffDayMode,
                                    isFocusActive = localFocusActive,
                                    lastActiveAtIso = state.myProfile?.lastActiveAt,
                                    focusEndsAtIso = state.myProfile?.focusEndsAt,
                                    nowMillis = nowMillis
                                )
                            },
                            modifier = Modifier
                                .size(52.dp)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    frogCheer = true
                                    mascotWakeSignalState.intValue += 1
                                },
                            eyeOrbitDegreesProvider = { eyeOrbitAnim.value },
                            swipeProgressProvider = swipeProgressProvider,
                            pagePositionProvider = pagePositionProvider,
                            isScrollingProvider = isScrollingProvider,
                            activeTabIndex = pagerState.currentPage,
                            gravityTargetDegProvider = {
                                if (effectiveGravityEnabled) gravityTargetDegState.floatValue else 0f
                            },
                            shakeSignalProvider = { shakeSignalState.intValue },
                            wakeSignalProvider = { mascotWakeSignalState.intValue },
                            snowEnabled = state.winterSnowEnabled,
                            reduceMotion = isSystemRestricted
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        val offDayShape = RoundedCornerShape(12.dp)
                        Box(
                            modifier = Modifier.clickable {
                                viewModel.toggleOffDayMode(!state.isOffDayMode)
                            }
                        ) {
                            if (state.isOffDayMode) {
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .padding(top = 3.5.dp)
                                        .clip(offDayShape)
                                        .background(semantic.offDayEdge)
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .padding(bottom = if (state.isOffDayMode) 3.5.dp else 0.dp)
                                    .clip(offDayShape)
                                    .background(
                                        if (state.isOffDayMode) semantic.offDay else tactile.surfaceVariant
                                    )
                                    .border(
                                        width = 1.5.dp,
                                        color = if (state.isOffDayMode) semantic.offDayEdge else tactile.cardBorder,
                                        shape = offDayShape
                                    )
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = KokinaIcons.SleepZz,
                                    contentDescription = "Off-Day Modu",
                                    tint = if (state.isOffDayMode) semantic.onOffDay else semantic.offDay,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Off-Day",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (state.isOffDayMode) semantic.onOffDay else tactile.onSurfaceVariant
                                )
                            }
                        }

                        IconButton(onClick = onNavigateToSettings) {
                            Icon(
                                imageVector = KokinaIcons.SettingsGear,
                                contentDescription = "Ayarlar",
                                tint = tactile.onSurface,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            },
            floatingActionButton = {
                Box(
                    modifier = Modifier.graphicsLayer {
                        val pos = pagePositionProvider()
                        val s = (1f - (pos - 1f).coerceIn(0f, 1f)).coerceIn(0f, 1f)
                        scaleX = s
                        scaleY = s
                        alpha = s
                    }
                ) {
                    TactileFab(
                        onClick = {
                            if (pagerState.currentPage >= 2) return@TactileFab
                            val defaultType = if (pagerState.currentPage == 1) {
                                TaskType.DAILY_ROUTINE
                            } else {
                                TaskType.ONE_TIME
                            }
                            viewModel.openCreateTaskEditor(defaultType)
                        }
                    ) {
                        Icon(
                            imageVector = KokinaIcons.Add,
                            contentDescription = "Yeni ekle",
                            tint = semantic.onAmber
                        )
                    }
                }
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                // Günlük Enerji Barı (sekmelerin hemen üstünde — Performans ekranına açılır)
                DailyEnergyBar(
                    todayScore = state.todayScore,
                    dailyScoreTarget = state.dailyScoreTarget,
                    onClick = onNavigateToPerformance,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )

                // 4 Sekmeli Akıcı Dokunsal Sekme Çubuğu (deferred DrawScope, sıfır recomposition)
                FluidFourTabBar(
                    pagePositionProvider = pagePositionProvider,
                    settledPage = pagerState.currentPage,
                    onSelectPage = { target ->
                        coroutineScope.launch {
                            pagerState.animateScrollToPage(
                                page = target,
                                animationSpec = spring(
                                    dampingRatio = 0.85f,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)
                )

                val onStartTaskToOdak: (TaskEntity) -> Unit = { task ->
                    viewModel.selectFocusTask(task)
                    coroutineScope.launch {
                        pagerState.animateScrollToPage(
                            page = 2,
                            animationSpec = spring(
                                dampingRatio = 0.85f,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        )
                    }
                }

                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 1,
                    flingBehavior = PagerDefaults.flingBehavior(
                        state = pagerState,
                        snapAnimationSpec = spring(
                            dampingRatio = 0.86f,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) { page ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val pageOffset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                                    .absoluteValue
                                    .coerceIn(0f, 1f)
                                val depthScale = lerp(1f, 0.96f, pageOffset)
                                scaleX = depthScale
                                scaleY = depthScale
                                alpha = lerp(1f, 0.65f, pageOffset)
                            }
                    ) {
                        when (page) {
                            0 -> TaskListPage(
                                tab = HomeTab.TASKS,
                                state = state,
                                pendingTasks = state.pendingOneTimeTasks,
                                handledTasks = state.handledOneTimeTasks,
                                sharedItems = state.sharedTasks,
                                hiddenHeavyCount = state.hiddenHeavyOneTimeCount,
                                showWeeklyFocus = state.weeklyFocusTask?.type == TaskType.ONE_TIME,
                                showUpdateBadge = true,
                                eyeOrbitDegreesProvider = { eyeOrbitAnim.value },
                                onStartClick = onStartTaskToOdak,
                                onCompleteClick = viewModel::openDirectComplete,
                                onSkipClick = viewModel::openSkipFlow,
                                onEditClick = viewModel::openEditTaskEditor,
                                onEditSharedItem = viewModel::openEditSharedItemEditor,
                                onCompleteSharedItem = viewModel::completeSharedItem,
                                onSkipSharedItem = viewModel::skipSharedItem,
                                onClearSharedItemStatus = viewModel::clearSharedItemStatus
                            )

                            1 -> TaskListPage(
                                tab = HomeTab.ROUTINES,
                                state = state,
                                pendingTasks = state.pendingRoutineTasks,
                                handledTasks = state.handledRoutineTasks,
                                sharedItems = state.sharedRoutines,
                                hiddenHeavyCount = state.hiddenHeavyRoutineCount,
                                showWeeklyFocus = state.weeklyFocusTask?.type == TaskType.DAILY_ROUTINE,
                                showUpdateBadge = false,
                                eyeOrbitDegreesProvider = { eyeOrbitAnim.value },
                                onStartClick = onStartTaskToOdak,
                                onCompleteClick = viewModel::openDirectComplete,
                                onSkipClick = viewModel::openSkipFlow,
                                onEditClick = viewModel::openEditTaskEditor,
                                onEditSharedItem = viewModel::openEditSharedItemEditor,
                                onCompleteSharedItem = viewModel::completeSharedItem,
                                onSkipSharedItem = viewModel::skipSharedItem,
                                onClearSharedItemStatus = viewModel::clearSharedItemStatus
                            )

                            2 -> OdakTabContent(
                                selectedFocusTask = state.selectedFocusTask,
                                activeSession = state.activeFocusSession,
                                focusPreferences = state.focusPreferences,
                                onClearLinkedTask = { viewModel.selectFocusTask(null) },
                                onUpdatePreferences = viewModel::updateFocusPreferences,
                                onStartFocus = { fm, bm, cy ->
                                    viewModel.startFocusFromOdakTab(context, fm, bm, cy)
                                },
                                onTogglePause = { viewModel.toggleTimerPause(context) },
                                onStopFocus = { viewModel.stopTimer(context) },
                                onCompleteLinkedTask = { session ->
                                    viewModel.finishTimerToComplete(context, session)
                                },
                                onAdvancePhase = { viewModel.advanceFocusPhase(context) }
                            )

                            else -> FriendsTabContent(
                                isSignedIn = state.isSignedIn,
                                myProfile = state.myProfile,
                                acceptedFriends = state.acceptedFriends,
                                incomingRequests = state.incomingFriendRequests,
                                outgoingRequests = state.outgoingFriendRequests,
                                currentDateKey = state.currentDateKey,
                                currentHour = currentHour,
                                nowMillis = nowMillis,
                                isBusy = state.isSocialBusy,
                                onSendFriendRequest = viewModel::sendFriendRequest,
                                onAcceptRequest = viewModel::acceptFriendRequest,
                                onRemoveOrReject = viewModel::removeOrRejectFriendship,
                                onCopyCodeMessage = viewModel::showMessage,
                                onNavigateToSettings = onNavigateToSettings
                            )
                        }
                    }
                }
            }
        }

        KokinaIsland(
            minimizedFocusSession = minimizedFocus,
            banner = state.islandBanner,
            onExpandTimer = {
                coroutineScope.launch {
                    pagerState.animateScrollToPage(
                        page = 2,
                        animationSpec = spring(
                            dampingRatio = 0.85f,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    )
                }
            },
            onCompleteFromTimer = {
                minimizedFocus?.let { viewModel.finishTimerToComplete(context, it) }
            },
            onEnableOffDayFromSkip = { viewModel.toggleOffDayMode(true) },
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }

    state.completeFlow?.let { flow ->
        CompleteDialog(
            flow = flow,
            onDismiss = viewModel::dismissCompleteFlow,
            onConfirm = { postScore ->
                val hapticFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    HapticFeedbackConstants.CONFIRM
                } else {
                    HapticFeedbackConstants.LONG_PRESS
                }
                view.performHapticFeedback(hapticFlag)
                viewModel.confirmComplete(flow, postScore)
            }
        )
    }

    state.skipFlow?.let { flow ->
        SkipDialog(
            flow = flow,
            onDismiss = viewModel::dismissSkipFlow,
            onSelectReason = { reason ->
                viewModel.confirmSkip(flow, reason)
            }
        )
    }

    state.editorFlow?.let { flow ->
        TaskEditorSheet(
            editingTask = flow.editingTask,
            editingSharedItem = flow.editingSharedItem,
            defaultType = flow.defaultType,
            graduationStatus = flow.graduationStatus,
            initialTrackingMode = flow.trackingMode,
            initialReminderConfig = flow.reminderConfig,
            isSignedIn = state.isSignedIn,
            acceptedFriends = state.acceptedFriends,
            onDismiss = viewModel::dismissEditor,
            onSave = { editingTaskId, title, type, resistanceScore, smallestFirstStep, isOffDayTask, isWeeklyFocus, trackingMode, reminderConfig ->
                viewModel.saveTask(
                    context = context,
                    editingTaskId = editingTaskId,
                    title = title,
                    type = type,
                    resistanceScore = resistanceScore,
                    smallestFirstStep = smallestFirstStep,
                    isOffDayTask = isOffDayTask,
                    isWeeklyFocus = isWeeklyFocus,
                    trackingMode = trackingMode,
                    reminderConfig = reminderConfig
                )
            },
            onSaveShared = { title, type, partnerId, friendshipId ->
                viewModel.createSharedItem(
                    title = title,
                    type = type,
                    partnerId = partnerId,
                    friendshipId = friendshipId
                )
            },
            onUpdateShared = { itemId, title, type ->
                viewModel.updateSharedItem(
                    itemId = itemId,
                    title = title,
                    type = type
                )
            },
            onDeleteShared = { itemId ->
                viewModel.dismissEditor()
                viewModel.deleteSharedItem(itemId)
            },
            onArchive = viewModel::archiveTask
        )
    }
}

@Composable
private fun DailyEnergyBar(
    todayScore: Int,
    dailyScoreTarget: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tactile = LocalTactileColors.current
    val semantic = LocalSemanticColors.current
    val target = dailyScoreTarget.coerceAtLeast(1)
    val rawFraction = todayScore.toFloat() / target.toFloat()
    val progressTarget = rawFraction.coerceIn(0f, 1f)
    val percent = (rawFraction * 100f).roundToInt()
    val isCompleted = todayScore >= target
    val remaining = (target - todayScore).coerceAtLeast(0)

    val animatedProgress by animateFloatAsState(
        targetValue = progressTarget,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow),
        label = "energy_bar_progress"
    )
    val barFillColor by animateColorAsState(
        targetValue = if (isCompleted) semantic.routinesFill else semantic.amberFill,
        animationSpec = spring(dampingRatio = 1.0f, stiffness = Spring.StiffnessMediumLow),
        label = "energy_bar_fill"
    )
    val barEdgeColor by animateColorAsState(
        targetValue = if (isCompleted) semantic.routinesEdge else semantic.amberEdge,
        animationSpec = spring(dampingRatio = 1.0f, stiffness = Spring.StiffnessMediumLow),
        label = "energy_bar_edge"
    )

    val barShape = RoundedCornerShape(14.dp)
    val borderColor = if (isCompleted) barEdgeColor else tactile.cardBorder
    val edgeColor = if (isCompleted) barEdgeColor else tactile.cardEdge
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressProgress by animateFloatAsState(
        targetValue = if (isPressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium),
        label = "energy_bar_press"
    )

    Box(
        modifier = modifier.graphicsLayer {
            val s = 1f - 0.012f * pressProgress
            scaleX = s
            scaleY = s
        }
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(top = 3.5.dp)
                .clip(barShape)
                .background(edgeColor)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 3.5.dp)
                .graphicsLayer { translationY = pressProgress * 2.dp.toPx() }
                .clip(barShape)
                .background(tactile.cardBackground)
                .border(1.5.dp, borderColor, barShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        onClick()
                    }
                )
        ) {
            if (animatedProgress > 0.005f) {
                Box(modifier = Modifier.matchParentSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = animatedProgress
                                transformOrigin = TransformOrigin(0f, 0.5f)
                            }
                            .background(barFillColor.copy(alpha = if (tactile.isDark) 0.24f else 0.22f))
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .height(3.5.dp)
                            .graphicsLayer {
                                scaleX = animatedProgress
                                transformOrigin = TransformOrigin(0f, 0.5f)
                            }
                            .background(barFillColor)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = KokinaIcons.Bolt,
                        contentDescription = "Günlük Enerji",
                        tint = barFillColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "$todayScore / $dailyScoreTarget",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = tactile.onSurface
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (isCompleted) {
                        Icon(
                            imageVector = KokinaIcons.Check,
                            contentDescription = "Günlük hedef tamamlandı",
                            tint = semantic.routinesFill,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "%$percent",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = semantic.routinesFill
                        )
                    } else {
                        Text(
                            text = "%$percent • $remaining kaldı",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = tactile.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = KokinaIcons.ChevronRight,
                        contentDescription = "Performans detaylarını aç",
                        tint = if (isCompleted) semantic.routinesFill else tactile.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun FluidFourTabBar(
    pagePositionProvider: () -> Float,
    settledPage: Int,
    onSelectPage: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val tactile = LocalTactileColors.current
    val semantic = LocalSemanticColors.current
    val containerShape = RoundedCornerShape(16.dp)
    val tabCount = HomeTab.entries.size

    Box(
        modifier = modifier
            .height(48.dp)
            .clip(containerShape)
            .background(tactile.surfaceVariant)
            .border(1.5.dp, tactile.cardBorder, containerShape)
            .padding(4.dp)
    ) {
        // Kayan 3D dokunsal kapsül tamamen DrawScope içinde çizilir (sıfır Recomposition)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pos = pagePositionProvider().coerceIn(0f, (tabCount - 1).toFloat())
            val pillFill = when {
                pos <= 1f -> lerp(semantic.tasksFill, semantic.routinesFill, pos)
                pos <= 2f -> lerp(semantic.routinesFill, semantic.amberFill, pos - 1f)
                else -> lerp(semantic.amberFill, semantic.friendsFill, pos - 2f)
            }
            val pillEdge = when {
                pos <= 1f -> lerp(semantic.tasksEdge, semantic.routinesEdge, pos)
                pos <= 2f -> lerp(semantic.routinesEdge, semantic.amberEdge, pos - 1f)
                else -> lerp(semantic.amberEdge, semantic.friendsEdge, pos - 2f)
            }

            val segW = size.width / tabCount.toFloat()
            val pillX = pos * segW
            val edgeDepthPx = 3.5.dp.toPx()
            val radiusPx = 12.dp.toPx()
            val corner = CornerRadius(radiusPx, radiusPx)
            val pillH = (size.height - edgeDepthPx).coerceAtLeast(1f)

            drawRoundRect(
                color = pillEdge,
                topLeft = Offset(pillX, edgeDepthPx),
                size = Size(segW, pillH),
                cornerRadius = corner
            )
            drawRoundRect(
                color = pillFill,
                topLeft = Offset(pillX, 0f),
                size = Size(segW, pillH),
                cornerRadius = corner
            )
            drawRoundRect(
                color = pillEdge,
                topLeft = Offset(pillX, 0f),
                size = Size(segW, pillH),
                cornerRadius = corner,
                style = Stroke(width = 1.5.dp.toPx())
            )
        }

        // 4 Sekme Etiketi
        Row(modifier = Modifier.fillMaxSize()) {
            HomeTab.entries.forEachIndexed { index, tab ->
                val isSelected = settledPage == index
                val selectedOnColor = when (index) {
                    0 -> semantic.onTasks
                    1 -> semantic.onRoutines
                    2 -> semantic.onAmber
                    else -> semantic.onFriends
                }
                val labelColor by animateColorAsState(
                    targetValue = if (isSelected) selectedOnColor else tactile.onSurfaceVariant,
                    animationSpec = spring(dampingRatio = 1.0f, stiffness = Spring.StiffnessMedium),
                    label = "tab_label_color_$index"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onSelectPage(index) }
                        .padding(horizontal = 2.dp, vertical = 0.dp)
                        .padding(bottom = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tab.labelTr,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        color = labelColor,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun TaskListPage(
    tab: HomeTab,
    state: HomeUiState,
    pendingTasks: List<TaskEntity>,
    handledTasks: List<TodayHandledTask>,
    sharedItems: List<ResolvedSharedItem>,
    hiddenHeavyCount: Int,
    showWeeklyFocus: Boolean,
    showUpdateBadge: Boolean,
    eyeOrbitDegreesProvider: () -> Float,
    onStartClick: (TaskEntity) -> Unit,
    onCompleteClick: (TaskEntity) -> Unit,
    onSkipClick: (TaskEntity) -> Unit,
    onEditClick: (TaskEntity) -> Unit,
    onEditSharedItem: (ResolvedSharedItem) -> Unit,
    onCompleteSharedItem: (ResolvedSharedItem) -> Unit,
    onSkipSharedItem: (ResolvedSharedItem) -> Unit,
    onClearSharedItemStatus: (ResolvedSharedItem) -> Unit
) {
    val tactile = LocalTactileColors.current
    val semantic = LocalSemanticColors.current
    val context = LocalContext.current
    var pendingSkipShared by remember { mutableStateOf<ResolvedSharedItem?>(null) }

    val pendingShared = sharedItems.filter { !it.myHandled }
    val handledShared = sharedItems.filter {
        it.myHandled && (
            it.item.itemType == SharedCompletionMatcher.ITEM_TYPE_ROUTINE ||
                it.myLoggedDateKey.isBlank() ||
                it.myLoggedDateKey == state.currentDateKey
            )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (showUpdateBadge && state.availableUpdateTag != null && state.availableUpdateUrl != null) {
            item(key = "rotten_update_badge") {
                TactileCard(
                    onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(state.availableUpdateUrl))
                        runCatching { context.startActivity(intent) }
                    },
                    borderColor = semantic.amberEdge,
                    edgeColor = semantic.amberEdge,
                    cornerRadius = 14.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        KokinaMascot(
                            mood = KokinaMood.ROTTEN,
                            modifier = Modifier.size(28.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Güncelleme var, Kokina'nı güncelle",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = tactile.onSurface
                            )
                            Text(
                                text = "Yeni sürüm: ${state.availableUpdateTag} · GitHub'da aç",
                                style = MaterialTheme.typography.labelMedium,
                                color = tactile.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        if (state.isOffDayMode) {
            item(key = "off_day_banner_${tab.name}") {
                TactileCard(
                    containerColor = semantic.offDay,
                    borderColor = semantic.offDayEdge,
                    edgeColor = semantic.offDayEdge,
                    cornerRadius = 14.dp,
                    contentPadding = PaddingValues(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = KokinaIcons.SleepZz,
                            contentDescription = null,
                            tint = semantic.onOffDay,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Düşük enerji modu açık · Yalnızca hafif Off-Day adımları gösteriliyor" +
                                if (hiddenHeavyCount > 0) " ($hiddenHeavyCount ağır adım gizli)." else ".",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = semantic.onOffDay
                        )
                    }
                }
            }
        }

        val focusTask = state.weeklyFocusTask?.takeIf { showWeeklyFocus }
        if (focusTask != null) {
            item(key = "weekly_focus_${focusTask.id}") {
                WeeklyFocusCard(
                    task = focusTask,
                    todayLog = state.weeklyFocusTodayLog,
                    recentPreScores = state.weeklyFocusRecentPreScores,
                    onStartClick = { onStartClick(focusTask) },
                    onCompleteClick = { onCompleteClick(focusTask) },
                    onSkipClick = { onSkipClick(focusTask) },
                    onEditClick = { onEditClick(focusTask) },
                    modifier = Modifier.animateItem()
                )
            }
        }

        if (pendingTasks.isEmpty() && focusTask == null && pendingShared.isEmpty()) {
            item(key = "empty_state_${tab.name}") {
                EmptyBoardState(
                    eyeOrbitDegreesProvider = eyeOrbitDegreesProvider,
                    tab = tab,
                    isOffDayMode = state.isOffDayMode,
                    hasHandledToday = handledTasks.isNotEmpty() || handledShared.isNotEmpty()
                )
            }
        } else {
            if (pendingShared.isNotEmpty()) {
                items(
                    items = pendingShared,
                    key = { "shared_${it.item.id}" }
                ) { shared ->
                    SharedTaskCard(
                        item = shared,
                        tab = tab,
                        onCompleteClick = { onCompleteSharedItem(shared) },
                        onRequestSkip = { pendingSkipShared = shared },
                        onEditClick = { onEditSharedItem(shared) },
                        modifier = Modifier.animateItem()
                    )
                }
            }
            if (pendingTasks.isNotEmpty()) {
                items(
                    items = pendingTasks,
                    key = { "task_${it.id}" }
                ) { task ->
                    TaskCard(
                        task = task,
                        onStartClick = { onStartClick(task) },
                        onCompleteClick = { onCompleteClick(task) },
                        onSkipClick = { onSkipClick(task) },
                        onEditClick = { onEditClick(task) },
                        modifier = Modifier.animateItem()
                    )
                }
            }
        }

        if (handledTasks.isNotEmpty() || handledShared.isNotEmpty()) {
            item(key = "handled_header_${tab.name}") {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Bugün Kaydedilenler",
                    style = MaterialTheme.typography.labelLarge,
                    color = tactile.onSurfaceVariant
                )
            }

            if (handledShared.isNotEmpty()) {
                items(
                    items = handledShared,
                    key = { "handled_shared_${it.item.id}" }
                ) { shared ->
                    HandledSharedRow(
                        item = shared,
                        onUndoClick = { onClearSharedItemStatus(shared) },
                        onEditClick = { onEditSharedItem(shared) },
                        modifier = Modifier.animateItem()
                    )
                }
            }

            if (handledTasks.isNotEmpty()) {
                items(
                    items = handledTasks,
                    key = { "handled_${it.task.id}" }
                ) { item ->
                    HandledTaskRow(
                        item = item,
                        onEditClick = { onEditClick(item.task) },
                        modifier = Modifier.animateItem()
                    )
                }
            }
        }
    }

    pendingSkipShared?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingSkipShared = null },
            title = { Text("Bugün pas geç?") },
            text = {
                Text("\"${target.item.title}\" bugün için pas geçildi olarak işaretlenecek.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingSkipShared = null
                        onSkipSharedItem(target)
                    }
                ) {
                    Text("Pas Geç")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingSkipShared = null }) {
                    Text("Vazgeç")
                }
            }
        )
    }
}

@Composable
private fun SharedTaskCard(
    item: ResolvedSharedItem,
    tab: HomeTab,
    onCompleteClick: () -> Unit,
    onRequestSkip: () -> Unit,
    onEditClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tactile = LocalTactileColors.current
    val semantic = LocalSemanticColors.current
    val view = LocalView.current

    val (accentFill, accentEdge, onAccent) = when (tab) {
        HomeTab.ROUTINES -> Triple(semantic.routinesFill, semantic.routinesEdge, semantic.onRoutines)
        else -> Triple(semantic.tasksFill, semantic.tasksEdge, semantic.onTasks)
    }

    TactileCard(
        onClick = null,
        onLongClick = onEditClick,
        modifier = modifier
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = item.item.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tactile.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = 4.dp)
                )

                Spacer(modifier = Modifier.width(12.dp))

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    MiniPartnerKokina(
                        isLit = item.partnerCompleted,
                        modifier = Modifier.size(30.dp)
                    )
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 40.dp, minHeight = 36.dp)
                            .clickable(onClick = onRequestSkip),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Pas",
                            style = MaterialTheme.typography.labelLarge,
                            color = tactile.onSurfaceVariant
                        )
                    }
                }
            }

            TactileButton(
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    onCompleteClick()
                },
                variant = TactileButtonVariant.ACCENT,
                accentFillOverride = accentFill,
                accentEdgeOverride = accentEdge,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = KokinaIcons.Check,
                    contentDescription = null,
                    tint = onAccent,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Tik",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = onAccent
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HandledSharedRow(
    item: ResolvedSharedItem,
    onUndoClick: () -> Unit,
    onEditClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tactile = LocalTactileColors.current
    val view = LocalView.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = tactile.surfaceVariant.copy(alpha = 0.7f),
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onUndoClick,
                onLongClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    onEditClick()
                }
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.item.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = tactile.onSurfaceVariant
                )
                Text(
                    text = if (item.mySkipped) "Bugün pas" else "Tamamlandı",
                    style = MaterialTheme.typography.labelMedium,
                    color = tactile.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            MiniPartnerKokina(
                isLit = item.partnerCompleted,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HandledTaskRow(
    item: TodayHandledTask,
    onEditClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tactile = LocalTactileColors.current
    val view = LocalView.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = tactile.surfaceVariant.copy(alpha = 0.7f),
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {},
                onLongClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    onEditClick()
                }
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.task.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = tactile.onSurfaceVariant
                )
                val detail = when (item.log.status) {
                    LogStatus.COMPLETED -> {
                        val pre = item.log.preTensionScore
                        val post = item.log.postDifficultyScore
                        if (pre != null && post != null) {
                            "Tamamlandı · Önce $pre → Sonra $post"
                        } else {
                            "Tamamlandı"
                        }
                    }
                    LogStatus.SKIPPED -> {
                        "Bugün pas · ${item.log.skipReason?.labelTr ?: ""}"
                    }
                }
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelMedium,
                    color = tactile.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun EmptyBoardState(
    tab: HomeTab,
    isOffDayMode: Boolean,
    hasHandledToday: Boolean,
    eyeOrbitDegreesProvider: () -> Float
) {
    val tactile = LocalTactileColors.current
    val mood = when {
        hasHandledToday -> KokinaMood.PROUD
        isOffDayMode -> KokinaMood.SLEEPY
        else -> KokinaMood.CALM
    }
    val message = when {
        hasHandledToday -> "Bugünkü ${tab.labelTr.lowercase()} tamam, zihnin rahat."
        isOffDayMode -> "Off-Day için işaretli adım yok; bugün dinlenebilir veya hafif bir adım ekleyebilirsin."
        else -> "Bugün için sakin bir alan; + ile yeni ${if (tab == HomeTab.TASKS) "görev" else "rutin"} ekleyebilirsin."
    }

    TactileCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            KokinaMascot(
                mood = mood,
                modifier = Modifier.size(72.dp),
                eyeOrbitDegreesProvider = eyeOrbitDegreesProvider
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = tactile.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}
