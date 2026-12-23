package cn.edu.sicnu.scnujw.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 底栏中间槽的纯校验（PAGE_LAYOUTS §1.4 / §9.3「TabPrefs 回退」）。
 *
 * 2.1.0：底栏从「课表/成绩/考试/图书馆/微生活/全部功能」改成「培养计划/竞赛指南/AI 助手」。
 * 2.1.9：**不再限定 5 槽** —— 中间槽 1–4 个，用户删到只剩 1 个就是 1 个，不再补满。
 *
 * 这里同时钉住两条容易后悔的口径：
 *  - 2.0.x 存下的 `schedule,scores,exams` 全是未知项，必须回落到当前默认序，不留空槽；
 *  - 结果个数**只能**落在 MIN..MAX 之间，且每一项都在目录内。
 */
class TabPrefsTest {

    private val defaults = listOf("plan", "competitions", "ai")

    @Test
    fun `目录与默认序符合当前约定`() {
        // 2.2.5：plaza 进目录但仍不在默认序里
        assertEquals(listOf("plan", "competitions", "ai", "plaza"), TabPrefs.catalog)
        assertEquals(defaults, TabPrefs.defaultsFor(false))
        assertEquals(defaults, TabPrefs.defaultsFor(true))
        assertEquals("plan", TabPrefs.byRoute("plan")?.route)
        assertEquals("培养计划", TabPrefs.byRoute("plan")?.label)
        assertEquals("竞赛指南", TabPrefs.byRoute("competitions")?.label)
        assertEquals("AI 助手", TabPrefs.byRoute("ai")?.label)
        assertEquals("生活广场", TabPrefs.byRoute("plaza")?.label)
        assertNull(TabPrefs.byRoute("profile"))
        assertNull(TabPrefs.byRoute("schedule"))
    }

    @Test
    fun `AI 助手用自绘的四角星图标，不再是机器人头`() {
        assertSame(AiIcons.Sparkles, TabPrefs.byRoute("ai")?.icon)
    }

    @Test
    fun `旧偏好里只有新目录项才被保留`() {
        assertEquals(defaults, TabPrefs.sanitize("schedule,scores,exams", false))
        assertEquals(
            listOf("ai", "plan", "competitions"),
            TabPrefs.sanitize("ai,plan,competitions", false),
        )
        // 2.1.9：不再补满 —— 未知项丢掉后剩下几个就是几个
        assertEquals(
            listOf("competitions", "plan"),
            TabPrefs.sanitize("competitions,schedule,plan", false),
        )
    }

    @Test
    fun `null 空串空白串都回默认序`() {
        assertEquals(defaults, TabPrefs.sanitize(null, false))
        assertEquals(defaults, TabPrefs.sanitize("", false))
        assertEquals(defaults, TabPrefs.sanitize("   ", false))
        assertEquals(defaults, TabPrefs.sanitize(",,,", false))
    }

    @Test
    fun `未知 route 丢弃后若一项不剩则回默认序`() {
        // profile / home 是底栏两端固定槽，不属于中间槽目录
        assertEquals(defaults, TabPrefs.sanitize("profile,home,unknown", false))
        // 只丢掉一部分时保留用户给的那部分，不补默认
        assertEquals(listOf("ai"), TabPrefs.sanitize("ai,profile", false))
    }

    @Test
    fun `重复 route 去重保首个`() {
        assertEquals(listOf("ai", "plan"), TabPrefs.sanitize("ai,ai,plan", false))
        assertEquals(
            listOf("competitions", "ai", "plan"),
            TabPrefs.sanitize("competitions,competitions,ai, plan", false),
        )
    }

    @Test
    fun `只要 1 项就只保留 1 项，不再补满`() {
        assertEquals(listOf("plan"), TabPrefs.sanitize("plan", false))
        assertEquals(listOf("ai"), TabPrefs.sanitize("ai", false))
        assertEquals(1, TabPrefs.sanitize("competitions", false).size)
    }

    @Test
    fun `超过上限按当前顺序截断`() {
        // 线上目录只有 3 项、上限 4：重复项在去重阶段就没了，结果仍是完整目录序。
        // 「截到 4 个」这条分支由 toggleIn 的测试覆盖（需要更长的目录）。
        val long = "plan,competitions,ai,plan"
        assertEquals(defaults, TabPrefs.sanitize(long, false))
    }

    @Test
    fun `toggle 未选则追加，已选则移除`() {
        val base = listOf("plan")
        assertEquals(listOf("plan", "ai"), TabPrefs.toggle(base, "ai"))
        assertEquals(listOf("ai"), TabPrefs.toggle(listOf("plan", "ai"), "plan"))
    }

    @Test
    fun `toggle 到上限不再追加，到下限不再移除`() {
        // 线上目录只有 3 项、上限 4，用 [toggleIn] 造一个 5 项目录来覆盖「已满」分支。
        val catalog = listOf("plan", "competitions", "ai", "extra", "more")
        val full = catalog.take(TabPrefs.MAX_SLOTS)
        assertEquals(TabPrefs.MAX_SLOTS, full.size)
        // 已满：新项不进来，原列表原样返回（调用方据此提示「最多 4 个」）
        assertSame(full, TabPrefs.toggleIn(full, "more", catalog))
        // 已满但点的是已在列表里的项：正常移除
        assertEquals(
            full.filterNot { it == "ai" },
            TabPrefs.toggleIn(full, "ai", catalog),
        )
        // 只剩 1 项时不允许移除（返回原列表实例，调用方据此提示「至少保留 1 个」）
        val single = listOf("ai")
        assertSame(single, TabPrefs.toggleIn(single, "ai", catalog))
    }

    @Test
    fun `toggle 忽略目录外的 route`() {
        val base = listOf("plan")
        assertSame(base, TabPrefs.toggle(base, "profile"))
        assertSame(base, TabPrefs.toggle(base, ""))
    }

    @Test
    fun `目录不按账号类型过滤`() {
        assertEquals(TabPrefs.catalog, TabPrefs.catalogFor(true).map { it.route })
        assertEquals(TabPrefs.catalog, TabPrefs.catalogFor(false).map { it.route })
    }

    @Test
    fun `任何损坏偏好都落在合法个数区间且全在目录内`() {
        val raws = listOf(
            null, "", " ", ",", ",,", " ai ", "unknown", "plan,,competitions",
            "ai,ai,plan,competitions", "-plan", "PLAN", "schedule,scores,exams",
            "plan,competitions,ai,plan,competitions",
        )
        for (raw in raws) {
            for (isGraduate in listOf(false, true)) {
                val got = TabPrefs.sanitize(raw, isGraduate)
                val allowed = TabPrefs.catalogFor(isGraduate).map { it.route }.toSet()
                val where = "raw=$raw isGraduate=$isGraduate got=$got"
                assertTrue(where, got.size in TabPrefs.MIN_SLOTS..TabPrefs.MAX_SLOTS)
                assertEquals(where, got.distinct(), got)
                assertTrue(where, allowed.containsAll(got))
            }
        }
    }
}
