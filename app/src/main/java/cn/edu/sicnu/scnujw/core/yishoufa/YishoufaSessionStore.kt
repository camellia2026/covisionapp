package cn.edu.sicnu.scnujw.core.yishoufa

import android.content.Context
import android.util.Log
import cn.edu.sicnu.scnujw.core.auth.SecureStore
import org.json.JSONObject

/**
 * 顺丰 MIMP 会话与身份码静态段。
 *
 * 与 CAS/微生活/住理共用 AndroidKeyStore AES/GCM（[SecureStore]），明文不落盘、不写日志。
 * **不保存短信验证码**；Cookie 失效（100111）时清空会话，让用户重新登录。
 */
object YishoufaSessionStore {
    private const val TAG = "YishoufaSessionStore"
    private const val PREFS = "scnu_yishoufa_secure"
    private const val KEY = "yishoufa_session"

    fun load(ctx: Context): YishoufaSession? {
        val blob = runCatching {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        }.getOrNull() ?: return null
        val plain = SecureStore.decrypt(blob) ?: return null
        return runCatching { decode(JSONObject(plain)) }.getOrNull()
    }

    fun save(ctx: Context, session: YishoufaSession) {
        val blob = SecureStore.encrypt(encode(session).toString()) ?: run {
            Log.w(TAG, "Keystore 不可用，顺丰会话未落盘")
            return
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, blob).apply()
    }

    fun clear(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun encode(s: YishoufaSession): JSONObject = JSONObject()
        .put("cookie", s.cookie)
        .put("mobile", s.mobile)
        .put("staticSeg", s.staticSeg)
        .put("createdAt", s.createdAt)

    private fun decode(o: JSONObject): YishoufaSession = YishoufaSession(
        cookie = o.optString("cookie"),
        mobile = o.optString("mobile"),
        staticSeg = o.optString("staticSeg"),
        createdAt = o.optLong("createdAt"),
    )
}
