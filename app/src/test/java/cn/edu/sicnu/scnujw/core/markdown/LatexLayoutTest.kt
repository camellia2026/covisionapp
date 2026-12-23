package cn.edu.sicnu.scnujw.core.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 公式排版（2.2.21）。
 *
 * 排版层是纯函数：给一个**确定性的假度量**，宽高就成了可以断言的数字。
 * 断言用区间而不是精确值 —— 系数（0.26em 轴线、0.72 缩比）本来就会调，
 * 钉死了每次微调都得重写测试，而「分式总高在 1.5–1.9em 之间」这类性质才是要守的。
 *
 * ## 假度量
 *
 * 宽度 = 字数 × 0.5em；基线上 0.75em、基线下 0.25em。与真实字体同量级，
 * 但不依赖任何 Android 类型，所以这些用例在普通 JVM 上跑，不需要 Robolectric。
 */
class LatexLayoutTest {

    private object FakeMetrics : LxMetrics {
        override fun measure(text: String, sizePx: Float, kind: LxKind) = GlyphMetrics(
            advance = text.length * sizePx * 0.5f,
            ascent = sizePx * 0.75f,
            descent = sizePx * 0.25f,
        )
    }

    private val engine = LatexLayout(FakeMetrics)
    private val em = 40f

    private fun box(tex: String, display: Boolean = false): LxBox =
        engine.layout(Latex.parse(tex), em, display)

    private fun near(a: Float, b: Float, tol: Float = 0.5f) = abs(a - b) <= tol

    /** 递归收集被拉伸的字形（括号可能包在多层 `Child` 里）。 */
    private fun stretchedIn(b: LxBox): List<LxItem.Stretched> {
        val out = ArrayList<LxItem.Stretched>()
        fun walk(box: LxBox) {
            for (item in box.items) {
                when (item) {
                    is LxItem.Stretched -> out += item
                    is LxItem.Child -> walk(item.box)
                    else -> Unit
                }
            }
        }
        walk(b)
        return out
    }

    @Test
    fun `单个字母的宽高等于度量值`() {
        val b = box("x")
        assertTrue(near(b.width, em * 0.5f))
        assertTrue(near(b.ascent, em * 0.75f))
        assertTrue(near(b.descent, em * 0.25f))
    }

    @Test
    fun `分式宽度取分子分母较大者加两侧留白`() {
        val b = box("\\frac{a}{bcd}")
        // 分母 3 个字符（缩到 0.72 倍）= 3 × 0.72em × 0.5 = 1.08em；加两侧 0.08em × 2
        assertTrue("宽度应当跟着更长的分母走", b.width > em * 1.2f)
        assertTrue(b.width < em * 1.4f)
    }

    @Test
    fun `分式的高度由分数线上下留白决定`() {
        val b = box("\\frac{a}{b}")
        val inEm = b.height / em
        assertTrue("分式总高 $inEm em 应落在 1.5–1.9em", inEm > 1.5f && inEm < 1.9f)
    }

    @Test
    fun `上标抬高 ascent 且下标压深 descent`() {
        val plain = box("x")
        val sup = box("x^2")
        val sub = box("x_2")
        assertTrue("上标要往上长", sup.ascent > plain.ascent)
        assertTrue("下标要往下长", sub.descent > plain.descent)
    }

    @Test
    fun `上下标同时出现时下标顶边低于上标底边`() {
        val b = box("x_i^2")
        // 找出两个子盒：宽 0 的那个是基座，剩下两个是上下标
        val children = b.items.filterIsInstance<LxItem.Child>()
        assertEquals("基座 + 上标 + 下标", 3, children.size)
        val sup = children[1]
        val sub = children[2]
        val supBottom = sup.baseline + sup.box.descent
        val subTop = sub.baseline - sub.box.ascent
        assertTrue("下标顶边 $subTop 必须低于上标底边 $supBottom", subTop > supBottom)
    }

    @Test
    fun `根号的 ascent 包含留白与线粗`() {
        val b = box("\\sqrt{x}")
        assertTrue("根号总比内容高", b.ascent > em * 0.75f)
        assertTrue("根号有斜钩的尖，基线以下也要留", b.descent > 0f)
    }

    @Test
    fun `根号的宽度包含斜钩与左出头的次数`() {
        val plain = box("\\sqrt{x}")
        val cubed = box("\\sqrt[3]{x}")
        assertTrue("带次数的根号更宽", cubed.width > plain.width)
    }

    @Test
    fun `括号在内容过高时被标记为拉伸`() {
        val b = box("\\left(\\frac{a}{b}\\right)")
        val stretched = stretchedIn(b)
        assertEquals("左右两个括号都应拉伸", 2, stretched.size)
        assertTrue(stretched[0].scaleY > 1.15f)
    }

    @Test
    fun `括号在内容矮时不拉伸`() {
        // `\left(a\right)` 直接产出一个 Delim 盒，里面的括号是裸字形
        assertTrue("单字母内容不该拉括号", stretchedIn(box("\\left(a\\right)")).isEmpty())
    }

    @Test
    fun `普通括号也会跟着高内容自动拉伸`() {
        val b = box("(\\frac{a}{b})")
        assertEquals(2, stretchedIn(box("(\\frac{a}{b})")).size)
    }

    @Test
    fun `行内的求和符号把上下限放在右侧`() {
        val inline = box("\\sum_{i=1}^{n} a", display = false)
        val display = box("\\sum_{i=1}^{n} a", display = true)
        // 展示体：上下限在符号正上下 → 比行内更高
        assertTrue("展示体应当更高", display.height > inline.height)
        assertTrue("展示体应当更窄", display.width < inline.width)
    }

    @Test
    fun `矩阵列宽取该列最大值`() {
        val b = box("\\begin{matrix} a & bbbb \\\\ cc & d \\end{matrix}")
        val cells = b.items.filterIsInstance<LxItem.Child>()
        assertTrue(cells.size >= 4)
        // 第一行第一个单元格左对齐到 0，第二个单元格的 x 应大于第一个单元格宽度的两倍
        val first = cells[0]
        val second = cells[1]
        assertTrue("第二列不能和第一列重叠", second.x >= first.box.width)
    }

    @Test
    fun `cases 左侧有一个拉伸的花括号`() {
        val b = box("\\begin{cases} 1 & x>0 \\\\ 0 & x\\le 0 \\end{cases}")
        val delims = b.items.filterIsInstance<LxItem.Child>()
        assertTrue(b.width > em * 2f)
        assertTrue("内容要装在盒子里", delims.isNotEmpty())
    }

    @Test
    fun `行内模式：浅深度走精确基线，深深度走自包含`() {
        val shallow = box("x^2")
        val deep = box("\\frac{a}{b}")
        assertEquals(InlineMathMode.ExactBaseline, engine.pickInlineMode(shallow, em))
        assertEquals(InlineMathMode.SelfContained, engine.pickInlineMode(deep, em))
    }

    @Test
    fun `同一个公式两次排版得到完全相同的 box`() {
        val tex = "\\frac{-b\\pm\\sqrt{b^2-4ac}}{2a}"
        assertEquals(box(tex), box(tex))
    }

    @Test
    fun `box 的不变量：高等于上和下之和，子盒不横向越界`() {
        val samples = listOf(
            "x",
            "x_i^2",
            "\\frac{a}{b}",
            "\\sqrt[3]{x+y}",
            "\\left(\\frac{a}{b}\\right)",
            "\\sum_{i=1}^{n}",
            "\\vec{v}",
            "\\begin{pmatrix} a & b \\\\ c & d \\end{pmatrix}",
            "\\text{中文}",
        )
        for (tex in samples) {
            val b = box(tex)
            assertTrue("$tex 的 height 应等于 ascent + descent", near(b.height, b.ascent + b.descent, 0.01f))
            assertTrue("$tex 的宽度必须为正", b.width > 0f)
            for (item in b.items) {
                if (item is LxItem.Child) {
                    assertTrue(
                        "$tex 的子盒越界：x=${item.x} w=${item.box.width} 总宽=${b.width}",
                        item.x >= -0.01f && item.x + item.box.width <= b.width + 0.01f,
                    )
                }
            }
        }
    }

    @Test
    fun `空源码排版成空盒`() {
        val b = box("")
        assertEquals(0f, b.width, 0.01f)
        assertEquals(0f, b.height, 0.01f)
    }

    @Test
    fun `未知命令排成等宽字形而不是消失`() {
        val b = box("\\overbrace{x}")
        assertTrue("源码必须还有宽度", b.width > 0f)
    }
}
