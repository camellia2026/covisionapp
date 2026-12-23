package cn.edu.sicnu.scnujw.ui.remind

import android.content.Context
import cn.edu.sicnu.scnujw.core.remind.LiveRoute
import cn.edu.sicnu.scnujw.core.remind.LiveSupport
import cn.edu.sicnu.scnujw.core.remind.LiveRouteDecider
import cn.edu.sicnu.scnujw.core.remind.ReminderCandidate
import cn.edu.sicnu.scnujw.core.remind.ReminderCopy
import cn.edu.sicnu.scnujw.core.remind.ReminderFingerprint
import cn.edu.sicnu.scnujw.core.remind.ReminderKind
import cn.edu.sicnu.scnujw.core.remind.ReminderPlanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 提醒的一生：读输入 → 算计划 → 清过期 → 发到期 → 排下一次（2.2.9）。
 *
 * 两个入口的分工：
 *  - [rearm] **冷路径**：只重排，不发。设置页开关、课表写盘、本地课变更都走这里 ——
 *    那些时刻不应该因为刚好跨过某个 fireAt 就弹一条通知。
 *  - [run] **热路径**：闹钟醒来走这里。它会补发「窗口内但还没发」的那几条，
 *    所以闹钟迟到、开机、改系统时间都不会漏。
 *
 * 防重复的四道闸（少一道都会重复弹）：
 *  1. 每次 [run] 先 cancel 旧闹钟；
 *  2. 只发 `fireAt <= now < at` 的（`ReminderPlanner.due`）；
 *  3. 已忽略的指纹不出现（`ReminderSettings.dismissed`）；
 *  4. 通知 id 固定 + `setOnlyAlertOnce(true)`：同一条重复 post 只是原地更新。
 *
 * 零候选时**不断链**，排到次日 00:05。理由：本地课可能被 AI 在后台写入、时区可能变，
 * 链一断就再也不会自己起来（与 `WidgetRefresh` 同一个判断）。
 */
object ReminderEngine {

    /** [rearm] 的后台载体。广播的存活时间很短，这里只做「读盘 + 排闹钟」，不保活。 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 设置页开关 / 课表写盘 / 本地课变更。**不阻塞调用线程**。
     *
     * 2.2.9 是同步实现，而它经 [ReminderSources.load] 要做四五次磁盘读（考试页 JSON、
     * 课表快照、SharedPreferences、投影文件）。两条调用路径都在主线程上：
     *  - 「我的 → 提醒」三个开关的 `onCheckedChange`（Compose 主线程）；
     *  - `AppScaffold` 的 `LocalCourses.setListener` 回调 —— `LocalCourseStore.write`
     *    同步调 `notifyChanged`，删本地课与 AI 写课程都走这条。
     * 改为转后台，真正的实现在 [rearmNow]。
     */
    fun rearm(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch { runCatching { rearmNow(app) } }
    }

    /** 真正重排（不发布）。已在 IO 线程的调用方（receiver、[run]）直接用这个。 */
    suspend fun rearmNow(ctx: Context, now: LocalDateTime = LocalDateTime.now()) {
        val settings = ReminderPrefs.read(ctx)
        val loaded = ReminderSources.load(ctx, now)
        val candidates = ReminderPlanner.candidates(
            now = now,
            sessions = loaded.sessions,
            week = loaded.week,
            inputs = loaded.inputs,
            settings = settings,
            account = loaded.account,
        )
        val next = ReminderPlanner.nextArmAt(candidates, now) ?: ReminderPlanner.fallbackArmAt(now)
        ReminderScheduler.armAt(ctx, next)
    }

    /** 闹钟醒来 / 开机 / 改时间 / 覆盖安装。返回这次发了几条，便于日志与测试入口断言。 */
    suspend fun run(ctx: Context, now: LocalDateTime = LocalDateTime.now()): Int =
        withContext(Dispatchers.IO) {
            ReminderScheduler.cancel(ctx)
            ReminderPrefs.pruneDismissed(ctx, now.atZone(ZoneId.systemDefault()).toEpochSecond())

            val settings = ReminderPrefs.read(ctx)
            if (!settings.course && !settings.exam && !settings.library) {
                ReminderNotifier.cancelAll(ctx)
                ReminderScheduler.armAt(ctx, ReminderPlanner.fallbackArmAt(now))
                return@withContext 0
            }

            val loaded = ReminderSources.load(ctx, now)
            // 没登录（没有学号）就没有任何可提醒的东西。
            // 2.2.17：**同时把已经发出去的通知撤掉**。登出后 engine 若只 return，
            // 上一个账号的「07:55 数据结构 / 09:00 高数考试」会一直挂在通知栏上
            // 到它自己到点消失 —— 换号的学生看到别人课表的提醒，也会误以为登出没生效。
            if (loaded.account.isBlank()) {
                ReminderNotifier.cancelAll(ctx)
                ReminderScheduler.armAt(ctx, ReminderPlanner.fallbackArmAt(now))
                return@withContext 0
            }

            val candidates = ReminderPlanner.candidates(
                now = now,
                sessions = loaded.sessions,
                week = loaded.week,
                inputs = loaded.inputs,
                settings = settings,
                account = loaded.account,
            )

            ReminderNotifier.cancelExpired(ctx, candidates, now)

            val due = ReminderPlanner.due(candidates, now)
            val support = supportOf(ctx)
            val posted = ReminderNotifier.post(ctx, due, support, now)

            val next = ReminderPlanner.nextArmAt(candidates, now) ?: ReminderPlanner.fallbackArmAt(now)
            ReminderScheduler.armAt(ctx, next)
            posted
        }

    /**
     * 管理端「试发一条」。
     *
     * 模拟器上等 15 分钟是没法验收的，所以造一条**两分钟后开始**的假候选，直接走同一套构建。
     * 它不进计划、不写盘、不影响真的提醒。
     */
    suspend fun postTest(ctx: Context, kind: ReminderKind, now: LocalDateTime = LocalDateTime.now()): Boolean =
        withContext(Dispatchers.IO) {
            val at = now.plusMinutes(2)
            val key = "test:${kind.wire}:$at"
            val candidate = ReminderCandidate(
                kind = kind,
                key = key,
                at = at,
                fireAt = now,
                title = when (kind) {
                    ReminderKind.COURSE -> "数据结构"
                    ReminderKind.EXAM -> "高等数学"
                    ReminderKind.LIBRARY -> "A-12"
                },
                place = when (kind) {
                    ReminderKind.COURSE -> "成龙校区 1-B202"
                    ReminderKind.EXAM -> "成龙校区第一教学楼1-B213"
                    ReminderKind.LIBRARY -> "狮子山图书馆 3 楼"
                },
                detail = if (kind == ReminderKind.EXAM) "座位 27" else "张老师",
                fingerprint = ReminderFingerprint.of("test", kind, key, at),
            )
            ReminderNotifier.post(ctx, listOf(candidate), supportOf(ctx), now) > 0
        }

    /** 探测路由；管理端钉死时以钉死的为准，用来在模拟器上看三条通道的渲染。 */
    private fun supportOf(ctx: Context): LiveSupport {
        val detected = runCatching { LiveRouteDetector.detect(ctx) }.getOrElse {
            LiveSupport("Android", LiveRoute.ORDINARY, false, null)
        }
        val override = LiveRouteDetector.debugOverride(ctx) ?: return detected
        return detected.copy(
            route = override,
            // 钉成希望在岛上看到的通道，就当作原生能力可用，否则 36 以下的模拟器走不到 promoted 分支
            nativePromotion = detected.nativePromotion || override != LiveRoute.ORDINARY,
        )
    }

    /** 设置页那一行状态文案。 */
    fun statusLine(ctx: Context): String {
        val support = supportOf(ctx)
        return LiveRouteDecider.describe(support)
    }

    /** 设置页副标题。 */
    fun rowSummary(kind: ReminderKind): String = ReminderCopy.rowSummary(kind)
}
