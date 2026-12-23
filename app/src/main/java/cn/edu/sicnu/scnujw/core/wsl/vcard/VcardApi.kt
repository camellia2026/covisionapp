package cn.edu.sicnu.scnujw.core.wsl.vcard

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import cn.edu.sicnu.scnujw.core.net.SessionManager
import cn.edu.sicnu.scnujw.core.wsl.WslSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate

/** 电子钱包余额。字段可能缺失，缺失值一律空串，由界面决定怎么显示。 */
data class VcardWallet(
    val balance: String,
    val totalBalance: String,
    /** 0 未绑定 / 1 已绑定 / 2 已解绑 / 3 已挂失 */
    val oneCardStatus: Int,
    val status: Int,
)

/** 一条流水。官方字段尚未抓到，[money]/[createdAt]/[desc] 都做了多字段兜底。 */
data class VcardEntry(
    val money: String,
    val createdAt: String,
    val desc: String,
    /** 原始 JSON，描述缺失时界面截前 60 字兜底。 */
    val raw: String,
)

data class VcardRecords(
    val list: List<VcardEntry>,
    val count: Int,
)

/**
 * 一卡通 / 电子钱包（微生活 vcard）只读接口。
 *
 * 逆向依据：工作区 `scnu-wsl/apps/vcard/API.md`。所有请求只带两个头
 * `tenantCode` + `userCode`，无 cookie / Bearer / 签名，请求体是表单编码。
 *
 * 安全约定：`userCode` 等同身份凭据、`pay-code` 等同支付凭据 —— 这里不打印日志、
 * 不写文件；付款码只由调用方按需拉取并在离开页面时丢弃。
 */
object VcardApi {
    private const val BASE = "https://saas-api.sicnu.edu.cn/api"

    private const val PATH_USER_INFO = "/wap/vcard/user-info"
    private const val PATH_PAY_CODE = "/wap/vcard/pay-code"
    private const val PATH_BAR_CODE = "/wap/vcard/bar-code"
    private const val PATH_RECORD = "/wap/vcard/record"

    private val FORM = "application/x-www-form-urlencoded".toMediaType()

    /** `POST /wap/vcard/user-info`（空 body）→ 电子钱包余额与一卡通绑定状态。 */
    suspend fun wallet(session: WslSession): VcardWallet? {
        val json = request(url(PATH_USER_INFO), session, "".toRequestBody(FORM))
        val data = json.optJSONObject("data") ?: return null
        return VcardWallet(
            balance = data.text("balance"),
            totalBalance = data.text("total_balance"),
            oneCardStatus = data.optInt("one_card_status", 0),
            status = data.optInt("status", 0),
        )
    }

    /** `GET /wap/vcard/pay-code` → 20 位动态付款码；拿不到返回 null。 */
    suspend fun payCode(session: WslSession): String? {
        val json = request(url(PATH_PAY_CODE), session)
        val data = json.opt("data")
        val raw = when (data) {
            null -> ""
            is String -> data
            is JSONObject -> data.text("code").ifBlank { data.text("pay_code") }
            is Number -> data.toString()
            else -> ""
        }.trim()
        return raw.takeIf { it.isNotEmpty() }
    }

    /** `GET /wap/vcard/bar-code?code=…` → Code128 的 base64 PNG。 */
    suspend fun barCodePng(session: WslSession, code: String): Bitmap? = withContext(Dispatchers.IO) {
        if (code.isBlank()) return@withContext null
        val url = url(PATH_BAR_CODE).newBuilder()
            .addQueryParameter("code", code)
            .addQueryParameter("tenantCode", session.tenantCode)
            .addQueryParameter("userCode", session.userCode)
            .build()
        val json = request(url, session)
        val raw = json.text("data")
        if (raw.isEmpty()) return@withContext null
        // 兼容 `data:image/png;base64,` 前缀
        val payload = raw.substringAfter("base64,", raw)
        val bytes = runCatching { Base64.decode(payload, Base64.DEFAULT) }.getOrNull()
            ?: return@withContext null
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
    }

    /** `POST /wap/vcard/record`（`date=YYYY-MM-DD&type=1`）→ 当日消费流水。 */
    suspend fun records(
        session: WslSession,
        date: LocalDate,
        type: Int = 1,
    ): VcardRecords {
        val form = FormBody.Builder()
            .add("date", date.toString())
            .add("type", type.toString())
            .build()
        val json = request(url(PATH_RECORD), session, form)
        val root = json.optJSONObject("data")
        val arr = root?.optJSONArray("data") ?: json.optJSONArray("data") ?: JSONArray()
        val entries = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    VcardEntry(
                        money = o.firstText("money", "amount", "pay_money", "trade_money"),
                        createdAt = o.firstText("created_at", "createdAt", "create_time", "time", "date"),
                        desc = o.firstText("desc", "remark", "type_name", "title", "name"),
                        raw = o.toString(),
                    )
                )
            }
        }
        return VcardRecords(
            list = entries,
            count = root?.optInt("count", entries.size) ?: entries.size,
        )
    }

    private fun url(path: String) = (BASE + path).toHttpUrl()

    private suspend fun request(
        url: HttpUrl,
        session: WslSession,
        body: RequestBody? = null,
    ): JSONObject = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(url)
            .header("tenantCode", session.tenantCode)
            .header("userCode", session.userCode)
            .header("Accept", "application/json")
        if (body != null) builder.post(body)
        SessionManager.followClient.newCall(builder.build()).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw VcardException(resp.code, "服务返回 ${resp.code}")
            val json = runCatching { JSONObject(text) }.getOrElse {
                throw IOException("响应不是 JSON")
            }
            val code = json.optInt("code", 200)
            if (code != 200) {
                throw VcardException(
                    code = code,
                    message = json.optString("message").ifBlank { "服务返回 $code" },
                    // 401 / 501：openid 不被认，要回微生活重绑
                    needReauth = code == 401 || code == 501,
                )
            }
            json
        }
    }

    /** 单个字段的字符串值；缺失 / JSON null 一律空串。 */
    private fun JSONObject.text(key: String): String {
        val value = opt(key) ?: return ""
        if (value is JSONObject || value is JSONArray) return ""
        val s = value.toString().trim()
        return if (s == "null") "" else s
    }

    /** 取第一个非空字段；数字字段转成字符串，对象/数组忽略。 */
    private fun JSONObject.firstText(vararg keys: String): String {
        keys.forEach { key ->
            text(key).takeIf { it.isNotEmpty() }?.let { return it }
        }
        return ""
    }
}

/** 业务失败（HTTP 恒 200，`code != 200` 才是失败）。[needReauth] 表示要回微生活重绑。 */
class VcardException(
    val code: Int,
    message: String,
    val needReauth: Boolean = false,
) : Exception(message)
