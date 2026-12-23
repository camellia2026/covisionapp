package cn.edu.sicnu.scnujw.core.wsl.libic

import android.content.Context
import cn.edu.sicnu.scnujw.core.auth.AuthOutcome
import cn.edu.sicnu.scnujw.core.auth.LibicAuthStatusStore
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 首页图书馆卡 / libic 首页共用的**精简**快照（PAGE_LAYOUTS §3.1、§6.1）。
 *
 * 只回答五件事：能不能坐（空位 / 使用中）、我有没有预约、这份数据什么时候取的、登录态是否还有效、
 * 预约到底读到没有。需要逐条预约（房间、状态、查看 / 取消）的页面读
 * [LibicStatusSnapshot.activeReservation]。
 *
 * - [available] / [used]：全馆实时空位与使用中（免登录公开数据）；本次失败时保留上一次的值，
 *   从未读到时为 null——不拿 0 冒充真实值。
 * - [reservation]：「我的预约」一句话摘要（房间 · 座位 · HH:mm-HH:mm）；未登录 / 没有进行中的预约
 *   时为 null。
 * - [fetchedAt]：最近一次**成功**读取的完成时间（毫秒），用于「更新于 HH:mm」角标；失败时不刷新它。
 * - [loggedIn]：本地是否还持有 libic 登录态（token，或仅靠 ic-cookie 恢复出的账号）。
 * - [expired]：曾登录、但服务端回了 300/301（登录过期，页面应给「重新登录」而不是空态）。
 * - [reservationsLoaded]：预约是否成功读回过——首页据此区分「今天没有预约」和「这次没读到」。
 */
data class LibicHomeSnapshot(
    val available: Int?,
    val used: Int?,
    val reservation: String?,
    val fetchedAt: Long,
    val loggedIn: Boolean,
    val expired: Boolean,
    /** 预约是否成功读回过（区分「真的没有预约」和「这次没读到」）。 */
    val reservationsLoaded: Boolean = false,
)

/**
 * 某个校区的实时余位（`seatMenu` 根节点 + 其下房间叶子的汇总）。
 *
 * 只在服务端确实给了 `remainCount` / `totalCount` 时才生成；缺数据的校区不进列表，
 * 页面据此隐藏该行而不是显示 0（§6.1「不伪造」）。
 */
data class CampusAvailability(
    val campusId: Int,
    val name: String,
    val available: Int,
    val total: Int,
)

/**
 * 完整状态快照：在 [LibicHomeSnapshot] 的字段之外，保留预约列表、校区余位与三组各自独立的错误。
 *
 * 空位是免登录公开数据，预约 / 校区要登录态；一组失败不能把另一组已上屏的数据打回加载态
 * （PAGE_LAYOUTS §6.1）。[loggedIn] / [expired] 是 2026-11 为首页卡新增的登录态结论。
 *
 * 预约窗口是「今天前 30 天 ~ 今天后 30 天」，一次请求同时覆盖 [upcomingReservations]
 * （仍存在的预约）与 [historyReservations]（已结束 / 已签退 / 违约等历史）。
 */
data class LibicStatusSnapshot(
    val available: Int? = null,
    val used: Int? = null,
    /** 最近一次**成功**读取的完成时间戳（毫秒）；失败时保留旧值，不冒充「刚更新过」。 */
    val fetchedAtMs: Long = 0L,
    val reservations: List<MyReservation> = emptyList(),
    /** 预约是否成功拉取过（区分「没有预约」和「没拉到」）。 */
    val reservationsLoaded: Boolean = false,
    val seatError: Throwable? = null,
    val reservationError: Throwable? = null,
    /** 读取时本地是否有 libic 登录态。 */
    val loggedIn: Boolean = false,
    /** 登录态被服务端拒绝（300 未登录 / 301 认证失败），需要重新登录。 */
    val expired: Boolean = false,
    /**
     * 这份快照属于哪个账号（`LibicSession.accNo`，未登录为 null）。
     *
     * 只用于账号隔离：换号 / 退出后旧账号的预约不能继续上屏。它不是凭据，也不参与展示。
     */
    val accountNo: Int? = null,
    /** 按校区聚合的实时余位（`seatMenu`）；未请求 / 失败且无旧值时为空列表。 */
    val campusAvailability: List<CampusAvailability> = emptyList(),
    /** 校区余位是否成功拉取过（区分「正在读」和「真的没有校区数据」）。 */
    val campusesLoaded: Boolean = false,
    /**
     * 最近一次校区余位读取的错误。
     *
     * 失败时页面**只隐藏校区行**，不影响全馆空位与预约；旧列表保留在 [campusAvailability]。
     */
    val campusError: Throwable? = null,
) {
    /** 全馆座位总数（空位 + 使用中）；任一为空时返回 null，不猜。 */
    val total: Int?
        get() = if (available != null && used != null) available + used else null

    /**
     * 仍存在的预约，按开始时间升序。
     *
     * 仓库取「今天前 30 天 ~ 今天后 30 天」，所以这里既包含今天的进行中预约，也包含未来预约；
     * 已结束 / 已签退 / 违约 / 被举报 / 审核失败不占首页（历史见 [historyReservations] 与 `libic/orders`）。
     */
    val upcomingReservations: List<MyReservation>
        get() = reservations
            .filter { (it.resvStatus and ResvStatus.INACTIVE_MASK) == 0 }
            .sortedBy { it.startTime }

    /**
     * 已结束的历史预约（已结束 / 已签退 / 违约 / 被举报 / 审核失败），按开始时间**倒序**。
     *
     * 与 [upcomingReservations] 互斥：首页「最近预约历史」卡只吃这一份，不重复摆进行中的预约。
     * 只按 `resvStatus` 推导，不拿本地时钟猜（服务端状态位才是结论）。
     */
    val historyReservations: List<MyReservation>
        get() = reservations
            .filter { (it.resvStatus and ResvStatus.INACTIVE_MASK) != 0 }
            .sortedByDescending { it.startTime }

    /** 最近一条仍存在的预约（首页「我的预约卡」主行）。 */
    val activeReservation: MyReservation?
        get() = upcomingReservations.firstOrNull()

    /** 首页「我的预约」行的一句话摘要：取 [activeReservation]。 */
    val reservation: String?
        get() = activeReservation?.let(::reservationLine)
}

/**
 * 图书馆最小状态仓库（首页图书馆卡 + libic 首页共用）。
 *
 * 只调用 [LibicClient] 已有的公开方法：
 *  - `resvStatus()`：全馆实时空位（免登录）；
 *  - `myReservations(beginDate, endDate)`：我的预约（需要登录态，服务端按登录态过滤），
 *    窗口为今天前 30 天 ~ 今天后 30 天；
 *  - `seatMenu()`：校区 → 楼层 → 房间树，按校区聚合实时余位（需要登录态，`includeCampus = true` 时读）。
 *
 * **不改 `LibicClient`**。客户端内已有一道全局限流闸门（相邻请求 ≥2.5s）；本仓库再加一道
 * 自己的闸门 [gate]，保证「先空位、后预约 / 校区」这几次读取的起始间隔**不依赖调用方**也 ≥2.5s
 * （PAGE_LAYOUTS §6.1「请求合并 + ≥2.5 秒串行」）。
 *
 * **先上空位、预约后补**：拿到空位后先把公开数据 [publish] 进快照，再做预约 / 校区请求；结果随后
 * 覆盖同一份快照。订阅 [state] 的页面因此先看到座位数，再看到预约（最多晚一个限流周期）。
 * 校区余位失败**只隐藏校区行**（[LibicStatusSnapshot.campusError]），不影响全馆空位与预约。
 *
 * **in-flight 合并**：同一时刻只跑一次读取；并发的调用方共享同一个 `Deferred`，一起等结果。
 * 读取跑在仓库自己的 scope 里，第一个调用方被取消不会中断它，结果仍会写回快照。
 * 若在途读取覆盖不到调用方的需求（例如首页只要空位、libic 首页要预约 / 校区），等它结束后再补一次；
 * 最多 [MAX_LOAD_ATTEMPTS] 轮，不会空转。`force = true`（下拉刷新）绕过新鲜窗口。
 *
 * **账号隔离**：快照带 [LibicStatusSnapshot.accountNo]。换号后旧账号的预约 / 校区余位不会上屏，
 * 退出登录后下一次读取会把两者清空；[clear] 额外递增代次，**在途读取**的结果会被丢弃。
 * 页面不强制调用 [clear] 也不会串号——[load] 发现登录态 / 账号与快照不一致时会重新读取。
 */
object LibicStatusRepository {
    /** 仓库自己的串行闸门：与 `LibicClient.MIN_INTERVAL_MS` 对齐。 */
    private val gate = LibicRateGate(MIN_GAP_MS)

    /** 账号代次：每次 [clear] 递增；在途读取据此丢弃旧账号结果。 */
    private val generation = AtomicInteger(0)

    /** in-flight 状态机用普通锁：持锁期间不挂起，只做「查 / 建 / 清」三件事。 */
    private val lock = Any()

    /** 登录态恢复的节流：失败后 60 秒内不重复打 userInfo。 */
    private val restoreLock = Any()
    @Volatile
    private var lastRestoreAttemptAt = 0L

    /** 合并后的读取跑在这里：调用方取消不影响其它订阅者拿到结果。 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private class InFlight(val job: Deferred<LibicStatusSnapshot>)

    private var inFlight: InFlight? = null

    private val _state = MutableStateFlow<LibicStatusSnapshot?>(null)

    /** 页面订阅的当前快照；null = 还没读过。先上旧值，再等 [load] 更新。 */
    val state: StateFlow<LibicStatusSnapshot?> = _state.asStateFlow()

    @Volatile
    var snapshot: LibicStatusSnapshot? = null
        private set

    /** 当前内存快照（可为 null = 还没读过）。页面先上这个，再在后台 [load]。 */
    fun cached(): LibicStatusSnapshot? = snapshot

    /** [cached] 的精简视图：首页 / 图书馆页「旧值先上」用。 */
    fun cachedHome(): LibicHomeSnapshot? = snapshot?.toHome()

    /** 退出登录 / 换号时清空，避免跨账号复用预约；在途读取的结果也会被丢弃。 */
    fun clear() {
        generation.incrementAndGet()
        publish(null)
    }

    /**
     * 首页图书馆卡与 libic 首页的统一入口。
     *
     * @param force 忽略新鲜窗口强制联网（下拉刷新、角标点按）。
     *
     * [ctx] 与其它共享仓库保持同一调用签名（页面直接传 `LocalContext`）；本仓库当前只读
     * 进程内会话与网络、不落盘，因此不消费它——将来加按账号落盘缓存时从这里接。
     */
    @Suppress("UNUSED_PARAMETER")
    suspend fun load(ctx: Context, force: Boolean = false): LibicHomeSnapshot =
        load(force = force, includeReservations = true).toHome()

    /**
     * 读取空位 + 我的预约（+ 可选的校区余位）。
     *
     * @param force 忽略新鲜窗口强制联网（下拉刷新、角标点按）。
     * @param includeReservations 首页在未登录时传 false，只取公开空位；
     *   默认 true，但未登录时内部仍会跳过预约请求。
     * @param includeCampus 图书馆页传 true，额外用 `seatMenu` 聚合校区余位；
     *   首页图书馆卡保持 false（不需要校区行、也不多打一个接口）。
     */
    suspend fun load(
        force: Boolean = false,
        includeReservations: Boolean = true,
        includeCampus: Boolean = false,
    ): LibicStatusSnapshot {
        // 冷启动后 token 只在内存里，真正的凭据是持久化的 ic-cookie。首页图书馆卡
        // 先于图书馆页加载，所以恢复动作必须放在仓库入口，不能只靠 LibicHomeScreen。
        restoreSessionIfNeeded()

        var attempt = 0
        while (true) {
            attempt++
            val generationAtStart = generation.get()
            val account = LibicSession.accNo
            val loggedIn = LibicSession.isLoggedIn
            val cached = snapshot
            // 快照必须同时覆盖：账号 / 登录态 / 新鲜度 / 预约与校区数据量，否则重读。
            if (!force && cached != null &&
                cached.accountNo == account &&
                cached.loggedIn == loggedIn &&
                cached.isFreshAt(System.currentTimeMillis()) &&
                cached.satisfies(includeReservations, includeCampus)
            ) {
                return cached
            }

            val job = joinOrStart(includeReservations, includeCampus)
            val result = job.await()

            // 退出 / 换号发生在读取途中：这份结果属于上一个账号，重读一次。
            if (generation.get() != generationAtStart) {
                if (attempt >= MAX_LOAD_ATTEMPTS) return result
                continue
            }
            // 在途读取只覆盖了空位 / 预约，而调用方还要校区：补一轮（命中后直接返回）。
            if (force || result.satisfies(includeReservations, includeCampus)) return result
            if (attempt >= MAX_LOAD_ATTEMPTS) return result
        }
    }

    /** 下拉刷新 / 角标点按：等价于 `load(force = true)`。 */
    suspend fun refresh(
        includeReservations: Boolean = true,
        includeCampus: Boolean = false,
    ): LibicStatusSnapshot =
        load(force = true, includeReservations = includeReservations, includeCampus = includeCampus)

    /**
     * 加入正在跑的读取，或起一个。**持锁期间不挂起**（只创建协程 + 登记完成回调）。
     *
     * 已完成的 job 不再复用（等待方被唤醒与完成回调之间有一瞬的先后差），否则补读会原地拿到
     * 上一轮结果、空转。合并粒度可能覆盖不到调用方的需求（只要空位的读取救了要预约的调用方），
     * 这种情况由 [load] 的循环补一轮，不在锁里等待。
     */
    private fun joinOrStart(
        includeReservations: Boolean,
        includeCampus: Boolean,
    ): Deferred<LibicStatusSnapshot> {
        synchronized(lock) {
            val current = inFlight
            if (current != null && !current.job.isCompleted) return current.job
            inFlight = null
            val job = scope.async { loadOnce(includeReservations, includeCampus) }
            inFlight = InFlight(job)
            job.invokeOnCompletion {
                synchronized(lock) { if (inFlight?.job === job) inFlight = null }
            }
            return job
        }
    }

    /** 一次真正的读取：空位 → 先上屏 → 预约 → 校区余位 → 覆盖。 */
    private suspend fun loadOnce(
        includeReservations: Boolean,
        includeCampus: Boolean,
    ): LibicStatusSnapshot {
        val generationAtStart = generation.get()
        val accountAtStart = LibicSession.accNo
        val raw = snapshot
        // 只沿用同一账号的旧值；换号 / 退出后旧账号的预约不能留在内存里。
        val previous = raw?.takeIf { it.accountNo == accountAtStart }
        val loggedInAtStart = LibicSession.isLoggedIn

        val seatResult = runCatchingCancellable {
            gate.awaitSlot()
            LibicClient.resvStatus()
        }
        val seat = seatResult.getOrNull()
        val seatError = seatResult.exceptionOrNull()
        // 失败时保留上一次的值（旧值先上；错误通过 *Error 让页面画行内提示）
        val available = seat?.available ?: previous?.available ?: raw?.available
        val used = seat?.used ?: previous?.used ?: raw?.used
        val seatAt = System.currentTimeMillis()

        // 预约 / 校区余位都还要登录态，也都要再等限流周期。
        val readReservations = includeReservations && loggedInAtStart
        val readCampus = includeCampus && loggedInAtStart

        // 先上空位：预约 / 校区请求还要再等一个限流周期，先把公开数据写进快照，
        // 首页 / 图书馆页在后续数据回来前就能读到座位数；后续结果随后覆盖同一份快照。
        // 期间若有人 clear()（退出 / 换号），直接放弃本次结果，不回写旧账号数据。
        if (readReservations || readCampus) {
            if (!stillSameAccount(generationAtStart, accountAtStart)) return LibicStatusSnapshot()
            publish(
                LibicStatusSnapshot(
                    available = available,
                    used = used,
                    fetchedAtMs = if (seat != null) seatAt else raw?.fetchedAtMs ?: 0L,
                    reservations = previous?.reservations.orEmpty(),
                    reservationsLoaded = previous?.reservationsLoaded == true,
                    seatError = seatError,
                    reservationError = null,
                    loggedIn = true,
                    expired = previous?.expired == true,
                    accountNo = accountAtStart,
                    campusAvailability = previous?.campusAvailability.orEmpty(),
                    campusesLoaded = previous?.campusesLoaded == true,
                    campusError = previous?.campusError,
                )
            )
        }

        val reservationResult =
            if (readReservations && stillSameAccount(generationAtStart, accountAtStart)) {
                runCatchingCancellable {
                    gate.awaitSlot()
                    loadReservations()
                }
            } else {
                null
            }
        val loadedReservations = reservationResult?.getOrNull()
        val reservationError = reservationResult?.exceptionOrNull()

        // 校区余位是第三个请求：失败只影响校区行（页面隐藏），不动全馆空位与预约。
        // 预约请求若刚把会话判成 300，这里不再多发一次必然失败的 seatMenu。
        val campusResult =
            if (readCampus && LibicSession.isLoggedIn &&
                stillSameAccount(generationAtStart, accountAtStart)
            ) {
                runCatchingCancellable {
                    gate.awaitSlot()
                    aggregateCampusAvailability(LibicClient.seatMenu())
                }
            } else {
                null
            }
        val loadedCampus = campusResult?.getOrNull()
        val campusFailure = campusResult?.exceptionOrNull()

        // 300 / 301 才是「过期」；网络失败只是这次没读到，不逼用户重登。
        val expired = when {
            !loggedInAtStart -> false
            reservationError is LibicException && reservationError.needReauth -> true
            campusFailure is LibicException && campusFailure.needReauth -> true
            reservationResult != null || campusResult != null -> false
            else -> previous?.expired == true
        }
        // 读取途中 300 会由客户端清掉 LibicSession：此时登录态已失效，预约不能继续上屏。
        val loggedInNow = LibicSession.isLoggedIn

        val next = LibicStatusSnapshot(
            available = available,
            used = used,
            // 数据都没读到时保留旧时间戳：角标显示「更新于 HH:mm」，而不是把失败写成刚更新。
            fetchedAtMs = if (seat != null || loadedReservations != null || loadedCampus != null) {
                System.currentTimeMillis()
            } else {
                raw?.fetchedAtMs ?: 0L
            },
            // 未登录不展示任何预约：宁可空，也不把上一个账号的预约留在首页。
            reservations = when {
                !loggedInNow -> emptyList()
                loadedReservations != null -> loadedReservations
                else -> previous?.reservations.orEmpty()
            },
            // 这一次没发预约请求（未登录 / 只要空位）时保留上一次的结论，别把「读过」抹成「没读」。
            reservationsLoaded = loggedInNow && when {
                reservationResult == null -> previous?.reservationsLoaded == true
                loadedReservations != null -> true
                else -> false
            },
            seatError = seatError,
            reservationError = reservationError,
            loggedIn = loggedInNow,
            expired = expired,
            accountNo = if (loggedInNow) accountAtStart else LibicSession.accNo,
            // 校区余位同样按账号隔离；失败保留旧列表，只记错误让页面隐藏该行。
            campusAvailability = when {
                !loggedInNow -> emptyList()
                loadedCampus != null -> loadedCampus
                else -> previous?.campusAvailability.orEmpty()
            },
            campusesLoaded = loggedInNow && when {
                campusResult == null -> previous?.campusesLoaded == true
                loadedCampus != null -> true
                else -> previous?.campusesLoaded == true
            },
            campusError = when {
                !loggedInNow -> null
                campusResult == null -> previous?.campusError
                else -> campusFailure
            },
        )
        // 退出 / 换号发生在读取途中：本次结果已属于上一个账号，丢弃（连公开座位数也不写，
        // 让页面按新账号重新加载，而不是短暂显示旧值）。
        if (!stillSameAccount(generationAtStart, accountAtStart)) return LibicStatusSnapshot()
        publish(next)
        return next
    }

    /**
     * 仍在同一个账号下：代次未变（没 clear），且账号没被换成另一个。
     * `accNo` 变 null = 会话被服务端清掉（不是换号），照常写回——页面需要 `expired`
     * 才能给「重新登录」。
     */
    private fun stillSameAccount(generationAtStart: Int, accountAtStart: Int?): Boolean {
        if (generation.get() != generationAtStart) return false
        val now = LibicSession.accNo
        return now == null || now == accountAtStart
    }

    private fun publish(value: LibicStatusSnapshot?) {
        snapshot = value
        _state.value = value
    }

    /**
     * 用持久化的 `ic-cookie` 恢复 libic 登录态。
     *
     * 只在「没有内存 token + 本地确实有 ic-cookie」时尝试；成功后 [LibicSession.isLoggedIn]
     * 为真，后续空位 / 预约请求会带上登录态。失败（网络 / cookie 过期）不阻塞公开空位，
     * 60 秒内不重复尝试，避免每次进首页都多打一次 userInfo。
     */
    private suspend fun restoreSessionIfNeeded() {
        if (LibicSession.isLoggedIn) return
        if (!LibicClient.hasSessionCookie()) return
        val now = System.currentTimeMillis()
        synchronized(restoreLock) {
            if (now - lastRestoreAttemptAt < RESTORE_RETRY_MS) return
        }
        // 与图书馆首页的自动登录同口径：恢复结果要回写状态层，
        // 否则后台把 cookie 跑失效后，登录状态卡可能一直停在旧的 ALIVE。
        val result = runCatchingCancellable { LibicClient.restoreSessionResult() }.getOrNull()
        // 只在请求结束后记时间：先写时间会让一次会话取消/瞬时失败占掉 60 秒额度。
        synchronized(restoreLock) {
            lastRestoreAttemptAt = if (result is LibicRestoreResult.Transient) {
                // 瞬时失败用 10 秒退避（等价于「10 秒前刚试过」）
                System.currentTimeMillis() - RESTORE_RETRY_MS + 10_000L
            } else {
                System.currentTimeMillis()
            }
        }
        when (result) {
            is LibicRestoreResult.Alive -> Unit
            LibicRestoreResult.Dead -> LibicAuthStatusStore.record(AuthOutcome.DEAD)
            is LibicRestoreResult.Transient -> LibicAuthStatusStore.record(AuthOutcome.TRANSIENT)
            LibicRestoreResult.NoCookie, null -> Unit
        }
    }

    /**
     * 我的预约窗口取「今天前 30 天 ~ 今天后 30 天」。
     *
     * 一次请求同时覆盖首页要的两端：最近一条 / 仍存在的预约（含未来）与已结束的历史。
     * `myReservations` 默认不传 `needStatus/unneedStatus`（传了会把结束/违约记录滤掉），
     * 所以同一个窗口里能读到历史；更早的记录仍在 `libic/orders` 里按范围查。
     */
    private suspend fun loadReservations(): List<MyReservation> {
        val (beginDate, endDate) = reservationWindow(LocalDate.now())
        return LibicClient.myReservations(beginDate = beginDate, endDate = endDate)
    }
}

/**
 * 预约窗口：今天前 30 天 ~ 今天后 30 天（PAGE_LAYOUTS §6.1 / UI_DESIGN §3.22）。
 *
 * 一次请求同时覆盖仍存在的预约与已结束的历史；返回 `beginDate to endDate` 两个
 * `yyyy-MM-dd` 字符串，直接喂给 [LibicClient.myReservations]。纯函数、无网络与副作用，
 * 单测见 `LibicStatusRepositoryTest`。
 */
internal fun reservationWindow(today: LocalDate): Pair<String, String> =
    today.minusDays(RESERVATION_WINDOW_DAYS).toString() to
        today.plusDays(RESERVATION_WINDOW_DAYS).toString()

/**
 * 把 `seatMenu` 的三层树（校区 → 楼层 → 房间）聚合成每个校区一行余位。
 *
 * 规则（不猜数据）：
 *  - 每个根节点 = 一个校区；余位按**房间叶子**的 `remainCount` / `totalCount` 求和
 *    （楼层/校区节点是子树汇总，不重复相加）；
 *  - 叶子一个都没有这两个字段时，退回根节点自己的值；
 *  - `remain` 或 `total` 仍缺、或 `total <= 0` 的校区直接跳过——页面据此隐藏该行，不用 0 冒充。
 *
 * 纯函数，无网络与副作用，单测见 `LibicStatusRepositoryTest`。
 */
internal fun aggregateCampusAvailability(nodes: List<MenuNode>): List<CampusAvailability> =
    nodes.mapNotNull { root ->
        val leaves = root.seatLeaves()
        val summedRemain = leaves.mapNotNull { it.remainCount }.takeIf { it.isNotEmpty() }?.sum()
        val summedTotal = leaves.mapNotNull { it.totalCount }.takeIf { it.isNotEmpty() }?.sum()
        val remain = summedRemain ?: root.remainCount
        val total = summedTotal ?: root.totalCount
        if (remain == null || total == null || total <= 0) return@mapNotNull null
        CampusAvailability(
            campusId = root.id,
            name = root.name.trim().ifBlank { "校区 ${root.id}" },
            available = remain,
            total = total,
        )
    }

/** 递归到房间叶子；节点自身没有子节点时就是叶子。 */
private fun MenuNode.seatLeaves(): List<MenuNode> =
    if (children.isEmpty()) listOf(this) else children.flatMap { it.seatLeaves() }

/** 与 `LibicClient.MIN_INTERVAL_MS` 对齐：两次读取的起始间隔下限。 */
private const val MIN_GAP_MS = 2_500L

/** 预约窗口天数：今天前后各 30 天，一次请求覆盖「最近预约」与「历史预约」（§6.1）。 */
private const val RESERVATION_WINDOW_DAYS = 30L

/** 登录态恢复失败后的重试间隔：避免每次进首页都多打一次 userInfo。 */
private const val RESTORE_RETRY_MS = 60_000L

/** 一次 [LibicStatusRepository.load] 最多补读几轮（防止登录态 / 账号反复变化时空转）。 */
private const val MAX_LOAD_ATTEMPTS = 3

/** 窗口内的快照可直接复用（按**成功**完成时间算，避免慢请求让窗口永远失效）。 */
internal fun LibicStatusSnapshot.isFreshAt(now: Long): Boolean =
    fetchedAtMs > 0L && now - fetchedAtMs in 0L..MIN_GAP_MS

/**
 * 与 [runCatching] 同语义，但**不吞协程取消**：页面离开 / 下拉刷新被取消时，
 * 不能把 CancellationException 记成一次网络失败，更不能继续发第二个请求。
 */
private inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }

/** 快照是否已覆盖本次调用需要的预约数据：未登录 / 已加载 / 已确认过期都不必再请求。 */
private val LibicStatusSnapshot.reservationsSatisfied: Boolean
    get() = !loggedIn || reservationsLoaded || expired

/**
 * 校区余位是否已覆盖：未登录（`seatMenu` 要登录态）/ 已加载 / 已失败（失败不空转，
 * 等 force 刷新再试）都算够用。
 */
private val LibicStatusSnapshot.campusSatisfied: Boolean
    get() = !loggedIn || campusesLoaded || campusError != null

/** 这次调用是否还需要去读预约 / 校区。 */
internal fun LibicStatusSnapshot.satisfies(
    includeReservations: Boolean,
    includeCampus: Boolean = false,
): Boolean =
    (!includeReservations || reservationsSatisfied) && (!includeCampus || campusSatisfied)

internal fun LibicStatusSnapshot.toHome(): LibicHomeSnapshot = LibicHomeSnapshot(
    available = available,
    used = used,
    reservation = reservation,
    fetchedAt = fetchedAtMs,
    loggedIn = loggedIn,
    expired = expired,
    reservationsLoaded = reservationsLoaded,
)

/** 摘要一行：`房间 · 座位 · HH:mm-HH:mm`；缺哪段就少哪段，全缺返回 null。 */
private fun reservationLine(r: MyReservation): String? {
    val place = listOf(r.roomName, r.deviceName)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString(" · ")
    val start = clockOf(r.startTime)
    val end = clockOf(r.endTime)
    val window = when {
        start != null && end != null -> "$start-$end"
        start != null -> start
        else -> null
    }
    return when {
        place.isNotEmpty() && window != null -> "$place · $window"
        place.isNotEmpty() -> place
        window != null -> window
        else -> null
    }
}

/**
 * `2026-11-07 14:00:00` → `14:00`；只认 `HH:mm` 前缀（其它格式原样不猜）。
 * 只用于首页摘要，不承担解析职责——详情页仍展示模型里的完整时间。
 */
private fun clockOf(raw: String): String? {
    val time = raw.trim().substringAfter(' ', raw.trim())
    return if (time.length >= 5 &&
        time[0].isDigit() && time[1].isDigit() && time[2] == ':' &&
        time[3].isDigit() && time[4].isDigit()
    ) {
        time.substring(0, 5)
    } else {
        null
    }
}
