package cn.edu.sicnu.scnujw.ui.pickup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 快递取件的平台表与路由解码（2.2.2）。
 *
 * 这张表决定了「一进来默认哪一家」「旧链接还认不认」「点进去有没有取件码那一半」。
 * 三件事都不能靠肉眼看 UI 验，所以在纯逻辑这一层锁住。
 */
class PickupPlatformTest {

    @Test
    fun `六家都在表里，且 routeValue 互不相同`() {
        assertEquals(6, PickupTab.entries.size)
        assertEquals(PickupTab.entries.size, PickupTab.entries.map { it.routeValue }.toSet().size)
        assertEquals(PickupTab.entries.size, PickupTab.entries.map { it.label }.toSet().size)
    }

    @Test
    fun `只有能在应用内渲染或本地出码的平台才有取件码页`() {
        assertTrue(PickupTab.JD.hasCode)
        assertTrue(PickupTab.TAOBAO.hasCode)
        assertTrue(PickupTab.SF.hasCode)
        // 三家只跳 App 的没有取件码页：JUMP 类不该有条码/列表那一半
        listOf(PickupTab.PDD, PickupTab.DOUYIN, PickupTab.DEWU).forEach {
            assertFalse("${it.label} 不该有取件码页", it.hasCode)
            assertEquals(PickupKind.JUMP, it.kind)
        }
    }

    @Test
    fun `旧的 cainiao 路由仍指向淘宝`() {
        assertEquals(PickupTab.TAOBAO, pickupTabOf("cainiao"))
        assertEquals(PickupTab.TAOBAO, pickupTabOf("CAINIAO"))
        assertEquals(PickupTab.TAOBAO, pickupTabOf(" taobao "))
    }

    @Test
    fun `平台路由大小写不敏感`() {
        assertEquals(PickupTab.JD, pickupTabOf("jd"))
        assertEquals(PickupTab.JD, pickupTabOf("JD"))
        assertEquals(PickupTab.DOUYIN, pickupTabOf("douyin"))
        assertEquals(PickupTab.DEWU, pickupTabOf("dewu"))
    }

    @Test
    fun `未知与缺省返回 null —— 由调用方去网格，而不是偷偷默认京东`() {
        assertNull(pickupTabOf(null))
        assertNull(pickupTabOf(""))
        assertNull(pickupTabOf("   "))
        assertNull(pickupTabOf("unknown"))
    }

    @Test
    fun `页签顺序与默认值：身份码在前且默认`() {
        // 2.2.6：界面顺序直接来自 entries，改声明顺序就是改界面。
        assertEquals(listOf("身份码", "取件码"), PickupPane.entries.map { it.label })
        assertEquals(PickupPane.IDENTITY, PickupPane.DEFAULT)
        // routeValue 一字未动：旧链接 pickup⁄x?tab=code 仍然有效。
        assertEquals("identity", PickupPane.IDENTITY.routeValue)
        assertEquals("code", PickupPane.CODE.routeValue)
    }

    @Test
    fun `页签参数只认 code 与 identity，其余由调用方回落默认`() {
        assertEquals(PickupPane.CODE, pickupPaneOf("code"))
        assertEquals(PickupPane.IDENTITY, pickupPaneOf("IDENTITY"))
        assertNull(pickupPaneOf(null))
        assertNull(pickupPaneOf(""))
        assertNull(pickupPaneOf("bogus"))
    }
}
