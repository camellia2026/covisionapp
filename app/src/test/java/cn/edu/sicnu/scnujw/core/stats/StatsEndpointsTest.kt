package cn.edu.sicnu.scnujw.core.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `STATS_ENDPOINT` 解析：逗号列表、只留 https、截到 base、去重、诊断只走 Azure。
 * 解析错了会让所有上报打到错误路径，或把 http 明文地址发出去。
 */
class StatsEndpointsTest {

    @Test
    fun `解析逗号列表并保持首次出现顺序`() {
        val raw = " https://a/v1/stats ,http://b/v1/stats,https://c:8443/v1/stats,https://a/v1/stats,https://only-host/ "
        assertEquals(
            listOf("https://a", "https://c:8443", "https://only-host"),
            StatsEndpoints.parseBases(raw),
        )
    }

    @Test
    fun `空配置与非法条目返回空列表`() {
        assertTrue(StatsEndpoints.parseBases("").isEmpty())
        assertTrue(StatsEndpoints.parseBases("   ").isEmpty())
        assertTrue(StatsEndpoints.parseBases("http://a/v1/stats").isEmpty())
        assertTrue(StatsEndpoints.parseBases("https://").isEmpty())
    }

    @Test
    fun `按用途拼出具体路径`() {
        val raw = "https://x.tcloudbaseapp.com/v1/stats,https://y.azure.com:8443/v1/stats"
        assertEquals(
            listOf("https://x.tcloudbaseapp.com/v1/stats", "https://y.azure.com:8443/v1/stats"),
            StatsEndpoints.statsFrom(raw),
        )
        assertEquals(
            listOf(
                "https://x.tcloudbaseapp.com/v1/update-event",
                "https://y.azure.com:8443/v1/update-event",
            ),
            StatsEndpoints.updateEventsFrom(raw),
        )
        assertEquals(
            listOf("https://y.azure.com:8443/v1/report"),
            StatsEndpoints.reportFrom(raw),
        )
    }

    @Test
    fun `诊断上报只保留 Azure 直连`() {
        assertEquals(
            listOf("https://Y.AZURE.com/v1/report"),
            StatsEndpoints.reportFrom("https://relay.tcloudbase.com/v1/stats,https://Y.AZURE.com/v1/stats"),
        )
    }
}
