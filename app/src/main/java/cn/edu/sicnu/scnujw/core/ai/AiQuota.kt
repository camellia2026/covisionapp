package cn.edu.sicnu.scnujw.core.ai

import cn.edu.sicnu.scnujw.core.cloud.CloudAppTag
import cn.edu.sicnu.scnujw.core.cloud.CloudEndpoint
import cn.edu.sicnu.scnujw.core.cloud.CloudSession
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * 官方服务的额度与用量（2.2.14 从 `AiServiceViewModel` 抽出来）。
 *
 * ## 为什么单独一个文件
 *
 * 「AI 服务」页与「记忆与用量统计」子页都要显示剩余额度与趋势。
 * 两处各写一份请求拼装，迟早会一边改了另一边没改 —— 用户看到两个不一样的数字，
 * 会先怀疑我们在骗他。所以只有一个函数负责拉，两个 ViewModel 共用。
 *
 * ## 只有比例，没有绝对数
 *
 * 服务端从 2.2.14 起只下发 `remainingRatio`（0..1）。这不是我们这边「不显示」，
 * 而是**根本拿不到** —— 之前那句「额度只在我们后台算」当时只是界面上没写，
 * 任何人拿 token 调一次接口就拿到 `limit: 100000`。
 *
 * 兼容旧服务端：若响应里还有 `limit`/`remaining`，用它们现算一次比例。
 * 这样这个 App 连到 2.2.13 的服务器也能正常显示，不会因为升级顺序不同就空白。
 */
/** 官方服务在某一天的用量。 */
data class DayUsage(
    val requests: Int = 0,
    val tokensIn: Long = 0L,
    val tokensOut: Long = 0L,
) {
    val tokens: Long get() = tokensIn + tokensOut
}

data class CloudQuota(
    /** 剩余比例 0..1。 */
    val remainingRatio: Float,
    /** 服务端没设上限（`AI_DAILY_TOKEN_LIMIT=0`）。 */
    val unlimited: Boolean,
    val resetAt: String,
    /** 服务端有没有配可用的上游。 */
    val available: Boolean,
    /**
     * 近 N 天官方的每日用量（2.2.15）。
     *
     * 2.2.14 这里只有请求次数，token 被砍掉了。砍过头了 —— 「不公开每天的
     * 额度总额」和「不让我们看自己的消耗」是两件事，前者才是运营信息。
     * 服务端恢复下发 `tokensIn`/`tokensOut`，额度仍然只有比例。
     *
     * 连到 2.2.14 的服务端时这三个字段读不到，`tokens` 恒为 0，
     * 界面退化成只显示次数 —— 不报错、不空白。
     *
     * 2.2.18：界面不再消费它（官方用量整块从客户端删掉了）。**解析仍然保留** ——
     * 协议还在下发，删掉解析只会让「字段消失了」这件事更难查。
     */
    val dailyUsage: List<Pair<String, DayUsage>> = emptyList(),
) {
    /** 今日剩余百分比，0..100 的整数。 */
    val percent: Int get() = (remainingRatio * 100f).let { Math.round(it) }

    /** 额度是否已经用完。 */
    val exhausted: Boolean get() = !unlimited && remainingRatio <= 0f

    /** 重置时刻的本地可读文本；解析不了就原样给。 */
    val resetText: String
        get() = runCatching {
            Instant.parse(resetAt).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("M 月 d 日 HH:mm"))
        }.getOrDefault(resetAt)
}

object AiQuotaClient {

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /**
     * 拉一次额度。
     *
     * 失败**抛异常**而不是返回 null：调用方需要知道「是没网还是没登录」，
     * 好决定要不要显示「拿不到剩余额度」。把失败静默成 0 会让人以为额度用完了。
     */
    fun fetch(session: CloudSession, days: Int = 14): CloudQuota {
        val url = CloudEndpoint.normalize(session.baseUrl) + "/api/ai/quota?days=$days"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${session.token}")
            .header("Accept", "application/json")
            // 2.2.16：额度是按应用分区的，不带标识就会读到桌面端那一份。
            // 表现是手机用了 3 万 token、页面上还是 0，而控制台里又全记在 apf 名下。
            .also { CloudAppTag.apply(it, session.baseUrl) }
            .build()
        http.newCall(request).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("服务器返回 ${resp.code}")
            val root = runCatching { JSONObject(text) }.getOrNull()
                ?: throw IllegalStateException("服务器返回的不是 JSON")
            return parse(root)
        }
    }

    /** 纯函数，便于单测。 */
    internal fun parse(root: JSONObject): CloudQuota {
        val unlimited = root.optBoolean("unlimited", false)
        val ratio = when {
            root.has("remainingRatio") -> root.optDouble("remainingRatio", 1.0).toFloat()
            // 旧服务端：只有绝对数。用它现算一次，避免升级顺序不同就显示空白。
            root.has("limit") && root.optLong("limit", 0L) > 0L ->
                (root.optLong("remaining", 0L).toDouble() / root.optLong("limit", 1L)).toFloat()
            else -> 1f
        }
        return CloudQuota(
            remainingRatio = ratio.coerceIn(0f, 1f),
            unlimited = unlimited,
            resetAt = root.optString("resetAt"),
            available = root.optBoolean("available", false),
            dailyUsage = parseDailyUsage(root),
        )
    }

    /**
     * 解析每日用量。
     *
     * 2.2.15 起 `tokensIn` / `tokensOut` 是**该用户自己**的消耗，照收；
     * 仍然不收的只有 `limit` / `used` / `remaining`（那是额度总额）。
     * 旧服务端没有这两个字段时 `optLong` 取 0，界面自然退化。
     */
    private fun parseDailyUsage(root: JSONObject): List<Pair<String, DayUsage>> {
        val arr = root.optJSONArray("series") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val day = o.optString("day").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            day to DayUsage(
                requests = o.optInt("requests", 0).coerceAtLeast(0),
                tokensIn = o.optLong("tokensIn", 0L).coerceAtLeast(0L),
                tokensOut = o.optLong("tokensOut", 0L).coerceAtLeast(0L),
            )
        }
    }

    /** 补零到 [days] 天，方便直接画图。 */
    fun fillSeries(
        series: List<Pair<String, Int>>,
        days: Int,
        today: LocalDate = LocalDate.now(),
    ): List<Pair<String, Int>> {
        val map = series.toMap()
        return (days - 1 downTo 0).map { offset ->
            val day = today.minusDays(offset.toLong()).toString()
            day to (map[day] ?: 0)
        }
    }
}
