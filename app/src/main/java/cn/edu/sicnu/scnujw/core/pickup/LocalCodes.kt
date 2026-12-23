package cn.edu.sicnu.scnujw.core.pickup

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * App 自己记下来的取件码（2.2.5）。两个来源，同一套存储格式：
 *
 *  - **[Source.NOTIFY]**：通知监听解析出来的（`PickupNotifyListener`）。覆盖全部六家，
 *    是拼多多 / 抖音 / 得物唯一能拿到码的路子。
 *  - **[Source.MANUAL]**：用户自己粘贴的一条（驿站短信、纸质小票、朋友转发）。
 *
 * 两者分开存、分开清：用户关掉「AI 解析取件码」或撤销通知使用权时，
 * 不该把手输的那几条一起带走。
 *
 * 边界（刻意如此）：
 *  - **只存「平台 + 码 + 地点 + 时间」四项**，通知原文一个字不存（用户确认的口径）；
 *  - **不读短信、不申请短信权限**；
 *  - 全部在本机 `SharedPreferences`，不上报、不参与统计、不写诊断日志；
 *  - 退出登录**不清**（这是本机的取件记录，不是会话数据）。
 */
object LocalCodes {

    enum class Source(val prefs: String) {
        NOTIFY("scnu_pickup_notify"),
        MANUAL("scnu_pickup_manual"),
    }

    /** 一台设备最多记这么多条；驿站码本来就用完即弃，再多说明没人清。 */
    const val MAX = 50

    data class Entry(
        val platform: String,
        val code: String,
        val place: String,
        val addedAt: Long,
        val source: Source = Source.MANUAL,
    ) {
        /** 展示去重键：同一平台下同一个码只留一条。 */
        val key: String get() = platform + "|" + code.trim().uppercase()
    }

    fun load(ctx: Context, source: Source): List<Entry> {
        val raw = runCatching {
            ctx.getSharedPreferences(source.prefs, Context.MODE_PRIVATE).getString("entries", null)
        }.getOrNull()
        return decode(raw, source)
    }

    /**
     * 两个来源合在一起（界面用）。
     *
     * **跨桶去重**（2.2.17）：同一个码从通知进一次、又被手动记一次时，
     * 两桶各有一条。以前这里直接相加，界面上就出现两行一模一样的码，
     * AI 的「取件码」技能也会把它念两遍。现在按 [Entry.key] 只留最新的一条。
     *
     * 兜底放在读侧而不是只放在写侧，是因为存量数据已经在用户手机里了 ——
     * 只改 [add] 管不到升级前就已经重复的那些行。
     */
    fun loadAll(ctx: Context): List<Entry> =
        (load(ctx, Source.NOTIFY) + load(ctx, Source.MANUAL))
            .sortedByDescending { it.addedAt }
            .distinctBy { it.key }

    fun ofPlatform(ctx: Context, platform: String): List<Entry> =
        loadAll(ctx).filter { it.platform == platform }

    /**
     * 追加一条。同一个码重复出现时**覆盖旧值并刷新时间**（驿站重发通知很常见），
     * 超过 [MAX] 时丢最旧的一条。
     */
    fun add(ctx: Context, entry: Entry): List<Entry> {
        val code = entry.code.trim()
        if (code.isEmpty()) return load(ctx, entry.source)
        val normalized = entry.copy(
            code = code,
            place = entry.place.trim(),
            addedAt = System.currentTimeMillis(),
        )
        // 2.2.17：**两桶都清**，再写进本条所属的那一桶。
        // 只清自己那桶的话，同一个码会在另一桶里留一份影子 ——
        // 列表与 AI 技能各念一遍，删也删不干净。
        Source.entries.forEach { src ->
            val current = load(ctx, src)
            val kept = current.filterNot { it.key == normalized.key }
            when {
                src != entry.source ->
                    if (kept.size != current.size) write(ctx, src, kept)
                else ->
                    write(ctx, src, (kept + normalized).sortedByDescending { it.addedAt }.take(MAX))
            }
        }
        return load(ctx, entry.source)
    }

    /**
     * 删一条。**两个桶都删**（2.2.17）。
     *
     * 原来只删 `entry.source` 那一桶 —— 同一个码在另一桶还有一份时，
     * 用户点一次删除只掉一行，另一行留在列表里，看起来像「删除没生效」。
     */
    fun remove(ctx: Context, entry: Entry): List<Entry> {
        Source.entries.forEach { src ->
            val current = load(ctx, src)
            val kept = current.filterNot { it.key == entry.key }
            if (kept.size != current.size) write(ctx, src, kept)
        }
        // 必须返回**两桶合并**后的结果：界面上那份列表就是 `loadAll` 来的，
        // 只返回 entry.source 这一桶会让另一桶的条目从列表里消失（2.2.17 修）。
        return loadAll(ctx)
    }

    /**
     * 清空某一桶。返回**两桶合并**后的结果（不是空列表）。
     *
     * 2.2.17 修：「清空手动录入」的调用方把返回值直接塞进界面那份合并列表，
     * 返回 `emptyList()` 会让通知来源的条目跟着从列表里消失 —— 而对话框上
     * 写的是「只清手动记的那几条」。数据没丢，但看起来像丢了，刷新页面才回来。
     */
    fun clear(ctx: Context, source: Source): List<Entry> {
        ctx.getSharedPreferences(source.prefs, Context.MODE_PRIVATE).edit().remove("entries").apply()
        return loadAll(ctx)
    }

    /** 某个平台到件后可以整批清掉（例：一次取完）。 */
    fun clearPlatform(ctx: Context, platform: String) {
        Source.entries.forEach { src ->
            val next = load(ctx, src).filterNot { it.platform == platform }
            write(ctx, src, next)
        }
    }

    private fun write(ctx: Context, source: Source, entries: List<Entry>) {
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(
                JSONObject()
                    .put("platform", e.platform)
                    .put("code", e.code)
                    .put("place", e.place)
                    .put("addedAt", e.addedAt),
            )
        }
        runCatching {
            ctx.getSharedPreferences(source.prefs, Context.MODE_PRIVATE)
                .edit().putString("entries", arr.toString()).apply()
        }
    }

    internal fun decode(raw: String?, source: Source): List<Entry> {
        if (raw.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val code = o.optString("code").trim()
            if (code.isEmpty()) return@mapNotNull null
            Entry(
                platform = o.optString("platform").ifBlank { "unknown" },
                code = code,
                place = o.optString("place"),
                addedAt = o.optLong("addedAt", 0L),
                source = source,
            )
        }.distinctBy { it.key }.sortedByDescending { it.addedAt }
    }
}
