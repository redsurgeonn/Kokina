package com.kisisel.maruzkalma.ui.home

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kisisel.maruzkalma.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import com.kisisel.maruzkalma.domain.model.LogStatus
import com.kisisel.maruzkalma.ui.components.KokinaMascot
import com.kisisel.maruzkalma.ui.components.KokinaMood
import com.kisisel.maruzkalma.ui.components.TactileCard
import com.kisisel.maruzkalma.ui.components.TactileFab
import com.kisisel.maruzkalma.ui.components.TactileSegmentedControl
import com.kisisel.maruzkalma.ui.home.components.CompleteDialog
import com.kisisel.maruzkalma.ui.home.components.FocusModeSheet
import com.kisisel.maruzkalma.ui.home.components.FocusTimerDialog
import com.kisisel.maruzkalma.ui.home.components.KokinaIsland
import com.kisisel.maruzkalma.ui.home.components.SkipDialog
import com.kisisel.maruzkalma.ui.home.components.StartExposureSheet
import com.kisisel.maruzkalma.ui.home.components.TaskCard
import com.kisisel.maruzkalma.ui.home.components.TaskEditorSheet
import com.kisisel.maruzkalma.ui.home.components.WeeklyFocusCard
import com.kisisel.maruzkalma.ui.theme.LocalSemanticColors
import com.kisisel.maruzkalma.ui.theme.LocalTactileColors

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

    LaunchedEffect(state.snackbarMessage) {
        val message = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeSnackbar()
    }

    val activeFocus = state.activeFocusSession
    val minimizedFocus = activeFocus?.takeIf { it.isMinimized }

    // --- VSYNC senkron göz yörüngesi & Predictive Back ilerlemesi (draw/layer aşamasında okunur) ---
    val eyeOrbitAnim = remember { Animatable(0f) }
    val backProgressAnim = remember { Animatable(0f) }
    val animScope = rememberCoroutineScope()
    var frogCheer by remember { mutableStateOf(false) }

    LaunchedEffect(frogCheer) {
        if (frogCheer) {
            delay(1_200L)
            frogCheer = false
        }
    }

    // Ana ekrana alma (home gesture): HyperOS/iOS ~280 ms küçülme geçişine senkron tek tur dönüş
    LaunchedEffect(userLeaveEvents) {
        userLeaveEvents.collect {
            eyeOrbitAnim.snapTo(0f)
            eyeOrbitAnim.animateTo(
                targetValue = 360f,
                animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)
            )
            eyeOrbitAnim.snapTo(0f)
        }
    }

    // Uygulamaya dönüldüğünde temiz başlangıç konumu
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        animScope.launch {
            eyeOrbitAnim.snapTo(0f)
            backProgressAnim.snapTo(0f)
        }
    }

    // Predictive Back: parmakla birebir küçülme + göz dönüşü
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
            animScope.launch {
                launch {
                    backProgressAnim.animateTo(
                        0f,
                        spring(stiffness = Spring.StiffnessMediumLow)
                    )
                }
                launch {
                    eyeOrbitAnim.animateTo(
                        0f,
                        spring(stiffness = Spring.StiffnessMediumLow)
                    )
                }
            }
            throw e
        }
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
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            KokinaMascot(
                                mood = when {
                                    frogCheer -> KokinaMood.PROUD
                                    state.isOffDayMode -> KokinaMood.SLEEPY
                                    else -> KokinaMood.CALM
                                },
                                modifier = Modifier
                                    .size(28.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) { frogCheer = true },
                                eyeOrbitDegreesProvider = { eyeOrbitAnim.value }
                            )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Kokina",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = tactile.onSurface
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(tactile.surfaceVariant)
                                    .border(1.dp, semantic.amberEdge, RoundedCornerShape(8.dp))
                                    .clickable(onClick = onNavigateToPerformance)
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Bolt,
                                    contentDescription = "Günlük Puan",
                                    tint = semantic.amberFill,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "${state.todayScore} / ${state.dailyScoreTarget}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = tactile.onSurface
                                )
                            }
                        }
                        }
                    },
                    actions = {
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
                                    painter = painterResource(id = R.drawable.ic_off_day_sleep),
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

                        IconButton(onClick = viewModel::openStandaloneFocusMode) {
                            Icon(
                                imageVector = Icons.Outlined.Timer,
                                contentDescription = "Odak Modu",
                                tint = semantic.amberFill
                            )
                        }

                        IconButton(onClick = onNavigateToPerformance) {
                            Icon(
                                imageVector = Icons.Outlined.BarChart,
                                contentDescription = "Performans",
                                tint = semantic.amberFill
                            )
                        }

                        IconButton(onClick = onNavigateToSettings) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = "Ayarlar",
                                tint = tactile.onSurface
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = tactile.background
                    )
                )
            },
            floatingActionButton = {
                TactileFab(onClick = viewModel::openCreateTaskEditor) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = "Yeni ekle",
                        tint = semantic.onAmber
                    )
                }
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
        ) { innerPadding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = 96.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (state.availableUpdateTag != null && state.availableUpdateUrl != null) {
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

                item(key = "home_tabs") {
                    TactileSegmentedControl(
                        options = HomeTab.entries,
                        selected = state.selectedTab,
                        onSelect = viewModel::selectTab,
                        labelProvider = { it.labelTr },
                        activeFillProvider = { tab ->
                            if (tab == HomeTab.TASKS) semantic.tasksFill else semantic.routinesFill
                        },
                        activeEdgeProvider = { tab ->
                            if (tab == HomeTab.TASKS) semantic.tasksEdge else semantic.routinesEdge
                        },
                        onActiveProvider = { tab ->
                            if (tab == HomeTab.TASKS) semantic.onTasks else semantic.onRoutines
                        }
                    )
                }

                if (state.isOffDayMode) {
                    item(key = "off_day_banner") {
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
                                    painter = painterResource(id = R.drawable.ic_off_day_sleep),
                                    contentDescription = null,
                                    tint = semantic.onOffDay,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Düşük enerji modu açık · Yalnızca hafif Off-Day adımları gösteriliyor" +
                                        if (state.hiddenHeavyTaskCount > 0) {
                                            " (${state.hiddenHeavyTaskCount} ağır adım gizli)."
                                        } else {
                                            "."
                                        },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = semantic.onOffDay
                                )
                            }
                        }
                    }
                }

                val focusTask = state.weeklyFocusTask
                if (focusTask != null) {
                    item(key = "weekly_focus_${focusTask.id}") {
                        WeeklyFocusCard(
                            task = focusTask,
                            todayLog = state.weeklyFocusTodayLog,
                            recentPreScores = state.weeklyFocusRecentPreScores,
                            onStartClick = { viewModel.openStartFlow(focusTask) },
                            onCompleteClick = { viewModel.openDirectComplete(focusTask) },
                            onSkipClick = { viewModel.openSkipFlow(focusTask) },
                            onEditClick = { viewModel.openEditTaskEditor(focusTask) },
                            modifier = Modifier.animateItem()
                        )
                    }
                }

                if (state.pendingTasks.isEmpty() && focusTask == null) {
                    item(key = "empty_state") {
                        EmptyBoardState(
                            eyeOrbitDegreesProvider = { eyeOrbitAnim.value },
                            tab = state.selectedTab,
                            isOffDayMode = state.isOffDayMode,
                            hasHandledToday = state.todayHandledTasks.isNotEmpty()
                        )
                    }
                } else if (state.pendingTasks.isNotEmpty()) {
                    items(
                        items = state.pendingTasks,
                        key = { "task_${it.id}" }
                    ) { task ->
                        TaskCard(
                            task = task,
                            onStartClick = { viewModel.openStartFlow(task) },
                            onCompleteClick = { viewModel.openDirectComplete(task) },
                            onSkipClick = { viewModel.openSkipFlow(task) },
                            onEditClick = { viewModel.openEditTaskEditor(task) },
                            modifier = Modifier.animateItem()
                        )
                    }
                }

                if (state.todayHandledTasks.isNotEmpty()) {
                    item(key = "handled_header") {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Bugün Kaydedilenler",
                            style = MaterialTheme.typography.labelLarge,
                            color = tactile.onSurfaceVariant
                        )
                    }

                    items(
                        items = state.todayHandledTasks,
                        key = { "handled_${it.task.id}" }
                    ) { item ->
                        HandledTaskRow(
                            item = item,
                            modifier = Modifier.animateItem()
                        )
                    }
                }
            }
        }

        KokinaIsland(
            minimizedFocusSession = minimizedFocus,
            banner = state.islandBanner,
            onExpandTimer = viewModel::expandTimer,
            onCompleteFromTimer = {
                minimizedFocus?.let { viewModel.finishTimerToComplete(context, it) }
            },
            onEnableOffDayFromSkip = { viewModel.toggleOffDayMode(true) },
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }

    state.startFlow?.let { flow ->
        StartExposureSheet(
            task = flow.task,
            onDismiss = viewModel::dismissStartFlow,
            onStartTimer = { preScore, minutes ->
                viewModel.startTimerFromSheet(context, flow.task, preScore, minutes)
            },
            onOpenCustomFocus = { preScore ->
                viewModel.openCustomFocusFromStartSheet(flow.task, preScore)
            },
            onContinueWithoutTimer = { preScore ->
                viewModel.proceedWithoutTimerFromSheet(flow.task, preScore)
            }
        )
    }

    state.focusModeFlow?.let { flow ->
        FocusModeSheet(
            linkedTask = flow.linkedTask,
            preTensionScore = flow.preTensionScore,
            focusPreferences = state.focusPreferences,
            onDismiss = viewModel::dismissFocusModeSheet,
            onUpdatePreferences = viewModel::updateFocusPreferences,
            onStartFocus = { focusMin, breakMin, cycles ->
                viewModel.startFocusFromSheet(context, flow, focusMin, breakMin, cycles)
            }
        )
    }

    activeFocus?.takeIf { !it.isMinimized }?.let { session ->
        FocusTimerDialog(
            session = session,
            onTogglePause = { viewModel.toggleTimerPause(context) },
            onMinimize = viewModel::minimizeTimer,
            onStop = { viewModel.stopTimer(context) },
            onCompleteClick = { viewModel.finishTimerToComplete(context, session) },
            onSkipClick = { viewModel.finishTimerToSkip(context, session) }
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
            defaultType = flow.defaultType,
            graduationStatus = flow.graduationStatus,
            initialTrackingMode = flow.trackingMode,
            initialReminderConfig = flow.reminderConfig,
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
            onArchive = viewModel::archiveTask
        )
    }
}

@Composable
private fun HandledTaskRow(
    item: TodayHandledTask,
    modifier: Modifier = Modifier
) {
    val tactile = LocalTactileColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = tactile.surfaceVariant.copy(alpha = 0.7f),
        modifier = modifier.fillMaxWidth()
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
