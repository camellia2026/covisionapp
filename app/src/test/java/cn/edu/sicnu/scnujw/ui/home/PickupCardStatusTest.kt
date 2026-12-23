package cn.edu.sicnu.scnujw.ui.home

import cn.edu.sicnu.scnujw.core.pickup.PickupStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 取件卡卡头三态（UI_DESIGN §5.1：子文案 ≤20 字、最多 1 行）。
 *
 * 快照由取件页写穿：首页只负责把「未登录 / 无件 / 待取件数」转成副文案，
 * 并按「有件先看件、无件去缺登录的源」挑点击页签；京东与淘宝不合并计数。
 */
class PickupCardStatusTest {

    @Test
    fun `没有快照时提示去登录`() {
        val status = PickupStatus()
        assertEquals("去登录", pickupSummary(status))
        assertTrue(pickupOpensJd(status))
    }

    @Test
    fun `登录过但没有待取件`() {
        val status = PickupStatus(jdLoggedIn = true, jdPending = 0, cainiaoReady = true, cainiaoPending = 0)
        assertEquals("暂无取件", pickupSummary(status))
    }

    @Test
    fun `两个源分开展示不合并`() {
        val status = PickupStatus(jdLoggedIn = true, jdPending = 2, cainiaoReady = true, cainiaoPending = 1)
        assertEquals("京东 2，淘宝 1", pickupSummary(status))
        assertTrue(pickupOpensJd(status))
    }

    @Test
    fun `只有一个源有待取件`() {
        val jdOnly = PickupStatus(jdLoggedIn = true, jdPending = 2, cainiaoReady = true, cainiaoPending = 0)
        assertEquals("待取件 2", pickupSummary(jdOnly))

        val cainiaoOnly = PickupStatus(jdLoggedIn = false, cainiaoReady = true, cainiaoPending = 1)
        assertEquals("待取件 1", pickupSummary(cainiaoOnly))
        assertFalse(pickupOpensJd(cainiaoOnly))
    }

    @Test
    fun `点击先去看得见件的一边`() {
        val status = PickupStatus(jdLoggedIn = true, jdPending = 2, cainiaoReady = false)
        assertTrue(pickupOpensJd(status))
        // 卡头只切应用内页签，不再调用外部 App 拉起。
        assertEquals("jd", pickupHeadTarget(status).tabId())
    }

    @Test
    fun `都无件时去缺登录的源`() {
        val cainiaoMissing = PickupStatus(jdLoggedIn = true, jdPending = 0, cainiaoReady = false)
        assertFalse(pickupOpensJd(cainiaoMissing))

        val jdMissing = PickupStatus(jdLoggedIn = false, cainiaoReady = true, cainiaoPending = 0)
        assertTrue(pickupOpensJd(jdMissing))
        assertEquals("jd", pickupHeadTarget(jdMissing).tabId())

        val cainiao = PickupStatus(jdLoggedIn = true, cainiaoReady = false, cainiaoPending = 1)
        assertEquals("cainiao", pickupHeadTarget(cainiao).tabId())
    }
}
