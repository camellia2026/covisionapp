package cn.edu.sicnu.scnujw.core.jwcxk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class TeachingWeekTest {

    @Test
    fun `起始日与当天相差整周时按周计`() {
        // 2026-09-02 是周三，2026-10-21 也是周三：正好 7 个整周之后 → 第 8 周
        assertEquals(8, TeachingWeek.weekOf("2026-09-02", null, LocalDate.of(2026, 10, 21)))
    }

    @Test
    fun `起始日带时间后缀也能解析`() {
        assertEquals(8, TeachingWeek.weekOf("2026-09-02 00:00:00", null, LocalDate.of(2026, 10, 21)))
    }

    @Test
    fun `起始日缺失时用快照周次`() {
        assertEquals(5, TeachingWeek.weekOf(null, 5, LocalDate.of(2026, 10, 21)))
        assertEquals(5, TeachingWeek.weekOf("", 5, LocalDate.of(2026, 10, 21)))
    }

    @Test
    fun `起始日非法时用快照周次`() {
        assertEquals(3, TeachingWeek.weekOf("not-a-date", 3, LocalDate.of(2026, 10, 21)))
    }

    @Test
    fun `算出的周次越界时回落到快照周次`() {
        // 学期已过 40 周：超出 1..30，视为不可信
        assertEquals(12, TeachingWeek.weekOf("2025-01-01", 12, LocalDate.of(2026, 10, 21)))
    }

    @Test
    fun `没有任何可用周次时返回 null`() {
        assertNull(TeachingWeek.weekOf(null, 0, LocalDate.of(2026, 10, 21)))
        assertNull(TeachingWeek.weekOf(null, 99, LocalDate.of(2026, 10, 21)))
    }
}
