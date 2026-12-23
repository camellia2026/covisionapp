package cn.edu.sicnu.scnujw.core.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 轮次编排（2.2.3）。
 *
 * 这里锁的是三件在真机上很难复现、但错了就很糟的事：
 *  1. **读工具 → 回填 → 继续**，直到模型不再调工具；
 *  2. **写工具停下来等确认**，而且取消时每一条 call 也必须有 tool 回复；
 *  3. **不设轮次上限**，只防「同名同参数连续重复」。
 *
 * 传输层是脚本化的假 [TurnRunner]，不联网。
 */
class AiToolLoopTest {

    /** 按顺序吐出预设响应，并记录每次请求。 */
    private class ScriptedRunner(private val script: List<TurnResult>) : TurnRunner {
        val requests = ArrayList<TurnRequest>()
        private var index = 0
        override suspend fun run(request: TurnRequest, onDelta: (String) -> Unit): TurnResult {
            requests += request
            val result = script.getOrElse(index) { TurnResult("结束了") }
            index++
            if (result.text.isNotEmpty()) onDelta(result.text)
            return result
        }
    }

    private fun loop(
        runner: TurnRunner,
        readTools: Map<String, String> = emptyMap(),
        onNotice: (String) -> Unit = {},
    ): AiToolLoop = AiToolLoop(
        runner = runner,
        dispatcher = { name, _ -> readTools[name]?.let { ToolResult.ok(it) } },
        actionOf = { call ->
            if (call.name == "add_todo") {
                ActionResult(AiAction.AddTodo("写周报", "2026-12-09", "新增待办「写周报」"), "新增待办「写周报」")
            } else {
                ActionResult(null, "", "不支持的写工具")
            }
        },
        applyAction = { ToolResult.ok("""{"ok":true}""") },
        writeToolNames = setOf("add_course", "update_course", "delete_course", "add_todo", "complete_todo"),
        onNotice = onNotice,
    )

    @Test
    fun `读工具执行后回填结果，模型再给最终回答`() = runBlocking {
        val runner = ScriptedRunner(
            listOf(
                TurnResult("", toolCalls = listOf(AiToolCall("c1", "list_courses", "{}"))),
                TurnResult("你周三有两门课。"),
            ),
        )
        val engine = loop(runner, readTools = mapOf("list_courses" to """{"count":2}"""))
        engine.reset(emptyList())
        val outcome = engine.start("sys", emptyList()) {}
        assertTrue(outcome is RoundOutcome.Done)
        assertEquals("你周三有两门课。", (outcome as RoundOutcome.Done).text)
        assertEquals(1, outcome.toolRounds)

        // 第二轮请求里必须带 tool 消息与带 tool_calls 的 assistant
        val second = runner.requests[1].history
        assertTrue(second.any { it.role == "tool" && it.toolCallId == "c1" })
        assertTrue(second.any { it.role == "assistant" && it.toolCalls.size == 1 })
    }

    @Test
    fun `写工具停下来等确认，不执行`() = runBlocking {
        var applied = 0
        val runner = ScriptedRunner(
            listOf(TurnResult("", toolCalls = listOf(AiToolCall("c1", "add_todo", """{"title":"写周报"}""")))),
        )
        val engine = AiToolLoop(
            runner = runner,
            dispatcher = { _, _ -> null },
            actionOf = { _ -> ActionResult(AiAction.AddTodo("写周报", "2026-12-09", "新增待办「写周报」"), "新增待办「写周报」") },
            applyAction = { applied++; ToolResult.ok("""{"ok":true}""") },
            writeToolNames = setOf("add_todo"),
        )
        engine.reset(emptyList())
        val outcome = engine.start("sys", emptyList()) {}
        assertTrue(outcome is RoundOutcome.NeedsApproval)
        assertEquals(1, (outcome as RoundOutcome.NeedsApproval).pending.size)
        assertEquals(0, applied)   // 没有确认之前一次都不执行
    }

    @Test
    fun `取消时每一条调用都有回复，模型不会等一个不存在的结果`() = runBlocking {
        val runner = ScriptedRunner(
            listOf(
                TurnResult("", toolCalls = listOf(AiToolCall("c1", "add_todo", """{"title":"写周报"}"""))),
                TurnResult("好的，不改。"),
            ),
        )
        val engine = loop(runner)
        engine.reset(emptyList())
        engine.start("sys", emptyList()) {}
        val outcome = engine.resume("sys", emptyList(), approvedIds = emptySet()) {}
        assertTrue(outcome is RoundOutcome.Done)
        val wire = runner.requests[1].history
        val toolMsgs = wire.filter { it.role == "tool" }
        assertEquals(1, toolMsgs.size)
        assertEquals("c1", toolMsgs.first().toolCallId)
        assertTrue(toolMsgs.first().content.contains("cancelled"))
    }

    @Test
    fun `同名同参数连续 6 次就中止这一轮`() = runBlocking {
        // 模型永远要同一个调用，而且没有正文
        val runner = object : TurnRunner {
            override suspend fun run(request: TurnRequest, onDelta: (String) -> Unit) =
                TurnResult("", toolCalls = listOf(AiToolCall("same", "list_courses", "{}")))
        }
        val engine = loop(runner, readTools = mapOf("list_courses" to "{}"))
        engine.reset(emptyList())
        val outcome = engine.start("sys", emptyList()) {}
        assertTrue(outcome is RoundOutcome.Aborted)
        assertTrue((outcome as RoundOutcome.Aborted).message.contains("原地"))
    }

    @Test
    fun `没有轮次上限：20 轮不同调用仍能正常收口`() = runBlocking {
        val calls = (1..20).map { TurnResult("", toolCalls = listOf(AiToolCall("c$it", "list_courses", """{"n":$it}"""))) }
        val runner = ScriptedRunner(calls + TurnResult("收口"))
        val engine = loop(runner, readTools = mapOf("list_courses" to "{}"))
        engine.reset(emptyList())
        val outcome = engine.start("sys", emptyList()) {}
        assertTrue(outcome is RoundOutcome.Done)
        assertEquals(20, (outcome as RoundOutcome.Done).toolRounds)
        assertEquals(21, runner.requests.size)
    }

    @Test
    fun `模型不支持 tools 时降级重试一次并提示`() = runBlocking {
        var notices = 0
        val runner = ScriptedRunner(
            listOf(
                TurnResult("", error = "请求失败（400）：tools is not supported"),
                TurnResult("普通回答"),
            ),
        )
        val engine = loop(runner, onNotice = { notices++ })
        engine.reset(emptyList())
        val outcome = engine.start("sys", emptyList()) {}
        assertTrue(outcome is RoundOutcome.Done)
        assertEquals(1, notices)
        assertTrue(engine.toolsUnsupported)
        // 第二次请求必须不带工具
        assertTrue(runner.requests[1].tools.isEmpty())
    }

    @Test
    fun `上下文溢出时压缩一次再重试，且只重试一次`() = runBlocking {
        var compactions = 0
        val runner = ScriptedRunner(
            listOf(
                TurnResult("", error = "请求失败（400）：maximum context length exceeded"),
                TurnResult("压缩后回答"),
            ),
        )
        val engine = AiToolLoop(
            runner = runner,
            dispatcher = { _, _ -> null },
            actionOf = { ActionResult(null, "", "x") },
            applyAction = { ToolResult.ok("{}") },
            writeToolNames = emptySet(),
            onOverflow = { history ->
                compactions++
                listOf(AiClient.Message("system", "摘要"), AiClient.Message("user", "最近一句"))
            },
        )
        engine.reset(listOf(AiClient.Message("user", "很久以前")))
        val outcome = engine.start("sys", emptyList()) {}
        assertTrue(outcome is RoundOutcome.Done)
        assertEquals(1, compactions)
        assertEquals(2, runner.requests[1].history.size)
        assertNotNull(runner.requests[1].history.first().takeIf { it.role == "system" })
    }

    @Test
    fun `写工具参数不合法时回一条失败，不打断循环`() = runBlocking {
        val runner = ScriptedRunner(
            listOf(
                TurnResult("", toolCalls = listOf(AiToolCall("c1", "delete_course", """{"id":"L1"}"""))),
                TurnResult("那条改不了。"),
            ),
        )
        val engine = AiToolLoop(
            runner = runner,
            dispatcher = { _, _ -> null },
            actionOf = { _ -> ActionResult(null, "", "不是本地课程") },
            applyAction = { ToolResult.ok("{}") },
            writeToolNames = setOf("delete_course"),
        )
        engine.reset(emptyList())
        val outcome = engine.start("sys", emptyList()) {}
        assertTrue(outcome is RoundOutcome.Done)
        assertTrue(runner.requests[1].history.any { it.role == "tool" && it.content.contains("不是本地课程") })
    }

    @Test
    fun `用户取消（Cancelled）如实返回，不产生 Done`() = runBlocking {
        val runner = ScriptedRunner(listOf(TurnResult("半句", cancelled = true)))
        val engine = loop(runner)
        engine.reset(emptyList())
        assertEquals(RoundOutcome.Cancelled, engine.start("sys", emptyList()) {})
    }

    @Test
    fun `真的失败要如实上报，不能悄悄当成空回答`() = runBlocking {
        val runner = ScriptedRunner(listOf(TurnResult("", error = "API Key 无效或已过期")))
        val engine = loop(runner)
        engine.reset(emptyList())
        val outcome = engine.start("sys", emptyList()) {}
        assertTrue(outcome is RoundOutcome.Failed)
        assertFalse((outcome as RoundOutcome.Failed).message.isBlank())
    }

    /* ───────────────── 学习模式：第三个出口（2.2.19）───────────────── */

    @Test
    fun `study_ask 停下来等回答，回答后带着结果继续`() = runBlocking {
        val runner = ScriptedRunner(
            listOf(
                TurnResult(
                    "先说说这个式子里的 x 指什么。",
                    toolCalls = listOf(
                        AiToolCall(
                            "q1",
                            STUDY_ASK,
                            "{\"prompt\":\"sin x / x 在 x 趋近 0 时的极限是多少？\"," +
                                "\"options\":[\"1\",\"0\",\"不存在\"]," +
                                "\"committed\":\"答案是 1。\",\"step\":\"夹逼\"}",
                        ),
                    ),
                ),
                TurnResult("对，就是 1。"),
            ),
        )
        val engine = loop(runner)

        val first = engine.start("sys", emptyList()) {}
        assertTrue(first is RoundOutcome.NeedsAnswer)
        val q = (first as RoundOutcome.NeedsAnswer).question
        assertEquals("q1", q.callId)
        assertEquals(3, q.options.size)
        assertEquals("夹逼", q.step)
        assertTrue(engine.awaitingAnswer)

        val second = engine.resumeWithAnswer("sys", emptyList(), StudyAnswer("1", 0, "约掉")) {}
        assertTrue(second is RoundOutcome.Done)
        assertEquals("对，就是 1。", (second as RoundOutcome.Done).text)
        assertFalse(engine.awaitingAnswer)

        // 回答要以 tool 消息回填，且带上学生自己写的思考
        val wire = engine.snapshot()
        val toolMsg = wire.last { it.role == "tool" }
        assertTrue(toolMsg.content.contains("约掉"))
        assertTrue(toolMsg.content.contains("\"answer\":\"1\""))
    }

    @Test
    fun `同一批里其它工具调用也要有结果，否则下一轮会 400`() = runBlocking {
        val runner = ScriptedRunner(
            listOf(
                TurnResult(
                    "",
                    toolCalls = listOf(
                        AiToolCall("q1", STUDY_ASK, "{\"prompt\":\"1+1?\",\"committed\":\"2\"}"),
                        AiToolCall("c2", "list_courses", "{}"),
                    ),
                ),
                TurnResult("好。"),
            ),
        )
        val engine = loop(runner, readTools = mapOf("list_courses" to "{\"ok\":true}"))
        val first = engine.start("sys", emptyList()) {}
        val q = (first as RoundOutcome.NeedsAnswer).question
        assertEquals(0, q.options.size)   // 没给 options = 自由作答

        engine.resumeWithAnswer("sys", emptyList(), StudyAnswer("2")) { }
        val ids = engine.snapshot().filter { it.role == "tool" }.mapNotNull { it.toolCallId }.toSet()
        assertEquals(setOf("q1", "c2"), ids)
    }

    /**
     * 答案回填之后必须真的能继续（2.2.20 回归）。
     *
     * 这条钉的是 `AiViewModel.finishTurn` 里那个掘坑：2.2.19 收尾时只看
     * `pendingWrites` 就把 `loop` 置空，而 `NeedsAnswer` 不设它 ——
     * 于是学生点「提交回答」时那只 loop 已经没了。
     * `AiToolLoop` 自己的行为是对的（下面两条断言都通过），
     * VM 那一侧的约束写在 `AiViewModel` 的注释里 —— 这里把前提钉住。
     */
    @Test
    fun `答完一题后 loop 仍然可用且能收到下一轮`() = runBlocking {
        val runner = ScriptedRunner(
            listOf(
                TurnResult("", toolCalls = listOf(AiToolCall("q1", STUDY_ASK, "{\"prompt\":\"x?\",\"committed\":\"1\"}"))),
                TurnResult("对。"),
            ),
        )
        val engine = loop(runner)
        assertTrue(engine.start("sys", emptyList()) {} is RoundOutcome.NeedsAnswer)
        // 停在等回答时 `awaitingAnswer` 为真：调用方必须据此保留这只 engine。
        assertTrue(engine.awaitingAnswer)
        val second = engine.resumeWithAnswer("sys", emptyList(), StudyAnswer("1")) {}
        assertEquals("对。", (second as RoundOutcome.Done).text)
        assertEquals(2, runner.requests.size)
    }

    @Test
    fun `study_ask 参数坏掉时回一条错误而不是伪造题目`() = runBlocking {
        val runner = ScriptedRunner(
            listOf(
                TurnResult("", toolCalls = listOf(AiToolCall("q1", STUDY_ASK, "{\"options\":[\"a\",\"b\"]}"))),
                TurnResult("抱歉，再说一遍。"),
            ),
        )
        val engine = loop(runner)
        val outcome = engine.start("sys", emptyList()) {}
        // 没有 prompt → 不构成一道题，循环自己继续跑了第二轮
        assertTrue(outcome is RoundOutcome.Done)
        assertTrue(engine.snapshot().any { it.role == "tool" && it.content.contains("无法解析") })
    }

}
