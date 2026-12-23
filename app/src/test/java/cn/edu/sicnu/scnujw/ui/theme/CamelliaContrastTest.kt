package cn.edu.sicnu.scnujw.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/**
 * 「山茶花」色板的可读性回归。
 *
 * 这组断言不是数字游戏：主题改一个 Hex 就可能把某个正文压到 AA 线下，
 * 而这种问题在真机上只会表现成「字有点糊」，很难被发现或被当作 bug 报回来。
 * 这里按 WCAG 2.1 的相对亮度公式直接算对比度，把**实际用在文字上的那几对**钉死。
 *
 * 只覆盖固定色板（不涉及动态取色）：动态色板来自系统，不归本仓库管。
 */
class CamelliaContrastTest {

    /* ───────────── WCAG 相对亮度与对比度 ───────────── */

    private fun channel(c: Float): Double {
        val v = c.toDouble()
        return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(color: Color): Double =
        0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)

    private fun contrast(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        val hi = maxOf(la, lb)
        val lo = minOf(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun assertAA(label: String, fg: Color, bg: Color, min: Double = 4.5) {
        val ratio = contrast(fg, bg)
        assertTrue("$label 对比度 $ratio 低于 $min", ratio >= min)
    }

    /* ───────────── 浅色：正文压花瓣白 ───────────── */

    @Test
    fun `浅色正文与次要文字都过 AA`() {
        val s = CamelliaScheme.Light
        assertAA("正文", s.onBackground, s.background)
        assertAA("次要文字", s.onSurfaceVariant, s.background)
        assertAA("卡面正文", s.onSurface, s.surface)
        assertAA("次要文字压卡面", s.onSurfaceVariant, s.surface)
    }

    @Test
    fun `浅色主色实底上的文字过 AA`() {
        val s = CamelliaScheme.Light
        assertAA("实底按钮", s.onPrimary, s.primary)
        assertAA("主色作为文字", s.primary, s.background)
        assertAA("主色压卡面", s.primary, s.surface)
        assertAA("玫瑰容器上文字", s.onPrimaryContainer, s.primaryContainer)
    }

    @Test
    fun `浅色次强调与错误色可读`() {
        val s = CamelliaScheme.Light
        assertAA("叶绿作为文字", s.secondary, s.background)
        assertAA("错误色作为文字", s.error, s.background)
        assertAA("错误容器上文字", s.onErrorContainer, s.errorContainer)
        assertAA("三级强调作为文字", s.tertiary, s.background)
    }

    /* ───────────── 深色：正文压叶背深绿 ───────────── */

    @Test
    fun `深色正文与次要文字都过 AA`() {
        val s = CamelliaScheme.Dark
        assertAA("正文", s.onBackground, s.background)
        assertAA("次要文字", s.onSurfaceVariant, s.background)
        assertAA("卡面正文", s.onSurface, s.surface)
        assertAA("主色作为文字", s.primary, s.background)
    }

    @Test
    fun `深色主色实底上的文字过 AA`() {
        val s = CamelliaScheme.Dark
        assertAA("实底按钮", s.onPrimary, s.primary)
        assertAA("主色容器上文字", s.onPrimaryContainer, s.primaryContainer)
        assertAA("叶绿作为文字", s.secondary, s.background)
    }

    /* ───────────── 品牌墨面 ───────────── */

    @Test
    fun `墨面上的文字过 AA`() {
        assertAA("墨面正文", CamelliaBrand.PanelText, CamelliaBrand.LeafBackdrop)
        assertAA("墨面次要文字", CamelliaBrand.PanelSecondary, CamelliaBrand.LeafBackdrop)
        assertAA("墨面强调", CamelliaBrand.Blossom, CamelliaBrand.LeafBackdrop)
        // 双层渐变的下沿比上沿更暗，正文在这里只会更清楚，但仍钉一次防止反向。
        assertAA("墨面正文压深沿", CamelliaBrand.PanelText, CamelliaBrand.LeafBackdropDeep)
    }

    /* ───────────── 课程 8 色 ───────────── */

    @Test
    fun `课程 8 色对白字全部可达`() {
        ScnuInk.Course.forEachIndexed { i, c ->
            assertAA("课程色 #$i", Color.White, c, min = 4.5)
        }
        assertEquals(8, ScnuInk.Course.size)
    }

    // ───────────── 结构约束 ─────────────

    @Test
    fun `浅色 surface 阶梯必须单调由亮到暗`() {
        val s = CamelliaScheme.Light
        val steps = listOf(
            s.surfaceContainerLowest,
            s.surfaceContainerLow,
            s.surfaceContainer,
            s.surfaceContainerHigh,
            s.surfaceContainerHighest,
        )
        val lums = steps.map { luminance(it) }
        for (i in 1 until lums.size) {
            assertTrue(
                "第 $i 档亮度 ${lums[i]} 不应高于第 ${i - 1} 档 ${lums[i - 1]}",
                lums[i] <= lums[i - 1] + 1e-9,
            )
        }
    }

    @Test
    fun `页底与卡面必须可区分`() {
        // 山茶花刻意选了「花瓣白页底 + 纯白卡面」，两者只差一档明度；
        // 这里不要求高对比，只要求卡面严格比页底亮，否则卡片的层次会反过来。
        val s = CamelliaScheme.Light
        assertTrue(
            "卡面必须比页底亮",
            luminance(s.surface) > luminance(s.background),
        )
    }

    @Test
    fun `默认配色是山茶花`() {
        // 品牌默认：从未选过配色的设备应当落在山茶花，而不是官方蓝。
        assertEquals("山茶花", ColorStyle.CAMELLIA.label)
        assertEquals(ColorStyle.CAMELLIA, ColorStyle.entries.first())
    }
}
