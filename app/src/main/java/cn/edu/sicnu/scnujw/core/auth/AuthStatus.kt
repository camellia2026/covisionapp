package cn.edu.sicnu.scnujw.core.auth

import android.util.Log
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicClient
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicRestoreResult
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeout

/** 统一认证（CAS 票据）的结论。UNKNOWN = 还没有人做过一次明确判断。 */
enum class CasTicketState { UNKNOWN, VALID, NEED_MFA, NEED_PASSWORD, TRANSIENT }

/** 单个下游系统最近一次探测的结论（与 [SessionState] 分开：网络失败不改已确认状态）。 */
enum class AuthOutcome { UNKNOWN, ALIVE, DEAD, NEED_MFA, NEED_PASSWORD, INTERACTIVE, TRANSIENT }

/**
 * CAS 票据元数据 + 结论。
 *
 * - [hasTgt]/[capturedAt]/[assumedExpiresAt] 是本地凭据事实，由 [CasSession] 持有，
 *   [CasTicketStatusStore] 每次读取时同步进来；
 * - [confirmed]/[lastValidatedAt] 是**已确认**的结论（TRANSIENT 不写）；
 * - [lastAttempt]/[lastAttemptAt] 是最近一次尝试，包括网络失败。
 */
data class CasTicketStatus(
    val hasTgt: Boolean,
    val capturedAt: Long,
    val assumedExpiresAt: Long,
    val lastValidatedAt: Long,
    val confirmed: CasTicketState,
    val lastAttemptAt: Long,
    val lastAttempt: CasTicketState,
) {
    /**
     * 纯函数：记录一次 CAS 探测结论。
     *
     * - 乱序结果（[at] 早于 [lastAttemptAt]）原样返回，旧结果不覆盖新结果；
     * - TRANSIENT 只写 [lastAttempt]/[lastAttemptAt]，不动 [confirmed]/[lastValidatedAt]；
     * - 其余结论同时写 confirmed、lastValidatedAt、lastAttempt、lastAttemptAt。
     */
    fun recordAttempt(attempt: CasTicketState, at: Long): CasTicketStatus {
        if (at < lastAttemptAt) return this
        return if (attempt == CasTicketState.TRANSIENT) {
            copy(lastAttempt = attempt, lastAttemptAt = at)
        } else {
            copy(
                confirmed = attempt,
                lastValidatedAt = at,
                lastAttempt = attempt,
                lastAttemptAt = at,
            )
        }
    }
}

/** 单系统状态快照：SessionRegistry 的会话状态 + 最近一次验证/尝试的元数据。 */
data class SystemAuthStatus(
    val system: AuthSystem,
    val state: SessionState = SessionState.UNKNOWN,
    val lastVerifiedAt: Long = 0L,
    val lastAttemptAt: Long = 0L,
    val lastOutcome: AuthOutcome = AuthOutcome.UNKNOWN,
    val lastMintAt: Long = 0L,
)

/** 图书馆空间（独立 ic-cookie 会话，进入时自动用统一认证换票）的登录状态。 */
data class LibicAuthStatus(
    val loggedIn: Boolean,
    val hasSessionCookie: Boolean,
    val lastCheckedAt: Long = 0L,
    val lastOutcome: AuthOutcome = AuthOutcome.UNKNOWN,
)

/** App 侧唯一只读的鉴权状态快照。 */
data class AuthStatusSnapshot(
    val cas: CasTicketStatus,
    val systems: Map<AuthSystem, SystemAuthStatus>,
    val libic: LibicAuthStatus,
)

/**
 * 状态判定纯函数（零 Android 依赖，now/at 显式入参，单测覆盖）。
 */
object AuthStatusPolicy {
    fun casStateOf(result: TicketResult): CasTicketState = when (result) {
        is TicketResult.Ticket -> CasTicketState.VALID
        is TicketResult.NeedMfa -> CasTicketState.NEED_MFA
        is TicketResult.NeedPassword -> CasTicketState.NEED_PASSWORD
        is TicketResult.Transient -> CasTicketState.TRANSIENT
    }

    fun outcomeOf(state: SessionState): AuthOutcome = when (state) {
        SessionState.UNKNOWN -> AuthOutcome.UNKNOWN
        SessionState.ALIVE -> AuthOutcome.ALIVE
        SessionState.DEAD -> AuthOutcome.DEAD
        SessionState.NEED_MFA -> AuthOutcome.NEED_MFA
        SessionState.NEED_PASSWORD -> AuthOutcome.NEED_PASSWORD
        SessionState.INTERACTIVE -> AuthOutcome.INTERACTIVE
    }

    /** 没有记录过期时间（<=0）不当作已过期。 */
    fun isTgtExpired(assumedExpiresAt: Long, now: Long): Boolean =
        assumedExpiresAt > 0 && now > assumedExpiresAt

    /** 剩余毫秒；未记录（<=0）返回 0，已过期返回负数（调用方先判）。 */
    fun remainingMs(assumedExpiresAt: Long, now: Long): Long =
        if (assumedExpiresAt <= 0) 0L else assumedExpiresAt - now

    fun libicStatusOf(
        loggedIn: Boolean,
        hasSessionCookie: Boolean,
        outcome: AuthOutcome,
        at: Long,
    ): LibicAuthStatus = LibicAuthStatus(
        loggedIn = loggedIn,
        hasSessionCookie = hasSessionCookie,
        lastCheckedAt = at,
        lastOutcome = outcome,
    )
}

/**
 * CAS 票据状态存储（进程内存，不落盘）。
 *
 * 唯一写入口是 [record]；票据本身与获取/过期时间仍以 [CasSession] 为真源，
 * 每次 [snapshot] 现读并同步到 [flow]。
 */
object CasTicketStatusStore {
    private val initial = CasTicketStatus(
        hasTgt = false,
        capturedAt = 0L,
        assumedExpiresAt = 0L,
        lastValidatedAt = 0L,
        confirmed = CasTicketState.UNKNOWN,
        lastAttemptAt = 0L,
        lastAttempt = CasTicketState.UNKNOWN,
    )

    private val _flow = MutableStateFlow(initial)
    val flow: StateFlow<CasTicketStatus> = _flow.asStateFlow()

    /** 现读 CasSession 的票据事实并同步到 flow。 */
    fun snapshot(): CasTicketStatus {
        _flow.update { sync(it) }
        return _flow.value
    }

    /** 唯一写入口：把一次 CAS 结果记成结论（内部走 [CasTicketStatus.recordAttempt]）。 */
    fun record(result: TicketResult, at: Long = System.currentTimeMillis()) {
        val attempt = AuthStatusPolicy.casStateOf(result)
        _flow.update { current -> sync(current).recordAttempt(attempt, at) }
    }

    /** CASTGC 发生新捕获时调用（值相同回灌不会走到这里）。 */
    fun onTicketCaptured(at: Long = System.currentTimeMillis()) {
        _flow.update { current ->
            val synced = sync(current)
            // 极端情况下 CasSession 还没来得及写 capturedAt：用调用方给的时间兜底。
            // at<=0（旧版本 blob 缺字段）保持 0，界面显示「获取时间未知」。
            val capturedAt = if (synced.capturedAt == 0L && at > 0L) at else synced.capturedAt
            // 只有「真的换了一张新票」（capturedAt 变化）才作废旧结论：
            // 交互式登录成功只走这里（AuthGuard.verifyAfterLogin 只 markAlive），没有别的 record 点，
            // 若不重置 confirmed/lastValidatedAt，「需重新登录」会在重新登录成功后继续显示。
            // 但 CasSession.load() 在 Activity 重建时也会调用本函数，那时不能把已确认的结论打回未验证。
            val newTicket = capturedAt != current.capturedAt
            synced.copy(
                capturedAt = capturedAt,
                confirmed = if (newTicket) CasTicketState.UNKNOWN else synced.confirmed,
                lastValidatedAt = if (newTicket) 0L else synced.lastValidatedAt,
            )
        }
    }

    fun reset() {
        _flow.value = initial
    }

    /**
     * 有票 = CASTGC 存在，**不按过期时间过滤**：
     * 详情页要区分「有票但预计已过期」和「从未登录」，后者才显示无票。
     */
    private fun sync(current: CasTicketStatus): CasTicketStatus = current.copy(
        hasTgt = !CasSession.castgc().isNullOrBlank(),
        capturedAt = CasSession.capturedAt(),
        assumedExpiresAt = CasSession.assumedExpiresAt(),
    )
}

/**
 * 执行一次 CAS 复检：用 ZF service 换一张**不落地**的 ST，只回答 CAS 层状态。
 *
 * 只调用 [CasTicketClient.requestTicket]（它不会跟随 302 落地），因此不会建立任何业务会话；
 * 不重试同一 URL、不缓存 ST。20s 超时也记一次 TRANSIENT，不把网络问题判成会话失效。
 */
object CasTicketProbe {
    private const val TIMEOUT_MS = 20_000L

    suspend fun check(): TicketResult {
        val result = try {
            withTimeout(TIMEOUT_MS) { CasTicketClient.requestTicket(AuthSystem.ZF) }
        } catch (_: TimeoutCancellationException) {
            TicketResult.Transient("CAS 复检超时（${TIMEOUT_MS / 1000}s）")
        }
        // 调用方被取消时不要在取消后写状态；超时的子协程取消已在上面转成 TRANSIENT。
        currentCoroutineContext().ensureActive()
        CasTicketStatusStore.record(result)
        return result
    }
}

/**
 * 鉴权状态总仓库：把三份内存状态合成为 App 侧唯一快照。
 *
 * 所有网络动作只在用户点按（或详情页首次进入）时发生；没有后台定时铸票。
 */
object AuthStatusRepository {
    private const val TAG = "AuthStatus"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val initial = AuthStatusSnapshot(
        cas = CasTicketStatusStore.snapshot(),
        systems = AuthSystem.entries.associateWith { SessionRegistry.status(it) },
        libic = LibicAuthStatusStore.snapshot(),
    )

    /** 唯一只读快照；订阅者拿到的一直是进程内最新状态。 */
    val snapshot: StateFlow<AuthStatusSnapshot> = combine(
        CasTicketStatusStore.flow,
        SessionRegistry.statusesFlow,
        LibicAuthStatusStore.flow,
    ) { cas, systems, libic ->
        AuthStatusSnapshot(
            cas = cas,
            systems = AuthSystem.entries.associateWith { systems[it] ?: SystemAuthStatus(it) },
            libic = libic,
        )
    }.stateIn(scope, SharingStarted.Eagerly, initial)

    /** 只复检 CAS（不落地、不建业务会话）。 */
    suspend fun refreshCas() {
        CasTicketProbe.check()
    }

    /**
     * 单系统复检：force 只跳过 AuthGuard 的 120s ALIVE 捷径，Mutex/交互守卫/节流仍生效。
     *
     * 状态由 [AuthGuard.ensure] 内部写入，这里不再重复 mark；需要人工验证（MFA/账密/验证中）
     * 与网络暂时失败都静默吞掉，只有取消原样抛出。
     */
    suspend fun refreshSystem(system: AuthSystem) {
        try {
            AuthGuard.ensure(system, force = true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: AuthGuard.InteractiveAuthRequired) {
            // ensure 已把 NEED_MFA / NEED_PASSWORD / INTERACTIVE 写进 SessionRegistry；
            // IN_PROGRESS 表示已有 WebView 在验证，同样不该覆盖。
        } catch (_: AuthGuard.TransientAuthException) {
            // ensure 已写 TRANSIENT（不改已确认状态）。
        } catch (e: Exception) {
            Log.w(TAG, "${system.name} 复检异常（不写状态）: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /** CAS → 三个业务系统（声明顺序）→ libic；任一环节的交互需求都不会弹窗。 */
    suspend fun refreshAll() {
        refreshCas()
        AuthSystem.entries.forEach { refreshSystem(it) }
        refreshLibic()
    }

    /** 复检图书馆独立会话：Alive→ALIVE、无 cookie→UNKNOWN、300/301→DEAD、其余→TRANSIENT。 */
    suspend fun refreshLibic() {
        val outcome = when (val result = LibicClient.restoreSessionResult()) {
            is LibicRestoreResult.Alive -> AuthOutcome.ALIVE
            LibicRestoreResult.NoCookie -> AuthOutcome.UNKNOWN
            LibicRestoreResult.Dead -> AuthOutcome.DEAD
            is LibicRestoreResult.Transient -> AuthOutcome.TRANSIENT
        }
        LibicAuthStatusStore.record(outcome)
    }

    /** 需要交互验证/重新登录时跳转的页面路由（ret 先压详情页，WebView 完成后回得来）。 */
    fun loginRoute(system: AuthSystem, viaMfa: Boolean): String =
        "auth?system=${system.name.lowercase()}&mode=${if (viaMfa) "reauth" else "full"}&ret=auth_status"
}

/**
 * libic 登录态仓库（独立账号，不复用 CAS 登录状态）。
 *
 * 只在登录/退出/用户点按复检时写；loggedIn 与 cookie 事实每次现读
 * [LibicSession] / [LibicClient.hasSessionCookie]，本对象只保存最近结论与时间。
 */
object LibicAuthStatusStore {
    private val initial = LibicAuthStatus(loggedIn = false, hasSessionCookie = false)

    private val _flow = MutableStateFlow(initial)
    val flow: StateFlow<LibicAuthStatus> = _flow.asStateFlow()

    /** 唯一写入口：记录一次登录态结论。 */
    fun record(outcome: AuthOutcome, at: Long = System.currentTimeMillis()) {
        _flow.update {
            AuthStatusPolicy.libicStatusOf(
                loggedIn = LibicSession.isLoggedIn,
                hasSessionCookie = LibicClient.hasSessionCookie(),
                outcome = outcome,
                at = at,
            )
        }
    }

    /** 现读会话事实；最近结论与时间沿用 flow 里的值（不会因为一次读取把结论抹掉）。 */
    fun snapshot(): LibicAuthStatus {
        _flow.update { current ->
            AuthStatusPolicy.libicStatusOf(
                loggedIn = LibicSession.isLoggedIn,
                hasSessionCookie = LibicClient.hasSessionCookie(),
                outcome = current.lastOutcome,
                at = current.lastCheckedAt,
            )
        }
        return _flow.value
    }

    fun reset() {
        _flow.value = initial
    }
}
