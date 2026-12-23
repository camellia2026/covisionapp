package cn.edu.sicnu.scnujw.core.todo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 今日待办的纯规则：规范化、当天上限、完成沉底、按天隔离、历史清理。
 *
 * 这些口径一旦漂了，用户感受是「勾了没沉底」「昨天的待办跑到今天」这类
 * 看不见原因的问题，所以在 JVM 上用单测锁住。
 */
class TodoRulesTest {

    private val day = LocalDate.of(2026, 12, 6)
    private val next = day.plusDays(1)

    private fun add(list: List<TodoItem>, text: String, at: Long = 0L, date: LocalDate = day) =
        TodoRules.add(list, text, date, at)

    @Test
    fun `空白与连续空白被规范化，超长按上限截断`() {
        assertEquals("写 论文", TodoRules.normalize("  写   论文 \t"))
        assertEquals("", TodoRules.normalize("   "))
        assertEquals(TodoRules.MAX_TEXT, TodoRules.normalize("字".repeat(200)).length)
    }

    @Test
    fun `空文本不加，原列表原样返回`() {
        val before = emptyList<TodoItem>()
        assertSame(before, add(before, "   "))
    }

    @Test
    fun `同一天超过上限后不再加`() {
        var list = emptyList<TodoItem>()
        repeat(TodoRules.MAX_PER_DAY) { list = add(list, "任务 $it", at = it.toLong()) }
        assertEquals(TodoRules.MAX_PER_DAY, list.size)
        assertSame(list, add(list, "再来一条", at = 999L))
    }

    @Test
    fun `上限按天计算，换一天还能继续加`() {
        var list = emptyList<TodoItem>()
        repeat(TodoRules.MAX_PER_DAY) { list = add(list, "任务 $it", at = it.toLong()) }
        val nextDay = add(list, "明天的", date = next)
        assertEquals(TodoRules.MAX_PER_DAY + 1, nextDay.size)
    }

    @Test
    fun `勾选与删除按 id 生效，缺失 id 不动列表`() {
        val list = add(add(emptyList(), "甲", at = 1), "乙", at = 2)
        val toggled = TodoRules.toggle(list, list[0].id)
        assertTrue(toggled[0].done)
        assertEquals(1, TodoRules.remove(toggled, list[1].id).size)
        assertEquals(list, TodoRules.toggle(list, "missing"))
        assertEquals(list, TodoRules.remove(list, "missing"))
    }

    @Test
    fun `某天列表：未完成在前、已完成沉底，组内按创建时间`() {
        var list = emptyList<TodoItem>()
        list = add(list, "早", at = 10)
        list = add(list, "中", at = 20)
        list = add(list, "晚", at = 30)
        list = TodoRules.toggle(list, list[0].id) // 「早」完成
        val ofDay = TodoRules.ofDay(list, day)
        assertEquals(listOf("中", "晚", "早"), ofDay.map { it.text })
    }

    @Test
    fun `按天隔离：昨天的待办不会出现在今天`() {
        var list = add(emptyList(), "昨天", at = 1)
        list = add(list, "今天", at = 2, date = next)
        assertEquals(listOf("今天"), TodoRules.ofDay(list, next).map { it.text })
        assertEquals(listOf("昨天"), TodoRules.ofDay(list, day).map { it.text })
    }

    @Test
    fun `清空已完成只影响指定的那天`() {
        var list = add(emptyList(), "今天甲", at = 1)
        list = add(list, "今天乙", at = 2)
        list = add(list, "昨天", at = 3, date = day.minusDays(1))
        list = TodoRules.toggle(list, list[0].id)
        list = TodoRules.toggle(list, list[2].id)
        val cleared = TodoRules.clearDone(list, day)
        assertEquals(listOf("今天乙", "昨天"), cleared.map { it.text })
    }

    @Test
    fun `历史按保留天数清理，日期坏掉的条目一并丢掉`() {
        val keep = TodoItem("a", "边界内", false, day.minusDays(TodoRules.HISTORY_KEEP_DAYS).toString(), 0)
        val drop = TodoItem("b", "过期", false, day.minusDays(TodoRules.HISTORY_KEEP_DAYS + 1).toString(), 0)
        val bad = TodoItem("c", "坏日期", false, "2026-1", 0)
        val today = TodoItem("d", "今天", false, day.toString(), 0)
        val pruned = TodoRules.prune(listOf(keep, drop, bad, today), day)
        assertEquals(listOf("a", "d"), pruned.map { it.id })
    }

    @Test
    fun `存储键按学号隔离，无学号落 local`() {
        assertEquals("todo_v1:2023123456", TodoStore.keyOf(" 2023123456 "))
        assertEquals("todo_v1:local", TodoStore.keyOf(null))
        assertEquals("todo_v1:local", TodoStore.keyOf("   "))
    }

    @Test
    fun `编解码往返不丢字段，坏条目只跳过不炸整表`() {
        // 详细的存储格式往返在 TodoStoreTest；这里只确认规则层用到的字段都还在。
        val list = listOf(
            TodoItem("a", "写论文", false, day.toString(), 100),
            TodoItem("b", "交作业", true, day.toString(), 200, doneAt = 300),
        )
        assertEquals(list, TodoStore.decode(TodoStore.encode(TodoDoc(items = list))).items)

        val dirty = """[{"id":"a","text":"好的","date":"2026-12-06"},{"text":"没有 id"},"坏"]"""
        val decoded = TodoStore.decode(dirty).items
        assertEquals(1, decoded.size)
        assertEquals("a", decoded[0].id)
        assertEquals(false, decoded[0].done)

        assertEquals(emptyList<TodoItem>(), TodoStore.decode("不是 JSON").items)
        assertEquals(emptyList<TodoItem>(), TodoStore.decode(null).items)
    }

    @Test
    fun `勾选补完成时刻，改回未完成清掉`() {
        val list = listOf(TodoItem("a", "写论文", false, day.toString(), 100))
        val done = TodoRules.toggle(list, "a", now = 500)
        assertTrue(done[0].done)
        assertEquals(500L, done[0].doneAt)
        val undone = TodoRules.toggle(done, "a", now = 900)
        assertEquals(false, undone[0].done)
        assertNull(undone[0].doneAt)
    }

    @Test
    fun `过期未完成条目进历史，不算被清理`() {
        val old = TodoItem("a", "昨天", false, day.minusDays(1).toString(), 0)
        val todayItem = TodoItem("b", "今天", false, day.toString(), 0)
        val doneOld = TodoItem("c", "做完了", true, day.minusDays(1).toString(), 0)
        val overdue = TodoRules.overdue(listOf(old, todayItem, doneOld), day)
        assertEquals(listOf("a"), overdue.map { it.id })
    }
}
