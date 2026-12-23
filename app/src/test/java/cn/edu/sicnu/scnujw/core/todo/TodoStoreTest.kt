package cn.edu.sicnu.scnujw.core.todo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 待办存储：v1（2.1.8 的裸数组）→ v2 文档的迁移，以及往返不丢字段。
 *
 * 升级路径是这套里唯一「错了用户就丢数据」的地方，必须逐项钉住。
 */
class TodoStoreTest {

    private val today = LocalDate.of(2026, 12, 7)

    @Test
    fun `v1 的裸数组迁移成文档的 items，一条不丢`() {
        // 2.1.8 实际写下的格式
        val v1 = """[{"id":"a","text":"写论文","done":false,"date":"2026-12-06","at":100},
                     {"id":"b","text":"交作业","done":true,"date":"2026-12-06","at":200}]"""
        val doc = TodoStore.decode(v1)
        assertEquals(2, doc.items.size)
        assertEquals(TodoDoc.VERSION, doc.version)
        assertEquals("写论文", doc.items[0].text)
        assertTrue(doc.items[1].done)
        assertTrue(doc.routines.isEmpty())
        assertTrue(doc.projects.isEmpty())
    }

    @Test
    fun `v2 往返不丢条目 长期任务 项目 日志 偏好`() {
        val doc = TodoDoc(
            items = listOf(
                TodoItem("a", "写论文", false, today.toString(), 100, source = "长期任务"),
                TodoItem("b", "交作业", true, today.minusDays(1).toString(), 200, doneAt = 300, originDate = today.minusDays(3).toString()),
            ),
            routines = listOf(
                TodoRoutine(
                    id = "r1", text = "健身", active = true,
                    repeat = Repeat.Weekly(listOf(1, 3)),
                    start = today.toString(), until = today.plusDays(90).toString(),
                    lastSpawned = today.toString(), skips = listOf(today.minusDays(1).toString()),
                ),
                TodoRoutine(
                    id = "r2", text = "跑步", repeat = Repeat.Interval(3),
                    start = today.toString(), until = today.plusDays(10).toString(),
                ),
            ),
            projects = listOf(
                TodoProject(
                    id = "p1", name = "毕业论文", color = 2,
                    tasks = listOf(
                        TodoProjectTask(
                            id = "t1", text = "写引言",
                            subtasks = listOf(TodoSubtask("s1", "查文献", true)),
                        ),
                    ),
                ),
            ),
            log = listOf(DoneEvent("交作业", 300, "长期任务")),
            archived = 4,
            carryOver = true,
        )
        val back = TodoStore.decode(TodoStore.encode(doc))
        assertEquals(doc, back)
    }

    @Test
    fun `坏数据只跳过坏条目，不整表清空`() {
        val dirty = """{"version":2,"items":[{"id":"a","text":"好的","date":"2026-12-06"},
                                         {"text":"没有 id"},{"id":"b"},7]"""
        // JSON 截断 → 整份解不出来时回空文档（不抛）
        assertTrue(TodoStore.decode(dirty).items.isEmpty())

        val ok = """{"version":2,"items":[{"id":"a","text":"好的","date":"2026-12-06"},{"text":"没有 id"}]}"""
        val decoded = TodoStore.decode(ok)
        assertEquals(1, decoded.items.size)
        assertEquals("a", decoded.items[0].id)
    }

    @Test
    fun `空与非法输入回空文档`() {
        assertEquals(TodoDoc(), TodoStore.decode(null))
        assertEquals(TodoDoc(), TodoStore.decode(""))
        assertEquals(TodoDoc(), TodoStore.decode("不是 JSON"))
        assertEquals(TodoDoc(), TodoStore.decode("\"字符串\""))
    }

    @Test
    fun `长期任务的坏字段被规范化，不让界面崩`() {
        val raw = """{"version":2,"routines":[
            {"id":"r1","text":"健身","start":"2026-12-07","repeat":{"type":"weekly","days":[9,3,3]}}
        ]}"""
        val doc = TodoStore.decode(raw)
        val routine = doc.routines.single()
        assertEquals(Repeat.Weekly(listOf(3)), routine.repeat)
        assertEquals("2026-12-07", routine.until) // 缺 until 时退到 start
    }

    @Test
    fun `存储键按学号隔离，无学号落 local`() {
        assertEquals("todo_v1:2023123456", TodoStore.keyOf(" 2023123456 "))
        assertEquals("todo_v1:local", TodoStore.keyOf(null))
        assertEquals("todo_v1:local", TodoStore.keyOf("   "))
    }

    @Test
    fun `空文档也能完整往返`() {
        assertEquals(TodoDoc(), TodoStore.decode(TodoStore.encode(TodoDoc())))
    }

    @Test
    fun `条目上的 null 来源与完成时间往返后仍是 null`() {
        val doc = TodoDoc(items = listOf(TodoItem("a", "x", false, today.toString(), 1L)))
        val back = TodoStore.decode(TodoStore.encode(doc))
        assertNull(back.items[0].doneAt)
        assertNull(back.items[0].source)
        assertNull(back.items[0].originDate)
    }
}
