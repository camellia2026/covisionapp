package cn.edu.sicnu.scnujw.core.ai

import cn.edu.sicnu.scnujw.core.ai.skill.AiRouter

/**
 * 一轮对话的编排：发请求 → 收工具调用 → 跑读工具 / 停下来等确认 → 继续。
 *
 * 移植自桌面端 `store.ts` 的 `runLoop`，三处按用户 2.2.3 的要求改了：
 *  1. **不设轮次上限**。退出条件只有：模型不再调工具、要等用户确认、出错、取消、原地打转。
 *     用户随时可以点「停止」。
 *  2. **防打转**改成「同名同参数连续 6 次」才中止，而不是一个总次数上限 ——
 *     正常的多轮查询（先查课表、再看成绩、再查课表）不会被打断。
 *  3. **工具消息只存在内存里**。落盘的只有 user / assistant 正文。
 *     落盘工具消息的话，重进会话会出现「assistant 带 tool_calls 但没有对应 tool 回复」
 *     或反过来的孤儿，任何 OpenAI 兼容后端都会 400。
 *
 * 传输通过 [TurnRunner] 注入，所以整个循环可以在 JVM 上喂脚本化响应做单测，
 * 不依赖网络也不依赖 Android。
 */

/** 一次发给模型的请求。 */
data class TurnRequest(
    val systemPrompt: String,
    /** 完整 wire 历史（含本轮已追加的 tool 消息与带 tool_calls 的 assistant）。 */
    val history: List<AiClient.Message>,
    val tools: List<AiToolDef>,
)

/** 模型的一次响应（流式已经拼好）。 */
data class TurnResult(
    val text: String,
    val toolCalls: List<AiToolCall> = emptyList(),
    val finishReason: String? = null,
    /** 非空表示这一轮请求失败。 */
    val error: String? = null,
    /** 服务端原文（判断「上下文超限」用）。 */
    val rawError: String? = null,
    val cancelled: Boolean = false,
    /** 失败原因是「今天的官方额度用完了」（2.2.14）。 */
    val quotaExceeded: Boolean = false,
)

/** 传输层。真实现是 `AiClient.chatStream`，单测里是脚本化的假实现。 */
fun interface TurnRunner {
    suspend fun run(request: TurnRequest, onDelta: (String) -> Unit): TurnResult
}

/** 读工具的分发：工具名 → 执行器；不存在表示这个工具不可用。 */
fun interface ToolDispatcher {
    suspend fun run(name: String, arguments: String): ToolResult?
}

/** 一条等待确认的写操作。 */
data class PendingWrite(val call: AiToolCall, val action: AiAction)

sealed interface RoundOutcome {
    /** 模型给出了最终回答，这一轮结束。 */
    data class Done(val text: String, val toolRounds: Int) : RoundOutcome

    /** 模型要改数据，等学生逐项确认。 */
    data class NeedsApproval(val pending: List<PendingWrite>) : RoundOutcome

    /**
     * 学习模式下模型出了一道题，停下来等学生回答（2.2.19）。
     *
     * 与 [NeedsApproval] 平行，但语义完全不同：那条是「要我落盘」，这条是「要我开口」。
     * 两者都遵守同一条硬约束 —— **每个 call 都必须有 tool 回复**，
     * 所以学生答完之后调用方必须调 [resumeWithAnswer] 把结果回填，否则模型下一轮会等一个
     * 永远不会来的结果。
     *
     * **没有「放弃这一轮」的出口，是有意的**（2.2.20）。切会话 / 取消时整个 `AiToolLoop`
     * 连 `wire` 一起丢掉 —— `wire` 只在内存里，下一轮 `send()` 从持久化消息重建。
     * 2.2.19 曾有一个 `cancelTurn` 想「回填取消结果再继续跑一轮」，它没有调用点，
     * 而且对 `pending`（待确认写操作）既不回填也不清空就继续发请求 —— 真接上就会踩那个协议坑。
     */
    data class NeedsAnswer(val question: StudyQuestion) : RoundOutcome

    /** 请求失败。[toolsUnsupported] 为真表示这一轮已经降级成纯问答重试过了。 */
    data class Failed(val message: String, val quotaExceeded: Boolean = false) : RoundOutcome

    /** 原地打转 / 上下文仍超限等「主动中止」。 */
    data class Aborted(val message: String) : RoundOutcome

    /** 用户点了停止。 */
    data object Cancelled : RoundOutcome
}

/**
 * 一次对话的循环状态。
 *
 * 生命周期与「一轮问答」对齐：新建 → [start] → 可能停在 [RoundOutcome.NeedsApproval]
 * → 用户确认后 [resume] → 直到 Done/Failed/Aborted。
 */
class AiToolLoop(
    private val runner: TurnRunner,
    private val dispatcher: ToolDispatcher,
    private val actionOf: suspend (AiToolCall) -> ActionResult,
    private val applyAction: suspend (AiAction) -> ToolResult,
    /**
     * 哪些工具名是写操作 —— **由调用方从技能注册表现算**（`writeToolNames(skills)`）。
     *
     * 以前这里是调用方手写的一份 Set，与 `AiActionGate.CHANNEL_WRITE_TOOLS`、
     * 测试里那份副本三处不同步。现在只有 `SkillTool.write` 一个声明点。
     */
    private val writeToolNames: Set<String>,
    /**
     * 工具名 → 「正在读取课表…」。
     *
     * 2.2.15 之前是下面那个 `when (call.name)` 硬编码表，只覆盖 9 个名字，
     * 频道工具永远显示「正在处理…」。改成由注册表回答（`AiSkill.activityOf`）。
     */
    private val activityOf: (String) -> String? = { null },
    private val onToolActivity: (String) -> Unit = {},
    private val onNotice: (String) -> Unit = {},
    /** 上下文溢出时的立即压缩；返回压缩后的历史，返回 null 表示压不了。 */
    private val onOverflow: (suspend (List<AiClient.Message>) -> List<AiClient.Message>?)? = null,
) {

    /** 线上消息（含 tool 消息）。不落盘。 */
    private val wire = ArrayList<AiClient.Message>()

    /** 这一轮累计跑了几次工具（给 UI 显示「已查询 N 次」）。 */
    var toolRounds: Int = 0
        private set

    /** 是否已经确认过模型不支持工具调用（降级为纯问答）。 */
    var toolsUnsupported: Boolean = false

    /** 刚停下来的那批写操作，[resume] 要用。 */
    private var pending: List<PendingWrite> = emptyList()

    /** 刚停下等回答的那道题，[resumeWithAnswer] 要用（2.2.19）。 */
    private var pendingQuestion: StudyQuestion? = null

    private val repeatGuard = AiRouter.RepeatGuard()

    /** 溢出重试只做一次，避免「压缩 → 再超 → 再压」的死循环。 */
    private val overflowRetried = java.util.concurrent.atomic.AtomicBoolean(false)

    fun reset(history: List<AiClient.Message>) {
        wire.clear()
        wire.addAll(history)
        pending = emptyList()
        pendingQuestion = null
        toolRounds = 0
        repeatGuard.reset()
    }

    /** 当前完整历史（含本轮工具往返）。给「压缩」与调试用。 */
    fun snapshot(): List<AiClient.Message> = wire.toList()

    /**
     * 开始一轮。
     *
     * @param onDelta 模型的正文增量（IO 线程）。每一轮都会回调，模型可能先说一句
     *   「我查一下」再调工具 —— 那半句要上屏，不能丢。
     */
    suspend fun start(
        systemPrompt: String,
        tools: List<AiToolDef>,
        onDelta: (String) -> Unit,
    ): RoundOutcome = loop(systemPrompt, tools, onDelta)

    /**
     * 用户处理完待确认的写操作之后继续。
     *
     * **每一个** call 都要回一条 tool 消息，包括被取消的那些 ——
     * 模型看到「有调用没结果」会以为工具卡住了，行为不可预测。
     */
    suspend fun resume(
        systemPrompt: String,
        tools: List<AiToolDef>,
        approvedIds: Set<String>,
        onDelta: (String) -> Unit,
    ): RoundOutcome {
        val batch = pending
        pending = emptyList()
        batch.forEach { item ->
            val result = if (item.call.id in approvedIds) {
                onToolActivity("正在写入：${item.action.label}")
                applyAction(item.action)
            } else {
                ToolResult.ok(
                    """{"ok":false,"cancelled":true,"error":"学生没有确认这条修改，本地数据没有任何变化。"}""",
                )
            }
            wire += AiClient.Message.tool(item.call.id, result.content)
        }
        return loop(systemPrompt, tools, onDelta)
    }

    /**
     * 学生答完题之后继续（2.2.19）。
     *
     * 把回答原样回填成那道题所属 call 的 tool 结果，然后接着跑 ——
     * **判分不在这里做**：模型出题时提交了 `committed` 答案，由它自己对照学生的原话，
     * 决定是往下讲、还是重讲这一步。
     */
    suspend fun resumeWithAnswer(
        systemPrompt: String,
        tools: List<AiToolDef>,
        answer: StudyAnswer,
        onDelta: (String) -> Unit,
    ): RoundOutcome {
        val q = pendingQuestion ?: return loop(systemPrompt, tools, onDelta)
        pendingQuestion = null
        wire += AiClient.Message.tool(q.callId, studyAnswerPayload(q, answer))
        return loop(systemPrompt, tools, onDelta)
    }

    /** 当前是否有题目在等回答。 */
    val awaitingAnswer: Boolean get() = pendingQuestion != null

    /* ─────────────────────────── 主循环 ─────────────────────────── */

    private suspend fun loop(
        systemPrompt: String,
        tools: List<AiToolDef>,
        onDelta: (String) -> Unit,
    ): RoundOutcome {
        while (true) {
            val request = TurnRequest(
                systemPrompt = systemPrompt,
                history = wire.toList(),
                tools = if (toolsUnsupported) emptyList() else tools,
            )
            var result = runner.run(request, onDelta)

            // 服务端说「不支持 tools」：降级重试一次并记住，别每轮都撞墙
            if (result.error != null && !toolsUnsupported && looksLikeToolsUnsupported(result.error)) {
                toolsUnsupported = true
                onNotice("当前模型不支持工具调用，这一轮已降级为普通问答（不能查课表/改待办）。")
                result = runner.run(request.copy(tools = emptyList()), onDelta)
            }

            if (result.cancelled) return RoundOutcome.Cancelled

            // 上下文超限：压一次再重试，只重试一次 —— 压完还超就是真的没救了
            if (result.error != null && onOverflow != null && !overflowRetried.get()) {
                val raw = listOfNotNull(result.error, result.rawError).joinToString(" ")
                if (AiClient.looksLikeContextOverflow(raw)) {
                    val compacted = onOverflow(wire.toList())
                    if (compacted != null) {
                        overflowRetried.set(true)
                        wire.clear()
                        wire.addAll(compacted)
                        onNotice("上下文太长，已把早先的对话压缩成摘要后重试。")
                        continue
                    }
                }
            }

            result.error?.let {
                return RoundOutcome.Failed(it, quotaExceeded = result.quotaExceeded)
            }

            val calls = result.toolCalls
            if (calls.isEmpty()) {
                wire += AiClient.Message.assistant(result.text)
                return RoundOutcome.Done(result.text, toolRounds)
            }

            // 模型带了工具调用：先把它的正文（可能为空）与调用记下来
            wire += AiClient.Message(
                role = "assistant",
                content = result.text,
                toolCalls = calls,
            )
            toolRounds++

            // 学习模式的提问（2.2.19）：它是第三个出口，既不是读也不是写。
            // 放在读写分流之前 —— 否则它会被当成读工具「执行」，而它根本没有执行器。
            calls.firstOrNull { it.name == STUDY_ASK }?.let { call ->
                val q = parseStudyQuestion(call.id, call.arguments)
                if (q != null) {
                    // 同一轮里如果还有别的工具调用，它们也要有 result，否则下一轮 400。
                    // 学习模式只允许一次问一题，其余一律按「同一批里已经被这一题取代」回填。
                    calls.filter { it.id != call.id }.forEach { other ->
                        wire += AiClient.Message.tool(
                            other.id,
                            """{"ok":false,"error":"这一轮先回答上面那个问题，其余工具调用已跳过。"}""",
                        )
                    }
                    pendingQuestion = q
                    return RoundOutcome.NeedsAnswer(q)
                }
                // 参数坏了：回一条错误让它自己修，别猜一个题目出来给学生看。
                wire += AiClient.Message.tool(
                    call.id,
                    """{"ok":false,"error":"study_ask 的参数无法解析：至少要有一个非空的 prompt。"}""",
                )
                calls.filter { it.id != call.id }.forEach { other ->
                    wire += AiClient.Message.tool(other.id, """{"ok":false,"error":"本轮跳过"}""")
                }
                continue
            }

            // 先按名字分成写/读两类；**不能**用「执行器存不存在」来判 —— 那会把读工具真跑一遍
            val writeCalls = calls.filter { isWriteTool(it.name) }
            val readCalls = calls.filterNot { isWriteTool(it.name) }

            // 读工具：顺序执行，结果逐条回填
            var aborted: RoundOutcome? = null
            for (call in readCalls) {
                if (repeatGuard.record(call.name, call.arguments)) {
                    aborted = RoundOutcome.Aborted(
                        "模型在原地重复同一个调用（${call.name}），已中止这一轮。",
                    )
                    break
                }
                onToolActivity(activityLabel(call.name))
                val outcome = dispatcher.run(call.name, call.arguments)
                val content = outcome?.content
                    ?: """{"ok":false,"error":"工具 ${call.name} 在本次对话里不可用。"}"""
                wire += AiClient.Message.tool(call.id, content)
            }
            aborted?.let { return it }
            if (writeCalls.isEmpty()) continue

            // 写工具：转成待确认的操作，停下来等学生
            val actions = ArrayList<PendingWrite>()
            for (call in writeCalls) {
                val parsed = actionOf(call)
                if (!parsed.ok) {
                    wire += AiClient.Message.tool(
                        call.id,
                        """{"ok":false,"error":"${parsed.error?.replace("\"", "'")}"}""",
                    )
                    continue
                }
                actions += PendingWrite(call, parsed.action!!)
            }
            if (actions.isEmpty()) continue
            pending = actions
            return RoundOutcome.NeedsApproval(actions)
        }
    }

    /* ─────────────────────────── 辅助 ─────────────────────────── */

    private fun isWriteTool(name: String): Boolean = name in writeToolNames

    private fun activityLabel(name: String): String =
        activityOf(name)?.takeIf { it.isNotBlank() } ?: "正在处理…"

    /**
     * 有的兼容服务不支持 `tools`，会在请求体校验时返回 400。第一次遇到就降级，
     * 并记住这个决定（换配置时由调用方重置）。
     */
    private fun looksLikeToolsUnsupported(error: String?): Boolean {
        val e = error?.lowercase().orEmpty()
        if (e.isEmpty()) return false
        if (AiClient.looksLikeContextOverflow(error)) return false
        return e.contains("400") && (
            e.contains("tool") || e.contains("function") || e.contains("unsupported") || e.contains("not support")
            ) || e.contains("does not support tool") || e.contains("不支持工具")
    }
}
