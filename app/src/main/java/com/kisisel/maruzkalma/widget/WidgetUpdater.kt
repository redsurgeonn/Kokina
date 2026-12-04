package com.kisisel.maruzkalma.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import com.kisisel.maruzkalma.R

object WidgetUpdater {
    fun refreshAll(context: Context) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext) ?: return

        val taskIds = manager.getAppWidgetIds(
            ComponentName(appContext, TasksWidgetProvider::class.java)
        )
        if (taskIds.isNotEmpty()) {
            manager.notifyAppWidgetViewDataChanged(taskIds, R.id.widget_list_view)
            TasksWidgetProvider().onUpdate(appContext, manager, taskIds)
        }

        val routineIds = manager.getAppWidgetIds(
            ComponentName(appContext, RoutinesWidgetProvider::class.java)
        )
        if (routineIds.isNotEmpty()) {
            manager.notifyAppWidgetViewDataChanged(routineIds, R.id.widget_list_view)
            RoutinesWidgetProvider().onUpdate(appContext, manager, routineIds)
        }
    }
}
