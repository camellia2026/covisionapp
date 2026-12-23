package cn.edu.sicnu.scnujw.core.ai

import cn.edu.sicnu.scnujw.core.cloud.CloudAppTag
import cn.edu.sicnu.scnujw.core.net.SessionManager
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * OpenAI 兼容的最小客户端。
 *
 * 2.1.9 起支持**真流式**（[chatStream]）与一次性返回（[chat]）两种模式：
 *  - 流式走 SSE：`data: {...}` 逐行读，`[DONE]` 结束，回调把增量交给 UI 逐字上屏；
 *  - 非流式保留给「测试连接」、后台记忆提炼、技能分类（这三处不需要逐字）。
 *
 * 2.2.3 起支持**工具调用**（`tools` / `tool_calls`）：流式下 `tool_calls` 是分片来的，
 * 由 [ToolCallAccumulator] 按 index 拼好；不在这里执行工具，只把结果交给上层循环。
 *
 * 网络层复用 `SessionManager.client` 的连接池，但**单独构造一个带长超时的 client**：
 * 默认 client 的读超时对大模型生成太短，直接改全局会波及教务请求。
 */
object AiClient {

    private const val CONNECT_SECONDS = 15L
    private const val READ_SECONDS = 120L

    private val http by lazy {
        SessionManager.client.newBuilder()
            .connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(READ_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    sealed interface Result {
        /**
         * [usage] 是这次请求的 token 数（2.2.12）。网关没回 `usage` 时为 null ——
         * 那是**正常**情况，不是错误；界面要能区分「0」和「不知道」。
         */
        data class Ok(
            val content: String,
            val model: String,
            val usage: AiUsage? = null,
        ) : Result

        /**
         * 可读的失败原因（已分类）；[fatal] 表示配置本身有问题，重试也没用。
         *
         * [quotaExceeded] 只对官方中转有意义：今天的免费额度用完了。
         * 界面据此画枯花卡，而不是丢一条普通错误。
         */
        data class Fail(
            val message: String,
            val fatal: Boolean = false,
            val quotaExceeded: Boolean = false,
        ) : Result
    }

    /**
     * 一条对话消息。
     *
     * [toolCalls] / [toolCallId] 是 2.2.3 加的：assistant 消息可以带工具调用，
     * `role = "tool"` 的消息必须带 [toolCallId] 才能被后端接受。
     * 这两种消息**只在一轮对话的内存里存在**，不落盘（见 `AiToolLoop` 的说明）：
     * 存档里出现「有 tool_calls 却没有对应 tool 回复」的一对，重进会话必然 400。
     */
    data class Message(
        val role: String,
        val content: String,
        val toolCalls: List<AiToolCall> = emptyList(),
        val toolCallId: String? = null,
        /**
         * 这条消息带的图片附件（2.2.19）。非空时 `content` 会发成 parts 数组
         * （`[{type:"text"},{type:"image_url"}]`），而不是一个字符串。
         *
         * 只存本机路径，不存 base64 —— 内存里的每一份历史副本都背着一串 base64
         * 会让整个会话的内存涨一个数量级，而且压缩已经发生在落盘前。
         */
        val images: List<AiAttachment> = emptyList(),
    ) {
        companion object {
            fun user(text: String) = Message("user", text)
            fun assistant(text: String) = Message("assistant", text)
            fun tool(id: String, text: String) = Message("tool", text, toolCallId = id)
            fun userWithAttachments(text: String, images: List<AiAttachment>) =
                Message("user", text, images = images)
        }
    }

    /**
     * 发一次对话请求。
     *
     * 请求体按 OpenAI Chat Completions 规范，只带必需字段 + 系统提示词；
     * 有工具时才带 `tools` 与 `tool_choice: auto`。
     * 任何非 2xx 都尝试从响应体里挖 `error.message`，挖不到再给状态码。
     *
     * [temperature] 取配置值；[maxTokens] 默认 **不传**（2.2.6：交给服务商的默认上限）。
     * 只有明确要短的三处调用点会传具体值：技能分类 16、压缩摘要 800、取件码解析 200。
     */
    fun chat(
        config: AiConfig,
        history: List<Message>,
        userText: String,
        systemPrompt: String = AiPrompt.SYSTEM,
        tools: List<AiToolDef> = emptyList(),
        temperature: Double = config.temperature,
        maxTokens: Int? = config.maxTokens,
        /**
         * 整个调用的硬上限（毫秒），null = 用 client 自带的读超时（2.2.20）。
         *
         * 为什么不能用协程的 `withTimeout`：这个函数里是阻塞的
         * `execute()`，全程没有挂起点 —— 超时经由 Dispatchers.IO 的线程不会回到协程里。
         * OkHttp 的 `callTimeout` 才会真正把阻塞中的请求掐断。
         */
        callTimeoutMs: Long? = null,
    ): Result {
        if (!config.usable) return Result.Fail("还没有配置可用的接口（Base URL / 模型 / API Key）", fatal = true)

        val body = JSONObject()
            .put("model", config.model)
            .put("messages", buildMessages(systemPrompt, history, userText))
            .put("temperature", temperature)
            // 2.2.6：null 就不写这个字段。不传 ≠ 传 0，网关会用自己的默认上限。
            .also { if (maxTokens != null) it.put("max_tokens", maxTokens) }
            .put("stream", false)
            .also { attachTools(it, tools) }
            .toString()

        val request = okhttp3.Request.Builder()
            .url(config.endpoint(config.endpointUrl()))
            .also { applyAuth(it, config) }
            .addHeader("Content-Type", "application/json")
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull()))
            .build()

        val client = if (callTimeoutMs != null && callTimeoutMs > 0) {
            http.newBuilder().callTimeout(callTimeoutMs, TimeUnit.MILLISECONDS).build()
        } else {
            http
        }
        return try {
            client.newCall(request).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return Result.Fail(
                        classify(resp.code, text),
                        fatal = resp.code in FATAL_CODES,
                        quotaExceeded = isQuotaExceeded(resp.code, text),
                    )
                }
                val content = parseContent(text)
                if (content == null) {
                    Result.Fail("响应格式不认识（可能不是 OpenAI 兼容端点）")
                } else {
                    // 2.2.12：顺手把 usage 读出来，交给调用方记账。读不到不影响这次回答。
                    Result.Ok(content, config.model, AiUsage.of(runCatching { JSONObject(text) }.getOrNull()))
                }
            }
        } catch (e: IOException) {
            Result.Fail(humanNetworkError(e))
        } catch (e: Exception) {
            Result.Fail("请求失败：${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /**
     * 流式对话：逐字回调增量，返回最终文本或失败原因。
     *
     * 协议细节（OpenAI 兼容 SSE）：
     *  - 每行以 `data: ` 开头，内容是 `{"choices":[{"delta":{"content":"..."}}]}`；
     *  - 最后一行 `data: [DONE]`；
     *  - 有的网关会插空行 / `: keep-alive` 注释行，一律跳过；
     *  - `delta.reasoning_content`（DeepSeek-R1 这类推理模型）**不进正文** —— 那是思考过程，
     *    学生要的是答案，把思考混进气泡里会让内容长一倍并且看起来像在自言自语。
     *
     * 取消：调用方拿住返回的 [StreamHandle] 并在「停止」时 [StreamHandle.cancel]。
     * 取消后已生成的部分不丢（[StreamHandle] 的 `onDelta` 已经交付过了），与桌面端一致。
     *
     * @param onDelta 在 **IO 线程**回调，UI 侧负责切回主线程。
     */
    fun chatStream(
        config: AiConfig,
        history: List<Message>,
        userText: String,
        systemPrompt: String,
        tools: List<AiToolDef> = emptyList(),
        onDelta: (String) -> Unit,
    ): StreamHandle = streamMessages(
        config = config,
        messages = history + Message.user(userText),
        systemPrompt = systemPrompt,
        tools = tools,
        onDelta = onDelta,
    )

    /**
     * 同上，但直接吃一份完整的消息列表（含 `role = "tool"` 与带 `tool_calls` 的 assistant）。
     *
     * 工具循环 `AiToolLoop` 走这个入口：它手里已经是一份拼好的 wire 历史，
     * 再拆成「history + userText」只会把 tool 消息挤到末尾去。
     */
    fun streamMessages(
        config: AiConfig,
        messages: List<Message>,
        systemPrompt: String,
        tools: List<AiToolDef> = emptyList(),
        onDelta: (String) -> Unit,
    ): StreamHandle {
        val handle = StreamHandle()
        if (!config.usable) {
            handle.fail("还没有配置可用的接口（Base URL / 模型 / API Key）", isFatal = true)
            return handle
        }

        // 2.2.6：主聊天路径**不再带 max_tokens** —— 之前这里硬写 `config.maxTokens`
        // （默认 1024 且配置页不暴露），所有回答都被软件层在 1024 token 处掐断。
        val body = JSONObject()
            .put("model", config.model)
            .put("messages", buildMessages(systemPrompt, messages, null))
            .put("temperature", config.temperature)
            .also { if (config.maxTokens != null) it.put("max_tokens", config.maxTokens) }
            .put("stream", true)
            // 2.2.12：让网关在最后一帧带上 usage，否则流式对话永远算不出用量。
            // 这是 OpenAI 标准字段，不认它的网关会直接忽略（只剩下不带 usage 的老行为）。
            .put("stream_options", JSONObject().put("include_usage", true))
            .also { attachTools(it, tools) }
            .toString()

        val request = okhttp3.Request.Builder()
            .url(config.endpoint(config.endpointUrl()))
            .also { applyAuth(it, config) }
            .addHeader("Content-Type", "application/json")
            .addHeader("Accept", "text/event-stream")
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull()))
            .build()

        val call = http.newCall(request)
        handle.attach(call)
        handle.start {
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val errBody = resp.body?.string().orEmpty()
                        handle.failWithBody(classify(resp.code, errBody), errBody, resp.code in FATAL_CODES)
                        return@use
                    }
                    val source = resp.body?.source()
                    if (source == null) {
                        handle.fail("响应没有内容")
                        return@use
                    }
                    val sb = StringBuilder()
                    val accumulator = ToolCallAccumulator()
                    while (true) {
                        if (handle.isCancelled) break
                        val line = source.readUtf8Line() ?: break
                        // 2.2.12：usage 只出现在最后一帧，且那一帧没有 choices。
                        // 放在 parseSseLine 之前独立读，避免把它和 delta 解析耦合在一起。
                        if (line.contains("\"usage\"")) {
                            AiUsage.ofSseLine(line)?.let(handle::setUsage)
                        }
                        when (val event = parseSseLine(line)) {
                            is SseEvent.Done -> break
                            is SseEvent.Text -> {
                                sb.append(event.text)
                                onDelta(event.text)
                            }
                            is SseEvent.ToolCalls -> event.deltas.forEach(accumulator::feed)
                            is SseEvent.Finish -> handle.setFinishReason(event.reason)
                            is SseEvent.Error -> {
                                handle.failWithBody(event.message, line, false)
                                return@use
                            }
                            SseEvent.Ignore -> Unit
                        }
                    }
                    // 流结束才交出工具调用：半截的 arguments 解析出来是错的
                    handle.setToolCalls(accumulator.finish())
                    handle.succeed(sb.toString())
                }
            } catch (e: java.io.IOException) {
                // 主动取消会抛 IOException（socket closed）；那是预期路径，不算失败
                if (!handle.isCancelled) handle.fail(humanNetworkError(e))
            } catch (e: Exception) {
                if (!handle.isCancelled) handle.fail("请求失败：${e.javaClass.simpleName}: ${e.message}")
            }
        }
        return handle
    }

    /* ─────────────────────────── 请求体 ─────────────────────────── */

    /**
     * 拼 `messages[]`。
     *
     * - `role = "tool"` 的消息没有 `tool_call_id` 就丢掉：缺了它后端一律 400，
     *   而这种消息只可能来自被裁剪掉的历史（本端不落盘工具消息，正常路径不会出现）；
     * - assistant 消息带工具调用时 `content` 用 `null` 而不是空串 —— DeepSeek 等后端
     *   对 `content: ""` + `tool_calls` 的组合会报参数错误。
     */
    internal fun buildMessages(
        systemPrompt: String,
        history: List<Message>,
        userText: String?,
    ): JSONArray {
        val arr = JSONArray()
        if (systemPrompt.isNotBlank()) {
            arr.put(JSONObject().put("role", "system").put("content", systemPrompt))
        }
        history.forEach { m ->
            if (m.role == "tool" && m.toolCallId == null) return@forEach
            val o = JSONObject().put("role", m.role)
            if (m.content.isEmpty() && m.toolCalls.isNotEmpty() && m.role == "assistant") {
                o.put("content", JSONObject.NULL)
            } else if (m.images.isNotEmpty() && m.role == "user") {
                // 多模态（2.2.19）：这条按 parts 数组发。文本在前、图片在后 ——
                // 官方中转整段透传 messages，上游按 OpenAI 规范读。
                o.put("content", buildParts(m))
            } else {
                o.put("content", m.content)
            }
            if (m.toolCalls.isNotEmpty()) {
                o.put("tool_calls", JSONArray().also { calls -> m.toolCalls.forEach { calls.put(it.toJson()) } })
            }
            m.toolCallId?.let { o.put("tool_call_id", it) }
            arr.put(o)
        }
        if (userText != null) {
            arr.put(JSONObject().put("role", "user").put("content", userText))
        }
        return arr
    }

    /**
     * 把一条带图片的消息拼成 content parts（2.2.19）。
     *
     * 顺序：先文本后图片。多数模型按顺序读，文本在前相当于「先说明这是一张什么图」。
     * 读不出来的图片（文件被删、权限变了）**静默跳过** —— 那不该让整轮请求失败，
     * 最多是模型看不到那张图。
     */
    private fun buildParts(m: Message): JSONArray {
        val parts = JSONArray()
        if (m.content.isNotBlank()) {
            parts.put(JSONObject().put("type", "text").put("text", m.content))
        }
        m.images.forEach { img ->
            AiAttachments.imagePart(img)?.let { parts.put(it) }
        }
        // 一张图都没读出来：退化成纯文本，否则 content 是空数组，网关会报参数错。
        if (parts.length() == 0) {
            parts.put(JSONObject().put("type", "text").put("text", m.content))
        }
        return parts
    }

    /** 有工具才写 `tools` 与 `tool_choice`；空列表时整段不出现（有的后端见到空数组会报错）。 */
    /**
     * 认证：交给 [AiConfig.auth] 决定，不再硬编码 `Authorization: Bearer`。
     *
     * 2.2.4 起支持四种（Bearer / 自定义头 / query 参数 / 不要 Key）。之前三处请求各自
     * 写一行同样的 addHeader，加一种认证就要改三处 —— 现在只有这一处。
     */
    private fun applyAuth(builder: okhttp3.Request.Builder, config: AiConfig) {
        // 官方服务的凭据是云同步的会话 token，不是用户填的 API Key。
        // `AiConfigStore` 在读取官方配置时已经把它塞进 apiKey 字段，
        // 所以这里仍然只认 `config.apiKey` —— 凭据来源的分叉只发生在存储层一处。
        config.auth.headersFor(config.apiKey).forEach { (name, value) ->
            builder.addHeader(name, value)
        }
        // 官方中转要带应用分区（2.2.16）：服务端按 `X-App-Key` 把 token 记到
        // 对应应用的 `ai_usage` 里。不带就成了「手机在问、用量记到桌面端」，
        // 控制台两个应用的 AI 数字都错。自配接口的目标不是我们的服务器，
        // `CloudAppTag.apply` 会原样跳过，不往第三方网关多塞一个我们自己的头。
        if (config.official) CloudAppTag.apply(builder, config.baseUrl)
        // 2.2.5：供应商额外的请求头（opencode 的 x-opencode-session 这类）。
        // 放在认证头之后，允许它覆盖 —— 用户手填的值优先于预设。
        config.extraHeaders.forEach { (name, value) ->
            if (name.isNotBlank() && value.isNotBlank()) builder.header(name, value)
        }
    }

    /**
     * 拉取模型列表（`GET {base}/models`）。失败不抛，交给 UI 决定要不要退回手填。
     *
     * 与 [ping] 的区别：ping 只要「通不通」，这里要把列表读出来。两者共用同一套
     * 认证与错误文案（[classify]），不重复实现错误分类。
     */
    fun fetchModels(config: AiConfig): ModelsResult {
        // 官方服务的模型由服务器按级决定，没有 /models 可拉，也不需要用户选。
        if (config.official) {
            return ModelsResult.Fail("官方服务不需要选择模型：服务器会自动挑可用的一个")
        }
        if (config.baseUrl.isBlank()) {
            return ModelsResult.Fail("先填 Base URL", fatal = true)
        }
        val request = okhttp3.Request.Builder()
            .url(config.endpoint(AiBaseUrl.models(config.baseUrl)))
            .also { applyAuth(it, config) }
            .get()
            .build()
        return try {
            http.newCall(request).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    ModelsResult.Fail(
                        classify(resp.code, text),
                        fatal = resp.code in FATAL_CODES,
                    )
                } else {
                    val models = AiModels.parse(text)
                    if (models.isEmpty()) {
                        ModelsResult.Fail("这个端点没有返回可识别的模型列表，请手动填写模型名")
                    } else {
                        ModelsResult.Ok(models)
                    }
                }
            }
        } catch (e: IOException) {
            ModelsResult.Fail(humanNetworkError(e))
        }
    }

    private fun attachTools(body: JSONObject, tools: List<AiToolDef>) {
        if (tools.isEmpty()) return
        body.put("tools", JSONArray().also { arr -> tools.forEach { arr.put(it.toJson()) } })
        body.put("tool_choice", "auto")
    }

    /** 一条 SSE 行的解析结果。抽成纯函数后可在 JVM 上直接测边界（空行、注释、半截 JSON）。 */
    sealed interface SseEvent {
        data class Text(val text: String) : SseEvent
        data class ToolCalls(val deltas: List<ToolCallDelta>) : SseEvent
        data class Finish(val reason: String) : SseEvent
        data object Done : SseEvent
        data object Ignore : SseEvent
        data class Error(val message: String) : SseEvent
    }

    /**
     * 解析一行 SSE。
     *
     * 注意：半截的 JSON（网络按行读，正常情况下不会给半截）**不报错**，当成 Ignore ——
     * 报错会把一次正常的长回答打断，而漏掉一行最多丢几个字。
     */
    fun parseSseLine(line: String): SseEvent {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return SseEvent.Ignore
        if (trimmed.startsWith(":")) return SseEvent.Ignore // 心跳注释
        if (!trimmed.startsWith("data:")) return SseEvent.Ignore
        val payload = trimmed.removePrefix("data:").trim()
        if (payload.isEmpty()) return SseEvent.Ignore
        if (payload == "[DONE]") return SseEvent.Done
        val obj = runCatching { JSONObject(payload) }.getOrNull() ?: return SseEvent.Ignore
        obj.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }?.let {
            return SseEvent.Error(it)
        }
        val choices = obj.optJSONArray("choices") ?: return SseEvent.Ignore
        if (choices.length() == 0) return SseEvent.Ignore
        val first = choices.optJSONObject(0) ?: return SseEvent.Ignore

        // 先看 finish_reason：工具调用的那一轮，最后一帧往往只有它
        first.aiString("finish_reason")?.takeIf { it.isNotBlank() }?.let {
            return SseEvent.Finish(it)
        }

        val delta = first.optJSONObject("delta") ?: return SseEvent.Ignore
        delta.optJSONArray("tool_calls")?.let { arr ->
            val deltas = (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val fn = o.optJSONObject("function")
                ToolCallDelta(
                    index = if (o.has("index")) o.optInt("index", 0) else 0,
                    id = o.aiText("id"),
                    name = fn?.aiText("name"),
                    arguments = fn?.aiString("arguments"),
                )
            }
            if (deltas.isNotEmpty()) return SseEvent.ToolCalls(deltas)
        }

        // Android 的 org.json 对 JSON null 调 optString 会返回**字面量 "null"**，
        // 于是每个只带 role / 只带 reasoning 的空 chunk 都被拼成 4 个字进气泡
        // （2.2.2 用户反馈的「回复开头一串 null」就是这个）。必须先 isNull 判掉。
        if (delta.isNull("content")) return SseEvent.Ignore
        val text = delta.optString("content", "")
        if (text.isEmpty()) return SseEvent.Ignore
        return SseEvent.Text(text)
    }

    /**
     * 「测试连接」：先 GET `/models`（快、不花钱），失败再发一次最小 chat（1 token）。
     * 401/403 直接判 Key 错，不再浪费时间试第二个。
     */
    fun ping(config: AiConfig): Result {
        // 官方服务不需要 Key（Key 在服务器），只需要云同步登录态 ——
        // 没登录时 apiKey 为空，这里给出的是「去登录」而不是「去填 Key」。
        if (config.official) {
            if (config.baseUrl.isBlank() || config.apiKey.isBlank()) {
                return Result.Fail("登录后即可使用 AI 助手", fatal = true)
            }
            return when (val r = chat(config, emptyList(), "ping", systemPrompt = "", maxTokens = 1)) {
                is Result.Ok -> Result.Ok("连接正常", r.model)
                is Result.Fail -> r
            }
        }
        if (config.baseUrl.isBlank() || config.apiKey.isBlank()) {
            return Result.Fail("Base URL 与 API Key 都要填", fatal = true)
        }
        val probe = okhttp3.Request.Builder()
            .url(config.endpoint(AiBaseUrl.models(config.baseUrl)))
            .also { applyAuth(it, config) }
            .get()
            .build()
        try {
            http.newCall(probe).execute().use { resp ->
                if (resp.isSuccessful) return Result.Ok("连接正常", config.model)
                if (resp.code in FATAL_CODES) {
                    return Result.Fail(classify(resp.code, resp.body?.string().orEmpty()), fatal = true)
                }
            }
        } catch (_: IOException) {
            // /models 不通很常见（有的兼容网关只实现 chat），继续用 chat 探一次
        }
        val minimal = config.copy(maxTokens = 1)
        return when (val r = chat(minimal, emptyList(), "ping", systemPrompt = "")) {
            is Result.Ok -> Result.Ok("连接正常", r.model)
            is Result.Fail -> r
        }
    }

    /** 从响应里取 `choices[0].message.content`；兼容个别网关回 `choices[0].text`。 */
    private fun parseContent(raw: String): String? = runCatching {
        val root = JSONObject(raw)
        val choices = root.optJSONArray("choices") ?: return null
        if (choices.length() == 0) return null
        val first = choices.optJSONObject(0) ?: return null
        val message = first.optJSONObject("message")
        // 同上：JSON null 在 Android 上是 "null" 字符串，不能当正文
        val fromMessage = message?.takeIf { !it.isNull("content") }?.optString("content")
        val content = fromMessage?.takeIf { it.isNotBlank() }
            ?: first.takeIf { !it.isNull("text") }?.optString("text")?.takeIf { it.isNotBlank() }
        content
    }.getOrNull()

    /** 401/403/404 这类是配置问题，重试无意义，UI 应该引导去改配置而不是「再试一次」。 */
    private val FATAL_CODES = setOf(401, 403, 404)

    /**
     * 服务端明确说「上下文超了」。调用方据此触发一次压缩后重试。
     *
     * 各家说法不一：OpenAI 是 `context_length_exceeded`，DeepSeek 是「maximum context length」，
     * 通义/智谱各有措辞。宁可多匹配，也不要让用户看到一句英文报错。
     */
    fun looksLikeContextOverflow(message: String?): Boolean {
        val m = message?.lowercase().orEmpty()
        if (m.isEmpty()) return false
        return listOf(
            "context_length_exceeded",
            "maximum context length",
            "context length",
            "too many tokens",
            "reduce the length",
            "超出最大上下文",
            "上下文长度",
        ).any { m.contains(it) }
    }

    /**
     * 把 HTTP 错误翻成一句人话。
     *
     * 两处细节（都是真实踩过的）：
     *  - `error` 既可能是对象（OpenAI 的 `{error:{message}}`），也可能是**字符串**
     *    （我们自己的中转就是这么写的，见 `routes/ai.ts`）。原来只读对象形态，
     *    于是服务端那句具体原因永远被丢掉，用户只看到「额度用尽」这种笼统说法。
     *  - 官方中转的额度耗尽会带 `code: "ai-quota-exceeded"`，要单独认出来 ——
     *    调用方据此弹出「今天的对话额度用完了」那张卡，而不是让它变成一条普通报错。
     */
    private fun classify(code: Int, body: String): String {
        val root = runCatching { JSONObject(body) }.getOrNull()
        val detail = runCatching {
            root?.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                ?: root?.optString("error")?.takeIf { it.isNotBlank() && it != "null" }
        }.getOrNull()
        if (isQuotaExceeded(code, body)) {
            return detail ?: "今天的免费额度用完了"
        }
        val head = when (code) {
            401 -> "API Key 无效或已过期"
            403 -> "该 Key 无权访问这个模型"
            404 -> "接口地址或模型名不对"
            429 -> "请求过于频繁或额度用尽"
            in 500..599 -> "服务端错误（$code）"
            else -> "请求失败（$code）"
        }
        return if (detail != null) "$head：$detail" else head
    }

    /**
     * 这次失败是不是「今天的免费额度用完了」。
     *
     * 只认服务端明确给的 `code`，不靠 429 猜 —— 429 也可能是频率限制、
     * 也可能是上游的限流，把它们都画成枯花画面会误导用户。
     */
    fun isQuotaExceeded(code: Int, body: String?): Boolean {
        if (code != 429 || body.isNullOrBlank()) return false
        return runCatching {
            JSONObject(body).optString("code") == "ai-quota-exceeded"
        }.getOrDefault(false)
    }

    private fun humanNetworkError(e: IOException): String = when {
        e is java.net.UnknownHostException -> "域名解析失败，检查 Base URL 或网络"
        e is java.net.SocketTimeoutException -> "连接或响应超时"
        e is javax.net.ssl.SSLException -> "TLS 握手失败（证书或中间人代理）"
        else -> "网络错误：${e.javaClass.simpleName}: ${e.message}"
    }
}

/** 拉取模型列表的结果：与 [AiClient.Result] 分开，因为成功时要带回一串 id。 */
sealed interface ModelsResult {
    data class Ok(val models: List<String>) : ModelsResult
    data class Fail(val message: String, val fatal: Boolean = false) : ModelsResult
}

/**
 * 一次流式请求的句柄：取消、以及最终结果的读取。
 *
 * 用 `@Volatile` 而不是 `MutableStateFlow`：这个类在 IO 线程被写入、在主线程被读，
 * 只需要「最后一次写入可见」，不需要背压与订阅（UI 的增量走 `onDelta` 回调）。
 */
class StreamHandle {

    @Volatile
    private var cancelled = false

    @Volatile
    private var error: String? = null

    @Volatile
    internal var rawError: String? = null

    @Volatile
    private var fatal = false

    /** 2.2.14：这次失败是「今天的官方额度用完了」，界面要画枯花卡而不是普通报错。 */
    @Volatile
    private var quotaExceeded = false

    @Volatile
    private var finished = false

    @Volatile
    private var content: String = ""

    @Volatile
    private var toolCalls: List<AiToolCall> = emptyList()

    @Volatile
    private var finishReason: String? = null

    /** 2.2.12：最后一帧上的 token 数；网关没回时为 null。 */
    @Volatile
    private var usage: AiUsage? = null

    private var call: okhttp3.Call? = null

    val isCancelled: Boolean get() = cancelled
    val isFinished: Boolean get() = finished

    fun attach(call: okhttp3.Call) {
        this.call = call
        // 取消可能发生在 attach 之前（用户极快地连点两次），这里补一次
        if (cancelled) call.cancel()
    }

    /** 在 IO 线程执行 [block]。失败不抛给调用方，走 [error]。 */
    internal fun start(block: () -> Unit) {
        Thread {
            runCatching(block)
            finished = true
        }.start()
    }

    internal fun succeed(text: String) {
        content = text
    }

    internal fun fail(message: String, isFatal: Boolean = false) {
        if (cancelled) return
        error = message
        fatal = isFatal
        finished = true
    }

    /** 同 [fail]，额外留下服务端原文 —— 判断「上下文超限」要看正文，而不只是分类后的中文。 */
    internal fun failWithBody(message: String, body: String, isFatal: Boolean = false) {
        rawError = body.take(4000)
        // 只有走到这里才知道原始响应体；`fail()` 那条路径（网络错误等）不可能额度用完
        quotaExceeded = AiClient.isQuotaExceeded(429, body)
        fail(message, isFatal)
    }

    internal fun setToolCalls(calls: List<AiToolCall>) {
        toolCalls = calls
    }

    internal fun setFinishReason(reason: String) {
        finishReason = reason
    }

    internal fun setUsage(value: AiUsage) {
        usage = value
    }

    /** 「停止」按钮：取消连接。已生成的内容照样在 [content] 与 UI 里。 */
    fun cancel() {
        cancelled = true
        call?.cancel()
    }

    val errorMessage: String? get() = error
    val isFatal: Boolean get() = fatal
    val contentText: String get() = content
    val toolCallsText: List<AiToolCall> get() = toolCalls
    val finishReasonText: String? get() = finishReason

    /** 本次流式请求的 token 用量；网关没回 `usage` 时为 null。 */
    val usageValue: AiUsage? get() = usage

    /** 本次失败是否因为官方额度用完（见 [AiClient.isQuotaExceeded]）。 */
    val quotaExceededValue: Boolean get() = quotaExceeded
}
