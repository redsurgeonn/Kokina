package com.kisisel.maruzkalma.widget

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.kisisel.maruzkalma.R
import com.kisisel.maruzkalma.data.local.AppDatabase
import com.kisisel.maruzkalma.data.preferences.UserPreferencesRepository
import com.kisisel.maruzkalma.data.sync.SocialCacheStore
import com.kisisel.maruzkalma.domain.model.TaskType
import com.kisisel.maruzkalma.domain.sync.SharedCompletionMatcher
import com.kisisel.maruzkalma.domain.util.DateKeyProvider
import kotlinx.coroutines.runBlocking

class WidgetRemoteViewsService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val rawType = intent.getStringExtra(BaseDoableWidgetProvider.EXTRA_TASK_TYPE)
        val taskType = TaskType.entries.firstOrNull { it.name == rawType } ?: TaskType.ONE_TIME
        return DoableRemoteViewsFactory(applicationContext, taskType)
    }
}

private class DoableRemoteViewsFactory(
    private val context: Context,
    private val taskType: TaskType
) : RemoteViewsService.RemoteViewsFactory {

    private val preferencesRepository = UserPreferencesRepository(context)
    private val socialCacheStore = SocialCacheStore(context)
    private var rows: List<WidgetDisplayRow> = emptyList()

    override fun onCreate() = Unit

    override fun onDataSetChanged() {
        runBlocking {
            val db = AppDatabase.getInstance(context)
            val todayKey = DateKeyProvider.todayKey()
            val activeTasks = db.taskDao().getActiveTasksByTypeOnce(taskType)
            val todayLogs = db.taskLogDao().getLogsForDateOnce(todayKey)
            val prefs = preferencesRepository.getPreferencesOnce()
            val socialState = socialCacheStore.readSync()

            rows = WidgetRowBuilder.buildRows(
                taskType = taskType,
                activeTasks = activeTasks,
                todayLogs = todayLogs,
                socialState = socialState,
                myUserId = prefs.supabaseConfig.userId,
                isSignedIn = prefs.supabaseConfig.isAuthenticated,
                todayKey = todayKey
            )
        }
    }

    override fun onDestroy() {
        rows = emptyList()
    }

    override fun getCount(): Int = rows.size

    override fun getViewAt(position: Int): RemoteViews {
        val row = rows.getOrNull(position)
            ?: return RemoteViews(context.packageName, R.layout.widget_task_item)

        val views = RemoteViews(context.packageName, R.layout.widget_task_item)

        if (row.isHandled) {
            val struck = SpannableString(row.title).apply {
                setSpan(StrikethroughSpan(), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            views.setTextViewText(R.id.widget_item_title, struck)
            views.setTextColor(R.id.widget_item_title, Color.parseColor("#88929B"))
            val checkDrawable = when {
                row.isSkipped -> R.drawable.ic_widget_check_skipped
                taskType == TaskType.ONE_TIME -> R.drawable.ic_widget_check_checked_tasks
                else -> R.drawable.ic_widget_check_checked_routines
            }
            views.setImageViewResource(R.id.widget_item_check, checkDrawable)
        } else {
            views.setTextViewText(R.id.widget_item_title, row.title)
            views.setTextColor(R.id.widget_item_title, Color.parseColor("#EDF0F2"))
            views.setImageViewResource(R.id.widget_item_check, R.drawable.ic_widget_check_unchecked)
        }

        if (row.isShared) {
            val sharedId = row.sharedItemId.orEmpty()
            val sharedType = row.sharedItemType ?: SharedCompletionMatcher.ITEM_TYPE_TASK
            val nextStatus = if (row.isHandled) null else SharedCompletionMatcher.STATUS_DONE

            val toggleSharedFillIn = Intent().apply {
                putExtra(BaseDoableWidgetProvider.EXTRA_CLICK_KIND, BaseDoableWidgetProvider.CLICK_SHARED_STATUS)
                putExtra(BaseDoableWidgetProvider.EXTRA_SHARED_ITEM_ID, sharedId)
                putExtra(BaseDoableWidgetProvider.EXTRA_SHARED_ITEM_TYPE, sharedType)
                if (nextStatus != null) {
                    putExtra(BaseDoableWidgetProvider.EXTRA_SHARED_TARGET_STATUS, nextStatus)
                }
            }
            views.setOnClickFillInIntent(R.id.widget_item_check, toggleSharedFillIn)

            if (!row.isHandled) {
                views.setViewVisibility(R.id.widget_item_skip, View.VISIBLE)
                val skipFillIn = Intent().apply {
                    putExtra(BaseDoableWidgetProvider.EXTRA_CLICK_KIND, BaseDoableWidgetProvider.CLICK_SHARED_STATUS)
                    putExtra(BaseDoableWidgetProvider.EXTRA_SHARED_ITEM_ID, sharedId)
                    putExtra(BaseDoableWidgetProvider.EXTRA_SHARED_ITEM_TYPE, sharedType)
                    putExtra(BaseDoableWidgetProvider.EXTRA_SHARED_TARGET_STATUS, SharedCompletionMatcher.STATUS_SKIPPED)
                }
                views.setOnClickFillInIntent(R.id.widget_item_skip, skipFillIn)
            } else {
                views.setViewVisibility(R.id.widget_item_skip, View.GONE)
            }

            views.setViewVisibility(R.id.widget_item_partner_kokina, View.VISIBLE)
            views.setImageViewResource(
                R.id.widget_item_partner_kokina,
                if (row.partnerCompleted) {
                    R.drawable.ic_widget_partner_kokina_lit
                } else {
                    R.drawable.ic_widget_partner_kokina_dim
                }
            )
        } else {
            views.setViewVisibility(R.id.widget_item_skip, View.GONE)
            views.setViewVisibility(R.id.widget_item_partner_kokina, View.GONE)

            val toggleFillIn = Intent().apply {
                putExtra(BaseDoableWidgetProvider.EXTRA_CLICK_KIND, BaseDoableWidgetProvider.CLICK_TOGGLE_TASK)
                putExtra(BaseDoableWidgetProvider.EXTRA_TASK_ID, row.taskId ?: -1L)
            }
            views.setOnClickFillInIntent(R.id.widget_item_check, toggleFillIn)
        }

        val openAppFillIn = Intent().apply {
            putExtra(BaseDoableWidgetProvider.EXTRA_CLICK_KIND, BaseDoableWidgetProvider.CLICK_OPEN_APP)
        }
        views.setOnClickFillInIntent(R.id.widget_item_title, openAppFillIn)

        return views
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long = rows.getOrNull(position)?.stableId ?: position.toLong()

    override fun hasStableIds(): Boolean = true
}
