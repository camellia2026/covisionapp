package cn.edu.sicnu.scnujw.core.jwcxk

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.File

class RoomOccupancyBuilderTest {

    private fun row(
        id: Long,
        name: String,
        text: String?,
        teachers: List<String> = listOf("张老师"),
    ) = LessonRow(
        id = id,
        teachingClassName = "教学班$id",
        courseName = name,
        courseCode = "C$id",
        credits = null,
        teachers = teachers,
        scheduleText = text,
        stdCount = 1,
    )

    private val rooms = listOf(
        RoomInfo(1, "1-A205", 2, 85, false),
        RoomInfo(2, "1-A316（ACCA）", 3, 139, false),
    )

    @Test
    fun `normalize handles width case whitespace and campus prefix`() {
        assertEquals("1-A205", RoomOccupancyBuilder.normalizeRoom("1-A205"))
        assertEquals("1-A205", RoomOccupancyBuilder.normalizeRoom(" 1-a205 "))
        assertEquals("1-A205", RoomOccupancyBuilder.normalizeRoom("成龙校区 1-A205"))
        assertEquals("1-A205", RoomOccupancyBuilder.normalizeRoom("１－Ａ２０５"))
        assertEquals("1-A316(ACCA)", RoomOccupancyBuilder.normalizeRoom("1-A316（ACCA）"))
    }

    @Test
    fun `matched entries are normalized to dictionary names`() {
        val rows = listOf(
            row(1, "人工智能素养", "5~18周 星期三 10~11节 成龙校区 1-A205"),
            row(2, "全角教室", "5~18周 星期四 1~2节 成龙校区 １－Ａ２０５"),
            row(3, "带括号教室", "5~18周 星期五 1~2节 成龙校区 1-A316（ACCA）"),
        )
        val occ = RoomOccupancyBuilder.build(rows, rooms, 12, "成龙第一教学楼")
        assertEquals(3, occ.entryCount)
        assertEquals(0, occ.unmatchedEntries)
        assertEquals(0, occ.parseErrors)
        assertEquals(setOf("1-A205", "1-A316（ACCA）"), occ.entries.map { it.room }.toSet())
        val e = occ.entries.first { it.day == 3 }
        assertEquals(10, e.start)
        assertEquals(11, e.end)
        assertEquals((5..18).toSet(), e.weeks)
        assertEquals("人工智能素养", e.courseName)
        assertEquals("张老师", e.teachers)
    }

    @Test
    fun `unmatched and online entries are counted separately`() {
        val rows = listOf(
            row(1, "缺字典", "5~18周 星期三 10~11节 成龙校区 B108"),
            row(2, "线上", "5~18周 星期三 10~11节 线上自主学习"),
            row(3, "无教室", "5~18周 星期三 10~11节"),
            row(4, "正常", "5~18周 星期三 10~11节 成龙校区 1-A205"),
        )
        val occ = RoomOccupancyBuilder.build(rows, rooms, 12, "成龙第一教学楼")
        assertEquals(1, occ.entryCount)
        assertEquals(1, occ.unmatchedEntries)
        assertEquals(2, occ.onlineOrOtherCount)
        assertEquals(4, occ.rowCount)
    }

    @Test
    fun `same cell can hold multiple courses`() {
        val text = "5~18周 星期三 10~11节 成龙校区 1-A205"
        val rows = listOf(
            row(1, "课程A", text),
            row(2, "课程B", text),
        )
        val occ = RoomOccupancyBuilder.build(rows, rooms, 12, "成龙第一教学楼")
        assertEquals(2, occ.entryCount)
        assertEquals(setOf("课程A", "课程B"), occ.entries.map { it.courseName }.toSet())
    }

    @Test
    fun `same lesson same slot different weeks merges`() {
        val rows = listOf(
            row(1, "课程A", "5~6周 星期三 10~11节 成龙校区 1-A205"),
            row(1, "课程A", "7~8周 星期三 10~11节 成龙校区 1-A205"),
        )
        val occ = RoomOccupancyBuilder.build(rows, rooms, 12, "成龙第一教学楼")
        assertEquals(1, occ.entries.size)
        assertEquals((5..8).toSet(), occ.entries[0].weeks)
    }

    @Test
    fun `no dictionary means everything unmatched`() {
        val rows = listOf(
            row(1, "课程A", "5~18周 星期三 10~11节 成龙校区 1-A205"),
        )
        val occ = RoomOccupancyBuilder.build(rows, emptyList(), 12, "成龙第一教学楼")
        assertEquals(0, occ.entryCount)
        assertEquals(1, occ.unmatchedEntries)
        assertTrue(occ.entries.isEmpty())
        assertEquals(emptyList<RoomInfo>(), occ.rooms)
    }

    @Test
    fun `empty rows produce empty occupancy`() {
        val occ = RoomOccupancyBuilder.build(emptyList(), rooms, 12, "成龙第一教学楼")
        assertEquals(0, occ.rowCount)
        assertEquals(0, occ.entryCount)
        assertEquals(0, occ.parseErrors)
        assertEquals(2, occ.rooms.size)
    }

    @Test
    fun `building 12 probe matches plan counts`() {
        val dirPath = System.getenv("SCNUJW_GOLDEN_DIR")
        Assume.assumeTrue("SCNUJW_GOLDEN_DIR 未设置，跳过教室占用金标准", !dirPath.isNullOrBlank())
        val dir = File(dirPath!!)
        val lessonsFile = File(dir, "filter_buildingAssoc-12.json")
        val roomsFile = File(dir, "raw/rooms_b12.json")
        Assume.assumeTrue(
            "教室占用探针文件不存在",
            lessonsFile.exists() && roomsFile.exists(),
        )
        val rooms = ClassTableParser.parseRooms(
            JSONObject(roomsFile.readText()).getJSONArray("body").toString()
        )
        assertEquals(141, rooms.size)
        val lessons = ClassTableParser.parseLessonSearch(lessonsFile.readText())
        assertEquals(1978, lessons.rows.size)
        val occ = RoomOccupancyBuilder.build(lessons.rows, rooms, 12, "成龙第一教学楼")
        assertEquals(1978, occ.rowCount)
        assertEquals(3729, occ.entryCount + occ.unmatchedEntries + occ.onlineOrOtherCount)
        assertEquals(3044, occ.entryCount)
        // 计划里的 685 = 未匹配字典 + 线上/校外等伪教室；实现把后者单列给页脚
        assertEquals(685, occ.unmatchedEntries + occ.onlineOrOtherCount)
        assertTrue(occ.onlineOrOtherCount > 0)
        assertEquals(138, occ.entries.map { it.room }.distinct().size)
    }
}
