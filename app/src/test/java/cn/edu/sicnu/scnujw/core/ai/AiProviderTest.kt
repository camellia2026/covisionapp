package cn.edu.sicnu.scnujw.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 供应商预设与认证方式（2.2.4）。
 *
 * 这一层最容易出的错是「加了新供应商，但认证头拼错了」—— 请求会以一个看不懂的 401
 * 回来，用户完全不知道是哪里错。所以认证头是纯函数、逐项钉住。
 */
class AiProviderTest {

    @Test
    fun `id 唯一，且都有自定义一项`() {
        val ids = AiProviders.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(AiProviders.all.any { it.id == AiProviders.CUSTOM_ID })
    }

    @Test
    fun `预设地址经规范化后幂等`() {
        AiProviders.all.filter { it.baseUrl.isNotBlank() }.forEach { p ->
            val once = AiBaseUrl.normalize(p.baseUrl)
            assertEquals("${p.id} 的地址应已规范化", p.baseUrl, once)
            assertEquals(once, AiBaseUrl.normalize(once))
        }
    }

    @Test
    fun `未知 id 一律回落自定义，不抛`() {
        assertEquals(AiProviders.CUSTOM, AiProviders.byId(null))
        assertEquals(AiProviders.CUSTOM, AiProviders.byId(""))
        assertEquals(AiProviders.CUSTOM, AiProviders.byId("不存在的供应商"))
        assertEquals("DeepSeek", AiProviders.labelOf("deepseek"))
        assertEquals("自定义", AiProviders.labelOf("nope"))
    }

    @Test
    fun `Bearer 是默认认证，Key 为空时不发认证头`() {
        val auth = AiAuth()
        assertEquals(mapOf("Authorization" to "Bearer sk-1"), auth.headersFor("sk-1"))
        assertTrue(auth.headersFor("").isEmpty())
    }

    @Test
    fun `自定义头与前后缀`() {
        val apiKey = AiAuth(kind = AiAuth.Kind.HEADER, header = "api-key", prefix = "")
        assertEquals(mapOf("api-key" to "abc"), apiKey.headersFor("abc"))
        val xKey = AiAuth(kind = AiAuth.Kind.HEADER, header = "x-api-key", prefix = "")
        assertEquals(mapOf("x-api-key" to "abc"), xKey.headersFor("abc"))
    }

    @Test
    fun `不要 Key 的供应商什么都不发`() {
        val none = AiAuth(kind = AiAuth.Kind.NONE)
        assertTrue(none.headersFor("whatever").isEmpty())
        assertEquals("https://x/v1", none.decorateUrl("https://x/v1", "whatever"))
    }

    @Test
    fun `query 认证把 Key 拼进地址且不重复分隔符`() {
        val q = AiAuth(kind = AiAuth.Kind.QUERY, queryParam = "key")
        assertEquals("https://x/v1?key=abc", q.decorateUrl("https://x/v1", "abc"))
        assertEquals("https://x/v1?a=1&key=abc", q.decorateUrl("https://x/v1?a=1", "abc"))
        // query 认证不走请求头
        assertTrue(q.headersFor("abc").isEmpty())
    }

    @Test
    fun `明文 http 只在非回环地址上告警`() {
        assertNull(AiProviders.cleartextWarning("https://api.deepseek.com/v1"))
        assertNull(AiProviders.cleartextWarning("http://127.0.0.1:11434/v1"))
        assertNull(AiProviders.cleartextWarning("http://localhost:1234/v1"))
        assertTrue(AiProviders.cleartextWarning("http://192.168.1.5:11434/v1") != null)
        assertTrue(AiProviders.cleartextWarning("http://10.0.2.2:8080/v1") != null)
    }

    @Test
    fun `旧配置按地址反推供应商`() {
        assertEquals("deepseek", AiProviders.detect("https://api.deepseek.com/v1").id)
        assertEquals("deepseek", AiProviders.detect("api.deepseek.com").id)
        assertEquals(AiProviders.CUSTOM_ID, AiProviders.detect("https://my.gateway/v1").id)
        assertEquals(AiProviders.CUSTOM_ID, AiProviders.detect("").id)
    }

    @Test
    fun `2_2_5 三个新供应商的地址幂等且能反推`() {
        listOf("commandcode", "opencode", "designcode").forEach { id ->
            val p = AiProviders.byId(id)
            assertEquals(id, p.id)
            // 预设地址必须已经规范化：再规范化一次不变
            assertEquals(p.baseUrl, AiBaseUrl.normalize(p.baseUrl))
            // 粘贴原地址能反推回同一家
            assertEquals(id, AiProviders.detect(p.baseUrl).id)
        }
        // 只有 opencode 需要额外请求头
        assertTrue(AiProviders.byId("opencode").needsExtraHeaders)
        assertFalse(AiProviders.byId("commandcode").needsExtraHeaders)
        assertFalse(AiProviders.byId("designcode").needsExtraHeaders)
    }

    @Test
    fun `额外请求头随配置往返，坏值被过滤`() {
        val cfg = AiConfig(
            id = "x",
            name = "opencode",
            baseUrl = "https://opencode.ai/zen/go/v1",
            model = "glm-5.3-flash",
            providerId = "opencode",
            extraHeaders = mapOf("x-opencode-session" to "abc123"),
        )
        val json = AiConfigStore.encode(listOf(cfg))
        val back = AiConfigStore.decode(json).first()
        assertEquals("abc123", back.extraHeaders["x-opencode-session"])
        // 空值不进 map
        val dirty = AiConfigStore.decode(
            "[{\"id\":\"y\",\"baseUrl\":\"https://a/v1\",\"extraHeaders\":{\"k\":\"\"}}]",
        ).first()
        assertTrue(dirty.extraHeaders.isEmpty())
    }

    @Test
    fun `本地供应商不需要 Key 也算可用`() {
        val cfg = AiConfig(
            id = "1", name = "ollama", baseUrl = "http://127.0.0.1:11434/v1",
            model = "qwen2.5", providerId = "ollama",
        )
        assertFalse(cfg.needsKey)
        assertTrue(cfg.usable)

        val cloud = AiConfig(
            id = "2", name = "ds", baseUrl = "https://api.deepseek.com/v1",
            model = "deepseek-chat", providerId = "deepseek",
        )
        assertTrue(cloud.needsKey)
        assertFalse("云端供应商没 Key 不可用", cloud.usable)
    }
}

/** `/models` 响应的四种形状。 */
class AiModelsTest {

    @Test
    fun `OpenAI 形状`() {
        val raw = """{"object":"list","data":[{"id":"b-model"},{"id":"a-model"}]}"""
        assertEquals(listOf("a-model", "b-model"), AiModels.parse(raw))
    }

    @Test
    fun `Ollama 原生形状`() {
        assertEquals(listOf("qwen2.5"), AiModels.parse("""{"models":[{"name":"qwen2.5"}]}"""))
    }

    @Test
    fun `裸数组与字符串数组`() {
        assertEquals(listOf("m1"), AiModels.parse("""[{"id":"m1"}]"""))
        assertEquals(listOf("m1", "m2"), AiModels.parse("""["m2","m1","m1"]"""))
    }

    @Test
    fun `坏 JSON 与空响应都回空列表，不抛`() {
        assertTrue(AiModels.parse("{oops").isEmpty())
        assertTrue(AiModels.parse("").isEmpty())
        assertTrue(AiModels.parse(null).isEmpty())
        assertTrue(AiModels.parse("""{"data":[]}""").isEmpty())
        assertTrue(AiModels.parse("""{"data":[{}]}""").isEmpty())
    }

    @Test
    fun `结果去重排序并截断`() {
        val many = (1..(AiModels.MAX_MODELS + 20)).joinToString(",") { """{"id":"m$it"}""" }
        val parsed = AiModels.parse("""{"data":[$many]}""")
        assertEquals(AiModels.MAX_MODELS, parsed.size)
        assertEquals(parsed.sorted(), parsed)
    }
}
