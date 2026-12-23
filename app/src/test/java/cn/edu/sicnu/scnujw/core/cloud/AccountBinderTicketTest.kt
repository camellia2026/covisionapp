package cn.edu.sicnu.scnujw.core.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 从 CAS 跳转地址里取一次性票据（2.2.13）。
 *
 * 这一步错了会**静默失效**：取不到就是「学号永远关联不上」，而用户与日志
 * 都不会有任何异常 —— 只有一张票被白白浪费掉。所以这里把各种真实形态都钉住。
 */
class AccountBinderTicketTest {

    @Test
    fun `标准形态`() {
        assertEquals(
            "ST-123456-abcdefgh",
            AccountBinder.extractTicket("https://zhxg.sicnu.edu.cn/callback/edu/?ticket=ST-123456-abcdefgh"),
        )
    }

    @Test
    fun `ticket 在后、前面还有别的参数`() {
        assertEquals(
            "ST-99-x",
            AccountBinder.extractTicket("https://h/cb?a=1&b=2&ticket=ST-99-x"),
        )
    }

    @Test
    fun `ticket 后面还有参数 —— 只取到 and 前`() {
        assertEquals(
            "ST-77-y",
            AccountBinder.extractTicket("https://h/cb?ticket=ST-77-y&from=cas"),
        )
    }

    @Test
    fun `带井号锚点`() {
        assertEquals("ST-1-z", AccountBinder.extractTicket("https://h/cb?ticket=ST-1-z#frag"))
    }

    @Test
    fun `百分号编码的值会被解码`() {
        // CAS 偶尔会把值编码，不解码会拿到一串 %2D 之类的字符，服务端校验必失败
        assertEquals("ST-1-2", AccountBinder.extractTicket("https://h/cb?ticket=ST-1%2D2"))
    }

    @Test
    fun `没有 ticket 参数`() {
        assertNull(AccountBinder.extractTicket("https://h/cb?foo=bar"))
    }

    @Test
    fun `空值`() {
        assertNull(AccountBinder.extractTicket("https://h/cb?ticket="))
        assertNull(AccountBinder.extractTicket(""))
    }

    @Test
    fun `大小写不敏感地找参数名`() {
        assertEquals("ST-5-a", AccountBinder.extractTicket("https://h/cb?TICKET=ST-5-a"))
    }
}
