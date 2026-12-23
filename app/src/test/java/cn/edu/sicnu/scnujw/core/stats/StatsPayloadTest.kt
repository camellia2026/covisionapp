package cn.edu.sicnu.scnujw.core.stats

import cn.edu.sicnu.scnujw.core.telemetry.DeviceSnapshot
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * 统计上报体字段白名单：只允许 4 位年级前缀 + 匿名标识 + 公共设备字段。
 * 特别不能出现 firstSeenAt（服务端已改用接收时间）或任何完整学号。
 */
class StatsPayloadTest {
    private val device = DeviceSnapshot(
        deviceId = "device-1",
        appVersion = "2.0",
        versionCode = 20,
        sdk = 34,
        manufacturer = "Xiaomi",
        model = "Mi 14",
        locale = "zh-CN",
    )

    @Test
    fun `统计上报体字段白名单`() {
        val json = JSONObject(StatsReporter.buildPayload("2025", "acct-ref", device))
        assertEquals(
            setOf(
                "v", "deviceId", "appVersion", "versionCode", "sdk",
                "manufacturer", "model", "locale",
                "prefix4", "accountRef",
            ),
            json.keys().asSequence().toSet(),
        )
        assertEquals("2025", json.getString("prefix4"))
        assertFalse(json.has("firstSeenAt"))
        assertFalse(json.has("studentCode"))
    }
}
