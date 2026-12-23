package cn.edu.sicnu.scnujw.ui.home

import cn.edu.sicnu.scnujw.core.jwcxk.CourseSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class HomeScheduleTest {

    /** 2026-10-21 周三，第 8 周（termStart = 2026-09-02 时）。 */
    private fun lesson(
        id: String = "L1",
        name: String = "高等数学",
        dow: Int = 3,
        startPeriod: Int = 1,
        span: Int = 2,
        startTime: String = "08:10",
        endTime: String = "09:45",
        room: String = "1-201",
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
        campus = "成龙校区",
        room = room,
        teacher = "张老师",
        weeks = weeks,
    )

    private fun build(
        sessions: List<CourseSession>,
        now: LocalDateTime,
        termStart: String? = "2026-09-02",
        weekHint: Int? = null,
    ) = HomeScheduleBuilder.build(
        sessions = sessions,
        semester = "2026-2027 第一学期",
        termStart = termStart,
        weekHint = weekHint,
        now = now,
    )

    @Test
    fun `21 点前始终显示今天`() {
        val schedule = build(listOf(lesson()), LocalDateTime.of(2026, 10, 21, 8, 0))
        assertFalse(schedule.showsTomorrow(LocalDateTime.of(2026, 10, 21, 8, 59)))
        assertFalse(schedule.showsTomorrow(LocalDateTime.of(2026, 10, 21, 12, 0)))
        assertFalse(schedule.showsTomorrow(LocalDateTime.of(2026, 10, 21, 20, 59)))
    }

    @Test
    fun `21 点后且今天的课已上完才切到明天`() {
        // 今天最后一节 08:10-09:45
        val schedule = build(listOf(lesson()), LocalDateTime.of(2026, 10, 21, 8, 0))
        // 08:10-09:45 早下课，21 点已上完
        assertTrue(schedule.showsTomorrow(LocalDateTime.of(2026, 10, 21, 21, 0)))
        assertTrue(schedule.showsTomorrow(LocalDateTime.of(2026, 10, 21, 21, 30)))
        assertTrue(schedule.showsTomorrow(LocalDateTime.of(2026, 10, 21, 23, 59)))
    }

    @Test
    fun `晚上还有课时 21 点不切，等课下完再切`() {
        // 第 13-15 节：19:10 开始、21:35 下课
        val late = lesson(
            id = "LATE",
            name = "晚课",
            startPeriod = 13,
            span = 3,
            startTime = "19:10",
            endTime = "21:35",
        )
        val schedule = build(listOf(late), LocalDateTime.of(2026, 10, 21, 19, 0))
        assertFalse(schedule.showsTomorrow(LocalDateTime.of(2026, 10, 21, 21, 0)))
        assertFalse(schedule.showsTomorrow(LocalDateTime.of(2026, 10, 21, 21, 34)))
        assertTrue(schedule.showsTomorrow(LocalDateTime.of(2026, 10, 21, 21, 35)))
    }

    @Test
    fun `今天没课时过了 21 点就切到明天`() {
        val schedule = build(emptyList(), LocalDateTime.of(2026, 10, 21, 20, 0))
        assertFalse(schedule.showsTomorrow(LocalDateTime.of(2026, 10, 21, 20, 59)))
        assertTrue(schedule.showsTomorrow(LocalDateTime.of(2026, 10, 21, 21, 0)))
    }

    @Test
    fun `缺钟点时用节次表算下课时刻`() {
        // 第 13-15 节：按 UnitTimeTable 是 19:10-21:35，应挡住 21:00 的切换
        val noClock = lesson(id = "NOCT", startPeriod = 13, span = 3, startTime = "", endTime = "")
        val schedule = build(listOf(noClock), LocalDateTime.of(2026, 10, 21, 14, 0))
        assertFalse(schedule.showsTomorrow(LocalDateTime.of(2026, 10, 21, 21, 0)))
        assertFalse(schedule.showsTomorrow(LocalDateTime.of(2026, 10, 21, 21, 34)))
        assertTrue(schedule.showsTomorrow(LocalDateTime.of(2026, 10, 21, 21, 36)))
    }

    @Test
    fun `切到明天后列的是明天的课，不是今天剩下的`() {
        // 今天（周三）一节、明天（周四）一节
        val sessions = listOf(
            lesson(id = "WED", name = "高等数学", dow = 3),
            lesson(id = "THU", name = "大学英语", dow = 4, startTime = "14:00", endTime = "15:35"),
        )
        val morning = build(sessions, LocalDateTime.of(2026, 10, 21, 8, 0))
        val night = build(sessions, LocalDateTime.of(2026, 10, 21, 22, 0))

        assertEquals(listOf("高等数学"), morning.dayFor(morning.today.date.atTime(8, 0)).courses.map { it.name })
        assertEquals(listOf("大学英语"), night.dayFor(night.today.date.atTime(22, 0)).courses.map { it.name })
    }

    @Test
    fun `明天的课按明天的周次过滤`() {
        // 第 9 周才上的课：周四（明天）第 9 周要上，但今天周三还在第 8 周，不该出现。
        // 2026-08-27 起算：10-21 是第 55 天（第 8 周），10-22 是第 56 天（第 9 周）。
        val sessions = listOf(
            lesson(id = "NEXT", name = "数据结构", dow = 4, weeks = setOf(9)),
        )
        val schedule = build(
            sessions = sessions,
            now = LocalDateTime.of(2026, 10, 21, 9, 30),
            termStart = "2026-08-27",
        )
        assertEquals(8, schedule.today.week)
        assertEquals(9, schedule.tomorrow.week)
        assertTrue(schedule.today.courses.isEmpty())
        assertEquals(listOf("数据结构"), schedule.tomorrow.courses.map { it.name })
    }

    @Test
    fun `周日到周一：明天的周次加一`() {
        // 2026-10-25 是周日，第 8 周附近；termStart 缺失时靠周日→周一推进周次
        val schedule = build(
            sessions = emptyList(),
            now = LocalDateTime.of(2026, 10, 25, 9, 0),
            termStart = null,
            weekHint = 8,
        )
        assertEquals(8, schedule.today.week)
        assertEquals(9, schedule.tomorrow.week)
    }

    @Test
    fun `周日到周一以外不推进周次`() {
        val schedule = build(
            sessions = emptyList(),
            now = LocalDateTime.of(2026, 10, 21, 9, 0),
            termStart = null,
            weekHint = 8,
        )
        assertEquals(8, schedule.today.week)
        assertEquals(8, schedule.tomorrow.week)
    }

    @Test
    fun `明天没课时课程列表为空`() {
        val schedule = build(listOf(lesson(dow = 3)), LocalDateTime.of(2026, 10, 21, 9, 0))
        assertTrue(schedule.tomorrow.courses.isEmpty())
        assertEquals(listOf("高等数学"), schedule.today.courses.map { it.name })
    }

    @Test
    fun `当前节高亮取第一节还没结束的课`() {
        val sessions = listOf(
            lesson(id = "A", name = "第一门", startTime = "08:10", endTime = "09:45"),
            lesson(id = "B", name = "第二门", startPeriod = 3, startTime = "10:00", endTime = "11:35"),
        )
        val day = build(sessions, LocalDateTime.of(2026, 10, 21, 8, 0)).today
        assertEquals(0, day.activeIndex(LocalDateTime.of(2026, 10, 21, 8, 30)))
        assertEquals(1, day.activeIndex(LocalDateTime.of(2026, 10, 21, 9, 50)))
        assertEquals(-1, day.activeIndex(LocalDateTime.of(2026, 10, 21, 12, 0)))
    }

    @Test
    fun `解析不出来的钟点退回节次，不丢课`() {
        val sessions = listOf(lesson(startTime = "上午", endTime = ""))
        val day = build(sessions, LocalDateTime.of(2026, 10, 21, 8, 0)).today
        assertEquals(1, day.courses.size)
        assertNull(day.courses.first().startAt)
        assertEquals("第1-2节", day.courses.first().periodLabel)
    }

    @Test
    fun `钟点解析只认 hh-mm`() {
        assertEquals(java.time.LocalTime.of(8, 10), HomeScheduleBuilder.parseClock("08:10"))
        assertEquals(java.time.LocalTime.of(8, 10), HomeScheduleBuilder.parseClock(" 8:10 "))
        assertNull(HomeScheduleBuilder.parseClock("25:00"))
        assertNull(HomeScheduleBuilder.parseClock("08"))
        assertNull(HomeScheduleBuilder.parseClock(""))
    }
}
