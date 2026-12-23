package cn.edu.sicnu.scnujw.core.update

import org.json.JSONArray
import org.json.JSONObject

/**
 * 服务端下发的应用内通知（`notices.json`）。
 *
 * 与更新清单分开：`notices.json` 可以在不发新版 APK 的情况下随时增删；
 * 通知只按本机 `versionCode` 过滤，不上报设备号/学号。
 *
 * 字段（除 id/title/body 外均可省）：
 * ```json
 * {
 *   "notices": [{
 *     "id": "2026-11-08-test",
 *     "title": "2.0 测试通知",
 *     "body": "正文",
 *     "level": "info",                 // info | warn
 *     "targetVersionCodes": [20],      // 省略或空数组 = 所有版本
 *     "publishedAt": 1794137376,       // epoch 秒，仅用于排序
 *     "expiresAt": 0,                  // epoch 秒；0 = 不过期
 *     "actionLabel": "去反馈",
 *     "actionUrl": "https://…"         // 仅接受 https
 *   }]
 * }
 * ```
 */
data class AppNotice(
    val id: String,
    val title: String,
    val body: String,
    val level: String = "info",
    val targetVersionCodes: List<Long> = emptyList(),
    val publishedAt: Long = 0L,
    val expiresAt: Long = 0L,
    val actionLabel: String? = null,
    val actionUrl: String? = null,
) {
    /** 空目标列表 = 所有版本；否则只发给列出的 versionCode。 */
    fun targets(versionCode: Long): Boolean =
        targetVersionCodes.isEmpty() || versionCode in targetVersionCodes

    fun isActive(nowSeconds: Long): Boolean =
        expiresAt <= 0L || nowSeconds < expiresAt

    companion object {
        /** 通知文件上限：正常几 KB；超过按异常处理，不把大块文本读进内存。 */
        const val MAX_BYTES = 64 * 1024

        private const val MAX_TITLE = 120
        private const val MAX_BODY = 4000
        private const val MAX_ID = 64
        private const val MAX_ACTION_LABEL = 24
        private const val MAX_ACTION_URL = 2048

        /** 解析 `{"notices":[]}` 或直接一个数组；坏条目跳过，不让一条脏数据拖垮整批通知。 */
        fun parseList(json: String): List<AppNotice> {
            val array = runCatching {
                val root = JSONObject(json)
                root.opt("notices") as? JSONArray
            }.getOrNull()
                ?: runCatching { JSONArray(json.trim()) }.getOrNull()
                ?: return emptyList()

            val out = ArrayList<AppNotice>(array.length())
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val id = o.optString("id").trim().take(MAX_ID)
                val title = o.optString("title").trim().take(MAX_TITLE)
                val body = o.optString("body").trim().take(MAX_BODY)
                if (id.isBlank() || title.isBlank() || body.isBlank()) continue

                val targets = o.optJSONArray("targetVersionCodes")?.let { arr ->
                    (0 until arr.length()).mapNotNull { index ->
                        arr.optLong(index, 0L).takeIf { it > 0L }
                    }
                }.orEmpty()

                val actionUrl = o.optString("actionUrl").trim()
                    .takeIf { it.startsWith("https://") }
                    ?.take(MAX_ACTION_URL)

                out += AppNotice(
                    id = id,
                    title = title,
                    body = body,
                    level = if (o.optString("level").trim().lowercase() == "warn") "warn" else "info",
                    targetVersionCodes = targets,
                    publishedAt = o.optLong("publishedAt", 0L),
                    expiresAt = o.optLong("expiresAt", 0L),
                    actionLabel = o.optString("actionLabel").trim()
                        .takeIf { it.isNotBlank() }
                        ?.take(MAX_ACTION_LABEL),
                    actionUrl = actionUrl,
                )
            }
            return out
        }

        /** 过滤目标版本 + 有效期，按发布时间从新到旧排序。纯函数，JVM 单测覆盖。 */
        fun activeFor(
            notices: List<AppNotice>,
            versionCode: Long,
            nowSeconds: Long,
        ): List<AppNotice> = notices
            .filter { it.targets(versionCode) && it.isActive(nowSeconds) }
            .sortedWith(
                compareByDescending<AppNotice> { it.publishedAt }
                    .thenByDescending { it.id },
            )
    }
}
