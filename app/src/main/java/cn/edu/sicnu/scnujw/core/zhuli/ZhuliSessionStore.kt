package cn.edu.sicnu.scnujw.core.zhuli

import android.content.Context
import android.util.Log
import cn.edu.sicnu.scnujw.core.auth.SecureStore
import org.json.JSONObject

/**
 * 住理会话（学校项目地址 + 令牌 + session_secret）。
 *
 * 存储与 CAS/微生活共用 AndroidKeyStore AES/GCM（[SecureStore]），明文不落盘、不写日志。
 * **不保存密码与图形验证码**；会话过期时让用户重新登录。
 */
object ZhuliSessionStore {
    private const val TAG = "ZhuliSessionStore"
    private const val PREFS = "scnu_zhuli_secure"
    private const val KEY = "zhuli_session"

    fun load(ctx: Context): ZhuliSession? {
        val blob = runCatching {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        }.getOrNull() ?: return null
        val plain = SecureStore.decrypt(blob) ?: return null
        return runCatching { decode(JSONObject(plain)) }.getOrNull()
    }

    fun save(ctx: Context, session: ZhuliSession) {
        val blob = SecureStore.encrypt(encode(session).toString()) ?: run {
            Log.w(TAG, "Keystore 不可用，住理会话未落盘")
            return
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, blob).apply()
    }

    /** 登录后刷新余额，只改这一项，不重新走网络。 */
    fun updateBalance(ctx: Context, balance: String?) {
        val current = load(ctx) ?: return
        save(ctx, current.copy(balance = balance))
    }

    fun clear(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    fun hasSession(ctx: Context): Boolean = load(ctx) != null

    private fun encode(s: ZhuliSession): JSONObject = JSONObject()
        .put("platformToken", s.platformToken)
        .put("serverAddr", s.serverAddr)
        .put("sessionSecret", s.sessionSecret)
        .put("serverAppId", s.serverAppId)
        .put("serverId", s.serverId)
        .put("userId", s.userId)
        .put("identityCode", s.identityCode)
        .put("phone", s.phone)
        .put("mobile", s.mobile)
        .put("balance", s.balance ?: JSONObject.NULL)
        .put("createdAt", s.createdAt ?: JSONObject.NULL)

    private fun decode(o: JSONObject): ZhuliSession = ZhuliSession(
        platformToken = o.optString("platformToken"),
        serverAddr = o.optString("serverAddr"),
        sessionSecret = o.optString("sessionSecret"),
        serverAppId = o.optString("serverAppId"),
        serverId = o.optString("serverId"),
        userId = o.optString("userId"),
        identityCode = o.optString("identityCode"),
        phone = o.optString("phone"),
        mobile = o.optString("mobile"),
        balance = o.optString("balance").takeIf { it.isNotBlank() },
        createdAt = o.optString("createdAt").takeIf { it.isNotBlank() },
    )
}
