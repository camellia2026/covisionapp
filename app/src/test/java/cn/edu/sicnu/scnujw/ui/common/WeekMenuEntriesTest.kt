package cn.edu.sicnu.scnujw.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 周次菜单的「回到本周」行（2.2.2）。
 *
 * 规则只有两条，但都很容易写反：已经在本周时不该出现（否则点了没反应），
 * 不在本周时必须排第一（窄屏上「本周」文字动作是收起来的，这是唯一入口）。
 */
class WeekMenuEntriesTest {

    @Test
    fun `不在本周时第一行是回到本周`() {
        val entries = weekMenuEntries(week = 3, maxWeek = 20, currentWeek = 8, pinned = true)
        assertEquals(THIS_WEEK_MENU_ID, entries.first().id)
        assertEquals("回到本周", entries.first().label)
        assertEquals(20 + 1, entries.size)
    }

    @Test
    fun `已经在本周时不出现回到本周`() {
        val entries = weekMenuEntries(week = 8, maxWeek = 20, currentWeek = 8, pinned = true)
        assertFalse(entries.any { it.id == THIS_WEEK_MENU_ID })
        assertEquals(20, entries.size)
    }

    @Test
    fun `没开 pinned 时永远是纯周次列表`() {
        val entries = weekMenuEntries(week = 3, maxWeek = 20, currentWeek = 8, pinned = false)
        assertFalse(entries.any { it.id == THIS_WEEK_MENU_ID })
        assertTrue(entries.all { it.id.toIntOrNull() != null })
    }

    @Test
    fun `周次行本身的勾选跟着当前查看的周走`() {
        val entries = weekMenuEntries(week = 3, maxWeek = 20, currentWeek = 8, pinned = false)
        assertEquals(listOf("3"), entries.filter { it.checked }.map { it.id })
    }
}
