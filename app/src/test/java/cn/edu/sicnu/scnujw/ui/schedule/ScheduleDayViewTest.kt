package cn.edu.sicnu.scnujw.ui.schedule

import cn.edu.sicnu.scnujw.core.jwcxk.CourseSession
import cn.edu.sicnu.scnujw.ui.common.focusScrollTarget
import org.junit.Assert.assertEquals
import org.junit.Test

class ScheduleDayViewTest {

    private fun session(
        id: String,
        day: Int,
        start: Int,
        span: Int = 2,
        weeks: Set<Int> = (1..16).toSet(),
        startTime: String = "",
    ) = CourseSession(
        lessonId = id,
        name = "课程$id",
        dayOfWeek = day,
        startPeriod = start,
        spanPeriods = span,
        weekStart = weeks.minOrNull() ?: 1,
        weekEnd = weeks.maxOrNull() ?: 16,
        startTime = startTime,
        endTime = "",
        campus = "",
        room = "",
        teacher = "",
        weeks = weeks,
    )

    @Test
    fun `day view keeps only the selected day and active week`() {
        val sessions = listOf(
            session("a", day = 2, start = 3),
            session("b", day = 2, start = 1),
            session("c", day = 3, start = 1),
            session("d", day = 2, start = 1, weeks = setOf(10)),
        )
        val mondayOfWeek5 = daySessions(sessions, week = 5, day = 2)
        assertEquals(listOf("b", "a"), mondayOfWeek5.map { it.lessonId })

        val week10 = daySessions(sessions, week = 10, day = 2)
        assertEquals(listOf("b", "d", "a"), week10.map { it.lessonId })
    }

    @Test
    fun `same start period sorts by clock then name`() {
        val sessions = listOf(
            session("b", day = 1, start = 1, startTime = "08:10"),
            session("a", day = 1, start = 1, startTime = "08:00"),
            session("c", day = 1, start = 1),
        )
        assertEquals(
            listOf("c", "a", "b"),
            daySessions(sessions, week = 1, day = 1).map { it.lessonId },
        )
    }

    @Test
    fun `focus target centers the day column`() {
        // 第 3 天：2*86 - (360-86)/2 = 35
        assertEquals(35, focusScrollTarget(day = 3, dayWidthPx = 86f, viewportPx = 360, maxScroll = 220))
    }

    @Test
    fun `focus target clamps to scroll range and ignores unlaid-out viewport`() {
        assertEquals(0, focusScrollTarget(day = 1, dayWidthPx = 86f, viewportPx = 360, maxScroll = 220))
        assertEquals(40, focusScrollTarget(day = 7, dayWidthPx = 86f, viewportPx = 360, maxScroll = 40))
        assertEquals(0, focusScrollTarget(day = 3, dayWidthPx = 86f, viewportPx = 0, maxScroll = 220))
    }
}
