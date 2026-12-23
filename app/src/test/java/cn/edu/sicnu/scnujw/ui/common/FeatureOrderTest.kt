package cn.edu.sicnu.scnujw.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 功能目录顺序 + 隐藏集合的纯校验（PAGE_LAYOUTS §1.4 / §9.3「FeatureOrder 隐藏」）。
 *
 * 重点覆盖两件事：
 *  - 旧版本只写过 `feature_order_v1`（没有隐藏键）时能正常读出，未知 route 丢弃、新 route 追加到末尾；
 *  - 隐藏键独立容错，只保留目录内 route，且不会让顺序本身损坏。
 *
 * load / save / reset 需要 SharedPreferences，归 Robolectric 或真机验证。
 */
class FeatureOrderTest {

    private val defaults = listOf("a", "b", "c", "d")

    @Test
    fun `空偏好回默认序与空隐藏集合`() {
        assertEquals(FeatureOrderState(defaults, emptySet()), FeatureOrder.sanitize(null, null, defaults))
        assertEquals(FeatureOrderState(defaults, emptySet()), FeatureOrder.sanitize("", "", defaults))
        assertEquals(FeatureOrderState(defaults, emptySet()), FeatureOrder.sanitize("  ", ",", defaults))
    }

    @Test
    fun `旧 feature_order_v1 只写顺序时未知丢弃 缺项追加末尾`() {
        val state = FeatureOrder.sanitize("c,a", null, defaults)
        assertEquals(listOf("c", "a", "b", "d"), state.order)
        // 长度恒等于当前默认序，旧偏好不会让入口消失
        assertEquals(defaults.size, state.order.size)
        assertEquals(defaults.toSet(), state.order.toSet())
        assertEquals(emptySet<String>(), state.hidden)
    }

    @Test
    fun `旧顺序里已下线的 route 被丢弃`() {
        val state = FeatureOrder.sanitize("removed,c,old", null, defaults)
        assertEquals(listOf("c", "a", "b", "d"), state.order)
    }

    @Test
    fun `重复 route 去重保首个`() {
        assertEquals(listOf("b", "a", "c", "d"), FeatureOrder.sanitize("b,a,b,a", null, defaults).order)
        assertEquals(listOf("d", "a", "b", "c"), FeatureOrder.sanitize("d,d,d", null, defaults).order)
    }

    @Test
    fun `隐藏集合只保留已知 route`() {
        val state = FeatureOrder.sanitize(null, "a,x,b", defaults)
        assertEquals(defaults, state.order)
        assertEquals(setOf("a", "b"), state.hidden)
        assertEquals(listOf("c", "d"), state.visible)
    }

    @Test
    fun `顺序与隐藏两键独立容错`() {
        val state = FeatureOrder.sanitize("d,b,z", "c,z", defaults)
        assertEquals(listOf("d", "b", "a", "c"), state.order)
        assertEquals(setOf("c"), state.hidden)
        assertEquals(listOf("d", "b", "a"), state.visible)
    }

    @Test
    fun `隐藏全部时 visible 为空但 order 仍完整`() {
        val state = FeatureOrder.sanitize(null, "a,b,c,d", defaults)
        assertEquals(defaults, state.order)
        assertEquals(defaults.toSet(), state.hidden)
        assertTrue(state.visible.isEmpty())
    }

    @Test
    fun `全未知的隐藏键等同于没有隐藏`() {
        val state = FeatureOrder.sanitize("b,a", "unknown,removed", defaults)
        assertEquals(listOf("b", "a", "c", "d"), state.order)
        assertEquals(emptySet<String>(), state.hidden)
    }

    @Test
    fun `隐藏项带空白时按 trim 处理`() {
        val state = FeatureOrder.sanitize(null, " a , , b ", defaults)
        assertEquals(setOf("a", "b"), state.hidden)
    }

    @Test
    fun `move 在界内重排 越界或同位返回原列表`() {
        val list = listOf("a", "b", "c")
        assertEquals(listOf("b", "c", "a"), list.move(0, 2))
        assertEquals(listOf("c", "a", "b"), list.move(2, 0))
        assertEquals(listOf("b", "a", "c"), list.move(1, 0))
        assertSame(list, list.move(1, 1))
        assertSame(list, list.move(-1, 0))
        assertSame(list, list.move(0, 3))
        assertSame(emptyList<String>(), emptyList<String>().move(0, 0))
    }
}
