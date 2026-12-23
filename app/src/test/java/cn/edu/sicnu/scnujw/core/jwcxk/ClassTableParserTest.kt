package cn.edu.sicnu.scnujw.core.jwcxk

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.File

class ClassTableParserTest {

    @Test
    fun `semester options are distinct and unescaped`() {
        val html = """
            <select id="semester">
              <option value="153" selected>26-27学年第一学期</option>
              <option value="133">25-26学年第二学期</option>
              <option value="153">重复项</option>
            </select>
        """.trimIndent()
        val options = ClassTableParser.parseSemesterOptions(html)
        assertEquals(2, options.size)
        assertEquals("153", options[0].id)
        assertEquals("26-27学年第一学期", options[0].name)
        assertEquals("133", options[1].id)
    }

    @Test
    fun `empty html yields no semester options`() {
        assertTrue(ClassTableParser.parseSemesterOptions("<html>no options</html>").isEmpty())
    }

    @Test
    fun `current week parses semester and week index`() {
        val w = ClassTableParser.parseCurrentWeek(
            """{"currentSemester":"26-27学年第一学期","weekIndex":9}"""
        )
        assertEquals("26-27学年第一学期", w.semesterName)
        assertEquals(9, w.weekIndex)
    }

    @Test
    fun `current week rejects missing semester or bad week`() {
        try {
            ClassTableParser.parseCurrentWeek("""{"weekIndex":9}""")
            throw AssertionError("expected exception")
        } catch (_: IllegalArgumentException) {
        }
        try {
            ClassTableParser.parseCurrentWeek(
                """{"currentSemester":"26-27学年第一学期","weekIndex":0}"""
            )
            throw AssertionError("expected exception")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun `class list keeps twelve ui fields and null campus`() {
        val json = """
            {
              "data": [
                {"id":999999,"code":"999901","nameZh":"测试学院2099级01班","grade":"2099",
                 "stdCount":40,
                 "campus":{"id":3,"nameZh":"测试校区"},
                 "department":{"id":21,"nameZh":"测试学院"},
                 "major":{"nameZh":"所有专业"},
                 "cultivateType":{"nameZh":"主修"},
                 "stdType":{"nameZh":"普通学生"}},
                {"id":999998,"code":"V999901","nameZh":"微9999-示例课程","grade":"2099",
                 "stdCount":20,"campus":null,
                 "mngtDepart":{"id":21,"nameZh":"测试学院"},
                 "major":{"nameZh":"所有专业"},
                 "cultivateType":{"nameZh":"微专业"},
                 "stdType":{"nameZh":"微专业"}}
              ],
              "_page_":{"currentPage":1,"rowsInPage":2,"rowsPerPage":1000,"totalRows":2,"totalPages":1}
            }
        """.trimIndent()
        val page = ClassTableParser.parseClassList(json)
        assertEquals(2, page.totalRows)
        assertEquals(1, page.totalPages)
        val c = page.classes[0]
        assertEquals(999999L, c.id)
        assertEquals("999901", c.code)
        assertEquals("2099", c.grade)
        assertEquals("3", c.campusId)
        assertEquals("测试校区", c.campusName)
        assertEquals("21", c.departmentId)
        assertEquals("测试学院", c.departmentName)
        assertEquals("主修", c.cultivateTypeName)
        val micro = page.classes[1]
        assertNull(micro.campusId)
        assertEquals("", micro.campusName)
        assertTrue(micro.isMicroMajor)
        assertEquals("测试学院", micro.departmentName)
    }

    @Test
    fun `peek total rows works before full parse`() {
        assertEquals(1024, ClassTableParser.peekTotalRows(
            """{"data":[],"_page_":{"totalRows":1024,"totalPages":1}}"""
        ))
        assertEquals(null, ClassTableParser.peekTotalRows("""{"data":[]}"""))
    }

    @Test
    fun `lesson search parses course teacher schedule text and page`() {
        val json = """
            {
              "data": [
                {"id":900001,"nameZh":"999901,999902...(8)",
                 "course":{"id":900002,"code":"999901","nameZh":"课程A","credits":2},
                 "teacherAssignmentList":[
                    {"role":"MAJOR","person":{"nameZh":"张老师"}},
                    {"role":"MAJOR","person":{"nameZh":" 王老师   "}}
                 ],
                 "scheduleText":{"dateTimePlaceText":{"text":"5~18周 星期三 10~11节 测试校区 1-A205"}},
                 "stdCount":81}
              ],
              "_page_":{"currentPage":1,"rowsInPage":1,"rowsPerPage":8000,"totalRows":1,"totalPages":1}
            }
        """.trimIndent()
        val page = ClassTableParser.parseLessonSearch(json)
        assertEquals(1, page.totalRows)
        assertEquals(1, page.rows.size)
        val r = page.rows[0]
        assertEquals(900001L, r.id)
        assertEquals("课程A", r.courseName)
        assertEquals("999901", r.courseCode)
        assertEquals(2.0, r.credits!!, 0.0001)
        assertEquals(listOf("张老师", "王老师"), r.teachers)
        assertEquals("5~18周 星期三 10~11节 测试校区 1-A205", r.scheduleText)
        assertEquals("999901,999902...(8)", r.teachingClassName)
    }

    @Test
    fun `lesson search treats blank text as unscheduled`() {
        val json = """
            {"data":[{"id":1,"nameZh":"教学班","course":{"nameZh":"课","code":"C1"},
              "teacherAssignmentList":[],"scheduleText":{"dateTimePlaceText":{"text":""}}}],
             "_page_":{"totalRows":1,"totalPages":1}}
        """.trimIndent()
        val r = ClassTableParser.parseLessonSearch(json).rows[0]
        assertNull(r.scheduleText)
        assertTrue(r.teachers.isEmpty())
    }

    @Test
    fun `buildings and rooms parse raw arrays`() {
        val buildings = ClassTableParser.parseBuildings(
            """[{"id":12,"nameZh":"测试第一教学楼","code":"11"},
                {"id":13,"nameZh":"第二教学楼","code":"12"}]"""
        )
        assertEquals(2, buildings.size)
        assertEquals(12L, buildings[0].id)
        assertEquals("测试第一教学楼", buildings[0].name)

        val rooms = ClassTableParser.parseRooms(
            """[{"id":690,"nameZh":"1-A101","floor":1,"seatsForLesson":84,"virtual":false},
                {"id":1888,"nameZh":"足球场","floor":1,"seatsForLesson":10000,"virtual":true}]"""
        )
        assertEquals(2, rooms.size)
        assertEquals(84, rooms[0].seats)
        assertTrue(rooms[1].virtual)
    }

    @Test
    fun `buildings support data wrapper`() {
        val list = ClassTableParser.parseBuildings(
            """{"data":[{"id":1,"nameZh":"楼","code":"01"}]}"""
        )
        assertEquals(1, list.size)
        assertEquals("楼", list[0].name)
    }

    @Test
    fun `bad json throws`() {
        try {
            ClassTableParser.parseClassList("{not json")
            throw AssertionError("expected exception")
        } catch (_: org.json.JSONException) {
        }
    }

    @Test
    fun `class list 153 probe matches known distribution`() {
        val dirPath = System.getenv("SCNUJW_GOLDEN_DIR")
        Assume.assumeTrue("SCNUJW_GOLDEN_DIR 未设置，跳过班级列表探针", !dirPath.isNullOrBlank())
        val file = File(File(dirPath!!), "adminclasses_153_full.json")
        Assume.assumeTrue("班级列表探针不存在", file.exists())
        val arr = JSONArray(file.readText())
        val wrapped = JSONObject()
            .put("data", arr)
            .put("_page_", JSONObject().put("totalRows", arr.length()).put("totalPages", 1))
            .toString()
        val page = ClassTableParser.parseClassList(wrapped)
        assertEquals(1018, page.classes.size)
        assertEquals(1018, page.totalRows)
        assertEquals(246, page.classes.count { it.grade == "2026" })
        assertEquals(247, page.classes.count { it.grade == "2025" })
        assertEquals(267, page.classes.count { it.grade == "2024" })
        assertEquals(257, page.classes.count { it.grade == "2023" })
        assertEquals(1, page.classes.count { it.grade == "2022" })
        assertEquals(20, page.classes.count { it.isMicroMajor })
        assertEquals(28, page.classes.map { it.departmentName }.filter { it.isNotBlank() }.distinct().size)
        // 只校验分布，不校验具体班级的编号/名称/教师：探针数据来自真实抓包，不落个人与班级标识
    }

    @Test
    fun `class list normalizes literal null strings`() {
        val json = """
            {"data":[{"id":1,"nameZh":"班级","campus":{"id":3,"nameZh":"null"},
              "department":{"id":1,"nameZh":"null"},
              "major":{"nameZh":"null"},"cultivateType":{"nameZh":"null"},
              "stdType":{"nameZh":"null"}}],
             "_page_":{"totalRows":1,"totalPages":1}}
        """.trimIndent()
        val c = ClassTableParser.parseClassList(json).classes[0]
        assertEquals("", c.campusName)
        assertEquals("", c.departmentName)
        assertEquals("", c.majorName)
        assertEquals("", c.cultivateTypeName)
        assertEquals("", c.stdTypeName)
    }

    @Test
    fun `lesson search normalizes literal null strings`() {
        val json = """
            {"data":[{"id":1,"nameZh":"教学班","course":{"nameZh":"null","code":"null"},
              "teacherAssignmentList":[{"person":{"nameZh":"null"}}],
              "scheduleText":{"dateTimePlaceText":{"text":"null"}}}],
             "_page_":{"totalRows":1,"totalPages":1}}
        """.trimIndent()
        val r = ClassTableParser.parseLessonSearch(json).rows[0]
        assertEquals("教学班", r.courseName)
        assertEquals("", r.courseCode)
        assertTrue(r.teachers.isEmpty())
        assertNull(r.scheduleText)
    }
}
