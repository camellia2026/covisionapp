package cn.edu.sicnu.scnujw.core.zhuli

import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * 住理生活请求签名（纯函数，单测覆盖）。
 *
 * 与官方客户端一致：
 * 1. 取参数里除 `sign` 外的非空项，按 key 字典序排序；
 * 2. 字符串值先做 JSON 引号编码（嵌套对象用 `toString()`）；
 * 3. 拼成 `k=v&k=v`，去掉所有引号与空格，末尾追加 `&key=<secret>`；
 * 4. MD5 后转大写。
 *
 * 登录 / 图形验证码用 App 内置的 [APP_KEY]；业务请求用登录返回的 `session_secret`。
 */
object ZhuliSign {
    /** 住理官方 App 内置的公共 key（不是用户凭据）；登录与验证码接口用它签名。 */
    const val APP_KEY = "6d5dbb85b949447a95ff8fda9a9b759b"

    fun sign(params: JSONObject, secret: String): String {
        val keys = params.keys().asSequence().toList().sorted()
        val pairs = keys.mapNotNull { key ->
            val value = params.opt(key)
            if (key == "sign" || value == null || value == JSONObject.NULL) return@mapNotNull null
            if (value is String && value.isEmpty()) return@mapNotNull null
            val encoded = if (value is String) JSONObject.quote(value) else value.toString()
            "$key=$encoded"
        }
        val raw = pairs.joinToString("&").replace("\"", "").replace(" ", "") + "&key=$secret"
        return md5(raw).uppercase()
    }

    /** 只编码 query，不改动传入的参数对象。 */
    fun query(params: JSONObject): String {
        val keys = params.keys().asSequence().toList().sorted()
        return keys.joinToString("&") { key ->
            val value = params.opt(key)
            val text = when (value) {
                null, JSONObject.NULL -> ""
                is String -> value
                else -> value.toString()
            }
            URLEncoder.encode(key, "UTF-8") + "=" + URLEncoder.encode(text, "UTF-8")
        }
    }

    fun md5(text: String): String =
        MessageDigest.getInstance("MD5")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
