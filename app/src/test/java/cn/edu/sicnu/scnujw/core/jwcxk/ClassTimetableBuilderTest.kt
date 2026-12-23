package cn.edu.sicnu.scnujw.core.jwcxk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassTimetableBuilderTest {

    private val adminClass = AdminClass(
        id = 999999,
        code = "999901",
        nameZh = "测试学院2099级01班",
        grade = "2099",
        stdCount = 40,
        campusId = "3",
        campusName = "测试校区",
        departmentId = "21",
        departmentName = "测试学院",
        majorName = "所有专业",
        cultivateTypeName = "主修",
        stdTypeName = "普通学生",
    )

    private fun row(
        id: Long,
        name: String,
        text: String?,
        teachers: List<String> = listOf("张老师"),
    ) = LessonRow(
        id = id,
        teachingClassName = "999901,999902...(8)",
        courseName = name,
        courseCode = "999901",
        credits = 2.0,
        teachers = teachers,
        scheduleText = text,
        stdCount = 81,
    )

    @Test
    fun `dedupe key includes room so parallel groups survive`() {
        val rows = listOf(
            row(
                900001,
                "课程A",
                "5~18周 星期三 10~11节 测试校区 1-A205; \n" +
                    "#1 7~18周 星期二 8~9节 测试校区 测试楼A304; \n" +
                    "#2 7~18周 星期二 8~9节 测试校区 测试楼A301",
            )
        )
        val t = ClassTimetableBuilder.build(rows, adminClass)
        assertEquals(3, t.entryCount)
        assertEquals(3, t.sessions.size)
        val tue = t.sessions.filter { it.dayOfWeek == 2 }
        assertEquals(
            setOf("测试校区 测试楼A301", "测试校区 测试楼A304"),
            tue.map { it.room }.toSet(),
        )
        assertEquals((7..18).toSet(), tue.first().weeks)
    }

    @Test
    fun `same slot with different weeks merges by union`() {
        val rows = listOf(
            row(
                1,
                "课程B",
                "5~6周 星期三 10~11节 测试校区 1-A205",
            ),
            row(
                1,
                "课程B",
                "7~8周 星期三 10~11节 测试校区 1-A205",
            ),
        )
        val t = ClassTimetableBuilder.build(rows, adminClass)
        assertEquals(1, t.sessions.size)
        assertEquals((5..8).toSet(), t.sessions[0].weeks)
        assertEquals(5, t.sessions[0].weekStart)
        assertEquals(8, t.sessions[0].weekEnd)
    }

    @Test
    fun `different lesson ids with same name are not merged`() {
        val text = "5~8周 星期三 10~11节 测试校区 1-A205"
        val rows = listOf(
            row(1, "课程C", text),
            row(2, "课程C", text),
        )
        val t = ClassTimetableBuilder.build(rows, adminClass)
        assertEquals(2, t.sessions.size)
    }

    @Test
    fun `blank schedule text goes to unscheduled`() {
        val rows = listOf(
            row(900002, "课程D", null, listOf("李老师")),
            row(900003, "课程C", ""),
        )
        val t = ClassTimetableBuilder.build(rows, adminClass)
        assertEquals(0, t.sessions.size)
        assertEquals(2, t.unscheduled.size)
        assertEquals(setOf("900002", "900003"), t.unscheduled.map { it.lessonId }.toSet())
        assertEquals(2, t.rowCount)
        assertEquals(0, t.parseErrors)
    }

    @Test
    fun `sessions sort by day start room name`() {
        val rows = listOf(
            row(1, "B", "5~8周 星期五 3~4节 测试校区 1-A205"),
            row(2, "A", "5~8周 星期一 10~11节 测试校区 1-A205"),
            row(3, "C", "5~8周 星期一 1~2节 测试校区 1-A205"),
        )
        val t = ClassTimetableBuilder.build(rows, adminClass)
        assertEquals(listOf("3", "2", "1"), t.sessions.map { it.lessonId })
    }

    @Test
    fun `lesson info and teacher are trimmed into model`() {
        val rows = listOf(
            row(1, "课程E", "5~17周 星期五 3~4节 测试校区 测试楼411",
                listOf("张老师", "王老师")),
        )
        val t = ClassTimetableBuilder.build(rows, adminClass)
        assertEquals("张老师、王老师", t.sessions[0].teacher)
        assertEquals("999901", t.lessonInfo["1"]?.courseCode)
        assertEquals("999901,999902...(8)", t.lessonInfo["1"]?.teachingClassName)
        assertEquals(2.0, t.lessonInfo["1"]?.credits)
    }

    @Test
    fun `empty rows produce empty timetable with class identity`() {
        val t = ClassTimetableBuilder.build(emptyList(), adminClass)
        assertEquals(0, t.rowCount)
        assertEquals(0, t.sessions.size)
        assertEquals(999999L, t.classId)
        assertEquals("999901", t.classCode)
        assertEquals("测试学院2099级01班", t.className)
    }

    @Test
    fun `partial parse errors are counted and valid entries survive`() {
        val rows = listOf(
            row(1, "课A", "5~8周 星期三 10~11节 测试校区 1-A205; 坏行"),
        )
        val t = ClassTimetableBuilder.build(rows, adminClass)
        assertEquals(1, t.sessions.size)
        assertEquals(1, t.parseErrors)
        assertTrue(t.lessonInfo.containsKey("1"))
    }
}
