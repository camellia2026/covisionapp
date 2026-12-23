package cn.edu.sicnu.scnujw.ui.common

import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 数据源标签（「实时」/「缓存 MM-dd HH:mm」）→ 新鲜度角标入参。
 *
 * 各页面原来各自复制一份正则与换算（学习进度页就这么写了一份），
 * 这里收成唯一实现：**来源字符串只有两种合法形态**，
 *  - `DATA_SOURCE_LIVE`（"实时"）；
 *  - `ScoreCache.dailyLabel(...)` 产出的 `MM-dd HH:mm`。
 * 认不出来就只显示「缓存」，不猜时间。
 */
private val CachedLabelPattern = Regex("""(\d{2})-(\d{2}) (\d{2}):(\d{2})""")

fun freshnessOf(source: String): ScnuFreshness = when {
    source.isBlank() -> ScnuFreshness.Updated
    source == DATA_SOURCE_LIVE -> ScnuFreshness.Live
    else -> ScnuFreshness.Cached
}

fun millisOf(source: String): Long? {
    val m = CachedLabelPattern.find(source) ?: return null
    // 2 月 29 日等日期在非闰年会抛异常：解析失败就只显示「缓存」，不冒崩溃风险
    return runCatching {
        val now = LocalDateTime.now()
        var at = LocalDateTime.of(
            now.year,
            m.groupValues[1].toInt(),
            m.groupValues[2].toInt(),
            m.groupValues[3].toInt(),
            m.groupValues[4].toInt(),
        )
        if (at.isAfter(now)) at = at.minusYears(1)
        at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.getOrNull()
}
