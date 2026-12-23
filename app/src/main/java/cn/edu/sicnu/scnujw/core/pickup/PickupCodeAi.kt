package cn.edu.sicnu.scnujw.core.pickup

import android.app.Notification
import android.content.Context
import android.os.Build
import cn.edu.sicnu.scnujw.core.ai.AiClient
import cn.edu.sicnu.scnujw.core.ai.AiConfigStore
import cn.edu.sicnu.scnujw.core.ai.AiUsageStore
import org.json.JSONObject

/**
 * 取件码的 AI 兜底解析（2.2.5）。
 *
 * 只在**通知监听解析不出来**的时候才走，是这条链路的第二级：
 *
 *    通知正文 ──正则（PickupCodeNotify）──► 码
 *                    │（失败）
 *                    └──AI 解析──► 码
 *
 * 为什么需要：各家用词完全不同（「已到站请凭码领取」「您的包裹已存放至 8 号柜」），
 * 写死正则必然越写越长还跟不上改版。让模型把「标题 + 正文」读成一个 JSON 就行。
 *
 * 三条硬约束，缺一条就不该发请求：
 *  1. **用户开着这个开关**（`PickupNotifySettings.aiParse`，默认开，AI 配置页可关）；
 *  2. **已经配置了可用的 AI 端点**（`AiConfigStore.snapshot.active?.usable`）；
 *  3. **只发脱敏后的片段**：正文截 300 字、去掉手机号与运单号形态的数字串 ——
 *     通知正文本身可能带收件人姓名，不该整段外发。
 *
 * 解析失败 / 超时 / 模型不听话一律返回 null，**绝不猜**。
 */
object PickupCodeAi {

    /**
     * 单次兜底最多等这么久；驿站到件不是实时交易，慢一点可以接受但不能拖住通知。
     *
     * 这个值真正生效的方式是传给 [parse] 里的
     * `AiClient.chat(callTimeoutMs = ...)`，由 OkHttp 的 `callTimeout` 掐断阻塞中的请求。
     *
     * 2.2.19 的说法是「监听器用 `withTimeoutOrNull` 包住调用」—— **那个不管用**：
     * 协程超时只在挂起点生效，而 `execute()` 全程阻塞。
     * 2.2.20 补上了真正的那一层；监听器里那个 `withTimeoutOrNull` 作为双保险保留。
     */
    const val TIMEOUT_HINT_MS = 8_000

    private const val MAX_CHARS = 300

    private const val SYSTEM = """你是取件通知解析器。只输出 JSON，不要解释，不要 Markdown 代码块。
格式：{"code":"取件码","station":"驿站或柜机名","shelf":"货架/格口，没有就空串"}
如果正文里没有明确的取件码，输出 {"code":""}。不要猜，不要把运单号、订单号、手机号当成取件码。"""

    data class Result(val code: String, val station: String, val shelf: String)

    /** 该不该发这次请求：开关 + 可用配置 + 正文长度。纯判断，单测可直接跑。 */
    fun shouldAttempt(enabled: Boolean, configUsable: Boolean, text: String): Boolean =
        enabled && configUsable && text.isNotBlank()

    /**
     * 把通知正文压成能外发的片段。
     *
     * 做两件事：截断到 [MAX_CHARS]；把 11 位手机号与 12–18 位连续数字（运单号）替换成占位符。
     * 学号不进这一层 —— 通知正文里本来也不该有。
     */
    fun redact(text: String): String {
        var s = text.replace(Regex("""\s+"""), " ").trim()
        s = s.replace(Regex("""\b1[3-9]\d{9}\b"""), "【手机号】")
        s = s.replace(Regex("""\b\d{12,18}\b"""), "【单号】")
        return if (s.length > MAX_CHARS) s.take(MAX_CHARS) else s
    }

    /**
     * 同步调用（调用方在后台线程用）。返回 null = 没解析出来或不该发。
     */
    fun parse(ctx: Context, title: String, body: String): Result? {
        val settings = PickupNotifySettings.load(ctx)
        // 2.2.12：走 activeFor 而不是 active —— 官方服务的地址与凭据要现取
        // （地址跟云同步走、凭据是会话 token）。没登录时 usable 为 false，
        // 这一句会自动跳过，不会发一个必然 401 的请求。
        val config = AiConfigStore.activeFor(ctx)
        if (!shouldAttempt(settings.aiParse, config?.usable == true, body)) return null
        val cfg = config ?: return null

        val payload = "标题：" + redact(title) + "\n正文：" + redact(body)
        val reply: cn.edu.sicnu.scnujw.core.ai.AiClient.Result = runCatching {
            cn.edu.sicnu.scnujw.core.ai.AiClient.chat(
                config = cfg,
                history = emptyList(),
                userText = payload,
                systemPrompt = SYSTEM,
                temperature = 0.0,   // 解析任务不需要任何创造性
                maxTokens = 200,
                // 2.2.20：真正生效的超时。调用方那层 `withTimeoutOrNull` 对阻塞的
                // `execute()` 无效（没有挂起点），只有 OkHttp 的 `callTimeout` 能掐断它。
                callTimeoutMs = TIMEOUT_HINT_MS.toLong(),
            )
        }.getOrNull() ?: return null
        val text = when (reply) {
            is cn.edu.sicnu.scnujw.core.ai.AiClient.Result.Ok -> reply.content
            is cn.edu.sicnu.scnujw.core.ai.AiClient.Result.Fail -> return null
        }
        // 2.2.12：这条路径也是一次真实的模型调用，用量要算进去，
        // 否则「AI 服务」页的数字会漏掉通知解析这部分。
        AiUsageStore.record(
            ctx = ctx,
            source = if (cfg.official) AiUsageStore.Source.OFFICIAL else AiUsageStore.Source.SELF,
            usage = (reply as? cn.edu.sicnu.scnujw.core.ai.AiClient.Result.Ok)?.usage,
        )
        return parseReply(text)
    }

    /**
     * 解析模型的回话。模型经常包一层 ```json 或带一句「好的」，所以先抠出第一个
     * `{...}` 再读字段 —— 这一条在单测里钉住。
     */
    fun parseReply(reply: String?): Result? {
        if (reply.isNullOrBlank()) return null
        val start = reply.indexOf('{')
        val end = reply.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val obj = runCatching { JSONObject(reply.substring(start, end + 1)) }.getOrNull() ?: return null
        val code = obj.optString("code").trim()
        if (code.isEmpty() || code.equals("null", ignoreCase = true)) return null
        return Result(
            code = code,
            station = obj.optString("station").trim(),
            shelf = obj.optString("shelf").trim(),
        )
    }
}

/**
 * 通知监听的两个开关（2.2.5）。
 *
 * 「通知使用权」是**系统级**开关，App 只能把用户导到设置页，打不开。
 * 所以这里只管 App 自己那两件事：要不要解析、解析不出来要不要让 AI 兜底。
 */
object PickupNotifySettings {
    private const val PREFS = "scnu_pickup_notify_cfg"

    data class Settings(
        /** 解析通知里的取件码。默认开（用户确认的近期口径）。 */
        val enabled: Boolean = true,
        /** 正则解析不出来时让 AI 兜底。默认开（用户确认的口径）。 */
        val aiParse: Boolean = true,
    )

    fun load(ctx: Context): Settings {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return Settings(
            enabled = p.getBoolean("enabled", true),
            aiParse = p.getBoolean("ai_parse", true),
        )
    }

    fun setEnabled(ctx: Context, value: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("enabled", value).apply()
    }

    fun setAiParse(ctx: Context, value: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("ai_parse", value).apply()
    }
}

/**
 * 从 `Notification.extras` 里把能当正文用的字段都取出来。
 *
 * 单读 `EXTRA_TEXT` 不够：快递通知绝大多数是模板通知，码在**折叠态看不到**，
 * 只在 `EXTRA_BIG_TEXT` 或 `EXTRA_TEXT_LINES` 里。三者拼起来再解析，命中率差别很大。
 */
internal object NotificationText {

    fun of(n: Notification): Pair<String, String> {
        val e = n.extras ?: return "" to ""
        val title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            .ifBlank { e.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString().orEmpty() }

        val sb = StringBuilder()
        e.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.let { sb.append(it) }
        // BIG_TEXT：展开后的全文，码通常在这里
        e.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.let {
            if (!sb.contains(it)) {
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(it)
            }
        }
        // InboxStyle / 多行文本
        val lines = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            e.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        } else {
            null
        }
        lines?.forEach { line ->
            val s = line?.toString().orEmpty()
            if (s.isNotBlank() && !sb.contains(s)) {
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(s)
            }
        }
        // subText 偶尔带驿站名
        e.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.let {
            if (it.isNotBlank() && !sb.contains(it)) {
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(it)
            }
        }
        return title to sb.toString()
    }
}
