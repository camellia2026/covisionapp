package cn.edu.sicnu.scnujw.ui.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

/** 「今日课程 · 2×2」的 AppWidget 宿主入口。 */
class StudyWidget2x2Receiver : GlanceAppWidgetReceiver() {

    override val glanceAppWidget: GlanceAppWidget = StudyWidget2x2()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetRefresh.reschedule(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        WidgetRefresh.reschedule(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        // 4×2 可能还在：只有两个 provider 都没有实例时才停课间刷新。
        WidgetRefresh.cancelIfNoInstances(context)
    }
}
