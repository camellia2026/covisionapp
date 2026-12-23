package cn.edu.sicnu.scnujw.core.wsl.libic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 错误码 → 中文兜底文案、重登/限流/权限标记的语义。 */
class LibicErrorTest {

    @Test
    fun `server message wins and blank message falls back to chinese code text`() {
        assertEquals("验证码错误", LibicException(301, "验证码错误").message)
        assertEquals("权限不足", LibicException(302, "").message)
        assertEquals("用户未登录，请重新登录", LibicException(300, "").message)
        assertEquals("系统繁忙，请稍后重试", LibicException(500, "").message)
    }

    @Test
    fun `login failures and unauthenticated responses ask for reauth`() {
        assertTrue(LibicException(300, "").needReauth)
        assertTrue(LibicException(301, "").needReauth)
        assertFalse(LibicException(500, "系统繁忙，请稍后重试").needReauth)
    }

    @Test
    fun `only code 1 with frequent wording is treated as rate limit`() {
        assertTrue(LibicException(1, "请求频繁,请稍后重试").rateLimited)
        assertFalse(LibicException(1, "请选择房间").rateLimited)
        assertFalse(LibicException(500, "系统繁忙，请稍后重试").rateLimited)
    }

    @Test
    fun `forbidden and local flags follow the code`() {
        assertTrue(LibicException(302, "").forbidden)
        assertTrue(LibicException(LibicCode.LOCAL, "缺少参数").local)
        assertFalse(LibicException(100, "请求参数错误").local)
    }
}
