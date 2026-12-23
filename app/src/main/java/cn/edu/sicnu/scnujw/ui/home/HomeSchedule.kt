package cn.edu.sicnu.scnujw.ui.home

import cn.edu.sicnu.scnujw.core.jwcxk.CourseSession
import cn.edu.sicnu.scnujw.core.jwcxk.TeachingWeek
import cn.edu.sicnu.scnujw.core.jwcxk.UnitTimeTable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** 首页一节课（只保留首页要渲染的字段；时间解析失败时 [startAt]/[endAt] 为 null）。 */
data class HomeCourse(
    val name: String,
    val room: String,
    val startPeriod: Int,
    val endPeriod: Int,
    val startAt: LocalDateTime?,
    val endAt: LocalDateTime?,
) {
    val periodLabel: String
        get() = if (endPeriod > startPeriod) "第${startPeriod}-${endPeriod}节" else "第${startPeriod}节"
}

/** 某一天的课：日期 / 周次 / 按上课时间排好的课程。 */
data class HomeDay(
    val date: LocalDate,
    val week: Int,
    val courses: List<HomeCourse>,
) {
    /** 第一节尚未结束的课：进行中的课也算「当前要关注的」。 */
    fun activeIndex(now: LocalDateTime): Int =
        courses.indexOfFirst { course ->
            val end = course.endAt
            end != null && end.isAfter(now)
        }

    /** 最后一节课的下课时刻；没有课或节次超出作息表时 null。 */
    val endsAt: LocalDateTime? by lazy {
        courses.mapNotNull { course ->
            course.endAt ?: UnitTimeTable.end(course.endPeriod)
                .takeIf { it.isNotEmpty() }
                ?.let { raw -> HomeScheduleBuilder.parseClock(raw)?.let { LocalDateTime.of(date, it) } }
        }.maxOrNull()
    }
}

/**
 * 首页课程卡的数据：今天与明天各算一份，卡内按时刻二选一。
 *
 * 为什么要两天都留着：2.2.1 起 9:00 之后卡片改说「明日课程」，而首页每 30 秒重建一次
 * `now`。只存一份「当前该显示哪一天」的话，跨过 9:00 那一帧必须重新联网/重算缓存，
 * 或者干脆等到下次回前台才翻 —— 两种都不对。两天一起算好，翻页只是换个引用。
 */
data class HomeSchedule(
    val today: HomeDay,
    val tomorrow: HomeDay,
    val semester: String,
) {
    /**
     * 这一刻要不要改说明天（2.2.1 定稿口径）：
     *  **晚上 9 点之后**，并且今天该上的课都已经上完 —— 两个条件都成立才翻。
     *
     * 为什么不是「9 点就翻」：晚上 9 点还在上课（第 13-15 节到 21:35），
     * 这时候把卡片换成明天的课，正在上的那节课就从首页消失了。
     * 今天没课 / 算不出下课时刻时，过了 21:00 视为已上完。
     */
    fun showsTomorrow(now: LocalDateTime): Boolean {
        if (now.hour < HomeScheduleBuilder.TOMORROW_FROM_HOUR) return false
        val end = today.endsAt ?: return true
        return !now.isBefore(end)
    }

    /** 这一刻该显示哪一天。 */
    fun dayFor(now: LocalDateTime): HomeDay = if (showsTomorrow(now)) tomorrow else today
}

/**
 * 由课表会话构建「今天 + 明天」。纯函数，可 JVM 单测。
 *
 * 周次口径与课表页、桌面小部件一致，收口在 [TeachingWeek]；`termStart` 缺失时
 * 今天的周次退回服务端 hint（再退回第 1 周），明天的周次按「是否跨过周一」推进。
 */
object HomeScheduleBuilder {
    /** 晚上 9 点起，且今天的课都上完之后，首页课程卡改说明天的课。 */
    const val TOMORROW_FROM_HOUR = 21

    fun build(
        sessions: List<CourseSession>,
        semester: String,
        termStart: String?,
        weekHint: Int?,
        now: LocalDateTime,
    ): HomeSchedule {
        val todayDate = now.toLocalDate()
        val tomorrowDate = todayDate.plusDays(1)

        // 周次优先级：学期起始日现算 → 接口/快照的周次 → 兜底第 1 周（与课表页默认口径一致，
        // 不因为缺 termStart 就把整张卡说成「读不到」）
        val todayWeek = weekOn(termStart, todayDate)
            ?: weekHint?.takeIf { it in 1..TeachingWeek.MAX_WEEK }
            ?: 1
        // 明天算不出来时：只有周日→周一才进 1 周，其余沿用今天（不然会虚报下周的课）
        val tomorrowWeek = (weekOn(termStart, tomorrowDate)
            ?: (todayWeek + if (tomorrowDate.dayOfWeek.value < todayDate.dayOfWeek.value) 1 else 0))
            .coerceIn(1, TeachingWeek.MAX_WEEK)

        return HomeSchedule(
            today = HomeDay(todayDate, todayWeek, coursesOn(sessions, todayDate, todayWeek)),
            tomorrow = HomeDay(tomorrowDate, tomorrowWeek, coursesOn(sessions, tomorrowDate, tomorrowWeek)),
            semester = semester,
        )
    }

    private fun weekOn(termStart: String?, date: LocalDate): Int? =
        TeachingWeek.weekOf(termStart, cachedWeek = null, today = date)

    private fun coursesOn(
        sessions: List<CourseSession>,
        date: LocalDate,
        week: Int,
    ): List<HomeCourse> {
        val dow = date.dayOfWeek.value
        return sessions
            .asSequence()
            .filter { it.dayOfWeek == dow && it.activeOn(week) }
            .map { session ->
                HomeCourse(
                    name = session.name,
                    room = session.room,
                    startPeriod = session.startPeriod,
                    endPeriod = session.startPeriod + session.spanPeriods - 1,
                    startAt = parseClock(session.startTime)?.let { LocalDateTime.of(date, it) },
                    endAt = parseClock(session.endTime)?.let { LocalDateTime.of(date, it) },
                )
            }
            .sortedWith(compareBy<HomeCourse>({ it.startAt ?: LocalDateTime.MAX }, { it.startPeriod }))
            .toList()
    }

    /** `08:10` → LocalTime；解析不出来返回 null（界面退回「第 N 节」）。 */
    internal fun parseClock(raw: String): LocalTime? {
        val parts = raw.trim().split(':')
        if (parts.size < 2) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return LocalTime.of(hour, minute)
    }
}
