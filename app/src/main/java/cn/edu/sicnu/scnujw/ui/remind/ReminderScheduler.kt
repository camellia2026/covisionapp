package cn.edu.sicnu.scnujw.ui.remind

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 提醒的闹钟链（2.2.9）。
 *
 * **全局只有一条** pending intent。参考实现（iSicnu）也是这么做的：每次唤醒先 cancel
 * 再 set，天然幂等，也不用维护「哪几条闹钟还活着」的表。
 *
 * 精确与非精确的取舍：
 *  - 有 `SCHEDULE_EXACT_ALARM` 就 `setExactAndAllowWhileIdle`；
 *  - 没有（用户收回 / 厂商默认关闭 / 抛 SecurityException）就退回 `setAndAllowWhileIdle`。
 *    **不用 `set()`**：Doze 下它可能被推到几十分钟后，那就不是「课前 15 分钟」了。
 *  - 敢退回不精确的全部理由：提醒窗口有 15 分钟，晚到十分钟仍然在
 *    `fireAt <= now < at` 之内，照样会发（见 `ReminderPlanner.due`）。
 */
object ReminderScheduler {

    /** 唤醒广播的 action；接收器只认这一个（外加开机/改时间那几条）。 */
    const val ACTION_WAKE = "cn.edu.sicnu.scnujw.remind.WAKE"

    /** 请求码：提醒链专用，与淋浴的 7000/7600、WslBind 的 4201 不冲突。 */
    private const val RC_ALARM = 8100

    private fun alarmIntent(ctx: Context): PendingIntent {
        val intent = Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_WAKE)
        return PendingIntent.getBroadcast(
            ctx,
            RC_ALARM,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** 先 cancel 再 set：同一个 PendingIntent 重复 set 会覆盖，但 cancel 让「没排上」也不会留旧的。 */
    fun armAt(ctx: Context, at: LocalDateTime) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = alarmIntent(ctx)
        am.cancel(pi)
        val millis = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (canScheduleExact(ctx)) {
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
                return
            } catch (_: SecurityException) {
                // 用户在设置里刚收回：继续走不精确分支，不要抛给调用方
            }
        }
        runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi) }
    }

    fun cancel(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        runCatching { am.cancel(alarmIntent(ctx)) }
    }

    fun canScheduleExact(ctx: Context): Boolean {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return false
        return Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
    }

    /** 跳到系统的「闹钟和提醒」授权页；个别 ROM 没有这个页面时退回应用详情。 */
    fun requestExactIntent(ctx: Context): Intent {
        val detail = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT < 31) return detail
        return Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
            .setData(Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .takeIf { it.resolveActivity(ctx.packageManager) != null } ?: detail
    }
}
