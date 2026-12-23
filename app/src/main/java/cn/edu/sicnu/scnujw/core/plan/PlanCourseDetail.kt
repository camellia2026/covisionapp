package cn.edu.sicnu.scnujw.core.plan

import cn.edu.sicnu.scnujw.core.jw.ScoreRow

/**
 * 课程详情页需要的全部数据（统一数据源：方案 + 教务 + 本机手录）。
 *
 * 界面只消费这一个对象，不再分别去问「方案里的课」「成绩页的行」「本机状态」，
 * 避免三个入口对同一门课给出三套说法。
 */
data class PlanCourseDetail(
    val course: CurriculumCourse,
    val module: ModuleRequirement?,
    val progress: CourseProgress,
    /** 这门课有没有教务记录（有则本机不可改状态/成绩）。 */
    val fromJw: Boolean,
    /** 教务里的全部修读记录，按学期倒序（最新在前）。 */
    val attempts: List<ScoreRow>,
    /** 合并后的百分制成绩（教务优先，其次本机）。 */
    val grade: Double?,
    /** 展示用绩点：优先取最新一条教务记录，否则按 4.0 表折算。 */
    val gpa: Double?,
    val currentSemester: Int?,
) {
    val isKey: Boolean get() = isKeyCourse(course)
    val isCurrentSemester: Boolean
        get() = currentSemester != null && currentSemester == course.semester
}

/**
 * 组装课程详情。
 *
 * 匹配口径与 [JwPlanBridge.progressFrom] 完全一致（课程代码优先、课名归一化兜底），
 * 否则合成方案（`id = name:xxx`）永远匹配不到成绩页的记录。
 */
fun courseDetailOf(
    scheme: CurriculumScheme,
    progress: Map<String, CourseProgress>,
    fromJw: Set<String>,
    scores: List<ScoreRow>,
    courseId: String,
    currentSemester: Int?,
): PlanCourseDetail? {
    val course = scheme.courses.firstOrNull { it.id == courseId } ?: return null
    val p = progress[courseId] ?: CourseProgress()
    val attempts = scores
        .filter { JwPlanBridge.matches(course, it) }
        .sortedByDescending { it.term }
    val grade = p.grade ?: attempts.firstOrNull()?.scoreText?.toDoubleOrNull()
    val gpa = attempts.firstOrNull { it.gpa != null }?.gpa
        ?: grade?.let { GpaCalc.scoreToGpa(it, GpaCalc.Algorithm.GPA4) }
    return PlanCourseDetail(
        course = course,
        module = scheme.modules.firstOrNull { it.code == course.categoryCode },
        progress = p,
        fromJw = courseId in fromJw,
        attempts = attempts,
        grade = grade,
        gpa = gpa,
        currentSemester = currentSemester,
    )
}
