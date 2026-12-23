package cn.edu.sicnu.scnujw.core.diag

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 诊断上报的本地防连点：60 秒窗口边界，以及时钟回拨不能把入口永久卡住。 */
class DiagReportCooldownTest {

    @Test
    fun `从未发送不冷却`() {
        assertFalse(DiagReport.isCoolingDown(0L, 1_700_000_000_000L))
    }

    @Test
    fun `60 秒内冷却`() {
        val last = 1_700_000_000_000L
        assertTrue(DiagReport.isCoolingDown(last, last + 1L))
        assertTrue(DiagReport.isCoolingDown(last, last + 59_999L))
    }

    @Test
    fun `满 60 秒放行`() {
        val last = 1_700_000_000_000L
        assertFalse(DiagReport.isCoolingDown(last, last + 60_000L))
        assertFalse(DiagReport.isCoolingDown(last, last + 120_000L))
    }

    @Test
    fun `时钟回拨不永久阻塞`() {
        assertFalse(DiagReport.isCoolingDown(2_000_000L, 1_000_000L, 60_000L))
    }
}
