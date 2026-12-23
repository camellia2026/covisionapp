package cn.edu.sicnu.scnujw.core.telemetry

import android.content.Context
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 进程内共享的端点健康状态：记住最近一次成功的上报 base（例如 `https://host:8443`）。
 *
 * 多个上报通道（CloudBase 中转 / Azure 直连）都在同一个 `STATS_ENDPOINT` 列表里；
 * 中转超时一次后，后续请求如果仍从它开始，每条事件都要白等 6 秒。这里把成功的 base
 * 提到最前（[TelemetryHttp.post] 的 `preferredBase`），失败时保持配置顺序继续回退。
 *
 * 值持久化到 `scnu_telemetry` / `last_good_base`：重启后第一次发送也能直接命中上次可用的通道。
 * 只存 base（scheme+host+port），不含任何 query/token；不是身份信息。
 */
object EndpointHealth {
    private const val PREFS = "scnu_telemetry"
    private const val KEY_LAST_GOOD = "last_good_base"

    private val loaded = AtomicBoolean(false)

    @Volatile
    private var cached: String? = null

    /** 最近成功的 base；没有记录或记录非法时返回 null（调用方按配置顺序发送）。 */
    fun preferred(ctx: Context): String? {
        if (loaded.get()) return cached
        synchronized(this) {
            if (loaded.get()) return cached
            val stored = ctx.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_LAST_GOOD, null)
            cached = normalize(stored)
            loaded.set(true)
            return cached
        }
    }

    /** 记录一次成功；只接受 https base，非法值忽略，避免把坏地址写进 prefs。 */
    fun markGood(ctx: Context, base: String?) {
        val safe = normalize(base) ?: return
        synchronized(this) {
            cached = safe
            loaded.set(true)
            ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_GOOD, safe)
                .apply()
        }
    }

    /** 去掉末尾斜杠并校验 scheme；纯函数，便于测试。 */
    internal fun normalize(base: String?): String? {
        val trimmed = base?.trim()?.trimEnd('/') ?: return null
        if (!trimmed.startsWith("https://")) return null
        if (trimmed.length <= "https://".length) return null
        return trimmed
    }
}
