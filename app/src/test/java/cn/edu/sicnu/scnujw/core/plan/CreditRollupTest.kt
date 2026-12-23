package cn.edu.sicnu.scnujw.core.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 培养计划纯逻辑：模块汇总、短标签、配色稳定性、学期统计。
 *
 * 数据用内置的 25 级信计方案（`assets/curriculum/xxjs_2025.json` 的同内容内联副本），
 * 断言的是**这份数据本身的口径**：6 模块 / 87 门课 / 毕业 158.5 学分。
 * 换方案时这里会先红，是特性不是 bug。
 */
class CreditRollupTest {

    private val scheme: CurriculumScheme by lazy { CurriculumRepository.parse(SCHEME_JSON) }

    @Test
    fun `内置方案结构符合 25 级信计`() {
        assertEquals("xxjs_2025", scheme.id)
        assertEquals(2025, scheme.grade)
        assertEquals(6, scheme.modules.size)
        assertEquals(87, scheme.courses.size)
        assertEquals(158.5, scheme.totalMinCredits, 0.0001)
    }

    @Test
    fun `模块短标签压缩四条固定替换`() {
        assertEquals("文化必修", CreditRollup.shortModuleLabel("文化素质教育课程-必修课"))
        assertEquals("专业选修", CreditRollup.shortModuleLabel("专业教育课程-选修课"))
        assertEquals("自主实践", CreditRollup.shortModuleLabel("自主发展课程-实践课"))
        // 没有 `-` 的名字原样返回
        assertEquals("通识课", CreditRollup.shortModuleLabel("通识课"))
    }

    @Test
    fun `模块配色索引稳定且落在 6 档内`() {
        for (m in scheme.modules) {
            val a = CreditRollup.moduleColorIndex(m.code)
            val b = CreditRollup.moduleColorIndex(m.code)
            assertEquals(a, b)
            assertTrue("索引越界：$a", a in 0 until CreditRollup.COLOR_SLOTS)
        }
        // 不同模块码不要求互不相同，但至少不应全部撞到同一档
        assertTrue(scheme.modules.map { CreditRollup.moduleColorIndex(it.code) }.toSet().size > 1)
    }

    @Test
    fun `未修时学分与剩余等于方案要求`() {
        val totals = CreditRollup.creditTotals(scheme, emptyMap())
        assertEquals(0.0, totals.earned, 0.0001)
        assertEquals(158.5, totals.required, 0.0001)
        assertEquals(158.5, totals.remaining, 0.0001)
        assertEquals(0, totals.completedCount)
        assertEquals(87, totals.courseCount)

        val modules = CreditRollup.rollupModules(scheme, emptyMap())
        assertEquals(6, modules.size)
        modules.forEach {
            assertEquals(0.0, it.earned, 0.0001)
            assertEquals(it.required, it.remaining, 0.0001)
        }
    }

    @Test
    fun `只有 COMPLETED 计入已获学分，IN_PROGRESS 单列`() {
        val first = scheme.courses.first()
        val second = scheme.courses[1]
        val progress = mapOf(
            first.id to CourseProgress(status = CourseStatus.COMPLETED),
            second.id to CourseProgress(status = CourseStatus.IN_PROGRESS),
        )
        val totals = CreditRollup.creditTotals(scheme, progress)
        assertEquals(first.credits, totals.earned, 0.0001)
        assertEquals(second.credits, totals.inProgress, 0.0001)
        assertEquals(1, totals.completedCount)
        assertEquals(158.5 - first.credits, totals.remaining, 0.0001)
    }

    @Test
    fun `超额修学分时剩余截到 0`() {
        // 把全部课程标成已完成：剩余必须是 0 而不是负数
        val all = scheme.courses.associate { it.id to CourseProgress(status = CourseStatus.COMPLETED) }
        val totals = CreditRollup.creditTotals(scheme, all)
        assertEquals(0.0, totals.remaining, 0.0001)
        assertTrue(totals.earned > scheme.totalMinCredits)
    }

    @Test
    fun `学期统计按门数算完成率且总门数守恒`() {
        val stats = CreditRollup.semesterStats(scheme, emptyMap())
        assertNotNull(stats)
        assertEquals(scheme.courses.size, stats.sumOf { it.courseCount })
        stats.forEach { assertEquals(0f, it.ratio, 0.0001f) }
        // 0 = 灵活安排，必须排在最后（源数据里 87 门课里确有 semester=0 的课）
        assertEquals(0, stats.last().semester)
    }

    /**
     * 2.2.4：进度条必须与旁边的「已获 X / Y 学分」同口径。
     *
     * 复现的是用户报的那个现象：培养方案里有一批**零学分**课程（大学英语普通类、
     * 各习题课），它们各自算 1 门、算 0 学分。按门数算条时，学分已经修满、条却只到 80%。
     */
    @Test
    fun `零学分课不稀释学分完成率`() {
        val stats = SemesterStats(
            semester = 1,
            courseCount = 4,          // 3 门有学分 + 1 门零学分
            completedCount = 3,       // 零学分那门还没结
            credits = 10.0,
            earnedCredits = 10.0,     // 有学分的都修满了
        )
        assertEquals(1f, stats.creditRatio, 0.0001f)
        assertTrue("门数口径仍如实反映还有一门没结", stats.ratio < 1f)
    }

    @Test
    fun `整学期都是零学分课时回落门数口径`() {
        val stats = SemesterStats(
            semester = 1, courseCount = 2, completedCount = 1, credits = 0.0, earnedCredits = 0.0,
        )
        assertEquals(0.5f, stats.creditRatio, 0.0001f)
        val empty = SemesterStats(1, 0, 0, 0.0, 0.0)
        assertEquals(0f, empty.creditRatio, 0.0001f)
    }

    @Test
    fun `超额学分不会让条超过 100%`() {
        val stats = SemesterStats(1, 2, 2, 4.0, 6.0)
        assertEquals(1f, stats.creditRatio, 0.0001f)
    }

    @Test
    fun `方案校验能拒绝孤儿课程`() {
        val broken = """
            {"id":"x","college":"c","major":"m","grade":2025,"totalMinCredits":10,
             "modules":[{"code":"202201","name":"模块-必修课","minCredits":10,"isElective":false}],
             "courses":[{"id":"1","name":"课","categoryCode":"999999","credits":2,"semester":1}],
             "meta":{}}
        """.trimIndent()
        val error = runCatching { CurriculumRepository.parse(broken) }.exceptionOrNull()
        assertNotNull("应当拒绝未声明模块的课程", error)
    }

    private companion object {
        /** 与 `assets/curriculum/xxjs_2025.json` 保持同构的最小可信副本由 ResourceReader 提供。 */
        val SCHEME_JSON: String by lazy { PlanTestData.schemeJson() }
    }
}

/** 读取仓库内 assets 里的真实方案文件（单测跑在 JVM 上，用相对路径读源目录）。 */
object PlanTestData {
    fun schemeJson(): String {
        // 单测的工作目录是 :app 模块根，所以 assets 在 src/main/assets 下
        val candidates = listOf(
            "src/main/assets/curriculum/xxjs_2025.json",
            "../app/src/main/assets/curriculum/xxjs_2025.json",
            "app/src/main/assets/curriculum/xxjs_2025.json",
        )
        for (path in candidates) {
            val f = java.io.File(path)
            if (f.exists()) return f.readText()
        }
        error("找不到 assets/curriculum/xxjs_2025.json（测试工作目录=" + System.getProperty("user.dir") + "）")
    }
}
