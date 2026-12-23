package cn.edu.sicnu.scnujw.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 等待提示语（2.2.6）。
 *
 * 这一层出错不会崩，只会「说错话」—— 所以钉住三件事：
 * 门槛前不说话、门槛后一直有话说、整池文案本身没有重复与超长。
 */
class AiWaitingTest {

    @Test
    fun `不到 3 秒不说话`() {
        assertNull(AiWaiting.tipFor(0))
        assertNull(AiWaiting.tipFor(2_999))
        assertTrue(AiWaiting.tipFor(AiWaiting.THRESHOLD_MS) != null)
    }

    @Test
    fun `阈值之后每 7 秒换一条`() {
        val first = AiWaiting.tipFor(AiWaiting.THRESHOLD_MS)
        assertEquals(first, AiWaiting.tipFor(AiWaiting.THRESHOLD_MS + 6_999))
        val second = AiWaiting.tipFor(AiWaiting.THRESHOLD_MS + AiWaiting.ROTATE_MS)
        assertTrue("第二条必须与第一条不同", first != second)
    }

    @Test
    fun `跨完整一轮仍不越界，且回到第一条`() {
        val last = AiWaiting.THRESHOLD_MS + AiWaiting.ROTATE_MS * AiWaiting.TIPS.size
        assertEquals(AiWaiting.TIPS[0], AiWaiting.tipFor(last))
        // 比一轮更久也不许抛（负数取模在 Kotlin 里会得到负索引，这里必须没有它）
        (0 until 500).forEach { i ->
            val tip = AiWaiting.tipFor(AiWaiting.THRESHOLD_MS + i * 3_000L)
            assertTrue("第 $i 次取到 null", tip != null)
        }
    }

    @Test
    fun `文案池 30 到 50 条，无重复，每条不超过 40 字`() {
        val tips = AiWaiting.TIPS
        assertTrue("条数太少：${tips.size}", tips.size in 30..50)
        assertEquals("有重复文案", tips.size, tips.distinct().size)
        assertTrue("有超长文案", tips.all { it.length <= 40 })
        assertTrue("有空文案", tips.none { it.isBlank() })
    }
}
