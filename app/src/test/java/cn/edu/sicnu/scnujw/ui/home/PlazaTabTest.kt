package cn.edu.sicnu.scnujw.ui.home

import cn.edu.sicnu.scnujw.ui.pickup.PickupBrand
import cn.edu.sicnu.scnujw.ui.pickup.PickupTab
import cn.edu.sicnu.scnujw.ui.pickup.pickupTabOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 生活广场顶栏 Tab（2.2.5 引入，2.2.6 由五项收为四项，2.2.8「发现」改名「推荐」）。
 *
 * 钉住两件事：顺序与默认页。两条都是用户明确指定的，改顺序就等于改产品。
 * 2.2.8 的变更：第三项的名字从「发现」改成「推荐」，位置与数量不变。
 */
class PlazaTabTest {

    @Test
    fun `四项顺序：校园生活在首位`() {
        val labels = PlazaTab.entries.map { it.label }
        // 2.2.6：五项收四项，生活服务与学校服务合成「校园生活」；
        // 2.2.8：第三项「发现」改名「推荐」，位置不动。
        assertEquals(listOf("校园生活", "AFP", "推荐", "川师微生活"), labels)
        assertEquals(4, PlazaTab.entries.size)
    }

    @Test
    fun `默认页是校园生活`() {
        assertEquals(PlazaTab.CAMPUS, PlazaTab.DEFAULT)
        assertEquals("校园生活", PlazaTab.DEFAULT.label)
        // 默认页必须是第一项：不然进广场先看到的是一个未知的位置。
        assertEquals(0, PlazaTab.entries.indexOf(PlazaTab.DEFAULT))
    }

    @Test
    fun `坏名字回落默认页，不抛`() {
        assertEquals(PlazaTab.CAMPUS, PlazaTab.of("NOPE"))
        assertEquals(PlazaTab.CAMPUS, PlazaTab.of(null))
        assertEquals(PlazaTab.WSL, PlazaTab.of("WSL"))
        assertEquals(PlazaTab.RECOMMEND, PlazaTab.of("RECOMMEND"))
        // 旧常量名（2.2.7 及以前叫 FEED）不再认，回默认页而不是抛
        assertEquals(PlazaTab.CAMPUS, PlazaTab.of("FEED"))
    }

    @Test
    fun `标签长度不超过五个字`() {
        // 自然宽算法按字数估宽；超过 5 个字在 360dp 手机上必须横滑
        assertTrue(PlazaTab.entries.all { it.label.length in 2..5 })
        assertEquals(5, PlazaTab.entries.maxOf { it.label.length })
    }
}

/**
 * 取件平台图标与品牌色（2.2.5）。
 *
 * 用枚举穷举：以后加第七家平台，忘了配图标这条就会红 —— 而不是在真机上看到一个空白砖。
 */
class PickupBrandTest {

    @Test
    fun `六个平台都有图标`() {
        val ids = PickupTab.entries.map { PickupBrand.iconOf(it) }
        assertEquals(PickupTab.entries.size, ids.size)
        assertTrue("图标 id 不能为 0", ids.all { it != 0 })
    }

    @Test
    fun `六个平台都有品牌色，且不是同一个`() {
        val colors = PickupTab.entries.map { PickupBrand.colorOf(it) }
        assertTrue(colors.all { it.alpha > 0f })
        // 至少要有 4 种不同的颜色，否则说明复制粘贴漏改了
        assertTrue(colors.distinct().size >= 4)
    }

    @Test
    fun `路由值回落`() {
        assertEquals(PickupTab.JD, pickupTabOf("jd"))
        assertEquals(PickupTab.TAOBAO, pickupTabOf("cainiao"))
        assertEquals(PickupTab.DOUYIN, pickupTabOf("douyin"))
        // 未知值返回 null，调用方据此回网格页而不是猜一家
        assertEquals(null, pickupTabOf("unknown"))
        assertNotEquals(PickupTab.JD, pickupTabOf("dewu"))
    }
}
