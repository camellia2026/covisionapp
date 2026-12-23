package cn.edu.sicnu.scnujw.core.telemetry

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 「每天一次 + 版本变化再补一次」的判定；日期由调用方按 UTC 传入。 */
class StatsPolicyTest {

    @Test
    fun `同一天同版本不重复上报`() {
        assertFalse(StatsPolicy.shouldReportStats("2026-11-09", 20, "2026-11-09", 20))
    }

    @Test
    fun `跨天要上报`() {
        assertTrue(StatsPolicy.shouldReportStats("2026-11-08", 20, "2026-11-09", 20))
    }

    @Test
    fun `版本变化当天再补一次`() {
        assertTrue(StatsPolicy.shouldReportStats("2026-11-09", 19, "2026-11-09", 20))
    }

    @Test
    fun `从未上报过要上报`() {
        assertTrue(StatsPolicy.shouldReportStats(null, 0, "2026-11-09", 20))
    }
}
