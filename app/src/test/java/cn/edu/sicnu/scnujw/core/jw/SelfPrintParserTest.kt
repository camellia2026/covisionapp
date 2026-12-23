package cn.edu.sicnu.scnujw.core.jw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 证明页解析的回归用例。
 *
 * 全部使用合成 HTML：不放任何真实姓名/学号/身份证/成绩（学籍证明页正文含身份证，
 * 真实快照一律禁止进仓库）。这里只锁三件事——缺内容时怎么报错、纸张方向怎么识别、
 * 离线外壳长什么样。改动 SelfPrintParser 时先让这些用例通过。
 */
class SelfPrintParserTest {

    private val base = "http://202.115.194.60/SelfPrint/wp_xsscore.aspx"

    private val landscapeScript =
        """<script>function doprint(){SET_PRINT_PAGESIZE(2,0,0,"A4");}</script>"""

    private val portraitScript =
        """<script>function doprint(){SET_PRINT_PAGESIZE(1,0,0,"A4");}</script>"""

    private fun page(content: String, script: String = ""): String = """
        <!doctype html><html><head><title>t</title>$script</head>
        <body><form id="form1">$content</form></body></html>
    """.trimIndent()

    private fun semesterSelect(selectedValue: String?): String = """
        <select id="ctl00_ContentPlaceHolder1_wucXndXq" name="wucXndXq">
          <option value="25261">2025-2026学年度第一学期</option>
          <option value="25262"${if (selectedValue == "25262") " selected" else ""}>2025-2026学年度第二学期</option>
        </select>
    """.trimIndent()

    @Test
    fun `缺少 divContent 且无筛选时视为无证明`() {
        val html = page("""<div id="other">登录已超时</div>""")
        assertThrows(NoPrintableProofException::class.java) {
            SelfPrintParser.parse(html, base)
        }
    }

    @Test
    fun `缺少 divContent 但有 doprint 模板时视为模板异常`() {
        val html = page("""<div id="other">模板页</div>""", portraitScript)
        assertThrows(ProofParseException::class.java) {
            SelfPrintParser.parse(html, base)
        }
    }

    @Test
    fun `divContent 为空但有学期筛选时返回空态`() {
        val html = page(
            """
            <div id="divContent">   </div>
            ${semesterSelect("25261")}
            """.trimIndent()
        )
        val p = SelfPrintParser.parse(html, base)
        assertTrue("内容区无可见文本应标记为空态", p.empty)
        assertEquals(1, p.filters.size)
        assertEquals("学期", p.filters[0].label)
        assertEquals("25261", p.filters[0].selected)
        assertFalse(p.directionDetected)
    }

    @Test
    fun `SET_PRINT_PAGESIZE 2 识别为横向`() {
        val html = page("""<div id="divContent"><p>正文</p></div>""", landscapeScript)
        val p = SelfPrintParser.parse(html, base)
        assertTrue(p.directionDetected)
        assertTrue(p.landscape)
        assertFalse(p.empty)
    }

    @Test
    fun `没有 doprint 脚本时不报错且方向未识别`() {
        val html = page("""<div id="divContent"><p>正文</p></div>""")
        val p = SelfPrintParser.parse(html, base)
        assertFalse(p.directionDetected)
        assertFalse(p.landscape)
        assertFalse(p.empty)
    }

    @Test
    fun `筛选控件解析与 selected 回退`() {
        val html = page(
            """
            <div id="divContent"><p>正文</p></div>
            ${semesterSelect("25262")}
            <select id="ctl00_ContentPlaceHolder1_wucExamType" name="wucExamType">
              <option value="1">期末考试</option>
              <option value="2">补考</option>
            </select>
            <select id="ctl00_ContentPlaceHolder1_wucXndXqNoName"><option value="9">无 name</option></select>
            <select id="ctl00_ContentPlaceHolder1_wucExamTypeNoOption" name="examNoOption"></select>
            """.trimIndent()
        )
        val p = SelfPrintParser.parse(html, base)

        // 无 name / 无 option 的 select 整体丢弃
        assertEquals(listOf("学期", "考试类型"), p.filters.map { it.label })
        assertEquals(listOf("wucXndXq", "wucExamType"), p.filters.map { it.name })
        assertEquals(listOf("25261", "25262"), p.filters[0].options.map { it.value })
        assertEquals("2025-2026学年度第二学期", p.filters[0].options[1].label)
        // 显式 selected 优先，缺省回退首个 option
        assertEquals("25262", p.filters[0].selected)
        assertEquals("1", p.filters[1].selected)
        // selected 以控件 name 为键，供 POST 回发直接取用
        assertEquals(mapOf("wucXndXq" to "25262", "wucExamType" to "1"), p.selected)
    }

    @Test
    fun `图片地址白名单接受同源白名单路径`() {
        assertTrue(SelfPrintParser.isAllowedImageUrl(base, "/images/WaterMark.jpg"))
        assertTrue(SelfPrintParser.isAllowedImageUrl(base, "../Images/pic/sicnu_logo.png"))
        assertTrue(SelfPrintParser.isAllowedImageUrl(base, "/SelfPrint/pic/a.JPG"))
    }

    @Test
    fun `图片地址白名单拒绝跨源与非图片`() {
        // 跨 host
        assertFalse(SelfPrintParser.isAllowedImageUrl(base, "http://evil.example.com/images/a.png"))
        // 非 http（base 是 http，https 视为换源）
        assertFalse(SelfPrintParser.isAllowedImageUrl(base, "https://202.115.194.60/images/a.png"))
        // 端口不同
        assertFalse(SelfPrintParser.isAllowedImageUrl(base, "http://202.115.194.60:8080/images/a.png"))
        // 路径不在 images/SelfPrint 下
        assertFalse(SelfPrintParser.isAllowedImageUrl(base, "/js/a.png"))
        // 扩展名不在 png/jpeg/gif
        assertFalse(SelfPrintParser.isAllowedImageUrl(base, "/images/a.svg"))
        // 地址内嵌用户名/密码
        assertFalse(
            SelfPrintParser.isAllowedImageUrl(base, "http://user:pass@202.115.194.60/images/a.png")
        )
    }

    @Test
    fun `renderOffline 内联图片并清除脚本链接`() {
        val html = page(
            """
            <div id="divContent">
              <p>证明正文</p>
              <img src="../Images/pic/sicnu_logo.png">
              <img src="../Images/pic/missing.png">
              <a href="http://evil.example.com/x">链接</a>
              <script>alert(1)</script>
            </div>
            """.trimIndent(),
            landscapeScript
        )
        val p = SelfPrintParser.parse(html, base)
        assertTrue("应收集内容区图片", p.images.any { it.path == "/Images/pic/sicnu_logo.png" })

        val out = SelfPrintParser.renderOffline(
            p,
            mapOf("/Images/pic/sicnu_logo.png" to "data:image/png;base64,AAAA"),
            null
        )

        // 有数据的 img 换成 data URI，未提供的 img 直接移除
        assertTrue(out.contains("data:image/png;base64,AAAA"))
        assertFalse(out.contains("missing.png"))
        assertFalse(out.contains("src=\"../Images/pic/sicnu_logo.png\""))
        // script / a 被清除，外部链接不留痕
        assertFalse(out.contains("<script"))
        assertFalse(out.contains("<a "))
        assertFalse(out.contains("evil.example.com"))
        // 离线外壳：禁止一切外部资源
        assertTrue(out.contains("default-src 'none'"))
        // 横向纸张宽度
        assertTrue(out.contains("width=1060"))
        // 未给水印时不插水印元素
        assertFalse(out.contains("id=\"school-watermark\""))
    }

    @Test
    fun `renderOffline 水印与竖版纸张宽度`() {
        val p = SelfPrintParser.parse(
            page("""<div id="divContent"><p>正文</p></div>""", portraitScript),
            base
        )
        assertFalse(p.landscape)
        assertTrue(p.directionDetected)

        val plain = SelfPrintParser.renderOffline(p, emptyMap(), null)
        assertTrue(plain.contains("width=740"))
        assertFalse(plain.contains("id=\"school-watermark\""))

        val withWatermark =
            SelfPrintParser.renderOffline(p, emptyMap(), "data:image/jpeg;base64,BBBB")
        assertTrue(withWatermark.contains("id=\"school-watermark\""))
        assertTrue(withWatermark.contains("data:image/jpeg;base64,BBBB"))
        // #divContent 自带的白底会盖住 z-index:-2 的水印，外壳必须强制透明
        assertTrue(withWatermark.contains("#divContent{background-color:transparent!important}"))
    }

    @Test
    fun `常量与契约一致`() {
        assertEquals("divContent", SelfPrintParser.CONTENT_ID)
        assertEquals(740, SelfPrintParser.PORTRAIT_WIDTH)
        assertEquals(1060, SelfPrintParser.LANDSCAPE_WIDTH)
        assertEquals(4L * 1024 * 1024, SelfPrintParser.MAX_IMAGE_BYTES)
    }
}
