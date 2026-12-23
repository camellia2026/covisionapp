package cn.edu.sicnu.scnujw.core.telemetry

import org.json.JSONArray
import org.json.JSONObject

/**
 * 待发队列的纯函数部分：只操作 JSONArray / JSONObject，不碰 Android API，JVM 单测直接覆盖。
 *
 * 队列顺序固定为「旧 → 新」：发送从头部取、新事件从尾部追加，淘汰也从头部开始，
 * 网络长期不可用时优先保留最近的事件。
 *
 * 每条事件必须带 `eventId`（服务器按 `(device_hash, eventId)` 去重，重发不会重复计数）；
 * 入队时补齐 `createdAt`（毫秒墙钟）与 `attempts`（已失败次数），供 TTL / 重试上限使用。
 */
internal object QueueCodec {
    /** 最多保留 40 条，避免长期断网时 prefs 无限增长。 */
    const val MAX_COUNT = 40

    /** 持久化体积上限（按每条事件序列化后的 UTF-8 字节数累加，口径与落盘一致）。 */
    const val MAX_BYTES = 128 * 1024

    /** 同一条事件最多尝试 5 次；到达上限即丢弃，避免坏事件永久占住队头。 */
    const val MAX_ATTEMPTS = 5

    /** 事件保留 7 天；太久没发出去的多半已失去排查价值。 */
    const val TTL_MS = 7L * 24 * 60 * 60 * 1000

    /** [parse] 的结果：清理后的队列 + 被忽略的非对象元素条数。 */
    data class Parsed(val queue: JSONArray, val dropped: Int)

    /** [merge] / [cap] 的结果：整理后的队列 + 各原因的丢弃条数。 */
    data class CapResult(
        val queue: JSONArray,
        val droppedExpired: Int = 0,
        val droppedAttempts: Int = 0,
        val droppedCount: Int = 0,
        val droppedBytes: Int = 0,
        val droppedMalformed: Int = 0,
    ) {
        val dropped: Int
            get() = droppedExpired + droppedAttempts + droppedCount + droppedBytes + droppedMalformed
    }

    /** [bumpAttempt] 的结果：`found`=队列里是否有这条事件；`dropped`=本次是否因重试到顶被丢弃。 */
    data class AttemptResult(
        val queue: JSONArray,
        val found: Boolean,
        val attempts: Int,
        val dropped: Boolean,
    )

    /**
     * 解析持久化字符串。
     *
     * 坏 JSON（进程写盘途中被杀、手改 prefs）返回空队列而不是抛异常；数组里的非对象元素
     * 逐条丢弃并计数。队列数据损坏只能少发几条埋点，不能影响业务。
     */
    fun parse(raw: String?): Parsed {
        if (raw.isNullOrBlank()) return Parsed(JSONArray(), 0)
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return Parsed(JSONArray(), 0)
        val out = JSONArray()
        var dropped = 0
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i)
            if (item == null) {
                dropped++
                continue
            }
            out.put(item)
        }
        return Parsed(out, dropped)
    }

    /** 追加一条事件后立即做容量整理；返回整理结果，调用方负责落盘与计数。 */
    fun merge(existing: JSONArray, incoming: JSONObject, now: Long): CapResult {
        val combined = JSONArray()
        for (i in 0 until existing.length()) {
            existing.optJSONObject(i)?.let { combined.put(it) }
        }
        if (incoming.optLong("createdAt", 0L) <= 0L) incoming.put("createdAt", now)
        if (!incoming.has("attempts")) incoming.put("attempts", 0)
        combined.put(incoming)
        return cap(combined, now)
    }

    /**
     * 四道闸门：TTL → 重试次数 → 条数 → 字节数。
     *
     * 顺序有讲究：先删「已经没价值」的事件，再删「最旧」的事件；
     * 字节上限最后做，按头部（最旧）逐个淘汰，直到能装下为止。
     */
    fun cap(
        queue: JSONArray,
        now: Long,
        maxCount: Int = MAX_COUNT,
        maxBytes: Int = MAX_BYTES,
        ttlMs: Long = TTL_MS,
        maxAttempts: Int = MAX_ATTEMPTS,
    ): CapResult {
        val kept = JSONArray()
        var expired = 0
        var attempts = 0
        var malformed = 0
        for (i in 0 until queue.length()) {
            val item = queue.optJSONObject(i)
            if (item == null) {
                malformed++
                continue
            }
            val createdAt = item.optLong("createdAt", 0L)
            if (createdAt <= 0L) {
                // 旧版队列没有 createdAt：从现在开始算 TTL，别让升级那一刻直接清空历史事件
                item.put("createdAt", now)
            } else if (now - createdAt > ttlMs) {
                expired++
                continue
            }
            val tries = item.optInt("attempts", 0)
            if (tries >= maxAttempts) {
                attempts++
                continue
            }
            if (!item.has("attempts")) item.put("attempts", 0)
            kept.put(item)
        }

        var overCount = 0
        while (kept.length() > maxCount) {
            kept.remove(0)
            overCount++
        }

        var overBytes = 0
        while (kept.length() > 0 && bytesOf(kept) > maxBytes) {
            kept.remove(0)
            overBytes++
        }

        return CapResult(
            queue = kept,
            droppedExpired = expired,
            droppedAttempts = attempts,
            droppedCount = overCount,
            droppedBytes = overBytes,
            droppedMalformed = malformed,
        )
    }

    /** 按 eventId 删除全部匹配项，保留其余顺序；eventId 为空时原样返回一份副本。 */
    fun remove(queue: JSONArray, eventId: String): JSONArray {
        val out = JSONArray()
        if (eventId.isBlank()) {
            for (i in 0 until queue.length()) {
                queue.optJSONObject(i)?.let { out.put(it) }
            }
            return out
        }
        for (i in 0 until queue.length()) {
            val item = queue.optJSONObject(i) ?: continue
            if (item.optString("eventId") == eventId) continue
            out.put(item)
        }
        return out
    }

    /** 发送失败一次：attempts + 1；到达 [maxAttempts] 时把这条移出队列。 */
    fun bumpAttempt(
        queue: JSONArray,
        eventId: String,
        maxAttempts: Int = MAX_ATTEMPTS,
    ): AttemptResult {
        val out = JSONArray()
        var found = false
        var attempts = 0
        var dropped = false
        for (i in 0 until queue.length()) {
            val item = queue.optJSONObject(i) ?: continue
            if (!found && eventId.isNotBlank() && item.optString("eventId") == eventId) {
                found = true
                attempts = item.optInt("attempts", 0) + 1
                item.put("attempts", attempts)
                if (attempts >= maxAttempts) {
                    dropped = true
                    continue
                }
            }
            out.put(item)
        }
        return AttemptResult(out, found, attempts, dropped)
    }

    /** 序列化后的 UTF-8 字节数（含 JSON 数组的括号与逗号，与 SharedPreferences 落盘字符串一致）。 */
    fun bytesOf(queue: JSONArray): Int = queue.toString().toByteArray(Charsets.UTF_8).size
}
