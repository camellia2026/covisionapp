package cn.edu.sicnu.scnujw.core.jw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressParserTest {
    @Test
    fun `识别合成的学习进度模块与课程行`() {
        val courseCells = listOf(
            "1", "C001", "样例课程", "3", "0", "0", "3",
            "90", "", "", "", "", "", "", "", "", "3", "4.0",
        )
        val footerCells = listOf("1门") + List(15) { "" } + listOf("3", "4.0")
        val html = """
            <table>
              <tr><td>文化素质教育课程-必修课</td><td>
                <table>
                  <tr><td>序号</td><td>代码</td><td>名称</td><td>学分</td><td>理论</td><td>实践</td><td>总学时</td><td>第一学年一</td><td>第一学年二</td><td>第二学年一</td><td>第二学年二</td><td>第三学年一</td><td>第三学年二</td><td>小学期</td><td>第四学年一</td><td>第四学年二</td><td>获得学分</td><td>绩点</td></tr>
                  <tr>${courseCells.joinToString("") { "<td>$it</td>" }}</tr>
                  <tr>${footerCells.joinToString("") { "<td>$it</td>" }}</tr>
                </table>
              </td></tr>
              <tr><td>最低学分要求：4</td></tr>
            </table>
        """.trimIndent()

        val result = ProgressParser.parse(html)
        assertTrue(ProgressParser.hasProgressPage(html))
        assertEquals(1, result.categories.size)
        assertEquals("C001", result.categories.single().courses.single().code)
        assertEquals(3.0, result.categories.single().earned, 0.001)
    }

    @Test
    fun `纯文本替代响应不伪装成已读取的教务数据`() {
        val text = "学分模块暂不可用，请稍后重试"
        assertTrue(ProgressParser.parse(text).categories.isEmpty())
        assertFalse(ProgressParser.hasProgressPage(text))
    }
}
