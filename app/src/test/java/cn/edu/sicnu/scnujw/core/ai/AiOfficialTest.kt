package cn.edu.sicnu.scnujw.core.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 官方服务与用量解析（2.2.12）。
 *
 * 守的是三件在真机上很难复现的事：
 *  1. 官方服务的地址是 `/api/ai/chat`，不是各家的 `/v1/chat/completions`；
 *  2. 官方服务不需要用户填 Key，但**需要**云同步登录态 —— 两者不能混为一谈；
 *  3. `usage` 的两种命名（prompt/completion 与 input/output）都要认，
 *     并且「拿不到」不能变成「用了 0」。
 */
class AiOfficialTest {

    private fun official(baseUrl: String = "https://xyt.example.com", token: String = "t") = AiConfig(
        id = "official",
        name = "官方服务",
        baseUrl = baseUrl,
        model = "",
        providerId = AiProviders.OFFICIAL_ID,
        apiKey = token,
    )

    @Test
    fun `官方服务走中转路径而不是 chat completions`() {
        assertEquals("https://xyt.example.com/api/ai/chat", official().endpointUrl())
    }

    @Test
    fun `自建配置仍然走 chat completions`() {
        val cfg = AiConfig(
            id = "c1", name = "自己的", baseUrl = "https://api.deepseek.com/v1",
            model = "deepseek-chat", providerId = "deepseek", apiKey = "sk-xxx",
        )
        assertEquals("https://api.deepseek.com/v1/chat/completions", cfg.endpointUrl())
    }

    @Test
    fun `官方服务不需要用户填 Key，但没登录时不可用`() {
        // 有地址、有 token：可用，且不要求用户填 Key
        assertTrue(official().usable)
        assertFalse("官方服务的 Key 来自登录态，不该要求用户填", official().needsKey)

        // 没登录：activeFor 会把地址与 token 都清空 → 不可用
        assertFalse(official(baseUrl = "", token = "").usable)
    }

    @Test
    fun `官方服务不校验模型名（服务器按级覆盖）`() {
        val noModel = official().copy(model = "")
        assertTrue("官方服务的模型由服务器决定", noModel.usable)
    }

    @Test
    fun `自建配置缺模型时仍然不可用`() {
        val cfg = AiConfig(
            id = "c1", name = "自己的", baseUrl = "https://api.deepseek.com/v1",
            model = "", providerId = "deepseek", apiKey = "sk-xxx",
        )
        assertFalse(cfg.usable)
    }

    @Test
    fun `detect 能从中转路径认出官方服务`() {
        assertEquals(AiProviders.OFFICIAL_ID, AiProviders.detect("https://xyt.example.com/api/ai/chat").id)
    }

    @Test
    fun `detect 不会把普通网关误认成官方`() {
        assertEquals("deepseek", AiProviders.detect("https://api.deepseek.com/v1").id)
        assertEquals(AiProviders.CUSTOM_ID, AiProviders.detect("https://example.com/v1").id)
    }

    @Test
    fun `官方服务排在预设第一位`() {
        assertEquals(AiProviders.OFFICIAL_ID, AiProviders.all.first().id)
    }

    /* ───────────────────────── usage ───────────────────────── */

    @Test
    fun `usage 兼容 prompt 与 input 两套命名`() {
        assertEquals(
            AiUsage(10, 5),
            AiUsage.of(JSONObject("""{"usage":{"prompt_tokens":10,"completion_tokens":5}}""")),
        )
        assertEquals(
            AiUsage(7, 3),
            AiUsage.of(JSONObject("""{"usage":{"input_tokens":7,"output_tokens":3}}""")),
        )
    }

    @Test
    fun `只有 total_tokens 时按输出记，宁可高估也不漏记`() {
        assertEquals(AiUsage(0, 42), AiUsage.of(JSONObject("""{"usage":{"total_tokens":42}}""")))
    }

    @Test
    fun `没有 usage 时返回 null 而不是 0`() {
        assertNull("拿不到就是拿不到，不能冒充「用了 0」", AiUsage.of(JSONObject("""{"choices":[]}""")))
        assertNull(AiUsage.of(null))
        assertNull(AiUsage.of(JSONObject("""{"usage":{}}""")))
    }

    @Test
    fun `total 是输入加输出`() {
        assertEquals(15, AiUsage(10, 5).total)
    }

    @Test
    fun `流式只在带 usage 的那一帧取值`() {
        assertNull("普通 delta 帧不该被读成 0", AiUsage.ofSseLine("""data: {"choices":[{"delta":{"content":"你"}}]}"""))
        assertNull(AiUsage.ofSseLine("data: [DONE]"))
        assertNull(AiUsage.ofSseLine(": keep-alive"))
        val usageFrame = """data: {"choices":[],"usage":{"prompt_tokens":20,"completion_tokens":9}}"""
        assertEquals(AiUsage(20, 9), AiUsage.ofSseLine(usageFrame))
    }

    @Test
    fun `未登录时自配服务也不可用 —— AI 一律需要账号`() {
        // 2.2.13 产品决定：AI 是登录后的能力，自己填了 Key 也不例外。
        // 实现上 `activeFor` 在**最前面**统一判一次登录，返回的配置地址与 Key 都被清空，
        // 于是 `usable == false`。这里用同样的输入模拟那个结果，钉住契约。
        val selfHosted = AiConfig(
            id = "my",
            name = "我的接口",
            providerId = "custom",
            baseUrl = "https://api.example.com/v1",
            model = "m1",
            apiKey = "sk-secret",
        )
        // 已登录：自配服务照常可用
        assertTrue(selfHosted.usable)
        // 未登录：activeFor 会把地址与 Key 清空
        assertFalse(selfHosted.copy(baseUrl = "", apiKey = "").usable)
    }
}
