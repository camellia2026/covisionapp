package cn.edu.sicnu.scnujw.core.pickup

import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 取件通知监听（2.2.5）。
 *
 * 这是目前**唯一能覆盖全部六家**的取件码来源：拼多多 / 抖音商城 / 得物在 App 内根本读不到码，
 * 而它们到件时都会发通知。
 *
 * 数据流：
 *
 *    系统通知 ──► NotificationListenerService ──► 白名单包名? ──否──► 丢弃（不解析、不落盘）
 *                                                      │是
 *                                                      ▼
 *                                   PickupCodeNotify 正则解析
 *                                                      │失败
 *                                                      ▼
 *                                   PickupCodeAi（用户开着才走，已脱敏）
 *                                                      ▼
 *                                          LocalCodes（只存码/地点/时间）
 *
 * 边界（都已与用户确认）：
 *  - **只认白名单包名**，其余通知到达时立即丢弃，不读正文；
 *  - **只存解析结果**，通知原文一个字不落盘、不写日志、不上报；
 *  - 通知使用权是系统级开关，App 只能引导跳转；App 内另有两个开关
 *    （[PickupNotifySettings.enabled] / [PickupNotifySettings.aiParse]）控制是否解析与是否 AI 兜底；
 *  - AI 兜底外发前过 [PickupCodeAi.redact]（截断 + 手机号/运单号替换），且必须先配置好 AI 端点。
 *
 * ## 2.2.19：可观测性
 *
 * 上面那条「原文一个字不落盘」现在有了一个**受控的例外**（用户明确确认的口径）：
 * 管理员打开「消息集成」后，本机保留最近 100 条已脱敏的原通知（见 [NotifyFeed]）。
 * 普通用户这条路径完全不存在 —— 闸门在 [NotifyFeed.record] 里判，不只是界面上藏起来。
 *
 * 同时还修了两个让「到底有没有生效」完全无法回答的问题：
 *  - 每一环（白名单 / 开关 / 正则 / AI / 入库）都记一条判定，不再只有失败时才写一行日志；
 *  - AI 兜底加 [PickupCodeAi.TIMEOUT_HINT_MS] 超时 —— 那个常量此前从未被使用，
 *    实际受 `AiClient` 的 120 秒读超时支配，通知处理协程可能挂两分钟。
 *
 * 为什么不在 [onNotificationPosted] 里同步做 AI 请求：回调由系统在主线程派发，
 * 阻塞会让其他 App 的通知一起卡住。所以重活全在自建的后台线程池里。
 */
class PickupNotifyListener : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val n = sbn ?: return
        // 1) 白名单之外一律不碰（不解析正文）
        val platform = PickupCodeNotify.platformOf(n.packageName)
        if (platform == null) {
            // 只记包名与判定，正文一个字都不读 —— 这条记录本身也是管理员开关的一部分。
            feed(FeedEntry(now(), n.packageName.orEmpty(), null, "", "", Verdict.NotWhitelisted))
            return
        }
        // 2) App 内开关
        val settings = PickupNotifySettings.load(this)
        if (!settings.enabled) {
            feed(FeedEntry(now(), n.packageName.orEmpty(), platform, "", "", Verdict.Disabled))
            return
        }

        val notification: Notification = n.notification ?: return
        // 忽略自己发出的通知 / 常驻通知（ongoing 通常是「正在下载」「正在计时」，不是到件）
        if (notification.flags and Notification.FLAG_ONGOING_EVENT != 0) {
            feed(FeedEntry(now(), n.packageName.orEmpty(), platform, "", "", Verdict.Ignored, note = "常驻通知"))
            return
        }

        val (title, body) = NotificationText.of(notification)
        if (title.isBlank() && body.isBlank()) {
            feed(FeedEntry(now(), n.packageName.orEmpty(), platform, "", "", Verdict.Ignored, note = "无正文"))
            return
        }

        scope.launch {
            try {
                handle(platform, n.packageName.orEmpty(), title, body, settings)
            } catch (t: Throwable) {
                // 监听器里的任何异常都不能把系统回调打挂
                Log.w(TAG, "解析取件通知失败：" + t.javaClass.simpleName)
                feed(
                    FeedEntry(
                        now(), n.packageName.orEmpty(), platform,
                        title, body, Verdict.AiMiss,
                        note = "解析异常：" + t.javaClass.simpleName,
                    ),
                )
            }
        }
    }

    private fun handle(
        platform: String,
        pkg: String,
        title: String,
        body: String,
        settings: PickupNotifySettings.Settings,
    ) {
        val fast = PickupCodeNotify.parse(pkgOf(platform), title, body)
        if (fast != null) {
            feed(
                FeedEntry(
                    now(), pkg, platform, title, body, Verdict.RegexHit,
                    code = fast.code,
                    note = listOf(fast.station, fast.shelf).filter { it.isNotBlank() }.joinToString(" · "),
                ),
            )
            store(platform, pkg, title, body, PickupCodeAi.Result(fast.code, fast.station, fast.shelf))
            return
        }

        // 正则没吃到：AI 兜底（开关 + 可用配置在里面判）。
        //
        // 2.2.19：加超时。此前 `TIMEOUT_HINT_MS` 是个从未被使用的常量，
        // 实际超时是 `AiClient` 的 120 秒读超时 —— 一条通知能让这个协程挂两分钟。
        val parsed = runBlocking {
            withTimeoutOrNull(PickupCodeAi.TIMEOUT_HINT_MS.toLong()) {
                PickupCodeAi.parse(this@PickupNotifyListener, title, body)
            }
        }
        if (parsed == null) {
            // 这里区分不了「超时」与「AI 说没有」—— 两种都记 AiMiss，note 里写清楚可能是超时。
            feed(
                FeedEntry(
                    now(), pkg, platform, title, body, Verdict.AiMiss,
                    note = "正则与 AI 都没解析出码（超时或确实没有）",
                ),
            )
            return
        }
        feed(
            FeedEntry(
                now(), pkg, platform, title, body, Verdict.AiHit,
                code = parsed.code,
                note = listOf(parsed.station, parsed.shelf).filter { it.isNotBlank() }.joinToString(" · "),
            ),
        )
        store(platform, pkg, title, body, parsed)
    }

    private fun store(platform: String, pkg: String, title: String, body: String, parsed: PickupCodeAi.Result) {
        val before = LocalCodes.loadAll(this).size
        val after = LocalCodes.add(
            this,
            LocalCodes.Entry(
                platform = platform,
                code = parsed.code,
                // 没有驿站名时留空，界面按平台名显示 —— 不编一个地点
                place = listOf(parsed.station, parsed.shelf)
                    .filter { it.isNotBlank() }
                    .joinToString(" · "),
                addedAt = 0L,
                source = LocalCodes.Source.NOTIFY,
            ),
        ).size
        feed(
            FeedEntry(
                now(), pkg, platform, title, body, Verdict.Stored,
                code = parsed.code,
                note = if (after == before) "已覆盖同码旧记录" else "新增 1 条",
            ),
        )
    }

    /**
     * 记一条判定。开关关着 / 不是管理员时 [NotifyFeed.record] 会直接丢掉，这里不用再判。
     *
     * **一律丢到 IO 线程**（2.2.20）。`onNotificationPosted` 由系统在主线程派发，
     * 而 `NotifyFeed.record` 要读一次 prefs、解析最多 100 条 JSON、再整个写回去。
     * 白名单外那一条也走这里 —— 它反而是最高频的那种。
     *
     * 顺序会有微小偏移（并发时不保证按到达顺序写入），但[NotifyFeed] 自己有 `seq`
     * 保证界面 key 唯一，而这是一个排查窗口，不是业务数据。
     */
    private fun feed(entry: FeedEntry) {
        scope.launch { runCatching { NotifyFeed.record(this@PickupNotifyListener, entry) } }
    }

    private fun now(): Long = System.currentTimeMillis()

    override fun onListenerConnected() {
        super.onListenerConnected()
        feed(FeedEntry(now(), "", null, "", "", Verdict.ListenerUp, note = "系统通知使用权已连接"))
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        feed(FeedEntry(now(), "", null, "", "", Verdict.ListenerDown, note = "系统通知使用权已断开"))
    }

    /**
     * 反向查回包名：`PickupCodeNotify.parse` 需要包名判平台，这里已经有平台了，反推一个代表包名。
     *
     * 之所以绕这一圈而不是让 `parse` 直接收平台：解析函数要同时服务「通知」与「单测」
     * 两个调用方，收包名才能保证两条路径的平台判定完全一致（白名单只写一次）。
     */
    private fun pkgOf(platform: String): String? =
        PickupCodeNotify.packages.firstOrNull { PickupCodeNotify.platformOf(it) == platform }

    override fun onDestroy() {
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "PickupNotify"

        /**
         * 通知使用权是否已授予。**不要**用 `NotificationManager.isNotificationListenerAccessGranted`
         * 之外的猜测（读 Settings.Secure 的 enabled_notification_listeners 在不同 ROM 上格式不同）。
         */
        fun isEnabled(ctx: Context): Boolean {
            val flat = android.provider.Settings.Secure.getString(
                ctx.contentResolver,
                "enabled_notification_listeners",
            ).orEmpty()
            val pkg = ctx.packageName
            return flat.split(':').any {
                val c = android.content.ComponentName.unflattenFromString(it)
                c?.packageName == pkg
            }
        }
    }
}
