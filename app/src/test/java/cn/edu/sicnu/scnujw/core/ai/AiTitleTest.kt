package cn.edu.sicnu.scnujw.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 用模型给会话起标题之后再清洗（2.2.17）。
 *
 * 这一条守的是「模型不听话时不要留下一个更差的标题」。它不是一句漂亮的空话：
 * 起标题走的是一个**极短、低温度**的请求，但上游是各家兼容网关，
 * 有人会把整个 prompt 抄回来、有人加引号、有人回两行。
 *
 * 清洗的结果决定抽屉里那一列看起来是否像话；清不掉的（空串 / 就是「新对话」）
 * 必须返回 null，让调用方保留截断标题，而不是用一个空标题把有用的东西盖掉。
 */
class AiTitleTest {

    @Test
    fun `原样标题直接用`() {
        assertEquals("高数二考试时间", AiSessionStore.cleanTitle("高数二考试时间"))
    }

    @Test
    fun `去掉标题前缀与包裹的引号书名号`() {
        assertEquals("高数二考试时间", AiSessionStore.cleanTitle("标题：高数二考试时间"))
        assertEquals("高数二考试时间", AiSessionStore.cleanTitle("标题:「高数二考试时间」"))
        assertEquals("高数二考试时间", AiSessionStore.cleanTitle("\"高数二考试时间\""))
        assertEquals("高数二考试时间", AiSessionStore.cleanTitle("《高数二考试时间》"))
        assertEquals("高数二考试时间", AiSessionStore.cleanTitle("**高数二考试时间**"))
    }

    @Test
    fun `去掉末尾标点`() {
        assertEquals("高数二考试时间", AiSessionStore.cleanTitle("高数二考试时间。"))
        assertEquals("高数二考试时间", AiSessionStore.cleanTitle("高数二考试时间？"))
        assertEquals("高数二考试时间", AiSessionStore.cleanTitle("高数二考试时间..."))
    }

    @Test
    fun `只取第一行，多行解释不进来`() {
        assertEquals(
            "高数二考试时间",
            AiSessionStore.cleanTitle("高数二考试时间\n这段对话里学生问了高等数学二的考试安排"),
        )
    }

    @Test
    fun `超长标题截到上限而不是整句丢掉`() {
        val long = "这是一段非常非常长的标题用来说明模型没有遵守十二个字的约束".repeat(2)
        val out = AiSessionStore.cleanTitle(long)
        assertEquals(AiSessionStore.MAX_TITLE, out?.length)
    }

    @Test
    fun `空结果与「新对话」都返回 null`() {
        // 返回 null = 保留调用方原来的截断标题。若这里返回空串，
        // 抽屉里就会出现一个没有名字的会话。
        assertNull(AiSessionStore.cleanTitle(""))
        assertNull(AiSessionStore.cleanTitle("   "))
        assertNull(AiSessionStore.cleanTitle("。"))
        assertNull(AiSessionStore.cleanTitle("新对话"))
        assertNull(AiSessionStore.cleanTitle("标题：新对话"))
    }

    /**
     * 起标题前判断「这个标题还是不是自动生成的」（2.2.17）。
     *
     * 这一段守的是一个**曾经真实存在过的死代码**：`send()` 在第一次落盘时就把
     * 标题写成了首条提问的截断，`refineTitle` 里只判 `!= "新对话"` 的话
     * 永远不会满足，模型给的标题一次也写不回去。
     */
    @Test
    fun `自动标题：占位值与首条提问的截断都算，改过名的不算`() {
        assertTrue("还是占位标题", AiSessionStore.isAutoTitle("新对话", null))
        assertTrue(
            "首条提问的截断 = 没被改过",
            AiSessionStore.isAutoTitle(
                AiSessionStore.titleFrom("明天高数二几点考试"),
                "明天高数二几点考试",
            ),
        )
        assertFalse(
            "用户改过名就不能覆盖",
            AiSessionStore.isAutoTitle("高数二考试时间", "明天高数二几点考试"),
        )
        assertFalse("没有首条提问时不认任何具体标题", AiSessionStore.isAutoTitle("随便什么", null))
    }

    @Test
    fun `不会把空白的正文当成标题`() {
        assertNull(AiSessionStore.cleanTitle("\n\n"))
    }
}
