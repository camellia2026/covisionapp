package cn.edu.sicnu.scnujw.core.plan

/**
 * 培养计划里的绩点估算（直译自桌面端 `src/shared/logic/gpa.ts`）。
 *
 * 注意口径：这是**按培养计划课程表＋用户手录成绩**算的参考值，不是教务处口径。
 * 教务处口径看成绩页（`ScoreParser.summary`，只取通过课程做加权分母），两者不要互相校正：
 * 培养计划里没修完的课本来就没有成绩，混进教务 GPA 会把它拉低。
 *
 * 两张换算表原样保留（四川师范大学实际采用的对照表），边界值由单测覆盖。
 */
object GpaCalc {

    enum class Algorithm { GPA4, GPA5 }

    private val TABLE_4 = listOf(
        90 to 4.0, 85 to 3.7, 82 to 3.3, 78 to 3.0, 75 to 2.7,
        72 to 2.3, 68 to 2.0, 64 to 1.5, 60 to 1.0, 0 to 0.0,
    )
    private val TABLE_5 = listOf(
        95 to 5.0, 90 to 4.5, 85 to 4.0, 82 to 3.5, 78 to 3.0, 75 to 2.5,
        72 to 2.0, 68 to 1.5, 64 to 1.0, 60 to 0.5, 0 to 0.0,
    )

    /** 已完成但未录成绩时的默认绩点（与桌面端旧版一致）。 */
    fun defaultGpa(algorithm: Algorithm): Double = when (algorithm) {
        Algorithm.GPA4 -> 3.0
        Algorithm.GPA5 -> 3.5
    }

    fun scoreToGpa(score: Double, algorithm: Algorithm): Double {
        val table = if (algorithm == Algorithm.GPA4) TABLE_4 else TABLE_5
        val clamped = score.coerceIn(0.0, 100.0)
        return table.firstOrNull { clamped >= it.first }?.second ?: 0.0
    }

    data class Result(
        val gpa: Double,
        val totalPoints: Double,
        val totalCredits: Double,
        val completedCourses: Int,
    )

    /**
     * 加权 GPA。只统计 [CourseStatus.COMPLETED] 且有学分（>0）的课程；
     * `grade == null` 按 [defaultGpa] 计入。
     */
    fun calc(
        scheme: CurriculumScheme,
        progress: Map<String, CourseProgress>,
        algorithm: Algorithm = Algorithm.GPA4,
    ): Result {
        var totalPoints = 0.0
        var totalCredits = 0.0
        var completed = 0
        for (course in scheme.courses) {
            val state = progress[course.id]?.status ?: CourseStatus.PENDING
            if (state != CourseStatus.COMPLETED) continue
            if (course.credits <= 0.0) continue
            val gpa = progress[course.id]?.grade?.let { scoreToGpa(it, algorithm) }
                ?: defaultGpa(algorithm)
            totalPoints += gpa * course.credits
            totalCredits += course.credits
            completed += 1
        }
        return Result(
            gpa = if (totalCredits > 0) round(totalPoints / totalCredits, 3) else 0.0,
            totalPoints = round(totalPoints, 3),
            totalCredits = round(totalCredits, 2),
            completedCourses = completed,
        )
    }

    private fun round(value: Double, digits: Int): Double {
        val factor = Math.pow(10.0, digits.toDouble())
        return kotlin.math.round(value * factor) / factor
    }
}
