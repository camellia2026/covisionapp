package cn.edu.sicnu.scnujw.ui.calendar

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 校历「打开即本周」的定位下标（2.2.2）。
 *
 * 换算错一格就意味着打开时停在上一周或下一周 —— 而这种偏差在真机上只表现为
 * 「怎么每次都要我自己滑一下」，很容易被当成偶发。这里把两种栏位的偏移都锁住。
 */
class CalendarAnchorTest {

    @Test
    fun `手机列表：学期 chip 汇总卡 顶封口 之后才是第 1 周`() {
        // 项序：0 学期 chip、1 汇总卡、2 周次卡顶封口、3 第 1 周 …
        assertEquals(3, calendarAnchorIndex(headItems = 3, week = 1))
        assertEquals(10, calendarAnchorIndex(headItems = 3, week = 8))
        assertEquals(22, calendarAnchorIndex(headItems = 3, week = 20))
    }

    @Test
    fun `平板每一栏：汇总卡与顶封口之后才是第 1 周`() {
        assertEquals(2, calendarAnchorIndex(headItems = 2, week = 1))
        assertEquals(9, calendarAnchorIndex(headItems = 2, week = 8))
    }

    @Test
    fun `历史学期没有本周时回到顶部`() {
        assertEquals(0, calendarAnchorIndex(headItems = 3, week = null))
        assertEquals(0, calendarAnchorIndex(headItems = 2, week = 0))
        assertEquals(0, calendarAnchorIndex(headItems = 2, week = -3))
    }
}
