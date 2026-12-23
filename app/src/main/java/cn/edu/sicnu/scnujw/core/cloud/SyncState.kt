package cn.edu.sicnu.scnujw.core.cloud

import org.json.JSONObject

/**
 * 上次同步时的**内容快照**：`kind:id` → payload 的指纹。
 *
 * ## 为什么必须存这个
 *
 * 差分不能靠「本次 pull 回来的记录」当基线。`pull` 是**增量**的：
 * 第二次同步 `since=<上次rev>` 只会拿到这几分钟里别人改过的东西，
 * 于是「服务端没有这条」对绝大多数记录都成立 —— 结果每次同步都把全量数据重推一遍。
 * 实测就是这个表现：第二轮 `发送 6 条，5 条以服务器为准`，记录数不变但 rev 一直在涨。
 *
 * 桌面端 `sync.ts` 的做法也是本地快照（`doc.snapshots`），原因相同：
 * 只有「本机上次同步时的内容」才能回答「本机这次改了什么」。
 *
 * ## 指纹用内容哈希，不用时间戳
 *
 * `TodoDoc` 的 routine / project / plan progress 没有可靠的内在修改时间。
 * 用时间戳的话，每次导出都得盖一个新时间，等于每次都「改过」。
 * 内容哈希没这个问题：内容没变就是没变。
 */
data class SyncState(
    /** 上次同步拿到的服务端版本号。 */
    val rev: Long = 0,
    /** `kind:id` → payload 指纹。 */
    val fingerprints: Map<String, String> = emptyMap(),
) {
    fun encode(): String = JSONObject()
        .put("rev", rev)
        .put("fp", JSONObject(fingerprints as Map<*, *>))
        .toString()

    companion object {
        val EMPTY = SyncState()

        fun decode(raw: String?): SyncState {
            if (raw.isNullOrBlank()) return EMPTY
            val o = runCatching { JSONObject(raw) }.getOrNull() ?: return EMPTY
            val fpObj = o.optJSONObject("fp")
            val map = LinkedHashMap<String, String>()
            fpObj?.keys()?.forEach { k ->
                fpObj.optString(k).takeIf { it.isNotBlank() }?.let { map[k] = it }
            }
            return SyncState(o.optLong("rev", 0), map)
        }

        // ── 按服务器分开存（2.2.11，2.2.13 提出到这里共用）──────────
        //
        // 换服务器后不能沿用旧状态 —— 那是另一份数据集的版本号与内容快照，
        // 拿它去算差分会把全部本机数据当成「新数据」推上去。
        //
        // 原来这段只在 `CloudViewModel` 里，2.2.13 的账号页也要读它
        // （判断「是不是从没同步过」），两处各写一份早晚会漂移。

        private const val PREFS = "scnu_cloud"

        /**
         * 分桶键 = 服务器 + 应用分区（2.2.16）。
         *
         * 以前只有服务器地址。移动端 2.2.16 把 `X-App-Key` 从 `apf` 改成
         * `covision` 之后，服务端看到的是一份**空的新分区** —— 而本机沿用的还是
         * 旧基线（一堆指纹 + 旧 rev）。差分会把本机每条记录都判成「服务端没有」，
         * 于是全量重推一遍，看起来像同步坏了。
         *
         * 加上 [CloudAppTag.KEY] 之后，换分区等于换一份基线：第一次同步就是
         * 干净的全新开始，和换服务器同一套逻辑。
         */
        private fun keyOf(baseUrl: String): String =
            "state:" + (baseUrl.lowercase() + "|" + CloudAppTag.KEY).hashCode()

        fun load(ctx: android.content.Context, baseUrl: String): SyncState {
            if (baseUrl.isBlank()) return EMPTY
            val prefs = ctx.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            return decode(prefs.getString(keyOf(baseUrl), null))
        }

        fun save(ctx: android.content.Context, baseUrl: String, state: SyncState) {
            if (baseUrl.isBlank()) return
            ctx.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
                .edit().putString(keyOf(baseUrl), state.encode()).apply()
        }

        /** 一条记录的指纹：只看 payload，不看 `updatedAt`（那是我们来盖的）。 */
        fun fingerprintOf(r: CloudRecord): String = fingerprint(r.payloadJson)

        fun fingerprint(payloadJson: String): String =
            Integer.toHexString(payloadJson.hashCode()) + ":" + payloadJson.length
    }
}
