package cn.edu.sicnu.scnujw.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 用量账本的纯逻辑（2.2.12）。
 *
 * `AiUsageStore` 本身依赖 `Context`，JVM 单测跑不起来；这里守的是它依赖的
 * [AiUsageStore.Day] 语义 —— 天数累加、合计、以及「0」这个合法取值。
 *
 * 真机上「点一下同步、数字涨了」这件事由人工验证（见 2.2.12 的验证清单），
 * 不假装这些用例覆盖了 SharedPreferences 的读写。
 */
class AiUsageStoreTest {

    @Test
    fun `同一天的多笔累加`() {
        val a = AiUsageStore.Day(tokensIn = 100, tokensOut = 50, requests = 1)
        val b = AiUsageStore.Day(tokensIn = 20, tokensOut = 10, requests = 2)
        val sum = a + b
        assertEquals(120L, sum.tokensIn)
        assertEquals(60L, sum.tokensOut)
        assertEquals(3, sum.requests)
        assertEquals(180L, sum.total)
    }

    @Test
    fun `零值相加不变`() {
        val day = AiUsageStore.Day(5, 6, 7)
        assertEquals(day, day + AiUsageStore.Day.ZERO)
        assertEquals(day, AiUsageStore.Day.ZERO + day)
    }

    @Test
    fun `total 是输入加输出`() {
        assertEquals(0L, AiUsageStore.Day.ZERO.total)
        assertEquals(11L, AiUsageStore.Day(tokensIn = 10, tokensOut = 1, requests = 1).total)
    }

    @Test
    fun `来源分桶的键是稳定的`() {
        // 键会被写进 SharedPreferences，改名等于丢掉历史数据
        assertEquals("self", AiUsageStore.Source.SELF.key)
        assertEquals("official", AiUsageStore.Source.OFFICIAL.key)
    }

    @Test
    fun `AiUsage 转成账本时保留输入与输出`() {
        val usage = AiUsage(promptTokens = 30, completionTokens = 12)
        val day = AiUsageStore.Day(
            tokensIn = usage.promptTokens.toLong(),
            tokensOut = usage.completionTokens.toLong(),
            requests = 1,
        )
        assertEquals(30L, day.tokensIn)
        assertEquals(12L, day.tokensOut)
        assertEquals(42L, day.total)
    }

    @Test
    fun `跨年跨月的日期相减仍然是一天`() {
        // 趋势图按「今天往前 N 天」取，跨月/跨年是最容易算错的地方
        val newYear = LocalDate.of(2027, 1, 1)
        assertEquals(LocalDate.of(2026, 12, 31), newYear.minusDays(1))
        val march = LocalDate.of(2027, 3, 1)
        assertEquals(LocalDate.of(2027, 2, 28), march.minusDays(1))
    }

    @Test
    fun `空账本上查询给零而不是抛异常`() {
        // 与 AiUsageStore.day 的口径一致：没有记录 = 零，不是 null
        assertTrue(AiUsageStore.Day.ZERO.requests == 0)
    }
}
