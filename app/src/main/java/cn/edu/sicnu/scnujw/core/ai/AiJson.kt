package cn.edu.sicnu.scnujw.core.ai

import org.json.JSONObject

/**
 * `org.json` 读字符串的小工具：把「JSON null」当成「没有这个值」。
 *
 * Android 平台实现里 `optString(key)` 碰到 `JSONObject.NULL` 会返回**字面量 `"null"`**，
 * 而不是空串；`optString(key, fallback)` 也一样。这会让一份带 `"title": null` 的存档
 * 在界面上显示成「null」，或者让 SSE 里只带 role 的 chunk 变成正文里的 4 个字符。
 * 同一口径在本仓库另外三处（`JwcxkPublicCache`、`TodoStore`、`AiSessionStore`）都踩过。
 *
 * 这两个扩展统一收口：缺键、JSON null、空白、字面量 `"null"` 一律返回 null，
 * 调用方只需再判一次业务上的「空」。
 */
internal fun JSONObject.aiString(key: String, fallback: String? = null): String? {
    if (!has(key) || isNull(key)) return fallback
    val raw = optString(key)
    if (raw == "null") return fallback
    return raw
}

/** 同上，但空白也算没有。 */
internal fun JSONObject.aiText(key: String): String? = aiString(key)?.takeIf { it.isNotBlank() }
