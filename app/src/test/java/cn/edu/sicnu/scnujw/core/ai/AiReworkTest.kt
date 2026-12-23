package cn.edu.sicnu.scnujw.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AI 的提示词 / 记忆 / 会话 / SSE 解析。
 *
 * 这几块决定「助手记得住什么」「历史在哪切开」「流式会不会丢字」，
 * 都不依赖 Android，直接在 JVM 上锁住。
 */
class AiPromptTest {

    @Test
    fun `没有记忆时系统提示词就是内置那份`() {
        assertEquals(AiPrompt.SYSTEM, AiPrompt.build(emptyList()))
        assertEquals(AiPrompt.SYSTEM, AiPrompt.build(listOf("  ", "")))
    }

    @Test
    fun `有记忆时追加一段，条目按顺序列出`() {
        val prompt = AiPrompt.build(listOf("计算机学院 2023 级", "准备保研"))
        assertTrue(prompt.startsWith(AiPrompt.SYSTEM))
        assertTrue(prompt.contains("长期记忆"))
        assertTrue(prompt.contains("- 计算机学院 2023 级"))
        assertTrue(prompt.contains("- 准备保研"))
    }

    @Test
    fun `记忆条数有上限，超出的丢掉`() {
        val many = (0 until AiPrompt.MAX_MEMORIES + 5).map { "事实 $it" }
        val prompt = AiPrompt.build(many)
        assertTrue(prompt.contains("事实 0"))
        assertFalse(prompt.contains("事实 ${AiPrompt.MAX_MEMORIES + 4}"))
    }

    @Test
    fun `内置提示词覆盖身份 数据纪律 格式 边界四段`() {
        listOf("玩转川狮", "数据纪律", "格式", "能力边界").forEach {
            assertTrue("缺少段落：$it", AiPrompt.SYSTEM.contains(it))
        }
    }
}

class AiMemoryTest {

    private var seq = 0
    private fun idOf(): String = "m${seq++}"

    @Test
    fun `合并时按文字去重，忽略首尾空白与大小写`() {
        val existing = listOf(AiMemory("a", "计算机学院"))
        val merged = AiMemoryStore.merge(existing, listOf(" 计算机学院 ", "准备保研"), idOf = ::idOf)
        assertEquals(2, merged.size)
        assertEquals("计算机学院", merged[0].text)
        assertEquals("准备保研", merged[1].text)
    }

    @Test
    fun `合并时规范化与截断，空条目丢掉`() {
        val merged = AiMemoryStore.merge(
            emptyList(),
            listOf("  写   论文 ", "", "字".repeat(200)),
            idOf = ::idOf,
        )
        assertEquals(2, merged.size)
        assertEquals("写 论文", merged[0].text)
        assertEquals(AiMemoryStore.MAX_TEXT, merged[1].text.length)
    }

    @Test
    fun `条目数超上限时丢最早的`() {
        val existing = (0 until AiMemoryStore.MAX_ITEMS).map { AiMemory("m$it", "事实 $it") }
        val merged = AiMemoryStore.merge(existing, listOf("新事实"), idOf = ::idOf)
        assertEquals(AiMemoryStore.MAX_ITEMS, merged.size)
        assertEquals("事实 1", merged.first().text)
        assertEquals("新事实", merged.last().text)
    }

    @Test
    fun `解析模型输出：容忍代码块与前后解释`() {
        val raw = "好的，提取如下：\n```json\n[\"计算机学院 2023 级\", \"准备保研\"]\n```"
        assertEquals(listOf("计算机学院 2023 级", "准备保研"), AiMemoryStore.parseModelOutput(raw))
    }

    @Test
    fun `解析模型输出：空数组与坏 JSON 都回空列表`() {
        assertEquals(emptyList<String>(), AiMemoryStore.parseModelOutput("[]"))
        assertEquals(emptyList<String>(), AiMemoryStore.parseModelOutput("[不是 json"))
        assertEquals(emptyList<String>(), AiMemoryStore.parseModelOutput(null))
        assertEquals(emptyList<String>(), AiMemoryStore.parseModelOutput("没有数组"))
    }

    @Test
    fun `编解码往返`() {
        val list = listOf(AiMemory("a", "计算机学院", 100), AiMemory("b", "准备保研", 200))
        assertEquals(list, AiMemoryStore.decode(AiMemoryStore.encode(list)))
        assertEquals(emptyList<AiMemory>(), AiMemoryStore.decode("坏数据"))
    }

    @Test
    fun `提炼提示词带上最近几轮对话`() {
        val transcript = listOf(
            AiMessage("user", "我是计算机学院 2023 级的"),
            AiMessage("assistant", "好的"),
        )
        val prompt = AiMemoryRefiner.buildPrompt(transcript)
        assertTrue(prompt.contains("学生：我是计算机学院 2023 级的"))
        assertTrue(prompt.contains("助手：好的"))
    }
}

class AiSessionTest {

    private val now = 1_700_000_000_000L

    @Test
    fun `标题取首条用户消息，超长截断`() {
        assertEquals("写论文", AiSessionStore.titleFrom("  写论文 \n"))
        assertEquals(AiSessionStore.MAX_TITLE, AiSessionStore.titleFrom("字".repeat(100)).length)
        assertEquals("新对话", AiSessionStore.titleFrom("   "))
    }

    @Test
    fun `裁剪从第一条 user 开始，不把一轮切开`() {
        // 造「上限 + 10」条：第一条是 assistant（模拟被裁过一次后的状态）。
        // 不写死 210 —— 2.2.3 把 MAX_MESSAGES 抬到 2000，写死的数字会让这条测试自动失效。
        val turns = (AiSessionStore.MAX_MESSAGES + 10) / 2
        val messages = buildList {
            add(AiMessage("assistant", "孤儿回答"))
            repeat(turns) {
                add(AiMessage("user", "问 $it"))
                add(AiMessage("assistant", "答 $it"))
            }
        }
        val trimmed = AiSessionStore.trim(messages)
        assertEquals("user", trimmed.first().role)
        assertTrue(trimmed.size <= AiSessionStore.MAX_MESSAGES)
    }

    @Test
    fun `没超过上限时不裁剪`() {
        val messages = listOf(AiMessage("user", "a"))
        assertEquals(messages, AiSessionStore.trim(messages))
    }

    @Test
    fun `会话按更新时间倒序`() {
        val list = listOf(
            AiSession("a", "旧", updatedAt = 100),
            AiSession("b", "新", updatedAt = 300),
        )
        assertEquals(listOf("b", "a"), AiSessionStore.sorted(list).map { it.id })
    }

    @Test
    fun `编解码往返，坏消息只跳过`() {
        val snapshot = AiSessionStore.Snapshot(
            sessions = listOf(
                AiSession(
                    id = "s1", title = "论文", createdAt = now, updatedAt = now,
                    messages = listOf(AiMessage("user", "怎么写", now), AiMessage("assistant", "这样", now)),
                ),
            ),
            activeId = "s1",
        )
        assertEquals(snapshot, AiSessionStore.decode(AiSessionStore.encode(snapshot)))

        val dirty = """{"activeId":"s1","sessions":[{"id":"s1","title":"x","messages":[
            {"role":"user","content":"好"},{"role":"bogus","content":"坏"},{"role":"assistant","content":""}]}]}"""
        val decoded = AiSessionStore.decode(dirty)
        assertEquals(1, decoded.sessions.size)
        assertEquals(1, decoded.sessions[0].messages.size)
        assertEquals("user", decoded.sessions[0].messages[0].role)
    }

    /**
     * 学习模式的开关必须能过一次存盘（2.2.20 回归）。
     *
     * 2.2.19 的 `AiViewModel.updateActive` 重建 `AiSession(...)` 时漏了 `study`，
     * data class 的默认值 false 把它覆盖掉 —— 开着学习模式发一条消息，
     * 它就静默关了。这里钉住序列化那一半：`study = true` 要能完整回来。
     */
    @Test
    fun `学习模式的开关能存能读`() {
        val snapshot = AiSessionStore.Snapshot(
            sessions = listOf(AiSession(id = "s1", title = "极限", study = true)),
            activeId = "s1",
        )
        val back = AiSessionStore.decode(AiSessionStore.encode(snapshot))
        assertTrue(back.sessions[0].study)
        // 默认仍然是关着的，不会因为存过一次就全部变成开
        val plain = AiSessionStore.decode(
            """{"activeId":"s2","sessions":[{"id":"s2","title":"x","messages":[]}]}""",
        )
        assertFalse(plain.sessions[0].study)
    }

    @Test
    fun `旧版单会话历史迁移成一个会话`() {
        val legacy = """[{"role":"user","content":"我是 2023 级"},{"role":"assistant","content":"好的"}]"""
        val migrated = AiSessionStore.migrateLegacy(legacy, now)!!
        assertEquals(2, migrated.messages.size)
        assertEquals("我是 2023 级", migrated.title)
    }

    @Test
    fun `旧历史是空的就没有可迁移的`() {
        assertNull(AiSessionStore.migrateLegacy(null, now))
        assertNull(AiSessionStore.migrateLegacy("[]", now))
        assertNull(AiSessionStore.migrateLegacy("坏数据", now))
    }

    @Test
    fun `存档里的字面量 null 不变成标题或正文`() {
        val dirty = """{"activeId":"s1","sessions":[{"id":"s1","title":"null","messages":[
            {"role":"user","content":"好"},{"role":"assistant","content":"null"}]}]}"""
        val decoded = AiSessionStore.decode(dirty)
        assertEquals(1, decoded.sessions.size)
        assertEquals("新对话", decoded.sessions[0].title)
        // role 合法的消息留着，但正文是 "null" → Android 的 optString 会把 JSON null
        // 读成 "null"；两条内容一条真一条脏，脏的那条当成空正文丢掉
        assertEquals(1, decoded.sessions[0].messages.size)
    }

    @Test
    fun `空快照的 active 为 null`() {
        assertNull(AiSessionStore.decode(null).active)
        assertNull(AiSessionStore.decode("{}").active)
    }
}

class AiSseTest {
    // 2.2.2：气泡开头一串「null」= JSON null 被 optString 读成字面量。

    @Test
    fun `正常内容行取 delta 文本`() {
        val line = """data: {"choices":[{"delta":{"content":"你好"}}]}"""
        assertEquals(AiClient.SseEvent.Text("你好"), AiClient.parseSseLine(line))
    }

    @Test
    fun `DONE 行结束`() {
        assertEquals(AiClient.SseEvent.Done, AiClient.parseSseLine("data: [DONE]"))
        assertEquals(AiClient.SseEvent.Done, AiClient.parseSseLine("data:[DONE]"))
    }

    @Test
    fun `空行 注释 非 data 行一律忽略`() {
        assertEquals(AiClient.SseEvent.Ignore, AiClient.parseSseLine(""))
        assertEquals(AiClient.SseEvent.Ignore, AiClient.parseSseLine("   "))
        assertEquals(AiClient.SseEvent.Ignore, AiClient.parseSseLine(": keep-alive"))
        assertEquals(AiClient.SseEvent.Ignore, AiClient.parseSseLine("event: message"))
        assertEquals(AiClient.SseEvent.Ignore, AiClient.parseSseLine("data: "))
    }

    @Test
    fun `半截 JSON 当忽略，不报错不打断`() {
        assertEquals(AiClient.SseEvent.Ignore, AiClient.parseSseLine("""data: {"choices":[{"delta":"""))
    }

    @Test
    fun `没有 delta 内容（只带 role 的行）忽略`() {
        val line = """data: {"choices":[{"delta":{"role":"assistant"}}]}"""
        assertEquals(AiClient.SseEvent.Ignore, AiClient.parseSseLine(line))
    }

    @Test
    fun `推理模型的 reasoning_content 不进正文`() {
        val line = """data: {"choices":[{"delta":{"reasoning_content":"思考中"}}]}"""
        assertEquals(AiClient.SseEvent.Ignore, AiClient.parseSseLine(line))
    }

    @Test
    fun `content 为 JSON null 时忽略，不能变成字面量 null`() {
        // 设备上的 org.json 会把 JSON null 读成 "null" 字符串（JVM 的 org.json:20240303
        // 不会复现），所以这里两种形态都断言：真 null 与已经被读成 "null" 的脏值。
        // 设备上的 org.json 对 JSON null 读出来是 "null"；这里喂的是同一个输入，
        // 解析器必须先 isNull 判掉，不能靠「读出来是不是空」判断。
        assertEquals(
            AiClient.SseEvent.Ignore,
            AiClient.parseSseLine("""data: {"choices":[{"delta":{"role":"assistant","content":null}}]}"""),
        )
        assertEquals(
            AiClient.SseEvent.Ignore,
            AiClient.parseSseLine("""data: {"choices":[{"delta":{"content":""}}]}"""),
        )
        assertEquals(
            AiClient.SseEvent.Ignore,
            AiClient.parseSseLine("""data: {"choices":[{"delta":{}}]}"""),
        )
    }

    @Test
    fun `错误对象转成可读失败`() {
        val line = """data: {"error":{"message":"quota exceeded"}}"""
        assertEquals(AiClient.SseEvent.Error("quota exceeded"), AiClient.parseSseLine(line))
    }
}

/**
 * 存档读取的 null 口径（2.2.2）。
 *
 * 和 SSE 那条不同：存档是**本机写出去的**，出现 JSON null 只可能是旧版本或外力改过文件；
 * 这类脏值在 Android 上会读成字面量 "null"，直接显示成一条「null」的消息或一个「null」标题。
 * 这里锁住 `aiString/aiText` 这条归一化路径。
 */
class AiJsonTest {

    @Test
    fun `JSON null 与字面量 null 都当成没有值`() {
        val o = org.json.JSONObject()
            .put("a", org.json.JSONObject.NULL)
            .put("b", "null")
            .put("c", "真的值")
            .put("d", "")
        org.junit.Assert.assertNull(o.aiString("a"))
        org.junit.Assert.assertNull(o.aiString("b"))
        org.junit.Assert.assertEquals("真的值", o.aiString("c"))
        org.junit.Assert.assertEquals("", o.aiString("d"))
        org.junit.Assert.assertNull(o.aiString("missing"))
    }

    @Test
    fun `aiText 把空白也当成没有值`() {
        val o = org.json.JSONObject().put("blank", "   ").put("ok", "值")
        org.junit.Assert.assertNull(o.aiText("blank"))
        org.junit.Assert.assertEquals("值", o.aiText("ok"))
    }
}
