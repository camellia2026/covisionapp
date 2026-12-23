package cn.edu.sicnu.scnujw.ui.home

import java.time.LocalDate

/**
 * 首页课程卡「今日 / 明日」两页的翻页判定（2.2.4）。纯函数，JVM 可直接覆盖。
 *
 * 三个输入为什么缺一不可：
 *  - [autoTomorrow]：2.2.1 的自动口径（21:00 后且今天的课已上完）。它是学生「什么都不做」时
 *    卡上该显示的那一天，也是唯一能强制翻面的信号。
 *  - [lastKey]：上一次算出来的自然日。跨零点必须回今日，否则昨晚停在「明日」的卡会在第二天
 *    早上继续显示「明天」（其实是后天）。
 *  - [current]：学生手动滑到的页。自动值没变时必须原样保留 —— 否则 30 秒一次的重组会把他刚
 *    滑到的「明日」拽回「今日」，手动翻页就成了摆设。
 *
 * 优先级：[lastKey] 换了天 → 0；[autoTomorrow] 为真 → 1；否则沿用 [current]。
 */
object HomeCardPage {

    const val TODAY = 0
    const val TOMORROW = 1

    /** 合法页数上界（只有两页）。 */
    const val PAGES = 2

    fun pageOf(
        autoTomorrow: Boolean,
        dayKey: LocalDate,
        lastKey: LocalDate?,
        current: Int,
    ): Int {
        if (lastKey != null && lastKey != dayKey) return TODAY
        // 跨天那一帧 lastKey 还是旧值，已经在这里返回；首次组合 lastKey 为 null 时按下面的规则走
        if (autoTomorrow) return TOMORROW
        return current.coerceIn(TODAY, PAGES - 1)
    }

    /** 手动翻页：向右滑（回今日）不越过第一页，向左滑不越过最后一页。 */
    fun swipe(current: Int, forward: Boolean): Int =
        if (forward) (current + 1).coerceAtMost(PAGES - 1) else (current - 1).coerceAtLeast(TODAY)
}
