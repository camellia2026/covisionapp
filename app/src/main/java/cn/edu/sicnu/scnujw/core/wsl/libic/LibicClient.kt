package cn.edu.sicnu.scnujw.core.wsl.libic

import android.util.Log
import cn.edu.sicnu.scnujw.BuildConfig
import cn.edu.sicnu.scnujw.core.auth.AuthOutcome
import cn.edu.sicnu.scnujw.core.auth.CasSession
import cn.edu.sicnu.scnujw.core.auth.CasTicketClient
import cn.edu.sicnu.scnujw.core.auth.LibicAuthStatusStore
import cn.edu.sicnu.scnujw.core.diag.Diag
import cn.edu.sicnu.scnujw.core.net.SessionManager
import cn.edu.sicnu.scnujw.core.net.upgraded
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * 图书馆「空间座位管理系统」(libic) 客户端。
 *
 * 能力：
 *  - **会话**：登录态 = 内存 token（[LibicSession]）+ CookieJar 里的 `ic-cookie`。两者都挂在
 *    [SessionManager.followClient] 上，登录、读、写共用同一个 OkHttp client，cookie 自动带上。
 *    API.md §2.2 实测：`ic-cookie` 才是唯一必需的凭据，`token` 头是冗余的（只带 token 会 300）。
 *  - **登录**：`GET login/publicKey` → `GET captcha`（返回 jpeg 字节给 UI）→ `POST login/user`
 *    （必须是 JSON 体；`password = Base64(RSA_PKCS1(明文 + ";" + nonceStr))`，见 [LibicCrypto]）。
 *  - **读**：免登录 9 个 + 登录后只读；核心是 `/reserve`（某天某房间的设备/座位列表）与
 *    `/reserve/record`（某台设备的预约记录）。
 *  - **写**：预约 `/reserve`、取消 `/reserve/delete`、提前结束 `/reserve/endAhaed`、
 *    暂离 `/seatOperation/tempLeave`。载荷形状见 [LibicPayloads]。
 *
 * 限流：服务端对连续请求回 `code=1 请求频繁,请稍后重试`，实测间隔 ≥2.5s 稳定
 * （API.md §2.2.1）。这里用 [gate] 把**所有**请求串行化，相邻两次请求起始间隔
 * ≥ [MIN_INTERVAL_MS]，调用方不需要自己 sleep；页面里的额外 delay 只会让等待变长，不会变短。
 *
 * 隐私：`/reserve.resvInfo` 与 `/reserve/record` 会返回**别人**的 `trueName`/`logonName`。
 * 解析时只用 `logonName` 与 [LibicSession.logonName] 比对出 [ResvInfo.isMine]，姓名本身
 * 不进模型、不进日志（SCHEMA §16.1）。
 *
 * 逆向依据：工作区 `scnu-wsl/apps/library-ic/API.md`、`SCHEMA.md`（2026-11-06 实测）。
 */
/** 统一身份认证（CAS）登录的三种结果。 */
sealed class CasLoginResult {
    /** 已经拿到 libic 登录态。 */
    data class LoggedIn(val user: UserInfo?) : CasLoginResult()
    /** 服务端要求多因子：把 [url] 交给 WebView 让人过一次（可勾「信任此设备」）。 */
    data class NeedMfa(val url: String) : CasLoginResult()
    /**
     * @param transient true = 网络/超时/非预期异常，只代表「这次没走完」，不能据此判定登录态失效；
     *   false = 明确的账号/流程失败（应显示为需重新登录）。
     */
    data class Failed(val message: String, val transient: Boolean = false) : CasLoginResult()
}

/**
 * 用残留 `ic-cookie` 恢复登录态的结果（AuthStatus 详情页复检用）。
 *
 * 旧接口 [LibicClient.restoreSession] 仍是「失败一律 null」；需要区分
 * 「没有 cookie / cookie 已失效 / 网络失败」的调用方用这个新结果。
 */
sealed class LibicRestoreResult {
    /** cookie 有效，账号资料已取回并写回 [LibicSession]。 */
    data class Alive(val user: UserInfo?) : LibicRestoreResult()

    /** 本地根本没有 ic-cookie（从未登录或已被清）。 */
    data object NoCookie : LibicRestoreResult()

    /** 有 cookie，但服务端回 300/301：登录已失效，需要重新登录。 */
    data object Dead : LibicRestoreResult()

    /** 网络中断 / 其他业务码 / 非 JSON：这次没问到，不等于失效。 */
    data class Transient(val message: String) : LibicRestoreResult()
}

object LibicClient {
    private const val BASE = "https://libic.sicnu.edu.cn/ic-web/"
    private const val TAG = "LibicClient"
    private const val HOST = "libic.sicnu.edu.cn"

    /** 与工程其它客户端一致的 Android UA，避免 OkHttp 默认 UA 触发风控差异。 */
    private const val USER_AGENT = CasTicketClient.UA

    /** 相邻请求的最小间隔：2.5s（API.md §2.2.1 实测阈值）。 */
    private const val MIN_INTERVAL_MS = 2_500L

    /** CAS 换票最多跟随的跳转次数（真实链路 4–5 跳，10 足够且能兜住循环）。 */
    private const val MAX_CAS_HOPS = 10

    /** 诊断只记录这些 Cookie 是否随请求带出 / 被下发；值一律不落日志。 */
    private val TRACKED_COOKIES = setOf("CASTGC", "MULTIFACTOR_BROWSER_FINGERPRINT", "ic-cookie")

    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

    // ═══════════════════════════════════════════════════════════════
    // 会话
    // ═══════════════════════════════════════════════════════════════

    /**
     * 冷启动后尝试用残留的 `ic-cookie` 恢复登录态。
     *
     * token 只在内存里，进程被杀就丢；但 CookieStore 是持久化的，所以「只靠 cookie」的会话
     * 仍然有效（API.md §2.2）。成功则把响应里的 token 与账号资料写回 [LibicSession] 并返回；
     * 没有 cookie / cookie 已失效（300）时返回 null，不抛异常——这条路径只是顺便恢复，
     * 失败时应直接展示登录表单。
     */
    /** 本地是否还留着**有效**的 libic 会话 cookie（区分「从没登录」和「登录过期」）。 */
    fun hasSessionCookie(): Boolean {
        val now = System.currentTimeMillis()
        return SessionManager.cookieStore.snapshot().any {
            it.name == "ic-cookie" && it.value.isNotBlank() && it.expiresAt > now
        }
    }

    suspend fun restoreSession(): UserInfo? =
        // 保持旧语义：任何失败（含取消）都只返回 null，交给页面展示登录表单。
        runCatching { restoreSessionResult() }.getOrNull()
            .let { (it as? LibicRestoreResult.Alive)?.user }

    /**
     * 带结论的恢复：区分 Alive / NoCookie / Dead / Transient。
     *
     * - 没有 `ic-cookie` → [LibicRestoreResult.NoCookie]（不发请求，省一次限流额度）；
     * - `LibicException.needReauth`（300/301）→ [LibicRestoreResult.Dead]；
     * - IOException / 其他业务码 / 非 JSON → [LibicRestoreResult.Transient]（不改登录结论）；
     * - 成功 → 写回 [LibicSession] 并返回 [LibicRestoreResult.Alive]。
     */
    suspend fun restoreSessionResult(): LibicRestoreResult = withContext(Dispatchers.IO) {
        if (!hasSessionCookie()) return@withContext LibicRestoreResult.NoCookie
        try {
            val data = requestEnvelope(request("auth/userInfo")) as? JSONObject
                ?: return@withContext LibicRestoreResult.Transient("userInfo 响应缺少账号数据")
            val user = parseUserInfo(data)
            LibicSession.onLogin(data.text("token"), user)
            LibicRestoreResult.Alive(user)
        } catch (e: CancellationException) {
            throw e
        } catch (e: LibicException) {
            if (e.needReauth) LibicRestoreResult.Dead
            else LibicRestoreResult.Transient("${e.javaClass.simpleName}#${e.code}")
        } catch (e: Exception) {
            LibicRestoreResult.Transient(e.javaClass.simpleName)
        }
    }

    /**
     * 退出登录：先尽力通知服务端（`POST /login/signOut`），无论成败都清掉内存 token 与
     * `libic.sicnu.edu.cn` 下的全部 Cookie（主要是 `ic-cookie`）。
     *
     * 服务端调用失败不影响本地登出——留在设备上的凭据必须被清掉。
     */
    suspend fun signOut() {
        runCatching { postEnvelope("login/signOut", JSONObject(), needLogin = false) }
        LibicSession.clear()
        SessionManager.cookieStore.clearDomain(HOST)
        SessionManager.persistNow()
        // cookie 清完后再报一次，确保 hasSessionCookie 也变成 false（clear 上报时 cookie 还在）。
        LibicAuthStatusStore.record(AuthOutcome.UNKNOWN)
    }

    // ═══════════════════════════════════════════════════════════════
    // 登录（API.md §2.1）
    // ═══════════════════════════════════════════════════════════════

    /**
     * `GET /login/publicKey`：RSA 公钥 + 一次性 `nonceStr`。
     *
     * `nonceStr` 必须与 [login] 时用的公钥同批，不要缓存到下一次登录。
     */
    suspend fun publicKey(): LibicPublicKey {
        val o = asObject(requestEnvelope(request("login/publicKey")))
            ?: throw LibicException(LibicCode.SERVER_ERROR, "公钥响应为空")
        val key = o.text("publicKey")
        val nonce = o.text("nonceStr")
        if (key.isBlank() || nonce.isBlank()) {
            throw LibicException(LibicCode.SERVER_ERROR, "公钥响应缺少 publicKey 或 nonceStr")
        }
        return LibicPublicKey(key, nonce)
    }

    /**
     * `GET /captcha?t=<毫秒时间戳>`：4 位字符的 jpeg（实测 104×38），直接返回字节给 UI。
     *
     * 响应头 `Set-Cookie: ic-cookie=<uuid>` 由 CookieJar 保存，登录请求必须与它同一个 client
     * （本客户端所有请求都走 [SessionManager.followClient]，天然满足）。
     *
     * 服务端出错时（如限流）会返回 JSON 信封而不是图片，这里按业务码抛 [LibicException]，
     * 避免把 JSON 字节当图片画到屏幕上。
     */
    suspend fun captcha(): ByteArray {
        val raw = request("captcha", query("t" to System.currentTimeMillis()))
        if (raw.contentType.startsWith("image/", ignoreCase = true)) {
            if (raw.body.isEmpty()) throw IOException("验证码响应为空")
            return raw.body
        }
        requestEnvelope(raw) // code != 0 时抛业务异常
        throw IOException("验证码接口未返回图片（${raw.contentType.ifBlank { "无 Content-Type" }}）")
    }

    /**
     * 一次完整的登录挑战：取公钥 + 取验证码图片。
     *
     * 两步之间同样受 2.5s 限流约束（约 2.5s 后拿到图片）。失败后验证码就作废，需重新调用。
     */
    suspend fun loginChallenge(): LibicLoginChallenge {
        val key = publicKey()
        val image = captcha()
        return LibicLoginChallenge(key.publicKey, key.nonceStr, image)
    }

    /**
     * `POST /login/user`：本地账号登录（学号 + 口令 + 图形验证码）。
     *
     * 必须是 **JSON 体**——form-urlencoded / query 都回 `100`。成功后服务端下发新的
     * `ic-cookie`（CookieJar 自动保存）并返回 32 位 token 与完整 userInfo；两者写入
     * [LibicSession]，之后所有接口直接复用。
     *
     * 常见失败（`code=301`，message 可原样展示）：「验证码错误」= 图看错了；
     * 「认证失败，请联系管理员」= 口令不对（默认身份证后 6 位，统一认证口令在这套里无效）。
     *
     * @param challenge 先用 [loginChallenge] 拿到的挑战（含 nonceStr 与图片）；不传则只补一次
     *   [publicKey]（用于「验证码没刷出来但用户已经输入」的重试路径）
     */
    suspend fun login(
        logonName: String,
        password: String,
        captcha: String,
        challenge: LibicLoginChallenge? = null,
    ): LibicLoginResult {
        val logon = logonName.trim()
        val code = captcha.trim()
        if (logon.isBlank() || password.isEmpty() || code.isBlank()) {
            throw LibicException(LibicCode.LOCAL, "请填写学号、密码和验证码")
        }
        // 挑战与单独取公钥两种入口统一成「公钥 + nonce」一对
        val key = challenge?.let { LibicPublicKey(it.publicKey, it.nonceStr) } ?: publicKey()
        val encrypted = try {
            LibicCrypto.encryptPassword(password, key.nonceStr, key.publicKey)
        } catch (e: Exception) {
            throw LibicException(
                LibicCode.LOCAL,
                "登录口令加密失败（${e.message ?: e.javaClass.simpleName}）",
            )
        }
        val body = JSONObject()
            .put("logonName", logon)
            .put("password", encrypted)
            .put("captcha", code)
            .put("consoleType", "4")
        val data = asObject(postEnvelope("login/user", body, needLogin = false))
            ?: throw LibicException(LibicCode.AUTH_FAILED, "登录响应缺少用户信息", needReauth = true)
        val token = data.text("token")
        if (token.isBlank()) {
            throw LibicException(LibicCode.AUTH_FAILED, "登录响应缺少 token", needReauth = true)
        }
        val user = parseUserInfo(data)
        LibicSession.onLogin(token, user)
        // 登录成功立刻把 ic-cookie 落盘：服务端只认 cookie（实测只带 token 会 300，
        // 只带 cookie 是 0），不落盘的话进程一死登录就没了。
        SessionManager.persistNow()
        return LibicLoginResult(token, user)
    }


    /**
     * 统一身份认证（CAS）登录：`auth/address?finalAddress=` → `authcenter/toLoginPage`
     * → `authserver/login?service=…/authcenter/doAuth/<hash>` → `doAuth?ticket` → `/auth/token?uuid=`。
     *
     * 用 App 已有的 CAS 会话（`CASTGC` + `MULTIFACTOR_BROWSER_FINGERPRINT`，见 SESSION_MODEL §1）
     * 自动换票；服务端若 302 到 `reAuthCheck` 说明这台设备还不被信任，返回 [CasLoginResult.NeedMfa]，
     * 由 UI 打开 WebView 让用户完成一次 MFA（勾「信任此设备」后以后就不用了）。
     *
     * 落地有两种形态（2026-11-07 真机实测）：换票接口 `/auth/token` 可能回 200 JSON（旧），
     * 也可能 302 到站点根、只靠该跳的 `Set-Cookie: ic-cookie` 建会话（新）。后者用
     * [restoreSession]（`/auth/userInfo`）复核，成功即算登录，不能当成流程中断。
     */
    suspend fun casLogin(): CasLoginResult = withContext(Dispatchers.IO) {
        val result = casLoginInternal()
        // 统一登录状态层：CAS 流程的结论只在这里落一次。
        when (result) {
            is CasLoginResult.LoggedIn -> LibicAuthStatusStore.record(AuthOutcome.ALIVE)
            is CasLoginResult.NeedMfa -> LibicAuthStatusStore.record(AuthOutcome.NEED_MFA)
            is CasLoginResult.Failed -> LibicAuthStatusStore.record(
                if (result.transient) AuthOutcome.TRANSIENT else AuthOutcome.DEAD
            )
        }
        result
    }

    private suspend fun casLoginInternal(): CasLoginResult {
        // 与其他系统保持一致：每次换票前把 CASTGC + 指纹重新注入 CookieJar。
        // CAS 的 Set-Cookie 删除 / Cookie 过期后，CookieJar 里可能已经没有票根；
        // 不注入的话这里会直接落到 authserver 登录页，表现就是图书馆一直要求重新登录。
        CasSession.injectIntoJar()

        val noRedirect = SessionManager.followClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

        fun hop(url: String): okhttp3.Response = noRedirect.newCall(
            // CAS 链的 Location 可能是 http://authserver...：先升级再发，否则明文被 release 拦下，
            // 且注入的 CASTGC/指纹是 Secure，http 那一跳根本不会带上（epay 同款处理）。
            Request.Builder().url(url).header("User-Agent", USER_AGENT).build().upgraded(),
        ).execute()

        return try {
            // 注意：auth/address 的 data 是**字符串 URL**，不是对象；asObject 会得到 null。
            val address = requestEnvelope(request("auth/address", query("finalAddress" to "https://$HOST")))
            var url = when (address) {
                is String -> address
                is JSONObject -> address.text("data")
                else -> ""
            }
            if (url.isBlank()) return CasLoginResult.Failed("auth/address 未返回跳转地址")
            // 记住入口（authcenter/toLoginPage）：CAS 需要人工登录时，把这个地址交给 WebView，
            // 由它在里面走完 登录 → MFA → doAuth → /auth/token，落到 mobile.html 即完成。
            val entryUrl = url
            if (BuildConfig.DEBUG) Log.d(TAG, "cas entry host=${hostOf(url)}")

            var hops = 0
            while (hops < MAX_CAS_HOPS) {
                hops++
                val currentUrl = url
                val response = try {
                    hop(currentUrl)
                } catch (e: IllegalArgumentException) {
                    // 地址畸形（例如 Location 是相对路径却没解析）单独记一条，保留 hop 序号与 host。
                    val host = hostOf(currentUrl)
                    Log.w(TAG, "cas hop#$hops 地址非法 host=$host")
                    Diag.recordEvent("libic", "CAS hop#$hops 地址非法 host=$host")
                    return CasLoginResult.Failed("CAS 跳转地址非法（第 $hops 跳）", transient = true)
                }
                response.use { resp ->
                    val code = resp.code
                    val rawLocation = resp.header("Location")
                    // Location 可能是相对路径：必须按当前响应 URL 解析成绝对地址再跳，
                    // 直接交给 Request.Builder().url() 会抛 IllegalArgumentException。
                    val location = rawLocation
                        ?.takeIf { it.isNotBlank() }
                        ?.let { resolveLocation(resp.request.url, it) }
                    if (rawLocation != null && location == null) {
                        Log.w(TAG, "cas hop#$hops Location 无法解析 host=${resp.request.url.host}")
                        Diag.recordEvent(
                            "libic",
                            "CAS hop#$hops code=$code host=${resp.request.url.host} Location 无法解析",
                        )
                        return CasLoginResult.Failed("CAS 跳转地址无法解析（第 $hops 跳）", transient = true)
                    }
                    val body = if (code == 200) resp.body?.string().orEmpty() else ""
                    // 只记 hop 序号 / 状态码 / scheme+host / 实际带出的 Cookie 名 / Set-Cookie 名 / 结果；
                    // 不记值、不记 query（Location 里可能带 ticket）。
                    val sent = cookieNamesFor(resp.request.url)
                    val setNames = setCookieNames(resp)
                    val outcome = when {
                        location != null && location.contains("reAuthCheck", ignoreCase = true) -> "需多因子"
                        location != null -> "跳转"
                        code == 200 && currentUrl.contains("/auth/token") -> "换票"
                        currentUrl.contains("authserver", ignoreCase = true) -> "需人工"
                        code == 200 && currentUrl.contains(HOST) -> "站点落地"
                        else -> "中断"
                    }
                    if (BuildConfig.DEBUG) {
                        Log.d(
                            TAG,
                            "cas hop#$hops code=$code scheme=${resp.request.url.scheme} " +
                                "host=${resp.request.url.host} sent=$sent set=$setNames 结果=$outcome",
                        )
                    }
                    Diag.recordEvent(
                        "libic",
                        "CAS hop#$hops code=$code scheme=${resp.request.url.scheme} " +
                            "host=${resp.request.url.host} sent=$sent set=$setNames 结果=$outcome",
                    )

                    if (location != null && location.contains("reAuthCheck", ignoreCase = true)) {
                        return CasLoginResult.NeedMfa(location)
                    }
                    if (location != null) {
                        url = location
                        return@use
                    }
                    if (code == 200 && currentUrl.contains("/auth/token")) {
                        val json = runCatching { JSONObject(body) }.getOrNull()
                            ?: return CasLoginResult.Failed("token 响应不是 JSON")
                        val payload = (json.opt("data") as? JSONObject) ?: json
                        val token = payload.text("token")
                        if (token.isBlank()) {
                            return CasLoginResult.Failed(json.text("message").ifBlank { "token 为空" })
                        }
                        // token 响应里通常只有 token；资料用 cookie 再查一次 /auth/userInfo
                        val user = runCatching { userInfo(token) }.getOrNull()
                            ?: return CasLoginResult.Failed("登录成功但读取用户信息失败")
                        LibicSession.onLogin(token, user)
                        SessionManager.persistNow()
                        return CasLoginResult.LoggedIn(user)
                    }
                    // 落到 authserver 登录页（HTTP 200）说明当前没有可用 CAS 会话：
                    // 交给 WebView 走完整登录（含一次 MFA），而不是报错。
                    if (currentUrl.contains("authserver", ignoreCase = true)) {
                        return CasLoginResult.NeedMfa(entryUrl)
                    }
                    // 换票接口 `/auth/token` 也可能 302 直接落回站点根（浏览器式流程，没有 200 JSON）。
                    // 这时会话已经靠该跳的 Set-Cookie（`ic-cookie`）建好，用 /auth/userInfo 复核。
                    if (code == 200 && currentUrl.contains(HOST)) {
                        val user = restoreSession()
                        if (user != null) return CasLoginResult.LoggedIn(user)
                        return CasLoginResult.Failed("CAS 已换票，但 ic-cookie 未建立登录态")
                    }
                    return CasLoginResult.Failed("CAS 流程中断（HTTP $code）")
                }
            }
            CasLoginResult.Failed("CAS 跳转次数过多")
        } catch (e: Exception) {
            Log.w(TAG, "cas 流程异常 ${e.javaClass.simpleName}: ${e.message?.take(120)}")
            CasLoginResult.Failed(
                "${e.javaClass.simpleName}: ${e.message ?: ""}".trim().take(200),
                transient = true,
            )
        }
    }

    /** 只记名字，用于判断票据是否真的随请求发出。 */
    private fun cookieNamesFor(url: HttpUrl): String = runCatching {
        SessionManager.cookieStore.loadForRequest(url).map { it.name }
            .filter { it in TRACKED_COOKIES }
            .joinToString(",")
            .ifEmpty { "-" }
    }.getOrDefault("?")

    /** 响应里下发的敏感 Cookie 名（不记值）。 */
    private fun setCookieNames(resp: okhttp3.Response): String = runCatching {
        resp.headers("Set-Cookie").mapNotNull { header ->
            header.substringBefore('=').trim().takeIf { it in TRACKED_COOKIES }
        }.joinToString(",").ifEmpty { "-" }
    }.getOrDefault("?")

    /** 跳转地址可能是相对路径：按当前响应 URL 解析成绝对地址。 */
    private fun resolveLocation(base: HttpUrl, location: String): String? =
        runCatching { base.resolve(location)?.toString() }.getOrNull()

    /** 只取 host 用于日志；非法地址退化成字符串截取，绝不带 query（可能含 ticket）。 */
    private fun hostOf(url: String): String =
        runCatching { url.toHttpUrl().host }.getOrNull()
            ?: url.substringAfter("://", "").substringBefore('/').substringBefore('?').take(64)

    // ═══════════════════════════════════════════════════════════════
    // 免登录（summary.json publicIds，9 个）
    // ═══════════════════════════════════════════════════════════════

    /** `GET /sysConfig/public`：33 条系统配置。`sysValue` 全是字符串。 */
    suspend fun sysConfig(token: String? = null): List<SysConfig> =
        parseSysConfigs(asArray(get("sysConfig/public", token = token, needLogin = false)))

    /** `GET /seatDevice/resvStatus`：全馆实时可用/占用座位数。 */
    suspend fun resvStatus(token: String? = null): GlobalStatus {
        val o = asObject(get("seatDevice/resvStatus", token = token, needLogin = false)) ?: return GlobalStatus(0, 0)
        return GlobalStatus(available = o.intOr("available"), used = o.intOr("used"))
    }

    /**
     * `GET /news`：通知公告（`kind=1`）。
     *
     * 分页参数**服务端不生效**（pageNum=1/10/50 响应字节完全相同），一次返回全部 15 条；
     * 这里保留参数只为贴合原接口。
     */
    suspend fun news(
        token: String? = null,
        page: Int = 1,
        pageNum: Int = 50,
    ): List<Notice> = parseNotices(
        asArray(
            get(
                "news",
                query(
                    "page" to page,
                    "pageNum" to pageNum,
                    "status" to 2,
                    "orderKey" to "gmt_create",
                    "orderModel" to "desc",
                ),
                token,
                needLogin = false,
            )
        )
    )

    /** `GET /news/questions`：常见问题（`kind=2`），结构与 `/news` 相同。 */
    suspend fun newsQuestions(
        token: String? = null,
        page: Int = 1,
        pageNum: Int = 10,
    ): List<Notice> = parseNotices(
        asArray(
            get(
                "news/questions",
                query(
                    "page" to page,
                    "pageNum" to pageNum,
                    "orderKey" to "gmt_create",
                    "orderModel" to "desc",
                ),
                token,
                needLogin = false,
            )
        )
    )

    /** `GET /feedback/open`：公开留言列表（免登录；本馆当前为空）。 */
    suspend fun feedbackOpen(
        token: String? = null,
        page: Int = 1,
        pageNum: Int = 10,
    ): List<FeedbackItem> = parseFeedback(
        asArray(
            get(
                "feedback/open",
                query(
                    "page" to page,
                    "pageNum" to pageNum,
                    "orderKey" to "gmt_create",
                    "orderModel" to "desc",
                ),
                token,
                needLogin = false,
            )
        )
    )

    /** `GET /digitalReadingRoomMenu`：电子阅览室菜单。本馆**业务未配置**，实测恒空数组。 */
    suspend fun digitalReadingRoomMenu(token: String? = null): List<MenuNode> =
        parseMenuNodes(asArray(get("digitalReadingRoomMenu", token = token, needLogin = false)))

    /** `GET /psgSeatMenu`：考研座位菜单（2 层，叶子 id 可直接当 `/reserve` 的 `roomIds`）。 */
    suspend fun psgSeatMenu(token: String? = null): List<MenuNode> =
        parseMenuNodes(asArray(get("psgSeatMenu", token = token, needLogin = false)))

    /** `GET /borrowMenu`：设备外借房间树（根/叶都无 `totalCount/remainCount`）。 */
    suspend fun borrowMenu(token: String? = null): List<MenuNode> =
        parseMenuNodes(asArray(get("borrowMenu", token = token, needLogin = false)))

    /** `GET /activityMenu`：活动场地类型，与 `/roomMenu` 逐字段相同。 */
    suspend fun activityMenu(token: String? = null): List<SpaceKind> =
        parseSpaceKinds(asArray(get("activityMenu", token = token, needLogin = false)))

    // ═══════════════════════════════════════════════════════════════
    // 登录后只读（默认用 [LibicSession.token]；没有 token 但已恢复账号时只靠 cookie）
    // ═══════════════════════════════════════════════════════════════

    /** `GET /auth/userInfo`：本账号资料。未登录时直接抛 [LibicException]（300），不发请求。 */
    suspend fun userInfo(token: String? = LibicSession.token): UserInfo {
        val o = asObject(get("auth/userInfo", token = requireLogin(token)))
            ?: throw LibicException(LibicCode.UNAUTHORIZED, "用户信息为空", needReauth = true)
        return parseUserInfo(o)
    }

    /** `GET /homeCampus?sysKind=8`：校区列表。顺序即返回顺序。 */
    suspend fun homeCampus(token: String? = LibicSession.token, sysKind: Int = 8): List<Campus> =
        parseCampuses(
            asArray(
                get("homeCampus", query("sysKind" to sysKind), requireLogin(token))
            )
        )

    /** `GET /seatMenu`：校区 → 楼层 → 房间 三层树，带实时余位。 **叶子 id 就是 `/reserve` 的 `roomIds`。** */
    suspend fun seatMenu(token: String? = LibicSession.token): List<MenuNode> =
        parseMenuNodes(asArray(get("seatMenu", token = requireLogin(token))))

    /** `GET /homeMenu/seatTree?sysKind=8&campusId=N`：单校区子树（缺 campusId 服务端回 code=1）。 */
    suspend fun homeSeatTree(
        token: String? = LibicSession.token,
        campusId: Int,
        sysKind: Int = 8,
    ): List<MenuNode> = parseMenuNodes(
        asArray(
            get(
                "homeMenu/seatTree",
                query("sysKind" to sysKind, "campusId" to campusId),
                requireLogin(token),
            )
        )
    )

    /**
     * `GET /roomMenu`：空间/馆别类型（7 条）。
     *
     * 这里返回的 `kindId` **不是** `/reserve` 的 `kindIds`；后者要的是设备类型 id。
     */
    suspend fun roomMenu(token: String? = LibicSession.token): List<SpaceKind> =
        parseSpaceKinds(asArray(get("roomMenu", token = requireLogin(token))))

    /**
     * `GET /home/page/room/idle?campusId=N`：按空间类型聚合的余位。
     *
     * `campusId` 服务端接收但不生效（传 1 或 2 返回完全相同，是全站聚合）。
     */
    suspend fun homeRoomIdle(token: String? = LibicSession.token, campusId: Int): List<SpaceIdle> =
        parseSpaceIdle(
            asArray(
                get("home/page/room/idle", query("campusId" to campusId), requireLogin(token))
            )
        )

    /**
     * `GET /reserve?resvDates=yyyyMMdd&sysKind=8&roomIds=<房间id>`：某天可预约的设备列表。
     *
     * `resvDates` 必填；`roomIds`（房间 id）/`kindIds`（**设备类型** id）/`devIds`（设备 id）
     * 三选一，可混用。三者都不传时服务端不报错而是返回空列表（静默失败），所以这里直接
     * 拦下。逗号分隔的多个 id 原样传入。
     *
     * 每个元素自带 `resvInfo`（该设备当日占用，**含他人**）、`openStart/openEnd`、
     * `resvRule`、`coordinate` 与 `pointSize/textSize`，座位列表页与座位图都够用。
     */
    suspend fun reserves(
        token: String? = LibicSession.token,
        resvDates: String,
        sysKind: Int = 8,
        roomIds: String? = null,
        kindIds: String? = null,
        devIds: String? = null,
    ): List<ReserveDevice> {
        if (resvDates.isBlank()) {
            throw LibicException(LibicCode.PARAMETER, "resvDates 必填，格式 yyyyMMdd")
        }
        if (roomIds.isNullOrBlank() && kindIds.isNullOrBlank() && devIds.isNullOrBlank()) {
            throw LibicException(
                LibicCode.PARAMETER,
                "roomIds / kindIds / devIds 至少传一个，否则服务端静默返回空列表",
            )
        }
        // 多房间必须逐个请求：服务端对逗号分隔的 roomIds 直接回 `1 请求参数错误`
        // （2026-11-06 实测：2 个 id 就报错，单个 id 正常），不是次数超限。
        if (roomIds != null && roomIds.contains(',')) {
            val merged = LinkedHashMap<Int, ReserveDevice>()
            for (id in roomIds.split(',')) {
                if (id.isBlank()) continue
                reserves(token, resvDates, sysKind, roomIds = id.trim(), kindIds = kindIds, devIds = devIds)
                    .forEach { merged[it.devId] = it }
            }
            return merged.values.toList()
        }
        val data = get(
            "reserve",
            query(
                "resvDates" to resvDates,
                "sysKind" to sysKind,
                "roomIds" to roomIds,
                "kindIds" to kindIds,
                "devIds" to devIds,
            ),
            requireLogin(token),
        )
        return parseReserveDevices(asArray(data))
    }


    /**
     * `GET /reserve/resvInfo?beginDate=&endDate=`（needStatus/unneedStatus 默认不传）：
     * **我的**预约（服务端按登录态过滤，返回的只有本人记录）。
     *
     * 这是「预约管理」页真正用的接口（2026-11-06 浏览器实抓参数）；
     * 之前用 `/reserve` 按房间逐个扫是错的——多房间 id 会被判参数错误。
     */
    suspend fun myReservations(
        token: String? = LibicSession.token,
        beginDate: String,
        endDate: String,
        needStatus: Int? = null,
        unneedStatus: Int? = null,
    ): List<MyReservation> {
        // 8454/128 是网页「我的预约」页的默认过滤：只留 2/4/256/8192，会把已结束(128)、
        // 违约(16)、签到(64)、签离(4096) 全滤掉，历史窗口因此永远是空数组。
        // 查历史时必须两个都留空（2026-11-07 实测），所以这里默认不发这两项。
        val data = get(
            "reserve/resvInfo",
            query(
                "needStatus" to needStatus,
                "unneedStatus" to unneedStatus,
                "beginDate" to beginDate,
                "endDate" to endDate,
            ),
            requireLogin(token),
        )
        return parseMyReservations(asArray(data))
    }

    private fun parseMyReservations(arr: JSONArray): List<MyReservation> = arr.mapObjects { o ->
        // 详情字段是嵌套的：resvDevInfoList[0] 才带 devName/roomName/labName/kindName，
        // 顶层 devName 实测恒 null（之前列表里显示成「座位 <resvId>」就是这个原因）。
        val dev = o.arr("resvDevInfoList").optJSONObject(0)
        MyReservation(
            resvId = o.longOr("resvId"),
            uuid = o.text("uuid"),
            deviceName = dev?.text("devName") ?: o.text("devName"),
            roomName = dev?.text("roomName") ?: o.text("roomName"),
            labName = dev?.text("labName").orEmpty(),
            campusId = dev?.intOr("campusId") ?: 0,
            kindName = dev?.text("kindName").orEmpty(),
            // /reserve/resvInfo 的时间是 **epoch 毫秒数字**，不是字符串（实测 1794009600000）；
            // 老接口 /reserve.record 是字符串，两种都兼容。
            startTime = timeField(o, "resvBeginTime") ?: timeField(o, "startTime").orEmpty(),
            endTime = timeField(o, "resvEndTime") ?: timeField(o, "endTime").orEmpty(),
            resvStatus = o.intOr("resvStatus"),
            statusText = o.str("myStatus"),
            checkTime = timeField(o, "resvCheckTime"),
            latestCheckInTime = timeField(o, "latestCheckInTime"),
            tempLeaveEndTime = timeField(o, "tempLeaveEndTime"),
            memo = o.text("memo"),
        )
    }

    /** 时间字段统一成 `yyyy-MM-dd HH:mm:ss`：数字按毫秒时间戳解析，字符串原样返回。 */
    private fun timeField(o: JSONObject, key: String): String? {
        val raw = o.opt(key) ?: return null
        if (raw == JSONObject.NULL) return null
        if (raw is Number) {
            val millis = raw.toLong()
            if (millis <= 0L) return null
            return java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.CHINA)
                .format(java.util.Date(millis))
        }
        val text = raw.toString()
        if (text.isBlank()) return null
        if (text.length >= 12 && text.all { it.isDigit() }) {
            return java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.CHINA)
                .format(java.util.Date(text.toLong()))
        }
        return text
    }


    /** `GET /creditRec/getOwn?page=&pageNum=`：违约/扣分记录（`creditKindName` 如「预约不来」）。 */
    suspend fun creditRecords(
        token: String? = LibicSession.token,
        page: Int = 1,
        pageNum: Int = 20,
    ): List<CreditRecord> = parseCreditRecords(
        asArray(get("creditRec/getOwn", query("page" to page, "pageNum" to pageNum), requireLogin(token))),
    )

    private fun parseCreditRecords(arr: JSONArray): List<CreditRecord> = arr.mapObjects { o ->
        CreditRecord(
            kindName = o.text("creditKindName"),
            score = o.intOr("thisUseScore"),
            deviceName = o.text("devName"),
            createdAt = o.longOr("gmtCreate"),
            memo = o.text("memo"),
        )
    }

    /** `GET /reserve/operate/rec?resvId=&pageNum=1&pageSize=999&orderKey=createTime&orderModel=desc`：签到/结束流水。 */
    suspend fun operateRecords(
        token: String? = LibicSession.token,
        resvId: Long,
    ): List<OperateRecord> = parseOperateRecords(
        asArray(
            get(
                "reserve/operate/rec",
                query(
                    "resvId" to resvId,
                    "pageNum" to 1,
                    "pageSize" to 999,
                    "orderKey" to "createTime",
                    "orderModel" to "desc",
                ),
                requireLogin(token),
            ),
        ),
    )

    private fun parseOperateRecords(arr: JSONArray): List<OperateRecord> = arr.mapObjects { o ->
        OperateRecord(
            kind = o.intOr("kind"),
            createdAt = o.longOr("createTime"),
            deviceName = o.text("devName"),
            roomName = o.text("roomName"),
            labName = o.text("labName"),
        )
    }

    /** `GET /reserve/count?kind=8`：角标计数（裸 int；`kind` 语义未证实）。 */
    suspend fun reserveCount(token: String? = LibicSession.token, kind: Int = 8): Int =
        asInt(get("reserve/count", query("kind" to kind), requireLogin(token)))

    /**
     * `GET /reserve/record`：**某台设备**的预约记录（不是「我的」）。
     *
     * `beginDay`/`endDay` 是 `yyyy-MM-dd`（与 `/borrow/reserve/timeScope` 的 `yyyyMMdd` 不同）。
     * 元素带 `logonName`（[敏感]，会返回他人），解析时只与当前账号比对出 [DeviceRecord.isMine]。
     */
    suspend fun reserveRecord(
        token: String? = LibicSession.token,
        devId: Int,
        beginDay: String,
        endDay: String,
    ): List<DeviceRecord> = parseDeviceRecords(
        asArray(
            get(
                "reserve/record",
                query("devId" to devId, "beginDay" to beginDay, "endDay" to endDay),
                requireLogin(token),
            )
        )
    )

    /**
     * `GET /reserve/endList`：已结束的预约。
     *
     * ⚠ 本账号无已结束记录，元素字段形状来自模板推断（SCHEMA §11），解析全部给默认值兜底。
     */
    suspend fun reserveEndList(
        token: String? = LibicSession.token,
        page: Int = 1,
        pageNum: Int = 10,
    ): List<EndListItem> = parseEndList(
        asArray(
            get(
                "reserve/endList",
                query("page" to page, "pageNum" to pageNum),
                requireLogin(token),
            )
        )
    )

    /**
     * `GET /reserve/entrance`：入馆**名额**（不是门禁流水）。
     *
     * 日期参数都是 `yyyy-MM-dd`。
     */
    suspend fun reserveEntrance(
        token: String? = LibicSession.token,
        roomId: Int,
        beginDate: String,
        endDate: String,
        resvDate: String,
        classKind: Int = 8,
    ): EntranceInfo = parseEntrance(
        asObject(
            get(
                "reserve/entrance",
                query(
                    "roomId" to roomId,
                    "classKind" to classKind,
                    "beginDate" to beginDate,
                    "endDate" to endDate,
                    "resvDate" to resvDate,
                ),
                requireLogin(token),
            )
        )
    )

    /**
     * `GET /room/openTimes`：某房间按天展开的开放时段。
     *
     * 注意返回的时间是 **"0800" 无冒号**，与 `/reserve.openStart` 的 "08:00" 不同。
     */
    suspend fun roomOpenTimes(
        token: String? = LibicSession.token,
        roomId: Int,
        beginDate: String,
        endDate: String,
        classKind: Int = 8,
    ): List<DayOpenTimes> = parseDayOpenTimes(
        asArray(
            get(
                "room/openTimes",
                query(
                    "classKind" to classKind,
                    "beginDate" to beginDate,
                    "endDate" to endDate,
                    "roomId" to roomId,
                ),
                requireLogin(token),
            )
        )
    )

    /**
     * `GET /roomDevice/devInfo?roomSn=<房间物理编号>`：房间内的设备列表。
     *
     * 入参是 **roomSn（字符串，如 "104"）**，不是 devId；传错键服务端会静默返回空数组。
     */
    suspend fun roomDevices(token: String? = LibicSession.token, roomSn: String): List<DeviceInRoom> =
        parseDeviceInRoom(
            asArray(
                get("roomDevice/devInfo", query("roomSn" to roomSn), requireLogin(token))
            )
        )

    /** `GET /seatRoom/open?roomId=`：星期几开放（0=周日 … 6=周六），不含时段。 */
    suspend fun seatRoomOpen(token: String? = LibicSession.token, roomId: Int): WeekOpen =
        parseWeekOpen(
            get("seatRoom/open", query("roomId" to roomId), requireLogin(token))
        )

    /**
     * `GET /seatRoom/openScope?roomId=`：每天的首末时段。
     *
     * `firstTime[0] == firstTime[1]`（如 `["00:00","00:00"]`）表示当天不开放。
     */
    suspend fun seatRoomOpenScope(token: String? = LibicSession.token, roomId: Int): List<DayScope> =
        parseDayScopes(
            asArray(
                get("seatRoom/openScope", query("roomId" to roomId), requireLogin(token))
            )
        )

    /** `GET /psgSeat/open?roomId=`：考研座位的开放星期（与 `/seatRoom/open` 同构）。 */
    suspend fun psgSeatOpen(token: String? = LibicSession.token, roomId: Int): WeekOpen =
        parseWeekOpen(
            get("psgSeat/open", query("roomId" to roomId), requireLogin(token))
        )

    /** `GET /borrow/reserve/kind?roomId=`：可借库存（roomId 取 `/borrowMenu` 叶子）。 */
    suspend fun borrowKinds(token: String? = LibicSession.token, roomId: Int): List<BorrowKind> =
        parseBorrowKinds(
            asArray(
                get("borrow/reserve/kind", query("roomId" to roomId), requireLogin(token))
            )
        )

    /**
     * `GET /borrow/reserve/timeScope?beginDate=yyyyMMdd`：可借时段（HHmm 整数）。
     *
     * 日期必须是**紧凑格式** `20261106`，传 `2026-11-06` 服务端不认。
     */
    suspend fun borrowTimeScope(
        token: String? = LibicSession.token,
        beginDate: String,
    ): List<BorrowTimeScope> = parseBorrowTimeScopes(
        asArray(
            get(
                "borrow/reserve/timeScope",
                query("beginDate" to beginDate),
                requireLogin(token),
            )
        )
    )

    /**
     * `GET /borrow/reserve/own`：我的外借预约。
     *
     * 是**唯一必须带 `pageSize` 的接口**（只带 page/pageNum 会回 `100 分页参数为空`）。
     * 日期格式 `yyyy-MM-dd`。
     */
    suspend fun borrowOwn(
        token: String? = LibicSession.token,
        beginDate: String,
        endDate: String,
        page: Int = 1,
        pageNum: Int = 10,
        pageSize: Int = 10,
    ): List<BorrowOwnItem> = parseBorrowOwn(
        asArray(
            get(
                "borrow/reserve/own",
                query(
                    "beginDate" to beginDate,
                    "endDate" to endDate,
                    "page" to page,
                    "pageNum" to pageNum,
                    "pageSize" to pageSize,
                ),
                requireLogin(token),
            )
        )
    )

    /** `GET /creditPunishRec/surPlus`：剩余信用分（座位/空间 300，考研座位 100）。 */
    suspend fun creditSurplus(token: String? = LibicSession.token): CreditSurplus {
        val o = asObject(get("creditPunishRec/surPlus", token = requireLogin(token)))
            ?: return CreditSurplus(0, 0, 0, 0, 0, 0)
        return parseCreditSurplus(o)
    }

    /** `GET /feedback/own`：我的留言（`resvStatus=128` 是「已结束」状态位，不是「已回复」）。 */
    suspend fun feedbackOwn(
        token: String? = LibicSession.token,
        page: Int = 1,
        pageNum: Int = 10,
        sysKind: Int = 16,
        resvStatus: Int = 128,
    ): List<FeedbackItem> = parseFeedback(
        asArray(
            get(
                "feedback/own",
                query(
                    "sysKind" to sysKind,
                    "resvStatus" to resvStatus,
                    "page" to page,
                    "pageNum" to pageNum,
                    "orderKey" to "gmt_create",
                    "orderModel" to "desc",
                ),
                requireLogin(token),
            )
        )
    )

    /**
     * `GET /activityReview/all`：活动回顾。
     *
     * ⚠ 该馆 `data=null`（无数据），返回空列表；元素字段来自模板推断（SCHEMA §14）。
     */
    suspend fun activityReviews(
        token: String? = LibicSession.token,
        page: Int = 1,
        pageNum: Int = 10,
    ): List<ActivityReview> = parseActivityReviews(
        asArray(
            get(
                "activityReview/all",
                query("page" to page, "pageNum" to pageNum),
                requireLogin(token),
            )
        )
    )

    /**
     * `GET /device/tips`：预约前规则校验（只读预检）。
     *
     * `code=0`（`data=null`）表示放行；被拦截时服务端用非 0 `code` + `message` 表达，
     * 由 [get] 抛 [LibicException]，`message` 可直接展示。这里不返回业务对象。
     */
    suspend fun deviceTips(
        token: String? = LibicSession.token,
        devId: Int,
        resvRuleId: Int,
        classKind: Int = 8,
    ) {
        get(
            "device/tips",
            query(
                "devId" to devId,
                "classKind" to classKind,
                "resvRuleId" to resvRuleId,
                "isConsole" to "false",
            ),
            requireLogin(token),
        )
    }

    // ═══════════════════════════════════════════════════════════════
    // 写操作（API.md §4.2 / §5）
    //
    // 这些接口 2026-11-06 一轮**一次都没有调用过**（文档不敢污染真实预约），载荷形状只有
    // 预约是确证的（从前端 chunk 读出来的组包逻辑）；取消/提前结束/暂离按 §4.2 的 `{resvId}`
    // 发。调用方必须在 UI 上做二次确认——重复提交真的会产生多条预约。
    // ═══════════════════════════════════════════════════════════════

    /**
     * `POST /reserve`：提交预约（`sysKind=8` 座位）。
     *
     * - [devId] 是 `/reserve` 元素里的 `devId`（设备 id），不是房间 id；
     * - 时间格式 `yyyy-MM-dd HH:mm:ss`；当天预约时早于当前时刻的开始时间由调用方改成 now
     *   （官方前端就是这样做的）；
     * - `appAccNo` / `resvMember` 默认取 [LibicSession.accNo]（登录后自动有值）；
     * - 当前站点 `resvCode=0`，**不要**传 captcha。
     *
     * 成功与否只看 `code`（无响应体形状可依，文档未实测）；调用方应随后刷新 `/reserve` 列表确认。
     * 服务端没有幂等键：同一请求重复提交会产生多条预约。
     */
    suspend fun reserve(
        devId: Int,
        beginTime: String,
        endTime: String,
        accNo: Int? = null,
        sysKind: Int = 8,
        memberKind: Int = 1,
        resvProperty: Int = 0,
        memo: String = "",
        captcha: String? = null,
        token: String? = LibicSession.token,
    ) {
        val account = accNo ?: LibicSession.accNo ?: throw LibicException(
            LibicCode.LOCAL,
            "缺少账号信息（appAccNo），请重新登录后再预约",
            needReauth = true,
        )
        val body = LibicPayloads.reserve(
            appAccNo = account,
            devId = devId,
            beginTime = beginTime,
            endTime = endTime,
            sysKind = sysKind,
            memberKind = memberKind,
            resvProperty = resvProperty,
            memo = memo,
            captcha = captcha,
        )
        postEnvelope("reserve", body, requireLogin(token))
    }

    /**
     * `POST /reserve/delete`：取消预约（`{resvId}`）。
     *
     * 官方规则：当日座位必须到场签到后才能取消；次日座位可在次日 8:00 前在线取消
     * （API.md §2.5）。服务端会按规则拒绝，message 可直接展示。
     */
    suspend fun cancelReserve(resvId: Long, uuid: String, token: String? = LibicSession.token) {
        postEnvelope("reserve/delete", LibicPayloads.resvId(resvId, uuid), requireLogin(token))
    }

    /**
     * `POST /reserve/endAhaed`：提前结束（`{resvId}`）。
     *
     * ⚠ 路径里服务端的拼写就是 `endAhaed`（Ahaed），不是 `endAhead`——照抄，别"修正"。
     */
    suspend fun endAhead(resvId: Long, uuid: String, token: String? = LibicSession.token) {
        postEnvelope("reserve/endAhaed", LibicPayloads.resvId(resvId, uuid), requireLogin(token))
    }

    /**
     * `POST /seatOperation/tempLeave`：暂离（`{resvId}`）。
     *
     * ⚠ 本站点 `isCloseTempleave: true`（API.md §3），暂离在馆内被配置关闭，调用大概率被
     * 服务端拒绝；这里仍按接口契约实现，失败原因用 message 原样展示。
     * 载荷文档只写了 `{...}`，`{resvId}` 是按 §4.2 同一个 `resvId` 约定推断的，**未实测**。
     */
    suspend fun tempLeave(resvId: Long, token: String? = LibicSession.token) {
        postEnvelope("seatOperation/tempLeave", LibicPayloads.resvId(resvId), requireLogin(token))
    }

    // ═══════════════════════════════════════════════════════════════
    // 请求层
    // ═══════════════════════════════════════════════════════════════

    /** 原始响应：验证码要字节，其它接口要 JSON。 */
    private class RawResponse(val path: String, val contentType: String, val body: ByteArray)

    /** 全局限流闸门：保证相邻请求的起始时间间隔 ≥ [MIN_INTERVAL_MS]。 */
    private val gate = LibicRateGate(MIN_INTERVAL_MS)

    /**
     * 发一个请求并返回原始响应。
     *
     * 复用 [SessionManager.followClient]：CookieJar 与连接池全局共享，`ic-cookie` 由
     * CookieStore 自动带上。HTTP 非 2xx 抛 [IOException]；业务码由 [requestEnvelope] 处理。
     */
    private suspend fun request(
        path: String,
        query: Map<String, String> = emptyMap(),
        token: String? = null,
        jsonBody: String? = null,
    ): RawResponse = withContext(Dispatchers.IO) {
        gate.awaitSlot()
        val url = (BASE + path).toHttpUrl().newBuilder().apply {
            query.forEach { (key, value) -> addQueryParameter(key, value) }
        }.build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .header("lan", "1")
            .apply { if (!token.isNullOrBlank()) header("token", token) }
            .apply { if (jsonBody != null) post(jsonBody.toRequestBody(JSON_TYPE)) }
            .build()

        SessionManager.followClient.newCall(request).execute().use { response ->
            val bytes = response.body?.bytes() ?: ByteArray(0)
            if (!response.isSuccessful) {
                Diag.recordEvent("libic", "HTTP ${response.code} $path")
                throw IOException("HTTP ${response.code}")
            }
            RawResponse(path, response.header("Content-Type").orEmpty(), bytes)
        }
    }

    /**
     * 解信封：`{code, message, data, count, vals}`，`code=0` 才算成功。
     *
     * `data` 为 null（`activityReview/all`、`sysInfo`、`device/tips`）时归一化成 null。
     */
    private fun requestEnvelope(raw: RawResponse): Any? {
        val text = String(raw.body, Charsets.UTF_8)
        val json = runCatching { JSONObject(text) }.getOrElse { throw IOException("响应不是 JSON") }
        if (!json.has("code")) throw IOException("响应缺少 code")
        val code = json.optInt("code")
        if (code != LibicCode.OK) {
            // 记来源接口：之前只有「300」没有路径，无法区分是哪个请求把会话判死。
            Diag.recordEvent("libic", "业务码 $code @ ${raw.path}")
            // 300 = 服务端认定会话失效（cookie 过期 / 被清）：本地登录态没有保留价值
            if (code == LibicCode.UNAUTHORIZED) {
                LibicSession.clear()
                // clear() 只记 UNKNOWN；300 是服务端明确判死，状态卡应直接显示「已过期」
                LibicAuthStatusStore.record(AuthOutcome.DEAD)
            }
            // message 一般是中文可直接展示；为空时由 LibicException 按码兜底
            throw LibicException(code, json.text("message"))
        }
        return json.opt("data").takeUnless { it == null || it == JSONObject.NULL }
    }

    /**
     * GET，返回信封里的 `data`。
     *
     * [needLogin] = true 时走 [requireLogin]（无会话时直接失败，不发请求）；
     * 免登录接口（空位/通知/公共菜单）必须传 false，否则冷启动没登录时首页会整页报错。
     */
    private suspend fun get(
        path: String,
        query: Map<String, String> = emptyMap(),
        token: String? = null,
        needLogin: Boolean = true,
    ): Any? = requestEnvelope(request(path, query, if (needLogin) requireLogin(token) else token))

    /** 需要登录的 POST（JSON 体），返回信封里的 `data`。 */
    private suspend fun postEnvelope(
        path: String,
        body: JSONObject,
        token: String? = null,
        needLogin: Boolean = true,
    ): Any? {
        val auth = if (needLogin) requireLogin(token) else token
        return requestEnvelope(request(path, token = auth, jsonBody = body.toString()))
    }

    /**
     * 登录守卫：有 token 用 token；没有 token 但已恢复账号资料时允许只靠 `ic-cookie` 发请求
     * （API.md §2.2 实测「只带 cookie 就够」）；两者都没有时**不发请求**，直接按未登录失败。
     */
    private fun requireLogin(token: String?): String? {
        token?.takeIf { it.isNotBlank() }?.let { return it }
        LibicSession.token?.takeIf { it.isNotBlank() }?.let { return it }
        if (LibicSession.user != null) return null
        throw LibicException(LibicCode.UNAUTHORIZED, "未登录：该接口需要登录态", needReauth = true)
    }

    /** 组装查询串：null 与空串丢弃，其余 `toString()`（Int/Boolean 直接转）。 */
    private fun query(vararg pairs: Pair<String, Any?>): Map<String, String> = buildMap {
        for ((key, value) in pairs) {
            when (value) {
                null -> Unit
                is String -> if (value.isNotBlank()) put(key, value)
                else -> put(key, value.toString())
            }
        }
    }

    // ═══════════════════════════════════════════════════════════════
    // JSON 小工具（org.json 的 optString 对 JSON null 会返回 "null"，不能直接用）
    // ═══════════════════════════════════════════════════════════════

    private fun asArray(value: Any?): JSONArray = value as? JSONArray ?: JSONArray()

    private fun asObject(value: Any?): JSONObject? = value as? JSONObject

    private fun asInt(value: Any?): Int = when (value) {
        is Number -> value.toInt()
        is String -> value.toIntOrNull() ?: 0
        else -> 0
    }

    private inline fun <T> JSONArray.mapObjects(transform: (JSONObject) -> T): List<T> {
        val result = ArrayList<T>(length())
        for (i in 0 until length()) {
            val item = optJSONObject(i) ?: continue
            result.add(transform(item))
        }
        return result
    }

    private fun JSONArray.strings(): List<String> = buildList {
        for (i in 0 until length()) {
            val value = opt(i)
            if (value != null && value != JSONObject.NULL) add(value.toString())
        }
    }

    private fun JSONArray.ints(): List<Int> = buildList {
        for (i in 0 until length()) {
            when (val value = opt(i)) {
                is Number -> add(value.toInt())
                is String -> value.toIntOrNull()?.let { add(it) }
            }
        }
    }

    private fun JSONObject.str(key: String): String? {
        val value = opt(key)
        return if (value == null || value == JSONObject.NULL) null else value.toString()
    }

    private fun JSONObject.text(key: String, fallback: String = ""): String = str(key) ?: fallback

    private fun JSONObject.int(key: String): Int? {
        val value = opt(key)
        return when (value) {
            null, JSONObject.NULL -> null
            is Number -> value.toInt()
            is String -> value.toIntOrNull()
            else -> null
        }
    }

    private fun JSONObject.intOr(key: String, fallback: Int = 0): Int = int(key) ?: fallback

    private fun JSONObject.longOr(key: String, fallback: Long = 0L): Long {
        val value = opt(key)
        return when (value) {
            null, JSONObject.NULL -> fallback
            is Number -> value.toLong()
            is String -> value.toLongOrNull() ?: fallback
            else -> fallback
        }
    }

    private fun JSONObject.bool(key: String, fallback: Boolean = false): Boolean {
        val value = opt(key)
        return when (value) {
            null, JSONObject.NULL -> fallback
            is Boolean -> value
            is Number -> value.toInt() != 0
            is String -> value.equals("true", ignoreCase = true) || value == "1"
            else -> fallback
        }
    }

    private fun JSONObject.obj(key: String): JSONObject? = opt(key) as? JSONObject

    private fun JSONObject.arr(key: String): JSONArray = opt(key) as? JSONArray ?: JSONArray()

    private fun JSONObject.intMap(): Map<String, Int> {
        val result = LinkedHashMap<String, Int>()
        val keys = keys()
        while (keys.hasNext()) {
            val key = keys.next()
            when (val value = opt(key)) {
                is Number -> result[key] = value.toInt()
                is String -> value.toIntOrNull()?.let { result[key] = it }
            }
        }
        return result
    }

    // ═══════════════════════════════════════════════════════════════
    // 解析
    // ═══════════════════════════════════════════════════════════════

    private fun parseSysConfigs(arr: JSONArray): List<SysConfig> = arr.mapObjects { o ->
        SysConfig(
            uuid = o.text("uuid"),
            sid = o.intOr("sid"),
            sysKind = o.intOr("sysKind"),
            sysKey = o.text("sysKey"),
            sysValue = o.str("sysValue"),
            memo = o.str("memo"),
        )
    }

    private fun parseNotices(arr: JSONArray): List<Notice> = arr.mapObjects { o ->
        Notice(
            uuid = o.text("uuid"),
            sid = o.intOr("sid"),
            title = o.text("title"),
            content = decodeNoticeHtml(o.text("content")),
            gmtCreate = o.longOr("gmtCreate"),
            gmtModified = o.longOr("gmtModified"),
            isDel = o.intOr("isDel"),
            status = o.intOr("status"),
            kind = o.intOr("kind"),
            sort = o.intOr("sort"),
            top = o.bool("top"),
        )
    }

    private fun parseCampuses(arr: JSONArray): List<Campus> = arr.mapObjects { o ->
        Campus(
            id = o.intOr("id"),
            name = o.text("name"),
            spanDay = o.bool("spanDay"),
            onlyUsedByDept = o.bool("onlyUsedByDept"),
        )
    }

    private fun parseMenuNodes(arr: JSONArray): List<MenuNode> = arr.mapObjects { o ->
        MenuNode(
            id = o.intOr("id"),
            name = o.text("name"),
            totalCount = o.int("totalCount"),
            remainCount = o.int("remainCount"),
            spanDay = o.bool("spanDay"),
            deptId = o.int("deptId"),
            property = o.int("property"),
            onlyUsedByDept = o.bool("onlyUsedByDept"),
            children = parseMenuNodes(o.arr("children")),
        )
    }

    private fun parseSpaceKinds(arr: JSONArray): List<SpaceKind> = arr.mapObjects { o ->
        SpaceKind(
            uuid = o.text("uuid"),
            kindId = o.intOr("kindId"),
            kindName = o.text("kindName"),
            kindClass = o.intOr("kindClass"),
            kindProp = o.intOr("kindProp"),
            kindUrl = o.str("kindUrl"),
            kindInfo = o.str("kindInfo"),
            gmtCreate = o.longOr("gmtCreate"),
            gmtModified = o.longOr("gmtModified"),
            orderNum = o.intOr("orderNum"),
            isDel = o.intOr("isDel"),
            memo = o.str("memo"),
            resvMemo = o.str("resvMemo"),
            spanDay = o.bool("spanDay"),
            kindResvLimitNum = o.int("kindResvLimitNum"),
            campusId = o.int("campusId"),
        )
    }

    private fun parseSpaceIdle(arr: JSONArray): List<SpaceIdle> = arr.mapObjects { o ->
        SpaceIdle(
            name = o.text("name"),
            // 服务端拼写就是 idelQuantity（少一个 d），照抄
            idleQuantity = o.intOr("idelQuantity"),
            totalQuantity = o.intOr("totalQuantity"),
        )
    }

    private fun parseReserveDevices(arr: JSONArray): List<ReserveDevice> {
        // 解析时取一次本人登录名；姓名只用于比对，不进入模型
        val selfLogon = LibicSession.logonName
        return arr.mapObjects { o ->
            ReserveDevice(
                devId = o.intOr("devId"),
                // 实测是 Int，但前端模板允许 String；intOr 两种都吃
                devSn = o.intOr("devSn"),
                devName = o.text("devName"),
                minUser = o.intOr("minUser"),
                maxUser = o.intOr("maxUser"),
                devStatus = o.intOr("devStatus"),
                devProp = o.intOr("devProp"),
                coordinate = o.text("coordinate"),
                kindId = o.intOr("kindId"),
                kindName = o.text("kindName"),
                roomId = o.intOr("roomId"),
                roomSn = o.text("roomSn"),
                openRulesn = o.intOr("openRulesn"),
                openState = o.intOr("openState"),
                roomName = o.text("roomName"),
                roomProp = o.intOr("roomProp"),
                labId = o.intOr("labId"),
                labName = o.text("labName"),
                labProp = o.intOr("labProp"),
                openStart = o.text("openStart"),
                openEnd = o.text("openEnd"),
                resvRule = o.obj("resvRule")?.let { parseResvRule(it) },
                kindUrl = o.str("kindUrl"),
                kindProp = o.intOr("kindProp"),
                openTimes = parseOpenTimes(o.arr("openTimes")),
                resvInfo = parseResvInfos(o.arr("resvInfo"), selfLogon),
                pointSize = o.obj("pointSize")?.intMap() ?: emptyMap(),
                textSize = o.obj("textSize")?.intMap() ?: emptyMap(),
                onlyView = o.bool("onlyView"),
                pointProperty = o.intOr("pointProperty"),
                campusId = o.intOr("campusId"),
            )
        }
    }

    private fun parseResvRule(o: JSONObject): ResvRule = ResvRule(
        ruleId = o.intOr("ruleId"),
        ruleName = o.text("ruleName"),
        classKind = o.intOr("classKind"),
        minResvTime = o.intOr("minResvTime"),
        maxResvTime = o.intOr("maxResvTime"),
        timeInterval = o.intOr("timeInterval"),
        cancelTime = o.intOr("cancelTime"),
        resvEndNewTime = o.intOr("resvEndNewTime"),
        earliestResvTime = o.intOr("earliestResvTime"),
        latestResvTime = o.intOr("latestResvTime"),
        freezingTime = o.intOr("freezingTime"),
        endMode = o.intOr("endMode"),
        rangeNum = o.intOr("rangeNum"),
        // 注意：resvRule.devId 是 String，和 ReserveDevice.devId（Int）不同
        devId = o.text("devId"),
        devKindList = o.text("devKindList"),
        devRoomList = o.text("devRoomList"),
        uuid = o.text("uuid"),
    )

    private fun parseOpenTimes(arr: JSONArray): List<OpenTime> = arr.mapObjects { o ->
        OpenTime(
            openStartTime = o.text("openStartTime"),
            openEndTime = o.text("openEndTime"),
            openLimit = o.int("openLimit"),
        )
    }

    /**
     * `/reserve.resvInfo[]`：设备当日占用（**含他人**）。
     *
     * [selfLogon] 只用来算出 [ResvInfo.isMine]；`trueName`/`logonName` 一律不读进模型。
     */
    private fun parseResvInfos(arr: JSONArray, selfLogon: String?): List<ResvInfo> = arr.mapObjects { o ->
        ResvInfo(
            uuid = o.text("uuid"),
            resvId = o.longOr("resvId"),
            startTime = o.text("startTime"),
            endTime = o.text("endTime"),
            title = o.str("title"),
            resvStatus = o.intOr("resvStatus"),
            resvEndRealTime = o.str("resvEndRealTime"),
            devId = o.intOr("devId"),
            isMine = isSelfRecord(o, selfLogon),
        )
    }

    private fun parseDeviceRecords(arr: JSONArray): List<DeviceRecord> {
        val selfLogon = LibicSession.logonName
        return arr.mapObjects { o ->
            DeviceRecord(
                uuid = o.text("uuid"),
                resvId = o.longOr("resvId"),
                startTime = o.text("startTime"),
                endTime = o.text("endTime"),
                title = o.str("title"),
                resvStatus = o.intOr("resvStatus"),
                resvEndRealTime = o.str("resvEndRealTime"),
                devId = o.intOr("devId"),
                isMine = isSelfRecord(o, selfLogon),
            )
        }
    }

    /** 只比较登录名是否等于本人；`logonName` 本身读完即丢。 */
    private fun isSelfRecord(o: JSONObject, selfLogon: String?): Boolean {
        if (selfLogon.isNullOrBlank()) return false
        return o.text("logonName").equals(selfLogon, ignoreCase = true)
    }

    private fun parseEndList(arr: JSONArray): List<EndListItem> = arr.mapObjects { o ->
        EndListItem(
            resvId = o.longOr("resvId"),
            uuid = o.text("uuid"),
            resvStatus = o.intOr("resvStatus"),
            resvBeginTime = o.text("resvBeginTime"),
            resvEndTime = o.text("resvEndTime"),
            devName = o.text("devName"),
            roomName = o.text("roomName"),
            labName = o.text("labName"),
            classKind = o.intOr("classKind"),
            myStatus = o.text("myStatus"),
            statusList = o.arr("statusList").strings(),
        )
    }

    private fun parseEntrance(o: JSONObject?): EntranceInfo {
        if (o == null) return EntranceInfo()
        return EntranceInfo(
            groupTimesReserveInfo = o.arr("groupTimesReserveInfo").mapObjects { slot ->
                EntranceSlot(
                    ruleGroupTime = slot.obj("ruleGroupTime")?.let { range ->
                        EntranceRange(
                            startTime = range.text("startTime"),
                            endTime = range.text("endTime"),
                            openLimit = range.int("openLimit"),
                        )
                    },
                    openNum = slot.intOr("openNum"),
                    useNum = slot.intOr("useNum"),
                )
            },
            openGroups = o.arr("openGroups").mapObjects { day ->
                EntranceDay(
                    resvDate = day.text("resvDate"),
                    openState = day.bool("openState"),
                )
            },
        )
    }

    private fun parseDayOpenTimes(arr: JSONArray): List<DayOpenTimes> = arr.mapObjects { o ->
        DayOpenTimes(
            fixedDay = o.text("fixedDay"),
            openTimes = o.arr("openTimes").mapObjects { t ->
                RoomOpenTime(
                    openStartTime = t.text("openStartTime"),
                    openEndTime = t.text("openEndTime"),
                    openLimit = t.int("openLimit"),
                )
            },
        )
    }

    private fun parseDeviceInRoom(arr: JSONArray): List<DeviceInRoom> = arr.mapObjects { o ->
        DeviceInRoom(
            devName = o.text("devName"),
            devId = o.intOr("devId"),
            labId = o.intOr("labId"),
            labName = o.text("labName"),
            roomId = o.intOr("roomId"),
            roomName = o.text("roomName"),
            kindId = o.intOr("kindId"),
            kindName = o.text("kindName"),
            kindProp = o.intOr("kindProp"),
            spanDay = o.bool("spanDay"),
            menuType = o.intOr("menuType"),
        )
    }

    private fun parseWeekOpen(value: Any?): WeekOpen {
        val o = asObject(value) ?: return WeekOpen()
        return WeekOpen(week = o.arr("week").ints())
    }

    private fun parseDayScopes(arr: JSONArray): List<DayScope> = arr.mapObjects { o ->
        DayScope(
            firstTime = o.arr("firstTime").strings(),
            dayOfWeek = o.intOr("dayOfWeek"),
        )
    }

    private fun parseBorrowKinds(arr: JSONArray): List<BorrowKind> = arr.mapObjects { o ->
        BorrowKind(
            remainingAmount = o.intOr("remainingAmount"),
            kindName = o.text("kindName"),
            kindId = o.intOr("kindId"),
            kindProp = o.intOr("kindProp"),
        )
    }

    private fun parseBorrowTimeScopes(arr: JSONArray): List<BorrowTimeScope> = arr.mapObjects { o ->
        BorrowTimeScope(
            beginTime = o.intOr("beginTime"),
            endTime = o.intOr("endTime"),
        )
    }

    private fun parseBorrowOwn(arr: JSONArray): List<BorrowOwnItem> = arr.mapObjects { o ->
        BorrowOwnItem(
            resvId = o.longOr("resvId"),
            uuid = o.text("uuid"),
            devName = o.text("devName"),
            beginDate = o.text("beginDate"),
            endDate = o.text("endDate"),
            myStatus = o.text("myStatus"),
            statusList = o.arr("statusList").strings(),
        )
    }

    private fun parseFeedback(arr: JSONArray): List<FeedbackItem> = arr.mapObjects { o ->
        FeedbackItem(
            uuid = o.text("uuid"),
            resvStatus = o.intOr("resvStatus"),
            myStatus = o.text("myStatus"),
            statusList = o.arr("statusList").strings(),
            resvBeginTime = o.text("resvBeginTime"),
            resvEndTime = o.text("resvEndTime"),
            devName = o.text("devName"),
            roomName = o.text("roomName"),
            labName = o.text("labName"),
            testName = o.text("testName"),
            // 丢弃 logonName / applyName（[敏感]）
        )
    }

    private fun parseCreditSurplus(o: JSONObject): CreditSurplus = CreditSurplus(
        totalSpace = o.intOr("total1"),
        space = o.intOr("1"),
        totalSeat = o.intOr("total8"),
        seat = o.intOr("8"),
        totalPsg = o.intOr("total32"),
        psg = o.intOr("32"),
    )

    private fun parseActivityReviews(arr: JSONArray): List<ActivityReview> = arr.mapObjects { o ->
        ActivityReview(
            uuid = o.text("uuid"),
            title = o.text("title"),
            image = o.text("image"),
            time = o.text("time"),
            reviewTitle = o.text("reviewTitle"),
            testName = o.text("testName"),
            resvBeginTime = o.text("resvBeginTime"),
        )
    }

    private fun parseUserInfo(o: JSONObject): UserInfo = UserInfo(
        uuid = o.text("uuid"),
        accNo = o.intOr("accNo"),
        pid = o.text("pid"),
        logonName = o.text("logonName"),
        cardNo = o.text("cardNo"),
        cardId = o.text("cardId"),
        idCard = o.text("idCard"),
        trueName = o.text("trueName"),
        kind = o.intOr("kind"),
        ident = o.intOr("ident"),
        status = o.intOr("status"),
        localstatus = o.intOr("localstatus"),
        classId = o.intOr("classId"),
        className = o.text("className"),
        subsidy = o.intOr("subsidy"),
        sex = o.intOr("sex"),
        handPhone = o.text("handPhone"),
        email = o.text("email"),
        deptId = o.intOr("deptId"),
        deptName = o.text("deptName"),
        birthday = o.longOr("birthday"),
        balance = o.intOr("balance"),
        freeTime = o.intOr("freeTime"),
        useQuota = o.int("useQuota"),
        roleId = o.int("roleId"),
        roleLevel = o.int("roleLevel"),
        manager = o.intOr("manager"),
        permsSet = o.arr("permsSet").strings(),
        property = o.intOr("property"),
        expiredDate = o.longOr("expiredDate"),
        psgSeatUser = o.bool("psgSeatUser"),
        // token 故意不读：它是冗余凭据，登录时单独从 data 里取，不进 UserInfo
    )
}
