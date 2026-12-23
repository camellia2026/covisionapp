package cn.edu.sicnu.scnujw.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 学业上下文的拼装规则（2.2.2）。
 *
 * 只测 [AiContext.render] 这份纯逻辑：读盘那段要 Context，靠模拟器走查；
 * 但「哪一段为空就不写、超长从后往前丢、顺序固定」这些规则一旦错了，
 * 模型看到的上下文就会变成半句数据，比没有更糟。
 */
class AiContextTest {

    @Test
    fun `全空时返回空串`() {
        assertEquals("", AiContext.render(AiContext.Loader()))
        assertEquals("", AiContext.render(AiContext.Loader("  ", "\n")))
    }

    @Test
    fun `各段按固定顺序拼接`() {
        val text = AiContext.render(
            AiContext.Loader(
                profile = "专业：信息与计算科学 2025 级",
                credits = "学业：加权绩点 3.45",
                modules = "模块剩余：专业选修 还差 6.0",
                timetable = "当前第 8 教学周：高数、线代",
                todos = "近 14 天待办：交作业（12/3）",
                exams = "近期考试：线性代数（12/20 09:00）",
                calendar = "校历：第 8 周（实践周）",
            ),
        )
        val order = listOf("专业：", "学业：", "模块剩余：", "当前第", "近 14 天待办", "近期考试", "校历：")
        val positions = order.map { text.indexOf(it) }
        assertTrue("顺序必须固定：$positions", positions.zipWithNext().all { (a, b) -> a in 0 until b })
    }

    @Test
    fun `空段不写，不留下空行`() {
        val text = AiContext.render(AiContext.Loader(profile = "", credits = "学业：绩点 3.0", modules = "  "))
        assertEquals("学业：绩点 3.0", text)
        assertFalse(text.contains("\n\n"))
    }

    @Test
    fun `超长时从后往前整段丢弃，不截半句`() {
        // 每段用不同字数，才看得出「留了几段」而不是「留了多少字」
        val segments = listOf(
            "专业：信息与计算科学",
            "学业：绩点 3.45",
            "甲".repeat(300),
            "乙".repeat(300),
            "丙".repeat(300),
            "丁".repeat(300),
            "戊".repeat(300),
        )
        val text = AiContext.render(
            AiContext.Loader(
                profile = segments[0],
                credits = segments[1],
                modules = segments[2],
                timetable = segments[3],
                todos = segments[4],
                exams = segments[5],
                calendar = segments[6],
            ),
        )
        assertTrue("不能超过上限", text.length <= AiContext.MAX_CHARS)
        // 结果必须恰好等于「某几段完整拼接」——半句就会不等于任何前缀
        val kept = (1..segments.size).map { n -> segments.take(n).joinToString("\n") }
        assertTrue("结果必须是完整段的前缀拼接：\n$text", text in kept)
        assertTrue("最靠前的两段无论如何要保住", text.startsWith(segments[0] + "\n" + segments[1]))
        assertFalse("后面的段必须整段丢掉", text.contains("戊"))
    }

    @Test
    fun `只有一段超长时宁可给空，也不给半句`() {
        val text = AiContext.render(AiContext.Loader(profile = "课".repeat(AiContext.MAX_CHARS + 1)))
        assertEquals("", text)
    }
}
