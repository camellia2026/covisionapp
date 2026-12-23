package cn.edu.sicnu.scnujw.core.wsl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 服务大厅目录解析。规则来自实测接口（2026-11-06）：5 个分类里有 1 个是「测试入口（请勿支付）」，
 * 另有 3 条脏数据（url 尾部带 BOM / `"a"` / 空串）。这些用例钉住清洗与拼装口径。
 */
class WslMenuParserTest {

    private val json = """
        {"code":200,"msg":"ok","data":[
          {"id":48,"name":"智慧服务","sort":1,"menu":[
            {"id":271,"name":"报修服务","url":"https://intelligent-maintenance.sicnu.edu.cn/weixin/index.html"},
            {"id":255,"name":"智能用电","url":"https://electricity-wap.sicnu.edu.cn\ufeff"},
            {"id":256,"name":"智能云印","url":"a"},
            {"id":257,"name":"卡德掌上易趣","url":""},
            {"id":258,"name":"公车出行","url":"https://new-bus-appointment.sicnu.edu.cn/clgl_cqxndx_app/"},
            {"id":259,"name":"学生公寓","url":"https://accommodation-booking-wap.sicnu.edu.cn/studentmain"},
            {"id":260,"name":"座位预约","url":"https://library-reservation.sicnu.edu.cn/weixin/index.html"},
            {"id":261,"name":"服务监督","url":"https://bus-appointment-wap.sicnu.edu.cn/weixin/index.html"},
            {"id":262,"name":"智慧医院","url":"https://xyyapi.sicnu.edu.cn"}
          ]},
          {"id":51,"name":"智慧生活","sort":10,"menu":[
            {"id":300,"name":"川师云餐","url":"https://wisdom-catering-wap.sicnu.edu.cn","page_path":"pages/index/index"},
            {"id":301,"name":"跳蚤市场","url":"https://wap.xt.beescrm.com/market/index?from=1"}
          ]},
          {"id":99,"name":"测试入口（请勿支付）","sort":11,"menu":[
            {"id":400,"name":"餐饮经营分析","url":"https://ordering-food.sicnu.edu.cn/h5/"}
          ]},
          {"id":52,"name":"迎新商城","sort":3,"menu":[]}
        ]}
    """.trimIndent()

    @Test
    fun `测试分类与空分类都不上界面`() {
        val cats = WslMenuParser.parse(json)
        assertEquals(listOf("智慧服务", "智慧生活"), cats.map { it.name })
    }

    @Test
    fun `脏数据条目被丢弃，BOM 被清掉`() {
        val service = WslMenuParser.parse(json).first()
        // 「智慧服务」只留白名单四项，且按名单顺序（公车出行/学生公寓/智慧医院等不在名单里）
        assertEquals(
            listOf("报修服务", "智能用电", "座位预约", "服务监督"),
            service.items.map { it.name },
        )
        val power = service.items.first { it.name == "智能用电" }
        assertEquals("https://electricity-wap.sicnu.edu.cn", power.launchUrl)
        // 原始值保留，排障时能看出是接口脏
        assertTrue(power.rawUrl.contains('\uFEFF'))
    }

    @Test
    fun `cleanUrl 只认 http(s) 且带 host`() {
        assertEquals("https://a.sicnu.edu.cn/x", WslMenuParser.cleanUrl(" https://a.sicnu.edu.cn/x "))
        assertNull(WslMenuParser.cleanUrl("a"))
        assertNull(WslMenuParser.cleanUrl(""))
        assertNull(WslMenuParser.cleanUrl(null))
        assertNull(WslMenuParser.cleanUrl("ftp://a.sicnu.edu.cn"))
        assertNull(WslMenuParser.cleanUrl("https://"))
    }

    @Test
    fun `launchUrl 追加身份参数并保留原有 query`() {
        val item = WslMenuItem(
            id = 1, name = "跳蚤市场", categoryId = 51, categoryName = "智慧生活",
            rawUrl = "https://wap.xt.beescrm.com/market/index?from=1",
            pagePath = null,
            launchUrl = "https://wap.xt.beescrm.com/market/index?from=1",
        )
        val url = WslMenuParser.launchUrl(item, "oTEST-openid-000")!!
        assertTrue(url.startsWith("https://wap.xt.beescrm.com/market/index?from=1&"))
        assertTrue(url.contains("tenantCode=S10113"))
        assertTrue(url.contains("userCode=oTEST-openid-000"))
        assertTrue(url.contains("point_url=https%3A%2F%2Fsaas-wap.sicnu.edu.cn"))
    }

    @Test
    fun `uni-app 的 page_path 拼成 hash 路由`() {
        val item = WslMenuParser.parse(json)
            .first { it.name == "智慧生活" }
            .items.first { it.name == "川师云餐" }
        val url = WslMenuParser.launchUrl(item, "uid")!!
        assertTrue(url.contains("#/pages/index/index"))
        // hash 必须在 query 之后：截断点在第一个 '#'
        assertTrue(url.indexOf('?') < url.indexOf("#/"))
    }

    @Test
    fun `hostOf 取出域名`() {
        assertEquals("jwcxk.sicnu.edu.cn", WslMenuParser.hostOf("https://jwcxk.sicnu.edu.cn/token/x"))
        assertEquals("a.b.cn", WslMenuParser.hostOf("http://a.b.cn:8080/p"))
        assertNull(WslMenuParser.hostOf("a"))
    }

    /* ─────────────────── 分类级管理员门控（2.2.18）─────────────────── */

    @Test
    fun `非管理员看不到智慧生活分类，管理员看得到`() {
        val cats = WslMenuParser.parse(json)
        val adminNames = WslMenuParser.visibleCategories(cats, admin = true).map { it.name }
        val userNames = WslMenuParser.visibleCategories(cats, admin = false).map { it.name }
        // 夹具里只有「智慧服务」与「智慧生活」两类的正文（另有一类被整类丢弃）
        assertTrue("智慧生活" in adminNames)
        assertFalse("智慧生活" in userNames)
        assertTrue("智慧服务" in userNames)
        // 管理员拿到的就是原 List，不是一份拷贝 —— 渲染层不应当额外付费
        assertEquals(cats.size, adminNames.size)
    }

    @Test
    fun `canOpen 按分类名判，未知分类放行`() {
        assertTrue(WslMenuParser.canOpen("智慧服务", admin = false))
        assertFalse(WslMenuParser.canOpen("智慧生活", admin = false))
        assertTrue(WslMenuParser.canOpen("智慧生活", admin = true))
        // 脏数据不在这里拦
        assertTrue(WslMenuParser.canOpen(null, admin = false))
        assertTrue(WslMenuParser.canOpen("", admin = false))
    }
}
