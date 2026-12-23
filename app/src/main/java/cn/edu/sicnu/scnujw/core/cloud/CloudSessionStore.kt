package cn.edu.sicnu.scnujw.core.cloud

import android.content.Context
import cn.edu.sicnu.scnujw.BuildConfig
import cn.edu.sicnu.scnujw.core.auth.SecureStore
import org.json.JSONObject

/**
 * 后端登录态的本机存储。
 *
 * 拆分口径与 `AiConfigStore` 一致：
 *  - **token** 走 [SecureStore] 加密（AndroidKeyStore AES/GCM），落 `scnu_cloud/token`；
 *  - **用户资料** 明文落 `scnu_cloud/session` —— 它不是凭据。
 *
 * ## 2.2.13：服务器地址不再存盘，也不再由用户填写
 *
 * 地址固定为 [BuildConfig.CLOUD_BASE_URL]（release 恒官方地址；debug 可被
 * `local.properties` 的 `cloudBaseUrl` 覆盖）。理由：
 *  - 不落盘 → 反编译或 root 也拿不到「这台连的是哪」；
 *  - 不可改 → 不可能被改成钓鱼地址骗走密码；
 *  - 不展示 → 不给攻击者省一步。
 *
 * 存盘里的旧 `baseUrl` **直接忽略**（旧版本写过，现在一律以常量为准）。
 * 若它属于别的服务器，请求会 401，随后正常重新登录即可。
 *
 * 读取失败一律当「没登录」：Keystore 不可用时 token 解不出来，
 * 拿一个空 token 去请求只会制造一串 401。
 */
object CloudSessionStore {
    private const val PREFS = "scnu_cloud"
    private const val KEY_SESSION = "session"
    private const val KEY_TOKEN = "token"

    /** `SecureStore` 里给后端 token 用的别名；与 CAS / AI / QQ 各自独立。 */
    const val SCOPE_CLOUD = "cloud"

    data class Snapshot(
        val baseUrl: String,
        val user: CloudUser?,
        val token: String?,
    ) {
        val session: CloudSession?
            get() {
                val url = baseUrl.trim()
                val t = token?.trim().orEmpty()
                val u = user ?: return null
                if (url.isEmpty() || t.isEmpty()) return null
                return CloudSession(url, t, u)
            }
    }

    fun load(ctx: Context): Snapshot {
        val prefs = runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }.getOrNull()
            ?: return Snapshot("", null, null)
        val raw = runCatching { prefs.getString(KEY_SESSION, null) }.getOrNull()
        val obj = runCatching { raw?.let { JSONObject(it) } }.getOrNull()
        // 地址不用存盘里的值：它是编译期常量（见类注释）。
        val baseUrl = BuildConfig.CLOUD_BASE_URL
        val user = obj?.optJSONObject("user")?.let(::decodeUser)
        val token = runCatching {
            prefs.getString(KEY_TOKEN, null)?.let { SecureStore.decrypt(it, SCOPE_CLOUD) }
        }.getOrNull()
        return Snapshot(baseUrl, user, token)
    }

    fun save(ctx: Context, session: CloudSession) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE) ?: return
        val doc = JSONObject()
            .put("baseUrl", session.baseUrl)
            .put("user", encodeUser(session.user))
            .put("savedAt", System.currentTimeMillis())
        prefs.edit().putString(KEY_SESSION, doc.toString()).apply()
        val encrypted = SecureStore.encrypt(session.token, SCOPE_CLOUD)
        if (encrypted != null) {
            prefs.edit().putString(KEY_TOKEN, encrypted).apply()
        }
        // Keystore 不可用时宁可不存 token：明文落盘的 token 等于把账号送人。
    }

    /**
     * 2.2.13 起地址是编译期常量，这个函数不再写任何东西。
     *
     * 保留签名是为了不动现有调用点（登录成功后顺手调一次）。将来清理时可以删掉。
     */
    fun saveBaseUrl(ctx: Context, baseUrl: String) {
        // no-op：见类注释「服务器地址不再存盘」
    }

    /**
     * 当前登录的云账号是不是管理员（2.2.13）。
     *
     * 只读本地缓存的 `role` 字段 —— 不发网络请求，所以**可能过期**：
     * 管理员被降权后、直到下次登录之前这里仍是 true。
     * 这不构成安全问题：服务端 `guards.ts` 对每条 `/api/admin/…` 都会重新查库，
     * 本地判断只用来决定「要不要画那个入口」。
     */
    fun isAdmin(ctx: Context): Boolean = load(ctx).user?.role == "admin"

    /**
     * 「这台设备上有没有登录过云账号」的**廉价**判据（2.2.19）。
     *
     * 与 `load(ctx).session != null` 语义一致，但**不做 Keystore 解密** ——
     * `load` 每次都要 AES/GCM 解一次 token，而调用它的地方可能有的是
     * 组合层（`AppScaffold` 决定竞赛指南要不要画引导页）。
     *
     * 代价：**只看 token 密文在不在**。Keystore 被重置（换机、恢复出厂、
     * 密钥失效）时密文还在、但解不出来 —— 那种情况 `load` 会给出 null，
     * 而这里返回 true。所以它只用来决定「画不画引导页」这种可以宽容的判断；
     * 真要拿账号信息 / 身份，仍然必须走 [load]。
     */
    fun hasSession(ctx: Context): Boolean {
        val prefs = runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }.getOrNull()
            ?: return false
        val token = prefs.getString(KEY_TOKEN, null)
        if (token.isNullOrBlank()) return false
        val user = prefs.getString(KEY_SESSION, null)
            ?.let { runCatching { JSONObject(it).optJSONObject("user") }.getOrNull() }
            ?: return false
        return user.optString("id").isNotBlank() && BuildConfig.CLOUD_BASE_URL.isNotBlank()
    }

    /**
     * 清空登录态。
     *
     * [keepBaseUrl] = true 用于「退出登录」：服务器地址留着，下次只要输密码。
     */
    fun clear(ctx: Context, keepBaseUrl: Boolean = true) {
        val prefs = runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }.getOrNull()
            ?: return
        val baseUrl = if (keepBaseUrl) prefs.getString(KEY_SESSION, null)
            ?.let { runCatching { JSONObject(it).optString("baseUrl") }.getOrNull() }
            .orEmpty() else ""
        val editor = prefs.edit().remove(KEY_TOKEN)
        if (baseUrl.isBlank()) {
            editor.remove(KEY_SESSION)
        } else {
            editor.putString(KEY_SESSION, JSONObject().put("baseUrl", baseUrl).toString())
        }
        editor.apply()
    }

    internal fun encodeUser(u: CloudUser): JSONObject = JSONObject()
        .put("id", u.id)
        .put("username", u.username)
        .put("displayName", u.displayName)
        .put("role", u.role)
        .put("mustChangePassword", u.mustChangePassword)
        .put("studentNo", u.studentNo)
        .put("realName", u.realName)
        .put("college", u.college)
        .put("major", u.major)
        .put("grade", u.grade)
        .put("className", u.className)
        .put("identityVerified", u.identityVerified)
        .put("emailVerified", u.emailVerified)
        .put("email", u.email)
        .put("linkedAt", u.linkedAt)

    internal fun decodeUser(o: JSONObject): CloudUser = CloudUser(
        id = o.optString("id"),
        username = o.optString("username"),
        displayName = o.optString("displayName"),
        role = o.optString("role", "student"),
        mustChangePassword = o.optBoolean("mustChangePassword"),
        studentNo = o.aiTextOrNull("studentNo"),
        realName = o.aiTextOrNull("realName"),
        college = o.aiTextOrNull("college"),
        major = o.aiTextOrNull("major"),
        grade = o.aiTextOrNull("grade"),
        className = o.aiTextOrNull("className"),
        identityVerified = o.optBoolean("identityVerified"),
        emailVerified = o.optBoolean("emailVerified"),
        email = o.aiTextOrNull("email"),
        linkedAt = o.aiTextOrNull("linkedAt"),
    )

    /** 服务端用 `null` 表示「没填」，`optString` 会把它变成字符串 "null"。 */
    private fun JSONObject.aiTextOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() && it != "null" }
    }
}

/**
 * 服务器地址规范化。
 *
 * 规则与桌面端 `normalizeBaseUrl` 一致：去掉尾斜杠；没写协议时补 `https://`。
 * **不补 http**：AFP 的 `network_security_config` 默认禁明文，
 * 补 http 只会让用户在「TLS 握手失败」里猜半小时。
 */
object CloudEndpoint {
    fun normalize(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("http://", ignoreCase = true) -> trimmed
            else -> "https://$trimmed"
        }
    }

    /**
     * 输入校验。返回 `null` 表示通过，否则是给用户看的话。
     *
     * 只拦「明显不可能成功」的：
     *  - 空；
     *  - 明文 http 且**不是回环地址**（与 `AiProviders.cleartextWarning` 同一口径：
     *    `network_security_config` 放行了 127.0.0.1 / localhost / 10.0.2.2，
     *    本地联调要用它们，其余域名走明文在发行版里连不通）；
     *  - 带路径（用户把 `/api` 或 `/console` 一起粘进来的情况很常见）。
     */
    fun problem(raw: String): String? {
        val url = normalize(raw)
        if (url.isEmpty()) return "请填写服务器地址"
        if (url.startsWith("http://", ignoreCase = true)) {
            val host = url.removePrefix("http://").removePrefix("HTTP://")
                .substringBefore('/').substringBefore(':').lowercase()
            val loopback = host == "127.0.0.1" || host == "localhost" ||
                host == "10.0.2.2" || host == "[::1]" || host == "::1"
            if (!loopback) {
                return "服务器地址必须是 https。明文 http 只允许本机回环地址。"
            }
        }
        val rest = url.substringAfter("://", url)
        val hostPort = rest.substringBefore('/').trimEnd('/')
        if (hostPort.isEmpty()) return "请填写服务器地址"
        if ('/' in rest.trimEnd('/')) return "只填域名即可，不要带路径。"

        val isLoopback = hostPort.substringBefore(':').lowercase() in
            setOf("127.0.0.1", "localhost", "10.0.2.2", "[::1]", "::1")
        if (!isLoopback) {
            // 域名至少要有一个点：`https://localhost` 多半是漏写了域
            if (!hostPort.substringBefore(':').contains('.')) {
                return "地址看起来不完整，例如 https://xyt.example.com"
            }
        }
        return null
    }
}
