package cn.edu.sicnu.scnujw.core.jwcxk

/**
 * 全校班级课表 / 教室占用的数据模型（`design/class_table_plan.md` §3.1）。
 *
 * 这里只放数据；解析在 [ClassTableParser] / [ScheduleTextParser]，
 * 拼装在 [ClassTimetableBuilder] / [RoomOccupancyBuilder]，
 * 缓存序列化在 [JwcxkPublicCache]。所有模型都不依赖 Android。
 */

data class SemesterOption(val id: String, val name: String)

data class CurrentWeek(val semesterName: String, val weekIndex: Int)

/** 学期上下文：选项 + 当前学期名 + 当前教学周（当前周失败时 weekIndex=1） */
data class SemesterBundle(
    val options: List<SemesterOption>,
    val currentSemesterName: String,
    val currentWeek: Int,
)

/**
 * 行政班（班级列表裁剪后的 12 个字段）。
 * `campusId/campusName` 为空表示微专业等无校区班级；`departmentName` 取 department，
 * 缺失时回退 mngtDepart。
 */
data class AdminClass(
    val id: Long,
    val code: String,
    val nameZh: String,
    val grade: String,
    val stdCount: Int,
    val campusId: String?,
    val campusName: String,
    val departmentId: String?,
    val departmentName: String,
    val majorName: String,
    val cultivateTypeName: String,
    val stdTypeName: String,
) {
    /** 微专业 / 无校区班级（153 有 20 个） */
    val isMicroMajor: Boolean get() = campusId.isNullOrBlank()
}

data class ClassListPage(
    val classes: List<AdminClass>,
    val totalRows: Int,
    val totalPages: Int = 1,
)

/**
 * lesson-search 的一行（一个教学班）。
 * 响应里没有行政班字段：`teachingClassName` 是教学班名（如 `999901,999902...(8)`）。
 */
data class LessonRow(
    val id: Long,
    val teachingClassName: String,
    val courseName: String,
    val courseCode: String,
    val credits: Double?,
    val teachers: List<String>,
    val scheduleText: String?,
    val stdCount: Int,
)

data class LessonSearchPage(
    val rows: List<LessonRow>,
    val totalRows: Int,
    val currentPage: Int = 1,
    val totalPages: Int = 1,
)

/** 附带本次使用的 searchId：VM 用它刷新 `search_view.json` */
data class LessonRowsResult(
    val rows: List<LessonRow>,
    val totalRows: Int,
    val searchId: String,
)

data class LessonInfo(
    val courseCode: String,
    val teachingClassName: String,
    val credits: Double?,
)

data class UnscheduledLesson(
    val lessonId: String,
    val name: String,
    val teachingClassName: String,
    val teachers: String,
)

/**
 * 单班周课表。[sessions] 复用个人课表模型 [CourseSession]；
 * 周次是精确集合，不用 weekStart..weekEnd 近似。
 */
data class ClassTimetable(
    val classId: Long,
    val classCode: String,
    val className: String,
    val sessions: List<CourseSession>,
    val unscheduled: List<UnscheduledLesson>,
    val lessonInfo: Map<String, LessonInfo>,
    val rowCount: Int,
    val entryCount: Int,
    val parseErrors: Int,
    val maxPeriod: Int = 15,
) {
    companion object {
        val EMPTY = ClassTimetable(
            classId = 0,
            classCode = "",
            className = "",
            sessions = emptyList(),
            unscheduled = emptyList(),
            lessonInfo = emptyMap(),
            rowCount = 0,
            entryCount = 0,
            parseErrors = 0,
            maxPeriod = 15,
        )
    }
}

/** 教室字典行（`/student/ws/room/get-rooms` 的裁剪） */
data class RoomInfo(
    val id: Long,
    val name: String,
    val floor: Int,
    val seats: Int,
    val virtual: Boolean,
)

/** 教学楼（`/student/ws/room/get-buildings` 的裁剪） */
data class BuildingInfo(
    val id: Long,
    val name: String,
    val code: String,
)

/**
 * 教室占用条目。一个 entry 覆盖 [start]..[end] 的每个节次；
 * [room] 已归一化为该楼字典里的展示名，未命中的条目不进入这里。
 */
data class RoomEntry(
    val room: String,
    val day: Int,
    val start: Int,
    val end: Int,
    val weeks: Set<Int>,
    val lessonId: String,
    val courseName: String,
    val teachers: String,
    val teachingClassName: String,
    val group: Int?,
)

data class RoomOccupancy(
    val buildingId: Long,
    val buildingName: String,
    val rooms: List<RoomInfo>,
    val entries: List<RoomEntry>,
    val rowCount: Int,
    val entryCount: Int,
    val unmatchedEntries: Int,
    val parseErrors: Int,
    val onlineOrOtherCount: Int,
    val maxPeriod: Int = 15,
) {
    companion object {
        fun empty(buildingId: Long = 0, buildingName: String = "") = RoomOccupancy(
            buildingId = buildingId,
            buildingName = buildingName,
            rooms = emptyList(),
            entries = emptyList(),
            rowCount = 0,
            entryCount = 0,
            unmatchedEntries = 0,
            parseErrors = 0,
            onlineOrOtherCount = 0,
            maxPeriod = 15,
        )
    }
}

/** 行数守卫：过滤参数（adminClassAssoc / buildingAssoc）没生效时抛出，禁止渲染全校课表 */
class FilterNotAppliedException(message: String) : Exception(message)

/** course-table 页没有可用学期 option（不硬编码学期 id） */
class NoSemesterException(message: String = "未找到可用学期") : Exception(message)
