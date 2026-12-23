package cn.edu.sicnu.scnujw.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 首页快捷卡的状态与顺序纯逻辑（PAGE_LAYOUTS §3.1 / §8.1 / §9.3「首页卡片状态机」）。
 *
 * [HomeQuickCardState] 从 private 放宽到 internal 只为测试可见，行为未改：
 *  - `Loading / LoggedOut / NotBound / Error` 没有数据，只有 `Data` 能取出值；
 *  - 卡片顺序来自 HomeCardPrefs 的 route，需要把 `wsl/electricity` 别名归一成首页公共 id
 *    （`electricity`），未知项丢弃、同一种卡去重、空顺序回默认五张。
 *  - 2.2.2 起图书馆卡不再进首页（整族收进「图书馆服务」子页），`libic` / `library`
 *    一并降级成未知项 —— 旧偏好里残留的这两个值必须被丢掉而不是复活那张卡。
 *
 * 各卡的 load 函数要 Context / 网络 / ShowerRuntime，归真机或集成验证。
 */
class HomeQuickCardsTest {

    private val defaultIds =
        listOf("shower", "pickup", "vcard", "electricity", "water")

    @Test
    fun `空顺序或全未知时回默认五张`() {
        assertEquals(defaultIds, normalizeOrder(emptyList()))
        assertEquals(defaultIds, normalizeOrder(listOf("unknown", " ", "")))
        assertEquals(defaultIds, normalizeOrder(listOf("profile", "home")))
    }

    @Test
    fun `HomeCardPrefs 的别名归一成首页公共 id`() {
        // 2.2.2：图书馆不再是首页卡片，这两个旧 id 现在是未知项 → 整份顺序回默认五张
        assertEquals(defaultIds, normalizeOrder(listOf("libic")))
        assertEquals(defaultIds, normalizeOrder(listOf("library")))
        assertEquals(listOf("electricity"), normalizeOrder(listOf("wsl/electricity")))
        assertEquals(listOf("electricity"), normalizeOrder(listOf("electricity")))
        assertEquals(listOf("shower"), normalizeOrder(listOf("Shower")))
        assertEquals(listOf("pickup"), normalizeOrder(listOf("pickup")))
        assertEquals(listOf("pickup"), normalizeOrder(listOf(" PICKUP ")))
        assertEquals(listOf("vcard"), normalizeOrder(listOf("vcard")))
        assertEquals(listOf("vcard"), normalizeOrder(listOf("VCARD")))
    }

    @Test
    fun `同一种卡去重保留首个`() {
        // libic / library 都已不是卡片：只剩未知项 → 回默认五张
        assertEquals(defaultIds, normalizeOrder(listOf("libic", "library")))
        assertEquals(
            listOf("electricity"),
            normalizeOrder(listOf("wsl/electricity", "electricity", "ELECTRICITY")),
        )
        assertEquals(
            listOf("shower"),
            normalizeOrder(listOf("shower", "shower", "libic")),
        )
        assertEquals(listOf("pickup"), normalizeOrder(listOf("pickup", "PICKUP")))
        assertEquals(listOf("vcard"), normalizeOrder(listOf("vcard", "VCARD")))
    }

    @Test
    fun `顺序即渲染顺序 未知项不打断`() {
        assertEquals(
            listOf("electricity", "pickup", "shower"),
            normalizeOrder(listOf("electricity", "nope", "pickup", "libic", "shower")),
        )
    }

    @Test
    fun `归一化是幂等的`() {
        val raw = listOf("-vcard", "wsl/electricity", "unknown", "shower")
        // 注意：显隐由 HomeCardPrefs 的 hidden 集合负责，这里 `-vcard` 不是合法卡片 id，按未知项丢弃
        val once = normalizeOrder(raw)
        assertEquals(listOf("electricity", "shower"), once)
        assertEquals(once, normalizeOrder(once))
    }

    @Test
    fun `Data 状态能取出值 其余状态没有数据`() {
        val data = HomeQuickCardState.Data(value = "42", fetchedAt = 7L, stale = true)
        assertSame(data, data.dataState)
        assertNull(HomeQuickCardState.Loading.dataState)
        assertNull(HomeQuickCardState.LoggedOut.dataState)
        assertNull(HomeQuickCardState.NotBound.dataState)
        assertNull(HomeQuickCardState.Error("boom").dataState)
    }

    @Test
    fun `Data 的默认值表示刚取到的全新数据`() {
        val data = HomeQuickCardState.Data(value = 1)
        assertEquals(0L, data.fetchedAt)
        assertFalse(data.stale)
        assertNull(data.notice)
        assertTrue(data.dataState is HomeQuickCardState.Data<*>)
    }

    /* ─────────── 五卡独立拖拽：落位判定（PAGE_LAYOUTS §3.1） ─────────── */

    /** 五张卡的实测高度：取件码是长卡，其余是 64dp 行卡；间距 12dp。 */
    private val cardHeights = mapOf(
        "shower" to 64f,
        "pickup" to 156f,
        "vcard" to 64f,
        "electricity" to 64f,
        "water" to 64f,
    )
    private val gap = 12f

    private fun targetOf(order: List<String>, from: Int, dy: Float): Int =
        dragTargetIndex(order, from, dy, gap) { cardHeights.getValue(it) }

    @Test
    fun `拖过相邻卡的中心才换位 否则回原位`() {
        val order = listOf("shower", "pickup", "vcard", "electricity", "water")
        // 热水 64、取件 156：中心距 = 32 + 12 + 78 = 122，过半（61）才落到取件卡。
        assertEquals(0, targetOf(order, from = 0, dy = 40f))
        assertEquals(1, targetOf(order, from = 0, dy = 100f))
        // 向上同理：首页第一张没有上一张，往上拖保持 0。
        assertEquals(0, targetOf(order, from = 0, dy = -200f))
    }

    @Test
    fun `长卡与短卡相邻时按各自高度累加`() {
        val order = listOf("shower", "pickup", "vcard")
        // 从取件卡（156）往上到热水卡（64）：中心距 = 78 + 12 + 32 = 122。
        assertEquals(1, targetOf(order, from = 1, dy = -40f))
        assertEquals(0, targetOf(order, from = 1, dy = -140f))
        // 从取件卡往下到一卡通：中心距 = 78 + 12 + 32 = 122，拖 140 落到下一张。
        assertEquals(2, targetOf(order, from = 1, dy = 140f))
    }

    @Test
    fun `拖得很远时钳到首尾`() {
        val order = listOf("shower", "pickup", "vcard", "electricity", "water")
        assertEquals(4, targetOf(order, from = 0, dy = 10_000f))
        assertEquals(0, targetOf(order, from = 4, dy = -10_000f))
    }

    @Test
    fun `越界 from 原样返回 空顺序不崩`() {
        assertEquals(0, dragTargetIndex(emptyList(), 0, 100f, gap) { 64f })
        assertEquals(3, dragTargetIndex(listOf("a", "b"), 3, 100f, gap) { 64f })
    }
}
