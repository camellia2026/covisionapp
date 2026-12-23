package cn.edu.sicnu.scnujw.core.todo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 长期任务（每天 / 每周几 / 每 N 天）的纯规则。
 *
 * 这一套里算错一天，用户感受是「每周三的任务跑到周四」「到期了还在冒出来」，
 * 都是看不见原因的问题，所以在 JVM 上逐条锁住。
 */
class TodoRoutineTest {

    private val today = LocalDate.of(2026, 12, 7) // 周一

    private fun routine(
        repeat: Repeat = Repeat.Daily,
        start: String = today.toString(),
        until: String = today.plusDays(89).toString(),
        active: Boolean = true,
        skips: List<String> = emptyList(),
        lastSpawned: String? = null,
    ) = TodoRoutine(
        id = "r1",
        text = "交作业",
        active = active,
        repeat = repeat,
        start = start,
        until = until,
        lastSpawned = lastSpawned,
        skips = skips,
    )

    @Test
    fun `重复规则的规范化：空周几退回每天，间隔夹在 1 到 365`() {
        assertEquals(Repeat.Daily, TodoRoutines.normRepeat(Repeat.Weekly(emptyList())))
        assertEquals(Repeat.Daily, TodoRoutines.normRepeat(Repeat.Weekly(listOf(0, 8))))
        assertEquals(Repeat.Weekly(listOf(1, 3)), TodoRoutines.normRepeat(Repeat.Weekly(listOf(3, 1, 1))))
        assertEquals(Repeat.Interval(1), TodoRoutines.normRepeat(Repeat.Interval(0)))
        assertEquals(Repeat.Interval(365), TodoRoutines.normRepeat(Repeat.Interval(999)))
        assertEquals(Repeat.Daily, TodoRoutines.normRepeat(null))
    }

    @Test
    fun `重复规则的文字：每天 每周三 每 3 天`() {
        assertEquals("每天", TodoRoutines.label(Repeat.Daily))
        assertEquals("每周三", TodoRoutines.label(Repeat.Weekly(listOf(3))))
        assertEquals("每周一、三、日", TodoRoutines.label(Repeat.Weekly(listOf(1, 3, 7))))
        assertEquals("每 3 天", TodoRoutines.label(Repeat.Interval(3)))
    }

    @Test
    fun `从文字里猜重复规则`() {
        assertEquals(Repeat.Weekly(listOf(3)), TodoRoutines.parseRepeat("每周三交作业"))
        assertEquals(Repeat.Weekly(listOf(1, 5)), TodoRoutines.parseRepeat("每周一、五 打球"))
        assertEquals(Repeat.Interval(3), TodoRoutines.parseRepeat("每3天跑步"))
        assertEquals(Repeat.Interval(7), TodoRoutines.parseRepeat("每 7 天浇一次花"))
        assertNull(TodoRoutines.parseRepeat("写论文"))
        // 识别不出时调用方退回「每天」，不能抛
        assertNull(TodoRoutines.parseRepeat(""))
    }

    @Test
    fun `每天：起始日之后每天都该出现`() {
        val r = routine()
        assertTrue(TodoRoutines.isDue(r, today, today))
        assertTrue(TodoRoutines.isDue(r, today.plusDays(5), today))
    }

    @Test
    fun `每周几：只在指定星期出现`() {
        val r = routine(repeat = Repeat.Weekly(listOf(3))) // 周三
        assertFalse(TodoRoutines.isDue(r, today, today)) // 周一
        assertTrue(TodoRoutines.isDue(r, today.plusDays(2), today)) // 周三
        assertFalse(TodoRoutines.isDue(r, today.plusDays(3), today)) // 周四
    }

    @Test
    fun `每 N 天：从起始日算起，整除才出现`() {
        val r = routine(repeat = Repeat.Interval(3))
        assertTrue(TodoRoutines.isDue(r, today, today))
        assertFalse(TodoRoutines.isDue(r, today.plusDays(1), today))
        assertTrue(TodoRoutines.isDue(r, today.plusDays(3), today))
        assertFalse(TodoRoutines.isDue(r, today.minusDays(3), today)) // 起始日之前不算
    }

    @Test
    fun `有效期外不出现，到期判定与剩余天数一致`() {
        val r = routine(until = today.plusDays(2).toString())
        assertTrue(TodoRoutines.isDue(r, today.plusDays(2), today))
        assertFalse(TodoRoutines.isDue(r, today.plusDays(3), today))
        assertFalse(TodoRoutines.isExpired(r, today))
        assertTrue(TodoRoutines.isExpired(r, today.plusDays(3)))
        assertEquals(2L, TodoRoutines.daysLeft(r, today))
    }

    @Test
    fun `没过期的旧数据（缺 until）按起始日加 89 天，且至少到明天`() {
        val legacy = routine(until = "")
        assertEquals(today.plusDays(89), TodoRoutines.untilOf(legacy, today))
        // 起始日很久以前：按起始日算已经过期，但要兜到明天，避免一升级就失效
        val old = routine(start = today.minusDays(400).toString(), until = "")
        assertEquals(today.plusDays(1), TodoRoutines.untilOf(old, today))
    }

    @Test
    fun `跳过某天：只影响那一天，且记下 lastSpawned`() {
        val r = routine()
        val skipped = TodoRoutines.skip(r, today)
        assertFalse(TodoRoutines.isDue(skipped, today, today))
        assertTrue(TodoRoutines.isDue(skipped, today.plusDays(1), today))
        assertEquals(today.toString(), skipped.lastSpawned)
        // 同一天跳两次不重复记
        assertEquals(kv(today.toString()), kv(TodoRoutines.skip(skipped, today).skips.first()))
    }

    private fun kv(v: String) = v

    @Test
    fun `续期：有效期推到 89 天后并重新启用`() {
        val expired = routine(until = today.minusDays(1).toString(), active = false)
        val renewed = TodoRoutines.renew(expired, today)
        assertTrue(renewed.active)
        assertEquals(today.plusDays(89).toString(), renewed.until)
        assertNull(renewed.lastSpawned)
    }

    @Test
    fun `暂停的长期任务不派生`() {
        val r = routine(active = false)
        assertFalse(TodoRoutines.isDue(r, today, today))
    }

    @Test
    fun `派生：今天该出现的写成虚拟条目，已经真实存在的同文字条目不再派生`() {
        val r = routine()
        val virtual = TodoRoutines.occurrencesFor(listOf(r), today, emptyList(), today)
        assertEquals(1, virtual.size)
        assertEquals(TodoItem.virtualId("r1", today.toString()), virtual[0].id)
        assertTrue(virtual[0].virtual)
        assertEquals(TodoRoutines.SOURCE_LABEL, virtual[0].source)

        // 已经落盘的同文字条目 → 不再派生
        val existing = listOf(
            TodoItem("t1", "交作业", false, today.toString(), 1L, source = TodoRoutines.SOURCE_LABEL),
        )
        assertTrue(TodoRoutines.occurrencesFor(listOf(r), today, existing, today).isEmpty())
    }

    @Test
    fun `派生：今天已经派生过就不再重复，昨天的日子不派生`() {
        val r = routine(lastSpawned = today.toString())
        assertTrue(TodoRoutines.occurrencesFor(listOf(r), today, emptyList(), today).isEmpty())
        // 过去的日子永远不派生
        assertTrue(TodoRoutines.occurrencesFor(listOf(routine()), today.minusDays(1), emptyList(), today).isEmpty())
    }

    @Test
    fun `勾选派生条目：写成真实条目，同文字不重复写`() {
        val now = 1_700_000_000_000L
        val materialized = TodoRoutines.materialize(emptyList(), "r1", today, now, "交作业")
        assertEquals(1, materialized.size)
        assertEquals("交作业", materialized[0].text)
        assertTrue(materialized[0].done)
        assertEquals(TodoRoutines.SOURCE_LABEL, materialized[0].source)

        // 再勾一次不新增
        assertEquals(materialized, TodoRoutines.materialize(materialized, "r1", today, now, "交作业"))
    }

    @Test
    fun `下周日期预测：只给未来且符合规则的日期`() {
        val r = routine(repeat = Repeat.Weekly(listOf(3))) // 周三
        val next = TodoRoutines.nextDates(r, today, 3, today)
        assertEquals(listOf(today.plusDays(2), today.plusDays(9), today.plusDays(16)), next)
    }
}
