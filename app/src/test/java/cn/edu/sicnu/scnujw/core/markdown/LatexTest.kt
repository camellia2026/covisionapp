package cn.edu.sicnu.scnujw.core.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * LaTeX 子集解析（2.2.21）。
 *
 * 重点与 `MarkdownTest` 同一条：**流式半截输入不炸、不吞内容**。解析器每来一段增量文本
 * 都要重跑一次，它在半截状态下抛异常，用户看到的就是整条消息消失。
 *
 * 断言尽量落在「结构对不对」上（`LxNode.Frac` 有几个子节点、`Fallback` 有没有把源码留住），
 * 而不是逐字段比对整棵树 —— 后者会把实现细节钉死，改一点排版就得重写测试。
 */
class LatexTest {

    private fun parse(src: String): List<LxNode> =
        (Latex.parse(src) as? LxNode.Row)?.items ?: listOf(Latex.parse(src))

    /** 递归找出所有满足条件的节点。`{}` 会包一层 Row，直接取 `items` 往往差一层。 */
    private fun all(src: String, pred: (LxNode) -> Boolean): List<LxNode> {
        val out = ArrayList<LxNode>()
        fun walk(n: LxNode) {
            if (pred(n)) out += n
            when (n) {
                is LxNode.Row -> n.items.forEach(::walk)
                is LxNode.Frac -> { n.num.forEach(::walk); n.den.forEach(::walk) }
                is LxNode.Sqrt -> { n.body.forEach(::walk); n.index?.forEach(::walk) }
                is LxNode.Scripts -> {
                    walk(n.base); n.sup?.forEach(::walk); n.sub?.forEach(::walk)
                }
                is LxNode.Delim -> n.body.forEach(::walk)
                is LxNode.BigOp -> { n.sup?.forEach(::walk); n.sub?.forEach(::walk) }
                is LxNode.Accent -> n.body.forEach(::walk)
                is LxNode.Styled -> n.body.forEach(::walk)
                is LxNode.Matrix -> n.rows.forEach { r -> r.forEach { c -> c.forEach(::walk) } }
                else -> Unit
            }
        }
        walk(Latex.parse(src))
        return out
    }

    @Test
    fun `分式解析出分子分母两个子树`() {
        val frac = parse("\\frac{a}{b}").single() as LxNode.Frac
        assertEquals(listOf(LxNode.Sym("a", LxKind.Var)), frac.num)
        assertEquals(listOf(LxNode.Sym("b", LxKind.Var)), frac.den)
    }

    @Test
    fun `分式三层嵌套不丢内容`() {
        val fracs = all("\\frac{\\frac{\\frac{a}{b}}{c}}{d}") { it is LxNode.Frac }
        assertEquals(3, fracs.size)
        val outer = fracs[0] as LxNode.Frac
        assertEquals(listOf(LxNode.Sym("d", LxKind.Var)), outer.den)
    }

    @Test
    fun `上下标同时出现时都挂在同一个基座上`() {
        val s = parse("x_i^2").single() as LxNode.Scripts
        assertEquals(LxNode.Sym("x", LxKind.Var), s.base)
        assertEquals(listOf(LxNode.Sym("2", LxKind.Num)), s.sup)
        assertEquals(listOf(LxNode.Sym("i", LxKind.Var)), s.sub)
    }

    @Test
    fun `上标不带花括号只吃紧跟的一个字符`() {
        // TeX 的规矩：`x^12` 是 x 的一次方后跟 12，不是 x 的 12 次方
        val s = parse("x^12").first() as LxNode.Scripts
        assertEquals(listOf(LxNode.Sym("1", LxKind.Num)), s.sup)
        assertEquals(2, parse("x^12").size)
    }

    @Test
    fun `根号可选次数被解析成索引子树`() {
        val plain = parse("\\sqrt{x}").single() as LxNode.Sqrt
        assertEquals(null, plain.index)
        val cubed = parse("\\sqrt[3]{x}").single() as LxNode.Sqrt
        assertEquals(listOf(LxNode.Sym("3", LxKind.Upright)), cubed.index)
    }

    @Test
    fun `希腊字母映射到单字符且标记为希腊`() {
        val items = parse("\\alpha\\Gamma")
        assertTrue(items.any { it == LxNode.Sym("α", LxKind.Greek) })
        assertTrue(items.any { it == LxNode.Sym("Γ", LxKind.Upright) })
    }

    @Test
    fun `未知命令降级为源码文本而不是抛出`() {
        val nodes = all("\\overbrace{a+b}") { true }
        assertTrue(nodes.any { it is LxNode.Fallback && it.tex == "\\overbrace" })
        // 后面的内容照常解析：只吞这一条命令，不吞正文
        assertTrue(nodes.filterIsInstance<LxNode.Sym>().any { it.text == "a" })
        assertTrue(nodes.filterIsInstance<LxNode.Sym>().any { it.text == "b" })
    }

    @Test
    fun `分式缺少分母时不抛异常`() {
        val frac = parse("\\frac{a}").single() as LxNode.Frac
        assertTrue(frac.den.isEmpty())
    }

    @Test
    fun `未闭合环境读到结尾并保留内容`() {
        val matrix = all("\\begin{cases} 1 & x>0") { it is LxNode.Matrix }
            .filterIsInstance<LxNode.Matrix>().single()
        assertEquals(MatrixEnv.Cases, matrix.env)
        assertTrue(matrix.rows.isNotEmpty())
        assertTrue("单元格内容不能丢", matrix.rows.single().isNotEmpty())
    }

    @Test
    fun `矩阵按行与单元格切开`() {
        val m = parse("\\begin{pmatrix} a & b \\\\ c & d \\end{pmatrix}")
            .filterIsInstance<LxNode.Matrix>().single()
        assertEquals(MatrixEnv.Paren, m.env)
        assertEquals(2, m.rows.size)
        assertEquals(2, m.rows[0].size)
    }

    @Test
    fun `左花括号未闭合时读到结尾也不吞内容`() {
        val items = parse("\\frac{a}{b")
        val frac = items.single() as LxNode.Frac
        assertEquals(listOf(LxNode.Sym("a", LxKind.Var)), frac.num)
        assertEquals(listOf(LxNode.Sym("b", LxKind.Var)), frac.den)
    }

    @Test
    fun `嵌套深度超限时整体降级为源码`() {
        val deep = "\\frac{".repeat(60) + "x" + "}{y}".repeat(60)
        val node = Latex.parse(deep)
        assertTrue("超深嵌套必须降级而不是抛异常或栈溢出", node is LxNode.Fallback)
    }

    @Test
    fun `源码过长时整体降级为源码`() {
        val long = "a".repeat(Latex.MAX_TEX + 10)
        assertTrue(Latex.parse(long) is LxNode.Fallback)
    }

    @Test
    fun `任何半截公式都不抛异常`() {
        val halves = listOf(
            "\\", "\\f", "\\frac", "\\frac{", "\\frac{a}", "\\frac{a}{", "\\frac{a}{b",
            "\\sqrt", "\\sqrt[", "\\sqrt[3", "\\text{", "{", "}", "^", "_", "\\left(",
            "\\left( \\frac{a}{b}", "\\color{red", "\\begin{matrix} a &", "\\begin{",
            "\\mathrm{", "\\vec{", "\\overline", "\\mathbb{R",
        )
        for (h in halves) {
            val node = Latex.parse(h) // 不抛就算过
            assertTrue("空源码不应降级", h.isEmpty() || node !is LxNode.Fallback || node.tex.isNotEmpty())
        }
    }

    @Test
    fun `同一个源码两次解析结果完全相等`() {
        val src = "\\frac{-b \\pm \\sqrt{b^2-4ac}}{2a}"
        assertEquals(Latex.parse(src), Latex.parse(src))
    }

    @Test
    fun `颜色名与十六进制都被解析出来`() {
        assertEquals(LxColor.Named("red"), Latex.parseColor("Red"))
        assertEquals(LxColor.Argb(0xFFFF0000.toInt()), Latex.parseColor("#FF0000"))
        assertEquals(LxColor.Argb(0xFFFF0000.toInt()), Latex.parseColor("#F00"))
        assertEquals(null, Latex.parseColor("  "))
    }

    @Test
    fun `函数名整体正体而不是逐字母斜体`() {
        val items = parse("\\sin x")
        assertTrue(items.any { it == LxNode.Sym("sin", LxKind.Func) })
    }

    @Test
    fun `求和与积分是大运算符节点`() {
        val sum = parse("\\sum_{i=1}^{n} a_i").filterIsInstance<LxNode.BigOp>().single()
        assertEquals("∑", sum.sym)
        val int = parse("\\int_0^1 f").filterIsInstance<LxNode.BigOp>().single()
        assertEquals("∫", int.sym)
    }
}
