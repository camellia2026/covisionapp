package cn.edu.sicnu.scnujw.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 广场「推荐」栏的二级分类（2.2.8）。
 *
 * 这一版只有骨架，所以这里钉的也是骨架的契约：
 * 「全部」必须存在且在首位并作为默认 —— 进「推荐」先看到汇总，不是某个分类。
 */
class RecommendTabTest {

    @Test
    fun `全部在首位且是默认页`() {
        assertEquals("全部", RecommendTab.entries.first().label)
        assertEquals(RecommendTab.ALL, RecommendTab.DEFAULT)
        assertEquals(0, RecommendTab.entries.indexOf(RecommendTab.DEFAULT))
    }

    @Test
    fun `AI 日报在分类里`() {
        assertTrue(RecommendTab.entries.any { it.label == "AI 日报" })
    }

    @Test
    fun `每个分类都有非空标签与说明，且标签不重复`() {
        RecommendTab.entries.forEach {
            assertTrue("${it.name} 标签为空", it.label.isNotBlank())
            assertTrue("${it.name} 缺少说明", it.hint.isNotBlank())
        }
        val labels = RecommendTab.entries.map { it.label }
        assertEquals(labels.size, labels.distinct().size)
    }
}
