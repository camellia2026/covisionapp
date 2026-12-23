package cn.edu.sicnu.scnujw.core.ai

/**
 * AI 助手的一个接口配置（OpenAI 兼容：`{baseUrl}/chat/completions`）。
 *
 * 字段收敛到「够对接绝大多数兼容端点」：Base URL、模型、Key、系统提示词、温度、最大 tokens。
 * 非敏感字段（除 [apiKey]）可以明文落盘；[apiKey] 一律走 [cn.edu.sicnu.scnujw.core.auth.SecureStore]
 * （AndroidKeyStore AES/GCM，与 CAS 票据同一套），**不写日志、不进导出、不参与任何上报**。
 */
data class AiConfig(
    val id: String,
    val name: String,
    /** 规范化后的 Base URL（无尾斜杠；不带 `/chat/completions`）。 */
    val baseUrl: String,
    val model: String,
    /**
     * 供应商预设 id（2.2.4）。只影响**认证头**与界面上的分组/预填，
     * 不影响请求地址 —— 地址永远以 [baseUrl] 为准，用户可以随手改成自建网关。
     *
     * 2.2.3 及以前的存档没有这个字段，读出来是 "custom"，行为与以前完全一致。
     */
    val providerId: String = AiProviders.CUSTOM_ID,
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    val temperature: Double = 0.7,
    /**
     * 单次回答的输出上限（2.2.6 起默认 **null = 不设限**，由服务商按自己的默认值处理）。
     *
     * 为什么改成可空：2.2.5 及以前固定发 `max_tokens: 1024`，配置页又不暴露这一项，
     * 结果就是「回答在 1024 token 处被软件层掐断」，而用户以为是模型能力不行。
     * 现在只有**明确要短**的三处传具体值：技能分类 16、压缩摘要 800、取件码解析 200。
     * 代价：不传时服务商的默认上限各不相同，个别网关默认很低会让长回答中途截断 ——
     * 那是服务商侧的口径，App 不再替他猜。
     */
    val maxTokens: Int? = null,
    /**
     * 除 Key 之外的额外请求头（2.2.5）。目前只有 opencode 需要（`x-opencode-session`）。
     * 与 Key 一样**只在请求时使用**，落盘在配置 JSON 里（不含凭据语义，但可能是私有 token，
     * 所以不进日志、不进导出）。
     */
    val extraHeaders: Map<String, String> = emptyMap(),
    /** 只在内存里持有明文；落盘走 [AiConfigStore] 的加密列。 */
    val apiKey: String = "",
) {
    /** 该供应商当前的认证方式。未知 id 走 Bearer（与 2.2.3 之前一致）。 */
    val auth: AiAuth get() = AiProviders.byId(providerId).auth

    /** 供应商预设本身；`hosted` / `chatPath` 等决定地址怎么拼。 */
    val provider: AiProvider get() = AiProviders.byId(providerId)

    /**
     * 官方服务（2.2.12）：Key 不在本机，模型由服务器决定，
     * 唯一的前提是**云同步已登录**。
     */
    val official: Boolean get() = providerId == AiProviders.OFFICIAL_ID

    /** 认证方式决定 Key 是不是必填：本地 Ollama 与官方服务都不需要用户填 Key。 */
    val needsKey: Boolean
        get() = auth.kind != AiAuth.Kind.NONE && auth.kind != AiAuth.Kind.CLOUD_TOKEN

    /**
     * 条件齐了才允许发起请求（不需要 Key 的供应商只看地址与模型）。
     *
     * 官方服务稍特殊：用户不填模型（服务器按级覆盖），所以只校验地址。
     */
    val usable: Boolean
        get() = when {
            official -> baseUrl.isNotBlank()
            else -> baseUrl.isNotBlank() && model.isNotBlank() && (apiKey.isNotBlank() || !needsKey)
        }

    /**
     * [baseUrl] 背后的实际请求地址。
     *
     * 官方服务走 `/api/ai/chat`（我们自己的中转），其余走
     * `{base}/chat/completions`（OpenAI 兼容通行约定）。
     */
    fun endpointUrl(): String {
        val path = chatPath ?: return AiBaseUrl.chatCompletions(baseUrl)
        // 不能用 `AiBaseUrl.normalize` 再拼路径：它会给「只有域名」的地址补 `/v1`
        // （那是 OpenAI 兼容端点的通行约定），拼到 `/api/ai/chat` 前面就变成
        // `https://host/v1/api/ai/chat` —— 一个 404。中转的地址就是纯主机。
        val host = baseUrl.trim().trimEnd('/')
            .removeSuffix("/chat/completions")
            .trimEnd('/')
        val withScheme = if (host.startsWith("http://", true) || host.startsWith("https://", true)) {
            host
        } else {
            "https://$host"
        }
        return withScheme + path
    }

    /** 该端点特有的路径；null 表示用默认的 `/chat/completions`。 */
    val chatPath: String? get() = provider.chatPath

    /** 把 Key 拼进地址（只有 query 认证的供应商会改地址，其余原样）。 */
    fun endpoint(url: String): String = auth.decorateUrl(url, apiKey)

    /** 脱敏后的 Key，用于回显：`sk-****cdef`。空 Key 回显「未设置」。 */
    val maskedKey: String
        get() = when {
            apiKey.isBlank() -> "未设置"
            apiKey.length <= 8 -> "****"
            else -> apiKey.take(3) + "****" + apiKey.takeLast(4)
        }

    companion object {
        /**
         * 2.1.9 起**不再使用**：系统提示词由 `core/ai/AiPrompt.SYSTEM` 内置。
         * 字段与常量保留只为兼容旧配置的读写（读到就忽略），不做数据迁移。
         */
        const val DEFAULT_SYSTEM_PROMPT =
            "你是四川师范大学学生的学业助手。回答要具体、简洁，不确定时直接说不确定。"
    }
}

/**
 * Base URL 规范化：
 *  - 去首尾空白与尾斜杠；
 *  - 允许用户直接粘贴带 `/chat/completions` 的完整地址（很多人从文档里复制的就是这个），
 *    这里把它剥回 base；
 *  - 没写协议时补 `https://`；
 *  - 只写域名（如 `api.deepseek.com`）时补 `/v1` —— 这是 OpenAI 兼容端点的通行约定，
 *    用户仍可显式写完整路径来覆盖。
 */
object AiBaseUrl {

    fun normalize(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return ""
        if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) {
            s = "https://$s"
        }
        s = s.trimEnd('/')
        // 用户粘的是完整端点：回到 base
        s = s.removeSuffix("/chat/completions")
        s = s.trimEnd('/')
        // 只写了根域名：补 /v1（已是 /v1、/v3、/openai 之类路径就原样保留）
        val schemeEnd = s.indexOf("://") + 3
        val rest = s.substring(schemeEnd)
        if (!rest.contains('/')) s = "$s/v1"
        return s
    }

    /** 最终请求地址。 */
    fun chatCompletions(baseUrl: String): String = normalize(baseUrl) + "/chat/completions"

    /** 「测试连接」用：多数兼容端点都实现 `/models`；没实现时由调用方退回一次最小 chat 请求。 */
    fun models(baseUrl: String): String = normalize(baseUrl) + "/models"
}
