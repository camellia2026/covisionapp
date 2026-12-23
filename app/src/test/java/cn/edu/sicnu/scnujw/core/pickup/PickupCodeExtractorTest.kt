package cn.edu.sicnu.scnujw.core.pickup

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PickupCodeExtractorTest {

    /** `evaluateJavascript` 会把 JS 返回的字符串再 JSON 编码一次，解析器要能吃两层。 */
    private fun jsString(json: String): String = JSONObject.quote(json)

    @Test
    fun `身份码可见即可分栏`() {
        val state = PickupCodeExtractor.parseCainiaoState(
            jsString("""{"code":true,"login":false,"certified":false}"""),
        )
        assertTrue(state!!.codeVisible)
        assertFalse(state.loginVisible)
        assertTrue(state.ready)
    }

    @Test
    fun `登录页不加载列表`() {
        val state = PickupCodeExtractor.parseCainiaoState(
            jsString("""{"code":false,"login":true,"certified":false}"""),
        )
        assertEquals(false, state!!.codeVisible)
        assertEquals(true, state.loginVisible)
        assertEquals(false, state.ready)
    }

    @Test
    fun `码没渲染但已认证时仍可加载列表`() {
        val state = PickupCodeExtractor.parseCainiaoState(
            jsString("""{"code":false,"login":false,"certified":true}"""),
        )
        assertFalse(state!!.codeVisible)
        assertTrue(state.ready)
    }

    @Test
    fun `非法状态返回 null`() {
        assertNull(PickupCodeExtractor.parseCainiaoState(null))
        assertNull(PickupCodeExtractor.parseCainiaoState("not-json"))
    }

    @Test
    fun `待取页签与接口超时状态可区分`() {
        val ready = PickupCodeExtractor.parseCainiaoParcelsState(
            jsString("""{"hasTab":true,"error":false,"bodyLen":647}"""),
        )
        assertTrue(ready!!.hasTab)
        assertFalse(ready.error)

        val timeout = PickupCodeExtractor.parseCainiaoParcelsState(
            jsString("""{"hasTab":false,"error":true,"bodyLen":78}"""),
        )
        assertFalse(timeout!!.hasTab)
        assertTrue(timeout.error)
    }

    @Test
    fun `淘宝身份码状态区分出码与加载壳`() {
        val ready = PickupCodeExtractor.parseTaobaoState(
            jsString("""{"code":true,"rotate":true,"login":false,"loading":false,"error":false,"bodyLen":800}"""),
        )
        assertTrue(ready!!.codeVisible)
        assertTrue(ready.rotateAvailable)
        assertTrue(ready.ready)

        val shell = PickupCodeExtractor.parseTaobaoState(
            jsString("""{"code":false,"rotate":false,"login":false,"loading":true,"error":false,"bodyLen":20}"""),
        )
        assertFalse(shell!!.codeVisible)
        assertFalse(shell.ready)
        assertTrue(shell.loading)
    }

    @Test
    fun `包裹卡片文本解析出公司取件码驿站货架`() {
        val card = "中通快递 取件码 12-3456 菜鸟驿站 今日到站 货架 12"
        val raw = jsString(JSONObject().put("items", JSONArray().put(card)).toString())
        val items = PickupCodeExtractor.parseParcels(raw)
        assertEquals(1, items.size)
        assertEquals("中通", items[0].company)
        assertEquals("12-3456", items[0].code)
        assertEquals("菜鸟驿站", items[0].station)
        assertEquals("今日到站", items[0].arrival)
        assertEquals("12", items[0].shelf)
    }

    @Test
    fun `重复卡片按取件码驿站去重`() {
        val a = "中通快递 取件码 12-3456 菜鸟驿站 今日到站"
        val b = "中通快递  取件码 12-3456  菜鸟驿站 今日到站"
        val raw = jsString(
            JSONObject().put("items", JSONArray().put(a).put(b)).toString(),
        )
        val items = PickupCodeExtractor.parseParcels(raw)
        assertEquals(1, items.size)
        assertEquals("12-3456", items[0].code)
    }

    @Test
    fun `到站帮助文案不产生到站时间`() {
        val raw = jsString(
            JSONObject().put("items", JSONArray().put("网购包裹到站都能查")).toString(),
        )
        val items = PickupCodeExtractor.parseParcels(raw)
        assertEquals(1, items.size)
        assertTrue(items[0].arrival.isEmpty())
    }

    @Test
    fun `京东详情解析取件码驿站与送达时间`() {
        val raw = jsString(
            """{"code":"JD12345","station":"测试服务站","arrival":"11月1日00:00"}""",
        )
        val detail = PickupCodeExtractor.parseJdDetail(raw)
        assertEquals("JD12345", detail!!.code)
        assertEquals("测试服务站", detail.station)
        assertEquals("11月1日00:00", detail.arrival)
    }

    @Test
    fun `京东列表卡片带取件码时直接解析`() {
        val item = JSONObject()
            .put("id", "JDVA12345678901")
            .put("status", "待自提")
            .put("desc", "取件码：JD67890 测试服务站")
        val raw = jsString(JSONObject().put("items", JSONArray().put(item)).toString())
        val parcels = PickupCodeExtractor.parseJdParcels(raw)
        assertEquals(1, parcels.size)
        assertEquals("JD67890", parcels[0].code)
        assertEquals("测试服务站", parcels[0].station)
    }

    @Test
    fun `空列表与无效输入返回空`() {
        assertTrue(
            PickupCodeExtractor.parseParcels(
                jsString("""{"items":[]}"""),
            ).isEmpty(),
        )
        assertTrue(PickupCodeExtractor.parseParcels(null).isEmpty())
        assertTrue(PickupCodeExtractor.parseParcels("not-json").isEmpty())
    }

    @Test
    fun `卡片没有取件码时仍保留状态行`() {
        val raw = jsString(JSONObject().put("items", JSONArray().put("顺丰 已签收")).toString())
        val items = PickupCodeExtractor.parseParcels(raw)
        assertEquals(1, items.size)
        assertTrue(items[0].code.isEmpty())
    }
}
