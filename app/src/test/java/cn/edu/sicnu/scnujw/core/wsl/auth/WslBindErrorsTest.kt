package cn.edu.sicnu.scnujw.core.wsl.auth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WslBindErrorsTest {

    @Test
    fun `server messages for a used or expired code are treated as expired`() {
        assertTrue(WslBindErrors.isExpiredCode("你的网络不太好哦~请刷新页面重新授权！"))
        assertTrue(WslBindErrors.isExpiredCode("微信code不存在"))
        assertTrue(WslBindErrors.isExpiredCode("无效的code"))
    }

    @Test
    fun `real network or account errors are not treated as expired`() {
        assertFalse(WslBindErrors.isExpiredCode("微信授权校验失败（HTTP 500）"))
        assertFalse(WslBindErrors.isExpiredCode("这个微信绑定的微生活账号（20260001）与当前学号不一致"))
        assertFalse(WslBindErrors.isExpiredCode(null))
    }
}
