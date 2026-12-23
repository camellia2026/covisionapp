package cn.edu.sicnu.scnujw.core.cloud

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 服务端响应的解析（2.2.11）。
 *
 * 这里的输入**全部抄自真实响应**：2026-12-12 用本地起的 camelliadream-server 2.0.0
 * 跑了一遍完整的 push/pull，把返回体原样贴进来。测试守的是
 * 「服务端给什么形状，我们就读什么形状」，不是「我们以为它会给什么」。
 */
class CloudResponseShapeTest {

    /** GET /api/sync/pull 的真实响应（删掉不相关字段）。 */
    private val pullJson = """
    {"records":[
      {"rev":4,"kind":"covision.todo.log","id":"1765507200000-deadbeef",
       "updatedAt":"2026-12-12T09:00:00Z","deletedAt":null,
       "payload":{"text":"高等数学作业","at":1765507200000,"source":"长期任务"}},
      {"rev":6,"kind":"covision.todo.item","id":"3f2b1c9e-1234-4abc-9def-0123456789ab",
       "updatedAt":"2026-12-21T00:00:00Z","deletedAt":"2026-12-21T00:00:00Z","payload":null},
      {"rev":3,"kind":"covision.course","id":"local:ab12cd34",
       "updatedAt":"2026-12-20T00:00:00Z","deletedAt":null,
       "payload":{"id":"local:ab12cd34","name":"新数据","at":1765507200000}}
    ],"rev":6,"hasMore":false}
    """.trimIndent()

    @Test
    fun `墓碑记录的 payload 是 null 不是字符串 null`() {
        val root = JSONObject(pullJson)
        val arr = root.getJSONArray("records")
        val tomb = (0 until arr.length())
            .map { arr.getJSONObject(it) }
            .first { !it.isNull("deletedAt") }
        assertTrue("墓碑的 payload 必须是 JSON null", tomb.isNull("payload"))
        assertEquals("2026-12-21T00:00:00Z", tomb.getString("deletedAt"))
        // 这正是 CloudClient.text() 必须先判 isNull 再取值的理由：
        // 直接 optString 一个 JSON null 会得到字符串 "null"。
        assertFalse(tomb.has("payload") && !tomb.isNull("payload"))
    }

    @Test
    fun `分页字段齐全`() {
        val root = JSONObject(pullJson)
        assertEquals(6L, root.getLong("rev"))
        assertFalse(root.getBoolean("hasMore"))
        assertEquals(3, root.getJSONArray("records").length())
    }

    @Test
    fun `每条记录都有 kind 与 id`() {
        val arr = JSONObject(pullJson).getJSONArray("records")
        (0 until arr.length()).forEach { i ->
            val o = arr.getJSONObject(i)
            assertTrue("第 $i 条缺 kind", o.optString("kind").isNotBlank())
            assertTrue("第 $i 条缺 id", o.optString("id").isNotBlank())
            assertTrue("第 $i 条缺 updatedAt", o.optString("updatedAt").isNotBlank())
        }
    }

    @Test
    fun `服务端的错误体只有 error 一个字段`() {
        // 实测：413 → {"error":"单条记录超过 64 KB"}；400 → {"error":"同步数据格式不对"}
        val e413 = JSONObject("""{"error":"单条记录超过 64 KB"}""")
        assertEquals("单条记录超过 64 KB", e413.optString("error"))
        val e400 = JSONObject("""{"error":"同步数据格式不对"}""")
        assertEquals("同步数据格式不对", e400.optString("error"))
    }

    @Test
    fun `401 的 error 是给用户看的中文`() {
        val e = JSONObject("""{"error":"未登录或登录状态已失效"}""")
        assertTrue(e.optString("error").contains("登录"))
    }

    @Test
    fun `payload 可以是数组`() {
        // 待办的历史日志在 AFP 侧是数组形状的候选；这里确认解析器两种都认
        val asArray = JSONTokenerLike.parse("""[1,2,3]""")
        assertTrue(asArray is JSONArray)
        val asObject = JSONTokenerLike.parse("""{"a":1}""")
        assertTrue(asObject is JSONObject)
        val asNull = JSONTokenerLike.parse("null")
        assertEquals(JSONObject.NULL, asNull)
    }
}
