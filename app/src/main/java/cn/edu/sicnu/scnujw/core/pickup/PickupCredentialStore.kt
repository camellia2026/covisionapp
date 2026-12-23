package cn.edu.sicnu.scnujw.core.pickup

import android.content.Context
import android.util.Log
import cn.edu.sicnu.scnujw.core.auth.SecureStore

/**
 * 京东取件身份码所需的登录凭据。
 *
 * 实测（2026-11-10）：`lop-proxy.jd.com/generateIdentityCode` 只校验 `pt_key` 与 `pt_pin`，
 * 不需要设备指纹或签名；而本 App 走的是官方 H5 渲染，页面本身也只认这两个 Cookie。
 *
 * 存储与 CAS 票据、微生活凭据共用 AndroidKeyStore AES/GCM（[SecureStore]），明文不落盘、不写日志。
 * 这是账号级凭据：泄露等于京东账号可被登录，退出登录时务必 [clear].
 */
data class JdCookies(val ptKey: String, val ptPin: String) {
    /** 写进 WebView 的 Cookie 串；值里可能带 `%` 等字符，交给 CookieManager 原样设置。 */
    fun asCookiePairs(): List<Pair<String, String>> =
        listOf("pt_key" to ptKey, "pt_pin" to ptPin)
}

object PickupCredentialStore {
    private const val TAG = "PickupCredentialStore"
    private const val PREFS = "scnu_pickup_secure"
    private const val KEY_BLOB = "jd_cookies"

    fun load(context: Context): JdCookies? {
        val blob = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_BLOB, null) ?: return null
        val plain = SecureStore.decrypt(blob) ?: return null
        val parts = plain.split('\n')
        if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) return null
        return JdCookies(parts[0], parts[1])
    }

    fun save(context: Context, cookies: JdCookies): Boolean {
        if (cookies.ptKey.isBlank() || cookies.ptPin.isBlank()) return false
        val blob = SecureStore.encrypt(cookies.ptKey + "\n" + cookies.ptPin) ?: run {
            Log.w(TAG, "Keystore 不可用，京东凭据未落盘")
            return false
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_BLOB, blob).apply()
        return true
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
