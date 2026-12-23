package cn.edu.sicnu.scnujw.core.jwcxk

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.File

/**
 * 金标准对照（`design/class_table_plan.md` §9.1）：
 *
 * - 金标准 = `printdata_153_7716.json` → `studentAdminclassTableVm.activities`（21 条）
 * - App 侧 = `lessonsearch_153_adminClassAssoc_7716.json`（11 行）→ 真实
 *   [ClassTableParser] + [ScheduleTextParser] + [ClassTimetableBuilder] → sessions
 * - 按 `(courseName, day, startUnit, endUnit, normalizedRoom)` 聚合，周次取并集后逐槽比较
 *
 * 探针数据不提交进仓库：用 `SCNUJW_GOLDEN_DIR` 指向 `scnu-jiaowu/cache/probe_20261103`；
 * 环境变量缺失时 skip，保证普通 CI 不依赖真实数据。
 */
class ClassTimetableGoldenTest {

    @Test
    fun `7716 matches print data activities slot by slot`() {
        val dirPath = System.getenv("SCNUJW_GOLDEN_DIR")
        Assume.assumeTrue("SCNUJW_GOLDEN_DIR 未设置，跳过金标准对照", !dirPath.isNullOrBlank())
        val dir = File(dirPath!!)
        val lessonFile = File(dir, "lessonsearch_153_adminClassAssoc_7716.json")
        val printFile = File(dir, "printdata_153_7716.json")
        Assume.assumeTrue(
            "探针文件不存在，跳过金标准对照",
            lessonFile.exists() && printFile.exists(),
        )

        val lessonPage = ClassTableParser.parseLessonSearch(lessonFile.readText())
        assertEquals(11, lessonPage.rows.size)
        assertEquals(11, lessonPage.totalRows)

        val root = JSONObject(printFile.readText())
        val vm = root.getJSONObject("studentAdminclassTableVm")
        val adminClass = AdminClass(
            id = vm.optLong("id"),
            code = vm.optString("code"),
            nameZh = vm.optString("name"),
            grade = vm.optString("grade"),
            stdCount = 0,
            campusId = null,
            campusName = "",
            departmentId = null,
            departmentName = vm.optString("department"),
            majorName = vm.optString("major"),
            cultivateTypeName = "",
            stdTypeName = "",
        )

        val timetable = ClassTimetableBuilder.build(lessonPage.rows, adminClass)
        assertEquals(11, timetable.rowCount)
        assertEquals(21, timetable.entryCount)
        assertEquals(0, timetable.parseErrors)
        assertEquals(21, timetable.sessions.size)
        assertEquals(11, timetable.lessonInfo.size)

        // 未排课 = print-data 的 lessonSearchVms（7716 是 509705 / 506994）
        val unscheduledGold = LinkedHashSet<String>()
        vm.optJSONArray("lessonSearchVms")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.optLong("id", 0)?.takeIf { it > 0 }
                    ?.let { unscheduledGold += it.toString() }
            }
        }
        assertEquals(setOf("509705", "506994"), unscheduledGold)
        assertEquals(unscheduledGold, timetable.unscheduled.map { it.lessonId }.toSet())

        val gold = slotMapFromPrintData(vm)
        val app = slotMapFromSessions(timetable)
        assertEquals("金标准有而 App 缺失的槽位", emptySet<SlotKey>(), gold.keys - app.keys)
        assertEquals("App 多出的槽位", emptySet<SlotKey>(), app.keys - gold.keys)
        for (key in gold.keys) {
            assertEquals("槽位周次不一致: $key", gold[key], app[key])
        }

        // 并行分组不丢：周二 8~9 节两个实验教室
        val parallel = timetable.sessions.filter {
            it.name == "人工智能素养" && it.dayOfWeek == 2 &&
                it.startPeriod == 8 && it.spanPeriods == 2
        }
        assertEquals(
            setOf("一实验楼东301", "一实验楼东304"),
            parallel.map { it.room }.toSet(),
        )
        // 无校区前缀的教室也要保留
        assertTrue(timetable.sessions.any { it.room == "舞蹈学院406" })
        // lesson-search 没有钟点，App 用 UnitTimeTable 按节次补齐（表见该对象 KDoc）
        assertTrue(
            timetable.sessions.all {
                it.startTime == UnitTimeTable.start(it.startPeriod) &&
                    it.endTime == UnitTimeTable.end(it.startPeriod + it.spanPeriods - 1)
            },
        )
    }

    private data class SlotKey(
        val course: String,
        val day: Int,
        val start: Int,
        val end: Int,
        val room: String,
    )

    private fun slotMapFromPrintData(vm: JSONObject): Map<SlotKey, Set<Int>> {
        val out = LinkedHashMap<SlotKey, MutableSet<Int>>()
        val arr = vm.getJSONArray("activities")
        for (i in 0 until arr.length()) {
            val a = arr.getJSONObject(i)
            val key = SlotKey(
                course = a.optString("courseName").trim(),
                day = a.optInt("weekday"),
                start = a.optInt("startUnit"),
                end = a.optInt("endUnit"),
                room = RoomOccupancyBuilder.normalizeRoom(a.optString("room")),
            )
            val weeks = out.getOrPut(key) { sortedSetOf() }
            a.optJSONArray("weekIndexes")?.let { wa ->
                for (j in 0 until wa.length()) weeks += wa.optInt(j)
            }
        }
        return out
    }

    private fun slotMapFromSessions(timetable: ClassTimetable): Map<SlotKey, Set<Int>> {
        val out = LinkedHashMap<SlotKey, MutableSet<Int>>()
        for (s in timetable.sessions) {
            val key = SlotKey(
                course = s.name.trim(),
                day = s.dayOfWeek,
                start = s.startPeriod,
                end = s.startPeriod + s.spanPeriods - 1,
                room = RoomOccupancyBuilder.normalizeRoom(s.room),
            )
            out.getOrPut(key) { sortedSetOf() }.addAll(s.weeks)
        }
        return out
    }
}
