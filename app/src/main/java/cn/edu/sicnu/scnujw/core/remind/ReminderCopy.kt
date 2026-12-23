package cn.edu.sicnu.scnujw.core.remind

/**
 * 三种提醒的文案（2.2.9）。
 *
 * 单独抽出来的理由只有一条：`setShortCriticalText` 的「短文本」是状态栏胶囊里唯一能看见的字，
 * 太长会被系统截断成省略号、太短又没有信息量。参考实现取课程名前 7 个字，
 * 这里沿用同一个口径并把它钉在单测里。
 */
object ReminderCopy {

    /** 胶囊里那行短文本的字数上限（ColorOS 流体云靠它出标题）。 */
    const val SHORT_MAX = 7

    fun title(c: ReminderCandidate): String = when (c.kind) {
        ReminderKind.COURSE -> c.title
        ReminderKind.EXAM -> "考试 · ${c.title}"
        ReminderKind.LIBRARY -> "图书馆预约 · ${c.title}"
    }

    /** 正文：`地点 · 开始时间`，缺哪段就省哪段，不留「· ·」。 */
    fun body(c: ReminderCandidate, minuteText: String): String {
        val parts = listOf(c.place, minuteText).filter { it.isNotBlank() }
        val head = if (parts.isEmpty()) "" else parts.joinToString(" · ")
        return if (c.detail.isBlank()) head else listOf(head, c.detail).filter { it.isNotBlank() }.joinToString(" · ")
    }

    /** 胶囊短文本：≤ [SHORT_MAX] 个字，空的退回到「马上开始」。 */
    fun short(c: ReminderCandidate): String {
        val raw = when (c.kind) {
            ReminderKind.COURSE -> c.title
            ReminderKind.EXAM -> c.title
            ReminderKind.LIBRARY -> c.title.ifBlank { "图书馆" }
        }.trim()
        if (raw.isEmpty()) return when (c.kind) {
            ReminderKind.COURSE -> "马上上课"
            ReminderKind.EXAM -> "马上开考"
            ReminderKind.LIBRARY -> "预约开始"
        }
        return raw.take(SHORT_MAX)
    }

    /** 设置页那一行副标题。 */
    fun rowSummary(kind: ReminderKind): String = when (kind) {
        ReminderKind.COURSE -> "上课前 15 分钟通知；本地课程同样提醒"
        ReminderKind.EXAM -> "开考前 15 分钟通知；按已缓存的考试安排"
        ReminderKind.LIBRARY -> "预约开始前 15 分钟通知；需在图书馆服务里登录过"
    }
}
