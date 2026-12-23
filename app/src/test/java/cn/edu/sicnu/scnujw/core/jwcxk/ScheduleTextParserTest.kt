package cn.edu.sicnu.scnujw.core.jwcxk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleTextParserTest {

    private fun parseOne(text: String): TimetableEntry {
        val r = ScheduleTextParser.parse(text)
        assertEquals("errors for: $text", 0, r.errors)
        assertEquals("entries for: $text", 1, r.entries.size)
        return r.entries[0]
    }

    @Test
    fun `plain range and campus full name`() {
        val e = parseOne("5~18周 星期三 10~11节 成龙校区 1-A205")
        assertEquals((5..18).toSet(), e.weeks)
        assertEquals(3, e.day)
        assertEquals(10, e.startUnit)
        assertEquals(11, e.endUnit)
        assertEquals("成龙校区", e.campus)
        assertEquals("1-A205", e.room)
        assertEquals(null, e.group)
    }

    @Test
    fun `optional di before weeks`() {
        val e = parseOne("第5~8周 星期三 10~11节 成龙校区 1-A205")
        assertEquals((5..8).toSet(), e.weeks)
    }

    @Test
    fun `parallel group prefix`() {
        val e = parseOne("#1 7~18周 星期二 8~9节 成龙校区 一实验楼东304")
        assertEquals(1, e.group)
        assertEquals(2, e.day)
        assertEquals((7..18).toSet(), e.weeks)
    }

    @Test
    fun `odd parity only applies to its segment`() {
        val e = parseOne("7~9(单)周 星期四 1~2节 狮子山 02101")
        assertEquals(setOf(7, 9), e.weeks)
        assertEquals("狮子山校区", e.campus)
        assertEquals("02101", e.room)
    }

    @Test
    fun `even parity then normal range`() {
        val e = parseOne("6~8(双),9~12周 星期一 3~4节 遂宁校区 A101")
        assertEquals(setOf(6, 8, 9, 10, 11, 12), e.weeks)
    }

    @Test
    fun `mixed ranges and parity`() {
        val e = parseOne("1~2,4~8(双),9周 星期五 7~9节")
        assertEquals(setOf(1, 2, 4, 6, 8, 9), e.weeks)
        assertEquals("", e.campus)
        assertEquals("", e.room)
    }

    @Test
    fun `single week and short campus`() {
        val e = parseOne("12周 星期二 10~11节 成龙 三实验楼中505")
        assertEquals(setOf(12), e.weeks)
        assertEquals("成龙校区", e.campus)
        assertEquals("三实验楼中505", e.room)
    }

    @Test
    fun `two to two units is legal`() {
        val e = parseOne("6~17周 星期三 2~2节 成龙校区 舞蹈学院314")
        assertEquals(2, e.startUnit)
        assertEquals(2, e.endUnit)
        assertEquals(1, e.span)
    }

    @Test
    fun `sunday maps to seven and tian alias`() {
        assertEquals(7, parseOne("5~17周 星期日 1~2节 成龙校区 舞蹈学院209").day)
        assertEquals(7, parseOne("5~17周 星期天 1~2节 成龙校区 舞蹈学院209").day)
    }

    @Test
    fun `multiple rooms expand only for numeric suffix`() {
        val r = ScheduleTextParser.parse("5~17周 星期四 1~2节 第一实验楼北412，414")
        assertEquals(0, r.errors)
        assertEquals(2, r.entries.size)
        assertEquals("第一实验楼北412", r.entries[0].room)
        assertEquals("第一实验楼北414", r.entries[1].room)
    }

    @Test
    fun `online description with commas is not split`() {
        val r = ScheduleTextParser.parse("5~17周 星期四 1~2节 线上上课，线上资源，线上学习")
        assertEquals(0, r.errors)
        assertEquals(1, r.entries.size)
        assertEquals("线上上课，线上资源，线上学习", r.entries[0].room)
    }

    @Test
    fun `semicolons and newlines split lines`() {
        val r = ScheduleTextParser.parse(
            "5~18周 星期三 10~11节 成龙校区 1-A205; \n#1 7~18周 星期二 8~9节 成龙校区 一实验楼东304"
        )
        assertEquals(0, r.errors)
        assertEquals(2, r.entries.size)
    }

    @Test
    fun `empty text is not an error`() {
        val r = ScheduleTextParser.parse(null)
        assertEquals(0, r.entries.size)
        assertEquals(0, r.errors)
        assertEquals(0, ScheduleTextParser.parse("   ").errors)
    }

    @Test
    fun `bad line counts as parse error`() {
        val r = ScheduleTextParser.parse("这是什么安排")
        assertEquals(0, r.entries.size)
        assertEquals(1, r.errors)
    }

    @Test
    fun `partial parse keeps valid entries and counts errors`() {
        val r = ScheduleTextParser.parse("5~18周 星期三 10~11节 成龙校区 1-A205; 坏行")
        assertEquals(1, r.entries.size)
        assertEquals(1, r.errors)
    }

    @Test
    fun `weeks helper supports single and ranges`() {
        assertEquals(setOf(5), ScheduleTextParser.parseWeeks("5"))
        assertEquals((5..18).toSet(), ScheduleTextParser.parseWeeks("5~18"))
        assertEquals(setOf(7, 9), ScheduleTextParser.parseWeeks("7~9(单)"))
        assertTrue(ScheduleTextParser.parseWeeks("").isEmpty())
    }
}
