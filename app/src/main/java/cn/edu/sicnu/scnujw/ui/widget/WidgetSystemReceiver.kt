package cn.edu.sicnu.scnujw.ui.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 开机 / 改系统时间 / 改时区后，把课间闹钟按新时间重排并重画一次。
 *
 * 这三个广播都在 Android 8+ 的隐式广播豁免名单里，静态注册仍然收得到；
 * 日期跨天不单独监听——[WidgetRefresh] 每天至少会排到次日 00:05 一次。
 */
class WidgetSystemReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            -> {
                WidgetRefresh.updateAllAsync(context)
                WidgetRefresh.reschedule(context)
            }
        }
    }
}
