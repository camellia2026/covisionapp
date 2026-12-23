package cn.edu.sicnu.scnujw.core.cloud

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「教务登录后要不要顺手关联学号」的真值表（2.2.13）。
 *
 * 关键是**每条假分支都要有理由**：这是一个在别人登录流程末尾跑的东西，
 * 多跑一次就是白白消耗一张一次性票据，少跑一次就是用户资料永远不完整。
 */
class AccountBindPolicyTest {

    private fun ask(
        loggedIn: Boolean = true,
        url: String = "https://xyt.camelliadream.online",
        token: String = "tok",
        linked: Boolean = false,
        adminMode: Boolean = false,
        system: String = "ZHGX",
    ) = AccountBindPolicy.shouldAttempt(loggedIn, url, token, linked, adminMode, system)

    @Test
    fun `已登录云账号 + 学工登录 + 未关联 —— 要绑`() {
        assertTrue(ask())
    }

    @Test
    fun `没登云账号 —— 不绑`() {
        // 没有账号可绑，发请求只会 401
        assertFalse(ask(loggedIn = false))
    }

    @Test
    fun `服务器地址或令牌为空 —— 不绑`() {
        // 读盘失败时的降级路径：宁可少做一次，也不要带着空 token 打一次 401
        assertFalse(ask(url = ""))
        assertFalse(ask(token = ""))
        assertFalse(ask(url = "  ", token = " "))
    }

    @Test
    fun `已经关联过 —— 不绑`() {
        // 服务端只会回 409；更重要的是每次绑定都要消耗一张一次性票据
        assertFalse(ask(linked = true))
    }

    @Test
    fun `管理员本地模式 —— 不绑`() {
        // LocalAdminMode 不是真登录，没有真实学籍可取
        assertFalse(ask(adminMode = true))
    }

    @Test
    fun `正方或树维登录 —— 不绑`() {
        // 只有学工（zhxg）的票据能换到学号；拿别的系统的票去换只会浪费掉它
        assertFalse(ask(system = "ZF"))
        assertFalse(ask(system = "JWCXK"))
    }

    @Test
    fun `系统名大小写不敏感`() {
        assertTrue(ask(system = "zhgx"))
        assertTrue(ask(system = "ZhGx"))
    }
}
