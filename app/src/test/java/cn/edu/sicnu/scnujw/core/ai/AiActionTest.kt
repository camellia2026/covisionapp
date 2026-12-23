package cn.edu.sicnu.scnujw.core.ai

import cn.edu.sicnu.scnujw.core.schedule.LocalCourse
import cn.edu.sicnu.scnujw.core.schedule.LocalCourseStore
import cn.edu.sicnu.scnujw.core.schedule.LocalCourses
import cn.edu.sicnu.scnujw.core.todo.TodoItem
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 写操作的校验（2.2.3）。
 *
 * 这一段决定「模型说的这次修改到底写不写得进去」，比桌面端的同名实现严：
 * 桌面端的 `add_course` 会把 `NaN` 星期原样传给下层，这里全部挡在门外。
 */
class AiActionTest {

    private val snapshot = ActionSnapshot(
        termStart = "2026-09-07",
        localCourses = listOf(
            LocalCourse(
                id = "local:aa01",
                name = "物理实验",
                dayOfWeek = 3,
                startPeriod = 5,
                spanPeriods = 2,
                weeks = (1..16).toSet(),
            ),
        ),
        todoItems = listOf(
            TodoItem(id = "t1", text = "交实验报告", done = false, date = "2026-12-09", createdAt = 1L),
            TodoItem(id = "t2", text = "已经做完的事", done = true, date = "2026-12-09", createdAt = 2L),
        ),
    )

    private fun call(name: String, json: String) = AiToolCall("c1", name, json)

    @Test
    fun `新增课程生成人话标签，单次课程按日期换算周次`() {
        val once = AiToolGateTestCompat.actionOf(
            call(
                "add_course",
                """{"name":"物理实验","startSection":5,"endSection":6,"date":"2026-09-16","location":"1-B202"}""",
            ),
            snapshot,
        )
        assertTrue(once.ok)
        val action = once.action as AiAction.AddCourse
        assertEquals(3, action.dayOfWeek)
        assertEquals(setOf(2), action.weeks)   // 9/16 是开学第 2 周
        assertTrue(once.label.contains("物理实验"))
        assertTrue(once.label.contains("1-B202"))
    }

    @Test
    fun `节次与星期越界时拒绝，不写进坏数据`() {
        assertFalse(
            AiToolGateTestCompat.actionOf(
                call("add_course", """{"name":"X","weekday":9,"startSection":3}"""), snapshot,
            ).ok,
        )
        assertFalse(
            AiToolGateTestCompat.actionOf(
                call("add_course", """{"name":"X","weekday":3,"startSection":0}"""), snapshot,
            ).ok,
        )
    }

    @Test
    fun `教务课程的 id 一律不能改也不能删`() {
        val upd = AiToolGateTestCompat.actionOf(
            call("update_course", """{"id":"L12345","name":"改名"}"""), snapshot,
        )
        assertFalse(upd.ok)
        assertTrue(upd.error!!.contains("本地课程"))
        val del = AiToolGateTestCompat.actionOf(call("delete_course", """{"id":"L12345"}"""), snapshot)
        assertFalse(del.ok)
    }

    @Test
    fun `本地课程可以改可以删`() {
        val upd = AiToolGateTestCompat.actionOf(
            call("update_course", """{"id":"local:aa01","startSection":7,"endSection":8}"""), snapshot,
        )
        assertTrue(upd.ok)
        assertEquals("local:aa01", (upd.action as AiAction.UpdateCourse).id)

        val del = AiToolGateTestCompat.actionOf(call("delete_course", """{"id":"local:aa01"}"""), snapshot)
        assertTrue(del.ok)
        assertTrue(del.label.contains("物理实验"))
    }

    @Test
    fun `待办：空标题拒绝，已完成的不再重复完成`() {
        assertFalse(AiToolGateTestCompat.actionOf(call("add_todo", """{"title":"  "}"""), snapshot).ok)
        assertTrue(AiToolGateTestCompat.actionOf(call("add_todo", """{"title":"写周报"}"""), snapshot).ok)

        val done = AiToolGateTestCompat.actionOf(call("complete_todo", """{"id":"t2"}"""), snapshot)
        assertFalse(done.ok)
        assertTrue(done.error!!.contains("已经是完成"))

        assertTrue(AiToolGateTestCompat.actionOf(call("complete_todo", """{"id":"t1"}"""), snapshot).ok)
    }

    @Test
    fun `坏参数与未知工具都回可读错误，不抛`() {
        val bad = AiToolGateTestCompat.actionOf(call("add_course", "{not json"), snapshot)
        assertFalse(bad.ok)
        assertNull(bad.action)

        val unknown = AiToolGateTestCompat.actionOf(call("drop_database", "{}"), snapshot)
        assertFalse(unknown.ok)
        assertTrue(unknown.error!!.contains("未知"))
    }
}

/**
 * 避免在测试里写全限定名：`AiActionGate.actionOf` 有两个重载，
 * 这里锁的始终是**纯函数**那个（不碰 Context）。
 */
private object AiToolGateTestCompat {
    fun actionOf(call: AiToolCall, snapshot: ActionSnapshot) = AiActionGate.actionOf(call, snapshot)
}

/** 周次解析：区间 / 单双周 / 枚举 / 日期 → 周次。 */
class LocalCoursesWeekTest {

    @Test
    fun `区间与枚举`() {
        assertEquals((1..16).toSet(), LocalCourses.parseWeeks("1-16"))
        assertEquals(setOf(1, 3, 5, 7), LocalCourses.parseWeeks("1,3,5,7"))
        assertEquals((1..8).toSet() + (10..16).toSet(), LocalCourses.parseWeeks("1-8,10-16"))
    }

    @Test
    fun `单双周`() {
        assertEquals(setOf(1, 3, 5, 7, 9, 11), LocalCourses.parseWeeks("1-11(单)"))
        assertEquals(setOf(2, 4, 6, 8, 10, 12), LocalCourses.parseWeeks("2-12(双)"))
        assertEquals(setOf(1, 3, 5), LocalCourses.parseWeeks("1-5 单"))
    }

    @Test
    fun `空与非法输入返回空集，不抛`() {
        assertTrue(LocalCourses.parseWeeks(null).isEmpty())
        assertTrue(LocalCourses.parseWeeks("").isEmpty())
        assertTrue(LocalCourses.parseWeeks("第几周啊").isEmpty())
        assertTrue(LocalCourses.parseWeeks("99-100").isEmpty())
    }

    @Test
    fun `日期换算成学期周次`() {
        assertEquals(1, LocalCourses.weekOfDate("2026-09-07", java.time.LocalDate.parse("2026-09-07")))
        assertEquals(2, LocalCourses.weekOfDate("2026-09-07", java.time.LocalDate.parse("2026-09-16")))
        assertNull(LocalCourses.weekOfDate("2026-09-07", java.time.LocalDate.parse("2026-08-01")))
        assertNull(LocalCourses.weekOfDate(null, java.time.LocalDate.parse("2026-09-16")))
    }

    @Test
    fun `本地课程转成课表块时带 local 标记与钟点`() {
        val session = LocalCourses.toSession(
            LocalCourse(
                id = "local:bb02", name = "考研辅导", dayOfWeek = 6,
                startPeriod = 1, spanPeriods = 2,
            ),
        )
        assertTrue(session.local)
        assertEquals("local:bb02", session.lessonId)
        assertEquals("08:10", session.startTime)
        assertEquals("09:45", session.endTime)
        assertEquals(30, session.weeks.size)
    }
}

/** 存储往返：本地课程不应该丢掉周次集合。 */
class LocalCourseStoreCodecTest {

    @Test
    fun `编解码往返保持字段`() {
        val list = listOf(
            LocalCourse(
                id = "local:cc03", name = "社团例会", teacher = "会长", room = "活动中心",
                campus = "成龙校区", dayOfWeek = 4, startPeriod = 11, spanPeriods = 2,
                weeks = setOf(2, 4, 6), createdAt = 123L,
            ),
        )
        val decoded = LocalCourseStore.decode(
            LocalCourseStore.encode(list),
        )
        assertEquals(1, decoded.size)
        assertEquals(list.first(), decoded.first())
    }

    @Test
    fun `坏 JSON 回空列表`() {
        assertTrue(LocalCourseStore.decode("{oops").isEmpty())
        assertTrue(LocalCourseStore.decode(null).isEmpty())
    }

    @Test
    fun `本地 id 前缀判断`() {
        assertTrue(LocalCourseStore.isLocalId("local:aa"))
        assertFalse(LocalCourseStore.isLocalId("L12345"))
    }
}

/** token 估算与压缩切点。 */
class AiCompactTest {

    @Test
    fun `估算随长度单调增长，中文比英文占得多`() {
        assertTrue(AiTokens.estimate("你好") > 0)
        assertTrue(AiTokens.estimate("重复".repeat(100)) > AiTokens.estimate("重复".repeat(10)))
        assertTrue(AiTokens.estimate("中".repeat(100)) > AiTokens.estimate("a".repeat(100)))
        assertEquals(0, AiTokens.estimate(""))
        assertEquals(0, AiTokens.estimate(null))
    }

    @Test
    fun `阈值口径是 480K 上限 420K 触发`() {
        assertEquals(480_000, AiTokens.CONTEXT_LIMIT)
        assertEquals(420_000, AiTokens.COMPACT_AT)
        assertFalse(AiTokens.overflow(AiTokens.COMPACT_AT - 1))
        assertTrue(AiTokens.overflow(AiTokens.COMPACT_AT))
    }

    @Test
    fun `切点落在 user 上，且至少留 8 条`() {
        val history = buildList {
            repeat(20) { i ->
                add(AiClient.Message.user("问 $i"))
                add(AiClient.Message.assistant("答 $i"))
            }
        }
        val cut = AiCompact.cutIndex(history)
        assertEquals("user", history[cut].role)
        assertTrue(history.size - cut >= AiCompact.MIN_KEEP)
    }

    @Test
    fun `压缩后只发摘要段加尾部`() {
        val history = listOf(
            AiClient.Message.user("很早的问题"),
            AiClient.Message.assistant("很早的回答"),
            AiClient.Message.user("新的问题"),
        )
        val wire = AiCompact.wireHistory(history, "学生要保研", 2)
        assertEquals(2, wire.size)
        assertEquals("system", wire.first().role)
        assertTrue(wire.first().content.contains(AiCompact.SUMMARY_HEADER))
        assertTrue(wire.first().content.contains("学生要保研"))
        assertEquals("新的问题", wire.last().content)
    }

    @Test
    fun `摘要合并：一直拼接，不再丢弃旧摘要`() {
        assertEquals("b", AiCompact.mergeSummary("", "b"))
        assertEquals("a", AiCompact.mergeSummary("a", ""))
        assertEquals("a\nb", AiCompact.mergeSummary("a", "b"))
        // 2.2.6：去掉了「合计超过 1600 字就丢旧摘要」。丢旧摘要等于把更早的对话
        // 彻底抹掉 —— 聊天记录还在，喂给模型的那份却没了。
        val long = "x".repeat(1600)
        assertEquals(long + "\nb", AiCompact.mergeSummary(long, "b"))
    }
}
