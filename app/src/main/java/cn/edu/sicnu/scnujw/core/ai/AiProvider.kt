package cn.edu.sicnu.scnujw.core.ai

import java.util.Locale
import java.net.URLEncoder

/**
 * 认证方式：唯一决定「Key 放在哪个头（或哪个 query 参数）里」。
 *
 * 之所以要做成数据而不是几个 if：各家兼容网关的差异几乎全在这一处 ——
 * OpenAI / DeepSeek / 通义 / 智谱 / Kimi / 硅基流动 / 方舟都是 `Authorization: Bearer`，
 * 少数自建网关要 `api-key` 或 `x-api-key`，本地 Ollama 干脆不要 Key。
 * 把这层差异收成一个值对象，`AiClient` 里就只剩一句 `headers.forEach { addHeader }`。
 */
data class AiAuth(
    val kind: Kind = Kind.BEARER,
    /** [Kind.HEADER] 时的头名。 */
    val header: String = "Authorization",
    /** [Kind.BEARER] 固定 `Bearer `；[Kind.HEADER] 可自定义前缀（Azure 一类是空串）。 */
    val prefix: String = "Bearer ",
    /** [Kind.QUERY] 时的参数名。 */
    val queryParam: String? = null,
) {
    enum class Kind {
        BEARER,
        HEADER,
        QUERY,
        NONE,

        /**
         * 官方服务（2.2.12）：`Authorization: Bearer <云同步会话 token>`。
         *
         * 与 [BEARER] 的区别只在**凭据从哪来**：BEARER 读 [AiConfig.apiKey]（用户自己填的），
         * CLOUD_TOKEN 读 `CloudSessionStore` 里那个后端登录态。上游供应商真正的 Key
         * 只有服务器知道，App 从头到尾没见过，也不该见。
         *
         * 之所以做成一种 [Kind] 而不是在主流程里写 `if (providerId == "official")`：
         * 认证方式本来就是这个值对象唯一负责的事，见类注释。
         */
        CLOUD_TOKEN,
    }

    /**
     * 该带的请求头。纯函数（不碰 OkHttp），JVM 可直接覆盖。
     *
     * Key 为空时**不加任何认证头** —— 本地 Ollama 就是这样用的；
     * 同时也不会平白发一个 `Authorization: Bearer ` 让网关报 401。
     */
    fun headersFor(key: String): Map<String, String> {
        if (kind == Kind.NONE || key.isBlank()) return emptyMap()
        return when (kind) {
            Kind.BEARER -> mapOf("Authorization" to "Bearer $key")
            Kind.HEADER -> mapOf(header to prefix + key)
            Kind.QUERY -> emptyMap()
            Kind.NONE -> emptyMap()
            // 与 BEARER 发同一个头；区别在 `key` 的来源由调用方决定（云同步 token）
            Kind.CLOUD_TOKEN -> mapOf("Authorization" to "Bearer $key")
        }
    }

    /** [Kind.QUERY] 时把 Key 拼进 URL；其余原样返回。 */
    fun decorateUrl(url: String, key: String): String {
        if (kind != Kind.QUERY || key.isBlank()) return url
        val name = queryParam ?: "key"
        val encoded = runCatching { URLEncoder.encode(key, "UTF-8") }.getOrDefault(key)
        val sep = if (url.contains('?')) '&' else '?'
        return "$url$sep$name=$encoded"
    }
}

/**
 * 一个供应商预设（对标 CC Switch 的 provider profile）。
 *
 * 字段刻意少：[baseUrl] 是**可直接用**的地址（已经过 [AiBaseUrl.normalize]），
 * [models] 只是「拉不到 /models 时的候选」，**不是白名单** —— 用户可以填任何模型名。
 * 各家兼容端点改版频繁，把模型名当事实写死是最容易过时的一种做法。
 */
data class AiProvider(
    val id: String,
    val label: String,
    val baseUrl: String,
    val auth: AiAuth = AiAuth(),
    val models: List<String> = emptyList(),
    val supportsModelList: Boolean = true,
    /** 端点在本机回环上：决定要不要提示明文 http。 */
    val local: Boolean = false,
    /**
     * 这家除了 Key 还要**额外请求头**（2.2.5）。为真时配置页会显示一个可编辑的
     * 「额外请求头」字段。目前只有 opencode（要求 `x-opencode-session`）。
     */
    val needsExtraHeaders: Boolean = false,
    /** 额外请求头的提示原文；空则不给提示。 */
    val extraHeadersHint: String? = null,
    val docsUrl: String? = null,
    /**
     * 非 `/chat/completions` 的端点路径（2.2.12）。
     *
     * 目前只有官方服务用得到：它是我们自己的中转，路径是 `/api/ai/chat` 而不是
     * 各家兼容网关统一的 `/v1/chat/completions`。写成字段而不是在主流程里
     * 判 id，是因为「地址长什么样」本来就该由供应商定义决定。
     */
    val chatPath: String? = null,
    /**
     * 由我们自己托管（2.2.12）。地址取自云同步的服务器，不是常量 ——
     * 用户换服务器时官方服务跟着换，不需要改代码。
     */
    val hosted: Boolean = false,
)

/**
 * 预设清单。
 *
 * 只收**说 OpenAI Chat Completions 协议**的端点。Anthropic 原生 Messages 与 Gemini
 * generateContent 不是这套 wire（消息体、SSE 事件名、工具 schema 都不同），放进来的话
 * `AiClient` / `AiToolLoop` / `AiCompact` 全要分叉一份，所以这次不做。
 *
 * 「自定义」永远在最后：选中它不覆盖用户已填的地址。
 */
object AiProviders {

    const val CUSTOM_ID = "custom"

    /**
     * 官方服务（2.2.12）：由 Dreamcamellia 自己的后端中转，用户不用填任何东西。
     *
     * [baseUrl] 留空是有意的 —— 真实地址来自 `CloudSessionStore`，
     * 因为用户可能连的是自己的自建实例。`AiConfig.baseUrl` 在官方模式下
     * 由 `AiConfigStore` 在读取时填进去。
     */
    const val OFFICIAL_ID = "official"

    val OFFICIAL = AiProvider(
        id = OFFICIAL_ID,
        label = "官方服务",
        baseUrl = "",
        auth = AiAuth(kind = AiAuth.Kind.CLOUD_TOKEN),
        // 模型由服务器按级决定，这里不给候选 —— 填了反而误导
        models = emptyList(),
        supportsModelList = false,
        chatPath = "/api/ai/chat",
        hosted = true,
    )

    val CUSTOM = AiProvider(
        id = CUSTOM_ID,
        label = "自定义",
        baseUrl = "",
        supportsModelList = true,
    )

    /**
     * 内置的供应商候选。
     *
     * ## `models` 只是「拉不到 `/models` 时的候选」，不是白名单
     *
     * 配置页的模型名永远是自由输入；这几条只是让用户一眼看到「这家现在流行什么」。
     * 名单本身按 **2026-12-21** 的公开目录（`openrouter.ai/api/v1/models` 的 480 个模型）
     * 与本项目服务端 `.env` 里在用的模型校对过。各家网关的 id 命名并不统一 ——
     * **硅基流动、火山方舟、Design Code 这三家尤其**，它们的 id 与官方厂商的写法不同，
     * 这里的值只是同代模型的一种写法；`Album` 里标了「未核实」的那几条请以
     * 配置页「拉取模型列表」返回的结果为准。
     *
     * 更新时只动这个表，不要动机制：拉取、缓存（`AiModelCache`，24h）、失败回落都由
     * `AiClient.fetchModels` / `AiModels.parse` 负责，与这份表无关。
     */
    val all: List<AiProvider> = listOf(
        OFFICIAL,
        AiProvider(
            id = "deepseek",
            label = "DeepSeek",
            baseUrl = "https://api.deepseek.com/v1",
            models = listOf("deepseek-v4.1-flash", "deepseek-v4-pro", "deepseek-chat"),
            docsUrl = "https://platform.deepseek.com/api-docs",
        ),
        AiProvider(
            id = "openai",
            label = "OpenAI",
            baseUrl = "https://api.openai.com/v1",
            models = listOf("gpt-6.3-astra", "gpt-6-sol", "gpt-5.4-mini"),
            docsUrl = "https://platform.openai.com/docs",
        ),
        AiProvider(
            id = "dashscope",
            label = "通义千问",
            baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
            models = listOf("qwen4-max", "qwen3.8-flash", "qwen-plus"),
            docsUrl = "https://help.aliyun.com/zh/model-studio/",
        ),
        AiProvider(
            id = "zhipu",
            label = "智谱 GLM",
            baseUrl = "https://open.bigmodel.cn/api/paas/v4",
            models = listOf("glm-5.4", "glm-5.3-flash", "glm-5.3"),
            docsUrl = "https://open.bigmodel.cn/dev/api",
        ),
        AiProvider(
            id = "moonshot",
            label = "Moonshot Kimi",
            baseUrl = "https://api.moonshot.cn/v1",
            models = listOf("kimi-k3.1-pro", "kimi-k3", "kimi-k2.6"),
            docsUrl = "https://platform.moonshot.cn/docs",
        ),
        AiProvider(
            id = "siliconflow",
            label = "硅基流动",
            baseUrl = "https://api.siliconflow.cn/v1",
            models = listOf("Qwen/Qwen3.5-27B", "deepseek-ai/DeepSeek-V4.1-Flash"),
            docsUrl = "https://docs.siliconflow.cn",
        ),
        AiProvider(
            id = "ark",
            label = "火山方舟（豆包）",
            baseUrl = "https://ark.cn-beijing.volces.com/api/v3",
            models = listOf("doubao-seed-2.1-turbo", "doubao-pro-32k"),
            docsUrl = "https://www.volcengine.com/docs/82379",
        ),
        AiProvider(
            id = "openrouter",
            label = "OpenRouter",
            baseUrl = "https://openrouter.ai/api/v1",
            models = listOf("openai/gpt-6.3-astra", "anthropic/claude-opus-5.5", "z-ai/glm-5.4"),
            docsUrl = "https://openrouter.ai/docs",
        ),
        // 本机模型：不需要 Key，且发行版默认禁明文 http —— 这两条只有回环地址被放行
        // （见 res/xml/network_security_config.xml），所以只能连本机，不能连局域网另一台。
        AiProvider(
            id = "ollama",
            label = "本地 Ollama",
            baseUrl = "http://127.0.0.1:11434/v1",
            auth = AiAuth(kind = AiAuth.Kind.NONE),
            models = listOf("qwen2.5", "llama3.1"),
            local = true,
            docsUrl = "https://github.com/ollama/ollama/blob/main/docs/api.md",
        ),
        AiProvider(
            id = "lmstudio",
            label = "本地 LM Studio",
            baseUrl = "http://127.0.0.1:1234/v1",
            auth = AiAuth(kind = AiAuth.Kind.NONE),
            local = true,
            docsUrl = "https://lmstudio.ai/docs/api",
        ),
        // ── 2.2.5：三个常用第三方（地址为 2026-12-10 实测，不是文档推测）──
        AiProvider(
            id = "commandcode",
            label = "Command Code",
            baseUrl = "https://api.commandcode.ai/provider/v1",
            // 实测：`GET /v1/models` 返回 200、115 个模型；不带 Key 时 401。
            // 坑：它的 Claude 系列模型 `supported_endpoints` 只有 `/messages`（Anthropic 协议），
            // 本 App 只发 `/chat/completions`，所以那批模型拉出来也发不通 ——
            // 候选只放声明了 `/chat/completions` 的几个。
            models = listOf("gpt-6-astra", "gpt-6.2-astra"),
            docsUrl = "https://commandcode.ai/docs",
        ),
        AiProvider(
            id = "opencode",
            label = "opencode",
            baseUrl = "https://opencode.ai/zen/go/v1",
            // 实测：`GET /v1/models` 返回 200、37 个模型；`POST /v1/chat/completions`
            // 不带 `x-opencode-session` 时 400 `MissingSessionID`。
            // 这个头的取值机制本机能查到的资料不足以确认，所以**不自动生成**，
            // 由用户自己填（配置页会显示那个字段）。
            models = listOf("deepseek-v4.1-flash", "glm-5.3-flash"),
            needsExtraHeaders = true,
            extraHeadersHint = "opencode 要求 x-opencode-session 请求头，取值请按其控制台说明填写",
            docsUrl = "https://opencode.ai/docs/console/go/",
        ),
        AiProvider(
            id = "designcode",
            label = "Design Code",
            baseUrl = "https://amr-link.open-design.ai/v1",
            // 实测：`GET /v1/models` 无 Key 时 401 `missing_api_key`（端点存在、标准 Bearer）。
            docsUrl = null,
        ),
        CUSTOM,
    )

    /** 未知 / 空 id 一律回落「自定义」，绝不抛。 */
    fun byId(id: String?): AiProvider = all.firstOrNull { it.id == id } ?: CUSTOM

    fun labelOf(id: String?): String = byId(id).label

    /**
     * 从 Base URL 反推供应商。旧配置（2.2.3 及以前）没有 `providerId` 字段，
     * 读出来时靠它补一个合理的值，避免全部显示成「自定义」。
     */
    fun detect(baseUrl: String): AiProvider {
        val normalized = AiBaseUrl.normalize(baseUrl)
        if (normalized.isBlank()) return CUSTOM
        // 官方服务的地址是动态的（取自云同步服务器），不能按字符串比对；
        // 若这份配置指向的是 `/api/ai/chat` 这种中转路径，直接认成官方。
        val looksHosted = normalized.contains("/api/ai/")
        if (looksHosted) return OFFICIAL
        return all.firstOrNull { p ->
            p.id != CUSTOM_ID && !p.hosted && p.baseUrl.isNotBlank() &&
                AiBaseUrl.normalize(p.baseUrl) == normalized
        } ?: CUSTOM
    }

    /** 拉不到 /models 时给界面的候选模型（不含自定义）。 */
    fun modelsOf(id: String?): List<String> = byId(id).models

    /**
     * 明文 http 的风险提示；不需要提示时返回 null。
     *
     * 发行版把 `cleartextTrafficPermitted` 设成 false，只在白名单里放行回环地址，
     * 所以「http + 非回环」在正式包里根本连不通 —— 与其让用户看到一句
     * `TLS 握手失败`，不如在这里直接说明原因。
     */
    fun cleartextWarning(baseUrl: String): String? {
        val raw = baseUrl.trim().lowercase(Locale.US)
        if (!raw.startsWith("http://")) return null
        val host = raw.removePrefix("http://").substringBefore('/').substringBefore(':')
        val loopback = host == "127.0.0.1" || host == "localhost" || host == "[::1]" || host == "::1"
        return if (loopback) null else "正式版禁止明文 HTTP，只能连本机回环地址（127.0.0.1）。"
    }
}
