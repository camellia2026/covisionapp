package cn.edu.sicnu.scnujw.core.plan

import cn.edu.sicnu.scnujw.core.jw.CreditCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 模块介绍子页的取数规则（2.2.4）。
 *
 * 两条不能破：
 *  1. 模块说明与模块学分必须走**同一套**模块码对齐规则（复用 `JwPlanBridge.matchCategory`），
 *     否则会出现「学分来自教务 A 模块、说明来自 B 模块」；
 *  2. 教务没写说明就返回 null，界面整块不画 —— 不编造一段听起来像真的模块介绍。
 */
class PlanModuleInfoTest {

    private fun module(code: String, name: String) = ModuleRequirement(
        code = code, name = name, minCredits = 10.0, isElective = false,
    )

    private fun category(name: String, note: String) = CreditCategory(
        name = name, earned = 5.0, required = 10.0, note = note,
    )

    private val modules = listOf(
        module("m1", "文化素质教育课程-必修课"),
        module("m2", "专业教育课程-选修课"),
    )

    @Test
    fun `全名一致时取到说明`() {
        val cats = listOf(category("文化素质教育课程-必修课", "注：该模块选修课程至少选修9个学分"))
        assertEquals("注：该模块选修课程至少选修9个学分", PlanModuleInfo.noteOf(modules, cats, "m1"))
    }

    @Test
    fun `全名不一致但短标签一致时也能对上`() {
        // 教务页写成「专业教育-选修课」，方案里是「专业教育课程-选修课」：短标签都是「专业选修」
        val cats = listOf(category("专业教育-选修课", "限选说明"))
        assertEquals("限选说明", PlanModuleInfo.noteOf(modules, cats, "m2"))
    }

    @Test
    fun `教务没写说明或对不上时返回 null，不编造`() {
        val cats = listOf(category("文化素质教育课程-必修课", ""))
        assertNull(PlanModuleInfo.noteOf(modules, cats, "m1"))
        assertNull(PlanModuleInfo.noteOf(modules, emptyList(), "m1"))
        assertNull(PlanModuleInfo.noteOf(modules, cats, "不存在的模块"))
    }

    @Test
    fun `模块课程只取自己的，且按学分降序`() {
        val scheme = CurriculumScheme(
            id = "t", college = "x", major = "y", grade = 2025, totalMinCredits = 100.0,
            modules = modules,
            courses = listOf(
                CurriculumCourse("a", "小课", "m1", 2.0, 1, 0, 0, 0, false, false),
                CurriculumCourse("b", "大课", "m1", 6.0, 1, 0, 0, 0, false, false),
                CurriculumCourse("c", "别的模块", "m2", 4.0, 1, 0, 0, 0, false, false),
            ),
            meta = SchemeMeta("builtin", "t.json", true),
        )
        val courses = PlanModuleInfo.coursesOf(scheme, "m1")
        assertEquals(listOf("b", "a"), courses.map { it.id })
        assertTrue(courses.none { it.id == "c" })
    }
}
