package cn.edu.sicnu.scnujw.core.widget

import android.content.Context
import cn.edu.sicnu.scnujw.core.auth.AccountIdentityStore
import cn.edu.sicnu.scnujw.core.jwcxk.CourseSession
import cn.edu.sicnu.scnujw.core.jwcxk.TeachingWeek
import cn.edu.sicnu.scnujw.core.jwcxk.clockMinutesOf
import cn.edu.sicnu.scnujw.core.jwcxk.endMinutesOf
import cn.edu.sicnu.scnujw.core.jwcxk.padClockOf
import cn.edu.sicnu.scnujw.core.jwcxk.periodLabelOf
import cn.edu.sicnu.scnujw.core.jwcxk.startMinutesOf
import cn.edu.sicnu.scnujw.core.net.CachedSchedule
import cn.edu.sicnu.scnujw.core.net.ScheduleCache
import cn.edu.sicnu.scnujw.core.schedule.LocalCourses
import java.time.LocalDateTime

/**
 * 桌面小部件「今日课程」的数据模型。
 *
 * 小部件跑在没有 Activity 的冷进程里：这里**只读磁盘快照**（[ScheduleCache]），
 * 不联网、不碰 [cn.edu.sicnu.scnujw.core.net.SessionManager]（它会解密 Cookie，广播里没必要）。
 * 会话失效由 App 内的页面负责，小部件只负责如实展示「最后一次同步到的课表」。
 */

enum class WidgetDayState {
    /** 有课可展示 */
    READY,

    /** 没有任何登录身份（登出 / 从未登录） */
    NOT_LOGGED_IN,

    /** 已登录但还没有课表快照（首次安装、刚换号） */
    NO_SNAPSHOT,

    /** 有快照，但今天没课（含周次不匹配） */
    NO_LESSONS,
}

data class WidgetLesson(
    val name: String,
    val room: String,
    /** 开始钟点 08:10；缺钟点时退化为「第1节」 */
    val startLabel: String,
    /** 结束钟点 09:45；缺钟点时为空 */
    val endLabel: String?,
    /** 第1-2节 */
    val periodLabel: String,
    /** 当前或下一节：与首页时间轴 activeIndex 同口径 */
    val active: Boolean,
)

data class WidgetDay(
    val state: WidgetDayState,
    /** 周三 */
    val dayLabel: String,
    /** 第8周；周次不可知时为空串 */
    val weekLabel: String,
    val week: Int?,
    val lessons: List<WidgetLesson>,
) {
    val total: Int get() = lessons.size

    /** 头部主标题：`第8周 周三`；周次不可知时只留星期 */
    val headerLabel: String get() = if (weekLabel.isEmpty()) dayLabel else "$weekLabel $dayLabel"

    /** 头部右侧的节数徽标；空态时不显示 */
    val countLabel: String get() = if (total > 0) "$total 节" else ""

    val isEmpty: Boolean get() = state != WidgetDayState.READY
}

private val DAY_LABELS = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

/**
 * 从课表快照构建今日视图（纯函数，可 JVM 单测）。
 *
 * @param cached 课表快照；null 表示本地还没有
 * @param loggedIn 是否有登录身份（[AccountIdentityStore] 有记录；登出即清）
 */
fun buildWidgetDay(
    cached: CachedSchedule?,
    loggedIn: Boolean,
    now: LocalDateTime,
): WidgetDay {
    val dow = now.dayOfWeek.value
    val dayLabel = DAY_LABELS.getOrElse(dow - 1) { "今天" }
    if (!loggedIn) {
        return WidgetDay(WidgetDayState.NOT_LOGGED_IN, dayLabel, "", null, emptyList())
    }
    if (cached == null) {
        return WidgetDay(WidgetDayState.NO_SNAPSHOT, dayLabel, "", null, emptyList())
    }

    val week = TeachingWeek.weekOf(cached.termStart, cached.weekIndex, now.toLocalDate())
    // 周次不可知时按第 1 周兜底：与课表页 currentWeek 的默认值一致，
    // 宁可多显示一门课，也不要把有课的今天显示成空白。
    val effectiveWeek = week ?: 1
    val weekLabel = week?.let { "第${it}周" } ?: ""

    val lessons = cached.sessions
        .asSequence()
        .filter { it.dayOfWeek == dow && it.activeOn(effectiveWeek) }
        // 与首页 TodayScheduleCard 的排序一致：先钟点，再节次
        .sortedWith(compareBy({ startMinutesOf(it) ?: Int.MAX_VALUE }, { it.startPeriod }))
        .toList()
    val nowMinute = now.hour * 60 + now.minute
    // 首页口径：第一门还没结束的课就是当前/下一节
    val activeIndex = lessons.indexOfFirst { endMinutesOf(it)?.let { end -> end > nowMinute } == true }

    return WidgetDay(
        state = if (lessons.isEmpty()) WidgetDayState.NO_LESSONS else WidgetDayState.READY,
        dayLabel = dayLabel,
        weekLabel = weekLabel,
        week = week,
        lessons = lessons.mapIndexed { index, session ->
            session.toWidgetLesson(active = index == activeIndex)
        },
    )
}

/** 读取当前时刻的今日视图。[ScheduleCache.read] 自带学号归属校验，换号不会串数据。 */
fun loadWidgetDay(context: Context, now: LocalDateTime = LocalDateTime.now()): WidgetDay {
    val loggedIn = AccountIdentityStore.load(context) != null
    // 未登录时不读快照：登出后 profile.json 仍在，读出来只会把上一个人的课表留在桌面上。
    // 2.2.3：本地课程也上桌面小部件（与课表页/首页同一份合并口径）
    val cached = if (loggedIn) runCatching { LocalCourses.merged(context) }.getOrNull() else null
    return buildWidgetDay(cached, loggedIn, now)
}

private fun CourseSession.toWidgetLesson(active: Boolean): WidgetLesson {
    val startClock = startTime.trim().takeIf { clockMinutesOf(it) != null }?.let(::padClockOf)
    val endClock = endTime.trim().takeIf { clockMinutesOf(it) != null }?.let(::padClockOf)
    return WidgetLesson(
        name = name,
        room = room.ifBlank { campus },
        startLabel = startClock ?: "第${startPeriod}节",
        endLabel = endClock,
        periodLabel = periodLabelOf(this),
        active = active,
    )
}
