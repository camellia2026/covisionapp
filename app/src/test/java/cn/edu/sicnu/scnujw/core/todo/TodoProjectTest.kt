package cn.edu.sicnu.scnujw.core.todo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 项目：任务 / 子任务 / 完成度 / 「加入今天」的去重与上限。
 */
class TodoProjectTest {

    private val today = LocalDate.of(2026, 12, 7)

    @Test
    fun `新建项目：空名不建，超长截断`() {
        assertEquals(null, TodoProjects.new("   "))
        assertEquals("毕业论文", TodoProjects.new("毕业论文")?.name)
        assertEquals(
            TodoProjects.MAX_NAME,
            TodoProjects.new("字".repeat(80))?.name?.length,
        )
    }

    @Test
    fun `任务与子任务：完成度按子任务算，没有子任务时看自己`() {
        var p = TodoProjects.new("论文", id = "p1")!!
        p = TodoProjects.addTask(p, "写引言", id = "t1")
        p = TodoProjects.addSubtask(p, "t1", "查文献", id = "s1")
        p = TodoProjects.addSubtask(p, "t1", "写提纲", id = "s2")
        assertEquals(0f, p.tasks.single().doneRatio, 0.001f)
        p = TodoProjects.toggleSubtask(p, "t1", "s1")
        assertEquals(0.5f, p.tasks.single().doneRatio, 0.001f)
        p = TodoProjects.toggleSubtask(p, "t1", "s2")
        assertEquals(1f, p.tasks.single().doneRatio, 0.001f)
    }

    @Test
    fun `没有子任务的任务按自己的 done 算完成度`() {
        var p = TodoProjects.new("论文", id = "p1")!!
        p = TodoProjects.addTask(p, "写引言", id = "t1")
        p = TodoProjects.toggleTask(p, "t1")
        assertEquals(1f, p.tasks.single().doneRatio, 0.001f)
    }

    @Test
    fun `删除任务与子任务按 id 生效`() {
        var p = TodoProjects.new("论文", id = "p1")!!
        p = TodoProjects.addTask(p, "甲", id = "t1")
        p = TodoProjects.addTask(p, "乙", id = "t2")
        p = TodoProjects.addSubtask(p, "t1", "子", id = "s1")
        assertEquals(1, TodoProjects.removeTask(p, "t2").tasks.size)
        assertEquals(0, TodoProjects.removeSubtask(p, "t1", "s1").tasks.first().subtasks.size)
    }

    @Test
    fun `加入今天：只加未完成的任务，且不重复加`() {
        var p = TodoProjects.new("论文", id = "p1")!!
        p = TodoProjects.addTask(p, "写引言", id = "t1")
        p = TodoProjects.addTask(p, "写结论", id = "t2")
        p = TodoProjects.toggleTask(p, "t2") // 已完成的任务不加

        val items = TodoProjects.pushToDay(p, null, emptyList(), today, 1L)
        assertEquals(1, items.size)
        assertEquals("写引言", items[0].text)
        assertEquals("论文", items[0].source)

        // 再点一次不重复加
        val again = TodoProjects.pushToDay(p, null, items, today, 2L)
        assertEquals(1, again.size)
    }

    @Test
    fun `加入今天：指定任务 id 只加那几条`() {
        var p = TodoProjects.new("论文", id = "p1")!!
        p = TodoProjects.addTask(p, "甲", id = "t1")
        p = TodoProjects.addTask(p, "乙", id = "t2")
        val items = TodoProjects.pushToDay(p, setOf("t2"), emptyList(), today, 1L)
        assertEquals(listOf("乙"), items.map { it.text })
    }

    @Test
    fun `加入今天不会超过当天上限`() {
        var p = TodoProjects.new("论文", id = "p1")!!
        repeat(5) { p = TodoProjects.addTask(p, "任务 $it", id = "t$it") }
        val existing = (0 until TodoRules.MAX_PER_DAY - 2).map {
            TodoItem("e$it", "已有 $it", false, today.toString(), it.toLong())
        }
        val items = TodoProjects.pushToDay(p, null, existing, today, 1L)
        assertEquals(TodoRules.MAX_PER_DAY, items.size)
    }

    @Test
    fun `色板按下标循环`() {
        assertEquals(TodoProjects.PALETTE[0], TodoProjects.colorOf(0))
        assertEquals(TodoProjects.PALETTE[1], TodoProjects.colorOf(1))
        assertEquals(TodoProjects.PALETTE[0], TodoProjects.colorOf(TodoProjects.PALETTE.size))
        assertEquals(TodoProjects.PALETTE.last(), TodoProjects.colorOf(-1))
    }
}
