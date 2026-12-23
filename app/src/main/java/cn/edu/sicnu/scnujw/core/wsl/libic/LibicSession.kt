package cn.edu.sicnu.scnujw.core.wsl.libic

/**
 * libic 登录态，**只放内存**，进程结束即失效。
 *
 * 凭据模型（`API.md` §2.2，2026-11-06 三点回归实测）：
 *  - 真正必需的凭据是 CookieJar 里的 `ic-cookie`（HttpOnly、会话级）；只带 `token` 头回 `300`，
 *    只带 cookie 回 `code=0`；
 *  - 所以这里只保存 token 与账号摘要，`ic-cookie` 由
 *    [cn.edu.sicnu.scnujw.core.net.SessionManager] 的 CookieStore 持有（登录与后续请求共用同一个
 *    OkHttp client，cookie 自动带上）；
 *  - 冷启动后 token 丢失、Cookie 可能还在，[LibicClient.restoreSession] 会用 cookie 调
 *    `/auth/userInfo` 把账号（以及响应里的 token）取回来。
 *
 * [user] 含 [敏感] 字段（姓名、学号、手机号等）：只在本机内存里使用，**不写日志、不落盘**
 * （SCHEMA §3）。
 */
object LibicSession {
    @Volatile
    var token: String? = null
        private set

    @Volatile
    var user: UserInfo? = null
        private set

    /**
     * 最近一次**服务端确认**登录态的时间（登录成功或 `/auth/userInfo` 恢复成功）。
     *
     * `ic-cookie` 服务端只活数小时，内存里的 token/user 不代表服务端还认；自动登录用这个
     * 时间决定要不要先复核一次，避免进图书馆先显示已登录、随后被 300 打回「已过期」。
     */
    @Volatile
    private var lastValidatedAt: Long = 0L

    /** 是否在 [windowMs] 内被服务端确认过；窗口内直接复用，省一次 userInfo。 */
    fun isValidatedWithin(windowMs: Long): Boolean {
        if (!isLoggedIn || lastValidatedAt <= 0L) return false
        return System.currentTimeMillis() - lastValidatedAt < windowMs
    }

    /** 有 token，或已取回账号资料（后者代表「只靠 ic-cookie」的登录态）就算已登录。 */
    val isLoggedIn: Boolean
        get() = !token.isNullOrBlank() || user != null

    /**
     * [敏感] 当前登录名。
     *
     * 只用于把 `/reserve.resvInfo` / `/reserve/record` 里的 `logonName` 与本人比对出
     * [ResvInfo.isMine]——服务端会把**别人**的登录名一起返回，姓名本身不进入模型。
     */
    val logonName: String?
        get() = user?.logonName?.takeIf { it.isNotBlank() }

    /** 写预约时 `appAccNo` / `resvMember` 要的账号数字 id。 */
    val accNo: Int?
        get() = user?.accNo

    /** 登录成功或从 Cookie 恢复后调用；[token] 允许为空（仅 cookie 的会话）。 */
    fun onLogin(token: String?, user: UserInfo) {
        this.token = token?.takeIf { it.isNotBlank() }
        this.user = user
        lastValidatedAt = System.currentTimeMillis()
        // 统一登录状态层（AuthStatus.kt）：登录态只在这里落一次结论。
        cn.edu.sicnu.scnujw.core.auth.LibicAuthStatusStore.record(
            cn.edu.sicnu.scnujw.core.auth.AuthOutcome.ALIVE
        )
    }

    fun clear() {
        token = null
        user = null
        lastValidatedAt = 0L
        // 服务端 300 / 用户登出都走这里；具体是「过期」还是「主动退出」由调用方再报 DEAD/UNKNOWN。
        cn.edu.sicnu.scnujw.core.auth.LibicAuthStatusStore.record(
            cn.edu.sicnu.scnujw.core.auth.AuthOutcome.UNKNOWN
        )
    }
}
