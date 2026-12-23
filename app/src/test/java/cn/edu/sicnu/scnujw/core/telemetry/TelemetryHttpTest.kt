package cn.edu.sicnu.scnujw.core.telemetry

import cn.edu.sicnu.scnujw.core.telemetry.TelemetryHttp.PostResult
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException

/**
 * 上报结果分类：哪些状态码值得下次再试，哪些明确拒绝应当丢弃。
 * 分类错了会导致坏事件永久占住队头，或把可恢复的断网当成永久失败。
 */
class TelemetryHttpTest {

    @Test
    fun `2xx 都算成功`() {
        assertEquals(PostResult.OK, TelemetryHttp.classify(200))
        assertEquals(PostResult.OK, TelemetryHttp.classify(204))
        assertEquals(PostResult.OK, TelemetryHttp.classify(299))
    }

    @Test
    fun `超时-过早-限流-5xx 走重试`() {
        listOf(408, 425, 429, 500, 502, 503, 599).forEach { code ->
            assertEquals("HTTP $code 应重试", PostResult.RETRY, TelemetryHttp.classify(code))
        }
    }

    @Test
    fun `明确拒绝的 4xx 与 3xx 直接丢弃`() {
        listOf(301, 400, 401, 403, 404, 409, 413, 422).forEach { code ->
            assertEquals("HTTP $code 应丢弃", PostResult.DROP, TelemetryHttp.classify(code))
        }
    }

    @Test
    fun `IOException 重试，其它异常丢弃`() {
        assertEquals(PostResult.RETRY, TelemetryHttp.classify(0, IOException("timeout")))
        assertEquals(PostResult.RETRY, TelemetryHttp.classify(0, SocketTimeoutException("timeout")))
        assertEquals(PostResult.RETRY, TelemetryHttp.classify(0, InterruptedIOException("cancel")))
        assertEquals(PostResult.DROP, TelemetryHttp.classify(0, IllegalArgumentException("bad url")))
        assertEquals(PostResult.DROP, TelemetryHttp.classify(0))
    }
}
