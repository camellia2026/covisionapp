package cn.edu.sicnu.scnujw.core.jwcxk

import org.json.JSONArray
import org.json.JSONObject

/**
 * 全校班级课表用到的 HTML / JSON 解析（org.json 只在主源集；模型与 builder 保持纯 Kotlin）。
 *
 * 端点与结构见 `design/class_table_plan.md` §6：
 *  - `/student/for-std/course-table`：`<option value="数字">学期名</option>`
 *  - `/student/home/get-current-teach-week`：`{currentSemester, weekIndex}`
 *  - `/student/for-student/adminclass-course-table/semester/{sid}/search`：`{data,_page_}`
 *  - `/student/for-std/lesson-search/...`：`{data,_page_}`（行对象没有行政班字段）
 *  - `/student/ws/room/get-buildings`、`get-rooms`：JSON 数组
 *
 * 学期 option 只从 course-table 页解析；adminclass 页的 39 条 select 含年级等干扰项，
 * 不能套用同一正则。
 */
object ClassTableParser {

    private val SEMESTER_OPTION = Regex("<option value=\"(\\d+)\"[^>]*>([^<]+)")

    fun parseSemesterOptions(html: String): List<SemesterOption> =
        SEMESTER_OPTION.findAll(html)
            .map { SemesterOption(it.groupValues[1], unescape(it.groupValues[2]).trim()) }
            .filter { it.name.isNotEmpty() }
            .distinctBy { it.id }
            .toList()

    /**
     * 当前教学周。缺 `currentSemester` / `weekIndex` 非数字时抛明确异常——
     * 调用方决定降级（页面不阻塞），但解析层不偷偷硬编码学期或周次。
     */
    fun parseCurrentWeek(json: String): CurrentWeek {
        val o = JSONObject(json)
        val name = textOf(o, "currentSemester")
        if (name.isEmpty()) throw IllegalArgumentException("get-current-teach-week 缺少 currentSemester")
        val week = o.optInt("weekIndex", 0)
        if (week <= 0) throw IllegalArgumentException("get-current-teach-week 的 weekIndex 无效：$week")
        return CurrentWeek(name, week)
    }

    fun parseClassList(json: String): ClassListPage {
        val root = JSONObject(json)
        val data = root.optJSONArray("data") ?: JSONArray()
        val page = root.optJSONObject("_page_")
        val totalRows = page?.optInt("totalRows", data.length()) ?: data.length()
        val totalPages = page?.optInt("totalPages", 1) ?: 1
        val classes = ArrayList<AdminClass>(data.length())
        for (i in 0 until data.length()) {
            val o = data.optJSONObject(i) ?: continue
            val id = o.optLong("id", 0)
            if (id <= 0) continue
            val name = textOf(o, "nameZh")
            if (name.isEmpty()) continue
            val campus = o.optJSONObject("campus")
            val campusId = campus?.optLong("id", 0)?.takeIf { it > 0 }?.toString()
            val department = o.optJSONObject("department") ?: o.optJSONObject("mngtDepart")
            val departmentId = department?.optLong("id", 0)?.takeIf { it > 0 }?.toString()
            classes += AdminClass(
                id = id,
                code = textOf(o, "code"),
                nameZh = name,
                grade = textOf(o, "grade"),
                stdCount = o.optInt("stdCount", 0),
                campusId = campusId,
                campusName = textOf(campus, "nameZh"),
                departmentId = departmentId,
                departmentName = textOf(department, "nameZh"),
                majorName = textOf(o.optJSONObject("major"), "nameZh"),
                cultivateTypeName = textOf(o.optJSONObject("cultivateType"), "nameZh"),
                stdTypeName = textOf(o.optJSONObject("stdType"), "nameZh"),
            )
        }
        return ClassListPage(classes, totalRows, totalPages)
    }

    private val TOTAL_ROWS = Regex("\"totalRows\"\\s*:\\s*(\\d+)")

    /**
     * 在构造 LessonRow 对象之前先看 `_page_.totalRows`：
     * `adminClassAssoc` / `buildingAssoc` 被忽略时会返回 7,391 行（约 14 MB），
     * 提前拒绝可避免为全校数据建对象图。正则失败返回 null，交给完整解析。
     */
    fun peekTotalRows(json: String): Int? =
        TOTAL_ROWS.find(json)?.groupValues?.get(1)?.toIntOrNull()

    fun parseLessonSearch(json: String): LessonSearchPage {
        val root = JSONObject(json)
        val data = root.optJSONArray("data") ?: JSONArray()
        val page = root.optJSONObject("_page_")
        val totalRows = page?.optInt("totalRows", data.length()) ?: data.length()
        val currentPage = page?.optInt("currentPage", 1) ?: 1
        val totalPages = page?.optInt("totalPages", 1) ?: 1
        val rows = ArrayList<LessonRow>(data.length())
        for (i in 0 until data.length()) {
            val o = data.optJSONObject(i) ?: continue
            val course = o.optJSONObject("course")
            val courseName = textOf(course, "nameZh")
            val teachingName = textOf(o, "nameZh")
            val scheduleText = textOf(
                o.optJSONObject("scheduleText")?.optJSONObject("dateTimePlaceText"),
                "text",
            ).takeIf { it.isNotEmpty() }
            val teachers = ArrayList<String>()
            o.optJSONArray("teacherAssignmentList")?.let { arr ->
                for (j in 0 until arr.length()) {
                    val person = arr.optJSONObject(j)?.optJSONObject("person") ?: continue
                    val name = textOf(person, "nameZh")
                    if (name.isNotEmpty()) teachers += name
                }
            }
            val credits = if (course != null && course.has("credits") && !course.isNull("credits")) {
                course.optDouble("credits")
            } else {
                null
            }
            rows += LessonRow(
                id = o.optLong("id", 0),
                teachingClassName = teachingName,
                courseName = courseName.ifEmpty { teachingName },
                courseCode = textOf(course, "code"),
                credits = credits,
                teachers = teachers.distinct(),
                scheduleText = scheduleText,
                stdCount = o.optInt("stdCount", 0),
            )
        }
        return LessonSearchPage(rows, totalRows, currentPage, totalPages)
    }

    fun parseBuildings(json: String): List<BuildingInfo> {
        val arr = asArray(json)
        val out = ArrayList<BuildingInfo>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optLong("id", 0)
            val name = textOf(o, "nameZh")
            if (id <= 0 || name.isEmpty()) continue
            out += BuildingInfo(id, name, textOf(o, "code"))
        }
        return out
    }

    fun parseRooms(json: String): List<RoomInfo> {
        val arr = asArray(json)
        val out = ArrayList<RoomInfo>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optLong("id", 0)
            val name = textOf(o, "nameZh")
            if (id <= 0 || name.isEmpty()) continue
            out += RoomInfo(
                id = id,
                name = name,
                floor = o.optInt("floor", 0),
                seats = o.optInt("seatsForLesson", 0),
                virtual = o.optBoolean("virtual", false),
            )
        }
        return out
    }

    /**
     * org.json 在 Android 平台对 JSON null 的 optString 会返回字面量 "null"；
     * 网络响应里可选字段（campus.nameZh / major.nameZh / scheduleText.text 等）
     * 统一用这个 helper 归一为空串，避免把 "null" 当成真实文本。
     */
    private fun textOf(o: JSONObject?, key: String): String {
        if (o == null || !o.has(key) || o.isNull(key)) return ""
        val v = o.optString(key, "").trim()
        return if (v == "null") "" else v
    }

    /** 线上返回 JSON 数组；兼容 `{data:[...]}` 包装（探针的 `{status,body}` 包装不在此列）。 */
    private fun asArray(json: String): JSONArray {
        val text = json.trim()
        if (text.startsWith("[")) return JSONArray(text)
        return JSONObject(text).optJSONArray("data") ?: JSONArray()
    }

    private fun unescape(s: String): String = s
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
}
