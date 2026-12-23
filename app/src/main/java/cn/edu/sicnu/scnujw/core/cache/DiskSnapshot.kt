package cn.edu.sicnu.scnujw.core.cache

import android.content.Context
import org.json.JSONObject

/**
 * 服务卡首屏用的通用磁盘快照（2.2.5）。
 *
 * 为什么现在才抽这一层：一卡通只有进程内存（60 秒后又要等门户 17–20 秒）、电费的盘缓存没有 TTL、
 * 饮水与淋浴进页仍先转圈。用户的原话是「不要每次查询都要花这么久」—— 需要的只是
 * 「上次的数字先摆上来，再静默刷新」。
 *
 * **刻意不去统一现有缓存**：`ScoreCache`（按学号 / 按天）、`JwcxkPublicCache`（按学期 / LRU）、
 * `PickupParcelCache`（按平台 / 7 天）各自的口径都比一个通用层准确，硬套一层只会把语义搅乱
 * （`CACHE_MODEL.md §0` 已经写明「没有统一的 TTL 框架」是这个项目的现状）。这里只服务下面五处
 * **新增**的快照。
 *
 * 存的是 SharedPreferences 里的一个 JSON 字符串：`{"at":<毫秒>,"json":"<内容>"}`。
 * 内容本身仍由调用方用 `org.json` 序列化 —— 本层不引入 Gson/Retrofit。
 */
object DiskSnapshot {

    /** 一次读盘的结果。`savedAt` 是写入时刻，用来显示「缓存 HH:mm」与判 TTL。 */
    data class Entry(val json: String, val savedAt: Long)

    /** 服务卡快照的常规 TTL。 */
    const val TTL_10_MIN = 10L * 60 * 1000
    const val TTL_30_MIN = 30L * 60 * 1000
    const val TTL_6_HOUR = 6L * 60 * 60 * 1000
    const val TTL_DAY = 24L * 60 * 60 * 1000

    fun read(ctx: Context, prefs: String, key: String): Entry? = runCatching {
        val raw = ctx.getSharedPreferences(prefs, Context.MODE_PRIVATE).getString(key, null)
        if (raw.isNullOrBlank()) return@runCatching null
        val o = JSONObject(raw)
        // `optString` 遇到 JSON null 会返回字面量 "null"（2.2.2 在 AI 侧踩过同一个坑），所以显式判空。
        if (o.isNull("json")) return@runCatching null
        val json = o.optString("json")
        if (json.isBlank()) return@runCatching null
        Entry(json, o.optLong("at", 0L))
    }.getOrNull()

    fun write(ctx: Context, prefs: String, key: String, json: String) {
        runCatching {
            val o = JSONObject().put("at", System.currentTimeMillis()).put("json", json)
            ctx.getSharedPreferences(prefs, Context.MODE_PRIVATE)
                .edit().putString(key, o.toString()).apply()
        }
    }

    /** [key] 为空时清整个文件。 */
    fun clear(ctx: Context, prefs: String, key: String? = null) {
        val e = ctx.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit()
        if (key == null) e.clear() else e.remove(key)
        e.apply()
    }

    /**
     * TTL 判定。未来时间戳（改过系统时间）按「不新鲜」处理，
     * 与 `JwcxkPublicCache.isFresh` 同一口径。
     */
    fun isFresh(entry: Entry, ttlMs: Long, now: Long = System.currentTimeMillis()): Boolean {
        if (entry.savedAt <= 0L) return false
        val age = now - entry.savedAt
        return age >= 0 && age < ttlMs
    }
}
