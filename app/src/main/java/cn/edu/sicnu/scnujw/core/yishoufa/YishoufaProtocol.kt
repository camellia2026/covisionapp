package cn.edu.sicnu.scnujw.core.yishoufa

import java.security.MessageDigest

/**
 * 顺丰 MIMP 的纯协议部分：签名、身份码公式、Set-Cookie 解析、手机号脱敏。
 *
 * 这些规则来自 2026-11-13 对顺丰 MIMP 前端 `app.d8a75f55.js` 的核对：
 * - 请求头 `signature = md5("token=<固定密钥>&timestamp=<ms>&sysCode=MCS-MIMP-CORE")`；
 * - 身份码 = `(Unix 秒 - 1640010000) + "ACS" + 10 位静态段`（已用真机 4 个样本逐秒核对）；
 * - 登录会话由 `loginByMobile` 的 `Set-Cookie` 下发。
 *
 * 纯函数，JVM 单测直接覆盖，不依赖 Android。
 */
object YishoufaProtocol {

    const val MIMP_BASE = "https://mcs-mimp-web.sf-express.com"

    /** MIMP 前端硬编码的签名密钥（非用户凭据）。 */
    const val MIMP_SECRET = "wwesldfs29aniversaryvdld29"

    const val MIMP_SYS_CODE = "MCS-MIMP-CORE"

    /** 身份码时间段起点：`Unix 秒 - 1640010000`。 */
    const val IDENTITY_EPOCH_OFFSET = 1640010000L

    const val ACS = "ACS"

    /** MIMP 请求签名，小写十六进制。 */
    fun signature(timestampMs: Long): String =
        md5Hex("token=$MIMP_SECRET&timestamp=$timestampMs&sysCode=$MIMP_SYS_CODE")

    /** 本地生成身份码；[timeSec] 用当前 Unix 秒，服务端每 3 分钟对齐一次。 */
    fun buildIdentityCode(timeSec: Long, staticSeg: String): String =
        "${timeSec - IDENTITY_EPOCH_OFFSET}$ACS$staticSeg"

    /** 从服务端下发的完整身份码里取 `ACS` 之后的 10 位静态段；结构不符返回 null。 */
    fun staticSegment(code: String): String? {
        val seg = code.substringAfter(ACS, "")
        return seg.takeIf { it.length == 10 && it.all(Char::isDigit) }
    }

    /**
     * 把 `loginByMobile` 的多个 `Set-Cookie` 拼成后续请求用的 Cookie 串。
     *
     * 只保留第一个 `k=v`，丢弃 Path/HttpOnly 等属性；必须至少出现一个 MIMP 会话键，
     * 否则视为验证码错误/登录失败，返回 null。
     */
    fun parseCookieHeader(setCookies: List<String>): String? {
        val cookies = linkedMapOf<String, String>()
        for (raw in setCookies) {
            val first = raw.substringBefore(';').trim()
            val eq = first.indexOf('=')
            if (eq <= 0) continue
            val key = first.substring(0, eq).trim()
            val value = first.substring(eq + 1).trim()
            if (key.isEmpty()) continue
            if (value.isEmpty() || value == "delete") {
                cookies.remove(key)
            } else {
                cookies[key] = value
            }
        }
        val hasSession = cookies.keys.any {
            it == "sessionId" || it == "JSESSIONID" || it == "_login_user_id_"
        }
        if (!hasSession) return null
        return cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    /** 11 位手机号中间四位打码；非 11 位原样返回，避免把短号/座机截坏。 */
    fun maskMobile(mobile: String): String =
        if (mobile.length == 11) mobile.replaceRange(3, 7, "****") else mobile

    private val mobileInText = Regex("""1[3-9]\d{9}""")

    /** 联系人串里出现的 11 位手机号打码；姓名等其他内容原样保留。 */
    fun maskContacts(text: String): String =
        mobileInText.replace(text) { maskMobile(it.value) }

    /** Cookie 串里是否已经有 MIMP 会话键（登录成功的判定）。 */
    fun hasSessionCookie(cookie: String): Boolean =
        cookie.split(';').any { part ->
            val key = part.substringBefore('=').trim()
            key == "sessionId" || key == "JSESSIONID" || key == "_login_user_id_"
        }

    /**
     * 从 MIMP Cookie 里取登录手机号（`_login_mobile_`，部分版本是 `login_mobile`）。
     * 取不到返回 null，UI 用「顺丰账号」兜底，不阻断登录。
     */
    fun mobileFromCookie(cookie: String): String? {
        val keys = setOf("_login_mobile_", "login_mobile", "mobile")
        for (part in cookie.split(';')) {
            val key = part.substringBefore('=').trim()
            if (key !in keys) continue
            val value = part.substringAfter('=', "").trim()
            val digits = value.filter(Char::isDigit)
            if (digits.isNotEmpty()) return digits
        }
        return null
    }

    private fun md5Hex(text: String): String =
        MessageDigest.getInstance("MD5")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
