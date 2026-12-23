package cn.edu.sicnu.scnujw.ui.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.glance.appwidget.updateAll
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import cn.edu.sicnu.scnujw.core.jwcxk.TeachingWeek
import cn.edu.sicnu.scnujw.core.net.ScheduleCache
import cn.edu.sicnu.scnujw.core.widget.WidgetTiming
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/**
 * 小部件刷新链路。
 *
 * 触发源有三个，缺一不可：
 *  1. 课表写盘（[cn.edu.sicnu.scnujw.core.net.ScheduleCache.write] 之后）——数据变了立刻重画；
 *  2. 课间边界——一次性 WorkManager 任务卡在下一节上课/下课，翻「正在上课」；
 *  3. 开机 / 改时间 / 改时区——重排上一条任务并重画。
 *
 * 系统的 `updatePeriodMillis` 只做保底：最小 30 分钟、会被合并，精确到课间的刷新靠
 * WorkManager；但华为/小米等省电策略会延迟 deferrable 任务，周期广播至少保证卡片
 * 不会长期停在旧状态（两条 `*_info.xml` 里设为 1800000）。
 */
object WidgetRefresh {
    private const val TAG = "WidgetRefresh"
    private const val UNIQUE_WORK = "widget_today_refresh"

    /** 至少隔一分钟再醒，避免边界恰好等于 now 时产生 0 延迟的空转。 */
    private const val MIN_DELAY_MS = 60_000L

    /** 最长排到明天此刻：没有课表数据时也要保证跨天重画。 */
    private const val MAX_DELAY_MS = 26L * 60 * 60 * 1000

    suspend fun updateAll(context: Context) {
        val app = context.applicationContext
        // 4×2 与 2×2 两张课程卡共用同一条数据链路，必须一起重画。
        runCatching { StudyWidget().updateAll(app) }
            .onFailure { Log.w(TAG, "更新 4×2 课程小部件失败", it) }
        runCatching { StudyWidget2x2().updateAll(app) }
            .onFailure { Log.w(TAG, "更新 2×2 课程小部件失败", it) }
    }

    /** 给非挂起调用点（ViewModel / BroadcastReceiver）用：不阻塞调用线程。 */
    fun updateAllAsync(context: Context) {
        val app = context.applicationContext
        CoroutineScope(Dispatchers.Default).launch { updateAll(app) }
    }

    /**
     * 课表写盘后的统一入口：立刻重画 + 按新课表重排课间刷新。
     *
     * 2.2.9 起顺带重排提醒闹钟：这里是「课表变了」的唯一收口，提醒与课表必须同一个节拍。
     * 只加一行转调，提醒自己的生命周期仍由 `ReminderReceiver` 独立持有 ——
     * 将来删掉小部件相关代码不该把提醒一起带走。
     */
    fun onScheduleWritten(context: Context) {
        updateAllAsync(context)
        reschedule(context)
        runCatching { cn.edu.sicnu.scnujw.ui.remind.ReminderEngine.rearm(context) }
    }

    /**
     * 把「下次醒来的任务」替换成基于当前时刻重新算出的那一个。
     * 用 REPLACE 而不是 KEEP：旧的闹钟是按旧课表算的，数据一变就必须作废。
     */
    fun reschedule(context: Context, now: LocalDateTime = LocalDateTime.now()) {
        val app = context.applicationContext
        val delay = delayUntilNextWake(app, now)
        val request = OneTimeWorkRequestBuilder<WidgetRefreshWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .build()
        runCatching {
            WorkManager.getInstance(app)
                .enqueueUniqueWork(UNIQUE_WORK, ExistingWorkPolicy.REPLACE, request)
        }.onFailure { Log.w(TAG, "排下一次刷新失败", it) }
    }

    fun cancel(context: Context) {
        runCatching { WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK) }
            .onFailure { Log.w(TAG, "取消刷新任务失败", it) }
    }

    /**
     * 某一张课程卡被移除时调用：4×2 与 2×2 共用同一条课间任务，
     * 只有两个 provider 都没有实例才真正取消，避免误停另一张卡。
     */
    fun cancelIfNoInstances(context: Context) {
        val app = context.applicationContext
        val manager = AppWidgetManager.getInstance(app)
        val has4x2 = manager.getAppWidgetIds(
            ComponentName(app, StudyWidgetReceiver::class.java),
        ).isNotEmpty()
        val has2x2 = manager.getAppWidgetIds(
            ComponentName(app, StudyWidget2x2Receiver::class.java),
        ).isNotEmpty()
        if (!has4x2 && !has2x2) cancel(app)
    }

    /** 纯计算，便于单测：下一次刷新还有多少毫秒。 */
    internal fun delayUntilNextWake(context: Context, now: LocalDateTime): Long {
        val wakeAt = wakeAt(context, now)
        return Duration.between(now, wakeAt).toMillis().coerceIn(MIN_DELAY_MS, MAX_DELAY_MS)
    }

    private fun wakeAt(context: Context, now: LocalDateTime): LocalDateTime {
        // 读快照失败（未登录 / 文件损坏 / 换号被清）时退回「明天 00:05」：
        // 桌面卡片至少要跨天变一次，不能永远停在前一天。
        // 2.2.3：本地课程也参与「下一次上下课」的推算
        val cached = runCatching { cn.edu.sicnu.scnujw.core.schedule.LocalCourses.merged(context) }.getOrNull()
            ?: return now.toLocalDate().plusDays(1).atTime(0, 5)
        val week = TeachingWeek.weekOf(cached.termStart, cached.weekIndex, now.toLocalDate())
        return WidgetTiming.nextWakeAt(now, cached.sessions, week)
    }
}
