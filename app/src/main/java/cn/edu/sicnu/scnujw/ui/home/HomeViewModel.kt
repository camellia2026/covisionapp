package cn.edu.sicnu.scnujw.ui.home

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.edu.sicnu.scnujw.core.auth.AuthFeatureFlags
import cn.edu.sicnu.scnujw.core.auth.LocalAdminMode
import cn.edu.sicnu.scnujw.core.jw.ScoreCache
import cn.edu.sicnu.scnujw.core.jwcxk.CourseSession
import cn.edu.sicnu.scnujw.core.jwcxk.CourseTableApi
import cn.edu.sicnu.scnujw.core.jwcxk.JwcxkClient
import cn.edu.sicnu.scnujw.core.jwcxk.ParsedSchedule
import cn.edu.sicnu.scnujw.core.jwcxk.ScheduleParser
import cn.edu.sicnu.scnujw.core.jwcxk.TeachingWeek
import cn.edu.sicnu.scnujw.core.net.ScheduleCache
import cn.edu.sicnu.scnujw.core.schedule.LocalCourses
import cn.edu.sicnu.scnujw.ui.common.staleNotice
import cn.edu.sicnu.scnujw.ui.widget.WidgetRefresh
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/**
 * 首页卡片状态机（PAGE_LAYOUTS §8.1）。
 *
 * 每张卡各自持有一份，一张卡失败不推翻其他卡；[Error] 保留上一次的 [Data]，
 * 旧值继续上屏，只在卡内做行内提示。
 *
 * 放在 `ui/home` 内是刻意的局部实现：`ui/common` 目前没有这份类型，
 * 首页工作流不改共享文件（若后续提升到 `ui/common`，这里直接换导入即可）。
 */
sealed interface CardState<out T> {
    data object Loading : CardState<Nothing>
    data class Data<T>(val value: T, val fetchedAt: Long, val stale: Boolean) : CardState<T>
    data object LoggedOut : CardState<Nothing>
    data object NotBound : CardState<Nothing>
    data class Error<T>(val message: String, val previous: Data<T>?) : CardState<T>
}

/**
 * 首页「今日课程」卡的状态机（PAGE_LAYOUTS §3.1–§3.2、UI_DESIGN §3.23）。
 *
 * 2.1.0 起首页只保留问候 + 今日课程 + 课表：待办、图书馆通知、常用功能、快捷卡偏好全部搬走
 * （前两者进「我的 → 学校服务」，后两者进「全部功能」与「我的 → 生活服务」），这里只管今日课程。
 *
 * 约束：
 *  - 缓存先上屏，后台刷新；失败保留旧值（[CardState.Error.previous]）；
 *  - 每个数据源一个 request id（*Gen），晚回来的旧请求不能覆盖新结果；
 *  - 按自然日刷新（当天命中磁盘快照就不再联网）。
 */
class HomeViewModel : ViewModel() {

    /* ─────────────────────────── 今日课程 ─────────────────────────── */

    var scheduleState by mutableStateOf<CardState<HomeSchedule>>(CardState.Loading)
        private set

    /** 已有旧值时的刷新失败提示（卡内行内提示，不清空课表）。 */
    var scheduleNotice by mutableStateOf<String?>(null)
        private set

    var scheduleRefreshing by mutableStateOf(false)
        private set

    /** 下拉刷新指示器：只在用户主动下拉的那一轮显示，首屏加载用骨架屏。 */
    var pullRefreshing by mutableStateOf(false)
        private set

    /** 任一数据源在刷新：下拉刷新指示器与刷新条用同一结论。 */
    val refreshing: Boolean
        get() = pullRefreshing

    /* ─────────────────────────── 请求代号 ─────────────────────────── */

    private var started = false
    /** 上次见到的登录态；`null` = 还没见过，第一次调用一定重置 */
    private var startedLoggedIn: Boolean? = null
    private var scheduleJob: Job? = null

    private var scheduleGen = 0

    /* ─────────────────────────── 生命周期入口 ─────────────────────────── */

    /** 首次进入首页：只加载今日课程（课表正文由首页的 SchedulePane 自己拉）。 */
    fun load(ctx: Context) {
        if (started) return
        started = true
        loadSchedule(ctx)
    }

    /**
     * 登录态变了，本页要允许重新加载一次（2.2.13 打磨）。
     *
     * 原来 `started` 一旦置真就再也不重置。登录成功跳首页时若复用到了同一个
     * ViewModel 实例，`load()` 会被直接跳过 —— 页面停在首帧的 Loading 骨架，
     * 下拉刷新也不会重试（`refresh` 走的是另一条路，但首屏看起来就是「空的」）。
     * 只在**登录态真的翻转**时重置，避免每次重组都重拉。
     */
    fun onAuthChanged(ctx: Context, loggedIn: Boolean) {
        if (startedLoggedIn == loggedIn) return
        startedLoggedIn = loggedIn
        started = false
        load(ctx)
    }

    /** 回到前台 / 从其它页返回：按自然日新鲜度决定是否联网。 */
    fun onResume(ctx: Context) {
        loadSchedule(ctx)
    }

    /** 下拉刷新：绕过缓存窗口；指示器只跟随这一次刷新。 */
    fun refresh(ctx: Context) {
        loadSchedule(ctx, force = true)
        pullRefreshing = true
        viewModelScope.launch {
            scheduleJob?.join()
            pullRefreshing = false
        }
    }

    /* ─────────────────────────── 偏好 ─────────────────────────── */
    /* ─────────────────────────── 今日课程 ─────────────────────────── */

    /** 外部（AI 的写工具）改了本地课程之后重排今日课程（2.2.3）。 */
    fun reloadSchedule(ctx: Context) {
        loadSchedule(ctx, force = false)
    }

    fun loadSchedule(ctx: Context, force: Boolean = false) {
        val gen = ++scheduleGen
        scheduleJob?.cancel()
        scheduleJob = viewModelScope.launch(Dispatchers.IO) {
            val cached = try {
                // 2.2.3：叠加本地课程，与课表页、小部件同一口径。
                // 外层 merged 里的 fetchedAt 来自教务快照，下面的「当天是否已抓过」不受影响。
                LocalCourses.merged(ctx)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (gen != scheduleGen) return@launch

            // 1) 缓存先上：跨进程重进首页首帧就有今日课程
            if (cached != null && scheduleState !is CardState.Data<HomeSchedule>) {
                val value = buildToday(cached.sessions, cached.semesterLabel, cached.termStart, cached.weekIndex)
                if (value != null) {
                    scheduleState = CardState.Data(
                        value = value,
                        fetchedAt = cached.fetchedAt,
                        // 磁盘快照一律标「缓存」；当天即使不联网也不冒充实时（§8.3）
                        stale = true,
                    )
                }
            }

            // 管理员本地测试模式不连教务：没有缓存就直接给「未连接」，不去发注定失败的请求，
            // 也不把网络错误抛成「课表服务暂时不可用」——那是误导，用户根本没登录。
            if (LocalAdminMode.isOn(ctx)) {
                if (scheduleState !is CardState.Data<HomeSchedule>) {
                    scheduleState = CardState.LoggedOut
                }
                return@launch
            }

            // 2) 自然日缓存：当天已抓过且不是手动刷新，直接复用
            val needNet = force || cached == null || !ScoreCache.isToday(cached.fetchedAt)
            if (!needNet) return@launch

            scheduleRefreshing = true
            try {
                val result = fetchSchedule()
                if (gen != scheduleGen) return@launch
                val fetched = result.getOrNull()
                if (fetched != null) {
                    val week = TeachingWeek.weekOf(fetched.parsed.termStart, cachedWeek = null)
                        ?: fetched.weekHint?.takeIf { it in 1..30 }
                        ?: cached?.weekIndex?.takeIf { it in 1..30 }
                    val value = buildToday(
                        sessions = fetched.parsed.sessions,
                        semester = fetched.parsed.semesterLabel,
                        termStart = fetched.parsed.termStart,
                        weekHint = week,
                    )
                    if (value != null) {
                        scheduleState = CardState.Data(
                            value = value,
                            fetchedAt = System.currentTimeMillis(),
                            stale = false,
                        )
                        scheduleNotice = null
                        ScheduleCache.write(
                            ctx,
                            fetched.parsed.semesterLabel,
                            fetched.parsed.termStart,
                            value.today.week,
                            fetched.parsed.sessions,
                        )
                        // 首页也会刷新课表：桌面小部件要跟着换数据，否则两份视图会各说各话。
                        WidgetRefresh.onScheduleWritten(ctx)
                    } else if (scheduleState !is CardState.Data<HomeSchedule>) {
                        scheduleState = CardState.Error("课表返回的数据无法识别，请到课表页重新刷新。", null)
                    }
                } else {
                    val previous = scheduleState as? CardState.Data<HomeSchedule>
                    if (previous != null) {
                        scheduleNotice = staleNotice("")
                    } else {
                        scheduleState = CardState.Error(
                            "课表服务暂时不可用。请确认已登录并连接校园网。",
                            null,
                        )
                    }
                }
            } finally {
                if (gen == scheduleGen) scheduleRefreshing = false
            }
        }
    }

    private data class FetchedSchedule(val parsed: ParsedSchedule, val weekHint: Int?)

    /**
     * 原生 print-data 优先，失败回退渲染页。两条路径都保留 CancellationException
     * （离页 / 新请求取消不能被当成网络失败）。
     */
    private suspend fun fetchSchedule(): Result<FetchedSchedule> {
        var last: Throwable? = null
        if (AuthFeatureFlags.NATIVE_SCHEDULE) {
            try {
                val native = CourseTableApi.fetch()
                return Result.success(
                    FetchedSchedule(
                        parsed = ParsedSchedule(native.semesterLabel, native.termStart, native.sessions),
                        weekHint = native.weekIndex,
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
            }
        }
        try {
            val html = JwcxkClient.fetchRenderedPage(JwcxkClient.ROUTE_COURSE_TABLE).html()
            return Result.success(FetchedSchedule(ScheduleParser.parse(html), null))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            last = e
        }
        return Result.failure(last ?: IllegalStateException("课表请求失败"))
    }

    /**
     * 今天与明天各算一份（2.2.1：9 点后卡片改说明天）。
     * 纯计算在 [HomeScheduleBuilder]，这里只负责把缓存的周次提示传进去。
     */
    private fun buildToday(
        sessions: List<CourseSession>,
        semester: String,
        termStart: String?,
        weekHint: Int?,
    ): HomeSchedule? = HomeScheduleBuilder.build(
        sessions = sessions,
        semester = semester,
        termStart = termStart,
        weekHint = weekHint,
        now = LocalDateTime.now(),
    )

    /* ─────────────────────────── 清理 ─────────────────────────── */

    override fun onCleared() {
        scheduleJob?.cancel()
        super.onCleared()
    }
}
