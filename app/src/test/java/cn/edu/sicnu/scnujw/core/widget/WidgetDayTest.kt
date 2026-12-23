package cn.edu.sicnu.scnujw.core.widget

import cn.edu.sicnu.scnujw.core.jwcxk.CourseSession
import cn.edu.sicnu.scnujw.core.net.CachedSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class WidgetDayTest {

    /** 2026-10-21 周三，第 8 周，上午 9 点 */
    private val now = LocalDateTime.of(2026, 10, 21, 9, 0)

    private fun lesson(
        id: String = "L1",
        name: String = "高等数学",
        dow: Int = 3,
        startPeriod: Int = 1,
        span: Int = 2,
        startTime: String = "08:10",
        endTime: String = "09:45",
        room: String = "1-201",
        campus: String = "成龙校区",
        weeks: Set<Int> = (1..16).toSet(),
    ) = CourseSession(
        lessonId = id,
        name = name,
        dayOfWeek = dow,
        startPeriod = startPeriod,
        spanPeriods = span,
        weekStart = weeks.minOrNull() ?: 1,
        weekEnd = weeks.maxOrNull() ?: 16,
        startTime = startTime,
        endTime = endTime,
        campus = campus,
        room = room,
        teacher = "张老师",
        weeks = weeks,
    )

    private fun cached(
        termStart: String? = "2026-09-02",
        weekIndex: Int = 8,
        sessions: List<CourseSession>,
    ) = CachedSchedule(
        studentCode = "20230000",
        fetchedAt = 0L,
        semesterLabel = "2026-2027学年 第1学期",
        termStart = termStart,
        weekIndex = weekIndex,
        sessions = sessions,
    )

    @Test
    fun `未登录时不读快照`() {
        val day = buildWidgetDay(cached(sessions = listOf(lesson())), loggedIn = false, now = now)
        assertEquals(WidgetDayState.NOT_LOGGED_IN, day.state)
        assertEquals(0, day.total)
        assertEquals("周三", day.dayLabel)
    }

    @Test
    fun `已登录但没有快照`() {
        val day = buildWidgetDay(null, loggedIn = true, now = now)
        assertEquals(WidgetDayState.NO_SNAPSHOT, day.state)
    }

    @Test
    fun `今天没有课`() {
        val day = buildWidgetDay(
            cached(sessions = listOf(lesson(dow = 4), lesson(id = "L2", dow = 1))),
            loggedIn = true,
            now = now,
        )
        assertEquals(WidgetDayState.NO_LESSONS, day.state)
        assertEquals(0, day.total)
    }

    @Test
    fun `只列今天的课并按节次排序`() {
        val day = buildWidgetDay(
            cached(
                sessions = listOf(
                    lesson(id = "L2", name = "大学物理", startPeriod = 3, startTime = "10:10", endTime = "11:45"),
                    lesson(id = "L1", name = "高等数学"),
                    lesson(id = "L3", name = "英语", dow = 4),
                ),
            ),
            loggedIn = true,
            now = now,
        )
        assertEquals(WidgetDayState.READY, day.state)
        assertEquals(listOf("高等数学", "大学物理"), day.lessons.map { it.name })
        // 周四那门不计入今天：两节
        assertEquals("2 节", day.countLabel)
        // 头部只留「第x周 周x」
        assertEquals("第8周 周三", day.headerLabel)
    }

    @Test
    fun `不在本周的课被过滤`() {
        val day = buildWidgetDay(
            cached(sessions = listOf(lesson(weeks = (1..4).toSet()))),
            loggedIn = true,
            now = now,
        )
        assertEquals(WidgetDayState.NO_LESSONS, day.state)
    }

    @Test
    fun `正在上课的课被标记为当前节`() {
        val day = buildWidgetDay(
            cached(
                sessions = listOf(
                    lesson(id = "L1", name = "高等数学"),
                    lesson(id = "L2", name = "大学物理", startPeriod = 3, startTime = "10:10", endTime = "11:45"),
                ),
            ),
            loggedIn = true,
            now = now,
        )
        assertTrue(day.lessons.first { it.name == "高等数学" }.active)
        assertFalse(day.lessons.first { it.name == "大学物理" }.active)
    }

    @Test
    fun `课间高亮下一节`() {
        // 09:50：高等数学已下课，大学物理还没开始 → 时间轴焦点应落在下一节
        val day = buildWidgetDay(
            cached(
                sessions = listOf(
                    lesson(id = "L1", name = "高等数学"),
                    lesson(id = "L2", name = "大学物理", startPeriod = 3, startTime = "10:10", endTime = "11:45"),
                ),
            ),
            loggedIn = true,
            now = LocalDateTime.of(2026, 10, 21, 9, 50),
        )
        assertFalse(day.lessons.first { it.name == "高等数学" }.active)
        assertTrue(day.lessons.first { it.name == "大学物理" }.active)
    }

    @Test
    fun `时间列拆成开始与结束钟点`() {
        val day = buildWidgetDay(
            cached(sessions = listOf(lesson())),
            loggedIn = true,
            now = now,
        )
        val course = day.lessons.single()
        assertEquals("08:10", course.startLabel)
        assertEquals("09:45", course.endLabel)
        assertEquals("第1-2节", course.periodLabel)
    }

    @Test
    fun `缺钟点时时间列回退节次`() {
        val day = buildWidgetDay(
            cached(sessions = listOf(lesson(startTime = "", endTime = ""))),
            loggedIn = true,
            now = now,
        )
        val course = day.lessons.single()
        assertEquals("第1节", course.startLabel)
        assertNull(course.endLabel)
        assertEquals("第1-2节", course.periodLabel)
    }

    @Test
    fun `教室为空时回退校区`() {
        val day = buildWidgetDay(
            cached(sessions = listOf(lesson(room = "", campus = "狮子山校区"))),
            loggedIn = true,
            now = now,
        )
        assertEquals("狮子山校区", day.lessons.single().room)
    }

    @Test
    fun `周次不可知时按第一周兜底`() {
        val day = buildWidgetDay(
            cached(termStart = null, weekIndex = 0, sessions = listOf(lesson(weeks = setOf(1)))),
            loggedIn = true,
            now = now,
        )
        assertEquals(WidgetDayState.READY, day.state)
        assertEquals("", day.weekLabel)
        assertEquals("周三", day.headerLabel)
    }
}
