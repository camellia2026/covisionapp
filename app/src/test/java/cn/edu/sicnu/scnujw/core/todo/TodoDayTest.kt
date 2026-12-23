package cn.edu.sicnu.scnujw.core.todo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 「某一天该看到什么」与「跨天怎么推进」。
 *
 * 跨天是待办里最容易算错的地方：算错一天，用户就会发现「昨天的没做完消失了」或
 * 「今天多出两条一模一样的」。两种「未完成任务延续」开关的走向都在这里锁住。
 */
class TodoDayTest {

    private val today = LocalDate.of(2026, 12, 7)

    private fun item(
        id: String,
        text: String = id,
        done: Boolean = false,
        date: LocalDate = today,
        createdAt: Long = 0L,
        source: String? = null,
        origin: String? = null,
    ) = TodoItem(
        id = id,
        text = text,
        done = done,
        date = date.toString(),
        createdAt = createdAt,
        doneAt = if (done) 1L else null,
        source = source,
        originDate = origin,
    )

    @Test
    fun `一天的清单：真实与派生合并且未完成在前`() {
        val doc = TodoDoc(
            items = listOf(
                item("a", createdAt = 1),
                item("b", done = true, createdAt = 2),
            ),
            routines = listOf(
                TodoRoutine(
                    id = "r1", text = "健身", repeat = Repeat.Daily,
                    start = today.toString(), until = today.plusDays(10).toString(),
                ),
            ),
        )
        val view = TodoDay.view(doc, today, today)
        assertEquals(3, view.total)
        assertEquals(1, view.done)
        assertEquals("b", view.items.last().id) // 完成项沉底
        assertTrue(view.items.any { it.virtual })
    }

    @Test
    fun `顺延开关打开：昨天的未完成挪到今天，并记下原计划日`() {
        val yesterday = today.minusDays(1)
        val doc = TodoDoc(
            items = listOf(item("a", date = yesterday)),
            carryOver = true,
        )
        val rolled = TodoDay.rollover(doc, today)
        val moved = rolled.items.single()
        assertEquals(today.toString(), moved.date)
        assertEquals(yesterday.toString(), moved.originDate)
    }

    @Test
    fun `顺延两次不会把原计划日越推越远`() {
        val day1 = today.minusDays(3)
        val doc = TodoDoc(items = listOf(item("a", date = day1)), carryOver = true)
        val once = TodoDay.rollover(doc, today.minusDays(2))
        val twice = TodoDay.rollover(once, today)
        assertEquals(day1.toString(), twice.items.single().originDate)
    }

    @Test
    fun `顺延开关关闭：未完成的留在原日期，进历史`() {
        val yesterday = today.minusDays(1)
        val doc = TodoDoc(items = listOf(item("a", date = yesterday)), carryOver = false)
        val rolled = TodoDay.rollover(doc, today)
        assertEquals(yesterday.toString(), rolled.items.single().date)
        assertEquals(listOf("a"), TodoDay.history(rolled, today).map { it.id })
    }

    @Test
    fun `已完成的旧条目按保留天数删掉，只留计数`() {
        val old = today.minusDays(TodoRules.HISTORY_KEEP_DAYS + 1)
        val doc = TodoDoc(items = listOf(item("done-old", done = true, date = old)))
        val rolled = TodoDay.rollover(doc, today)
        assertTrue(rolled.items.isEmpty())
        assertEquals(1, rolled.archived)
    }

    @Test
    fun `保留期内的已完成条目不会被删`() {
        val recent = today.minusDays(1)
        val doc = TodoDoc(items = listOf(item("done", done = true, date = recent)))
        val rolled = TodoDay.rollover(doc, today)
        assertEquals(1, rolled.items.size)
        assertEquals(0, rolled.archived)
    }

    @Test
    fun `历史任务只列今天之前且未完成的`() {
        val doc = TodoDoc(
            items = listOf(
                item("old-open", date = today.minusDays(2)),
                item("old-done", done = true, date = today.minusDays(2)),
                item("today", date = today),
                item("future", date = today.plusDays(1)),
            ),
        )
        assertEquals(listOf("old-open"), TodoDay.history(doc, today).map { it.id })
    }

    @Test
    fun `放回今天：日期改成今天，原计划日保留`() {
        val old = item("a", date = today.minusDays(3))
        val restored = TodoDay.restore(old, today)
        assertEquals(today.toString(), restored.date)
        assertEquals(today.minusDays(3).toString(), restored.originDate)
    }

    @Test
    fun `重复派生去重：同一天同来源同文字只留一条`() {
        val doc = TodoDoc(
            items = listOf(
                item("a", text = "交作业", source = "长期任务"),
                item("b", text = "交作业", source = "长期任务"),
                item("c", text = "交作业"), // 手工加的同名条目不参与去重
            ),
        )
        val rolled = TodoDay.rollover(doc, today)
        assertEquals(2, rolled.items.size)
        assertTrue(rolled.items.any { it.id == "c" })
    }

    @Test
    fun `周视图从周一开始，给七天`() {
        val monday = TodoDay.mondayOf(today) // 2026-12-07 是周一
        assertEquals(today, monday)
        val week = TodoDay.week(monday)
        assertEquals(7, week.size)
        assertEquals(today.plusDays(6), week.last())
    }

    @Test
    fun `日志超过上限从最早的丢`() {
        val log = (0 until TodoRules.LOG_MAX + 10).map { DoneEvent("t$it", it.toLong()) }
        val rolled = TodoDay.rollover(TodoDoc(log = log), today)
        assertEquals(TodoRules.LOG_MAX, rolled.log.size)
        assertEquals("t10", rolled.log.first().text)
    }

    @Test
    fun `坏日期不会让视图崩掉`() {
        val doc = TodoDoc(items = listOf(TodoItem("a", "x", false, "坏日期", 0L)))
        // 日期长度不足 10 的条目在历史里被过滤掉
        assertTrue(TodoDay.history(doc, today).isEmpty())
        assertFalse(TodoDay.view(doc, today, today).items.any { it.id == "a" })
    }
}
