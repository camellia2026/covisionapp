package cn.edu.sicnu.scnujw.ui.remind

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import cn.edu.sicnu.scnujw.MainActivity
import cn.edu.sicnu.scnujw.R
import cn.edu.sicnu.scnujw.core.remind.LiveRoute
import cn.edu.sicnu.scnujw.core.remind.LiveSupport
import cn.edu.sicnu.scnujw.core.remind.ReminderCandidate
import cn.edu.sicnu.scnujw.core.remind.ReminderCopy
import cn.edu.sicnu.scnujw.core.remind.ReminderKind
import cn.edu.sicnu.scnujw.core.remind.ReminderPlanner
import cn.edu.sicnu.scnujw.core.remind.XiaomiIslandPayload
import cn.edu.sicnu.scnujw.ui.AppIntentRouter
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 课前 / 考试 / 图书馆提醒的通知构建（2.2.9）。
 *
 * **三条通道叠在同一个 Notification 上**，不是发三条：
 *
 * ```
 * 同一个 Notification 对象
 *   ├─ 标准字段（标题/正文/chronometer/进度）     ← 所有系统都能用
 *   ├─ ProgressStyle（API 36）                    ← ColorOS 流体云 / 原生实时通知
 *   └─ extras["miui.focus.param"] + pics          ← 小米超级岛
 * ```
 *
 * 构建顺序**本身就是正确性的一部分**（照参考实现，理由见 `技术储备/10` §3.1、§8）：
 *  1. 先按普通通知建全套字段并 build；
 *  2. 需要时 `recoverBuilder` 把已 build 的通知拆回 Builder 补 promoted 字段，再 build，
 *     用 `hasPromotableCharacteristics()` 让**系统**裁决，不达标就退回第 1 步那份；
 *  3. 厂商 extras 写在**最终的** Notification 上 —— `recoverBuilder` 会丢掉 extras，
 *     写在 Builder 阶段等于白写；
 *  4. 全程 `catch (Throwable)`：旧 ROM 上会抛 `NoSuchMethodError`，`Exception` 接不住。
 */
object ReminderNotificationBuilder {

    /** 每种提醒一个 id 段；段内按候选指纹取稳定位置，同一候选重复 post 即原地更新。 */
    fun channelId(kind: ReminderKind): String = when (kind) {
        ReminderKind.COURSE -> "scnu_class_remind"
        ReminderKind.EXAM -> "scnu_exam_remind"
        ReminderKind.LIBRARY -> "scnu_lib_remind"
    }

    fun channelName(kind: ReminderKind): String = when (kind) {
        ReminderKind.COURSE -> "课程提醒"
        ReminderKind.EXAM -> "考试提醒"
        ReminderKind.LIBRARY -> "图书馆提醒"
    }

    /** 每段留 16 格，段间隔 20（`4301..4316` / `4321..4336` / `4341..4356`）。 */
    private const val BUCKETS = 16

    /**
     * 通知 id 由**候选自己的指纹**决定（2.2.10）。
     *
     * 2.2.9 用的是「按顺序占 0/1/2 号槽」：同一条提醒每次重算可能换槽（候选顺序变了），
     * 于是「原地更新」退化成「新开一条」，而 `cancelExpired` 又只清 0 号槽 ——
     * 占在 1、2 号位的通知永远清不掉。
     *
     * 改成按指纹取模之后：
     *  - 同一候选任何时候都是同一个 id（幂等，`setOnlyAlertOnce` 继续兜底）；
     *  - 清理时不需要知道「当初占的是哪一格」，按候选自身算就能对上；
     *  - 撞车（不同候选落同一格）的结果是两条提醒合并成一条 —— 比「永远清不掉」好。
     */
    fun notificationId(candidate: ReminderCandidate): Int {
        val bucket = (candidate.fingerprint.hashCode() and 0x7FFFFFFF) % BUCKETS
        return 4301 + candidate.kind.ordinal * 20 + bucket
    }

    /** 清某一类的全部 id（`cancelAll` 用）。 */
    fun allIds(kind: ReminderKind): IntRange {
        val base = 4301 + kind.ordinal * 20
        return base until base + BUCKETS
    }

    /** 建三条渠道。重要性建好之后改不了，所以一次定稿；要改只能另建 `_v2`（淋浴模块的教训）。 */
    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        ReminderKind.entries.forEach { kind ->
            val id = channelId(kind)
            if (nm.getNotificationChannel(id) != null) return@forEach
            val channel = NotificationChannel(id, channelName(kind), NotificationManager.IMPORTANCE_HIGH).apply {
                description = ReminderCopy.rowSummary(kind)
                enableVibration(true)
                setShowBadge(true)
            }
            runCatching { nm.createNotificationChannel(channel) }
        }
    }

    /**
     * 一整套：普通 → promoted → 厂商 extras。
     *
     * @param now 构建时刻，用于倒计时与 `setTimeoutAfter`
     * @param support 路由探测结果（`LiveSupport`）
     */
    fun build(
        ctx: Context,
        candidate: ReminderCandidate,
        support: LiveSupport,
        now: LocalDateTime,
    ): Notification {
        val channel = channelId(candidate.kind)
        val remaining = Duration.between(now, candidate.at)
        val atMillis = candidate.at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val title = ReminderCopy.title(candidate)
        val body = ReminderCopy.body(candidate, "${ReminderPlanner.clockText(candidate.at)} 开始")
        val short = ReminderCopy.short(candidate)
        val percent = when (candidate.kind) {
            // 课程与考试用「还剩 N 分钟」的确定性文案；图书馆用倒计时比例
            ReminderKind.LIBRARY -> ReminderPlanner.progressPercent(candidate, now)
            else -> 0
        }

        val plain = try {
            baseBuilder(ctx, candidate, channel, title, body, atMillis, remaining, percent, now)
                .build()
        } catch (t: Throwable) {
            return fallbackNotification(ctx, channel, title, body, atMillis)
        }

        // ── 通道一：Android 16 官方 Promoted（含 ColorOS 流体云的 ProgressStyle） ──
        val promoted = if (Build.VERSION.SDK_INT >= 36 && support.nativePromotion) {
            runCatching { promote(ctx, plain, short, percent, candidate, now) }.getOrNull() ?: plain
        } else {
            plain
        }

        // ── 通道二：小米超级岛 extras（写在最终对象上） ──
        if (support.route == LiveRoute.XIAOMI) {
            runCatching { injectXiaomiIsland(ctx, promoted, candidate, now, percent) }
        }

        // `setOngoing` + `setTimeoutAfter` 在部分 ROM 上不生效；引擎每次醒来还会 cancelExpired 补一刀，
        // 所以这里不再额外处理「已经到点」的情况。
        return promoted
    }

    private fun baseBuilder(
        ctx: Context,
        candidate: ReminderCandidate,
        channel: String,
        title: String,
        body: String,
        atMillis: Long,
        remaining: Duration,
        percent: Int,
        now: LocalDateTime,
    ): Notification.Builder {
        val openPi = contentIntent(ctx, candidate)
        val dismissPi = dismissIntent(ctx, candidate, now)
        val builder = Notification.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_notify_reminder)
            .setContentTitle(title)
            .setContentText(body)
            .setWhen(atMillis)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setOngoing(true)
            // 15 分钟里可能被重新构建（改设置、开机、换时间），不要每次都响
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_EVENT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setColor(Color.parseColor("#19865C"))
            .setContentIntent(openPi)
            .setDeleteIntent(dismissPi)
            .setAutoCancel(false)
            .addAction(
                Notification.Action.Builder(
                    null as Icon?,
                    "本次不再提醒",
                    dismissPi,
                ).build(),
            )
        val after = remaining.toMillis()
        if (after > 0) builder.setTimeoutAfter(after)
        if (percent > 0) builder.setProgress(100, percent, false)
        return builder
    }

    /**
     * 把已 build 的通知拆回 Builder 补 promoted 字段，并用系统的 `hasPromotableCharacteristics()`
     * 自检：不达标就退回原通知（不假装有胶囊）。
     */
    private fun promote(
        ctx: Context,
        plain: Notification,
        short: String,
        percent: Int,
        candidate: ReminderCandidate,
        now: LocalDateTime,
    ): Notification {
        val builder = Notification.Builder.recoverBuilder(ctx, plain.clone())
        if (Build.VERSION.SDK_INT >= 36) {
            builder.extras.putBoolean("android.requestPromotedOngoing", true)
            builder.setShortCriticalText(short)
            if (Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
                builder.setRequestPromotedOngoing(true)
            }
            // ColorOS 流体云靠 ProgressStyle + 短文本出标题，且要求「别用我给的百分比」
            runCatching {
                val style = Notification.ProgressStyle()
                    .addProgressSegment(
                        Notification.ProgressStyle.Segment(100).setColor(Color.parseColor("#19865C")),
                    )
                    .setStyledByProgress(false)
                    .setProgress(percent.coerceIn(0, 100))
                builder.setStyle(style)
            }
        }
        val promoted = builder.build()
        return if (promoted.hasPromotableCharacteristics()) promoted else plain
    }

    /** 小米超级岛：两个键，JSON 主体 + 图标 Bundle。任何一步失败都只是没有岛。 */
    private fun injectXiaomiIsland(
        ctx: Context,
        notification: Notification,
        candidate: ReminderCandidate,
        now: LocalDateTime,
        percent: Int,
    ) {
        val nowMs = now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val atMs = candidate.at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val payload = XiaomiIslandPayload.build(
            business = XiaomiIslandPayload.businessOf(candidate.kind),
            title = ReminderCopy.title(candidate),
            content = candidate.place.ifBlank { ReminderPlanner.clockText(candidate.at) },
            subContent = "${ReminderPlanner.clockText(candidate.at)} 开始",
            deadlineMs = atMs,
            nowMs = nowMs,
            progress = if (candidate.kind == ReminderKind.LIBRARY) percent else null,
            accentColor = "#19865C",
        )
        notification.extras.putString("miui.focus.param", payload)
        val icon = runCatching {
            Icon.createWithResource(ctx, R.drawable.ic_notify_reminder)
        }.getOrNull() ?: return
        val pics = Bundle().apply { putParcelable("miui.focus.pic_activity", icon) }
        notification.extras.putBundle("miui.focus.pics", pics)
    }

    /**
     * 点通知打开对应页面。
     *
     * 2.2.9 造的是 `action=…remind.OPEN` + `data=isicnu://remind/<route>`，
     * 但 `MainActivity` 只认 `AppIntentRouter.EXTRA_ROUTE`，全仓库没有第二处读那个 action
     * 或 scheme —— 点通知只是把应用打开，停在当时所在的页面。2.2.10 改用与小部件
     * （`ui/widget/WidgetOpen.kt`）同一套约定。
     */
    private fun contentIntent(ctx: Context, candidate: ReminderCandidate): PendingIntent {
        val route = when (candidate.kind) {
            ReminderKind.COURSE -> "schedule"
            ReminderKind.EXAM -> "exams"
            ReminderKind.LIBRARY -> "library"
        }
        val intent = Intent(ctx, MainActivity::class.java).apply {
            putExtra(AppIntentRouter.EXTRA_ROUTE, route)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            ctx,
            8130 + candidate.kind.ordinal,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /**
     * 划掉 / 「本次不再提醒」。
     *
     * **每个候选必须有自己的 requestCode**：同一个 requestCode 配 `FLAG_UPDATE_CURRENT`
     * 会让后建的覆盖先建的，结果是划掉 A 却把 B 记成了忽略（淋浴 `Notifier.openApp` 踩过）。
     * 用指纹的哈希做偏移，天然唯一且不随顺序变化。
     */
    private fun dismissIntent(ctx: Context, candidate: ReminderCandidate, now: LocalDateTime): PendingIntent {
        val intent = Intent(ctx, ReminderReceiver::class.java)
            .setAction(ReminderReceiver.ACTION_DISMISS)
            .putExtra(ReminderReceiver.EXTRA_FINGERPRINT, candidate.fingerprint)
            .putExtra(ReminderReceiver.EXTRA_AT_SECONDS, candidate.at.atZone(ZoneId.systemDefault()).toEpochSecond())
        val rc = 8110 + candidate.kind.ordinal * 10 + (candidate.fingerprint.hashCode() and 0x7)
        return PendingIntent.getBroadcast(
            ctx,
            rc,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** 构建失败时的最小通知：仍然要让学生知道「有件事要开始了」。 */
    private fun fallbackNotification(
        ctx: Context,
        channel: String,
        title: String,
        body: String,
        atMillis: Long,
    ): Notification = Notification.Builder(ctx, channel)
        .setSmallIcon(R.drawable.ic_notify_reminder)
        .setContentTitle(title)
        .setContentText(body)
        .setWhen(atMillis)
        .setCategory(Notification.CATEGORY_EVENT)
        .setAutoCancel(true)
        .build()
}
