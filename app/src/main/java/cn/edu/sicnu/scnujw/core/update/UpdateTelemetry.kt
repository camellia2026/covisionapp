package cn.edu.sicnu.scnujw.core.update

import android.content.Context
import android.util.Log
import cn.edu.sicnu.scnujw.BuildConfig
import cn.edu.sicnu.scnujw.core.diag.Diag
import cn.edu.sicnu.scnujw.core.stats.StatsEndpoints
import cn.edu.sicnu.scnujw.core.telemetry.DeviceEnvelope
import cn.edu.sicnu.scnujw.core.telemetry.DeviceSnapshot
import cn.edu.sicnu.scnujw.core.telemetry.EndpointHealth
import cn.edu.sicnu.scnujw.core.telemetry.PendingQueue
import cn.edu.sicnu.scnujw.core.telemetry.TelemetryHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 更新过程埋点（check / download / install / applied）。
 *
 * 只上报：匿名设备号 + 版本 + 机型 + 事件名 + 目标版本 + 异常类名 + 截断后的异常消息 +
 * 清单通道（primary/github/backup）/耗时/HTTP 状态。**不上报**：学号、姓名、Cookie、票据、
 * 下载 URL 的 query（异常消息里的 `?exp=&sig=` 会被剥掉）。服务器把 deviceId 换成 HMAC 后落库，不存 IP。
 *
 * 不丢已入队的事件：入队用 commit 落盘（[PendingQueue]，最多 40 条 / 128 KB、TTL 7 天、同一条最多重试 5 次），
 * 再异步发送；发送失败/进程被杀都留在队列里，下次启动、网络恢复或回到前台由 [flush] 补发。
 * 每条带 `eventId`，服务器按 `(device_hash, eventId)` 去重，所以重发不会重复计数。
 * 队列只在本机，不含任何教务数据。
 *
 * 失败静默：埋点本身绝不阻塞更新流程；发送失败/丢弃只写本地 Diag，不影响更新弹窗。
 * 未配置 `STATS_ENDPOINT` 时不发请求、不写队列，但**本地 Diag 事件仍会记录**（受诊断抓取开关控制）。
 */
object UpdateTelemetry {
    private const val TAG = "UpdateTelemetry"
    private const val MAX_FLUSH_PER_RUN = 20
    private const val MAX_EVENT_BYTES = 4096
    private val USER_AGENT = "CoVision-Update/${BuildConfig.VERSION_NAME}"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val flushing = AtomicBoolean(false)

    /** 启动时检测到的一次真实升级；只在 versionCode 变大的那一轮返回一次。 */
    data class AppliedUpgrade(
        val fromVersionCode: Int,
        val fromVersionName: String,
        val toVersionCode: Int,
        val toVersionName: String,
    )

    /**
     * 启动时补报「上次版本 → 当前版本」，用来回答“有没有人真的升上来了”。
     *
     * 顺序固定为「先入队（commit 落盘）→ 再写 last_version_code」：
     * 进程在这两步之间被杀时，下次启动仍会生成同一个 `eventId`（`applied-旧-新`），
     * 服务器按 eventId 去重后只落一条，不会因为重发多记一次升级。
     *
     * @return 本次进程启动是否刚完成一次升级；是则返回旧/新版本信息（只返回一次，
     *   调用方可用它展示更新日志、等用户确认后再决定是否跳转），首次安装 / 同版本 / 降级返回 null。
     */
    suspend fun reportAppliedIfNeeded(ctx: Context): AppliedUpgrade? {
        val app = ctx.applicationContext
        return withContext(Dispatchers.IO) {
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val last = prefs.getInt(KEY_LAST_CODE, 0)
            val lastName = prefs.getString(KEY_LAST_NAME, "").orEmpty()
            val now = BuildConfig.VERSION_CODE
            val nowName = BuildConfig.VERSION_NAME
            val upgrade = if (last in 1 until now) {
                AppliedUpgrade(last, lastName, now, nowName)
            } else {
                null
            }
            if (upgrade != null) {
                Diag.recordEvent(
                    "update",
                    "applied $nowName $last->$now",
                    repeatKey = "update-applied",
                )
                if (StatsEndpoints.updateEvents().isNotEmpty()) {
                    runCatching {
                        enqueue(
                            app = app,
                            event = "applied",
                            targetVersion = nowName,
                            msg = "$last->$now",
                            fromVersionCode = upgrade.fromVersionCode,
                            fromVersionName = upgrade.fromVersionName,
                            // 固定 ID：同一次升级即使因进程被杀重发，服务器也只落一条
                            eventId = "applied-$last-$now",
                        )
                    }.onFailure { Log.d(TAG, "applied 事件未入队: ${it.javaClass.simpleName}") }
                }
            }
            if (last != now || lastName != nowName) {
                prefs.edit()
                    .putInt(KEY_LAST_CODE, now)
                    .putString(KEY_LAST_NAME, nowName)
                    .apply()
            }
            if (upgrade != null) {
                // 标记已经落盘，补发可以慢慢做，不阻塞更新日志弹窗
                scope.launch { runCatching { flushInternal(app) } }
            }
            upgrade
        }
    }

    /**
     * 记录一条更新事件：本地 Diag 立即写，入队与发送在 IO 线程完成。
     *
     * 调用方可能在主线程（例如点击「安装」），这里不做 Keystore/磁盘/网络操作；
     * 公开构建未配置端点时只写本地 Diag，不发请求、不入队。
     */
    fun report(
        ctx: Context,
        event: String,
        targetVersion: String = "",
        error: Throwable? = null,
        message: String = "",
        fromVersionCode: Int = 0,
        fromVersionName: String = "",
        channel: String = "",
        elapsedMs: Long = 0L,
        httpStatus: Int = 0,
        force: Boolean = false,
        eventId: String = "",
    ) {
        val app = ctx.applicationContext
        val err = error?.javaClass?.simpleName.orEmpty()
        val msg = (message.ifBlank { error?.message.orEmpty() })
            .replace(Regex("\\?[^ ]*"), "")   // 去掉 URL 查询串（exp/sig 不落库）
            .take(160)
        // 本地 Diag 与服务器配置无关：公开构建也要能在本机排查（受诊断抓取开关控制）
        Diag.recordEvent(
            "update",
            listOf(event, targetVersion, err, msg).filter { it.isNotBlank() }.joinToString(" "),
            repeatKey = "update-$event",
        )
        // 未配置统计端点（公开构建）：不发请求、不写队列；本地 Diag 已经按开关记录
        if (StatsEndpoints.updateEvents().isEmpty()) return
        val id = eventId.ifBlank { UUID.randomUUID().toString() }
        scope.launch {
            runCatching {
                enqueue(
                    app = app,
                    event = event,
                    targetVersion = targetVersion,
                    err = err,
                    msg = msg,
                    fromVersionCode = fromVersionCode,
                    fromVersionName = fromVersionName,
                    channel = channel,
                    elapsedMs = elapsedMs,
                    httpStatus = httpStatus,
                    force = force,
                    eventId = id,
                )
                flushInternal(app)
            }.onFailure { Log.d(TAG, "update-event 未发送: ${it.javaClass.simpleName}") }
        }
    }

    /** 进程启动或网络恢复后调用：把队列里的历史事件补发出去。不会抛异常。 */
    fun flush(ctx: Context) {
        val app = ctx.applicationContext
        if (StatsEndpoints.updateEvents().isEmpty()) return
        scope.launch { runCatching { flushInternal(app) } }
    }

    /** 构造上报体；字段即白名单，新增字段前先确认它不含任何个人身份信息。 */
    internal fun buildPayload(
        device: DeviceSnapshot,
        event: String,
        targetVersion: String = "",
        err: String = "",
        msg: String = "",
        fromVersionCode: Int = 0,
        fromVersionName: String = "",
        channel: String = "",
        elapsedMs: Long = 0L,
        httpStatus: Int = 0,
        force: Boolean = false,
        eventId: String,
    ): JSONObject {
        val json = JSONObject()
        device.writeTo(json)
        return json
            .put("eventId", eventId.take(64))
            .put("event", event.take(32))
            .put("targetVersion", targetVersion.take(32))
            .put("fromVersionCode", fromVersionCode)
            .put("fromVersionName", fromVersionName.take(32))
            .put("errorClass", err.take(64))
            .put("message", msg.take(160))
            .put("channel", channel.take(16))
            .put("elapsedMs", elapsedMs.coerceIn(0L, 86_400_000L))
            .put("httpStatus", httpStatus.coerceIn(0, 599))
            .put("force", if (force) 1 else 0)
    }

    /** 构造 + 体积检查 + 入队；只在 IO 线程调用。 */
    private fun enqueue(
        app: Context,
        event: String,
        targetVersion: String = "",
        err: String = "",
        msg: String = "",
        fromVersionCode: Int = 0,
        fromVersionName: String = "",
        channel: String = "",
        elapsedMs: Long = 0L,
        httpStatus: Int = 0,
        force: Boolean = false,
        eventId: String,
    ) {
        val payload = buildPayload(
            device = DeviceEnvelope.capture(app),
            event = event,
            targetVersion = targetVersion,
            err = err,
            msg = msg,
            fromVersionCode = fromVersionCode,
            fromVersionName = fromVersionName,
            channel = channel,
            elapsedMs = elapsedMs,
            httpStatus = httpStatus,
            force = force,
            eventId = eventId,
        )
        if (payload.toString().toByteArray(Charsets.UTF_8).size > MAX_EVENT_BYTES) {
            Diag.recordEvent(
                "update",
                "事件超过 $MAX_EVENT_BYTES 字节，未入队：$event",
                repeatKey = "update-event-too-big",
            )
            return
        }
        PendingQueue.enqueue(app, payload)
    }

    /**
     * 顺序补发队列：成功/明确拒绝才移出队头；遇到可重试失败立即停止，保留顺序与事件。
     * 队列的 TTL / 重试上限 / 容量在 [PendingQueue.prune] 里统一处理。
     */
    private fun flushInternal(app: Context) {
        if (!flushing.compareAndSet(false, true)) return
        try {
            PendingQueue.prune(app)
            var handled = 0
            while (handled < MAX_FLUSH_PER_RUN) {
                val payload = PendingQueue.peek(app) ?: break
                val id = payload.optString("eventId")
                val urls = StatsEndpoints.updateEvents()
                if (urls.isEmpty()) break
                if (id.isBlank()) {
                    // 坏记录没有 eventId：按队头丢弃，否则每次 flush 都在同一条上打转
                    PendingQueue.drop(app, "", "缺少 eventId")
                    handled++
                    continue
                }
                val body = payload.toString().toByteArray(Charsets.UTF_8)
                if (body.size > MAX_EVENT_BYTES) {
                    PendingQueue.drop(app, id, "事件超过 $MAX_EVENT_BYTES 字节")
                    handled++
                    continue
                }
                val outcome = TelemetryHttp.post(
                    endpoints = urls,
                    body = body,
                    preferredBase = EndpointHealth.preferred(app),
                    userAgent = USER_AGENT,
                )
                when (outcome.result) {
                    TelemetryHttp.PostResult.OK -> {
                        PendingQueue.remove(app, id)
                        PendingQueue.noteSuccess(app)
                        EndpointHealth.markGood(app, outcome.base)
                        handled++
                    }
                    TelemetryHttp.PostResult.DROP -> {
                        PendingQueue.drop(
                            app,
                            id,
                            outcome.detail.ifBlank { "服务端拒绝（HTTP ${outcome.lastStatus}）" },
                        )
                        handled++
                    }
                    TelemetryHttp.PostResult.RETRY -> {
                        PendingQueue.noteAttempt(
                            app,
                            id,
                            outcome.detail.ifBlank { "网络不可用" },
                        )
                        break
                    }
                }
            }
        } finally {
            flushing.set(false)
        }
    }

    private const val PREFS = "scnu_update"
    private const val KEY_LAST_CODE = "last_version_code"
    private const val KEY_LAST_NAME = "last_version_name"
}
