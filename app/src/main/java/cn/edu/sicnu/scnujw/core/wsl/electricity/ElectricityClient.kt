package cn.edu.sicnu.scnujw.core.wsl.electricity

import cn.edu.sicnu.scnujw.core.net.SessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException

/** 业务失败（HTTP 恒 200，`code != 200` 才是失败）。`needReauth` 表示 microapp 身份不被认，要回微信重绑。 */
class ElectricityException(
    val code: Int,
    message: String,
    val needReauth: Boolean = false,
) : Exception(message)

data class ElectricityUser(val userId: Int, val applyId: Int)

data class ElectricityMeter(
    val id: Int,
    val type: Int,
    val typeName: String,
    val address: String,
    val balance: String,
    val readTime: String,
    val totalPower: String,
)

data class ElectricityAccount(
    val id: Int,
    val name: String,
    val balance: String,
    val totalScale: String,
    val meterCount: Int,
    val username: String,
    val meters: List<ElectricityMeter>,
)

/** 账单条目：消费/充值两个 tab 共用，字段取交集 + 一句摘要。 */
data class ElectricityBillEntry(
    val id: String,
    val date: String,
    val title: String,
    val subtitle: String,
    val amount: String,
    /** 本期用量（kWh），只读接口的 `dose`；充值记录没有这个值。 */
    val usage: String = "",
)


data class ElectricityBillPage(
    val entries: List<ElectricityBillEntry>,
    val totalAmount: String,
)

/**
 * 智能用电（能慧通）接口客户端。
 *
 * 关键事实（逆向文档 `scnu-wsl/apps/electricity/API.md`）：
 * - 后端 `electricity-api.sicnu.edu.cn`，路径 `/v1/wap/xxx`，**没有 token/cookie/签名**；
 * - 身份就是请求体里的 `tenantCode + userCode`（微生活的微信 openid）；
 * - 前端会 DES 加密 body，但**服务端不校验**，明文 JSON 同样 200 → 这里直接发明文；
 * - 响应恒 HTTP 200，业务状态看 `code`。
 */
object ElectricityClient {
    private const val BASE = "https://electricity-api.sicnu.edu.cn/v1/wap/"
    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

    /** ① openid → userId/applyId（后续所有请求都靠这两个 id） */
    suspend fun open(tenantCode: String, userCode: String): ElectricityUser {
        val body = JSONObject()
            .put("tenantCode", tenantCode)
            .put("userCode", userCode)
        val data = postJson("getUserInfo", body).optJSONObject("data")
            ?: throw ElectricityException(0, "账号信息为空", needReauth = true)
        val userId = data.optInt("id", 0)
        val applyId = data.optInt("apply_id", 0)
        if (userId <= 0 || applyId <= 0) {
            throw ElectricityException(0, "账号信息不完整", needReauth = true)
        }
        return ElectricityUser(userId = userId, applyId = applyId)
    }

    /** ② 首页的全部数据：余额总计 + 设备数 + 每块表（房间/抄表时间/余额） */
    suspend fun accounts(user: ElectricityUser): List<ElectricityAccount> {
        val body = JSONObject()
            .put("applyId", user.applyId)
            .put("userId", user.userId)
            .put("type", 0)
        val data = postJson("getAccountInfo", body).opt("data")
        val arr = data as? org.json.JSONArray ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    ElectricityAccount(
                        id = o.optInt("id"),
                        name = o.optString("account_name"),
                        balance = o.optString("balance"),
                        // 注意大小写：官方字段就是 totalScale
                        totalScale = o.optString("totalScale", o.optString("balance")),
                        meterCount = o.optInt("meter_info_count"),
                        username = o.optString("username"),
                        meters = parseMeters(o.optJSONArray("meter_info")),
                    )
                )
            }
        }
    }




    /** 消费/充值账单；`date` 传空串表示不限月份（传 `yyyy-MM` 只查该月），`page` 从 1 开始 */
    suspend fun bills(
        user: ElectricityUser,
        accountId: Int,
        recharge: Boolean,
        page: Int,
        limit: Int = 20,
        date: String = "",
    ): ElectricityBillPage {
        val body = JSONObject()
            .put("applyId", user.applyId)
            .put("userId", user.userId)
            .put("page", page)
            .put("limit", limit)
            .put("date", date)
            .put("type", "")
            .put("roomAccountId", accountId)
        val path = if (recharge) "getRechargeLog" else "getUseLog"
        val data = postJson(path, body).optJSONObject("data") ?: return ElectricityBillPage(emptyList(), "0.00")
        val list = data.optJSONArray("list") ?: org.json.JSONArray()
        val entries = buildList {
            for (i in 0 until list.length()) {
                val o = list.optJSONObject(i) ?: continue
                add(if (recharge) rechargeEntry(o) else useEntry(o))
            }
        }
        return ElectricityBillPage(entries, data.optString("total", "0.00"))
    }

    private fun parseMeters(arr: org.json.JSONArray?): List<ElectricityMeter> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    ElectricityMeter(
                        id = o.optInt("id"),
                        type = o.optInt("type"),
                        typeName = o.optString("typeName").ifBlank { typeLabel(o.optInt("type")) },
                        // 官方拼写就是 bingingAddress（少一个 t）
                        address = o.optString("bingingAddress").ifBlank { "未命名设备" },
                        balance = o.optString("balance"),
                        readTime = o.optString("read_time"),
                        totalPower = o.optString("total_power"),
                    )
                )
            }
        }
    }

    private fun useEntry(o: JSONObject) = ElectricityBillEntry(        id = o.optString("id"),
        date = o.optString("date"),
        title = o.optString("typeName").ifBlank { "用能" },
        subtitle = buildString {
            val dose = o.optString("dose")
            val last = o.optString("last_scale")
            val now = o.optString("scale")
            if (dose.isNotBlank()) append("用量 ").append(dose).append(" kWh")
            if (last.isNotBlank() && now.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(last).append(" → ").append(now)
            }
        },
        amount = o.optString("dose_amount"),
        usage = o.optString("dose"),
    )

    private fun rechargeEntry(o: JSONObject) = ElectricityBillEntry(
        id = o.optString("id"),
        date = o.optString("date", o.optString("created_at")),
        title = o.optString("typeName").ifBlank { "充值" },
        subtitle = o.optString("pay_type"),
        amount = o.optString("order_amount"),
    )

    fun typeLabel(type: Int): String = when (type) {
        1 -> "电表"
        2 -> "水表"
        3 -> "热水表"
        else -> "表"
    }


    private suspend fun postJson(path: String, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(BASE + path)
            .post(body.toString().toRequestBody(JSON_TYPE))
            .header("Accept", "application/json")
            .build()
        SessionManager.followClient.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val json = runCatching { JSONObject(text) }.getOrElse { throw IOException("响应不是 JSON") }
            val code = json.optInt("code", -1)
            if (code != 200) {
                val msg = json.optString("message").ifBlank { "服务返回 $code" }
                // 501 = 用户ID不存在 / 用户无授权信息 → openid 不被认，需要回微生活重绑
                throw ElectricityException(code, msg, needReauth = code == 501)
            }
            json
        }
    }
}
