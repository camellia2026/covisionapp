package cn.edu.sicnu.scnujw.core.jwcxk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CourseTableApiTest {
    private val options = listOf(
        SemesterOption("151", "2025-2026 学年第一学期"),
        SemesterOption("152", "2025-2026 学年第二学期"),
        SemesterOption("153", "2026-2027 学年第一学期"),
    )

    @Test
    fun `selected semester overrides automatic current semester`() {
        assertEquals(options[0], CourseTableApi.chooseSemester(options, "153", "151"))
    }

    @Test
    fun `missing selection falls back to current semester`() {
        assertEquals(options[2], CourseTableApi.chooseSemester(options, "153", null))
        assertEquals(options[2], CourseTableApi.chooseSemester(options, "153", "missing"))
    }

    @Test
    fun `catalog without current id falls back to first option`() {
        assertEquals(options[0], CourseTableApi.chooseSemester(options, null, null))
        assertNull(CourseTableApi.chooseSemester(emptyList(), null, null))
    }
}
