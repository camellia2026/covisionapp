package cn.edu.sicnu.scnujw.core.plan

import cn.edu.sicnu.scnujw.core.jw.ScoreRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 课程详情的统一取数口径：教务优先、修读记录倒序、合成方案按名称匹配。
 */
class PlanCourseDetailTest {

    private val scheme = CurriculumScheme(
        id = "s",
        college = "数学科学学院",
        major = "信息与计算科学",
        grade = 2025,
        totalMinCredits = 158.5,
        modules = listOf(ModuleRequirement("202203", "专业教育课程-必修课", 60.5, false)),
        courses = listOf(
            CurriculumCourse(
                id = "251606", name = "数学分析1", categoryCode = "202203", credits = 4.0,
                semester = 1, theoryHours = 48, labHours = 32, totalHours = 64,
                isExam = true, isCore = true,
            ),
            CurriculumCourse(
                id = "name:化学", name = "化学", categoryCode = "202203", credits = 3.0,
                semester = 2, theoryHours = 32, labHours = 0, totalHours = 32,
                isExam = false, isCore = false,
            ),
        ),
        meta = SchemeMeta("builtin", "", true),
    )

    private fun row(
        term: String,
        code: String,
        name: String,
        score: String,
        gpa: Double?,
        retake: Boolean = false,
    ) = ScoreRow(
        term = term,
        termLabel = "学期$term",
        source = if (retake) "重新学习" else "教学计划",
        college = "数学科学学院",
        category = "专业必修",
        code = code,
        name = name,
        teacher = "张老师",
        credit = 4.0,
        scoreText = score,
        gpa = gpa,
    )

    @Test
    fun `教务成绩优先，修读记录按学期倒序`() {
        val scores = listOf(
            row("25261", "251606", "数学分析1", "72", 2.0),
            row("25262", "251606", "数学分析1", "88", 3.7),
        )
        val d = courseDetailOf(
            scheme = scheme,
            progress = mapOf("251606" to CourseProgress(CourseStatus.COMPLETED, 88.0)),
            fromJw = setOf("251606"),
            scores = scores,
            courseId = "251606",
            currentSemester = 3,
        )
        assertNotNull(d)
        d!!
        assertEquals(88.0, d.grade ?: 0.0, 0.0001)
        assertEquals("25262", d.attempts.first().term)
        assertEquals("25261", d.attempts.last().term)
        assertTrue(d.fromJw)
        assertEquals(3.7, d.gpa ?: 0.0, 0.0001)
    }

    @Test
    fun `未通过保留分数，且不当作已通过`() {
        val d = courseDetailOf(
            scheme = scheme,
            progress = mapOf("251606" to CourseProgress(CourseStatus.PENDING, 55.0)),
            fromJw = setOf("251606"),
            scores = listOf(row("25261", "251606", "数学分析1", "55", 0.0)),
            courseId = "251606",
            currentSemester = 3,
        )!!
        assertEquals(55.0, d.grade ?: 0.0, 0.0001)
        assertEquals(0.0, d.gpa ?: -1.0, 0.0001)
        assertEquals(CourseStatus.PENDING, d.progress.status)
    }

    @Test
    fun `合成方案按归一化课名匹配成绩`() {
        val d = courseDetailOf(
            scheme = scheme,
            progress = emptyMap(),
            fromJw = emptySet(),
            scores = listOf(row("25262", "999999", "化学（属性：选修中的必选课程）", "合格", 3.0)),
            courseId = "name:化学",
            currentSemester = 2,
        )!!
        assertEquals(1, d.attempts.size)
        assertEquals(3.0, d.gpa ?: 0.0, 0.0001)
    }

    @Test
    fun `找不到课程返回 null`() {
        assertNull(
            courseDetailOf(
                scheme = scheme,
                progress = emptyMap(),
                fromJw = emptySet(),
                scores = emptyList(),
                courseId = "nope",
                currentSemester = null,
            ),
        )
    }
}
