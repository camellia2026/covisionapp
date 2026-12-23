package cn.edu.sicnu.scnujw.core.telemetry

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 公共上报字段必须固定：服务端按列解析，多一个字段（尤其 firstSeenAt 这类已废弃字段）
 * 等于扩大隐私面；少一个字段会让老客户端的数据对不上。
 */
class DeviceSnapshotTest {
    private val snapshot = DeviceSnapshot(
        deviceId = "device-1",
        appVersion = "2.0",
        versionCode = 20,
        sdk = 34,
        manufacturer = "Xiaomi",
        model = "Mi 14",
        locale = "zh-CN",
    )

    @Test
    fun `公共字段白名单固定`() {
        assertEquals(
            setOf("v", "deviceId", "appVersion", "versionCode", "sdk", "manufacturer", "model", "locale"),
            snapshot.toJson().keys().asSequence().toSet(),
        )
    }

    @Test
    fun `写入时保留业务字段并截断机型`() {
        val json = JSONObject().put("event", "check_ok")
        snapshot.copy(
            manufacturer = "m".repeat(40),
            model = "d".repeat(60),
        ).writeTo(json)

        assertEquals("check_ok", json.getString("event"))
        assertEquals(32, json.getString("manufacturer").length)
        assertEquals(48, json.getString("model").length)
        assertEquals(DeviceEnvelope.SCHEMA, json.getInt("v"))
    }
}
