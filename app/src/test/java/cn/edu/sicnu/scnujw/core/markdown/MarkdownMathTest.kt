package cn.edu.sicnu.scnujw.core.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Markdown 里的公式切分（2.2.21）。
 *
 * 与 `MarkdownTest` 分开放：那边 14 个用例是**已上线行为**的契约，一条都不改；
 * 这边只钉新加的 `$` / `$$` / `\$` / `\(…\)` 规则。
 *
 * 最要紧的两条：
 *  1. 行内 `$` 的**四条拒绝规则**（空白、数字、长度）—— 中文里「学费 $5 和 $10」
 *     是真实会出现的写法，误判成公式比不渲染更糟；
 *  2. 每个前缀都不抛、且增量解析（[MarkdownMemo]）与整段解析逐块相等 —— 流式时
 *     文本是半截的，这两条任何一条不成立，用户看到的就是闪烁或丢字。
 *
 * 注：Kotlin 字符串里 `$` 是模板起始符，所以下面统一写 `\$`。
 */
class MarkdownMathTest {

    private fun spans(src: String) = Markdown.parseInline(src)

    @Test
    fun `行内公式被识别为一个数学片段`() {
        assertEquals(listOf(MdSpan.Math("x^2")), spans("\$x^2\$"))
    }

    @Test
    fun `双美元号独占一行时成为块级公式`() {
        val blocks = Markdown.parse("\$\$\\frac{a}{b}\$\$")
        assertEquals(listOf(MdBlock.MathBlock("\\frac{a}{b}")), blocks)
    }

    @Test
    fun `双美元号跨行且未闭合时读到结尾也不抛`() {
        val blocks = Markdown.parse("\$\$\n\\frac{a}{b}")
        val math = blocks.filterIsInstance<MdBlock.MathBlock>().single()
        assertTrue(math.tex.contains("frac"))
    }

    @Test
    fun `块级公式不会并进上一段`() {
        val blocks = Markdown.parse("前面的话\n\n\$\$\nx\n\$\$")
        assertEquals(2, blocks.size)
        assertTrue(blocks[0] is MdBlock.Paragraph)
        assertTrue(blocks[1] is MdBlock.MathBlock)
    }

    @Test
    fun `美元号后面跟空白时不当作公式`() {
        assertEquals(listOf(MdSpan.Text("\$ x\$")), spans("\$ x\$"))
    }

    @Test
    fun `价格写法里的两个美元号不被误判为公式`() {
        // 典型的「学费 $5 和 $10」：闭合之后紧跟数字
        val result = spans("学费 \$5 和 \$10")
        assertTrue("不能出现公式片段", result.none { it is MdSpan.Math })
    }

    @Test
    fun `转义的美元号保持字面`() {
        assertEquals(listOf(MdSpan.Text("\$5")), spans("\\\$5"))
    }

    @Test
    fun `公式里的星号不当斜体`() {
        assertEquals(listOf(MdSpan.Math("a*b*c")), spans("\$a*b*c\$"))
    }

    @Test
    fun `行内代码里的美元号不解析`() {
        assertEquals(listOf(MdSpan.Code("\$a\$")), spans("`\$a\$`"))
    }

    @Test
    fun `一句话里第一个公式渲染，落单的美元号保留字面`() {
        val result = spans("\$a\$ 和 \$b")
        assertEquals(2, result.size)
        assertEquals(MdSpan.Math("a"), result[0])
        // 落单的第二个 `$b` 原样留在文字里（注意：引用与这里都是反斜杠写法）
        assertEquals(MdSpan.Text(" 和 " + charArrayOf('$').concatToString() + "b"), result[1])
    }

    @Test
    fun `反斜杠括号也是公式`() {
        assertEquals(listOf(MdSpan.Math("x")), spans("\\(x\\)"))
        assertEquals(listOf(MdSpan.Math("x", display = true)), spans("\\[x\\]"))
    }

    @Test
    fun `半截契约：样例文本的每一个前缀都不抛异常`() {
        val sample = "先看 \$\\frac{a}{b}\$ 与 \$x_i^2\$，再看\n\n\$\$\\sum_{i=1}^{n} i\$\$\n\n" +
            "还有价格 \$5 和 \$10、转义 \\\$3、代码 `\$c\$`，最后 \\begin{pmatrix} a & b \\end{pmatrix} 收尾。"
        for (i in 0..sample.length) {
            val prefix = sample.substring(0, i)
            Markdown.parse(prefix)   // 不抛就算过
            Markdown.parseInline(prefix)
        }
    }

    @Test
    fun `前缀解析：备忘录增量结果与整段解析逐块相等`() {
        val sample = "第一段\n\n- 列表一\n- 列表二\n\n```kotlin\nval a = 1\n\nval b = 2\n```\n\n" +
            "\$\$\n\\frac{a}{b}\n\$\$\n\n结尾段落 \$x\$ 收尾"
        val memo = MarkdownMemo()
        for (i in 1..sample.length) {
            val prefix = sample.substring(0, i)
            assertEquals("前缀 \$i 的增量解析应与整段一致".replace("\$i", i.toString()), Markdown.parse(prefix), memo.parse(prefix))
        }
    }

    @Test
    fun `备忘录在文本被整体替换时也正确`() {
        val memo = MarkdownMemo()
        assertEquals(Markdown.parse("a"), memo.parse("a"))
        // 换了一段完全不同的话（切会话/重新生成）
        assertEquals(Markdown.parse("# 新标题"), memo.parse("# 新标题"))
    }

    @Test
    fun `代码块里的美元号不是公式`() {
        val blocks = Markdown.parse("```\n\$a\$ \$\$b\$\$\n```")
        val code = blocks.single() as MdBlock.CodeBlock
        assertTrue(code.code.contains("\$a\$"))
    }
}
