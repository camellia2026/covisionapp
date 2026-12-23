package cn.edu.sicnu.scnujw.core.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 学业列表的固定口径：8 段 + 灵活安排、标签、排序、重点阈值。
 */
class PlanSectionsTest {

    private val scheme: CurriculumScheme by lazy {
        CurriculumRepository.parse(PlanTestData.schemeJson())
    }

    @Test
    fun `固定 8 个学期，灵活安排排在最后`() {
        val sections = sectionsOf(scheme, emptyMap(), currentSemester = 3)
        assertEquals(9, sections.size)
        assertEquals((1..8).toList(), sections.dropLast(1).map { it.semester })
        assertEquals(0, sections.last().semester)
        assertEquals("灵活安排", sections.last().label)
        assertEquals("大一上", sections[0].label)
        assertEquals("大四下", sections[7].label)
        assertEquals(1, sections.count { it.isCurrent })
        assertTrue(sections[2].isCurrent)
    }

    @Test
    fun `方案里没有的学期也出现，统计补零`() {
        val minimal = CurriculumScheme(
            id = "m", college = "", major = "", grade = 2025, totalMinCredits = 4.0,
            modules = listOf(ModuleRequirement("m", "模块", 4.0, false)),
            courses = listOf(
                CurriculumCourse(
                    id = "1", name = "课", categoryCode = "m", credits = 4.0, semester = 1,
                    theoryHours = 0, labHours = 0, totalHours = 0, isExam = false, isCore = false,
                ),
            ),
            meta = SchemeMeta("builtin", "", true),
        )
        val sections = sectionsOf(minimal, emptyMap(), currentSemester = null)
        assertEquals(8, sections.size)
        val sem8 = sections.first { it.semester == 8 }
        assertEquals(0, sem8.stats.courseCount)
        assertEquals(0, sem8.courses.size)
        assertFalse(sections.any { it.isCurrent })
    }

    @Test
    fun `课程按学分降序，同学分按课程号`() {
        val section = sectionsOf(scheme, emptyMap(), 1).first { it.semester == 1 }
        val credits = section.courses.map { it.credits }
        assertEquals(credits.sortedDescending(), credits)
        val sameCredit = section.courses.filter { it.credits == 4.0 }
        assertEquals(sameCredit.map { it.id }.sorted(), sameCredit.map { it.id })
    }

    @Test
    fun `重点课阈值严格大于 3`() {
        fun course(credits: Double) = CurriculumCourse(
            id = "x", name = "x", categoryCode = "c", credits = credits, semester = 1,
            theoryHours = 0, labHours = 0, totalHours = 0, isExam = false, isCore = false,
        )
        assertFalse(isKeyCourse(course(3.0)))
        assertTrue(isKeyCourse(course(3.5)))
        assertTrue(isKeyCourse(course(4.0)))
    }

    @Test
    fun `学分格式化不带无意义小数`() {
        assertEquals("158", fmtCredits(158.0))
        assertEquals("158.5", fmtCredits(158.5))
    }
}
