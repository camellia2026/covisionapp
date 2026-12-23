package cn.edu.sicnu.scnujw.core.pickup

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 取件状态快照：进程内、只由取件页写入，首页只读。
 *
 * 京东与菜鸟各存一份登录态与件数，不合并成总数；退出京东登录只清京东两项。
 * 本类只测纯内存行为，不涉及 WebView / 网络 / 落盘。
 */
class PickupStatusRepositoryTest {

    @Before
    fun setUp() {
        PickupStatusRepository.clearAll()
    }

    @After
    fun tearDown() {
        PickupStatusRepository.clearAll()
    }

    @Test
    fun `初始快照没有数据`() {
        val status = PickupStatusRepository.snapshot()
        assertNull(status.jdLoggedIn)
        assertNull(status.jdPending)
        assertNull(status.cainiaoReady)
        assertNull(status.cainiaoPending)
        assertEquals(0L, status.fetchedAt)
    }

    @Test
    fun `记录京东登录态与待取件数`() {
        PickupStatusRepository.recordJd(loggedIn = true, pending = 2)
        val status = PickupStatusRepository.snapshot()
        assertEquals(true, status.jdLoggedIn)
        assertEquals(2, status.jdPending)
        assertNull(status.cainiaoReady)
        assertNull(status.cainiaoPending)
        assertTrue(status.fetchedAt > 0L)
    }

    @Test
    fun `重复记录覆盖旧值`() {
        PickupStatusRepository.recordJd(loggedIn = true, pending = 2)
        PickupStatusRepository.recordJd(loggedIn = true, pending = 5)
        assertEquals(5, PickupStatusRepository.snapshot().jdPending)

        PickupStatusRepository.recordCainiao(ready = true, pending = 1)
        PickupStatusRepository.recordCainiao(ready = true, pending = 0)
        assertEquals(0, PickupStatusRepository.snapshot().cainiaoPending)
    }

    @Test
    fun `未登录时计数清空`() {
        PickupStatusRepository.recordJd(loggedIn = true, pending = 2)
        PickupStatusRepository.recordJd(loggedIn = false, pending = null)
        val jd = PickupStatusRepository.snapshot()
        assertEquals(false, jd.jdLoggedIn)
        assertNull(jd.jdPending)

        PickupStatusRepository.recordCainiao(ready = true, pending = 3)
        PickupStatusRepository.recordCainiao(ready = false, pending = null)
        val cainiao = PickupStatusRepository.snapshot()
        assertEquals(false, cainiao.cainiaoReady)
        assertNull(cainiao.cainiaoPending)
    }

    @Test
    fun `两个源分开保存不合并`() {
        PickupStatusRepository.recordJd(loggedIn = true, pending = 2)
        PickupStatusRepository.recordCainiao(ready = true, pending = 1)
        val status = PickupStatusRepository.snapshot()
        assertEquals(2, status.jdPending)
        assertEquals(1, status.cainiaoPending)
    }

    @Test
    fun `清京东不影响菜鸟`() {
        PickupStatusRepository.recordJd(loggedIn = true, pending = 2)
        PickupStatusRepository.recordCainiao(ready = true, pending = 1)

        PickupStatusRepository.clearJd()
        val status = PickupStatusRepository.snapshot()
        assertNull(status.jdLoggedIn)
        assertNull(status.jdPending)
        assertEquals(true, status.cainiaoReady)
        assertEquals(1, status.cainiaoPending)
    }

    @Test
    fun `clearAll 清空两个源`() {
        PickupStatusRepository.recordJd(loggedIn = true, pending = 2)
        PickupStatusRepository.recordCainiao(ready = true, pending = 1)

        PickupStatusRepository.clearAll()
        assertEquals(PickupStatus(), PickupStatusRepository.snapshot())
        assertEquals(PickupStatus(), PickupStatusRepository.status.value)
    }
}
