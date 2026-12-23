package cn.edu.sicnu.scnujw.ui.widget

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/** 课间边界/跨天的那一次刷新；跑完立刻排下一次。 */
class WidgetRefreshWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        WidgetRefresh.updateAll(applicationContext)
        WidgetRefresh.reschedule(applicationContext)
        return Result.success()
    }
}
