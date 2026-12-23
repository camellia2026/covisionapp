package cn.edu.sicnu.scnujw.core.ai

import org.json.JSONObject
import java.util.TreeMap

/**
 * 工具调用的数据结构与流式累加（2.2.3）。
 *
 * 这一层只做「形状」：声明怎么发给模型、模型的调用怎么收回来、分片怎么拼成完整参数。
 * 具体每个工具干什么在 `core/ai/skill/` 里，执行与审批在 `AiToolLoop` / `AiAction` 里。
 *
 * 为什么累加器要单独抽出来：OpenAI 兼容网关在流式下给 `tool_calls` 的方式**不是一个标准**——
 * 有的首帧就把整个数组给全，有的逐字符给 `arguments` 片段，`index` 也可能缺省。
 * 这几种都得吃下，而且只有流结束（或 `finish_reason` 到了）才能把拼好的参数交出去：
 * 半截的 JSON 解析出来是错的，比没有更糟。
 */

/** 一个工具声明（OpenAI `tools[]` 的一个元素）。 */
data class AiToolDef(
    val name: String,
    val description: String,
    val parameters: JSONObject,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("type", "function")
        .put(
            "function",
            JSONObject()
                .put("name", name)
                .put("description", description)
                .put("parameters", parameters),
        )
}

/** 模型请求的一次工具调用；[arguments] 是**原始字符串**，由调用方决定怎么解析。 */
data class AiToolCall(
    val id: String,
    val name: String,
    val arguments: String,
) {
    /** 回填到 assistant 消息里的 `tool_calls[]` 元素。 */
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("type", "function")
        .put("function", JSONObject().put("name", name).put("arguments", arguments))
}

/** `delta.tool_calls[]` 的一个分片。除 [index] 外每个字段都可能缺。 */
data class ToolCallDelta(
    val index: Int,
    val id: String?,
    val name: String?,
    val arguments: String?,
)

/** 读工具的执行结果。 [error] 只影响提示语，不中断循环 —— 工具失败也要回给模型一句话。 */
data class ToolResult(val content: String, val error: Boolean = false) {
    companion object {
        fun ok(content: String) = ToolResult(content)
        fun fail(content: String) = ToolResult(content, error = true)
    }
}

/* ─────────────────────────── 声明 ─────────────────────────── */

/**
 * 一个参数的定义。只覆盖本端用得到的几种约束：
 * `type`（string / integer / boolean）、`description`、`enum`、`minimum`、`maximum`。
 * 不引入完整 JSON Schema 生成器 —— 多一层抽象换不来任何东西。
 */
fun prop(
    type: String,
    description: String,
    enum: List<String>? = null,
    minimum: Int? = null,
    maximum: Int? = null,
): JSONObject {
    val o = JSONObject().put("type", type).put("description", description)
    if (!enum.isNullOrEmpty()) o.put("enum", org.json.JSONArray().also { arr -> enum.forEach { arr.put(it) } })
    minimum?.let { o.put("minimum", it) }
    maximum?.let { o.put("maximum", it) }
    return o
}

fun toolDef(
    name: String,
    description: String,
    props: Map<String, JSONObject> = emptyMap(),
    required: List<String> = emptyList(),
): AiToolDef {
    val parameters = JSONObject().put("type", "object")
    val properties = JSONObject()
    props.forEach { (k, v) -> properties.put(k, v) }
    parameters.put("properties", properties)
    parameters.put("required", org.json.JSONArray().also { arr -> required.forEach { arr.put(it) } })
    return AiToolDef(name = name, description = description, parameters = parameters)
}

/* ─────────────────────────── 解析 ─────────────────────────── */

/**
 * 把工具参数解析成 JSONObject。
 *
 * 空白、非 JSON、解析出来不是对象 —— 一律 `null`。调用方据此回一条「参数不合法」，
 * 而不是让异常顺着循环往上冒（那会把整轮对话打断）。
 */
fun parseArgs(raw: String?): JSONObject? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null
    return runCatching { JSONObject(text) }.getOrNull()
}

fun parseArgs(call: AiToolCall): JSONObject? = parseArgs(call.arguments)

/* ─────────────────────────── 流式累加 ─────────────────────────── */

/**
 * 按 `index` 把 `delta.tool_calls[]` 的分片拼成完整调用。
 *
 * 规则：
 *  - 首帧通常带 `id` 与 `function.name`，后续帧只带 `function.arguments` 片段；
 *  - 少数网关每帧都给全量（带同一个 index 与完整 arguments），这种情况按「最后一帧为准」，
 *    否则会拼出一个重复的字符串；
 *  - 缺 `index` 的按 0 处理（单调用场景下是常见的省略）。
 *
 * 只在 IO 线程使用，不做额外同步。
 */
class ToolCallAccumulator {

    private class Bucket {
        var id: String? = null
        var name: String? = null
        val args = StringBuilder()
        /** 见过完整 arguments 的帧（整包模式），后续再来的片段不再追加 */
        var sealedArgs = false
    }

    private val buckets = TreeMap<Int, Bucket>()

    fun feed(delta: ToolCallDelta) {
        val bucket = buckets.getOrPut(delta.index.coerceAtLeast(0)) { Bucket() }
        delta.id?.takeIf { it.isNotBlank() }?.let { bucket.id = it }
        delta.name?.takeIf { it.isNotBlank() }?.let { bucket.name = it }
        val piece = delta.arguments ?: return
        if (piece.isEmpty()) return
        // 「整包」判定：本帧的片段自己就是一个完整 JSON 对象，且此前还没收过参数
        val whole = piece.trim().let { it.startsWith("{") && it.endsWith("}") }
        if (whole && runCatching { JSONObject(piece) }.isSuccess) {
            bucket.args.setLength(0)
            bucket.args.append(piece)
            bucket.sealedArgs = true
            return
        }
        if (bucket.sealedArgs) return
        bucket.args.append(piece)
    }

    /** 交出拼好的调用。名字都没有的桶直接丢掉（半截数据没有意义）。 */
    fun finish(): List<AiToolCall> = buckets.entries.mapNotNull { (index, b) ->
        val name = b.name ?: return@mapNotNull null
        val args = b.args.toString().trim().ifEmpty { "{}" }
        AiToolCall(
            id = b.id ?: "call_$index",
            name = name,
            arguments = args,
        )
    }

    fun isEmpty(): Boolean = buckets.isEmpty()
}
