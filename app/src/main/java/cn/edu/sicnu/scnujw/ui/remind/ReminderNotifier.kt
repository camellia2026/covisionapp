package cn.edu.sicnu.scnujw.ui.remind

import android.app.NotificationManager
import android.content.Context
import cn.edu.sicnu.scnujw.core.remind.LiveSupport
import cn.edu.sicnu.scnujw.core.remind.ReminderCandidate
import cn.edu.sicnu.scnujw.core.remind.ReminderKind
import java.time.LocalDateTime

/**
 * 发通知与清通知（2.2.9）。
 *
 * 只做三件事：算 id、判权限、发。通知怎么拼在 `ReminderNotificationBuilder`，
 * 什么时候发在 `ReminderEngine` —— 分开是为了让「拼错了」与「发错了」不会混成一个 bug。
 */
object ReminderNotifier {

    /**
     * 发一批。返回实际发出去的条数。
     *
     * 权限没开就**什么都不做**（不是「发一条提示你开权限」—— 那条提示会被用户当成噪音，
     * 而且 `POST_NOTIFICATIONS` 没开时它自己也发不出来）。
     *
     * 2.2.10：通知 id 由候选指纹决定（见 `ReminderNotificationBuilder.notificationId`），
     * 不再有「占位」这一步 —— 同一候选重复 post 天然就是原地更新。
     */
    fun post(
        ctx: Context,
        candidates: List<ReminderCandidate>,
        support: LiveSupport,
        now: LocalDateTime = LocalDateTime.now(),
    ): Int {
        if (candidates.isEmpty()) return 0
        if (!LiveRouteDetector.notificationsAllowed(ctx)) return 0
        ReminderNotificationBuilder.ensureChannels(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return 0
        var posted = 0
        candidates.forEach { candidate ->
            val notification = runCatching {
                ReminderNotificationBuilder.build(ctx, candidate, support, now)
            }.getOrNull() ?: return@forEach
            val id = ReminderNotificationBuilder.notificationId(candidate)
            runCatching { nm.notify(id, notification) }.onSuccess { posted++ }
        }
        return posted
    }

    /**
     * 把已经开始的提醒撤掉：`setTimeoutAfter` 在部分 ROM 上不生效，引擎每次醒来补一刀。
     *
     * 2.2.10：按**候选自己**的 id 清。2.2.9 只清 0 号槽，占在 1、2 号位的永远清不掉。
     */
    fun cancelExpired(ctx: Context, candidates: List<ReminderCandidate>, now: LocalDateTime) {
        if (candidates.isEmpty()) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        candidates.filter { !it.at.isAfter(now) }.forEach { c ->
            val id = ReminderNotificationBuilder.notificationId(c)
            runCatching { nm.cancel(id) }
        }
    }

    /** 关掉某个开关、退出登录、或者本轮只发测试时用。 */
    fun cancelAll(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        ReminderKind.entries.forEach { kind ->
            ReminderNotificationBuilder.allIds(kind).forEach { id ->
                runCatching { nm.cancel(id) }
            }
        }
    }
}
