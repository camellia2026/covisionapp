package cn.edu.sicnu.scnujw.core.jwcxk

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 教学周推算：`termStart` → 当前第几周。
 *
 * 课表页、首页今日卡、桌面小部件共用一份口径。此前 ScheduleViewModel / HomeViewModel
 * 各写一份（一份用 WEEKS.between、一份用 DAYS/7，且只有一份做了 take(10) 容错），
 * 这里统一成「按天差 / 7 + 1」，并把结果夹在教学周合法区间内。
 */
object TeachingWeek {
    const val MAX_WEEK = 30

    /**
     * @param termStart 学期起始日（服务端给 `yyyy-MM-dd`，可能带时间后缀）
     * @param cachedWeek 快照里的周次；起始日缺失或算出的周次越界时兜底
     * @return 1..[MAX_WEEK]，都不可用时 null
     */
    fun weekOf(termStart: String?, cachedWeek: Int?, today: LocalDate = LocalDate.now()): Int? {
        val fromDate = termStart
            ?.trim()
            ?.take(10)
            ?.takeIf { it.length == 10 }
            ?.let { raw -> runCatching { LocalDate.parse(raw) }.getOrNull() }
            ?.let { start -> (ChronoUnit.DAYS.between(start, today) / 7 + 1).toInt() }
            ?.takeIf { it in 1..MAX_WEEK }
        return fromDate ?: cachedWeek?.takeIf { it in 1..MAX_WEEK }
    }
}
