package cn.edu.sicnu.scnujw.ui.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

/** 「今日课程」的 AppWidget 宿主入口。 */
class StudyWidgetReceiver : GlanceAppWidgetReceiver() {

    override val glanceAppWidget: GlanceAppWidget = StudyWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        // 课程按课间边界刷新：添加卡片时就把下一次唤醒排上。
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
        // 2×2 可能还在：只有两个 provider 都没有实例时才停课间刷新。
        WidgetRefresh.cancelIfNoInstances(context)
    }
}
