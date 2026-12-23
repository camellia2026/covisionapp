package cn.edu.sicnu.scnujw.core.cloud

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/**
 * 自建后端的 HTTP 客户端。
 *
 * 超时**不能照抄** `TelemetryHttp` 的 6/10/10：那条是「上报，失败就丢」的场景。
 * 实测端到端 TTFB 中位 1.6 s、最坏 3.3 s（成都移动 → CF 海外节点 → 呼和浩特），
 * 首次全量拉取还会更久，所以这里读超时给到 30 s、总上限 60 s。
 *
 * **不带 CookieJar**：学校 CAS 的 Cookie 绝不随后端请求发出。
 * 鉴权只走 `Authorization: Bearer`。
 */
class CloudClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
) {
    // ── 账号 ────────────────────────────────────────────────

    suspend fun login(baseUrl: String, username: String, password: String): CloudSession {
        val name = username.trim()
        if (name.isEmpty()) throw CloudException.Input("请填写用户名")
        if (password.isEmpty()) throw CloudException.Input("请填写密码")
        val body = JSONObject().put("username", name).put("password", password)
        val root = post(baseUrl, "/api/auth/login", body, token = null)
        val t = root.optString("token")
        if (t.isBlank()) throw CloudException.Format("登录响应里没有 token")
        val user = root.optJSONObject("user") ?: throw CloudException.Format("登录响应里没有用户信息")
        return CloudSession(baseUrl.trim().trimEnd('/'), t, parseUser(user))
    }

    suspend fun me(baseUrl: String, token: String): CloudUser {
        val root = get(baseUrl, "/api/auth/me", token)
        val user = root.optJSONObject("user") ?: throw CloudException.Format("响应里没有用户信息")
        return parseUser(user)
    }

    suspend fun logout(baseUrl: String, token: String) {
        // 登出失败不该挡住本机清态：服务端 30 天后本来也会自然过期。
        runCatching { post(baseUrl, "/api/auth/logout", JSONObject(), token) }
    }

    /**
     * 改资料（2.2.13）：显示名 / 邮箱 / 手机号。
     *
     * 服务端 `PATCH /api/auth/profile` 从 2.0.0 就有（`routes/account.ts:281`），
     * 但 App 一直没接 —— 于是「当前账号」里的邮箱是只读的，注册时没填就再也补不上，
     * 忘了密码也找不回。这是本轮补上的缺口。
     *
     * 传 `null` 表示「不改这一项」；传空字符串表示「清掉」。
     * 改邮箱时服务端会把 `email_verified` 重置，返回的 user 里就能看到。
     */
    suspend fun updateProfile(
        baseUrl: String,
        token: String,
        displayName: String? = null,
        email: String? = null,
        phone: String? = null,
    ): CloudUser {
        val body = JSONObject()
        displayName?.let { body.put("displayName", it) }
        email?.let { body.put("email", it) }
        phone?.let { body.put("phone", it) }
        if (body.length() == 0) throw CloudException.Input("没有要修改的内容")
        val root = patch(baseUrl, "/api/auth/profile", body, token)
        val user = root.optJSONObject("user") ?: throw CloudException.Format("响应里没有用户信息")
        return parseUser(user)
    }

    // ── 账号自助（2.2.13）──────────────────────────────────────
    //
    // 这几个接口服务端 2.0.0 就有（`routes/account.ts` / `routes/email.ts`），
    // AFP 直到 2.2.13 才接。桌面端已经在用同一批端点，所以字段名按服务端为准，
    // 不在客户端另起一套命名。

    /**
     * 注册。成功后服务端直接给 token，与 [login] 同构。
     *
     * [ticket] 是可选的一次性学工票据：带了就当场核验学籍（`users.student_no` 落库）。
     * AFP 现在不带 —— 注册时用户还没走教务登录，拿不到票。
     */
    suspend fun register(
        baseUrl: String,
        username: String,
        password: String,
        email: String? = null,
        ticket: String? = null,
    ): CloudSession {
        val name = username.trim()
        if (name.isEmpty()) throw CloudException.Input("请填写用户名")
        if (password.isEmpty()) throw CloudException.Input("请填写密码")
        val body = JSONObject().put("username", name).put("password", password)
        email?.trim()?.takeIf { it.isNotEmpty() }?.let { body.put("email", it) }
        ticket?.trim()?.takeIf { it.isNotEmpty() }?.let { body.put("ticket", it) }
        val root = post(baseUrl, "/api/auth/register", body, token = null)
        val t = root.optString("token")
        if (t.isBlank()) throw CloudException.Format("注册响应里没有 token")
        val user = root.optJSONObject("user") ?: throw CloudException.Format("注册响应里没有用户信息")
        return CloudSession(baseUrl.trim().trimEnd('/'), t, parseUser(user))
    }

    /**
     * 把一次教务登录的学工票据换成「这个账号已关联学号」。
     *
     * 票据是一次性的、用完即弃；服务端会自己跟一遍 CAS 重定向再拿学号，
     * 所以这里传的只是一个 ST 字符串，不含账号密码。
     *
     * [auto] = true 表示由「教务登录成功」自动触发（审计里记为 `user.bindStudentAuto`），
     * 便于事后区分「用户自己点的」和「登录副作用」。
     */
    suspend fun bindStudent(baseUrl: String, token: String, ticket: String, auto: Boolean): CloudUser {
        val body = JSONObject().put("ticket", ticket.trim())
            .put("mode", if (auto) "auto" else "manual")
        val root = post(baseUrl, "/api/auth/bind-student", body, token)
        val user = root.optJSONObject("user") ?: throw CloudException.Format("响应里没有用户信息")
        return parseUser(user)
    }

    /**
     * 给当前账号的邮箱发验证码。
     *
     * 服务端对「邮箱已被占用」「发信被限流」「邮箱不存在」一律回同一句话（防枚举），
     * 所以这里的返回值没有信息量 —— 界面照服务端给的话显示即可。
     */
    suspend fun sendEmailCode(baseUrl: String, token: String, email: String): String {
        val root = post(baseUrl, "/api/auth/email/send", JSONObject().put("email", email.trim()), token)
        return root.optString("message").takeIf { it.isNotBlank() }
            ?: "如果这个邮箱可用，验证码已经发送，请查收。"
    }

    /** 用验证码把邮箱标记为已验证。 */
    suspend fun verifyEmail(baseUrl: String, token: String, email: String, code: String): CloudUser {
        val body = JSONObject().put("email", email.trim()).put("code", code.trim())
        val root = post(baseUrl, "/api/auth/email/verify", body, token)
        val user = root.optJSONObject("user") ?: throw CloudException.Format("响应里没有用户信息")
        return parseUser(user)
    }

    /**
     * 忘记密码第一步：给邮箱发重置验证码。
     *
     * **不需要登录**，也不需要先知道用户名 —— 服务端只对「存在且已验证」的邮箱发信，
     * 其余情况静默成功（同样的回话），防止有人拿它探测哪些邮箱注册过。
     */
    suspend fun forgotPassword(baseUrl: String, email: String): String {
        val root = post(baseUrl, "/api/auth/forgot", JSONObject().put("email", email.trim()), token = null)
        return root.optString("message").takeIf { it.isNotBlank() }
            ?: "如果这个邮箱可用，验证码已经发送，请查收。"
    }

    /**
     * 忘记密码第二步：验证码 + 新密码。
     *
     * 成功后服务端会作废该账号的**全部**会话，并顺手发一个新的 ——
     * 所以这里返回的 [CloudSession] 可以直接落盘，不用再让用户登一次。
     */
    suspend fun resetPassword(baseUrl: String, email: String, code: String, newPassword: String): CloudSession {
        if (newPassword.isEmpty()) throw CloudException.Input("请填写新密码")
        val body = JSONObject()
            .put("email", email.trim())
            .put("code", code.trim())
            .put("newPassword", newPassword)
        val root = post(baseUrl, "/api/auth/reset", body, token = null)
        val t = root.optString("token")
        if (t.isBlank()) throw CloudException.Format("重置响应里没有 token")
        val user = root.optJSONObject("user") ?: throw CloudException.Format("响应里没有用户信息")
        return CloudSession(baseUrl.trim().trimEnd('/'), t, parseUser(user))
    }

    // ── 同步 ────────────────────────────────────────────────

    /** 拉一页。`since = 0` 表示从头发起。 */
    suspend fun pull(baseUrl: String, token: String, since: Long, limit: Int = 500): CloudPull {
        val root = get(baseUrl, "/api/sync/pull?since=$since&limit=$limit", token)
        val arr = root.optJSONArray("records") ?: JSONArray()
        val records = (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let(::parseRecord)
        }
        return CloudPull(
            records = records,
            rev = root.optLong("rev", since),
            hasMore = root.optBoolean("hasMore"),
        )
    }

    /**
     * 推一批。服务端单次上限 500 条、单条 payload ≤ 64 KB —— 调用方要自己分批，
     * 这里不静默截断：截断等于用户以为同步了、其实丢了一半。
     */
    suspend fun push(
        baseUrl: String,
        token: String,
        upserts: List<CloudRecord>,
        deletes: List<CloudRecord>,
    ): CloudPush {
        val up = JSONArray()
        upserts.forEach { r ->
            up.put(
                JSONObject()
                    .put("kind", r.kind)
                    .put("id", r.id)
                    .put("payload", payloadOf(r.payloadJson))
                    .put("updatedAt", r.updatedAt),
            )
        }
        val del = JSONArray()
        deletes.forEach { r ->
            del.put(
                JSONObject()
                    .put("kind", r.kind)
                    .put("id", r.id)
                    .put("deletedAt", r.deletedAt ?: r.updatedAt),
            )
        }
        val body = JSONObject().put("upserts", up).put("deletes", del)
        val root = post(baseUrl, "/api/sync/push", body, token)
        val rejected = root.optJSONArray("rejected")
        return CloudPush(
            applied = root.optInt("applied"),
            rejected = (0 until (rejected?.length() ?: 0)).mapNotNull { i ->
                rejected?.optJSONObject(i)?.let(::parseRecord)
            },
            rev = root.optLong("rev"),
        )
    }

    // ── 整文档（培养计划进度等小文档） ──────────────────────

    /** `key` 不合法或服务端没有这份文档时返回 null（404 不是错误）。 */
    suspend fun getDoc(baseUrl: String, token: String, key: String): CloudDoc? {
        return try {
            val root = get(baseUrl, "/api/docs/$key", token)
            CloudDoc(
                payloadJson = root.optString("payload").takeIf { it.isNotBlank() },
                version = root.optInt("version"),
                updatedAt = root.optString("updatedAt"),
            )
        } catch (e: CloudException.Server) {
            if (e.code == 404) null else throw e
        }
    }

    /**
     * 写整文档。版本冲突时抛 [CloudConflict]，
     * 让调用方决定「以谁为准」而不是盲目覆盖。
     */
    suspend fun putDoc(
        baseUrl: String,
        token: String,
        key: String,
        payloadJson: String,
        baseVersion: Int,
    ): CloudDoc {
        val body = JSONObject()
            .put("payload", payloadOf(payloadJson))
            .put("baseVersion", baseVersion)
        return try {
            val root = post(baseUrl, "/api/docs/$key", body, token)
            CloudDoc(
                payloadJson = root.optString("payload").takeIf { it.isNotBlank() },
                version = root.optInt("version"),
                updatedAt = root.optString("updatedAt"),
            )
        } catch (e: CloudException.Server) {
            if (e.code != 409) throw e
            throw CloudConflict(e.message ?: "服务器上的版本更新了")
        }
    }

    // ── 底层 ────────────────────────────────────────────────

    private suspend fun get(baseUrl: String, path: String, token: String?): JSONObject =
        execute(baseUrl, Request.Builder().url(url(baseUrl, path)).get(), token)

    private suspend fun post(
        baseUrl: String,
        path: String,
        body: JSONObject,
        token: String?,
    ): JSONObject = execute(
        baseUrl,
        Request.Builder().url(url(baseUrl, path)).post(body.toString().toRequestBody(JSON_MEDIA)),
        token,
    )

    // ── AI 人设（2.2.14）────────────────────────────────────────

    /**
     * 取本人被分配到的 AI 人设。
     *
     * 服务端在首次请求时按权重算一次并固化，之后每次返回同一份 ——
     * 所以客户端可以放心缓存，只在缓存缺失时才调（见 `PersonaStore`）。
     */
    suspend fun persona(baseUrl: String, token: String): JSONObject =
        get(baseUrl, "/api/ai/persona", token)

    /** 五个人设的名字与一句话特点。只给选择页用，不含提示词正文。 */
    suspend fun personas(baseUrl: String, token: String): JSONObject =
        get(baseUrl, "/api/ai/personas", token)

    /**
     * 全校公共课表快照（2.2.15）。
     *
     * 只有管理员上传过才有内容；没上传时服务端返回 `{timetable: null}`。
     * 普通用户也能读 —— 这份数据本来就是全校公开的，入口隐藏是 UI 的事。
     */
    suspend fun schoolTimetable(baseUrl: String, token: String): JSONObject =
        get(baseUrl, "/api/timetables/school", token)

    /**
     * 改选人设。[id] 为 null 表示恢复成后台分配的那个。
     *
     * 只影响**之后新建的会话** —— 已开展的会话在首次发送时就把人设钉住了，
     * 这一点在客户端做（`AiSession.personaId`），服务端不需要知道。
     */
    suspend fun setPersona(baseUrl: String, token: String, id: String?): JSONObject {
        val body = JSONObject().put("id", id ?: JSONObject.NULL)
        return execute(
            baseUrl,
            Request.Builder().url(url(baseUrl, "/api/ai/persona"))
                .put(body.toString().toRequestBody(JSON_MEDIA)),
            token,
        )
    }

    /** PATCH：目前只有「改资料」用得到（2.2.13）。 */
    private suspend fun patch(
        baseUrl: String,
        path: String,
        body: JSONObject,
        token: String,
    ): JSONObject = execute(
        baseUrl,
        Request.Builder().url(url(baseUrl, path))
            .patch(body.toString().toRequestBody(JSON_MEDIA)),
        token,
    )

    private fun url(baseUrl: String, path: String): String {
        val base = CloudEndpoint.normalize(baseUrl)
        if (base.isEmpty()) throw CloudException.Input("请先填写服务器地址")
        return base + path
    }

    private suspend fun execute(baseUrl: String, builder: Request.Builder, token: String?): JSONObject =
        withContext(Dispatchers.IO) {
            builder.header("Accept", "application/json")
            if (token != null) builder.header("Authorization", "Bearer $token")
            CloudAppTag.apply(builder, baseUrl)
            val request = builder.build()
            val response = try {
                http.newCall(request).execute()
            } catch (e: SocketTimeoutException) {
                throw CloudException.Offline("连接服务器超时，检查网络后重试")
            } catch (e: IOException) {
                throw CloudException.Offline("连不上服务器，检查网络后重试")
            }
            response.use { r ->
                val raw = r.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull()
                val message = json?.optString("error")?.takeIf { it.isNotBlank() }
                when {
                    r.code in 200..299 -> json ?: throw CloudException.Format("服务器返回的不是 JSON")
                    r.code == 401 -> throw CloudException.Unauthorized(
                        message ?: "登录状态已失效，请重新登录",
                    )
                    // 2.2.16：这个安装包问的某个应用，服务器上还没有。
                    // 只可能是「客户端先升级、服务端没升」——把 404 原样抛给用户，
                    // 他只会看到一句「服务器返回 HTTP 404」，不知道该找谁。
                    r.code == 404 && codeOf(json) == "app-not-found" ->
                        throw CloudException.Server(r.code, "服务器版本太旧，还不认识这个客户端。请联系管理员升级服务器后再试。")
                    else -> throw CloudException.Server(r.code, message ?: "服务器返回 HTTP ${r.code}")
                }
            }
        }

    /** 服务端错误体里的机器码（`code` 字段）；没有就 null。 */
    private fun codeOf(o: JSONObject?): String? =
        o?.optString("code")?.takeIf { it.isNotBlank() && it != "null" }

    private fun parseUser(o: JSONObject): CloudUser = CloudUser(
        id = o.optString("id"),
        username = o.optString("username"),
        displayName = o.optString("displayName"),
        role = o.optString("role", "student"),
        mustChangePassword = o.optBoolean("mustChangePassword"),
        studentNo = text(o, "studentNo"),
        realName = text(o, "realName"),
        college = text(o, "college"),
        major = text(o, "major"),
        grade = text(o, "grade"),
        className = text(o, "className"),
        identityVerified = o.optBoolean("identityVerified"),
        emailVerified = o.optBoolean("emailVerified"),
        email = text(o, "email"),
        linkedAt = text(o, "linkedAt"),
    )

    private fun parseRecord(o: JSONObject): CloudRecord = CloudRecord(
        kind = o.optString("kind"),
        id = o.optString("id"),
        payloadJson = payloadOf(o),
        updatedAt = o.optString("updatedAt"),
        deletedAt = text(o, "deletedAt"),
    )

    /** 服务端用 JSON `null` 表示「没有」；`optString` 会把它变成字符串 "null"。 */
    private fun text(o: JSONObject, key: String): String? {
        if (!o.has(key) || o.isNull(key)) return null
        return o.optString(key).takeIf { it.isNotBlank() && it != "null" }
    }

    /** payload 原样传：服务端不理解内容，只按 JSON 存。 */
    private fun payloadOf(json: String): Any =
        runCatching { JSONTokenerLike.parse(json) }.getOrElse { json }

    private fun payloadOf(o: JSONObject): String {
        val p = o.opt("payload")
        return when (p) {
            null, JSONObject.NULL -> "null"
            else -> p.toString()
        }
    }

    private companion object {
        val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}

/**
 * 应用分区标识（2.2.16）。
 *
 * ## 为什么它单独是个 object
 *
 * 带 `X-App-Key` 的请求不止 [CloudClient] 一支：官方 AI 中转（`AiClient`）与
 * 额度查询（`AiQuotaClient`）都是各自拼 OkHttp 请求的，以前它们不带这个头 ——
 * 于是手机端的 AI 用量被记到了桌面端分区，「多应用」里的 AI 数字一直是糊的。
 *
 * 现在三处共用这一个常量与这一个判定，改分区只改这里。同时它也是
 * [SyncState] 分桶的依据：**换分区必须换基线**，见 SyncState 的说明。
 *
 * ## 为什么 2.2.15 是 `apf`
 *
 * `apf` 是桌面端（川师学业通）的分区。移动端当时沿用了它，两个产品挤在一个
 * 分区里 —— 同步记录、AI 用量、审计、流量全都分不开。2.2.16 起移动端报
 * `covision`，与服务端 `server/src/apps/covision.ts` 对齐。
 */
object CloudAppTag {
    /** 本客户端的应用分区，与服务端 `apps.key` 一致。 */
    const val KEY = "covision"

    /** 只在连自家服务器时才带应用标识：别人的自建实例有自己的分区。 */
    private const val HINT = "camelliadream.online"

    /** 给任意出站请求补上应用标识。不是自家服务器就什么都不做。 */
    fun apply(builder: Request.Builder, baseUrl: String) {
        if (baseUrl.contains(HINT)) builder.header("X-App-Key", KEY)
    }
}

/** 一份整文档的当前状态。[payloadJson] 是原样的 JSON 文本。 */
data class CloudDoc(
    val payloadJson: String?,
    val version: Int,
    val updatedAt: String,
)

/** 乐观锁冲突：服务端已有更新的一版。 */
class CloudConflict(message: String) : Exception(message)

/**
 * 把任意 JSON 文本解析成可以直接塞进 `JSONObject.put` 的值。
 *
 * 为什么不用 `JSONObject(text)`：payload 可能是一个**数组**（待办历史就是），
 * 用 `JSONObject` 解析会抛异常。这里两种都试，都不行就原样当字符串传，
 * 让服务端按字符串存 —— 比把整批同步打失败好。
 */
internal object JSONTokenerLike {
    fun parse(text: String): Any {
        val t = text.trim()
        return when {
            t.startsWith("[") -> JSONArray(t)
            t.startsWith("{") -> JSONObject(t)
            t == "null" -> JSONObject.NULL
            else -> t
        }
    }
}
