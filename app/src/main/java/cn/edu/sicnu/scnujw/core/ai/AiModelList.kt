package cn.edu.sicnu.scnujw.core.ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * `/models` 响应解析与缓存（2.2.4）。
 *
 * 解析放在纯函数里，是因为「四种网关四种形状」这件事只能靠单测钉住：
 *  - OpenAI 系：`{"object":"list","data":[{"id":…}]}`
 *  - Ollama 的 `/v1/models`：同上；但它原生的 `/api/tags` 是 `{"models":[{"name":…}]}`
 *  - 少数网关：裸数组 `[{"id":…}]`
 *  - 个别网关：`{"data":["model-name", …]}`（字符串数组）
 *
 * 坏了就回空列表，绝不抛 —— 拉模型列表失败不该打断「填个模型名登进去」这件事。
 */
object AiModels {

    /** 上限：有的网关一次吐几百个模型，界面选项层会卡。 */
    const val MAX_MODELS = 500

    fun parse(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val text = raw.trim()
        val ids = ArrayList<String>()
        runCatching {
            if (text.startsWith("[")) {
                collect(JSONArray(text), ids)
            } else {
                val root = JSONObject(text)
                val array = root.optJSONArray("data")
                    ?: root.optJSONArray("models")
                    ?: root.optJSONArray("result")
                if (array != null) collect(array, ids)
            }
        }
        return ids
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
            .take(MAX_MODELS)
    }

    private fun collect(array: JSONArray, out: MutableList<String>) {
        for (i in 0 until array.length()) {
            when (val item = array.opt(i)) {
                is JSONObject -> {
                    val id = item.aiString("id")?.takeIf { it.isNotBlank() }
                        ?: item.aiString("name")?.takeIf { it.isNotBlank() }
                        ?: item.aiString("model")?.takeIf { it.isNotBlank() }
                    if (id != null) out += id
                }
                is String -> out += item
                else -> Unit
            }
        }
    }
}

/**
 * 每个 Base URL 拉到的模型清单，本地缓存 24 小时。
 *
 * 键用**规范化后的 Base URL**而不是 configId：同一个网关下面的两份配置共用一个列表，
 * 配置删了重建也不会白拉一次。存 prefs 明文，只有模型名，没有 Key。
 */
object AiModelCache {

    data class Entry(val models: List<String>, val at: Long)

    private const val PREFS = "scnu_prefs"
    private const val KEY = "ai_models_v1"
    private const val TTL_MS = 24L * 60 * 60 * 1000

    fun load(ctx: Context, baseUrl: String): Entry? {
        val key = AiBaseUrl.normalize(baseUrl).ifBlank { return null }
        val map = readMap(ctx) ?: return null
        val obj = map.optJSONObject(key) ?: return null
        val at = obj.optLong("at", 0L)
        val arr = obj.optJSONArray("models") ?: return null
        val models = buildList { for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let(::add) }
        if (models.isEmpty()) return null
        return Entry(models, at)
    }

    fun isFresh(entry: Entry, now: Long = System.currentTimeMillis()): Boolean =
        now - entry.at in 0..TTL_MS

    fun save(ctx: Context, baseUrl: String, models: List<String>) {
        val key = AiBaseUrl.normalize(baseUrl).ifBlank { return }
        val map = readMap(ctx) ?: JSONObject()
        // 最多留 8 个网关，按时间淘汰最旧的：prefs 不适合无限长
        if (map.length() >= 8 && !map.has(key)) {
            val oldest = map.keys().asSequence()
                .minByOrNull { map.optJSONObject(it)?.optLong("at", 0L) ?: 0L }
            if (oldest != null) map.remove(oldest)
        }
        map.put(
            key,
            JSONObject()
                .put("at", System.currentTimeMillis())
                .put("models", JSONArray(models.take(AiModels.MAX_MODELS))),
        )
        runCatching {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY, map.toString()).apply()
        }
    }

    fun clear(ctx: Context, baseUrl: String? = null) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (baseUrl == null) {
            prefs.edit().remove(KEY).apply()
            return
        }
        val map = readMap(ctx) ?: return
        map.remove(AiBaseUrl.normalize(baseUrl))
        prefs.edit().putString(KEY, map.toString()).apply()
    }

    private fun readMap(ctx: Context): JSONObject? = runCatching {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        if (raw.isNullOrBlank()) null else JSONObject(raw)
    }.getOrNull()
}
