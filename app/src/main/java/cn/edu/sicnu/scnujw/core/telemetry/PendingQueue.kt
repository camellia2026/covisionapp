package cn.edu.sicnu.scnujw.core.telemetry

import android.content.Context
import cn.edu.sicnu.scnujw.core.diag.Diag
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 待发事件队列：SharedPreferences + JSONArray，进程被杀也不丢。
 *
 * ## 为什么同步写盘
 * 入队/删除用 `commit()` 而不是 `apply()`：事件要在 send 之前先落盘，
 * 否则「刚入队 → 进程被杀」就会丢一条本可补发的记录。队列只有几十条、每条几 KB，
 * 一次 commit 的成本远低于丢事件。
 *
 * ## 容量与淘汰（纯逻辑见 [QueueCodec]）
 * - 最多 40 条、序列化后最多 128 KB；
 * - 事件保留 7 天，attempts >= 5 的直接丢弃；
 * - 超出条数/体积时从**最旧**的开始淘汰，优先保住最近的事件；
 * - 任何自动淘汰/丢弃都累计到 `dropped`，并写一条 `Diag.recordEvent("telemetry", ...)`。
 *
 * ## 存储位置
 * 沿用旧版 `UpdateTelemetry` 的 prefs 键名（`scnu_update_queue` / `events`）：
 * 改键名等于让升级前积压的事件永远发不出去。队列只存调用方构造好的匿名 JSON，
 * 不含学号/姓名/Cookie/票据。
 */
object PendingQueue {
    private const val PREFS = "scnu_update_queue"
    private const val KEY_QUEUE = "events"
    private const val KEY_DROPPED = "dropped"
    private const val KEY_LAST_SUCCESS = "last_success_at"
    private const val KEY_LAST_ERROR = "last_error"
    private const val KEY_LAST_ERROR_AT = "last_error_at"
    private const val MAX_ERROR_CHARS = 160

    private val lock = Any()

    /** 诊断页只读展示用：队列长度/体积、累计丢弃数、最近一次成功与失败。 */
    data class QueueStats(
        val size: Int,
        val bytes: Int,
        val dropped: Long,
        val lastSuccessAt: Long,
        val lastError: String,
        val lastErrorAt: Long,
    )

    /** 入队一条事件（调用方应在 IO 线程调用）。eventId 缺失时自动补一个，保证可去重、可删除。 */
    fun enqueue(ctx: Context, payload: JSONObject) {
        synchronized(lock) {
            val app = ctx.applicationContext
            if (payload.optString("eventId").isBlank()) {
                payload.put("eventId", UUID.randomUUID().toString())
            }
            val parsed = read(app)
            val result = QueueCodec.merge(parsed.queue, payload, System.currentTimeMillis())
            persist(app, result, parsed.dropped)
        }
    }

    /** 按 TTL / 重试上限 / 容量整理一次；flush 开始前调用，避免把过期事件真的发出去。 */
    fun prune(ctx: Context) {
        synchronized(lock) {
            val app = ctx.applicationContext
            val parsed = read(app)
            val result = QueueCodec.cap(parsed.queue, System.currentTimeMillis())
            persist(app, result, parsed.dropped)
        }
    }

    /** 取队头事件（不删除）；队列为空返回 null。 */
    fun peek(ctx: Context): JSONObject? = synchronized(lock) {
        read(ctx.applicationContext).queue.optJSONObject(0)
    }

    /** 发送成功：删除该事件并记录最后成功时间。 */
    fun remove(ctx: Context, eventId: String) {
        synchronized(lock) {
            val app = ctx.applicationContext
            val parsed = read(app)
            write(app, QueueCodec.remove(parsed.queue, eventId))
        }
    }

    /**
     * 服务端明确拒绝 / 事件本身非法：删除并把 `dropped` +1。
     *
     * eventId 为空时按队头删除（坏记录没有 eventId，否则 flush 会原地打转）。
     */
    fun drop(ctx: Context, eventId: String, reason: String) {
        synchronized(lock) {
            val app = ctx.applicationContext
            val parsed = read(app)
            val queue = if (eventId.isBlank()) {
                JSONArray().also { out ->
                    for (i in 1 until parsed.queue.length()) {
                        parsed.queue.optJSONObject(i)?.let { out.put(it) }
                    }
                }
            } else {
                QueueCodec.remove(parsed.queue, eventId)
            }
            val removed = queue.length() < parsed.queue.length()
            write(app, queue)
            val safeReason = reason.take(MAX_ERROR_CHARS)
            val editor = prefs(app).edit()
                .putString(KEY_LAST_ERROR, safeReason)
                .putLong(KEY_LAST_ERROR_AT, System.currentTimeMillis())
            if (removed) {
                editor.putLong(KEY_DROPPED, prefs(app).getLong(KEY_DROPPED, 0L) + 1)
            }
            editor.commit()
            if (removed) {
                Diag.recordEvent(
                    "telemetry",
                    "丢弃上报（${safeReason.ifBlank { "服务端拒绝" }}）：${eventId.ifBlank { "无 eventId" }}",
                    repeatKey = "telemetry-drop",
                )
            }
        }
    }

    /**
     * 本次发送失败（可重试）：attempts + 1；到达 [QueueCodec.MAX_ATTEMPTS] 时移出队列并计入 dropped。
     *
     * 失败原因写进 `last_error`，诊断页只展示时间，不展示技术细节；技术细节进 Diag。
     */
    fun noteAttempt(ctx: Context, eventId: String, reason: String) {
        synchronized(lock) {
            val app = ctx.applicationContext
            val parsed = read(app)
            val result = QueueCodec.bumpAttempt(parsed.queue, eventId)
            write(app, result.queue)
            val safeReason = reason.take(MAX_ERROR_CHARS)
            val editor = prefs(app).edit()
                .putString(KEY_LAST_ERROR, safeReason)
                .putLong(KEY_LAST_ERROR_AT, System.currentTimeMillis())
            when {
                result.dropped -> {
                    editor.putLong(KEY_DROPPED, prefs(app).getLong(KEY_DROPPED, 0L) + 1)
                    Diag.recordEvent(
                        "telemetry",
                        "重试 ${result.attempts} 次仍失败，已丢弃：$safeReason",
                        repeatKey = "telemetry-drop",
                    )
                }
                result.found -> Diag.recordEvent(
                    "telemetry",
                    "发送失败（第 ${result.attempts}/${QueueCodec.MAX_ATTEMPTS} 次）：$safeReason",
                    repeatKey = "telemetry-send",
                )
            }
            editor.commit()
        }
    }

    /** 发送成功：只记录时间戳；保留 last_error 供诊断页对照「最后成功 vs 最后失败」。 */
    fun noteSuccess(ctx: Context) {
        prefs(ctx.applicationContext).edit()
            .putLong(KEY_LAST_SUCCESS, System.currentTimeMillis())
            .commit()
    }

    /** 只读快照；诊断页在 IO 线程调用，不做任何整理（整理由 [prune] 负责）。 */
    fun stats(ctx: Context): QueueStats = synchronized(lock) {
        val app = ctx.applicationContext
        val parsed = read(app)
        val p = prefs(app)
        QueueStats(
            size = parsed.queue.length(),
            bytes = QueueCodec.bytesOf(parsed.queue),
            dropped = p.getLong(KEY_DROPPED, 0L),
            lastSuccessAt = p.getLong(KEY_LAST_SUCCESS, 0L),
            lastError = p.getString(KEY_LAST_ERROR, "").orEmpty(),
            lastErrorAt = p.getLong(KEY_LAST_ERROR_AT, 0L),
        )
    }

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun read(app: Context): QueueCodec.Parsed =
        QueueCodec.parse(prefs(app).getString(KEY_QUEUE, "[]"))

    private fun write(app: Context, queue: JSONArray) {
        // commit 而不是 apply：事件不能因为进程随后被杀而丢
        prefs(app).edit().putString(KEY_QUEUE, queue.toString()).commit()
    }

    /** 落盘并累计本轮自动淘汰数；只有真的丢了事件才写 Diag，避免正常入队产生噪声。 */
    private fun persist(app: Context, result: QueueCodec.CapResult, malformed: Int) {
        write(app, result.queue)
        val dropped = result.dropped + malformed
        if (dropped <= 0) return
        val total = prefs(app).getLong(KEY_DROPPED, 0L) + dropped
        prefs(app).edit().putLong(KEY_DROPPED, total).commit()
        val reasons = buildList {
            if (result.droppedExpired > 0) add("过期 ${result.droppedExpired}")
            if (result.droppedAttempts > 0) add("重试到顶 ${result.droppedAttempts}")
            if (result.droppedCount > 0) add("超条数 ${result.droppedCount}")
            if (result.droppedBytes > 0) add("超体积 ${result.droppedBytes}")
            if (result.droppedMalformed + malformed > 0) {
                add("坏记录 ${result.droppedMalformed + malformed}")
            }
        }.joinToString("，")
        Diag.recordEvent("telemetry", "队列清理 $dropped 条：$reasons", repeatKey = "telemetry-queue")
    }
}
