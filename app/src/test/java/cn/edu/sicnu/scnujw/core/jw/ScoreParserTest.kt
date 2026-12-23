package cn.edu.sicnu.scnujw.core.jw

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * GPA 汇总口径回归：分子分母都与「已获学分」同一集合（只算通过课程）。
 *
 * 样本量级参照一次现场导出（2026-11-10），但具体数值与课程均为合成：
 * 77 条成绩 / 6 学期 / 112 已获学分 / 13.5 学分不及格。
 * 含不及格学分进分母与剔除后算出的 GPA 不同，后者才是成绩证明口径。
 */
class ScoreParserTest {

    private fun row(
        code: String,
        name: String,
        credit: Double,
        gpa: Double?,
        score: String = "",
        source: String = "教学计划",
    ) = ScoreRow(
        term = "25261",
        termLabel = "2025-2026学年度第一学期",
        source = source,
        college = "",
        category = "",
        code = code,
        name = name,
        teacher = "",
        credit = credit,
        scoreText = score,
        gpa = gpa,
    )

    @Test
    fun `failed course credits stay out of the gpa denominator`() {
        val s = ScoreParser.summary(
            listOf(
                row("A01", "高分课", 3.0, 4.0, "100"),
                row("B02", "中等课", 4.0, 3.0, "80"),
                row("C03", "不及格课", 2.0, 0.0, "42"),
            )
        )
        // (3×4.0 + 4×3.0) / (3+4) —— 不及格的 2 学分既不进分子也不进分母
        assertEquals(24.0 / 7.0, s.gpa, 1e-9)
        assertEquals(7.0, s.credits, 1e-9)
        assertEquals(3, s.count)
    }

    @Test
    fun `retake keeps only the best attempt per course code`() {
        val s = ScoreParser.summary(
            listOf(
                row("D04", "测试课程甲", 4.0, 0.0, "29"),
                row("D04", "测试课程甲", 4.0, 3.0, "78", source = "重新学习"),
            )
        )
        assertEquals(3.0, s.gpa, 1e-9)
        assertEquals(4.0, s.credits, 1e-9)
        assertEquals(1, s.count)
        assertEquals(1, s.retakeCount)
    }

    @Test
    fun `zero credit rows never enter weighting`() {
        // 学习进度页里打包课按 8 学分@4.0 计入，子课是 0 学分
        val s = ScoreParser.summary(
            listOf(
                row("E05", "测试打包课", 8.0, 4.0, "优"),
                row("E06", "测试子课程", 0.0, 1.5, "67"),
            )
        )
        assertEquals(4.0, s.gpa, 1e-9)
        assertEquals(8.0, s.credits, 1e-9)
        assertEquals(2, s.count)
    }

    @Test
    fun `rows without gpa are ignored`() {
        val s = ScoreParser.summary(listOf(row("F07", "无绩点课程", 3.0, null, "通过")))
        assertEquals(0.0, s.gpa, 1e-9)
        assertEquals(0.0, s.credits, 1e-9)
        assertEquals(1, s.count)
    }

    @Test
    fun `adding a failed course does not move the gpa`() {
        val base = listOf(
            row("G08", "甲", 4.0, 4.0),
            row("G09", "乙", 4.0, 3.0),
        )
        val before = ScoreParser.summary(base)
        val after = ScoreParser.summary(base + row("H10", "测试课程乙", 5.0, 0.0, "34", source = "重新学习"))
        assertEquals(before.gpa, after.gpa, 1e-9)
        assertEquals(before.credits, after.credits, 1e-9)
        assertEquals(before.count + 1, after.count)
    }

    @Test
    fun `term summary ignores failed courses`() {
        val g = ScoreParser.termSummary(
            listOf(
                row("I11", "甲", 2.0, 4.0),
                row("I12", "乙", 3.0, 0.0, "30"),
            )
        )
        assertEquals(4.0, g!!, 1e-9)
    }
}
