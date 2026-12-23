package cn.edu.sicnu.scnujw.core.telemetry

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 待发队列的纯逻辑：容量、字节上限、TTL、重试上限、坏数据容错。
 * 这些规则决定「断网时哪些事件能留下」，改动前先让用例通过。
 */
class QueueCodecTest {
    private val now = 1_700_000_000_000L

    private fun event(id: String, extra: JSONObject.() -> Unit = {}): JSONObject =
        JSONObject().put("eventId", id).put("event", "test").apply(extra)

    private fun ids(queue: JSONArray): List<String> =
        (0 until queue.length()).map { queue.getJSONObject(it).optString("eventId") }

    @Test
    fun `坏 JSON 返回空队列，数组里的非对象元素被计数`() {
        assertEquals(0, QueueCodec.parse(null).queue.length())
        assertEquals(0, QueueCodec.parse("").queue.length())
        assertEquals(0, QueueCodec.parse("{broken").queue.length())

        val parsed = QueueCodec.parse("""[1,{"eventId":"a"},{"eventId":"b"},"x"]""")
        assertEquals(listOf("a", "b"), ids(parsed.queue))
        assertEquals(2, parsed.dropped)
    }

    @Test
    fun `超过 40 条时从最旧的开始淘汰`() {
        var queue = JSONArray()
        repeat(45) { i ->
            queue = QueueCodec.merge(queue, event("e$i"), now).queue
        }
        assertEquals(QueueCodec.MAX_COUNT, queue.length())
        assertEquals("e5", queue.getJSONObject(0).optString("eventId"))
        assertEquals("e44", queue.getJSONObject(39).optString("eventId"))
    }

    @Test
    fun `超过字节上限时继续从队头淘汰`() {
        var queue = JSONArray()
        repeat(8) { i ->
            queue = QueueCodec.merge(queue, event("b$i") { put("blob", "x".repeat(300)) }, now).queue
        }
        val result = QueueCodec.cap(queue, now, maxBytes = 1_000)
        assertTrue(QueueCodec.bytesOf(result.queue) <= 1_000)
        assertTrue(result.droppedBytes > 0)
        assertTrue(result.queue.length() < queue.length())
        // 保留的必须是最新几条
        assertEquals("b7", result.queue.getJSONObject(result.queue.length() - 1).optString("eventId"))
    }

    @Test
    fun `按 eventId 删除并保留其余顺序`() {
        val queue = JSONArray().put(event("a")).put(event("b")).put(event("c"))
        assertEquals(listOf("a", "c"), ids(QueueCodec.remove(queue, "b")))
        // eventId 为空时不能误删
        assertEquals(listOf("a", "b", "c"), ids(QueueCodec.remove(queue, "")))
    }

    @Test
    fun `超过 7 天的事件被淘汰`() {
        val queue = JSONArray()
            .put(event("old") { put("createdAt", now - QueueCodec.TTL_MS - 1) })
            .put(event("fresh") { put("createdAt", now) })
        val result = QueueCodec.cap(queue, now)
        assertEquals(1, result.droppedExpired)
        assertEquals(listOf("fresh"), ids(result.queue))
    }

    @Test
    fun `重试达到 5 次的事件被淘汰`() {
        val queue = JSONArray()
            .put(event("dead") { put("attempts", QueueCodec.MAX_ATTEMPTS) })
            .put(event("live") { put("attempts", QueueCodec.MAX_ATTEMPTS - 1) })
        val result = QueueCodec.cap(queue, now)
        assertEquals(1, result.droppedAttempts)
        assertEquals(listOf("live"), ids(result.queue))
    }

    @Test
    fun `旧队列缺少 createdAt 与 attempts 时原地补齐`() {
        val result = QueueCodec.cap(JSONArray().put(event("legacy")), now)
        assertEquals(0, result.dropped)
        val item = result.queue.getJSONObject(0)
        assertEquals(now, item.optLong("createdAt"))
        assertEquals(0, item.optInt("attempts"))
    }

    @Test
    fun `发送失败累加 attempts，到顶后移出队列`() {
        val first = QueueCodec.bumpAttempt(JSONArray().put(event("a")), "a")
        assertTrue(first.found)
        assertEquals(1, first.attempts)
        assertFalse(first.dropped)
        assertEquals(1, first.queue.length())
        assertEquals(1, first.queue.getJSONObject(0).optInt("attempts"))

        val fifth = QueueCodec.bumpAttempt(
            JSONArray().put(event("a") { put("attempts", QueueCodec.MAX_ATTEMPTS - 1) }),
            "a",
        )
        assertTrue(fifth.found)
        assertEquals(QueueCodec.MAX_ATTEMPTS, fifth.attempts)
        assertTrue(fifth.dropped)
        assertEquals(0, fifth.queue.length())
    }

    @Test
    fun `cap 也忽略非对象元素并计入 malformed`() {
        val result = QueueCodec.cap(JSONArray().put(1).put(event("a")), now)
        assertEquals(1, result.droppedMalformed)
        assertEquals(listOf("a"), ids(result.queue))
    }
}
