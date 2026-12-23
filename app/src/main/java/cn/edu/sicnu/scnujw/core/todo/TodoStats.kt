package cn.edu.sicnu.scnujw.core.todo

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 统计：全部从 [TodoDoc.log]（完成记录）算，不额外存一份计数。
 *
 * 口径：
 *  - 「累计完成」= 日志条数；关闭「未完成任务延续」后历史条目不会重复计入，因为没有第二条日志；
 *  - 「连续打卡」= 从今天往回数，**有完成记录**的连续天数；今天还没完成不算断，对比昨天。
 *  - 热力图按本地时区切日（`ZoneId.systemDefault()`），跨时区旅行时可能有一天偏差，
 *    但不会导致崩溃或负数。
 */
data class TodoStats(
    val totalDone: Int,
    val streakDays: Int,
    val last7Days: Int,
    val completionRate: Float,
    /** 最近 14 天，最早在前。 */
    val daily: List<DayCount>,
    /** 最近 15 周 × 7 天，最早在前；每项是该天完成数。 */
    val heatmap: List<List<Int>>,
    val recent: List<DoneEvent>,
)

data class DayCount(
    val date: LocalDate,
    val done: Int,
    val total: Int,
)

object TodoStatsCalc {

    private const val TREND_DAYS = 14
    private const val HEATMAP_WEEKS = 15

    fun compute(doc: TodoDoc, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): TodoStats {
        val byDay: Map<LocalDate, Int> = doc.log
            .mapNotNull { event ->
                val date = runCatching {
                    Instant.ofEpochMilli(event.at).atZone(zone).toLocalDate()
                }.getOrNull()
                date
            }
            .groupingBy { it }
            .eachCount()

        val total = doc.log.size
        val streak = streak(byDay, today)
        val last7 = (0L until 7L).sumOf { byDay[today.minusDays(it)] ?: 0 }

        // 14 天条形：完成数来自日志，总数来自当天的真实条目（含已完成的）
        val daily = (TREND_DAYS - 1 downTo 0).map { offset ->
            val date = today.minusDays(offset.toLong())
            DayCount(
                date = date,
                done = byDay[date] ?: 0,
                total = doc.items.count { it.date == date.toString() },
            )
        }

        val planned = doc.items.size
        val rate = if (planned == 0) 0f else (doc.items.count { it.done }.toFloat() / planned)

        // 热力图：最后一列是本周，往前推 14 周；周一开头
        val monday = TodoDay.mondayOf(today)
        val heatmap = (HEATMAP_WEEKS - 1 downTo 0).map { weeksAgo ->
            val start = monday.minusWeeks(weeksAgo.toLong())
            (0L..6L).map { dayOffset ->
                val date = start.plusDays(dayOffset)
                if (date.isAfter(today)) 0 else byDay[date] ?: 0
            }
        }

        return TodoStats(
            totalDone = total,
            streakDays = streak,
            last7Days = last7,
            completionRate = rate,
            daily = daily,
            heatmap = heatmap,
            recent = doc.log.takeLast(8).reversed(),
        )
    }

    /**
     * 连续打卡：
     *  - 今天有记录 → 从今天开始数；
     *  - 今天还没记录 → 从昨天开始数（今天还没结束，不算断）。
     */
    private fun streak(byDay: Map<LocalDate, Int>, today: LocalDate): Int {
        var cursor = if (byDay.containsKey(today)) today else today.minusDays(1)
        // 一次都没完成过：返回 0，不要显示「连续 1 天」
        if (!byDay.containsKey(cursor)) return 0
        var days = 0
        while (byDay.containsKey(cursor)) {
            days++
            cursor = cursor.minusDays(1)
        }
        return days
    }

    /** 完成一条时追加日志；超过 [TodoRules.LOG_MAX] 从最早开始丢。 */
    fun logDone(doc: TodoDoc, item: TodoItem, at: Long): TodoDoc {
        val event = DoneEvent(text = item.text, at = at, source = item.source)
        return doc.copy(log = (doc.log + event).takeLast(TodoRules.LOG_MAX))
    }
}
