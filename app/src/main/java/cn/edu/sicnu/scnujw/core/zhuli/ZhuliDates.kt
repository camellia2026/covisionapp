package cn.edu.sicnu.scnujw.core.zhuli

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 账单查询区间：官方 H5 用「账户创建时间 → 现在」一次拉全量，不分页。
 *
 * 旧会话没有 `createdAt` 时回退 5 年；`create_at` 可能是 `yyyy-MM-dd HH:mm:ss`、
 * `yyyy-MM-dd` 或带 `T` 的 ISO，统一归一成接口要求的格式。
 */
internal fun zhuliBillRange(createdAt: String?): Pair<String, String> {
    val zone = TimeZone.getTimeZone("Asia/Shanghai")
    val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).apply { timeZone = zone }
    val end = Calendar.getInstance(zone).apply {
        set(Calendar.HOUR_OF_DAY, 23)
        set(Calendar.MINUTE, 59)
        set(Calendar.SECOND, 59)
        set(Calendar.MILLISECOND, 0)
    }
    val normalized = createdAt?.trim()?.let { raw ->
        when {
            raw.matches(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}")) -> raw
            raw.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) -> "$raw 00:00:00"
            raw.contains("T") -> raw.substringBefore('.').replace('T', ' ').take(19)
            else -> null
        }
    }
    val start = normalized ?: run {
        val fallback = Calendar.getInstance(zone).apply { add(Calendar.YEAR, -5) }
        fmt.format(fallback.time)
    }
    return start to fmt.format(end.time)
}

internal fun formatZhuliStamp(millis: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.ROOT).format(Date(millis))
