package cn.edu.sicnu.scnujw.core.todo

import java.time.LocalDate

/**
 * 待办全量文档（2.1.9 起）。
 *
 * 2.1.8 只存一个 `List<TodoItem>`；现在要支撑「待办集（日/周/月/项目）+ 长期任务 + 历史 + 统计」，
 * 一座 JSON 里放这几段：条目、长期任务、项目、完成日志。
 *
 * 设计取舍：
 *  - **不引入数据库**。数据量上限写死（40 条/天、800 条日志、60 个长期任务），
 *    `SharedPreferences` 存一份 JSON 完全放得下，且与其余偏好共用一套读写；
 *  - **虚拟条目不入库**。长期任务「今天该出现的那次」是派生的，只有用户勾选时才真正
 *    写成一条 [TodoItem]（`source = "长期任务"`），避免每天复制一份把文档撑大；
 *  - [version] 留着做迁移：2.1.8 存的是裸 JSON 数组，`TodoStore.decode` 会当成 `items` 收下。
 */
data class TodoDoc(
    val version: Int = VERSION,
    val items: List<TodoItem> = emptyList(),
    val routines: List<TodoRoutine> = emptyList(),
    val projects: List<TodoProject> = emptyList(),
    val log: List<DoneEvent> = emptyList(),
    /** 超过保留期、只剩计数的那部分历史条数。 */
    val archived: Int = 0,
    /** 「未完成任务延续」：开 = 没做完的顺延到第二天；关 = 进历史任务。 */
    val carryOver: Boolean = false,
) {
    companion object {
        const val VERSION = 2
    }
}

/** 一条完成记录（统计用）。只记文字与时刻，条数超过 [TodoRules.LOG_MAX] 从最早开始丢。 */
data class DoneEvent(
    val text: String,
    val at: Long,
    val source: String? = null,
)

/** 一天的清单：真实条目 + 长期任务派生的虚拟条目。 */
data class DayView(
    val date: LocalDate,
    val items: List<TodoItem>,
) {
    val total: Int get() = items.size
    val done: Int get() = items.count { it.done }
    val remaining: Int get() = total - done
    val ratio: Float get() = if (total == 0) 0f else done.toFloat() / total
}
