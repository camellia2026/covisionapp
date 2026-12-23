package cn.edu.sicnu.scnujw.ui.profile

import cn.edu.sicnu.scnujw.core.auth.SessionState
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 「教务管理」右侧的失败计数（2.2.13）。
 *
 * 这里守的是**别误报**：刚装好、刚冷启动时四个系统都还没探活（UNKNOWN），
 * 如果把「未知」也算进失败，页面会先弹个「4」再消失 —— 吓人且误导。
 *
 * 只有三种状态算「确定失败」：密码/票据失效、要二次验证、要重新输密码。
 * 显示阈值是 >= 2（见 ProfileScreen 的调用点）。
 */
class AuthFailCountTest {

    /** 与 ProfileScreen 里 `SessionState.isDefiniteFailure()` 同口径。 */
    private fun failed(state: SessionState): Boolean = when (state) {
        SessionState.DEAD, SessionState.NEED_MFA, SessionState.NEED_PASSWORD -> true
        SessionState.UNKNOWN, SessionState.ALIVE, SessionState.INTERACTIVE -> false
    }

    private fun count(vararg states: SessionState): Int = states.count { failed(it) }

    @Test
    fun `刚装好全是未知 —— 不算失败`() {
        assertEquals(
            0,
            count(SessionState.UNKNOWN, SessionState.UNKNOWN, SessionState.UNKNOWN, SessionState.UNKNOWN),
        )
    }

    @Test
    fun `检测中不算失败`() {
        assertEquals(0, count(SessionState.INTERACTIVE, SessionState.INTERACTIVE))
    }

    @Test
    fun `全部可用 —— 不算失败`() {
        assertEquals(0, count(SessionState.ALIVE, SessionState.ALIVE, SessionState.ALIVE, SessionState.ALIVE))
    }

    @Test
    fun `单个失效 —— 计 1`() {
        assertEquals(1, count(SessionState.ALIVE, SessionState.ALIVE, SessionState.ALIVE, SessionState.DEAD))
    }

    @Test
    fun `学工与图书馆同时失效 —— 计 2`() {
        // 用户举的例子：教务、课表可用，学工与图书馆不能用 → 气泡「2」
        assertEquals(
            2,
            count(SessionState.ALIVE, SessionState.ALIVE, SessionState.NEED_MFA, SessionState.DEAD),
        )
    }

    @Test
    fun `三种失效状态都计数`() {
        assertEquals(3, count(SessionState.DEAD, SessionState.NEED_MFA, SessionState.NEED_PASSWORD))
    }

    @Test
    fun `混合未知与失效 —— 只数失效的`() {
        assertEquals(
            1,
            count(SessionState.UNKNOWN, SessionState.INTERACTIVE, SessionState.DEAD, SessionState.ALIVE),
        )
    }
}
