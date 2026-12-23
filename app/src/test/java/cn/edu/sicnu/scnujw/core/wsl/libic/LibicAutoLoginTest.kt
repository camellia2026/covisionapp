package cn.edu.sicnu.scnujw.core.wsl.libic

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自动登录的「保留内存会话」判定。
 *
 * 这里锁住一个真实回归：`ic-cookie` 已被服务端判死（[LibicRestoreResult.Dead]）时，
 * 旧实现只看「内存有会话 + 磁盘有 cookie」就返回 LoggedIn，导致跳过 CAS 换票，
 * 状态卡显示「已过期」但进图书馆不会静默登录。
 */
class LibicAutoLoginTest {

    @Test
    fun `cookie 明确失效时不得沿用内存会话`() {
        assertFalse(
            LibicAutoLogin.keepSessionAfterRestore(
                restored = LibicRestoreResult.Dead,
                sessionLoggedIn = true,
                hasCookie = true,
            ),
        )
    }

    @Test
    fun `本地无 cookie 时不得沿用内存会话`() {
        assertFalse(
            LibicAutoLogin.keepSessionAfterRestore(
                restored = LibicRestoreResult.NoCookie,
                sessionLoggedIn = true,
                hasCookie = true,
            ),
        )
    }

    @Test
    fun `只有瞬时失败且会话与 cookie 都在才沿用`() {
        val transient = LibicRestoreResult.Transient("net")
        assertTrue(LibicAutoLogin.keepSessionAfterRestore(transient, true, true))
        assertFalse(LibicAutoLogin.keepSessionAfterRestore(transient, false, true))
        assertFalse(LibicAutoLogin.keepSessionAfterRestore(transient, true, false))
    }
}
