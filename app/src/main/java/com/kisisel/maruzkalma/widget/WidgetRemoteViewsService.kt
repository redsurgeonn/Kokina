package com.kisisel.maruzkalma.widget

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.kisisel.maruzkalma.R
import com.kisisel.maruzkalma.data.local.AppDatabase
import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.domain.model.LogStatus
import com.kisisel.maruzkalma.domain.model.TaskType
import com.kisisel.maruzkalma.domain.util.DateKeyProvider
import kotlinx.coroutines.runBlocking

class WidgetRemoteViewsService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val rawType = intent.getStringExtra(BaseDoableWidgetProvider.EXTRA_TASK_TYPE)
        val taskType = TaskType.entries.firstOrNull { it.name == rawType } ?: TaskType.ONE_TIME
        return DoableRemoteViewsFactory(applicationContext, taskType)
    }
}

private data class WidgetTaskRow(
    val task: TaskEntity,
    val isCompletedToday: Boolean
)

private class DoableRemoteViewsFactory(
    private val context: Context,
    private val taskType: TaskType
) : RemoteViewsService.RemoteViewsFactory {

    private var rows: List<WidgetTaskRow> = emptyList()

    override fun onCreate() = Unit

    override fun onDataSetChanged() {
        runBlocking {
            val db = AppDatabase.getInstance(context)
            val todayKey = DateKeyProvider.todayKey()
            val activeTasks = db.taskDao().getActiveTasksByTypeOnce(taskType)
            val todayCompletedIds = db.taskLogDao()
                .getLogsForDateOnce(todayKey)
                .filter { it.status == LogStatus.COMPLETED }
                .mapTo(HashSet()) { it.taskId }

            rows = activeTasks.map { task ->
                WidgetTaskRow(
                    task = task,
                    isCompletedToday = task.id in todayCompletedIds
                )
            }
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

        if (row.isCompletedToday) {
            val struck = SpannableString(row.task.title).apply {
                setSpan(StrikethroughSpan(), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            views.setTextViewText(R.id.widget_item_title, struck)
            views.setTextColor(R.id.widget_item_title, Color.parseColor("#88929B"))
            val checkedDrawable = if (taskType == TaskType.ONE_TIME) {
                R.drawable.ic_widget_check_checked_tasks
            } else {
                R.drawable.ic_widget_check_checked_routines
            }
            views.setImageViewResource(R.id.widget_item_check, checkedDrawable)
        } else {
            views.setTextViewText(R.id.widget_item_title, row.task.title)
            views.setTextColor(R.id.widget_item_title, Color.parseColor("#EDF0F2"))
            views.setImageViewResource(R.id.widget_item_check, R.drawable.ic_widget_check_unchecked)
        }

        val toggleFillIn = Intent().apply {
            putExtra(BaseDoableWidgetProvider.EXTRA_CLICK_KIND, BaseDoableWidgetProvider.CLICK_TOGGLE_TASK)
            putExtra(BaseDoableWidgetProvider.EXTRA_TASK_ID, row.task.id)
        }
        views.setOnClickFillInIntent(R.id.widget_item_check, toggleFillIn)

        val openAppFillIn = Intent().apply {
            putExtra(BaseDoableWidgetProvider.EXTRA_CLICK_KIND, BaseDoableWidgetProvider.CLICK_OPEN_APP)
        }
        views.setOnClickFillInIntent(R.id.widget_item_title, openAppFillIn)

        return views
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long = rows.getOrNull(position)?.task?.id ?: position.toLong()

    override fun hasStableIds(): Boolean = true
}
