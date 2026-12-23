package cn.edu.sicnu.scnujw.core.widget

import cn.edu.sicnu.scnujw.core.jwcxk.CourseSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class WidgetTimingTest {

    private fun lesson(
        id: String = "L1",
        dow: Int = 3,
        startPeriod: Int = 1,
        startTime: String = "08:10",
        endTime: String = "09:45",
        weeks: Set<Int> = (1..16).toSet(),
    ) = CourseSession(
        lessonId = id,
        name = "课程$id",
        dayOfWeek = dow,
        startPeriod = startPeriod,
        spanPeriods = 2,
        weekStart = weeks.minOrNull() ?: 1,
        weekEnd = weeks.maxOrNull() ?: 16,
        startTime = startTime,
        endTime = endTime,
        campus = "成龙校区",
        room = "1-201",
        teacher = "张老师",
        weeks = weeks,
    )

    private val lessons = listOf(
        lesson(id = "L1"),
        lesson(id = "L2", startPeriod = 3, startTime = "10:10", endTime = "11:45"),
    )

    @Test
    fun `取最近的上课或下课边界`() {
        val now = LocalDateTime.of(2026, 10, 21, 9, 0)
        assertEquals(LocalDateTime.of(2026, 10, 21, 9, 45), WidgetTiming.nextBoundary(now, lessons, 8))
    }

    @Test
    fun `边界后一分钟醒来`() {
        val now = LocalDateTime.of(2026, 10, 21, 9, 0)
        assertEquals(LocalDateTime.of(2026, 10, 21, 9, 46), WidgetTiming.nextWakeAt(now, lessons, 8))
    }

    @Test
    fun `今天已无课时排到次日零点五分`() {
        val now = LocalDateTime.of(2026, 10, 21, 13, 0)
        assertNull(WidgetTiming.nextBoundary(now, lessons, 8))
        assertEquals(LocalDateTime.of(2026, 10, 22, 0, 5), WidgetTiming.nextWakeAt(now, lessons, 8))
    }

    @Test
    fun `不在本周的课不参与排程`() {
        val now = LocalDateTime.of(2026, 10, 21, 7, 0)
        val old = listOf(lesson(weeks = (1..4).toSet()))
        assertNull(WidgetTiming.nextBoundary(now, old, 8))
    }

    @Test
    fun `周次不可知时按第一周算`() {
        val now = LocalDateTime.of(2026, 10, 21, 7, 0)
        val weekOne = listOf(lesson(weeks = setOf(1)))
        assertEquals(LocalDateTime.of(2026, 10, 21, 8, 10), WidgetTiming.nextBoundary(now, weekOne, null))
    }
}
