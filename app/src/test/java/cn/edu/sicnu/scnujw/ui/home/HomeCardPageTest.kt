package cn.edu.sicnu.scnujw.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/**
 * 课程卡两页的翻页规则（2.2.4）。
 *
 * 锁的是三件事，任何一条错了用户都能立刻感觉到：
 *  1. 自动值（21:00 后且课已上完）该翻就翻；
 *  2. 学生手动滑到的页，在自动值没变时**不许**被 30 秒一次的重组拽回去；
 *  3. 跨零点必须回今日，否则昨晚停在「明日」的卡第二天早上还说明天。
 */
class HomeCardPageTest {

    private val today = LocalDate.of(2026, 12, 10)
    private val nextDay = LocalDate.of(2026, 12, 11)

    @Test
    fun `自动值未翻时沿用学生手动选的页`() {
        assertEquals(HomeCardPage.TOMORROW, HomeCardPage.pageOf(false, today, today, 1))
        assertEquals(HomeCardPage.TODAY, HomeCardPage.pageOf(false, today, today, 0))
    }

    @Test
    fun `自动值翻真时强制明日，压过手动选的今日`() {
        assertEquals(HomeCardPage.TOMORROW, HomeCardPage.pageOf(true, today, today, 0))
    }

    @Test
    fun `跨零点回今日`() {
        // 昨晚停在明日，今天早上已经换了一天
        assertEquals(HomeCardPage.TODAY, HomeCardPage.pageOf(false, nextDay, today, 1))
        // 连自动值都为真也要先落回今日（新的一天重新开始算）
        assertEquals(HomeCardPage.TODAY, HomeCardPage.pageOf(true, nextDay, today, 1))
    }

    @Test
    fun `首次组合没有历史日期时不误判跨天`() {
        assertEquals(HomeCardPage.TODAY, HomeCardPage.pageOf(false, today, null, 0))
        assertEquals(HomeCardPage.TOMORROW, HomeCardPage.pageOf(true, today, null, 0))
    }

    @Test
    fun `越界的手动值被夹回两页内`() {
        assertEquals(HomeCardPage.TOMORROW, HomeCardPage.pageOf(false, today, today, 7))
        assertEquals(HomeCardPage.TODAY, HomeCardPage.pageOf(false, today, today, -3))
    }

    @Test
    fun `滑动只在两页之间移动，不越界`() {
        assertEquals(HomeCardPage.TOMORROW, HomeCardPage.swipe(HomeCardPage.TODAY, forward = true))
        assertEquals(HomeCardPage.TOMORROW, HomeCardPage.swipe(HomeCardPage.TOMORROW, forward = true))
        assertEquals(HomeCardPage.TODAY, HomeCardPage.swipe(HomeCardPage.TOMORROW, forward = false))
        assertEquals(HomeCardPage.TODAY, HomeCardPage.swipe(HomeCardPage.TODAY, forward = false))
    }
}
