package cn.edu.sicnu.scnujw.core.yishoufa

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 顺丰 MIMP H5 独立登录接口（不依赖微信）。
 *
 * 链路：
 * 1. `POST /mcs-mimp/sendValidCode`：手机号 + 极验 v4 四件套，发短信；
 * 2. `POST /mcs-mimp/loginByMobile`：短信验证码换 MIMP 会话 Cookie；
 * 登录由 `ui/yishoufa/SfMimpLoginSheet` 承载官方 H5 完成；本类只接收登录后的 Cookie：
 * 1. `POST .../studentService~createIdentityCode`：Cookie → 完整身份码（取静态段后本地生成）；
 * 2. `POST .../studentService~queryStudentWaittingWaybill`：Cookie → 校园待取件（取件码直出）。
 *
 * 只做只读查询；不写地址、不下单、不操作运单。
 */
class YishoufaApi(
    private val client: OkHttpClient = defaultClient(),
) {

    /** 出完整身份码，形如 `59990000ACS1234567890`；调用方取 `ACS` 之后的 10 位静态段。 */
    suspend fun createIdentityCode(cookie: String): String =
        withContext(Dispatchers.IO) {
            val (env, _) = post(
                "/mcs-mimp/commonPost/~memberManage~studentService~createIdentityCode",
                JSONObject(),
                cookie = cookie,
                referer = STUDENT_REFERER,
            )
            val code = env.optString("obj").trim()
            if (code.isBlank() || code == "null") {
                throw YishoufaException(env.optString("errorCode"), "身份码响应为空")
            }
            code
        }

    /** 校园待取件列表；接口不回运单号，取件码直接给出。 */
    suspend fun queryWaitingParcels(cookie: String): List<SfParcel> =
        withContext(Dispatchers.IO) {
            val (env, _) = post(
                "/mcs-mimp/commonPost/~memberManage~studentService~queryStudentWaittingWaybill",
                JSONObject(),
                cookie = cookie,
                referer = STUDENT_REFERER,
            )
            val array = env.optJSONArray("obj") ?: JSONArray()
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    add(
                        SfParcel(
                            storeName = item.text("storeName").orEmpty(),
                            pickUpCode = item.text("pickUpCode"),
                            waitingPickType = item.text("waitingPickType"),
                            originateContacts = item.text("originateContacts"),
                            destinationContacts = item.text("destinationContacts"),
                        ),
                    )
                }
            }
        }

    /** 统一 POST：签名头 + JSON 信封；返回解析后的信封与响应头（登录要读 Set-Cookie）。 */
    private fun post(
        path: String,
        body: JSONObject,
        cookie: String?,
        referer: String,
    ): Pair<JSONObject, okhttp3.Headers> {
        val timestamp = System.currentTimeMillis()
        val builder = Request.Builder()
            .url(YishoufaProtocol.MIMP_BASE + path)
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .header("User-Agent", UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("Content-Type", "application/json;charset=UTF-8")
            .header("timestamp", timestamp.toString())
            .header("signature", YishoufaProtocol.signature(timestamp))
            .header("sysCode", YishoufaProtocol.MIMP_SYS_CODE)
            .header("channel", "weixin")
            .header("platform", "OTHER")
            .header("Origin", YishoufaProtocol.MIMP_BASE)
            .header("Referer", YishoufaProtocol.MIMP_BASE + referer)
        if (!cookie.isNullOrBlank()) builder.header("Cookie", cookie)

        val response = try {
            client.newCall(builder.build()).execute()
        } catch (e: IOException) {
            throw YishoufaException(null, "网络异常：${e.message ?: e.javaClass.simpleName}")
        }
        response.use { resp ->
            val text = try {
                resp.body?.string().orEmpty()
            } catch (e: IOException) {
                throw YishoufaException(null, "读取响应失败：${e.message ?: e.javaClass.simpleName}")
            }
            if (!resp.isSuccessful) {
                throw YishoufaException(resp.code.toString(), "HTTP ${resp.code}")
            }
            val env = runCatching { JSONObject(text) }.getOrNull()
                ?: throw YishoufaException(null, "响应不是 JSON：${text.take(80)}")
            checkEnvelope(env)
            return env to resp.headers
        }
    }

    /**
     * MIMP 错误信封是 `errorCode/errorMessage`（区别于 e-mini 的 `code/msg`）。
     * `100111` 用户信息失效：清本地会话、重新登录；其他错误原样带出。
     */
    private fun checkEnvelope(env: JSONObject) {
        val code = env.text("errorCode")
        if (code != null) {
            throw YishoufaException(
                code = code,
                message = env.text("errorMessage") ?: env.text("message") ?: code,
            )
        }
        val raw = env.opt("success")
        val success = (raw as? Boolean)
            ?: (raw as? String)?.equals("true", ignoreCase = true)
            ?: env.has("obj")
        if (!success) {
            throw YishoufaException(
                code = env.text("code"),
                message = env.text("errorMessage") ?: env.text("message") ?: "请求失败",
            )
        }
    }

    private fun JSONObject.text(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() }

    companion object {
        private const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/144.0.0.0 Safari/537.36"

        private const val STUDENT_REFERER =
            "/origin/a/mimp-member-right/campusZoneId"

        private val JSON_MEDIA = "application/json;charset=UTF-8".toMediaType()

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
