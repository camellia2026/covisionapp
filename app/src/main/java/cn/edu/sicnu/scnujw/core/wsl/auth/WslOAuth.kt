package cn.edu.sicnu.scnujw.core.wsl.auth

import cn.edu.sicnu.scnujw.core.net.SessionManager
import cn.edu.sicnu.scnujw.core.wsl.WslSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder

/** 微生活微信绑定的业务失败；消息可直接展示给用户。 */
class WslOAuthException(message: String) : Exception(message)

/**
 * 川师微生活 · 微信 OAuth 绑定。
 *
 * 链路（逆向依据 `scnu-wsl/API.md`、`HANDOFF.md`）：
 * 1. 用户在微信里打开 `wechat/auth?tenantCode=&frontUrl=`；
 * 2. 微信授权后，微生活后端把 `code` 回跳到 `frontUrl`；
 * 3. `wechat/openid?code=&tenantCode=` → openid；
 * 4. `wap/vcard/user-info`（头 `tenantCode`/`userCode`）→ 用户全量 JSON。
 *
 * 本类只负责第 1、3、4 步和解析；第 2 步由 [WslOAuthCallbackServer] 或用户手动粘贴完成。
 */
object WslOAuth {
    const val TENANT_CODE = "S10113"

    private const val API_BASE = "https://saas-api.sicnu.edu.cn/api/"
    private const val AUTH_PATH = "wechat/auth"
    private const val OPENID_PATH = "wechat/openid"
    private const val USER_INFO_PATH = "wap/vcard/user-info"

    /** 生成给微信打开的授权地址；`frontUrl` 一律重新编码，调用方传原始 URL 即可。 */
    fun authUrl(frontUrl: String, tenantCode: String = TENANT_CODE): String =
        API_BASE + AUTH_PATH + "?tenantCode=" + enc(tenantCode) + "&frontUrl=" + enc(frontUrl)

    /** 微信 OAuth code → openid。 */
    suspend fun exchangeCode(
        code: String,
        tenantCode: String = TENANT_CODE,
    ): String = withContext(Dispatchers.IO) {
        val url = API_BASE + OPENID_PATH +
            "?code=" + enc(code) + "&tenantCode=" + enc(tenantCode)
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .build()
        SessionManager.followClient.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw WslOAuthException("微信授权校验失败（HTTP ${resp.code}）")
            }
            val json = runCatching { JSONObject(text) }.getOrElse {
                throw WslOAuthException("微信授权返回不是 JSON")
            }
            if (json.optInt("code", -1) != 200) {
                val msg = json.optString("msg").ifBlank { "微信授权失败（${json.optInt("code", -1)}）" }
                throw WslOAuthException(msg)
            }
            json.optString("data").trim().takeIf { it.isNotBlank() }
                ?: throw WslOAuthException("微信授权未返回 openid")
        }
    }

    /** openid → 微生活用户全量 JSON（`data` 对象）。 */
    suspend fun fetchUserInfo(
        openId: String,
        tenantCode: String = TENANT_CODE,
    ): JSONObject = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(API_BASE + USER_INFO_PATH)
            .post(FormBody.Builder().build())
            .header("tenantCode", tenantCode)
            .header("userCode", openId)
            .header("Accept", "application/json")
            .build()
        SessionManager.followClient.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw WslOAuthException("读取微生活用户信息失败（HTTP ${resp.code}）")
            }
            val json = runCatching { JSONObject(text) }.getOrElse {
                throw WslOAuthException("微生活用户信息不是 JSON")
            }
            if (json.optInt("code", -1) != 200) {
                val msg = json.optString("msg").ifBlank { "读取微生活用户信息失败" }
                throw WslOAuthException(msg)
            }
            json.optJSONObject("data") ?: throw WslOAuthException("微生活用户信息为空")
        }
    }

    /**
     * 一步完成绑定：code → openid → userInfo → [WslSession]。
     * `boundStudent` 由调用方传当前 CAS 学号；没有登录 CAS 时传 null。
     */
    suspend fun bind(
        code: String,
        tenantCode: String = TENANT_CODE,
        boundStudent: String? = null,
    ): WslSession {
        val openId = exchangeCode(code, tenantCode)
        val info = fetchUserInfo(openId, tenantCode)
        return WslSession(
            tenantCode = tenantCode,
            userCode = openId,
            userInfo = info.toString(),
            accountType = info.optString("account_type"),
            // 微信端固定 2（微生活前端：MicroMessenger 分支写 ding=2）
            ding = "2",
            boundStudent = boundStudent,
        )
    }

    /**
     * 从用户粘贴的内容里取微信 code：
     * - 完整回跳 URL（`...?code=xxx&tenantCode=...`）→ 取 query 里的 code；
     * - 只粘贴了 `code=xxx` → 取等号后的值；
     * - 裸 code（不含空白/斜杠）→ 原样返回。
     */
    fun extractCode(raw: String): String? {
        val text = raw.trim()
        if (text.isBlank()) return null
        // 支持完整 URL（?code=）、code=xxx&tenantCode=…、以及裸 code
        val idx = text.indexOf("code=")
        if (idx >= 0 && (idx == 0 || text[idx - 1] == '?' || text[idx - 1] == '&')) {
            val rest = text.substring(idx + 5)
            val end = rest.indexOfFirst { it == '&' || it == '#' || it == ' ' }
            val value = if (end >= 0) rest.substring(0, end) else rest
            val v = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrNull()
            return v?.takeIf { it.isNotBlank() }
        }
        return text.takeIf { it.length in 8..256 && it.none { c -> c.isWhitespace() || c == '/' } }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
