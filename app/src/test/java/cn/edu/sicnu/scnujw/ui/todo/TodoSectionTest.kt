package cn.edu.sicnu.scnujw.ui.todo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TodoSectionTest {

    @Test
    fun `工作区只剩四段，历史并入统计`() {
        assertEquals(
            listOf("今日", "待办集", "长期任务", "统计"),
            TodoSection.entries.map { it.label },
        )
    }

    @Test
    fun `按名字还原`() {
        assertEquals(TodoSection.TODAY, TodoSection.fromName("TODAY"))
        assertEquals(TodoSection.STATS, TodoSection.fromName("STATS"))
    }

    @Test
    fun `旧存档里的历史回落到今日`() {
        // 2.1.9 / 2.2.0 存过 HISTORY；枚举里已经没有这一项，不能让 saver 抛异常或错位
        assertNull(TodoSection.fromName("HISTORY"))
        assertNull(TodoSection.fromName(null))
        assertNull(TodoSection.fromName(""))
    }
}
