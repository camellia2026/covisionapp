package cn.edu.sicnu.scnujw.core.todo

import java.time.LocalDate
import java.util.UUID

/**
 * 每日待办（本机、离线）。
 *
 * 口径对齐参考实现（`每日待办` 桌面端）：待办挂在**某一天**上，勾选完成后沉到列表底部，
 * 跨天不自动顺延 —— 「今天没做完」与「明天要做」是两件事，混在一起会让人分不清
 * 哪条是今天必须交的。历史条目按 [TodoRules.HISTORY_KEEP_DAYS] 天滚动清理，避免无限膨胀。
 *
 * 2.1.9 起一条待办多带两个字段：
 *  - [doneAt]：完成时刻。统计（连续打卡 / 热力图）靠它算，不再只看 `done`；
 *  - [source] / [originDate]：这条是从哪来的（长期任务 / 某个项目 / 顺延过来的原计划日）。
 *    没有来源时是 null，界面不画来源标签。
 *
 * 只存本机：不联网、不参与任何数据源可信度判断，与教务数据完全隔离。
 */
data class TodoItem(
    val id: String,
    val text: String,
    val done: Boolean,
    /** 归属日期 `yyyy-MM-dd`。 */
    val date: String,
    /** 创建时刻（毫秒）：同一组内按它排序，保证「新加的排在后面」。 */
    val createdAt: Long,
    /** 完成时刻（毫秒）；未完成为 null。 */
    val doneAt: Long? = null,
    /** 来源标签（「长期任务」或项目名）；手工添加为 null。 */
    val source: String? = null,
    /** 顺延 / 进历史时保留的**原计划日**；与 [date] 相同或为 null 时不显示。 */
    val originDate: String? = null,
) {
    /**
     * 从长期任务「派生」出来、还没落盘的那一次：只用于画界面，
     * 勾选时才真正写进当天的列表（见 `TodoRoutine.completeOccurrence`）。
     */
    val virtual: Boolean get() = id.startsWith(VIRTUAL_PREFIX)

    companion object {
        internal const val VIRTUAL_PREFIX = "vr_"
        fun virtualId(routineId: String, date: String): String = "$VIRTUAL_PREFIX${routineId}_$date"
        fun isVirtualId(id: String): Boolean = id.startsWith(VIRTUAL_PREFIX)
    }
}

/** 纯规则：可被 JVM 单测直接锁住。 */
object TodoRules {
    /** 单条上限：卡片一行放得下的量，再长也读不完。 */
    const val MAX_TEXT = 80

    /** 一天最多 40 条：再多说明这不是「今日待办」而是任务管理。 */
    const val MAX_PER_DAY = 40

    /** 历史任务保留天数：没做完的留在「历史」里 3 天，之后只记条数。 */
    const val HISTORY_KEEP_DAYS = 3L

    /** 完成日志上限：统计只回看得到最近 800 条，再多就没意义了。 */
    const val LOG_MAX = 800

    /** 去首尾空白、中间连续空白压成一个空格，并按 [MAX_TEXT] 截断。 */
    fun normalize(raw: String): String =
        raw.trim().replace(Regex("[ \t\n]+"), " ").take(MAX_TEXT)

    fun newId(): String = UUID.randomUUID().toString()

    /**
     * 加一条。文本为空或当天已满时原样返回（用 `===` 判断是否真的变了，
     * 调用方据此决定要不要落盘）。
     */
    fun add(
        list: List<TodoItem>,
        text: String,
        date: LocalDate,
        now: Long,
        id: String = newId(),
        source: String? = null,
        originDate: String? = null,
    ): List<TodoItem> {
        val normalized = normalize(text)
        if (normalized.isEmpty()) return list
        val day = date.toString()
        if (list.count { it.date == day } >= MAX_PER_DAY) return list
        return list + TodoItem(
            id = id,
            text = normalized,
            done = false,
            date = day,
            createdAt = now,
            source = source,
            originDate = originDate,
        )
    }

    /** 勾选翻转；由未完成 → 完成时补 [TodoItem.doneAt]，改回未完成时清掉。 */
    fun toggle(list: List<TodoItem>, id: String, now: Long = System.currentTimeMillis()): List<TodoItem> =
        list.map {
            when {
                it.id != id -> it
                it.done -> it.copy(done = false, doneAt = null)
                else -> it.copy(done = true, doneAt = now)
            }
        }

    fun remove(list: List<TodoItem>, id: String): List<TodoItem> =
        list.filterNot { it.id == id }

    fun setText(list: List<TodoItem>, id: String, text: String): List<TodoItem> {
        val normalized = normalize(text)
        if (normalized.isEmpty()) return list
        return list.map { if (it.id == id) it.copy(text = normalized) else it }
    }

    /** 只清空指定日期的已完成项；其它日期的历史不动。 */
    fun clearDone(list: List<TodoItem>, date: LocalDate): List<TodoItem> {
        val day = date.toString()
        return list.filterNot { it.date == day && it.done }
    }

    /** 某一天的待办：未完成在前、已完成沉底；两组内都按创建时间升序。 */
    fun ofDay(list: List<TodoItem>, date: LocalDate): List<TodoItem> {
        val day = date.toString()
        return list
            .filter { it.date == day }
            .sortedWith(compareBy<TodoItem> { it.done }.thenBy { it.createdAt })
    }

    /**
     * 丢掉早于 `today - keepDays` 的条目；日期解析失败的条目一并丢掉（无法判断归属）。
     *
     * 注意：这是 2.1.8 的「按天滚动删除」口径，2.1.9 起只用于 [TodoDoc] 里
     * **已完成**条目的清理。未完成的过期条目走「历史任务」，由
     * `TodoDay.rollover` 处理，不能在这里静默删掉。
     */
    fun prune(list: List<TodoItem>, today: LocalDate, keepDays: Long = HISTORY_KEEP_DAYS): List<TodoItem> {
        val floor = today.minusDays(keepDays).toString()
        return list.filter { it.date.length >= 10 && it.date >= floor }
    }

    /** 保留 today 之前、未完成、且不在今天的条目 —— 历史任务的来源。 */
    fun overdue(list: List<TodoItem>, today: LocalDate): List<TodoItem> {
        val day = today.toString()
        return list
            .filter { !it.done && it.date.length >= 10 && it.date < day }
            .sortedWith(compareBy<TodoItem>({ it.date }, { it.createdAt }))
    }
}
