package cn.edu.sicnu.scnujw.core.telemetry

/**
 * 使用统计的发送策略：**同一 UTC 日期 + 同一版本**只成功上报一次；
 * 版本变化（刚更新）当天额外补报一次，之后恢复每日一次。
 *
 * 纯函数，日期由调用方按 UTC 算好传入（服务端 `device_days` 也是 UTC 日粒度），
 * 避免时区来回切换导致多报。失败不写标记，当天还能重试。
 */
object StatsPolicy {
    fun shouldReportStats(
        lastDay: String?,
        lastVersion: Int,
        today: String,
        version: Int,
    ): Boolean = !(lastDay == today && lastVersion == version)
}
