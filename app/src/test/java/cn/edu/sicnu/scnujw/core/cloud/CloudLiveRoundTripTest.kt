package cn.edu.sicnu.scnujw.core.cloud

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 用**真实的 [CloudClient] 打真实的服务端**跑一遍完整往返（2.2.11）。
 *
 * ## 为什么这个测试要连网络
 *
 * 服务端不报错、客户端也不报错的错法有一整类：字段名对了但层级错、
 * `updatedAt` 用了毫秒、墓碑读成字符串 "null"…… 单测只能证实「我们按自己的理解解析」，
 * 证不了「服务端真的接受」。所以这条测试：起一个**真实的** camelliadream-server，
 * 用**产品代码**登录 → push → pull → 删除，断言读回来的东西。
 *
 * ## 怎么跑
 *
 * 默认**跳过**（不进 CI、不依赖外网）。手动跑法：
 *
 * ```bash
 * # 1. 起本地服务端（不碰生产数据）
 * cd H:/aisoftware/camelliadreamaccount/server
 * DATA_DIR=... PORT=13401 ADMIN_INITIAL_PASSWORD=e2e-pass-123456 node dist/index.js
 *
 * # 2. 跑这条测试
 * ./gradlew :app:testDebugUnitTest --tests '*CloudLiveRoundTripTest*' \
 *   -Dcloud.e2e.base=http://127.0.0.1:13401 \
 *   -Dcloud.e2e.user=admin -Dcloud.e2e.pass=e2e-pass-123456
 * ```
 *
 * 三个系统属性缺任何一个就跳过 —— 不让它变成「没网就红」的测试。
 */
class CloudLiveRoundTripTest {

    private val base = System.getProperty("cloud.e2e.base").orEmpty()
    private val user = System.getProperty("cloud.e2e.user").orEmpty()
    private val pass = System.getProperty("cloud.e2e.pass").orEmpty()

    @Test
    fun `真实服务器上的完整往返`() = runBlocking {
        assumeTrue(
            "需要 -Dcloud.e2e.* 才能跑（见 KDoc）",
            base.isNotBlank() && user.isNotBlank() && pass.isNotBlank(),
        )

        val client = CloudClient()

        // 1. 登录
        val session = client.login(base, user, pass)
        assertTrue("应当拿到 token", session.token.isNotBlank())
        assertNotNull("应当带回用户", session.user)

        // 2. me 能用同一个 token
        val me = client.me(session.baseUrl, session.token)
        assertEquals(session.user.username, me.username)

        // 3. push：用产品自己的 kind 与字段
        val stamp = "2030-01-01T00:00:00Z"       // 故意用远期时间，覆盖上一次跑的残留
        val course = CloudRecord(
            kind = CloudRecords.KIND_COURSE,
            id = "local:e2etest1",
            payloadJson = """{"id":"local:e2etest1","name":"高等数学","teacher":"张老师",""" +
                """"room":"1-B202","campus":"成龙","day":1,"start":1,"span":2,""" +
                """"weeks":[1,2,3],"date":"","at":1765507200000}""",
            updatedAt = stamp,
        )
        val todo = CloudRecord(
            kind = CloudRecords.KIND_TODO_ITEM,
            id = "e2e-item-1",
            payloadJson = """{"id":"e2e-item-1","text":"交高数作业","done":false,""" +
                """"date":"2026-12-12","at":1765507200000,"doneAt":null,""" +
                """"source":null,"origin":null}""",
            updatedAt = stamp,
        )
        val pushed = client.push(session.baseUrl, session.token, listOf(course, todo), emptyList())
        assertEquals("两条都该写入", 2, pushed.applied)
        assertTrue("不该被退回", pushed.rejected.isEmpty())

        // 4. pull 回来：中文必须完好，字段逐个对得上
        val pull = client.pull(session.baseUrl, session.token, since = 0, limit = 500)
        val gotCourse = pull.records.firstOrNull { it.kind == CloudRecords.KIND_COURSE && it.id == course.id }
        assertNotNull("pull 应当带回刚推的课程", gotCourse)
        assertTrue("中文不能乱码", gotCourse!!.payloadJson.contains("高等数学"))
        assertTrue("周次要带上", gotCourse.payloadJson.contains("[1,2,3]"))

        val gotTodo = pull.records.firstOrNull { it.kind == CloudRecords.KIND_TODO_ITEM && it.id == todo.id }
        assertNotNull("pull 应当带回刚推的待办", gotTodo)
        assertTrue(gotTodo!!.payloadJson.contains("交高数作业"))
        assertEquals("null 不能变成字符串 \"null\"", -1, gotTodo.payloadJson.indexOf("\"null\""))

        // 5. LWW：早于服务端的时间戳必须被退回，不能覆盖
        val stale = course.copy(payloadJson = """{"id":"local:e2etest1","name":"旧数据"}""",
            updatedAt = "2020-01-01T00:00:00Z")
        val staleRes = client.push(session.baseUrl, session.token, listOf(stale), emptyList())
        assertEquals("早于服务端的更新应当被退回", 1, staleRes.rejected.size)
        assertTrue("服务端保留的仍是新数据", staleRes.rejected[0].payloadJson.contains("高等数学"))
    }

    @Test
    fun `删除会留下墓碑`() = runBlocking {
        assumeTrue(
            "需要 -Dcloud.e2e.* 才能跑（见 KDoc）",
            base.isNotBlank() && user.isNotBlank() && pass.isNotBlank(),
        )
        val client = CloudClient()
        val session = client.login(base, user, pass)

        val id = "e2e-tombstone-1"
        client.push(
            session.baseUrl, session.token,
            listOf(CloudRecord(CloudRecords.KIND_TODO_ITEM, id,
                """{"id":"$id","text":"临时","done":false,"date":"2026-12-12","at":1}""",
                "2030-01-01T00:00:00Z")),
            emptyList(),
        )
        val deleted = client.push(
            session.baseUrl, session.token, emptyList(),
            listOf(CloudRecord(CloudRecords.KIND_TODO_ITEM, id, "null",
                "2030-01-02T00:00:00Z", deletedAt = "2030-01-02T00:00:00Z")),
        )
        assertTrue("删除应当被接受", deleted.applied >= 1)

        val pull = client.pull(session.baseUrl, session.token, since = 0, limit = 500)
        val got = pull.records.firstOrNull { it.kind == CloudRecords.KIND_TODO_ITEM && it.id == id }
        assertNotNull("墓碑应当还在 pull 结果里（否则别的设备会把旧数据推回来）", got)
        assertTrue("必须是墓碑", got!!.deleted)
        assertEquals("null", got.payloadJson)
    }
}
