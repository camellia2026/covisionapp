package cn.edu.sicnu.scnujw.core.wsl.auth

import android.content.Context

/**
 * 一次进行中的微信授权。
 *
 * 只存随机 token / 本机地址 / 端口 / 授权链接，**不存 code**（code 一次性且短命）。
 * 用途：Activity 重建或服务被系统重启时，优先复用同一个 host+port+token，
 * 这样已经发给微信的 `frontUrl` 仍然有效，不会让用户重新扫码。
 */
data class WslBindPending(
    val token: String,
    val host: String,
    val port: Int,
    val authUrl: String,
    val createdAt: Long,
)

object WslBindStateStore {
    private const val PREFS = "scnu_wsl_bind"
    private const val KEY_TOKEN = "token"
    private const val KEY_HOST = "host"
    private const val KEY_PORT = "port"
    private const val KEY_URL = "authUrl"
    private const val KEY_AT = "createdAt"

    /** 微信 code 的可用窗口很短；超过 6 分钟直接视为过期，重新生成。 */
    private const val TTL_MS = 6 * 60_000L

    fun load(context: Context): WslBindPending? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val token = p.getString(KEY_TOKEN, "").orEmpty()
        val host = p.getString(KEY_HOST, "").orEmpty()
        val port = p.getInt(KEY_PORT, 0)
        val url = p.getString(KEY_URL, "").orEmpty()
        val at = p.getLong(KEY_AT, 0L)
        if (token.isBlank() || host.isBlank() || port <= 0 || url.isBlank()) return null
        if (System.currentTimeMillis() - at > TTL_MS) {
            clear(context)
            return null
        }
        return WslBindPending(token, host, port, url, at)
    }

    fun save(context: Context, pending: WslBindPending) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_TOKEN, pending.token)
            .putString(KEY_HOST, pending.host)
            .putInt(KEY_PORT, pending.port)
            .putString(KEY_URL, pending.authUrl)
            .putLong(KEY_AT, pending.createdAt)
            .apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
