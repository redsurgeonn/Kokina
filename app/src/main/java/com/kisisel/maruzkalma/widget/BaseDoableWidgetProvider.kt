package com.kisisel.maruzkalma.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.widget.RemoteViews
import com.kisisel.maruzkalma.MainActivity
import com.kisisel.maruzkalma.MaruzKalmaApp
import com.kisisel.maruzkalma.R
import com.kisisel.maruzkalma.domain.model.TaskType
import com.kisisel.maruzkalma.domain.score.ScoreCalculator
import com.kisisel.maruzkalma.domain.sync.SharedCompletionMatcher
import com.kisisel.maruzkalma.domain.util.DateKeyProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

abstract class BaseDoableWidgetProvider : AppWidgetProvider() {

    abstract val taskType: TaskType
    abstract val headerTitle: String

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        appWidgetIds.forEach { appWidgetId ->
            val views = RemoteViews(context.packageName, R.layout.widget_doable_list)
            views.setTextViewText(R.id.widget_title, headerTitle)
            val headerColor = if (taskType == TaskType.ONE_TIME) {
                Color.parseColor("#2EA8F2")
            } else {
                Color.parseColor("#2EB872")
            }
            views.setTextColor(R.id.widget_title, headerColor)

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPendingIntent = PendingIntent.getActivity(
                context,
                taskType.ordinal + 100,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent)
            views.setOnClickPendingIntent(R.id.widget_title, openAppPendingIntent)

            val serviceIntent = Intent(context, WidgetRemoteViewsService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                putExtra(EXTRA_TASK_TYPE, taskType.name)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            views.setRemoteAdapter(R.id.widget_list_view, serviceIntent)
            views.setEmptyView(R.id.widget_list_view, R.id.widget_empty_view)

            val itemActionIntent = Intent(context, this::class.java).apply {
                action = ACTION_WIDGET_ITEM_CLICK
            }
            val mutableFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE
            } else {
                0
            }
            val templatePendingIntent = PendingIntent.getBroadcast(
                context,
                appWidgetId,
                itemActionIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or mutableFlag
            )
            views.setPendingIntentTemplate(R.id.widget_list_view, templatePendingIntent)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action != ACTION_WIDGET_ITEM_CLICK) return

        val clickKind = intent.getStringExtra(EXTRA_CLICK_KIND)
        if (clickKind == CLICK_OPEN_APP) {
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            context.startActivity(launchIntent)
            return
        }

        if (clickKind == CLICK_TOGGLE_TASK) {
            val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)
            if (taskId <= 0L) return

            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val app = context.applicationContext as MaruzKalmaApp
                    app.container.exposureRepository.toggleQuickCompleteFromWidget(taskId)
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }

        if (clickKind == CLICK_SHARED_TOGGLE_DONE || clickKind == CLICK_SHARED_SKIP || clickKind == CLICK_SHARED_STATUS) {
            val itemId = intent.getStringExtra(EXTRA_SHARED_ITEM_ID)?.takeIf { it.isNotBlank() } ?: return
            val itemType = intent.getStringExtra(EXTRA_SHARED_ITEM_TYPE) ?: SharedCompletionMatcher.ITEM_TYPE_TASK

            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val app = context.applicationContext as MaruzKalmaApp
                    val todayKey = DateKeyProvider.todayKey()
                    val prefs = app.container.preferencesRepository.getPreferencesOnce()
                    val myUid = prefs.supabaseConfig.userId
                    val targetStatus = when (clickKind) {
                        CLICK_SHARED_TOGGLE_DONE -> {
                            val dateKey = SharedCompletionMatcher.completionDateFor(itemType, todayKey)
                            val myRow = app.container.socialRepository.socialState.value.sharedCompletions
                                .lastOrNull { it.itemId == itemId && it.userId == myUid && it.completionDate == dateKey }
                            val currentStatus = SharedCompletionMatcher.parseStatus(myRow?.status)
                            SharedCompletionMatcher.nextStatusForPrimaryToggle(currentStatus)
                        }
                        CLICK_SHARED_SKIP -> SharedCompletionMatcher.nextStatusForExplicitSkip()
                        else -> intent.getStringExtra(EXTRA_SHARED_TARGET_STATUS)
                    }
                    val res = app.container.socialRepository.setOwnCompletionStatus(
                        itemId = itemId,
                        itemType = itemType,
                        localTodayKey = todayKey,
                        status = targetStatus
                    )
                    if (res.isSuccess) {
                        app.container.socialRepository.touchLastActiveDebounced()
                        if (prefs.supabaseConfig.isAuthenticated && myUid.isNotBlank()) {
                            val tasksById = app.container.exposureRepository.getActiveTasksOnce().associateBy { it.id }
                            val todayLogs = app.container.database.taskLogDao().getLogsForDateOnce(todayKey)
                            val personalScore = ScoreCalculator.totalScoreForLogs(todayLogs, tasksById)
                            val sharedScore = SharedCompletionMatcher.dailyScoreForMyCompletions(
                                state = app.container.socialRepository.socialState.value,
                                myUserId = myUid,
                                localTodayKey = todayKey
                            )
                            app.container.socialRepository.syncProfileStatsNow(
                                dailyPoints = personalScore + sharedScore,
                                dailyTarget = prefs.dailyScoreTarget,
                                isOffDay = prefs.isOffDayMode,
                                statsDate = todayKey
                            )
                        }
                    }
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }

    companion object {
        const val ACTION_WIDGET_ITEM_CLICK = "com.kisisel.maruzkalma.widget.ACTION_ITEM_CLICK"
        const val EXTRA_TASK_TYPE = "extra_task_type"
        const val EXTRA_TASK_ID = "extra_task_id"
        const val EXTRA_CLICK_KIND = "extra_click_kind"
        const val EXTRA_SHARED_ITEM_ID = "extra_shared_item_id"
        const val EXTRA_SHARED_ITEM_TYPE = "extra_shared_item_type"
        const val EXTRA_SHARED_TARGET_STATUS = "extra_shared_target_status"
        const val CLICK_TOGGLE_TASK = "toggle_task"
        const val CLICK_SHARED_TOGGLE_DONE = "shared_toggle_done"
        const val CLICK_SHARED_SKIP = "shared_skip"
        const val CLICK_SHARED_STATUS = "shared_status"
        const val CLICK_OPEN_APP = "open_app"
    }
}
