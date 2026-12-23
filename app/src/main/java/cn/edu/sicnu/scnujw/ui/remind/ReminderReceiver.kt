package cn.edu.sicnu.scnujw.ui.remind

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import cn.edu.sicnu.scnujw.core.remind.ReminderPlanner
import cn.edu.sicnu.scnujw.ui.remind.ReminderScheduler.ACTION_WAKE
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 提醒的广播入口（2.2.9）。
 *
 * 五个系统广播都会重排闹钟 —— 单次闹钟在开机、改时间、改时区、覆盖安装之后
 * **系统不保证还留着**，不重排就等于永久失效：
 *
 * | 广播 | 为什么要听 |
 * |---|---|
 * | `BOOT_COMPLETED` | 闹钟全部丢失 |
 * | `TIME_SET` | 墙钟被改，绝对时刻全错位 |
 * | `TIMEZONE_CHANGED` | 同上（我们按本地时区解释课表钟点） |
 * | `MY_PACKAGE_REPLACED` | 覆盖安装后闹钟不保证保留 |
 * | `SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` | 用户刚授权/收回精确闹钟，要按新能力重排 |
 *
 * **不复用 `WidgetSystemReceiver`**：那个住在 `ui/widget`，语义是「小部件重画」。
 * 把提醒塞进去，将来删掉小部件的同时会把提醒一起带走。代价是开机多读一次课表快照
 * （毫秒级），换来两条链彻底解耦。
 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val app = context.applicationContext

        if (action == ACTION_DISMISS) {
            val fingerprint = intent.getStringExtra(EXTRA_FINGERPRINT) ?: return
            val atSeconds = intent.getLongExtra(EXTRA_AT_SECONDS, 0L)
            val nowSeconds = System.currentTimeMillis() / 1000
            // 只有「事件还没开始」时才记成忽略。
            //
            // 删除意图有两个触发源：用户划掉 / 点「本次不再提醒」，以及 setTimeoutAfter 到点自动消失。
            // 后者在事件开始的那一刻发生（上课了、开考了），这时记下指纹没有意义，还会让
            // "这个提醒发过了"和"学生主动跳过"混成同一件事 —— 排查时看不出差别。
            if (atSeconds > 0 && atSeconds <= nowSeconds) return
            ReminderPrefs.dismiss(app, fingerprint, if (atSeconds > 0) atSeconds else nowSeconds)
            return
        }

        when (action) {
            ACTION_WAKE,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            ACTION_EXACT_ALARM_PERMISSION,
            -> {
                // 两个广播都会走到这里，用 goAsync + 协程：读盘与发通知都不该在主线程做，
                // 但系统给的存活时间很短（约 10 秒），finally 里一定要 finish。
                val pending = goAsync()
                scope.launch {
                    try {
                        ReminderEngine.run(app)
                    } catch (_: Throwable) {
                        // 广播里抛异常会直接变成崩溃；失败就排到次日 00:05 再试一次
                        runCatching {
                            ReminderScheduler.armAt(
                                app,
                                ReminderPlanner.fallbackArmAt(java.time.LocalDateTime.now()),
                            )
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_DISMISS = "cn.edu.sicnu.scnujw.remind.DISMISS"
        const val EXTRA_FINGERPRINT = "fingerprint"
        const val EXTRA_AT_SECONDS = "atSeconds"

        /** 系统常量在 `AlarmManager` 上，但取值与 intent-filter 里的字符串一致。 */
        const val ACTION_EXACT_ALARM_PERMISSION = "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"

        /** 广播的存活时间很短，用一个进程内单线程 scope 就够了，不需要保活。 */
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
