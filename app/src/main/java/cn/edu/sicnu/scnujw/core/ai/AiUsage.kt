package cn.edu.sicnu.scnujw.core.ai

import org.json.JSONObject

/**
 * 一次请求的 token 用量（2.2.12）。
 *
 * ## 为什么现在才有
 *
 * 2.2.11 及以前，`AiClient` 把响应里的 `usage` 整个丢掉了 —— 那时候没有任何地方
 * 需要它。2.2.12 要做用量统计（对标 CC Switch），才第一次真正读它。
 *
 * ## 为什么可以拿不到
 *
 * OpenAI 兼容端点里，非流式响应**通常**带 `usage`，但：
 *  - 流式响应只有在请求里带了 `stream_options.include_usage` 时才有；
 *  - 个别自建网关干脆不回。
 *
 * 所以 [null] 是一个正常的取值，界面要能区分「0」和「不知道」——
 * 把「不知道」显示成 0 会让用户以为没花额度。
 */
data class AiUsage(
    val promptTokens: Int,
    val completionTokens: Int,
) {
    val total: Int get() = promptTokens + completionTokens

    companion object {
        /**
         * 从一份完整响应体里读 `usage`。
         *
         * 兼容两套命名：OpenAI 的 `prompt_tokens`/`completion_tokens`，
         * 与部分网关用的 `input_tokens`/`output_tokens`。
         * 只有 `total_tokens` 时按「全部算输出」记 —— 宁可高估也不要漏记，
         * 漏记会让用户以为还有额度、其实已经用超。
         */
        fun of(root: JSONObject?): AiUsage? {
            val usage = root?.optJSONObject("usage") ?: return null
            val prompt = positive(usage, "prompt_tokens").takeIf { it > 0 }
                ?: positive(usage, "input_tokens")
            val completion = positive(usage, "completion_tokens").takeIf { it > 0 }
                ?: positive(usage, "output_tokens")
            if (prompt == 0 && completion == 0) {
                val total = positive(usage, "total_tokens")
                return if (total > 0) AiUsage(0, total) else null
            }
            return AiUsage(prompt, completion)
        }

        /**
         * 从一行 SSE 里读 `usage`。
         *
         * 流式只在**最后一帧**带 usage（且只在 `include_usage` 时）。
         * 返回 null 表示这一帧没有，调用方保留上一份。
         */
        fun ofSseLine(line: String): AiUsage? {
            val trimmed = line.trim()
            if (!trimmed.startsWith("data:")) return null
            val payload = trimmed.removePrefix("data:").trim()
            if (payload.isEmpty() || payload == "[DONE]" || !payload.contains("\"usage\"")) return null
            val root = runCatching { JSONObject(payload) }.getOrNull() ?: return null
            return of(root)
        }

        private fun positive(o: JSONObject, key: String): Int {
            if (!o.has(key) || o.isNull(key)) return 0
            return o.optInt(key, 0).coerceAtLeast(0)
        }
    }
}
