package cn.edu.sicnu.scnujw.core.net

import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 重定向逐跳升级的纯逻辑：只动 `http://<子域>.sicnu.edu.cn`，保留路径与 query。
 *
 * 背景：release 的 network_security_config 只逐域放行明文，epay 桥接 302 给的
 * `http://epay.sicnu.edu.cn/...` 会在建连时被拦（debug 全局允许明文，所以只在 release 复现）。
 */
class SicnuHttpTest {

    private fun upgraded(url: String): String =
        Request.Builder().url(url).get().build().upgraded().url.toString()

    @Test
    fun `sicnu 的 http 升级成 https 并保留路径与参数`() {
        assertEquals(
            "https://epay.sicnu.edu.cn/api/sicnu/h5?user=abc",
            upgraded("http://epay.sicnu.edu.cn/api/sicnu/h5?user=abc"),
        )
        assertEquals(
            "https://saas-api.sicnu.edu.cn/api/wap/vcard/pay-code",
            upgraded("http://saas-api.sicnu.edu.cn/api/wap/vcard/pay-code"),
        )
    }

    @Test
    fun `https 与非 sicnu 域名保持原样`() {
        val https = "https://epay.sicnu.edu.cn/qrcode/"
        assertEquals(https, upgraded(https))
        assertEquals("http://202.115.194.60/", upgraded("http://202.115.194.60/"))
        assertEquals("http://example.com/x", upgraded("http://example.com/x"))
    }
}
