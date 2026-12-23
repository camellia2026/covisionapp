package cn.edu.sicnu.scnujw.core.wsl.electricity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/**
 * 首页电费「昨日消费」= 昨日余额 − 今日余额。
 *
 * 只在今天已经读表、且本机有昨日读表日余额快照时成立；其它情况一律 null（UI 显示「—」）。
 */
class ElectricityYesterdaySpendTest {

    private val today = LocalDate.of(2026, 11, 17)

    @Test
    fun `今日读表后用昨日余额减今日余额`() {
        assertEquals("5.00", yesterdaySpend(today, "2026-11-17", "25.00", "30.00"))
    }

    @Test
    fun `余额相同显示零`() {
        assertEquals("0.00", yesterdaySpend(today, "2026-11-17", "30.00", "30.00"))
    }

    @Test
    fun `没有昨日余额不计算`() {
        assertNull(yesterdaySpend(today, "2026-11-17", "25.00", null))
        assertNull(yesterdaySpend(today, "2026-11-17", "25.00", " "))
    }

    @Test
    fun `今天还没读表不计算`() {
        assertNull(yesterdaySpend(today, "2026-11-16", "25.00", "30.00"))
        assertNull(yesterdaySpend(today, null, "25.00", "30.00"))
    }

    @Test
    fun `余额上涨按充值或异常处理`() {
        assertNull(yesterdaySpend(today, "2026-11-17", "80.00", "30.00"))
    }

    @Test
    fun `非法余额不计算`() {
        assertNull(yesterdaySpend(today, "2026-11-17", "abc", "30.00"))
        assertNull(yesterdaySpend(today, "2026-11-17", "25.00", "—"))
    }

    @Test
    fun `读表时间只取日期并校验形状`() {
        assertEquals("2026-11-17", readDateOf("2026-11-17 00:00:00"))
        assertNull(readDateOf(""))
        assertNull(readDateOf("2026/11/17"))
    }

    @Test
    fun `多块表取最新读表日`() {
        val meters = listOf(
            meter("2026-11-16 00:00:00"),
            meter("2026-11-17 00:00:00"),
            meter(""),
        )
        assertEquals("2026-11-17", latestReadDate(meters))
    }

    @Test
    fun `没有表返回空读表日`() {
        assertNull(latestReadDate(emptyList()))
    }

    private fun meter(readTime: String) = ElectricityMeter(
        id = 1,
        type = 1,
        typeName = "电表",
        address = "测试",
        balance = "0",
        readTime = readTime,
        totalPower = "0",
    )
}
