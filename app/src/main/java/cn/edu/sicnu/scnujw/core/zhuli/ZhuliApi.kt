package cn.edu.sicnu.scnujw.core.zhuli

import android.os.Build
import android.util.Base64
import android.util.Log
import cn.edu.sicnu.scnujw.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 住理生活只读 + 出水接口。
 *
 * 平台口径（2026-11-13 真机验证）：
 *  - 登录 / 验证码：`https://pm.whxinna.com/webapi/users/…`，用 App 内置 key 签名；
 *  - 业务：登录返回的 `server_addr/webapi/v1/…`，用 `session_secret` 签名，
 *    参数追加 `user_id/identitycode/pid/appid`；
 *  - 饮水设备：`device_type` 2 或 4，`consume_type = "drinking"`。
 *
 * 所有请求都是 GET + query；响应 `data` 可能是 base64 包裹的 JSON。
 */
object ZhuliApi {
    private const val PLATFORM = "https://pm.whxinna.com"
    private const val APP_VERSION = "3.12.11"
    private const val API_PREFIX = "/webapi/v1/"

    /**
     * 验证码接口会下发 `csrfToken`，登录必须带上；官方 H5 靠浏览器 Cookie 自动完成。
     * 这里用内存 CookieJar 复现，不落盘。
     */
    private val cookieStore = mutableMapOf<String, List<Cookie>>()
    private val cookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            synchronized(cookieStore) { cookieStore[url.host] = cookies }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(cookieStore) {
            cookieStore[url.host].orEmpty().filter { it.matches(url) }
        }
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cookieJar(cookieJar)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    /** 登出/换号时清掉平台 Cookie（csrfToken 等）。 */
    fun clearCookies() {
        synchronized(cookieStore) { cookieStore.clear() }
    }

    /** 图形验证码：返回 SVG 原文或 `data:image/...`，由界面用 WebView 渲染。 */
    suspend fun captcha(phone: String): String = withContext(Dispatchers.IO) {
        val data = platformGet("/webapi/users/get_login_code", JSONObject().put("phone", phone))
        val obj = decodeData(data) as? JSONObject
            ?: throw ZhuliException("验证码格式无法识别")
        obj.optString("codeImg").trim().takeIf { it.isNotEmpty() }
            ?: throw ZhuliException("平台没有返回验证码，请重试")
    }

    suspend fun login(
        phone: String,
        password: String,
        captcha: String,
        deviceToken: String = "",
    ): ZhuliSession = withContext(Dispatchers.IO) {
        // 与官方 H5 的 payload 保持一致：没有 user_extends；systemType 小写 android。
        val params = JSONObject()
            .put("phone", phone)
            .put("pwd", password)
            .put("code", captcha)
            .put("appVersion", APP_VERSION)
            .put("systemType", "android")
            .put("systemVersion", Build.VERSION.RELEASE)
            .put("deviceModel", Build.MODEL)
            .put("deviceToken", deviceToken)

        val raw = platformGet("/webapi/users/login", params)
        val obj = decodeData(raw) as? JSONObject
            ?: throw ZhuliException("登录返回格式无法识别（data=${raw?.let { it::class.simpleName } ?: "null"}）")
            val user = obj.optJSONObject("user_info")
                ?: throw ZhuliException("请先在住理生活完成学校绑定")
            val server = obj.optJSONObject("server_info")
                ?: throw ZhuliException("请先在住理生活完成学校绑定")
            if (user.has("is_pwd") && user.optInt("is_pwd", 1) == 0) {
                throw ZhuliException("请先在住理生活设置密码")
            }

            val addr = server.optString("server_addr").trim().trimEnd('/')
            if (!addr.startsWith("https://")) throw ZhuliException("项目服务器地址不可用")
            val secret = server.optString("session_secret").ifBlank { server.optString("appsecret") }
            val token = obj.optString("platform_token")
            val userId = user.opt("id").toString()
            val identity = user.optString("identity_code")
            if (token.isEmpty() || secret.isEmpty() || userId.isEmpty() || identity.isEmpty()) {
                throw ZhuliException("住理登录信息不完整，请在官方应用核对账户")
            }

            val base = ZhuliSession(
                platformToken = token,
                serverAddr = addr,
                sessionSecret = secret,
                serverAppId = server.opt("server_appid").toString(),
                serverId = server.opt("server_id").toString(),
                userId = userId,
                identityCode = identity,
                phone = phone,
                mobile = user.optString("phone").ifBlank { phone },
                balance = balanceOf(user),
            )
            // 登录响应的 balance 是 0；正确余额在账户详情的 total_balance（官方 App 口径）。
            val detail = try {
                userDetail(base)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            val freshBalance = detail?.let {
                val value = it.opt("total_balance") ?: it.opt("balance")
                if (value == null || value == JSONObject.NULL) null else value.toString()
            }
            val createdAt = detail?.optString("create_at")?.takeIf { it.isNotBlank() }
            base.copy(
                balance = freshBalance ?: base.balance,
                createdAt = createdAt ?: base.createdAt,
            )
        }

    /** 账户详情（余额在 `total_balance` / `balance`）。 */
    suspend fun userDetail(session: ZhuliSession): JSONObject = withContext(Dispatchers.IO) {
        businessGet(
            session,
            "staff/get_user_detail_by_id",
            JSONObject().put("id", session.userId),
        ) as? JSONObject ?: throw ZhuliException("账户信息为空")
    }

    suspend fun device(session: ZhuliSession, id: String): ZhuliDevice =
        withContext(Dispatchers.IO) {
            val obj = businessGet(
                session,
                "device/get_by_id",
                JSONObject().put("id", id),
            ) as? JSONObject ?: throw ZhuliException("设备不存在或已下线")
            val deviceId = obj.optString("device_id").ifBlank { obj.optString("id") }
            if (deviceId.isEmpty()) throw ZhuliException("设备编号为空")
            ZhuliDevice(
                id = deviceId,
                name = obj.optString("device_name").ifBlank { obj.optString("name") },
                location = listOf("building_name", "floor_name", "room_name")
                    .map { obj.optString(it).trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString(" "),
                deviceType = obj.optInt("device_type", -1),
                status = obj.optInt("status", -1),
                netType = obj.optInt("net_type", 0),
                primaryNetType = obj.optInt("primary_consume_net_type", 0),
                changeNetwork = obj.optBoolean("change_network", false),
                netModule = obj.optString("net_module"),
                raw = obj.toString(),
            )
        }

    /**
     * 与官方客户端一致：优先 `primary_consume_net_type`，否则 `net_type`，
     * 再退回 `net_module` 列表；只接受联网类型 1/2/5/6/7。
     */
    fun selectNetType(device: ZhuliDevice): Int {
        if (device.changeNetwork) {
            throw ZhuliException("这台设备要求蓝牙切换，请在住理生活中使用")
        }
        val primary = device.primaryNetType
        val selected = if (primary > 0) primary else device.netType
        if (selected in SUPPORTED_NET_TYPES) return selected
        if (primary > 0) throw ZhuliException("设备要求的通信方式暂不支持，请使用住理生活")
        device.netModule.split(',')
            .mapNotNull { it.trim().toIntOrNull() }
            .firstOrNull { it in SUPPORTED_NET_TYPES }
            ?.let { return it }
        throw ZhuliException("此设备需要蓝牙或离线通信，App 暂不支持")
    }

    /** 让设备上报在线状态并切到消费模式；开始出水前必须调用。 */
    suspend fun collect(session: ZhuliSession, device: ZhuliDevice, netType: Int) {
        withContext(Dispatchers.IO) {
            businessGet(session, "device/collect_gprs_device_status", orderParams(session, device, netType))
        }
    }

    /** 创建订单；返回原始对象（`order_id` 可能叫 `order_id` 或 `id`）。 */
    suspend fun createOrder(session: ZhuliSession, device: ZhuliDevice, netType: Int): JSONObject =
        withContext(Dispatchers.IO) {
            when (val data = businessGet(session, "consume/create_order", orderParams(session, device, netType))) {
                is JSONObject -> data
                is String -> JSONObject().put("order_id", data)
                else -> JSONObject()
            }
        }

    /** 当前账号正在进行的订单；只保留饮水类型。 */
    suspend fun activeDrinkingOrders(session: ZhuliSession): List<JSONObject> =
        withContext(Dispatchers.IO) {
            val data = businessGet(
                session,
                "consume/get_staff_consumeing",
                JSONObject().put("net_type", "[1,5,6,16,32,64,80]"),
            )
            val arr = when (data) {
                is JSONArray -> data
                is JSONObject -> data.optJSONArray("list")
                    ?: data.optJSONArray("records")
                    ?: JSONArray()
                else -> JSONArray()
            }
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .filter { it.optString("consume_type") == "drinking" }
        }

    suspend fun bill(session: ZhuliSession, orderId: String): ZhuliBill =
        withContext(Dispatchers.IO) {
            val obj = businessGet(
                session,
                "staff/get_bill_detail_by_id",
                JSONObject().put("bill_id", orderId).put("use_type", "consume"),
            ) as? JSONObject ?: throw ZhuliException("账单信息为空")
            ZhuliBill(
                orderId = orderId,
                status = obj.optString("status"),
                amount = obj.optString("consume_money").takeIf { it.isNotBlank() },
            )
        }

    suspend fun endOrder(session: ZhuliSession, orderId: String, deviceId: String) {
        withContext(Dispatchers.IO) {
            businessGet(
                session,
                "consume/remote_end_order",
                JSONObject().put("order_id", orderId).put("device_id", deviceId),
            )
        }
    }

    suspend fun records(session: ZhuliSession, start: String, end: String): JSONArray =
        withContext(Dispatchers.IO) {
            val data = businessGet(
                session,
                "consume/list_record_by_staffid",
                JSONObject()
                    .put("staff_id", session.userId)
                    .put("start", start)
                    .put("end", end),
            )
            when (data) {
                is JSONArray -> data
                is JSONObject -> data.optJSONArray("records") ?: data.optJSONArray("list") ?: JSONArray()
                else -> JSONArray()
            }
        }

    /** 消费账单：只保留饮水类型，按时间倒序，最多 20 条。 */
    suspend fun bills(session: ZhuliSession, start: String, end: String): List<ZhuliBillItem> =
        withContext(Dispatchers.IO) { parseBills(records(session, start, end)) }

    /* ─────────────────────────── 内部 ─────────────────────────── */

    private fun orderParams(session: ZhuliSession, device: ZhuliDevice, netType: Int): JSONObject =
        JSONObject()
            .put("device_id", device.id)
            .put("send_to_device", 1)
            .put("staff_id", session.userId)
            .put("act", "consume")
            .put("net_type", netType)
            .put("port_name", 0)

    private fun platformGet(path: String, params: JSONObject): Any? {
        val signed = JSONObject(params.toString())
        // 官方 H5 的 sendauthget 对每个 auth 请求都追加这三项再签名。
        signed.put("oauth_type", "android")
        signed.put("timestamp", (System.currentTimeMillis() / 1000).toString())
        signed.put("noncestr", nonce())
        signed.put("sign", ZhuliSign.sign(signed, ZhuliSign.APP_KEY))
        val json = getJson(PLATFORM + path + "?" + ZhuliSign.query(signed))
        checkResult(json)
        return json.opt("data")
    }

    private fun nonce(): String {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        val random = java.security.SecureRandom()
        return buildString { repeat(32) { append(chars[random.nextInt(chars.length)]) } }
    }

    private fun businessGet(session: ZhuliSession, path: String, params: JSONObject): Any? {
        val signed = JSONObject(params.toString())
        // 与官方 H5 的 sendappget 一致：业务请求也必须带这三项，否则服务端回 result:false。
        signed.put("oauth_type", "android")
        signed.put("timestamp", (System.currentTimeMillis() / 1000).toString())
        signed.put("noncestr", nonce())
        signed.put("user_id", session.userId)
        signed.put("identitycode", session.identityCode)
        signed.put("pid", session.serverAppId)
        signed.put("appid", session.serverId)
        signed.put("sign", ZhuliSign.sign(signed, session.sessionSecret))

        val url = session.serverAddr + API_PREFIX + path + "?" + ZhuliSign.query(signed)
        val json = getJson(url)
        val sign = json.optString("sign")
        if (sign.isNotEmpty() && ZhuliSign.sign(json, session.sessionSecret) != sign) {
            throw ZhuliException("响应校验失败，请重新登录", needReauth = true)
        }
        checkResult(json)
        return decodeData(json.opt("data"))
    }

    private fun getJson(url: String): JSONObject {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()
        client.newCall(request).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val snippet = text.replace(Regex("\\s+"), " ").take(200)
                throw IOException("HTTP ${resp.code}" + if (snippet.isNotEmpty()) "：$snippet" else "")
            }
            return runCatching { JSONObject(text) }
                .getOrElse { throw IOException("响应不是 JSON：" + text.take(120)) }
        }
    }

    private fun checkResult(json: JSONObject) {
        if (json.optBoolean("result", false)) return
        val raw = json.optString("err_msg").ifBlank { json.optString("msg") }
        val needReauth = raw in REAUTH_ERRORS
        val message = when {
            raw == "CAPTCHA_REQUIRED" || raw == "CAPTCHA_ERROR" -> "需要图形验证码，请刷新后重试"
            needReauth -> "住理登录已失效，请重新登录"
            raw.isNotEmpty() -> raw
            else -> "住理请求未成功"
        }
        val code = json.optString("code")
        val trace = json.optString("traceCode")
        val detail = buildList {
            if (raw.isNotEmpty() && raw != message) add(raw)
            if (code.isNotEmpty() && code != "0") add("code=$code")
            if (trace.isNotEmpty()) add("trace=$trace")
        }.joinToString("，")
        val final = if (detail.isEmpty()) message else "$message（$detail）"
        if (BuildConfig.DEBUG) Log.w("ZhuliApi", "request failed: $final")
        throw ZhuliException(final, raw, needReauth)
    }

    /** `data` 可能是 base64 包裹的 JSON、也可能是明文 JSON。 */
    private fun decodeData(value: Any?): Any? {
        if (value is JSONObject || value is JSONArray) return value
        if (value !is String) return value

        fun parse(text: String): Any? {
            val t = text.trim()
            return when {
                t.startsWith("{") -> runCatching { JSONObject(t) }.getOrNull()
                t.startsWith("[") -> runCatching { JSONArray(t) }.getOrNull()
                else -> null
            }
        }

        // URL-safe 与标准 base64 都试一次：谁能解析成 JSON 用谁，避免解码成功但内容是乱码。
        val candidates = listOfNotNull(
            runCatching { String(Base64.decode(value, Base64.URL_SAFE or Base64.NO_WRAP)) }.getOrNull(),
            runCatching { String(Base64.decode(value, Base64.DEFAULT)) }.getOrNull(),
        )
        for (candidate in candidates) parse(candidate)?.let { return it }
        return candidates.firstOrNull() ?: value
    }

    /** 纯函数（单测覆盖）：解析 `consume/list_record_by_staffid` 的数组。 */
    internal fun parseBills(arr: JSONArray): List<ZhuliBillItem> =
        (0 until arr.length()).mapNotNull { index ->
            val item = arr.optJSONObject(index) ?: return@mapNotNull null
            val type = item.optString("consume_type")
            if (type.isNotEmpty() && type != "drinking") return@mapNotNull null
            val rawAmount = item.opt("consume_money")?.toString() ?: return@mapNotNull null
            if (rawAmount == "null" || rawAmount.isBlank()) return@mapNotNull null
            ZhuliBillItem(
                orderId = item.optString("order_id").ifBlank { item.optString("id") },
                createAt = item.optString("create_at"),
                type = type,
                amount = formatAmount(rawAmount),
                status = item.optString("status"),
                deviceName = item.optString("device_name")
                    .ifBlank { item.optString("building_name") },
            )
        }.sortedByDescending { it.createAt }.take(20)

    private fun formatAmount(raw: String): String =
        raw.toDoubleOrNull()?.let { String.format(java.util.Locale.ROOT, "%.2f", it) } ?: raw

    private fun balanceOf(user: JSONObject): String? {
        val value = user.opt("total_balance") ?: user.opt("balance") ?: return null
        if (value == JSONObject.NULL) return null
        return value.toString().takeIf { it.isNotBlank() }
    }

    private val SUPPORTED_NET_TYPES = setOf(1, 2, 5, 6, 7)
    private val REAUTH_ERRORS = setOf(
        "api_sign_error", "login_timeout", "login_error", "forbidden", "error_user_id",
    )
}
