package cn.edu.sicnu.scnujw.core.ai

import cn.edu.sicnu.scnujw.core.ai.skill.AiRouter
import cn.edu.sicnu.scnujw.core.ai.skill.SkillId
import cn.edu.sicnu.scnujw.core.ai.skill.SkillPacks
import cn.edu.sicnu.scnujw.core.ai.skill.activityOf
import cn.edu.sicnu.scnujw.core.ai.skill.defsForSkill
import cn.edu.sicnu.scnujw.core.ai.skill.executorFor
import cn.edu.sicnu.scnujw.core.ai.skill.writeToolNames
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 技能路由与工具声明（2.2.3）。
 *
 * 路由决定「给模型哪些工具、附哪段领域提示词」，错了就是答非所问或者越权，
 * 所以这一层全部是纯函数，在 JVM 上锁死。
 */
class AiRouterTest {

    // 路由与工具声明都不碰 Context，传 null 即可（真跑工具时才会有非空断言）
    private fun skills() = SkillPacks.all(SkillPacks.Tools(null))

    @Test
    fun `关键词能直连对应技能`() {
        val all = skills()
        fun route(text: String) = AiRouter.routeByKeyword(text, all, null)?.id
        assertEquals(SkillId.COURSES, route("帮我把周三的课挪到周五"))
        assertEquals(SkillId.TODO, route("记一下明天交实验报告"))
        assertEquals(SkillId.ACADEMICS, route("我这学期绩点多少"))
        assertEquals(SkillId.PLAN, route("培养计划还差哪些学分"))
        assertEquals(SkillId.COMPETITION, route("数学建模什么时候报名"))
        assertEquals(SkillId.LIBRARY, route("图书馆现在还有座位吗"))
        assertEquals(SkillId.CLASSROOM, route("哪里有空的教室自习"))
        // 2.2.18：钱包余额（只读本机快照）。这几个问法都要落到 wallet，
        // 而且不能把已有技能的关键词抢走（见下面那条反向断言）。
        assertEquals(SkillId.WALLET, route("我电费还剩多少"))
        assertEquals(SkillId.WALLET, route("热水钱包还有多少钱"))
        assertEquals(SkillId.WALLET, route("一卡通余额"))
        assertEquals(SkillId.ACADEMICS, route("我这学期绩点多少"))
        assertTrue(all.isNotEmpty())
    }

    @Test
    fun `关键词定不了时返回 null，交给分类器`() {
        assertNull(AiRouter.routeByKeyword("你觉得我应该考研还是就业", skills(), null))
    }

    @Test
    fun `当前技能同分时保持不动，只有严格更高才切`() {
        val all = skills()
        // 「学分」命中 academics；当前是 academics 时应保持
        val kept = AiRouter.routeByKeyword("学分还差多少", all, SkillId.ACADEMICS)
        assertEquals(SkillId.ACADEMICS, kept?.id)
        // 当前是 todo、这句话明显是成绩，才切走
        val switched = AiRouter.routeByKeyword("绩点 成绩 学分", all, SkillId.TODO)
        assertEquals(SkillId.ACADEMICS, switched?.id)
    }

    @Test
    fun `分类器输出容忍引号 句号 前后解释与大小写`() {
        assertEquals(SkillId.COURSES, AiRouter.parseSkillId("courses"))
        assertEquals(SkillId.TODO, AiRouter.parseSkillId("  TODO\n"))
        assertEquals(SkillId.ACADEMICS, AiRouter.parseSkillId("\"academics\"。"))
        assertEquals(SkillId.COMPETITION, AiRouter.parseSkillId("这个应该归到 competition 类"))
        assertEquals(SkillId.GENERAL, AiRouter.parseSkillId("general"))
        assertNull(AiRouter.parseSkillId(""))
        assertNull(AiRouter.parseSkillId(null))
        assertNull(AiRouter.parseSkillId("我不知道"))
    }

    @Test
    fun `分类失败或关闭时一律落 general，绝不抛`() = runBlocking {
        val all = skills()
        val failing: suspend (String, List<cn.edu.sicnu.scnujw.core.ai.skill.AiSkill>) -> SkillId? = { _, _ -> error("boom") }
        val r1 = AiRouter.routeMessage("随便聊聊", all, null, enabled = true, classify = failing)
        assertEquals(SkillId.GENERAL, r1.id)
        val r2 = AiRouter.routeMessage("随便聊聊", all, null, enabled = false)
        assertEquals(SkillId.GENERAL, r2.id)
        val r3 = AiRouter.routeMessage("绩点多少", all, null, enabled = false)
        assertEquals(SkillId.GENERAL, r3.id)
    }

    @Test
    fun `工具名全局唯一，写工具没有执行器`() {
        val all = skills()
        val names = all.flatMap { s -> s.tools.map { it.name } }
        assertEquals(names.size, names.toSet().size)

        // 2.2.15：写工具的名单**从注册表现算**，不再在这里抄一份。
        // 抄一份的后果是这个断言会随着「有人加了写工具但没改测试」而失效，
        // 而它保护的恰恰是「写工具没有执行能力」这条权限边界。
        val writeNames = writeToolNames(all)
        assertEquals("写工具数量变了？如果是有意加的，这段注释可以更新", 8, writeNames.size)
        all.forEach { skill ->
            skill.tools.forEach { tool ->
                if (tool.name in writeNames) {
                    assertTrue("${tool.name} 必须是写工具", tool.write)
                    assertNull("${tool.name} 不该有执行器", tool.run)
                } else {
                    assertFalse("${tool.name} 不该被标成写工具", tool.write)
                    assertNotNull("${tool.name} 缺少执行器", tool.run)
                }
            }
        }
    }

    @Test
    fun `general 拿全部工具，专科技能只拿自己的`() {
        val all = skills()
        val general = all.first { it.id == SkillId.GENERAL }
        assertEquals(all.flatMap { it.tools }.distinctBy { it.name }.size, defsForSkill(general, all).size)
        val todo = all.first { it.id == SkillId.TODO }
        assertEquals(todo.tools.size, defsForSkill(todo, all).size)
    }

    @Test
    fun `写工具在技能包里没有执行能力`() {
        val all = skills()
        all.forEach { skill ->
            assertNull(skill.executorFor("add_course"))
            assertNull(skill.executorFor("delete_course"))
        }
        val courses = all.first { it.id == SkillId.COURSES }
        assertNotNull(courses.executorFor("list_courses"))
    }
}

/** 防打转：只认「连续」，不认「累计」。 */
class RepeatGuardTest {

    @Test
    fun `同名同参数连续 6 次才触发`() {
        val guard = AiRouter.RepeatGuard()
        repeat(5) { assertFalse(guard.record("list_courses", "{}")) }
        assertTrue(guard.record("list_courses", "{}"))
    }

    @Test
    fun `中间换了调用就重新计数`() {
        val guard = AiRouter.RepeatGuard()
        repeat(4) { guard.record("list_courses", "{}") }
        assertFalse(guard.record("list_todos", "{}"))
        // 换过之后从 1 重新数：再连续 5 次是新的一段，第 6 次才到上限
        repeat(5) { assertFalse(guard.record("list_courses", "{}")) }
        assertTrue(guard.record("list_courses", "{}"))
    }

    @Test
    fun `参数不同不算重复`() {
        val guard = AiRouter.RepeatGuard()
        repeat(10) { i -> assertFalse(guard.record("search_competitions", """{"q":$i}""")) }
    }
}

/**
 * 2.2.15：新增的三个技能。
 *
 * 它们各自补上一个「模型本来就没数据可答」的洞：
 *  - `exam`   —— `AiSources.exams` 写好了但从未被任何工具调用；
 *  - `notice` —— `QqChannelApi.notices` 没有入口；
 *  - `pickup` —— `LocalCodes` 只在取件码页被读，AI 完全看不到。
 */
class SkillRegistryTest {

    private fun skills() = SkillPacks.all(SkillPacks.Tools(null))

    @Test
    fun `注册表条目齐全，且 GENERAL 在最后`() {
        val all = skills()
        // 2.2.18 起多了一个 wallet（本机钱包快照）
        assertEquals(15, all.size)
        assertEquals(SkillId.GENERAL, all.last().id)
        assertEquals(all.size, all.map { it.id }.toSet().size)
    }

    @Test
    fun `新增的三个技能都是只读`() {
        val all = skills()
        listOf(
            SkillId.EXAM, SkillId.NOTICE, SkillId.PICKUP,
            SkillId.SCHOOL_TIMETABLE, SkillId.WALLET,
        ).forEach { id ->
            val skill = all.first { it.id == id }
            assertTrue("$id 应该有工具", skill.tools.isNotEmpty())
            skill.tools.forEach { tool ->
                assertFalse("$id 的工具 ${tool.name} 不该是写工具", tool.write)
                assertNotNull("${tool.name} 缺少执行器", tool.run)
            }
        }
    }

    @Test
    fun `考试不再落在学校信息里`() {
        val all = skills()
        val school = all.first { it.id == SkillId.SCHOOL }
        // 「考试安排」曾经是 SCHOOL 的关键词，但那个技能读不到考试 —— 是个陷阱
        assertFalse(
            "SCHOOL 不该再兜考试",
            school.keywords.any { it.containsMatchIn("考试安排是什么时候") },
        )
        val exam = all.first { it.id == SkillId.EXAM }
        assertTrue(exam.keywords.any { it.containsMatchIn("我什么时候考试") })
    }

    @Test
    fun `每个读工具都有动作说明`() {
        // 2.2.15 之前这是一张只有 9 个名字的硬编码表，频道工具永远显示「正在处理…」
        skills().forEach { skill ->
            skill.tools.forEach { tool ->
                val label = skill.activityOf(tool.name)
                assertNotNull("${tool.name} 没有动作说明", label)
                assertTrue("${tool.name} 的动作说明为空", !label.isNullOrBlank())
            }
        }
    }

    @Test
    fun `写工具名单只有一处来源`() {
        val all = skills()
        assertEquals(
            listOf(
                "add_course", "update_course", "delete_course",
                "add_todo", "complete_todo",
                "publish_channel_post", "comment_channel_post", "like_channel_post",
            ).toSet(),
            writeToolNames(all),
        )
    }
}
