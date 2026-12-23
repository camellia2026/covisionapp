package cn.edu.sicnu.scnujw.core.zhuli

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 住理纯函数：签名、设备类型、二维码解析、联网方式。
 *
 * 签名向量由官方算法（排序 → JSON 引号 → 去引号空格 → `&key=` → MD5 大写）独立算出，
 * 不与实现共用同一段代码。
 */
class ZhuliCoreTest {

    @Test
    fun `签名与官方算法一致`() {
        val params = JSONObject()
            .put("phone", "10000000000")
            .put("pwd", "test123")
            .put("code", "ab12")
            .put("appVersion", "3.12.11")
        assertEquals("F3466805F5D5B4E7D1169092837FB8F1", ZhuliSign.sign(params, ZhuliSign.APP_KEY))
    }

    @Test
    fun `空值与 sign 字段不参与签名`() {
        val base = JSONObject().put("phone", "10000000000")
        val withJunk = JSONObject()
            .put("phone", "10000000000")
            .put("code", "")
            .put("sign", "IGNORED")
        assertEquals("53CCA67DDE09B1404B4B50E5E68F5D4B", ZhuliSign.sign(base, ZhuliSign.APP_KEY))
        assertEquals(
            ZhuliSign.sign(base, ZhuliSign.APP_KEY),
            ZhuliSign.sign(withJunk, ZhuliSign.APP_KEY),
        )
    }

    @Test
    fun `query 对数组字符串做 URL 编码`() {
        val q = ZhuliSign.query(JSONObject().put("net_type", "[1,5,6]"))
        assertEquals("net_type=%5B1%2C5%2C6%5D", q)
    }

    @Test
    fun `饮水设备类型为 2 或 4`() {
        assertEquals("drinking", ZhuliDevice.consumeTypeOf(2))
        assertEquals("drinking", ZhuliDevice.consumeTypeOf(4))
        assertEquals("bath", ZhuliDevice.consumeTypeOf(0))
        assertEquals("laundry", ZhuliDevice.consumeTypeOf(3))
        assertEquals(null, ZhuliDevice.consumeTypeOf(1))
    }

    @Test
    fun `设备号与二维码解析`() {
        assertEquals("123456", ZhuliWaterRepository.parseDeviceId("123456"))
        assertEquals("987", ZhuliWaterRepository.parseDeviceId(
            "https://cd.whxinna.com/device?device_id=987",
        ))
        assertEquals("456", ZhuliWaterRepository.parseDeviceId(
            "https://whxinna.com/foo/bar/456/",
        ))
        assertThrows { ZhuliWaterRepository.parseDeviceId("https://example.com/x?device_id=1") }
        assertThrows { ZhuliWaterRepository.parseDeviceId("abc") }
    }

    @Test
    fun `联网方式优先 primary 再退回 net_module`() {
        assertEquals(5, ZhuliApi.selectNetType(device(primary = 5, net = 2)))
        assertEquals(2, ZhuliApi.selectNetType(device(primary = 0, net = 2)))
        assertEquals(6, ZhuliApi.selectNetType(device(primary = 0, net = 0, module = "11,6")))
        assertThrows { ZhuliApi.selectNetType(device(primary = 0, net = 0, module = "11,12")) }
        assertThrows { ZhuliApi.selectNetType(device(primary = 2, net = 2, change = true)) }
    }

    @Test
    fun `账单只保留饮水并按时间倒序格式化金额`() {
        val arr = JSONArray()
            .put(
                JSONObject().put("order_id", "1").put("consume_type", "drinking")
                    .put("consume_money", 1.5).put("create_at", "2026-11-13 10:00:00")
                    .put("device_name", "饮水机"),
            )
            .put(
                JSONObject().put("order_id", "2").put("consume_type", "bath")
                    .put("consume_money", 2).put("create_at", "2026-11-14 10:00:00"),
            )
            .put(
                JSONObject().put("order_id", "3").put("consume_type", "drinking")
                    .put("consume_money", "3.456").put("create_at", "2026-11-14 10:00:00"),
            )
        val bills = ZhuliApi.parseBills(arr)
        assertEquals(2, bills.size)
        assertEquals("3", bills[0].orderId)
        assertEquals("3.46", bills[0].amount)
        assertEquals("1", bills[1].orderId)
        assertEquals("1.50", bills[1].amount)
        assertEquals("饮水", bills[1].typeLabel)
    }

    @Test
    fun `只有终态账单算结束`() {
        assertTrue(ZhuliBill("1", "finished", "0.10").finished)
        assertTrue(ZhuliBill("1", "cancelled", null).finished)
        assertTrue(!ZhuliBill("1", "consuming", "0.10").finished)
    }

    private fun device(
        primary: Int,
        net: Int,
        module: String = "",
        change: Boolean = false,
    ) = ZhuliDevice(
        id = "1",
        name = "饮水机",
        location = "",
        deviceType = 2,
        status = 1,
        netType = net,
        primaryNetType = primary,
        changeNetwork = change,
        netModule = module,
        raw = "{}",
    )

    private fun assertThrows(block: () -> Unit) {
        try {
            block()
        } catch (_: ZhuliException) {
            return
        }
        throw AssertionError("期望抛出 ZhuliException")
    }
}
