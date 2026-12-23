package cn.edu.sicnu.scnujw.core.stats

import cn.edu.sicnu.scnujw.BuildConfig

/**
 * 统计/埋点端点列表（2026-11-09）。
 *
 * `STATS_ENDPOINT` 支持逗号分隔多个 base：
 *   https://<cloudbase-relay>/v1/stats,https://<azure>/v1/stats
 * 第一段是 CloudBase 云函数中转，第二段是 Azure 直连兜底；只保留 https。
 *
 * 单地址旧配置天然兼容（列表长度 1）。解析逻辑集中在这里并抽成纯函数
 * （[parseBases] / [statsFrom] / [updateEventsFrom] / [reportFrom]），
 * 避免 StatsReporter / UpdateTelemetry / DiagReport 各自 `substringBefore("/v1/")`
 * 在逗号列表上推导错误，也让配置解析不需要 Android 环境即可单测。
 */
object StatsEndpoints {
    /** 去重后的 base，例如 `https://host:8443`（不含 `/v1/...`）。 */
    internal fun bases(): List<String> = parseBases(BuildConfig.STATS_ENDPOINT)

    internal fun stats(): List<String> = statsFrom(BuildConfig.STATS_ENDPOINT)

    internal fun updateEvents(): List<String> = updateEventsFrom(BuildConfig.STATS_ENDPOINT)

    /**
     * 诊断上报只走 Azure 直连（1.5MB 大包，不走中转）。
     * 没有 Azure 地址时返回空列表 = 不显示「发送诊断」入口。
     */
    internal fun report(): List<String> = reportFrom(BuildConfig.STATS_ENDPOINT)

    /**
     * 解析逗号分隔的配置：去空白、只留 https、截到 `/v1/` 前的 base、去尾斜杠、去重（保持首次出现顺序）。
     *
     * 传入 `""`（公开构建默认值）返回空列表；非法条目（http、空串、只有 `https://`）直接忽略。
     */
    internal fun parseBases(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return raw.split(',')
            .map { it.trim() }
            .filter { it.startsWith("https://") }
            .map { it.substringBefore("/v1/").trimEnd('/') }
            .filter { it.length > "https://".length }
            .distinct()
    }

    internal fun statsFrom(raw: String): List<String> = parseBases(raw).map { "$it/v1/stats" }

    internal fun updateEventsFrom(raw: String): List<String> =
        parseBases(raw).map { "$it/v1/update-event" }

    internal fun reportFrom(raw: String): List<String> = parseBases(raw)
        .filter { it.contains("azure", ignoreCase = true) }
        .map { "$it/v1/report" }
}
