package cn.edu.sicnu.scnujw.core.yishoufa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YishoufaCoreTest {

    @Test
    fun `mimp signature matches frontend interceptor`() {
        assertEquals(
            "5820ad729353fc21e9e62a5e9b44b6c9",
            YishoufaProtocol.signature(1_700_000_000_000L),
        )
    }

    @Test
    fun `identity code is unix seconds minus epoch plus ACS plus static segment`() {
        assertEquals(
            "59990000ACS1234567890",
            YishoufaProtocol.buildIdentityCode(1_700_000_000L, "1234567890"),
        )
        assertEquals(
            "0ACS1234567890",
            YishoufaProtocol.buildIdentityCode(YishoufaProtocol.IDENTITY_EPOCH_OFFSET, "1234567890"),
        )
    }

    @Test
    fun `static segment only accepts ten digits after ACS`() {
        assertEquals("1234567890", YishoufaProtocol.staticSegment("59990000ACS1234567890"))
        assertNull(YishoufaProtocol.staticSegment("59990000ACS123456789"))
        assertNull(YishoufaProtocol.staticSegment("59990000ACS123456789X"))
        assertNull(YishoufaProtocol.staticSegment("no-separator"))
    }

    @Test
    fun `cookie header keeps only first kv and requires a session key`() {
        assertEquals(
            "sessionId=abc; JSESSIONID=def; _login_user_id_=42",
            YishoufaProtocol.parseCookieHeader(
                listOf(
                    "sessionId=abc; Path=/; HttpOnly",
                    "JSESSIONID=def; Path=/",
                    "_login_user_id_=42; Path=/; Secure",
                ),
            ),
        )
        assertNull(YishoufaProtocol.parseCookieHeader(listOf("foo=bar; Path=/")))
    }

    @Test
    fun `deleted session cookie yields null`() {
        assertNull(
            YishoufaProtocol.parseCookieHeader(
                listOf(
                    "sessionId=abc; Path=/",
                    "sessionId=delete; Path=/; Max-Age=0",
                ),
            ),
        )
    }

    @Test
    fun `mask mobile leaves non-11-digit numbers alone`() {
        assertEquals("138****8000", YishoufaProtocol.maskMobile("13800138000"))
        assertEquals("12345", YishoufaProtocol.maskMobile("12345"))
    }

    @Test
    fun `session cookie requires one of the mimp keys`() {
        assertTrue(YishoufaProtocol.hasSessionCookie("sessionId=abc; foo=bar"))
        assertTrue(YishoufaProtocol.hasSessionCookie("JSESSIONID=def"))
        assertTrue(YishoufaProtocol.hasSessionCookie("_login_user_id_=42"))
        assertTrue(!YishoufaProtocol.hasSessionCookie("HWWAFSESID=abc; foo=bar"))
    }

    @Test
    fun `mobile is read from login mobile cookie`() {
        assertEquals(
            "13800138000",
            YishoufaProtocol.mobileFromCookie("sessionId=abc; _login_mobile_=13800138000; x=1"),
        )
        assertEquals(
            "13800138000",
            YishoufaProtocol.mobileFromCookie("login_mobile=138-0013-8000"),
        )
        assertNull(YishoufaProtocol.mobileFromCookie("sessionId=abc"))
    }
}
