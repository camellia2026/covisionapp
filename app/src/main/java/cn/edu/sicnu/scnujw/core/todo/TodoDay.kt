package cn.edu.sicnu.scnujw.core.todo

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 「某一天该看到什么」与「跨天怎么推进」—— 待办里最容易算错的地方。
 *
 * 两条口径（与桌面端一致）：
 *  1. 今天的清单 = 真实条目 + 长期任务派生出来的那几次（虚拟项）；
 *  2. 跨天时，昨天的**未完成**条目按「未完成任务延续」开关二选一：
 *     开 → 顺延到今天（保留 `originDate` 记原计划日）；关 → 留在原日期，进「历史任务」。
 */
object TodoDay {

    /** 一天的清单：真实 + 派生，按「未完成在前、组内按创建时间」。 */
    fun view(doc: TodoDoc, date: LocalDate, today: LocalDate): DayView {
        val real = TodoRules.ofDay(doc.items, date)
        val virtual = TodoRoutines.occurrencesFor(
            routines = doc.routines,
            date = date,
            existing = doc.items,
            today = today,
        )
        val items = (real + virtual).sortedWith(
            compareBy<TodoItem> { it.done }.thenBy { it.createdAt },
        )
        return DayView(date = date, items = items)
    }

    /**
     * 一周七天（周一起）。[monday] 由调用方给 —— 周视图从当前周开始，
     * 不让 core 层再去猜今天是这个月的第几周。
     */
    fun week(monday: LocalDate): List<LocalDate> = (0L..6L).map { monday.plusDays(it) }

    /** 给定日期的所在周的周一。 */
    fun mondayOf(date: LocalDate): LocalDate = date.minusDays((date.dayOfWeek.value - 1).toLong())

    /**
     * 跨天推进：把 [today] 之前所有未完成的条目按 [TodoDoc.carryOver] 处理。
     *
     * - `carryOver = true`：顺延到今天，`originDate` 记最早的原始计划日（顺延多天不会越推越远）；
     * - `carryOver = false`：留在原日期（界面在「历史」段列出，可「放回今天」）。
     *
     * 另外把已完成、且早于 `today - HISTORY_KEEP_DAYS` 的条目删掉，条数累加进
     * [TodoDoc.archived] —— 保留条数而不是无限攒着。
     */
    fun rollover(doc: TodoDoc, today: LocalDate): TodoDoc {
        val cutoff = today.minusDays(TodoRules.HISTORY_KEEP_DAYS)
        var items = doc.items
        var archived = doc.archived

        // 1) 已完成的老条目：删掉，只留计数
        val (expiredDone, keptDone) = items.partition { it.done && it.date < cutoff.toString() }
        if (expiredDone.isNotEmpty()) {
            archived += expiredDone.size
            items = keptDone
        }

        // 2) 未完成的过期条目：按开关顺延或留着
        if (doc.carryOver) {
            val todayText = today.toString()
            items = items.map { item ->
                if (item.done || item.date >= todayText) {
                    item
                } else {
                    item.copy(
                        date = todayText,
                        originDate = item.originDate ?: item.date,
                    )
                }
            }
        }

        // 3) 长期任务的派生去重：同一天同文字的真实条目只留一条
        items = dedupeDerived(items)

        return doc.copy(
            items = items,
            archived = archived,
            log = doc.log.takeLast(TodoRules.LOG_MAX),
        )
    }

    /** 同一天、同来源、同文字的真实条目只留最早的一条（派生撞车时用）。 */
    private fun dedupeDerived(items: List<TodoItem>): List<TodoItem> {
        val seen = HashSet<String>(items.size)
        return items.filter { item ->
            val key = if (item.source.isNullOrEmpty()) null else "${item.date}|${item.source}|${item.text}"
            key == null || seen.add(key)
        }
    }

    /** 历史任务：今天之前、未完成、且没被顺延走的条目。 */
    fun history(doc: TodoDoc, today: LocalDate): List<TodoItem> = TodoRules.overdue(doc.items, today)

    /** 把一条历史任务放回今天。 */
    fun restore(item: TodoItem, today: LocalDate): TodoItem = item.copy(
        date = today.toString(),
        originDate = item.originDate ?: item.date,
    )

    /** 距离某天还有几天（用于「昨天」「3 天前」这类相对日期）。 */
    fun daysBetween(from: LocalDate, to: LocalDate): Long = ChronoUnit.DAYS.between(from, to)

    /** 一周里每天相对今天的位置，供周视图高亮「今天」。 */
    fun weekdayIndex(date: LocalDate): Int = date.dayOfWeek.value - 1

    /** 把 `yyyy-MM-dd` 解析成日期；坏了返回 null（界面按「无日期」处理，不抛）。 */
    fun parse(raw: String?): LocalDate? =
        runCatching { raw?.let(LocalDate::parse) }.getOrNull()

    /** 一周七天的中文标签（周一开头）。 */
    val WEEKDAY_LABELS: List<String> = DayOfWeek.entries.map { "周" + "一二三四五六日"[it.value - 1] }
}
