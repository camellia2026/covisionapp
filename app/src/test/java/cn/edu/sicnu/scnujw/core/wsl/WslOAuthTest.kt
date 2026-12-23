package cn.edu.sicnu.scnujw.core.wsl

import cn.edu.sicnu.scnujw.core.wsl.auth.WslLanAddress
import cn.edu.sicnu.scnujw.core.wsl.auth.WslOAuth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class WslOAuthTest {

    @Test
    fun authUrl_encodesFrontUrlAndTenant() {
        val url = WslOAuth.authUrl("http://127.0.0.1:4321/wsl/cb/token123")
        assertTrue(url.startsWith("https://saas-api.sicnu.edu.cn/api/wechat/auth?"))
        assertTrue(url.contains("tenantCode=S10113"))
        // frontUrl 必须整体编码，不能把 ? & 带进外层 query
        assertTrue(url.contains("frontUrl=http%3A%2F%2F127.0.0.1%3A4321%2Fwsl%2Fcb%2Ftoken123"))
        assertEquals(1, url.count { it == '?' })
    }

    @Test
    fun extractCode_fromFullCallbackUrl() {
        val raw = "http://127.0.0.1:4321/wsl/cb/token123?code=CODE-abc_123&tenantCode=S10113"
        assertEquals("CODE-abc_123", WslOAuth.extractCode(raw))
    }

    @Test
    fun extractCode_fromCodePair() {
        assertEquals("abc123", WslOAuth.extractCode("code=abc123&tenantCode=S10113"))
    }

    @Test
    fun extractCode_fromBareCode() {
        assertEquals("abcdef1234567890", WslOAuth.extractCode("  abcdef1234567890  "))
    }

    @Test
    fun extractCode_rejectsBlankAndShort() {
        assertNull(WslOAuth.extractCode(""))
        assertNull(WslOAuth.extractCode("   "))
        assertNull(WslOAuth.extractCode("short"))
        assertNull(WslOAuth.extractCode("has space and more"))
    }

    @Test
    fun lanAddress_isNullOrSiteLocal() {
        val ip = WslLanAddress.firstSiteLocalIpv4()
        if (ip != null) {
            assertFalse("must not be loopback", ip == "127.0.0.1")
            assertFalse("must not be wildcard", ip == "0.0.0.0")
            assertFalse("must not be link-local", ip.startsWith("169.254."))
            assertTrue("expected site-local IPv4, got $ip", InetAddress.getByName(ip).isSiteLocalAddress)
        }
    }
}
