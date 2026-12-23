package cn.edu.sicnu.scnujw.core.wsl.libic

import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.coroutineScope
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 限流闸门的行为验证：相邻通行证至少间隔 [INTERVAL_MS]。
 *
 * 真实客户端用 2.5s；单测缩到 40ms，断言只要求 ≥30ms，给计时与调度留抖动余量。
 */
class LibicRateGateTest {

    @Test
    fun `sequential slots keep the minimum interval`() = runBlocking {
        val gate = LibicRateGate(INTERVAL_MS)
        val at = mutableListOf<Long>()
        repeat(3) {
            gate.awaitSlot()
            at += System.currentTimeMillis()
        }
        assertTrue("第二次间隔过短: ${at[1] - at[0]}ms", at[1] - at[0] >= INTERVAL_MS - JITTER_MS)
        assertTrue("第三次间隔过短: ${at[2] - at[1]}ms", at[2] - at[1] >= INTERVAL_MS - JITTER_MS)
    }

    @Test
    fun `concurrent callers are serialized onto the same spacing`() = runBlocking {
        val gate = LibicRateGate(INTERVAL_MS)
        val at = java.util.Collections.synchronizedList(mutableListOf<Long>())
        coroutineScope {
            repeat(3) {
                launch {
                    gate.awaitSlot()
                    at += System.currentTimeMillis()
                }
            }
        }
        val sorted = at.sorted()
        assertTrue("并发调用没有被串行化", sorted.size == 3)
        assertTrue("并发间隔过短: ${sorted[1] - sorted[0]}ms", sorted[1] - sorted[0] >= INTERVAL_MS - JITTER_MS)
        assertTrue("并发间隔过短: ${sorted[2] - sorted[1]}ms", sorted[2] - sorted[1] >= INTERVAL_MS - JITTER_MS)
    }

    private companion object {
        const val INTERVAL_MS = 40L
        const val JITTER_MS = 12L
    }
}
