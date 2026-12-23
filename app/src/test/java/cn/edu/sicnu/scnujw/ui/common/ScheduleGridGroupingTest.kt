package cn.edu.sicnu.scnujw.ui.common

import cn.edu.sicnu.scnujw.core.jwcxk.CourseSession
import org.junit.Assert.assertEquals
import org.junit.Test

class ScheduleGridGroupingTest {

    private fun session(
        id: String,
        name: String,
        day: Int,
        start: Int,
        span: Int,
        room: String,
    ) = CourseSession(
        lessonId = id,
        name = name,
        dayOfWeek = day,
        startPeriod = start,
        spanPeriods = span,
        weekStart = 1,
        weekEnd = 16,
        startTime = "",
        endTime = "",
        campus = "测试校区",
        room = room,
        teacher = "张老师",
        weeks = (1..16).toSet(),
    )

    @Test
    fun `parallel sessions in same slot cluster into one card`() {
        val clusters = clusterSessions(
            listOf(
                session("900001", "课程A", 2, 8, 2, "测试楼301"),
                session("900001", "课程A", 2, 8, 2, "测试楼304"),
            )
        )
        assertEquals(1, clusters.size)
        assertEquals(8, clusters[0].start)
        assertEquals(9, clusters[0].end)
        assertEquals(
            setOf("测试楼301", "测试楼304"),
            clusters[0].sessions.map { it.room }.toSet(),
        )
    }

    @Test
    fun `overlapping different spans merge into the union block`() {
        val clusters = clusterSessions(
            listOf(
                session("1", "课A", 3, 1, 2, "A"),
                session("2", "课B", 3, 2, 2, "B"),
                session("3", "课C", 3, 5, 1, "C"),
            )
        )
        assertEquals(2, clusters.size)
        assertEquals(1, clusters[0].start)
        assertEquals(3, clusters[0].end)
        assertEquals(2, clusters[0].sessions.size)
        assertEquals(5, clusters[1].start)
        assertEquals(1, clusters[1].sessions.size)
    }

    @Test
    fun `non-overlapping sessions stay separate`() {
        val clusters = clusterSessions(
            listOf(
                session("1", "课A", 1, 1, 2, "A"),
                session("2", "课B", 1, 3, 2, "B"),
            )
        )
        assertEquals(2, clusters.size)
        assertEquals(1, clusters[0].sessions.size)
        assertEquals(1, clusters[1].sessions.size)
    }
}
