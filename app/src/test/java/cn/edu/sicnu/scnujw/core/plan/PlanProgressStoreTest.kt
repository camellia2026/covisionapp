package cn.edu.sicnu.scnujw.core.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 进度序列化的容错口径：坏 JSON / 非法状态 / 越界成绩都不能让整页崩。
 *
 * 这几条是「用户手改 prefs」「升级后字段变化」时最容易踩的路径，
 * 全部走 [CurriculumRepository.encodeProgress] / [decodeProgress] 的纯函数版本。
 */
class PlanProgressStoreTest {

    @Test
    fun `进度按键学号隔离，无学号落 local`() {
        assertEquals("plan_progress_v1:2025123456", PlanProgressStore.keyOf("2025123456"))
        assertEquals("plan_progress_v1:local", PlanProgressStore.keyOf(null))
        assertEquals("plan_progress_v1:local", PlanProgressStore.keyOf("   "))
    }

    @Test
    fun `往返序列化保持状态与成绩`() {
        val progress = mapOf(
            "251700" to CourseProgress(CourseStatus.COMPLETED, 87.5, "第一学期"),
            "251701" to CourseProgress(CourseStatus.IN_PROGRESS),
        )
        val raw = CurriculumRepository.encodeProgress(progress)
        val back = CurriculumRepository.decodeProgress(raw)
        assertEquals(2, back.size)
        assertEquals(CourseStatus.COMPLETED, back["251700"]?.status)
        assertEquals(87.5, back["251700"]?.grade ?: 0.0, 0.0001)
        assertEquals("第一学期", back["251700"]?.notes)
        assertEquals(CourseStatus.IN_PROGRESS, back["251701"]?.status)
        assertNull(back["251701"]?.grade)
    }

    @Test
    fun `坏 JSON 与空值一律回空表`() {
        assertTrue(CurriculumRepository.decodeProgress(null).isEmpty())
        assertTrue(CurriculumRepository.decodeProgress("").isEmpty())
        assertTrue(CurriculumRepository.decodeProgress("{not json").isEmpty())
        assertTrue(CurriculumRepository.decodeProgress("[]").isEmpty())
    }

    @Test
    fun `非法状态回落 PENDING，缺 id 的项被丢弃`() {
        val raw = """[
            {"id":"a","status":"WHATEVER"},
            {"status":"COMPLETED"},
            {"id":"b","status":"COMPLETED","grade":95}
        ]"""
        val back = CurriculumRepository.decodeProgress(raw)
        assertEquals(2, back.size)
        assertEquals(CourseStatus.PENDING, back["a"]?.status)
        assertEquals(CourseStatus.COMPLETED, back["b"]?.status)
    }

    @Test
    fun `成绩越界被夹到 0 到 100`() {
        val back = CurriculumRepository.decodeProgress(
            """[{"id":"x","status":"COMPLETED","grade":180},{"id":"y","status":"COMPLETED","grade":-3}]""",
        )
        assertEquals(100.0, back["x"]?.grade ?: 0.0, 0.0001)
        assertEquals(0.0, back["y"]?.grade ?: 0.0, 0.0001)
    }

    @Test
    fun `GPA 换算按四川师大两张对照表取值`() {
        assertEquals(4.0, GpaCalc.scoreToGpa(92.0, GpaCalc.Algorithm.GPA4), 0.0001)
        assertEquals(3.7, GpaCalc.scoreToGpa(85.0, GpaCalc.Algorithm.GPA4), 0.0001)
        assertEquals(1.0, GpaCalc.scoreToGpa(60.0, GpaCalc.Algorithm.GPA4), 0.0001)
        assertEquals(0.0, GpaCalc.scoreToGpa(59.9, GpaCalc.Algorithm.GPA4), 0.0001)
        assertEquals(5.0, GpaCalc.scoreToGpa(100.0, GpaCalc.Algorithm.GPA5), 0.0001)
        assertEquals(0.5, GpaCalc.scoreToGpa(60.0, GpaCalc.Algorithm.GPA5), 0.0001)
    }

    @Test
    fun `GPA 只统计已完成课程，未录分按默认绩点`() {
        val scheme = CurriculumRepository.parse(PlanTestData.schemeJson())
        // 只挑学分 > 0 的课：方案里存在 0 学分的「大学英语（普通班）1/2/3」占位行，
        // GPA 汇总按设计跳过 0 学分课程
        val graded = scheme.courses.filter { it.credits > 0 }
        val a = graded[0]      // 记为 90 分
        val b = graded[1]      // 已完成但没成绩
        val c = graded[2]      // 在修，不计
        val progress = mapOf(
            a.id to CourseProgress(CourseStatus.COMPLETED, 90.0),
            b.id to CourseProgress(CourseStatus.COMPLETED, null),
            c.id to CourseProgress(CourseStatus.IN_PROGRESS),
        )
        val r = GpaCalc.calc(scheme, progress, GpaCalc.Algorithm.GPA4)
        assertEquals(2, r.completedCourses)
        val expected = (GpaCalc.scoreToGpa(90.0, GpaCalc.Algorithm.GPA4) * a.credits +
            GpaCalc.defaultGpa(GpaCalc.Algorithm.GPA4) * b.credits) / (a.credits + b.credits)
        assertEquals(expected, r.gpa, 0.01)
    }
}
