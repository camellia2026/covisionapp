package cn.edu.sicnu.scnujw.core.jw

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「这一页是考试页吗」（2.2.10）。
 *
 * 存在的理由：`parse` 对非考试页不抛异常，只安静返回空列表；而提醒层拿「解析没失败」
 * 当判据写投影，于是一张空白页能把已有的考试安排覆盖成空。所以这个判定必须和
 * `parse` 的表头规则严格一致 —— 会误判成「是」等于没修，会误判成「不是」等于永远不更新。
 */
class ExamParserTest {

    private fun page(vararg rows: String) =
        "<html><body><table>" + rows.joinToString("") + "</table></body></html>"

    private val header = "<tr><td>日期</td><td>时间</td><td>科目</td><td>考场</td><td>座位号</td></tr>"

    @Test
    fun `有表头的页面判定为考试页`() {
        val html = page(header, "<tr><td>2026-12-20</td><td>9:00-11:00</td><td>高等数学</td><td>1-B213</td><td>27</td></tr>")
        assertTrue(ExamParser.looksLikeExamPage(html))
    }

    @Test
    fun `只有表头没有数据的页面仍然算考试页`() {
        // 「这个学期确实没有考试」是合法状态，不该被当成「页坏了」
        assertTrue(ExamParser.looksLikeExamPage(page(header)))
    }

    @Test
    fun `空白页 登录页 维护页都不是考试页`() {
        assertFalse("空串", ExamParser.looksLikeExamPage(""))
        assertFalse("空白", ExamParser.looksLikeExamPage("   \n  "))
        assertFalse(
            "登录页",
            ExamParser.looksLikeExamPage(
                "<html><body><form><input name='username'/></form></body></html>",
            ),
        )
        assertFalse(
            "维护页",
            ExamParser.looksLikeExamPage(
                "<html><body><div>系统维护中，请稍后再试</div></body></html>",
            ),
        )
        // 表头缺一列就不算 —— 判据必须和 parse 完全一致
        assertFalse(
            "表头不完整",
            ExamParser.looksLikeExamPage(page("<tr><td>日期</td><td>时间</td><td>课程</td></tr>")),
        )
    }

    @Test
    fun `判定与解析共用同一份表头规则`() {
        // 只要 looksLikeExamPage 为真且表头完整，parse 至少不会把整页当垃圾
        val html = page(
            header,
            "<tr><td>2026-12-20</td><td>9:00-11:00</td><td>高等数学</td><td>1-B213</td><td>27</td></tr>",
        )
        assertTrue(ExamParser.looksLikeExamPage(html))
        val rows = ExamParser.parse(html, "2026-2027-1", "2026-2027 学年第一学期")
        assertTrue("表头在的话，数据行应当解析出来", rows.isNotEmpty())
    }
}
