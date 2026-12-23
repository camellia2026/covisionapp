package cn.edu.sicnu.scnujw.core.wsl.libic

import android.util.Log
import cn.edu.sicnu.scnujw.BuildConfig
import cn.edu.sicnu.scnujw.core.auth.AuthOutcome
import cn.edu.sicnu.scnujw.core.auth.CasSession
import cn.edu.sicnu.scnujw.core.auth.LibicAuthStatusStore
import cn.edu.sicnu.scnujw.core.diag.Diag
import cn.edu.sicnu.scnujw.core.net.SessionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

/**
 * 进入图书馆空间时的静默登录结果。
 *
 * 三种结论分开表达，调用方不需要再从异常 / 登录态里猜：
 *  - [LoggedIn]：已有内存会话，或刚用 `ic-cookie` / CAS 换票拿回来；
 *  - [NeedManual]：只能人工处理（没有 CAS 票据，或 CAS 要求多因子）；
 *  - [Failed]：这次自动尝试失败（网络、CAS 流程中断等），不该弹错，保留手动入口。
 */
sealed class LibicAutoLoginResult {
    /** 已有可用登录态（token 或仅靠 `ic-cookie` 恢复出的账号）。 */
    data class LoggedIn(val user: UserInfo?) : LibicAutoLoginResult()

    /**
     * 需要人工。
     *
     * [url] 非空 = CAS 要求多因子，可以把它交给 WebView（LibicCasScreen 的入口）；
     * 为空 = 没有可用的 CAS 票据，只能走登录页表单或统一认证按钮。
     */
    data class NeedManual(val url: String? = null, val reason: String = "") : LibicAutoLoginResult()

    /** 自动登录失败（网络 / CAS 跳转中断）；页面上不提示，保留「去登录」入口。 */
    data class Failed(
        val message: String,
        /** true = 网络/超时等瞬时时序问题，只代表「这次没走完」，用短退避。 */
        val transient: Boolean = false,
    ) : LibicAutoLoginResult()
}

/**
 * libic 自动登录：进入图书馆空间时先恢复 `ic-cookie`，再尝试用 App 已有的 CAS 会话静默换票。
 *
 * 顺序（API.md §2.2 / SESSION_MODEL §1）：
 *  1. [LibicSession] 已有登录态 → 直接返回 [LibicAutoLoginResult.LoggedIn]；
 *  2. [LibicClient.restoreSessionResult]：复核 `ic-cookie`；没 cookie 时立即返回 NoCookie，不发请求；
 *  3. 仍没有登录态且本地有 CAS 票据（[CasSession.castgc] 或 CookieStore 里未过期的 `CASTGC`）才调用
 *     [LibicClient.casLogin] —— 没有票据时它必然落到 authserver 登录页，多打一轮没有意义；
 *  4. `casLogin` 返回需要多因子时交给调用方决定（首页只保留手动入口，不自动打开 WebView）。
 *
 * **并发合并**：同一时刻只跑一次，所有调用方共享同一个 [Deferred]；任务跑在对象自己的 scope 里，
 * 第一个调用方被取消（离开页面）不会中断它。
 *
 * **失败节流**：CAS 失败 / 要求人工后 60 秒内不重复尝试，避免每次重组、返回页面都打 CAS。
 * 例外是 CookieStore 里已经有 `ic-cookie`（例如 WebView 刚完成多因子并回灌）：这时仍允许
 * [LibicClient.restoreSession] 再试一次，否则刚登录成功也会被节流挡住。
 */
object LibicAutoLogin {
    /** 失败 / 需要人工后的重试间隔：60 秒内不重复打 CAS。 */
    private const val RETRY_BACKOFF_MS = 60_000L

    /** 瞬时失败（网络未就绪/超时）只退避 10 秒，别把一次抖动放大成一整轮不能登录。 */
    private const val TRANSIENT_BACKOFF_MS = 10_000L

    /**
     * 内存会话的「可信窗口」：5 分钟内被服务端确认过就直接复用，不再打 `auth/userInfo`。
     *
     * `ic-cookie` 服务端只活数小时；超过这个窗口就复核一次，避免把已经死掉的会话当成
     * 已登录，进图书馆后先显示正常、紧接着被 300 打回「已过期」。
     */
    private const val VALIDATE_WINDOW_MS = 5 * 60_000L

    private const val NO_CAS_TICKET = "没有可用的统一认证票据"

    /** 只有 CASTGC、没有浏览器指纹：CAS 一定会要求多因子，静默换票没有意义。 */
    private const val NO_CAS_FINGERPRINT = "统一认证凭据不完整（缺少浏览器指纹）"

    /** 合并后的自动登录跑在这里：调用方取消不影响其它订阅者拿到结果。 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** in-flight 状态机用普通锁：持锁期间不挂起，只做「查 / 建」两件事。 */
    private val lock = Any()

    private var inFlight: Deferred<LibicAutoLoginResult>? = null

    /** 一次非成功尝试的快照：结论 + 时间 + 当时的 `ic-cookie`，用于节流。 */
    private class Throttle(
        val result: LibicAutoLoginResult,
        val at: Long,
        val cookie: String?,
        val retryAt: Long,
    )

    @Volatile
    private var throttle: Throttle? = null

    /** 最近一次自动登录结论与时间：只给「登录诊断」读取，不参与业务判断。 */
    @Volatile
    private var lastResult: LibicAutoLoginResult? = null

    @Volatile
    private var lastResultAt: Long = 0L

    fun lastResultForDiagnostics(): Pair<LibicAutoLoginResult, Long>? =
        lastResult?.let { it to lastResultAt }

    /**
     * 确保进入图书馆空间时有一份可用登录态。
     *
     * 不会抛业务异常：网络 / CAS 失败都收敛成 [LibicAutoLoginResult.Failed]；只有协程取消会
     * 继续向外抛（调用方离开页面时不该把取消记成一次登录失败）。
     */
    suspend fun ensureLoggedIn(): LibicAutoLoginResult {
        // 内存里有登录态不代表服务端还认：ic-cookie 数小时就会失效。
        // 只有 5 分钟内被服务端确认过的会话才直接复用；更旧的会话先复核一次。
        val validated = LibicSession.isValidatedWithin(VALIDATE_WINDOW_MS)
        Diag.recordEvent(
            "libic",
            "自动登录入口：loggedIn=${LibicSession.isLoggedIn} " +
                "cookie=${LibicClient.hasSessionCookie()} validated=$validated",
        )
        if (LibicSession.isLoggedIn &&
            LibicClient.hasSessionCookie() &&
            validated
        ) {
            // 手动登录 / 刚恢复成功也算一次成功，清掉上一次失败的节流窗口。
            clearThrottle()
            return LibicAutoLoginResult.LoggedIn(LibicSession.user)
        }

        val job: Deferred<LibicAutoLoginResult>? = synchronized(lock) {
            val running = inFlight
            if (running != null && !running.isCompleted) {
                running
            } else {
                val now = System.currentTimeMillis()
                val recent = throttle
                // 失败 / 要求人工后 60 秒内不重复打 CAS。例外：`ic-cookie` 的值变了
                // （WebView 刚完成多因子并回灌），这时要放行一次 restoreSession 接回会话。
                val throttled = recent != null &&
                    now < recent.retryAt &&
                    sessionCookie() == recent.cookie
                if (throttled) {
                    Diag.recordEvent(
                        "libic",
                        "自动登录：节流命中（${recent!!.result::class.simpleName}，" +
                            "剩余 ${recent.retryAt - now}ms）",
                    )
                    null
                } else {
                    scope.async { attemptAndRecord() }.also { started ->
                        inFlight = started
                        started.invokeOnCompletion {
                            synchronized(lock) { if (inFlight === started) inFlight = null }
                        }
                    }
                }
            }
        }

        if (job != null) return job.await()
        // 节流分支：没有在途任务，直接复用最近一次结论（不联网）。
        return throttle?.result ?: LibicAutoLoginResult.Failed("自动登录暂不可用", transient = true)
    }

    /** 跑一次完整尝试，并把「失败 / 需要人工」记进节流窗口。 */
    private suspend fun attemptAndRecord(): LibicAutoLoginResult {
        val result = try {
            attempt()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // casLogin / restoreSession 之外再兜一层：共享 Deferred 不能让所有等待方都收到异常。
            LibicAutoLoginResult.Failed(e.message ?: e.javaClass.simpleName, transient = true)
        }
        lastResult = result
        lastResultAt = System.currentTimeMillis()
        when (result) {
            is LibicAutoLoginResult.LoggedIn -> clearThrottle()
            // 没有 CAS 票据时根本没联网，下次进入直接重新判断即可，不占用 60 秒节流。
            is LibicAutoLoginResult.NeedManual -> {
                if (result.url == null) {
                    clearThrottle()
                } else {
                    recordUnsuccessful(result)
                }
            }
            is LibicAutoLoginResult.Failed -> recordUnsuccessful(result)
        }
        return result
    }

    private fun recordUnsuccessful(result: LibicAutoLoginResult) {
        // 记下失败时的 cookie：之后只有「cookie 换了」（WebView 回灌）才允许绕过节流。
        val now = System.currentTimeMillis()
        val backoff = when {
            result is LibicAutoLoginResult.Failed && result.transient -> TRANSIENT_BACKOFF_MS
            else -> RETRY_BACKOFF_MS
        }
        throttle = Throttle(result, now, sessionCookie(), now + backoff)
    }

    private fun clearThrottle() {
        throttle = null
    }

    /**
     * 是否保留内存会话。
     *
     * 只有「网络/服务瞬时失败」才允许沿用旧会话；cookie 明确失效（Dead）或本地已无 cookie
     * （NoCookie）时必须清掉，否则会跳过下面的 CAS 换票。
     */
    internal fun keepSessionAfterRestore(
        restored: LibicRestoreResult,
        sessionLoggedIn: Boolean,
        hasCookie: Boolean,
    ): Boolean = restored is LibicRestoreResult.Transient && sessionLoggedIn && hasCookie

    /** 一次真正尝试：恢复 cookie →（有 CAS 票据才）静默换票。 */
    private suspend fun attempt(): LibicAutoLoginResult {
        // 1) 先复用持久化的 ic-cookie；没有 cookie 时 restore 直接返回 NoCookie，不发请求。
        //    结果同时写回登录状态层：cookie 明确失效/网络失败时，卡片才不会一直停在旧结论。
        val restored = LibicClient.restoreSessionResult()
        if (BuildConfig.DEBUG) {
            Log.d(
                "LibicAutoLogin",
                "restore=${restored::class.simpleName} session=${LibicSession.isLoggedIn} " +
                    "cookie=${LibicClient.hasSessionCookie()}",
            )
        }
        when (restored) {
            is LibicRestoreResult.Alive -> {
                Diag.recordEvent("libic", "恢复会话：成功")
                return LibicAutoLoginResult.LoggedIn(restored.user)
            }
            LibicRestoreResult.Dead -> {
                Diag.recordEvent("libic", "恢复会话：已失效")
                // 明确失效：先清内存会话，再报 DEAD（clear 内部会把状态写成 UNKNOWN）。
                // 不能像 Transient 那样保留旧会话，否则下面的早退会跳过 CAS 换票。
                LibicSession.clear()
                LibicAuthStatusStore.record(AuthOutcome.DEAD)
            }
            is LibicRestoreResult.Transient -> {
                // 只记「未完成」，不记异常原文（可能带 URL）
                Diag.recordEvent("libic", "恢复会话：网络/服务异常")
                LibicAuthStatusStore.record(AuthOutcome.TRANSIENT)
                // 只有网络/服务抖动才保留内存会话；cookie 明确失效时不能走这里。
                if (keepSessionAfterRestore(
                        restored,
                        LibicSession.isLoggedIn,
                        LibicClient.hasSessionCookie(),
                    )
                ) {
                    return LibicAutoLoginResult.LoggedIn(LibicSession.user)
                }
            }
            LibicRestoreResult.NoCookie -> {
                Diag.recordEvent("libic", "恢复会话：本地无 ic-cookie")
                LibicSession.clear()
            }
        }

        // 2) 没有 CAS 票据时不打 CAS：一定会落到 authserver 登录页，白费一次跳转。
        //    只有 CASTGC、缺浏览器指纹时同理：CAS 必然回 reAuthCheck，不该让用户白等一轮。
        val hasTicket = hasCasTicket()
        if (!hasTicket) {
            val reason = if (CasSession.fingerprint().isNullOrBlank()) {
                NO_CAS_FINGERPRINT
            } else {
                NO_CAS_TICKET
            }
            Diag.recordEvent("libic", "跳过 CAS：$reason")
            if (BuildConfig.DEBUG) Log.d("LibicAutoLogin", "跳过 CAS：$reason")
            return LibicAutoLoginResult.NeedManual(url = null, reason = reason)
        }

        // 3) 有票据才静默换票；NeedMfa 的地址只回传，首页不会自动打开 WebView。
        val result = LibicClient.casLogin()
        if (BuildConfig.DEBUG) {
            Log.d("LibicAutoLogin", "casLogin=${result::class.simpleName}")
        }
        Diag.recordEvent(
            "libic",
            when (result) {
                is CasLoginResult.LoggedIn -> "CAS 换票：成功"
                is CasLoginResult.NeedMfa -> "CAS 换票：需多因子"
                is CasLoginResult.Failed -> "CAS 换票：失败（${if (result.transient) "瞬时" else "明确"}）"
            },
        )
        return when (result) {
            is CasLoginResult.LoggedIn -> LibicAutoLoginResult.LoggedIn(
                result.user ?: LibicSession.user,
            )
            is CasLoginResult.NeedMfa -> LibicAutoLoginResult.NeedManual(
                url = result.url,
                reason = "统一认证要求多因子验证",
            )
            is CasLoginResult.Failed -> LibicAutoLoginResult.Failed(
                result.message,
                transient = result.transient,
            )
        }
    }

    /**
     * 本地是否还有 CAS 票据。
     *
     * 真源是 [CasSession] 里的 CASTGC；[CasSession.hasTgt] 的 14 天只是本地推算，
     * 推算过期不代表 CAS 侧一定失效，所以这里不拿它提前拒绝——让 [LibicClient.casLogin]
     * 真打一次，失败会落到 NeedMfa / 密码页，由用户处理。
     *
     * 但 `MULTIFACTOR_BROWSER_FINGERPRINT` 必须在：只剩 CASTGC 时 CAS 一定会 302 到
     * `reAuthCheck`，静默换票必然白跑一轮，直接按「需要人工」处理。
     *
     * CookieStore 里可能还留着刚由 WebView 回灌、尚未写回 [CasSession] 的 `CASTGC`，
     * 所以两边都看；但 CookieStore 的记录必须未过期，避免把已过期的 Cookie 当成票据。
     */
    private fun hasCasTicket(): Boolean {
        // 兜底对账：历史数据/外部回灌可能只写了 CookieStore，先补回 CasSession。
        SessionManager.adoptCasFromJar()
        // 指纹只认 CasSession（它与 CookieStore 是同一真源，WebView 回灌会写回这里）。
        val fp = CasSession.fingerprint()
        val cas = CasSession.castgc()
        val now = System.currentTimeMillis()
        val jar = SessionManager.cookieStore.snapshot().any {
            it.name.equals("CASTGC", ignoreCase = true) &&
                it.value.isNotBlank() &&
                it.expiresAt > now
        }
        val ok = !fp.isNullOrBlank() && (!cas.isNullOrBlank() || jar)
        if (BuildConfig.DEBUG) {
            Log.d(
                "LibicAutoLogin",
                "ticket fp=${!fp.isNullOrBlank()} cas=${!cas.isNullOrBlank()} jar=$jar -> $ok",
            )
        }
        Diag.recordEvent(
            "libic",
            "票据检查：fp=${!fp.isNullOrBlank()} cas=${!cas.isNullOrBlank()} jar=$jar " +
                "→ ${if (ok) "可用" else "不可用"}",
        )
        return ok
    }

    /** 当前 `ic-cookie` 的值（没有 / 为空返回 null）。只用来比对是否换了新会话，不参与日志。 */
    private fun sessionCookie(): String? =
        SessionManager.cookieStore.snapshot()
            .filter { it.name == "ic-cookie" && it.value.isNotBlank() }
            .maxByOrNull { it.path.length }
            ?.value
}
