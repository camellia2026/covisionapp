package cn.edu.sicnu.scnujw.core.plan

/**
 * 「学业列表」的分段与排序规则（纯 Kotlin，可 JVM 单测）。
 *
 * 口径与桌面端 `src/renderer/features/plan` 对齐：
 *  - 固定 8 个学期 + 末尾的「灵活安排」（semester 0，非空才出现）；
 *  - 学期名用「大一上…大四下」，0 叫「灵活安排」；
 *  - 重点课 = 学分**严格大于** 3（桌面端 `IMPORTANT_CREDIT_THRESHOLD`）；
 *  - 课程按学分降序，同学分按课程号稳定排序（用户要求「按学分排序」，
 *    不采用桌面端的「核心优先」）。
 */
const val KEY_CREDIT_THRESHOLD = 3.0

private val SEMESTER_LABELS = listOf(
    "灵活安排",
    "大一上", "大一下",
    "大二上", "大二下",
    "大三上", "大三下",
    "大四上", "大四下",
)

/** 1..8 → 大一上…大四下；0 → 灵活安排；未知值原样编号。 */
fun semesterLabel(semester: Int): String =
    SEMESTER_LABELS.getOrElse(semester) { "第 $semester 学期" }

/** 学分降序 → 课程号（升序，保证每次渲染顺序稳定）。 */
fun sortCourses(courses: List<CurriculumCourse>): List<CurriculumCourse> =
    courses.sortedWith(
        compareByDescending<CurriculumCourse> { it.credits }
            .thenBy { it.id },
    )

/** 重点课程：学分严格大于 3。3.0 学分不算。 */
fun isKeyCourse(course: CurriculumCourse): Boolean = course.credits > KEY_CREDIT_THRESHOLD

/** 一个学期段（界面直接消费）。 */
data class SemesterSection(
    val semester: Int,
    val label: String,
    val stats: SemesterStats,
    val courses: List<CurriculumCourse>,
    val isCurrent: Boolean,
) {
    val isFlexible: Boolean get() = semester == 0
    val expandedSummary: String get() = "${stats.completedCount}/${stats.courseCount} 门"
}

/**
 * 组装 1..8 八个学期段 + 可选的「灵活安排」。
 *
 * [stats] 来自 `CreditRollup.semesterStats`，只含方案里出现过的学期；
 * 这里的缺项补零，界面不能按列表下标去取。
 */
fun sectionsOf(
    scheme: CurriculumScheme,
    stats: Map<Int, SemesterStats>,
    currentSemester: Int?,
): List<SemesterSection> {
    val grouped = CreditRollup.coursesBySemester(scheme)
    val out = ArrayList<SemesterSection>(9)
    for (n in 1..8) {
        out += SemesterSection(
            semester = n,
            label = semesterLabel(n),
            stats = stats[n] ?: SemesterStats(n, 0, 0, 0.0, 0.0),
            courses = sortCourses(grouped[n].orEmpty()),
            isCurrent = n == currentSemester,
        )
    }
    grouped[0]?.takeIf { it.isNotEmpty() }?.let { flexible ->
        out += SemesterSection(
            semester = 0,
            label = semesterLabel(0),
            stats = stats[0] ?: SemesterStats(0, 0, 0, 0.0, 0.0),
            courses = sortCourses(flexible),
            isCurrent = currentSemester == 0,
        )
    }
    return out
}

/** 学分展示：整数不带小数（158.0 → 158，158.5 → 158.5）。 */
fun fmtCredits(v: Double): String =
    if (v == kotlin.math.floor(v)) v.toInt().toString() else "%.1f".format(v)
