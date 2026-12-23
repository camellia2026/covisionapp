package cn.edu.sicnu.scnujw.core.wsl.vcard

import android.util.Log

import cn.edu.sicnu.scnujw.core.net.executeUpgrading
import cn.edu.sicnu.scnujw.core.wsl.WslSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 川师一卡通付款码。金额单位与接口一致：分。 */
data class EpayCode(
    val qrcode: String,
    val qrcodeId: String,
    val amountFen: Int,
    val name: String,
    val timestamp: String,
)

/**
 * 一卡通（epay.sicnu.edu.cn）付款码接口。
 *
 * 链路：`pay-code` 换 20 位动态码 → `qrcode` 302 到 epay 桥接页（落地时下发 SESSION）→
 * `check` 换 ticket → `qrexchange` 换 jwt → `qrcode` 出码。整个链路依赖同一份 Cookie，
 * 所以每次调用自建一次性 CookieJar，既不与全站会话混用，也不把支付态留在内存里。
 *
 * 安全约定：`userCode`、ticket、jwt、qrcode 都是凭据，不打印日志、不写文件；
 * 任何一步失败都返回 null，由界面清掉旧码并重试。
 */
object EpayApi {
    private const val PATH_PAY_CODE = "/wap/vcard/pay-code"
    private const val PATH_QRCODE = "/wap/vcard/qrcode"
    private const val PATH_CHECK = "/api/sicnu/check"
    private const val PATH_EXCHANGE = "/code/v1/qrexchange"
    private const val PATH_QRCODE_V1 = "/code/v1/qrcode"
    private const val PATH_QUERY = "/code/v1/qrquery"

    /** 拉一张新码；任一步失败返回 null。 */
    suspend fun fetchEpayCode(session: WslSession): EpayCode? = withContext(Dispatchers.IO) {
        try {
            fetchOnce(session)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 付款码失败时留一行可诊断的日志：异常类 + 去掉 query 的消息（不含票据/码）。
            Log.w("EpayApi", "code fail: ${e.javaClass.simpleName}: ${e.message?.substringBefore('?')}")
            null
        }
    }

    /**
     * 查这一单是否已支付（可选能力）。只认 `notifyStatus == "success"`；
     * 网络 / 解析失败返回 null，与「明确未支付」区分开。
     */
    suspend fun queryPaid(
        session: WslSession,
        ticket: String,
        jwt: String,
        qrcodeId: String,
    ): Boolean? = withContext(Dispatchers.IO) {
        if (ticket.isBlank() || jwt.isBlank() || qrcodeId.isBlank()) return@withContext null
        try {
            val call = EpayCall(session)
            val body = JSONObject().put("qrcodeId", qrcodeId).toString()
            val json = call.postJson(PATH_QUERY, ticket, jwt, body)
            val status = json.field("notifyStatus")
            if (status.isEmpty()) null else status.equals("success", ignoreCase = true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchOnce(session: WslSession): EpayCode {
        val call = EpayCall(session)

        // ① 20 位动态付款码
        val payCode = call.getSaas(PATH_PAY_CODE).extractPayCode()
            ?: throw IOException("付款码为空")

        // ② qrcode 返回 302；③ 跟随 Location 落地桥接页，SESSION 写进本次 CookieJar
        val qrcodeUrl = (SAAS_BASE + PATH_QRCODE).toHttpUrl().newBuilder()
            .addQueryParameter("code", payCode)
            .addQueryParameter("tenantCode", session.tenantCode)
            .addQueryParameter("userCode", session.userCode)
            .build()
        call.direct.newCall(call.saasRequest(qrcodeUrl).build()).execute().use { resp ->
            if (!resp.isSuccessful && !resp.isRedirect) throw IOException("HTTP ${resp.code}")
            val bridge = resp.bridgeUrl() ?: throw IOException("未拿到支付页地址")
            call.follow.executeUpgrading(
                Request.Builder()
                    .url(bridge)
                    .header("User-Agent", WECHAT_UA)
                    .header("Referer", "https://epay.sicnu.edu.cn/")
                    .get()
                    .build()
            ).use { page ->
                if (!page.isSuccessful) throw IOException("HTTP ${page.code}")
            }
        }

        // ④ check → 36 位 ticket
        val ticketRaw = call.follow.executeUpgrading(
            call.epayRequest(PATH_CHECK).get().build()
        ).use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
        val ticket = extractTicket(ticketRaw) ?: throw IOException("未拿到票据")

        // ⑤ qrexchange → jwt（接口同时可能下发新 ticket）
        val exchange = call.postJson(PATH_EXCHANGE, ticket, null, "{}")
        val jwt = exchange.field("jwt")
        if (jwt.isEmpty()) throw IOException("未拿到凭证")
        val nextTicket = exchange.field("ticket").ifBlank { ticket }

        // ⑥ 出码
        val json = call.postJson(PATH_QRCODE_V1, nextTicket, jwt, "{}")
        val qrcode = json.field("qrcode")
        val qrcodeId = json.field("qrcodeId")
        if (qrcode.isEmpty() || qrcodeId.isEmpty()) throw IOException("二维码为空")
        return EpayCode(
            qrcode = qrcode,
            qrcodeId = qrcodeId,
            amountFen = json.field("amount").toIntOrNull() ?: 0,
            name = json.field("name"),
            timestamp = json.field("timestamp"),
        )
    }
}

private const val SAAS_BASE = "https://saas-api.sicnu.edu.cn/api"
private const val EPAY_BASE = "https://epay.sicnu.edu.cn"

/** epay 的桥接页只在微信 UA 下返回，否则连接悬挂到超时（实测 okhttp UA 0 字节超时）。 */
private const val WECHAT_UA =
    "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/120.0.0.0 Mobile Safari/537.36 MicroMessenger/8.0.72.2420(0x28002851) WeChat/arm64"
private const val EPAY_REFERER = "https://epay.sicnu.edu.cn/qrcode/"

/** 单请求 10s：链路共 4 次往返，界面每 10s 刷一次也不会无限堆积。 */
private val baseClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        // 重定向在 executeUpgrading 里逐跳升级（见 core/net/SicnuHttp.kt），
        // 不依赖 interceptor：OkHttp 跟随 302 时不经过 application interceptor。
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()
}

/** 一次取码调用独占的会话：两个 client 共用 CookieJar，区别只在是否跟随后续重定向。 */
private class EpayCall(private val session: WslSession) {
    private val jar = MemoryCookieJar()

    /** 用于 saas 的 qrcode：不自动跟随，先拿到 302 的 Location。 */
    val direct: OkHttpClient = baseClient.newBuilder()
        .cookieJar(jar)
        .followRedirects(false)
        .build()

    /** 用于桥接页与 epay 接口：需要跟随重定向。 */
    /** 关闭自动重定向：桥接页会给 `http://` Location，必须每跳先升级再发（见 executeUpgrading）。 */
    val follow: OkHttpClient = baseClient.newBuilder()
        .cookieJar(jar)
        .followRedirects(false)
        .build()

    fun saasRequest(url: HttpUrl): Request.Builder = Request.Builder()
        .url(url)
        .header("tenantCode", session.tenantCode)
        .header("userCode", session.userCode)
        .header("Accept", "application/json")

    /** saas 接口只认 tenantCode/userCode 请求头；`pay-code` 是 GET（POST 回 405）。 */
    fun getSaas(path: String): JSONObject {
        val req = saasRequest((SAAS_BASE + path).toHttpUrl()).get().build()
        return executeJson(direct, req)
    }

    fun epayRequest(path: String): Request.Builder = Request.Builder()
        .url(EPAY_BASE + path)
        .header("User-Agent", WECHAT_UA)
        .header("Referer", EPAY_REFERER)
        .header("Accept", "application/json")

    fun postJson(path: String, ticket: String, jwt: String?, body: String): JSONObject {
        val builder = epayRequest(path)
            .header("Ticket", ticket)
            .post(body.toRequestBody(JSON_TYPE))
        if (!jwt.isNullOrBlank()) builder.header("Authorization", jwt)
        return executeJson(follow, builder.build())
    }

    companion object {
        private val JSON_TYPE = "application/json".toMediaType()
        private val FORM_TYPE = "application/x-www-form-urlencoded".toMediaType()
    }
}

/** 一次取码专用：只活在一次调用里，不共享、不落盘。 */
private class MemoryCookieJar : CookieJar {
    private val cookies = mutableListOf<Cookie>()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        cookies.forEach { fresh ->
            this.cookies.removeAll {
                it.name == fresh.name && it.domain == fresh.domain && it.path == fresh.path
            }
            this.cookies.add(fresh)
        }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> =
        cookies.filter { it.matches(url) }
}

private fun executeJson(client: OkHttpClient, req: Request): JSONObject {
    client.executeUpgrading(req).use { resp ->
        val raw = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
        return runCatching { JSONObject(raw) }.getOrElse { throw IOException("响应不是 JSON") }
    }
}

/** 302 的 Location；200 时兼容 body 直接给地址的网关。 */
private fun Response.bridgeUrl(): HttpUrl? {
    header("Location")?.let { return request.url.resolve(it) }
    val body = body?.string().orEmpty().trim()
    if (body.isEmpty()) return null
    body.trim('"').takeIf { it.startsWith("http") }?.let { return it.toHttpUrl() }
    val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
    val value = json.field("url").ifBlank { json.field("data") }.ifBlank { json.field("redirect") }
    return value.takeIf { it.startsWith("http") }?.toHttpUrl()
}

/** `pay-code` 的 data 可能是字符串、数字或对象，统一取成动态码。 */
private fun JSONObject.extractPayCode(): String? {
    val data = opt("data") ?: return null
    val raw = when (data) {
        is String -> data
        is JSONObject -> data.text("code").ifBlank { data.text("pay_code") }
        is Number -> data.toString()
        else -> ""
    }.trim()
    return raw.takeIf { it.isNotEmpty() }
}

/** check 正常返回裸 uuid；兼容 JSON 包一层的情况。 */
private fun extractTicket(raw: String): String? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    runCatching { JSONObject(text) }.getOrNull()?.let { o ->
        val direct = o.text("ticket").ifBlank { o.text("data") }.ifBlank { o.text("uuid") }
        if (direct.isNotEmpty()) return direct
    }
    val bare = text.trim('"', ' ', '\n', '\r')
    return bare.takeIf { UUID.matches(it) }
}

private val UUID = Regex(
    "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
)

/** 先取根字段，再取 data 对象里的同名字段。 */
private fun JSONObject.field(key: String): String {
    text(key).takeIf { it.isNotEmpty() }?.let { return it }
    return optJSONObject("data")?.text(key).orEmpty()
}

/** 单个字段的字符串值；缺失 / JSON null 一律空串。 */
private fun JSONObject.text(key: String): String {
    val value = opt(key) ?: return ""
    if (value is JSONObject) return ""
    val s = value.toString().trim()
    return if (s == "null") "" else s
}
