package cn.edu.sicnu.scnujw.core.ai

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** 一条长期记忆：关于这位学生的一句稳定事实。 */
data class AiMemory(
    val id: String,
    val text: String,
    val createdAt: Long = 0L,
)

/**
 * AI 的长期记忆（2.1.9）。
 *
 * 「记忆」不是聊天记录的别名：聊天记录是逐字存档，记忆是**跨会话可用的事实**，
 * 每一轮都会拼进系统提示词（[AiPrompt.build]）。所以它有两条硬规则：
 *  1. 每条必须短（[MAX_TEXT] 字内），长条目会挤掉真正的对话；
 *  2. 按文字去重 —— 同一条事实每轮被提炼出来一次，不做去重会越攒越多。
 *
 * 每轮回复结束后在后台跑一次提炼（[AiMemoryRefiner]），失败静默、不影响对话。
 */
object AiMemoryStore {

    private const val PREFS = "scnu_prefs"

    /**
     * 键的前缀。真正的键是 `ai_memory_v1/<owner>`（2.2.14）。
     *
     * ## 为什么要按账号隔离
     *
     * 2.2.13 起 AI 强制登录，但记忆一直是**设备级**的：同一个键不分人。
     * 一台设备上 A 同学聊出来的「我是计科 2024 级、想保研、每周三值班」，
     * 会原样注入 B 同学登录后的系统提示词 —— 这是真实的跨账号信息泄露。
     *
     * 现在按 `owner`（云账号 userId）分键。未登录时用 [DEVICE_OWNER]，
     * 因为登录前也可能有写入（AI 页在登录态失效的瞬间）。
     */
    const val KEY = "ai_memory_v1"

    /** 未登录（或拿不到 userId）时使用的 owner。 */
    const val DEVICE_OWNER = "device"

    /** 2.2.14 之前的键：设备级、不分人。读到即迁移给当前账号。 */
    private const val LEGACY_KEY = "ai_memory_v1"

    /** 最多 60 条；再多就该由用户自己清理，而不是无限注入上下文。 */
    const val MAX_ITEMS = 60

    /** 单条上限：一句短句。 */
    const val MAX_TEXT = 40

    /** 某个 owner 的存储键。 */
    fun keyOf(owner: String): String = "$KEY/${owner.ifBlank { DEVICE_OWNER }}"

    /**
     * 首次使用某个 owner 时，把旧的设备级记忆整份搬过来。
     *
     * 只在「新键不存在 且 旧键存在」时搬一次，搬完删旧键 ——
     * 留着旧键会让下一次换账号时又把同一份记忆搬给另一个人，等于没隔离。
     *
     * @return 迁移后的记忆列表（没迁移时就是当前 owner 的列表）。
     */
    fun migrateIfNeeded(ctx: Context, owner: String): List<AiMemory> {
        val prefs = prefs(ctx)
        val target = keyOf(owner)
        val legacyRaw = runCatching { prefs.getString(LEGACY_KEY, null) }.getOrNull()
        if (legacyRaw.isNullOrBlank()) return load(ctx, owner)
        if (runCatching { prefs.getString(target, null) }.getOrNull() != null) {
            // 新键已经有了，旧键是残留：删掉，别再搬给下一个账号
            runCatching { prefs.edit().remove(LEGACY_KEY).apply() }
            return load(ctx, owner)
        }
        val migrated = decode(legacyRaw)
        if (migrated.isEmpty()) {
            runCatching { prefs.edit().remove(LEGACY_KEY).apply() }
            return emptyList()
        }
        runCatching {
            prefs.edit()
                .putString(target, encode(migrated.takeLast(MAX_ITEMS)))
                .remove(LEGACY_KEY)
                .apply()
        }
        return migrated
    }

    fun load(ctx: Context, owner: String): List<AiMemory> = decode(runCatching {
        prefs(ctx).getString(keyOf(owner), null)
    }.getOrNull())

    fun save(ctx: Context, owner: String, memories: List<AiMemory>) {
        runCatching {
            prefs(ctx).edit().putString(keyOf(owner), encode(memories.takeLast(MAX_ITEMS))).apply()
        }
    }

    fun add(
        ctx: Context,
        owner: String,
        text: String,
        now: Long = System.currentTimeMillis(),
    ): List<AiMemory> {
        val merged = merge(load(ctx, owner), listOf(text), now)
        save(ctx, owner, merged)
        return merged
    }

    fun remove(ctx: Context, owner: String, id: String): List<AiMemory> {
        val next = load(ctx, owner).filterNot { it.id == id }
        save(ctx, owner, next)
        return next
    }

    fun clear(ctx: Context, owner: String) {
        runCatching { prefs(ctx).edit().remove(keyOf(owner)).apply() }
    }

    /**
     * 合并新提炼出的事实：
     *  - 规范化（压空白、截断、去空）；
     *  - 已在列表里的（文字相同，忽略首尾与大小写）跳过；
     *  - 结果超过 [MAX_ITEMS] 时丢最早的。
     */
    fun merge(
        existing: List<AiMemory>,
        incoming: List<String>,
        now: Long = System.currentTimeMillis(),
        idOf: () -> String = { "m_" + java.util.UUID.randomUUID().toString().take(8) },
    ): List<AiMemory> {
        val seen = existing.map { normalizeForCompare(it.text) }.toMutableSet()
        var cursor = now
        val additions = ArrayList<AiMemory>()
        incoming.forEach { raw ->
            val text = normalize(raw)
            if (text.isEmpty()) return@forEach
            if (!seen.add(normalizeForCompare(text))) return@forEach
            additions += AiMemory(id = idOf(), text = text, createdAt = cursor)
            cursor += 1 // 同一批的 createdAt 递增，排序稳定
        }
        if (additions.isEmpty()) return existing
        return (existing + additions).takeLast(MAX_ITEMS)
    }

    /** 压空白 + 按 [MAX_TEXT] 截断。 */
    fun normalize(raw: String): String =
        raw.trim().replace(Regex("[ \t\n]+"), " ").take(MAX_TEXT)

    private fun normalizeForCompare(text: String): String = normalize(text).lowercase()

    /** 从模型输出里挖出 JSON 数组；容忍被 ``` 包住、前后有解释文字。 */
    fun parseModelOutput(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val text = raw.trim()
        val start = text.indexOf('[')
        val end = text.lastIndexOf(']')
        if (start < 0 || end <= start) return emptyList()
        val arr = runCatching { JSONArray(text.substring(start, end + 1)) }.getOrNull() ?: return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.optString(i, "").takeIf { it.isNotBlank() } ?: continue
            out += normalize(item)
        }
        return out.distinct()
    }

    internal fun encode(memories: List<AiMemory>): String = JSONArray().also { arr ->
        memories.forEach { m ->
            arr.put(JSONObject().put("id", m.id).put("text", m.text).put("at", m.createdAt))
        }
    }.toString()

    internal fun decode(raw: String?): List<AiMemory> {
        if (raw.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.aiText("id") ?: return@mapNotNull null
            val text = o.aiText("text") ?: return@mapNotNull null
            AiMemory(id = id, text = text, createdAt = o.optLong("at"))
        }
    }

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/**
 * 每轮后台提炼：把最近几轮对话交给模型，让它输出 1–3 条值得长期记住的事实。
 *
 * 三条约束（都踩过或能预见的）：
 *  - **失败静默**：提炼是锦上添花，不能因为提炼失败就弹错误给用户；
 *  - **不阻塞对话**：在 IO 线程另发一次小请求，回复已经显示完了；
 *  - **输出必须是纯 JSON**：提示词里已经要求，但模型仍可能包 ``` 或加解释，
 *    所以解析走 [AiMemoryStore.parseModelOutput] 的宽松提取，而不是直接 `JSONArray(raw)`。
 */
object AiMemoryRefiner {

    /** 送进提炼的最近消息条数：太多会把一次提炼的成本拉高，太少看不出偏好。 */
    private const val RECENT_TURNS = 8

    /**
     * 拼提炼用的用户消息。纯函数，单测可直接覆盖。
     */
    fun buildPrompt(transcript: List<AiMessage>): String {
        val body = transcript
            .filter { it.role == "user" || it.role == "assistant" }
            .takeLast(RECENT_TURNS)
            .joinToString("\n") { m ->
                val who = if (m.role == "user") "学生" else "助手"
                "$who：${m.content.take(400)}"
            }
        return "下面是一段对话：\n\n$body\n\n请提炼值得长期记住的事实。"
    }
}
