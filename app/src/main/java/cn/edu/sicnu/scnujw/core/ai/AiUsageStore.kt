package cn.edu.sicnu.scnujw.core.ai

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 本机的按日用量账本（2.2.12）。
 *
 * ## 为什么本机也要记
 *
 * 官方服务的用量服务器那边有，但：
 *  - 用户自己配置的接口**没有服务器**能问，只有本机能算；
 *  - 官方服务的本机账本让「今天用了多少」在没网时也能看。
 *
 * 两份分开存（[Source] 分桶），界面可以分别显示，也可以相加。
 *
 * ## 只留 90 天
 *
 * 与服务器 `ai_usage` 的保留期一致。再长没有意义（趋势图最多看 30 天），
 * 而且这份数据在 SharedPreferences 里，无限增长会拖慢每次读取。
 */
object AiUsageStore {

    private const val PREFS = "scnu_ai_usage"
    private const val KEY_DAYS = "days_v1"
    private const val KEEP_DAYS = 90

    private val DAY: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    /** 用量来源。分开存是因为两边的数字口径不同：官方服务可能被服务器限流，自己配置的不会。 */
    enum class Source(val key: String) {
        SELF("self"),
        OFFICIAL("official"),
    }

    /** 一天的累计。 */
    data class Day(val tokensIn: Long, val tokensOut: Long, val requests: Int) {
        val total: Long get() = tokensIn + tokensOut
        operator fun plus(other: Day) =
            Day(tokensIn + other.tokensIn, tokensOut + other.tokensOut, requests + other.requests)

        companion object {
            val ZERO = Day(0, 0, 0)
        }
    }

    /**
     * `source` → (`2026-12-12` → 当天累计)。
     *
     * 用嵌套 Map 而不是扁平键，是为了让「今日官方用了多少」这种查询
     * 不用解析字符串；序列化时才摊平成 `"official:2026-12-12"`。
     */
    private typealias Ledger = Map<String, Map<String, Day>>

    /** 记一次请求。[usage] 为 null（网关没回 usage）时只记请求数。 */
    fun record(ctx: Context, source: Source, usage: AiUsage?, today: LocalDate = LocalDate.now()) {
        val day = today.format(DAY)
        val delta = Day(
            tokensIn = usage?.promptTokens?.toLong() ?: 0L,
            tokensOut = usage?.completionTokens?.toLong() ?: 0L,
            requests = 1,
        )
        val ledger = loadLedger(ctx)
        val forSource = ledger[source.key].orEmpty()
        val next = forSource + (day to ((forSource[day] ?: Day.ZERO) + delta))
        saveLedger(ctx, ledger + (source.key to next), today)
    }

    /** 某一天某来源的用量；没有记录时返回 [Day.ZERO]。 */
    fun day(ctx: Context, source: Source, date: LocalDate = LocalDate.now()): Day =
        loadLedger(ctx)[source.key]?.get(date.format(DAY)) ?: Day.ZERO

    /** 近 [days] 天（含今天）的每日用量，按日期升序。缺失的日期补 0，方便直接画柱状图。 */
    fun series(ctx: Context, source: Source, days: Int, today: LocalDate = LocalDate.now()): List<Pair<String, Day>> {
        val forSource = loadLedger(ctx)[source.key].orEmpty()
        val span = days.coerceIn(1, KEEP_DAYS)
        return (span - 1 downTo 0).map { offset ->
            val date = today.minusDays(offset.toLong()).format(DAY)
            date to (forSource[date] ?: Day.ZERO)
        }
    }

    /** 近 [days] 天（含今天）的合计。 */
    fun total(ctx: Context, source: Source, days: Int, today: LocalDate = LocalDate.now()): Day =
        series(ctx, source, days, today).fold(Day.ZERO) { acc, (_, d) -> acc + d }

    /** 清空（「AI 服务」页的清理入口用）。 */
    fun clear(ctx: Context) {
        prefs(ctx).edit().remove(KEY_DAYS).apply()
    }

    /**
     * 用服务端那一份**覆盖**本机官方账本的对应日期。
     *
     * 为什么是覆盖而不是相加：服务端按真实 token 记账，是本机官方用量的权威来源。
     * 相加会把同一次请求算两遍（一次是本机解析出来的，一次是服务端记的）；
     * 而且换机/重装后本机账本是空的，相加会让趋势看起来凭空掉了一截。
     *
     * 只影响官方那一桶，自己配置的用量本机说了算，不碰。
     */
    fun importOfficial(ctx: Context, series: List<Pair<String, Day>>, today: LocalDate = LocalDate.now()) {
        if (series.isEmpty()) return
        val ledger = loadLedger(ctx)
        val days = LinkedHashMap(ledger[Source.OFFICIAL.key].orEmpty())
        series.forEach { (day, value) -> days[day] = value }
        saveLedger(ctx, ledger + (Source.OFFICIAL.key to days), today)
    }

    // ── 底层 ────────────────────────────────────────────────

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun loadLedger(ctx: Context): Ledger {
        val raw = runCatching { prefs(ctx).getString(KEY_DAYS, null) }.getOrNull() ?: return emptyMap()
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, Map<String, Day>>()
        root.keys().forEach { sourceKey ->
            val days = root.optJSONObject(sourceKey) ?: return@forEach
            val map = LinkedHashMap<String, Day>()
            days.keys().forEach { day ->
                val o = days.optJSONObject(day) ?: return@forEach
                map[day] = Day(
                    tokensIn = o.optLong("in", 0L).coerceAtLeast(0L),
                    tokensOut = o.optLong("out", 0L).coerceAtLeast(0L),
                    requests = o.optInt("req", 0).coerceAtLeast(0),
                )
            }
            if (map.isNotEmpty()) out[sourceKey] = map
        }
        return out
    }

    private fun saveLedger(ctx: Context, ledger: Ledger, today: LocalDate) {
        val cutoff = today.minusDays(KEEP_DAYS.toLong()).format(DAY)
        val root = JSONObject()
        ledger.forEach { (sourceKey, days) ->
            val kept = days.filterKeys { it >= cutoff }
            if (kept.isEmpty()) return@forEach
            root.put(
                sourceKey,
                JSONObject().apply {
                    kept.forEach { (day, d) ->
                        put(day, JSONObject().put("in", d.tokensIn).put("out", d.tokensOut).put("req", d.requests))
                    }
                },
            )
        }
        prefs(ctx).edit().putString(KEY_DAYS, root.toString()).apply()
    }
}
