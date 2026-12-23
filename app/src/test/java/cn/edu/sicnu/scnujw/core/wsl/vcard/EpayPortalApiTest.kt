package cn.edu.sicnu.scnujw.core.wsl.vcard

import cn.edu.sicnu.scnujw.ui.wallet.epayTradeTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 门户页面解析（纯函数）：余额认「账号 + 余额」同段，交易只认带详情链接的行。
 *
 * 用的是按门户结构手写的片段，不是真实账号页面（真实页面含姓名 / 学号，不进仓库）。
 */
class EpayPortalApiTest {

    @Test
    fun `余额优先认账号同段 不被补助余额干扰`() {
        val html = """
            <span class="xt-span">您好! 张三 欢迎您使用系统</span>
            <span class="xt-span">(账号：2023000000 余额：12.30元)</span>
            <span>补助余额：9.99元</span>
        """.trimIndent()
        assertEquals("12.30", parseEpayBalance(html))
    }

    @Test
    fun `没有账号段时回退到普通余额`() {
        assertEquals("12.30", parseEpayBalance("<div>账户余额：12.30元</div>"))
        assertEquals(null, parseEpayBalance("<div>没有余额</div>"))
    }

    @Test
    fun `交易记录只认带详情链接的行`() {
        val html = """
            最近交易记录
            <table>
              <tr>
                <td><div>2099.01.01</div><div class="span_2">000000</div></td>
                <td><a href="/epay/consume/tradedetail?billno=a" class="span_1">测试商户</a>
                    <div class="span_2">交易号：20990101000000000000</div></td>
                <td>测试机构</td>
                <td>&nbsp; 1.00</td>
                <td><span class="label label-success">交易成功</span></td>
                <td><a href="/epay/consume/tradedetail?billno=a">详&nbsp;&nbsp;情</a></td>
              </tr>
              <tr>
                <td>页脚统计行</td>
                <td>&nbsp; 1.00</td>
              </tr>
            </table>
        """.trimIndent()
        val trades = parseEpayTrades(html)
        assertEquals(1, trades.size)
        assertEquals("2099.01.01", trades[0].date)
        assertEquals("000000", trades[0].time)
        assertEquals("测试商户", trades[0].name)
        assertEquals("1.00", trades[0].amount)
    }

    @Test
    fun `没有最近交易记录段时返回空表`() {
        assertTrue(parseEpayTrades("<html>登录页</html>").isEmpty())
        assertTrue(parseEpayTrades("最近交易记录<table></table>").isEmpty())
    }

    @Test
    fun `时间格式拼成日期加时分`() {
        assertEquals("01-01 00:00", epayTradeTime("2099.01.01", "000000"))
        assertEquals("01-01", epayTradeTime("2099.01.01", ""))
        assertEquals("00:00", epayTradeTime("", "000000"))
        assertEquals("", epayTradeTime("", ""))
    }
}
