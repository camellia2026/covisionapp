package cn.edu.sicnu.scnujw.core.todo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * 统计：全部从完成日志算。连续打卡、近 7 天、完成率与热力图边界。
 */
class TodoStatsTest {

    private val today = LocalDate.of(2026, 12, 7)
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun at(date: LocalDate): Long =
        date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private fun doc(
        log: List<Pair<LocalDate, String>> = emptyList(),
        items: List<TodoItem> = emptyList(),
    ) = TodoDoc(
        items = items,
        log = log.map { (date, text) -> DoneEvent(text, at(date)) },
    )

    @Test
    fun `连续打卡从今天往回数`() {
        val d = doc(
            listOf(
                today to "a",
                today.minusDays(1) to "b",
                today.minusDays(2) to "c",
            ),
        )
        assertEquals(3, TodoStatsCalc.compute(d, today, zone).streakDays)
    }

    @Test
    fun `今天还没完成不算断，从昨天开始数`() {
        val d = doc(listOf(today.minusDays(1) to "b", today.minusDays(2) to "c"))
        assertEquals(2, TodoStatsCalc.compute(d, today, zone).streakDays)
    }

    @Test
    fun `中断在空缺那天`() {
        val d = doc(listOf(today to "a", today.minusDays(2) to "c"))
        assertEquals(1, TodoStatsCalc.compute(d, today, zone).streakDays)
    }

    @Test
    fun `一条都没有时连续打卡为 0`() {
        assertEquals(0, TodoStatsCalc.compute(TodoDoc(), today, zone).streakDays)
    }

    @Test
    fun `近 7 天与累计完成`() {
        val d = doc(
            listOf(
                today to "a",
                today to "b",
                today.minusDays(6) to "c",
                today.minusDays(7) to "d", // 出界
            ),
        )
        val stats = TodoStatsCalc.compute(d, today, zone)
        assertEquals(4, stats.totalDone)
        assertEquals(3, stats.last7Days)
    }

    @Test
    fun `完成率按真实条目算，没有条目时为 0`() {
        val items = listOf(
            TodoItem("a", "x", true, today.toString(), 0L),
            TodoItem("b", "y", false, today.toString(), 0L),
        )
        assertEquals(0.5f, TodoStatsCalc.compute(doc(items = items), today, zone).completionRate, 0.001f)
        assertEquals(0f, TodoStatsCalc.compute(TodoDoc(), today, zone).completionRate, 0.001f)
    }

    @Test
    fun `14 天条形按日期升序，最后一天是今天`() {
        val stats = TodoStatsCalc.compute(doc(listOf(today to "a")), today, zone)
        assertEquals(14, stats.daily.size)
        assertEquals(today, stats.daily.last().date)
        assertEquals(1, stats.daily.last().done)
    }

    @Test
    fun `热力图 15 周 × 7 天，未来日期填 0`() {
        val stats = TodoStatsCalc.compute(doc(), today, zone)
        assertEquals(15, stats.heatmap.size)
        assertTrue(stats.heatmap.all { it.size == 7 })
        // 今天之后的日子一律 0，不会因为时区换算出现负数
        assertTrue(stats.heatmap.flatten().all { it >= 0 })
    }

    @Test
    fun `最近完成最多 8 条且最新的在前`() {
        // 日志是按时间追加的：最早在前。最近 8 条倒序排列。
        val d = doc((0 until 12).map { today.minusDays(11L - it) to "t$it" })
        val recent = TodoStatsCalc.compute(d, today, zone).recent
        assertEquals(8, recent.size)
        assertEquals("t11", recent.first().text)
    }

    @Test
    fun `记录完成时追加日志，超过上限丢最早的`() {
        var d = TodoDoc()
        repeat(TodoRules.LOG_MAX + 5) {
            d = TodoStatsCalc.logDone(d, TodoItem("i$it", "t$it", true, today.toString(), it.toLong()), it.toLong())
        }
        assertEquals(TodoRules.LOG_MAX, d.log.size)
        assertEquals("t5", d.log.first().text)
    }
}
