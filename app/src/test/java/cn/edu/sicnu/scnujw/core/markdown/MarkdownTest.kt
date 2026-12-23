package cn.edu.sicnu.scnujw.core.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Markdown 子集解析。
 *
 * 重点不是「语法全不全」，而是**流式半截文本不炸、不吞内容** ——
 * 生成过程中每几个 token 都会重新解析一次，解析器在这里出错，用户看到的就是闪烁与丢字。
 */
class MarkdownTest {

    @Test
    fun `标题按级别切块`() {
        val blocks = Markdown.parse("# 一\n## 二\n### 三")
        assertEquals(3, blocks.size)
        assertEquals(MdBlock.Heading(1, "一"), blocks[0])
        assertEquals(MdBlock.Heading(2, "二"), blocks[1])
        assertEquals(MdBlock.Heading(3, "三"), blocks[2])
    }

    @Test
    fun `连续非空行合成一个段落`() {
        val blocks = Markdown.parse("第一行\n第二行\n\n另一段")
        assertEquals(2, blocks.size)
        assertEquals("第一行\n第二行", (blocks[0] as MdBlock.Paragraph).text)
        assertEquals("另一段", (blocks[1] as MdBlock.Paragraph).text)
    }

    @Test
    fun `无序与有序列表`() {
        val bullets = Markdown.parse("- 甲\n- 乙\n* 丙")
        assertEquals(MdBlock.BulletList(listOf("甲", "乙", "丙")), bullets.single())

        val ordered = Markdown.parse("1. 一\n2. 二")
        assertEquals(MdBlock.OrderedList(listOf("一", "二"), 1), ordered.single())

        // 从 3 开始的有序列表保留起始号
        val fromThree = Markdown.parse("3. 三\n4. 四")
        assertEquals(3, (fromThree.single() as MdBlock.OrderedList).start)
    }

    @Test
    fun `代码块取语言与正文，未闭合也读到结尾`() {
        val closed = Markdown.parse("```kotlin\nval a = 1\nval b = 2\n```")
        assertEquals(MdBlock.CodeBlock("kotlin", "val a = 1\nval b = 2"), closed.single())

        // 流式中途：只有开头的 ```
        val half = Markdown.parse("```python\nprint(1)\nprint(2)")
        assertEquals(MdBlock.CodeBlock("python", "print(1)\nprint(2)"), half.single())
    }

    @Test
    fun `引用与分隔线`() {
        assertEquals(MdBlock.Quote("一\n二"), Markdown.parse("> 一\n> 二").single())
        assertEquals(MdBlock.Divider, Markdown.parse("---").single())
    }

    @Test
    fun `表格：表头与数据行，最后一列没有右竖线也能解析`() {
        val table = Markdown.parse("| 名称 | 学分 |\n| --- | --- |\n| 高数 | 5 |\n| 英语 | 2").single()
        val t = table as MdBlock.Table
        assertEquals(listOf("名称", "学分"), t.header)
        assertEquals(listOf(listOf("高数", "5"), listOf("英语", "2")), t.rows)
    }

    @Test
    fun `表格中间断掉也不吞后面的段落`() {
        val blocks = Markdown.parse("| a | b |\n| - | - |\n| 1 | 2 |\n\n后面的话")
        assertEquals(2, blocks.size)
        assertTrue(blocks[0] is MdBlock.Table)
        assertEquals("后面的话", (blocks[1] as MdBlock.Paragraph).text)
    }

    @Test
    fun `空文本与纯空白返回空列表`() {
        assertTrue(Markdown.parse("").isEmpty())
        assertTrue(Markdown.parse("   \n\n ").isEmpty())
    }

    @Test
    fun `行内：加粗 斜体 删除线 代码 链接`() {
        assertEquals(
            listOf(MdSpan.Bold(listOf(MdSpan.Text("粗")))),
            Markdown.parseInline("**粗**"),
        )
        assertEquals(
            listOf(MdSpan.Italic(listOf(MdSpan.Text("斜")))),
            Markdown.parseInline("*斜*"),
        )
        assertEquals(
            listOf(MdSpan.Strike(listOf(MdSpan.Text("删")))),
            Markdown.parseInline("~~删~~"),
        )
        assertEquals(
            listOf(MdSpan.Code("码")),
            Markdown.parseInline("`码`"),
        )
        assertEquals(
            listOf(MdSpan.Link("文", "https://a.b")),
            Markdown.parseInline("[文](https://a.b)"),
        )
    }

    @Test
    fun `行内：半截定界符当普通文本，不吞内容`() {
        // 刚打了一个 ** 还没写完
        assertEquals(listOf(MdSpan.Text("**未闭合")), Markdown.parseInline("**未闭合"))
        assertEquals(listOf(MdSpan.Text("`半截")), Markdown.parseInline("`半截"))
        assertEquals(listOf(MdSpan.Text("[链接](")), Markdown.parseInline("[链接]("))
    }

    @Test
    fun `行内：代码里的星号不当强调`() {
        assertEquals(
            listOf(MdSpan.Code("a*b*c")),
            Markdown.parseInline("`a*b*c`"),
        )
    }

    @Test
    fun `行内：普通文字与片段交错`() {
        val spans = Markdown.parseInline("前**粗**后")
        assertEquals(3, spans.size)
        assertEquals(MdSpan.Text("前"), spans[0])
        assertTrue(spans[1] is MdSpan.Bold)
        assertEquals(MdSpan.Text("后"), spans[2])
    }

    @Test
    fun `任何半截输入都不抛异常`() {
        val raws = listOf(
            "**", "*", "~~", "`", "[", "](", "```", "|", "| a", "#", ">", "- ", "1. ",
            "| a | b |\n| --", "**粗*", "[a](b",
        )
        for (raw in raws) {
            // 不关心解析成什么，只要求不抛
            Markdown.parse(raw)
            Markdown.parseInline(raw)
        }
    }
}
