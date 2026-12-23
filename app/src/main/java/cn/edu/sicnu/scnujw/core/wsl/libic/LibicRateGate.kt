package cn.edu.sicnu.scnujw.core.wsl.libic

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 请求限流闸门：保证相邻两次调用 [awaitSlot] 的**起始**时间间隔 ≥ [minIntervalMs]。
 *
 * libic 服务端对连续请求回 `code=1 请求频繁,请稍后重试`，实测间隔 ≥2.5s 稳定
 * （API.md §2.2.1）。客户端把登录、读、写全部串到同一道闸门上，页面不需要自己 sleep。
 *
 * 只把「拿到通行证」的时刻计入 lastAt，网络耗时不计——服务端数的是请求频率，不是完成频率。
 * 持锁期间只做 delay，不占着锁做 IO：并发调用会排队等待，但不会串行化整个响应处理。
 */
internal class LibicRateGate(private val minIntervalMs: Long) {
    private val mutex = Mutex()
    private var lastSlotAtMs = 0L

    suspend fun awaitSlot() {
        mutex.withLock {
            val wait = minIntervalMs - (System.currentTimeMillis() - lastSlotAtMs)
            if (wait > 0) delay(wait)
            lastSlotAtMs = System.currentTimeMillis()
        }
    }
}
