package cn.edu.sicnu.scnujw.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AI 配置的两处纯逻辑：Base URL 规范化与可用性判定。
 *
 * 规范化是「用户从各种文档里复制地址」的主要容错点，所以逐种写法都钉住。
 */
class AiConfigTest {

    @Test
    fun `只写域名时补 https 与 v1`() {
        assertEquals("https://api.deepseek.com/v1", AiBaseUrl.normalize("api.deepseek.com"))
        assertEquals("https://api.openai.com/v1", AiBaseUrl.normalize(" api.openai.com "))
    }

    @Test
    fun `已带协议与路径时只去尾斜杠`() {
        assertEquals("https://api.example.com/v1", AiBaseUrl.normalize("https://api.example.com/v1/"))
        assertEquals("http://10.0.2.2:8080/v1", AiBaseUrl.normalize("http://10.0.2.2:8080/v1"))
        assertEquals("http://localhost:11434/v1", AiBaseUrl.normalize("http://localhost:11434/v1"))
    }

    @Test
    fun `粘贴完整 chat-completions 端点时剥回 base`() {
        assertEquals(
            "https://api.example.com/v1",
            AiBaseUrl.normalize("https://api.example.com/v1/chat/completions"),
        )
    }

    @Test
    fun `已带版本前缀的路径不被二次补 v1`() {
        assertEquals("https://api.example.com/v3", AiBaseUrl.normalize("https://api.example.com/v3"))
        assertEquals("https://gw.example.com/openai/v1", AiBaseUrl.normalize("https://gw.example.com/openai/v1"))
    }

    @Test
    fun `空串原样返回空串`() {
        assertEquals("", AiBaseUrl.normalize(""))
        assertEquals("", AiBaseUrl.normalize("   "))
    }

    @Test
    fun `最终请求地址拼接正确`() {
        assertEquals("https://api.example.com/v1/chat/completions", AiBaseUrl.chatCompletions("api.example.com"))
        assertEquals("https://api.example.com/v1/models", AiBaseUrl.models("https://api.example.com/v1/"))
    }

    @Test
    fun `三要素齐了才算可用`() {
        val base = AiConfig(id = "1", name = "t", baseUrl = "https://a.com/v1", model = "m", apiKey = "k")
        assertTrue(base.usable)
        assertFalse(base.copy(apiKey = "").usable)
        assertFalse(base.copy(model = "").usable)
        assertFalse(base.copy(baseUrl = "").usable)
    }

    @Test
    fun `Key 掩码只露前 3 后 4`() {
        val cfg = AiConfig(id = "1", name = "t", baseUrl = "b", model = "m", apiKey = "sk-abcdefghijkl")
        assertEquals("sk-****ijkl", cfg.maskedKey)
        assertEquals("****", cfg.copy(apiKey = "short").maskedKey)
        assertEquals("未设置", cfg.copy(apiKey = "").maskedKey)
    }

    @Test
    fun `配置序列化不含 Key`() {
        val cfg = AiConfig(
            id = "abc", name = "deepseek", baseUrl = "https://api.deepseek.com/v1",
            model = "deepseek-chat", apiKey = "SECRET-SHOULD-NOT-APPEAR",
        )
        val raw = AiConfigStore.encode(listOf(cfg))
        assertFalse("序列化结果不应包含 Key", raw.contains("SECRET-SHOULD-NOT-APPEAR"))
        val back = AiConfigStore.decode(raw)
        assertEquals(1, back.size)
        assertEquals("deepseek", back[0].name)
        assertEquals("", back[0].apiKey)
    }

    @Test
    fun `旧默认 1024 读出为未设置，显式值保留`() {
        // 2.2.6 把 maxTokens 改成 null = 不设限，但 decode 只判了 > 0，
        // 于是旧存档里的 1024 被原样留下、回答继续被掐断。2.2.7 修好。
        val legacy = """[{"id":"a","name":"旧配置","baseUrl":"https://a.com/v1","model":"m","maxTokens":1024}]"""
        assertEquals(null, AiConfigStore.decode(legacy).single().maxTokens)

        val explicit = """[{"id":"b","name":"显式","baseUrl":"https://a.com/v1","model":"m","maxTokens":4000}]"""
        assertEquals(4000, AiConfigStore.decode(explicit).single().maxTokens)

        // 没有这个键（新装 / 2.2.6 之后写的配置）也是不设限
        val absent = """[{"id":"c","name":"新","baseUrl":"https://a.com/v1","model":"m"}]"""
        assertEquals(null, AiConfigStore.decode(absent).single().maxTokens)
    }

    @Test
    fun `坏 JSON 回空列表`() {
        assertTrue(AiConfigStore.decode(null).isEmpty())
        assertTrue(AiConfigStore.decode("{").isEmpty())
        assertTrue(AiConfigStore.decode("[]").isEmpty())
    }
}
