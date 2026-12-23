package cn.edu.sicnu.scnujw.core.update

import cn.edu.sicnu.scnujw.core.telemetry.DeviceSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 更新埋点字段白名单与数值边界：字段即隐私边界，耗时/状态码必须夹到合法区间，
 * 避免异常值把服务端列类型顶坏。
 */
class UpdateTelemetryPayloadTest {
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
    fun `更新埋点字段白名单`() {
        val json = UpdateTelemetry.buildPayload(
            device = device,
            event = "check_ok",
            targetVersion = "2.0",
            channel = "cloudbase",
            elapsedMs = 1_200L,
            eventId = "event-1",
        )
        assertEquals(
            setOf(
                "v", "deviceId", "appVersion", "versionCode", "sdk",
                "manufacturer", "model", "locale",
                "eventId", "event", "targetVersion", "fromVersionCode", "fromVersionName",
                "errorClass", "message", "channel", "elapsedMs", "httpStatus", "force",
            ),
            json.keys().asSequence().toSet(),
        )
        assertEquals("event-1", json.getString("eventId"))
        assertEquals(0, json.getInt("force"))
    }

    @Test
    fun `强制更新标记写成 1`() {
        val json = UpdateTelemetry.buildPayload(
            device = device,
            event = "update_available",
            force = true,
            eventId = "event-3",
        )
        assertEquals(1, json.getInt("force"))
    }

    @Test
    fun `耗时与状态码被夹到合法区间`() {
        val json = UpdateTelemetry.buildPayload(
            device = device,
            event = "download_fail",
            elapsedMs = -1L,
            httpStatus = 999,
            eventId = "event-2",
        )
        assertEquals(0L, json.getLong("elapsedMs"))
        assertEquals(599, json.getInt("httpStatus"))
    }
}
