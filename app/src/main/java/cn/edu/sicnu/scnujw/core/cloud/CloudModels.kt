package cn.edu.sicnu.scnujw.core.cloud

/**
 * 自建后端（camelliadreamaccount / 服务器 2.0.0）的数据模型。
 *
 * 只收 AFP 真正会用到的字段。服务端返回的 `PublicUser` 有 20 个字段，
 * 这里保留其中与「登录态展示 + 账号绑定」相关的那些 —— 其余字段 AFP 界面上没有位置，
 * 收进来只会变成一份没人读的镜像。
 *
 * 与教务会话的关系：**完全独立**。`CloudSession` 是 Dreamcamellia 账号，
 * `cn.edu.sicnu.scnujw.core.auth.AuthSessionManager` 是学校 CAS 会话；
 * 两者互不影响，退出一个不会动另一个。
 */

/** 服务端 `PublicUser` 的 AFP 侧投影。 */
data class CloudUser(
    val id: String,
    val username: String,
    val displayName: String,
    val role: String,
    /** 服务端要求下次登录改密时为 true。AFP 目前只展示，不强制。 */
    val mustChangePassword: Boolean = false,
    val studentNo: String? = null,
    val realName: String? = null,
    val college: String? = null,
    val major: String? = null,
    val grade: String? = null,
    val className: String? = null,
    /** 是否用学工票据核验过学籍。未核验的账号不能凭邮箱找回密码。 */
    val identityVerified: Boolean = false,
    val emailVerified: Boolean = false,
    val email: String? = null,
    /** 教务账号关联时刻（ISO，2.2.13）；未关联为 null。界面据此显示「已关联 · 日期」 */
    val linkedAt: String? = null,
) {
    /** 界面上显示哪个名字：核验过的真名优先，其次显示名，最后用户名。 */
    val label: String
        get() = realName?.takeIf { it.isNotBlank() }
            ?: displayName.takeIf { it.isNotBlank() }
            ?: username
}

/**
 * 本机保存的后端登录态。
 *
 * [token] 单独用 `SecureStore`（AndroidKeyStore AES/GCM）加密；
 * 其余字段明文落 `SharedPreferences` —— 它们不是凭据，丢了只是要重新登录一次。
 */
data class CloudSession(
    /** 服务器地址，规范化后（无尾斜杠）。 */
    val baseUrl: String,
    val token: String,
    val user: CloudUser,
) {
    val loggedIn: Boolean get() = baseUrl.isNotBlank() && token.isNotBlank()
}

/**
 * 同步里的一条记录。与服务端 `records` 表一一对应。
 *
 * [updatedAt] 是 **ISO 字符串**：服务端按字符串比较做 LWW，
 * 传毫秒数或本地化格式会让「谁更新」永远判错。
 */
data class CloudRecord(
    val kind: String,
    val id: String,
    val payloadJson: String,
    val updatedAt: String,
    val deletedAt: String? = null,
) {
    val deleted: Boolean get() = !deletedAt.isNullOrBlank()
}

/** 一次 pull 的结果。 */
data class CloudPull(
    val records: List<CloudRecord>,
    val rev: Long,
    val hasMore: Boolean,
)

/** 一次 push 的结果。[rejected] 是服务端认为「它那份更新」而退回的副本。 */
data class CloudPush(
    val applied: Int,
    val rejected: List<CloudRecord>,
    val rev: Long,
)

/**
 * 后端调用失败的分类。
 *
 * 界面据此决定说什么话：
 *  - [Unauthorized]：token 过期或没登录 → 回登录页；
 *  - [Offline]：连不上 → 提示稍后再试，**不清登录态**；
 *  - [Server]：服务端拒绝了请求 → 把它的原话给用户看；
 *  - [Format]：响应不是预期的 JSON。
 */
sealed class CloudException(message: String) : Exception(message) {
    class Unauthorized(message: String = "登录状态已失效，请重新登录") : CloudException(message)
    class Offline(message: String) : CloudException(message)
    class Server(val code: Int, message: String) : CloudException(message)
    class Format(message: String) : CloudException(message)
    /** 地址 / 用户名 / 密码这类输入问题，调用前就该拦住。 */
    class Input(message: String) : CloudException(message)
}
