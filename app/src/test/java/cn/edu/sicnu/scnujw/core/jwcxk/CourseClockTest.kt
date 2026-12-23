package cn.edu.sicnu.scnujw.core.jwcxk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CourseClockTest {

    private fun session(
        startTime: String = "08:10",
        endTime: String = "09:45",
        startPeriod: Int = 1,
        spanPeriods: Int = 2,
    ) = CourseSession(
        lessonId = "L1",
        name = "高等数学",
        dayOfWeek = 3,
        startPeriod = startPeriod,
        spanPeriods = spanPeriods,
        weekStart = 1,
        weekEnd = 16,
        startTime = startTime,
        endTime = endTime,
        campus = "成龙校区",
        room = "1-201",
        teacher = "张老师",
    )

    @Test
    fun `钟点解析兼容不补零写法`() {
        assertEquals(490, clockMinutesOf("08:10"))
        assertEquals(490, clockMinutesOf("8:10"))
        assertNull(clockMinutesOf(""))
        assertNull(clockMinutesOf("25:00"))
        assertNull(clockMinutesOf("08:70"))
        assertNull(clockMinutesOf("0810"))
    }

    @Test
    fun `有钟点时给出起止时间段`() {
        assertEquals("08:10-09:45", slotLabelOf(session()))
    }

    @Test
    fun `缺钟点时回退节次文案`() {
        assertEquals("第1-2节", slotLabelOf(session(startTime = "", endTime = "")))
        assertEquals("第3节", slotLabelOf(session(startTime = "", endTime = "", startPeriod = 3, spanPeriods = 1)))
    }

    @Test
    fun `钟点缺失时用节次时刻补位`() {
        // 第 1 节按作息表是 08:10 开始
        assertEquals(490, startMinutesOf(session(startTime = "")))
        assertEquals(unitEndMinutes(2), endMinutesOf(session(endTime = "")))
    }

    private fun unitEndMinutes(period: Int): Int? = clockMinutesOf(UnitTimeTable.end(period))
}
