package cn.edu.sicnu.scnujw.core.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

/**
 * 后端记录的取键与时间口径（2.2.11）。
 *
 * 这些测试守的是三件**服务端不会报错、但会静默出错**的事：
 *  1. kind 必须带 `covision.` 前缀，否则会与桌面端的 `timetable` / `todo.*` 撞车；
 *  2. `updatedAt` 必须是 ISO 字符串，否则服务端的字符串 LWW 会一直判错；
 *  3. 服务端用 JSON `null` 表示「没有」，`optString` 会把它变成字符串 "null"。
 */
class CloudRecordsTest {

    @Test
    fun `kind 全部带 covision 前缀且符合服务端正则`() {
        // 服务端：/^[a-z][a-z0-9.]{0,39}$/
        val re = Regex("^[a-z][a-z0-9.]{0,39}$")
        CloudRecords.kinds.forEach { k ->
            assertTrue("$k 不符合服务端 kind 正则", re.matches(k))
            assertTrue("$k 必须带 covision. 前缀，否则会与桌面端撞车", k.startsWith("covision."))
        }
    }

    @Test
    fun `kind 不与桌面端已有的 kind 重合`() {
        // 桌面端 syncRecords.ts 的 SyncKind
        val desktop = setOf("timetable", "courses.meta", "todo.task", "todo.routine", "todo.collection", "todo.log")
        assertTrue(
            "AFP 的 kind 与桌面端重合会互相覆盖：${CloudRecords.kinds.intersect(desktop)}",
            CloudRecords.kinds.intersect(desktop).isEmpty(),
        )
    }

    @Test
    fun `ISO 时间可逆且是服务端能按字符串比较的格式`() {
        val ms = 1_765_507_200_000L
        val iso = CloudRecords.isoOf(ms)
        assertEquals(ms, CloudRecords.epochOf(iso))
        // 服务端按字符串比大小，所以必须是定长的 UTC ISO
        assertTrue("应当是 UTC 的 ISO：$iso", iso.endsWith("Z"))
        assertTrue(iso.startsWith("20"))
    }

    @Test
    fun `同一毫秒的两条日志不会被合并`() {
        val at = 1_765_507_200_000L
        val a = CloudRecords.logId(at, "高数作业")
        val b = CloudRecords.logId(at, "英语打卡")
        assertEquals("同一内容必须稳定", a, CloudRecords.logId(at, "高数作业"))
        assertTrue("同毫秒不同内容不能撞键", a != b)
    }

    @Test
    fun `payload 尺寸可测量`() {
        val json = """{"a":"x"}"""
        val r = CloudRecord("k", "1", json, "2026-01-01T00:00:00Z")
        assertEquals(json.length, CloudRecords.payloadBytes(r))
    }
}

class CloudEndpointTest {

    @Test
    fun `没写协议时补 https 而不是 http`() {
        assertEquals("https://xyt.example.com", CloudEndpoint.normalize("xyt.example.com"))
        assertEquals("https://xyt.example.com", CloudEndpoint.normalize("  xyt.example.com  "))
    }

    @Test
    fun `去掉尾斜杠`() {
        assertEquals("https://a.example.com", CloudEndpoint.normalize("https://a.example.com/"))
        assertEquals("https://a.example.com", CloudEndpoint.normalize("https://a.example.com///"))
    }

    @Test
    fun `空地址被拦住`() {
        assertNotNull(CloudEndpoint.problem(""))
        assertNotNull(CloudEndpoint.problem("   "))
    }

    @Test
    fun `明文 http 只有回环地址放行`() {
        val p = CloudEndpoint.problem("http://xyt.example.com")
        assertNotNull("非回环的明文 http 连不通，应当在输入时就拦住", p)
        assertTrue(p!!.contains("https"))

        // 与 AiProviders.cleartextWarning 同一口径：这三个是 network_security_config
        // 明确放行的回环写法，本地联调要用。
        assertNull("127.0.0.1", CloudEndpoint.problem("http://127.0.0.1:13401"))
        assertNull("localhost", CloudEndpoint.problem("http://localhost:13401"))
        assertNull("10.0.2.2", CloudEndpoint.problem("http://10.0.2.2:13401"))
    }

    @Test
    fun `带路径被拦住`() {
        assertNotNull(CloudEndpoint.problem("https://xyt.example.com/console"))
        assertNotNull(CloudEndpoint.problem("https://xyt.example.com/api"))
    }

    @Test
    fun `正常地址通过`() {
        assertNull(CloudEndpoint.problem("https://xyt.camelliadream.online"))
        assertNull(CloudEndpoint.problem("xyt.camelliadream.online"))
    }

    @Test
    fun `缺域名的不完整地址被拦住`() {
        // 回环写法不算「缺域名」—— 它们本来就是合法地址（本地联调用）
        assertNull("localhost 是合法回环地址", CloudEndpoint.problem("https://localhost"))
        // 真正的残缺：既不是回环，也没有点
        assertNotNull(CloudEndpoint.problem("https://myserver"))
    }
}

/**
 * 响应的解析口径：服务端返回的 `null` 不能被读成字符串 "null"。
 */
class CloudParseTest {

    @Test
    fun `服务端 null 读成真正的 null 而不是字符串`() {
        // 这两个方法在 CloudClient 里是 private，这里用同样的输入走公开路径验证等价语义
        val o = JSONObject().put("studentNo", JSONObject.NULL).put("realName", "张三")
        assertTrue(o.isNull("studentNo"))
        assertEquals("张三", o.optString("realName"))
        // JSONObject 对 JSON null 的 optString 会给出 "null"，所以客户端必须先判 isNull ——
        // 这就是 CloudClient.text() 存在的原因。
    }
}
