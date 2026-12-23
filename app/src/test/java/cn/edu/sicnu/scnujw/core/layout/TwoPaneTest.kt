package cn.edu.sicnu.scnujw.core.layout

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 双栏断点：800dp 竖屏平板仍是单列，900dp 起才开双栏。 */
class TwoPaneTest {

    @Test
    fun `900dp 是双栏下限`() {
        assertFalse(isTwoPane(899, 1280))
        assertTrue(isTwoPane(900, 1280))
        assertTrue(isTwoPane(1280, 800))
    }

    @Test
    fun `手机任何宽度都不开双栏`() {
        assertFalse(isTwoPane(360, 800))
        assertFalse(isTwoPane(412, 915))
        assertFalse(isTwoPane(800, 360))
        // 手机横屏 915×412 虽然宽 915，但不是平板，仍走单列
        assertFalse(isTwoPane(915, 412))
        // 800×1280 竖屏平板：有左轨，但内容单列
        assertFalse(isTwoPane(800, 1280))
    }

    @Test
    fun `非法宽度不崩溃`() {
        assertFalse(isTwoPane(0, 0))
        assertFalse(isTwoPane(-1, 800))
    }
}
